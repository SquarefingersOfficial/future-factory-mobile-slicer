package de.crysxd.pocketknife.settings.schema

/**
 * `schema(Kind.Printer) { tab("bed", "Bed") { group("size", "Size") { number(...) } } }`.
 * Fields written directly in a tab (no group) land in one untitled group. The builder does not validate:
 * [CompiledSchema] does (so broken schemas can be built in tests).
 */
internal fun schema(
    kind: Kind,
    navigation: Navigation = Navigation.Scroll,
    jumpMenu: Boolean = true,
    helpFor: (String) -> Help? = { null },
    block: SchemaBuilder.() -> Unit,
): Schema {
    val builder = SchemaBuilder(helpFor)
    builder.block()
    return Schema(kind = kind, navigation = navigation, jumpMenu = jumpMenu, tabs = builder.tabs)
}

internal class SchemaBuilder(private val helpFor: (String) -> Help?) {
    val tabs = mutableListOf<Tab>()

    fun tab(
        id: String,
        title: String,
        icon: SectionIcon? = null,
        advancedOnlyListed: Boolean = false,
        summary: ((SummaryScope) -> String)? = null,
        plain: Boolean = false,
        block: TabBuilder.() -> Unit,
    ) {
        val builder = TabBuilder(id, helpFor)
        builder.block()
        val groups = builder.build()
        tabs += Tab(
            id = id,
            title = title,
            icon = icon,
            groups = groups,
            advancedOnlyListed = advancedOnlyListed,
            rules = builder.rules,
            summary = summary,
            plain = plain,
        )
    }
}

internal open class FieldScope(private val helpFor: (String) -> Help? = { null }) {
    val fields = mutableListOf<Field>()

    private fun common(
        id: String,
        key: String?,
        label: String,
        view: View,
        visibleWhen: Condition?,
        enabledWhen: Condition?,
        readOnlyWhen: Condition?,
        disabledHint: String?,
        rules: List<Rule>,
        modifiedExempt: Boolean,
        help: Help?,
    ) = Common(
        id = id,
        key = key,
        label = label,
        view = view,
        visibleWhen = visibleWhen,
        enabledWhen = enabledWhen,
        readOnlyWhen = readOnlyWhen,
        disabledHint = disabledHint,
        rules = rules,
        modifiedExempt = modifiedExempt,
        help = help ?: key?.let(helpFor),
    )

    fun number(
        id: String,
        key: String,
        label: String,
        codec: Codec,
        unit: String? = null,
        min: Double? = null,
        max: Double? = null,
        decimals: Int = 2,
        view: View = View.Simple,
        visibleWhen: Condition? = null,
        enabledWhen: Condition? = null,
        readOnlyWhen: Condition? = null,
        disabledHint: String? = null,
        rules: List<Rule> = emptyList(),
        modifiedExempt: Boolean = false,
        help: Help? = null,
    ) {
        fields += Field.Number(
            common = common(id, key, label, view, visibleWhen, enabledWhen, readOnlyWhen, disabledHint, rules, modifiedExempt, help),
            codec = codec,
            unit = unit,
            min = min,
            max = max,
            decimals = decimals,
        )
    }

    fun toggle(
        id: String,
        key: String,
        label: String,
        codec: Codec,
        view: View = View.Simple,
        visibleWhen: Condition? = null,
        enabledWhen: Condition? = null,
        readOnlyWhen: Condition? = null,
        disabledHint: String? = null,
        rules: List<Rule> = emptyList(),
        modifiedExempt: Boolean = false,
        help: Help? = null,
    ) {
        fields += Field.Toggle(
            common = common(id, key, label, view, visibleWhen, enabledWhen, readOnlyWhen, disabledHint, rules, modifiedExempt, help),
            codec = codec,
        )
    }

    fun pick(
        id: String,
        key: String,
        label: String,
        codec: Codec,
        options: List<Option>,
        searchable: Boolean = false,
        view: View = View.Simple,
        visibleWhen: Condition? = null,
        enabledWhen: Condition? = null,
        readOnlyWhen: Condition? = null,
        disabledHint: String? = null,
        rules: List<Rule> = emptyList(),
        modifiedExempt: Boolean = false,
        help: Help? = null,
    ) {
        fields += Field.Pick(
            common = common(id, key, label, view, visibleWhen, enabledWhen, readOnlyWhen, disabledHint, rules, modifiedExempt, help),
            codec = codec,
            options = options,
            searchable = searchable,
        )
    }

    /** `key = null`: the profile name. */
    fun text(
        id: String,
        key: String?,
        label: String,
        codec: Codec? = null,
        view: View = View.Simple,
        visibleWhen: Condition? = null,
        enabledWhen: Condition? = null,
        readOnlyWhen: Condition? = null,
        disabledHint: String? = null,
        rules: List<Rule> = emptyList(),
        modifiedExempt: Boolean = false,
        help: Help? = null,
    ) {
        fields += Field.Text(
            common = common(id, key, label, view, visibleWhen, enabledWhen, readOnlyWhen, disabledHint, rules, modifiedExempt, help),
            codec = codec,
        )
    }

    fun gcode(
        id: String,
        key: String,
        label: String,
        codec: Codec,
        placeholders: List<Placeholder> = emptyList(),
        infoGroupsId: String? = null,
        view: View = View.Advanced,
        visibleWhen: Condition? = null,
        enabledWhen: Condition? = null,
        readOnlyWhen: Condition? = null,
        disabledHint: String? = null,
        rules: List<Rule> = emptyList(),
        modifiedExempt: Boolean = false,
        help: Help? = null,
    ) {
        fields += Field.Gcode(
            common = common(id, key, label, view, visibleWhen, enabledWhen, readOnlyWhen, disabledHint, rules, modifiedExempt, help),
            codec = codec,
            placeholders = placeholders,
            infoGroupsId = infoGroupsId,
        )
    }

    fun areas(
        id: String,
        key: String,
        label: String,
        codec: Codec,
        view: View = View.Simple,
        visibleWhen: Condition? = null,
        enabledWhen: Condition? = null,
        readOnlyWhen: Condition? = null,
        disabledHint: String? = null,
        rules: List<Rule> = emptyList(),
        modifiedExempt: Boolean = false,
        help: Help? = null,
    ) {
        fields += Field.Areas(
            common = common(id, key, label, view, visibleWhen, enabledWhen, readOnlyWhen, disabledHint, rules, modifiedExempt, help),
            codec = codec,
        )
    }

    fun readOnly(
        id: String,
        key: String?,
        label: String,
        format: (DraftReader) -> String,
        view: View = View.Simple,
        visibleWhen: Condition? = null,
        rules: List<Rule> = emptyList(),
        help: Help? = null,
    ) {
        fields += Field.ReadOnly(
            common = common(id, key, label, view, visibleWhen, null, null, null, rules, true, help),
            format = format,
        )
    }

    fun colour(
        id: String,
        key: String,
        label: String,
        codec: Codec,
        view: View = View.Simple,
        visibleWhen: Condition? = null,
        enabledWhen: Condition? = null,
        readOnlyWhen: Condition? = null,
        disabledHint: String? = null,
        rules: List<Rule> = emptyList(),
        modifiedExempt: Boolean = false,
        help: Help? = null,
        fallback: ((DraftReader) -> String?)? = null,
    ) {
        fields += Field.Colour(
            common = common(id, key, label, view, visibleWhen, enabledWhen, readOnlyWhen, disabledHint, rules, modifiedExempt, help),
            codec = codec,
            fallback = fallback,
        )
    }
}

internal class GroupBuilder(helpFor: (String) -> Help? = { null }) : FieldScope(helpFor)

internal class TabBuilder(private val tabId: String, private val groupHelpFor: (String) -> Help? = { null }) : FieldScope(groupHelpFor) {
    private val groups = mutableListOf<Group>()
    val rules = mutableListOf<Rule>()

    /** Tab rule: warning banner at the top of the section (AC6). */
    fun rule(rule: Rule) {
        rules += rule
    }

    fun group(id: String, title: String? = null, block: GroupBuilder.() -> Unit) {
        val builder = GroupBuilder(groupHelpFor)
        builder.block()
        groups += Group(id = id, title = title, fields = builder.fields)
    }

    fun build(): List<Group> =
        if (fields.isEmpty()) groups else listOf(Group(id = "$tabId.main", title = null, fields = fields)) + groups
}
