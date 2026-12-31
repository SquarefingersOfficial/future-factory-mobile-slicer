package de.crysxd.pocketknife.settings.schema

/** Keys of the draft a condition reads. */
internal fun Condition.keys(): Set<String> = when (this) {
    is Condition.Eq -> setOf(key)
    is Condition.Gt -> setOf(key)
    is Condition.Lt -> setOf(key)
    is Condition.OneOf -> setOf(key)
    is Condition.Blank -> setOf(key)
    is Condition.ExtraEq, is Condition.ExtraGt -> emptySet()
    is Condition.Not -> inner.keys()
    is Condition.And -> all.flatMapTo(HashSet()) { it.keys() }
    is Condition.Or -> any.flatMapTo(HashSet()) { it.keys() }
    is Condition.Fact -> emptySet()
}

/** Chain of codecs from the outermost to the innermost (Auto and VectorItem wrap another codec). */
internal fun Codec.chain(): List<Codec> = when (this) {
    is Auto -> listOf(this) + inner.chain()
    is VectorItem -> listOf(this) + inner.chain()
    is StringsItem -> listOf(this) + inner.chain()
    else -> listOf(this)
}

internal fun Codec.innermost(): Codec = chain().last()

internal class SchemaException(val problems: List<String>) : IllegalArgumentException(problems.joinToString(separator = "\n"))

/**
 * Indexes over a [Schema], built once. Construction runs the integrity checks (AC18, AC20) and throws a
 * [SchemaException] listing every problem, so a broken schema fails in tests and at debug startup.
 */
internal class CompiledSchema(val schema: Schema) {
    init {
        val problems = problems(schema)
        if (problems.isNotEmpty()) throw SchemaException(problems)
    }

    val tabs: List<Tab> = schema.tabs
    val fields: List<Field> = tabs.flatMap { it.fields }
    val fieldsById: Map<String, Field> = fields.associateBy { it.id }
    val fieldsByKey: Map<String, List<Field>> = fields.filter { it.key != null }.groupBy { it.key!! }
    val tabsById: Map<String, Tab> = tabs.associateBy { it.id }
    private val tabByField: Map<String, Tab> = tabs.flatMap { t -> t.fields.map { it.id to t } }.toMap()
    private val groupByField: Map<String, Group> = tabs.flatMap { t -> t.groups.flatMap { g -> g.fields.map { it.id to g } } }.toMap()

    /** Some field is Advanced: the Simple | Advanced switch is shown. */
    val hasAdvanced: Boolean = fields.any { it.view == View.Advanced }

    /** Pre-folded search texts, built on first use. */
    val searchIndex: de.crysxd.pocketknife.settings.search.SearchIndex by lazy { de.crysxd.pocketknife.settings.search.SearchIndex(this) }

    fun tabOf(field: Field): Tab = tabByField.getValue(field.id)

    fun groupOf(field: Field): Group = groupByField.getValue(field.id)

    /** Keys the visible / enabled / readOnly conditions of [field] read. */
    fun conditionKeys(field: Field): Set<String> = conditionKeysByField.getValue(field.id)

    private val conditionKeysByField: Map<String, Set<String>> = fields.associate { f ->
        f.id to listOfNotNull(f.visibleWhen, f.enabledWhen, f.readOnlyWhen).flatMapTo(HashSet()) { it.keys() }
    }

    companion object {
        /** All integrity problems of [schema], empty = fine. */
        fun problems(schema: Schema): List<String> {
            val out = mutableListOf<String>()
            val fields = schema.tabs.flatMap { it.fields }

            fun duplicates(ids: List<String>, what: String) =
                ids.groupingBy { it }.eachCount().filter { it.value > 1 }.keys.forEach { out += "duplicate $what id '$it'" }
            duplicates(fields.map { it.id }, "field")
            duplicates(schema.tabs.map { it.id }, "tab")
            duplicates(schema.tabs.flatMap { t -> t.groups.map { it.id } }, "group")

            for (tab in schema.tabs) if (tab.title.isBlank()) out += "tab '${tab.id}' has no title"

            for (f in fields) {
                val who = "field '${f.id}'"
                if (f.label.isBlank()) out += "$who has no label"
                f.key?.let { key ->
                    if (key !in OrcaKeys.types) out += "$who: key '$key' is not an engine option (AC20)"
                }
                val conditions = listOf(f.visibleWhen, f.enabledWhen, f.readOnlyWhen)
                for (key in conditions.filterNotNull().flatMapTo(LinkedHashSet()) { it.keys() }) {
                    if (key !in OrcaKeys.types) out += "$who: condition references unknown key '$key'"
                }
                when (f) {
                    is Field.Number -> {
                        if (f.unit == null) out += "$who: Number without unit (use unit = \"\" for unitless)"
                        if (f.min != null && f.max != null && f.min > f.max) out += "$who: min ${f.min} > max ${f.max}"
                    }
                    is Field.Pick -> if (f.options.isEmpty()) out += "$who: Pick without options"
                    is Field.Gcode -> f.infoGroupsId?.let { if (!InfoGroups.contains(it)) out += "$who: unknown info groups '$it'" }
                    is Field.Text, is Field.Areas, is Field.Colour, is Field.Toggle, is Field.ReadOnly -> Unit
                }
                if (f is Field.Text && f.key != null && f.codec == null) out += "$who: keyed Text needs a codec"
                if (f !is Field.Text && f !is Field.ReadOnly && f.key == null) out += "$who: only Text and ReadOnly may have no key"
                val type = f.key?.let { OrcaKeys.types[it] }
                val codec = f.codec
                if (type != null && codec != null) codecProblem(type, codec)?.let { out += "$who: $it" }
            }

            cycles(fields).forEach { out += "condition cycle: $it" }
            return out
        }

        private fun codecProblem(type: OrcaType, codec: Codec): String? {
            val chain = codec.chain()
            val inner = chain.last()
            val plural = when (type) {
                OrcaType.Floats, OrcaType.Ints, OrcaType.Bools, OrcaType.Percents, OrcaType.FloatsOrPercents, OrcaType.Enums -> true
                else -> false
            }
            if (plural && chain.none { it is VectorItem }) return "${type.name} needs a VectorItem codec"
            if (!plural && chain.any { it is VectorItem }) return "${type.name} is not a vector; VectorItem not allowed"
            if (type == OrcaType.Strings && chain.none { it is StringsItem }) return "Strings needs a StringsItem codec"
            if (type != OrcaType.Strings && chain.any { it is StringsItem }) return "StringsItem is only for Strings options, not ${type.name}"
            val need: String? = when (type) {
                OrcaType.FloatOrPercent, OrcaType.FloatsOrPercents -> if (inner is FloatOrPercent) null else "FloatOrPercent"
                OrcaType.Percent, OrcaType.Percents -> if (inner is Percent) null else "Percent"
                OrcaType.Points -> if (inner is RectPart || inner is AreaList) null else "RectPart or AreaList"
                OrcaType.Point -> if (inner is PointPart) null else "PointPart"
                OrcaType.Enum, OrcaType.Enums -> if (inner is EnumPick) null else "EnumPick"
                else -> null
            }
            return need?.let { "${type.name} needs a $it codec" }
        }

        /** Field -> fields whose key its conditions read; a loop means a state that can never settle. */
        private fun cycles(fields: List<Field>): List<String> {
            val byKey = fields.filter { it.key != null }.groupBy { it.key!! }
            val edges = fields.associate { f ->
                val keys = listOfNotNull(f.visibleWhen, f.enabledWhen, f.readOnlyWhen).flatMapTo(HashSet()) { it.keys() }
                f.id to keys.flatMap { byKey[it].orEmpty() }.map { it.id }.distinct()
            }
            val state = HashMap<String, Int>() // 1 = on stack, 2 = done
            val found = mutableListOf<String>()
            fun visit(id: String, path: List<String>) {
                when (state[id]) {
                    2 -> return
                    1 -> {
                        found += (path.dropWhile { it != id } + id).joinToString(separator = " -> ")
                        return
                    }
                }
                state[id] = 1
                for (next in edges[id].orEmpty()) visit(next, path + id)
                state[id] = 2
            }
            for (f in fields) visit(f.id, emptyList())
            return found
        }
    }
}
