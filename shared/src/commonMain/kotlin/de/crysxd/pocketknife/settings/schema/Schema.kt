package de.crysxd.pocketknife.settings.schema

internal enum class Kind { Printer, Filament, Print }

/** Simple fields are always shown; Advanced fields only in Advanced mode. */
internal enum class View { Simple, Advanced }

/** Scroll = all sections in one list; Pages = menu page + one page per section (print, printer, filament). */
internal enum class Navigation { Scroll, Pages }

/** Section icon name, rendered by the UIs. */
internal enum class SectionIcon { Bed, Motion, Extruder, Temperature, Quality, Strength, Support, Speed, Gcode, Notes, Info, Filament, Cooling, Others }

/** Option help: [text] from the schema, [defaultRaw] raw default for the range / default line. */
internal data class Help(val text: String, val defaultRaw: String?)

/** One selectable option of a [Field.Pick]. */
/** [enabled] false: shown greyed and not selectable ([description] then says why, e.g. "Coming soon"); a stored value keeps working. */
internal data class Option(val id: String, val label: String, val description: String?, val enabled: Boolean = true)

/** G-code placeholder chip: [label] on the chip, [insert] goes into the text. */
internal data class Placeholder(val label: String, val insert: String)

/** Props every field has. */
internal class Common(
    val id: String,
    val key: String?,
    val label: String,
    val view: View,
    val visibleWhen: Condition?,
    val enabledWhen: Condition?,
    val readOnlyWhen: Condition?,
    val disabledHint: String?,
    val rules: List<Rule>,
    val modifiedExempt: Boolean,
    val help: Help?,
) {
    /** Same props with another [view] and / or [label] (Model settings re-labels and re-sorts rows of the print schema). */
    fun with(view: View = this.view, label: String = this.label) = Common(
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
        help = help,
    )
}

internal sealed class Field(val common: Common) {
    val id: String get() = common.id
    val key: String? get() = common.key
    val label: String get() = common.label
    val view: View get() = common.view
    val visibleWhen: Condition? get() = common.visibleWhen
    val enabledWhen: Condition? get() = common.enabledWhen
    val readOnlyWhen: Condition? get() = common.readOnlyWhen
    val disabledHint: String? get() = common.disabledHint
    val rules: List<Rule> get() = common.rules
    val modifiedExempt: Boolean get() = common.modifiedExempt
    val help: Help? get() = common.help

    /** Copy of this field on [common] (same kind, codec and options). */
    fun withCommon(common: Common): Field = when (this) {
        is Number -> Number(common, codec, unit, min, max, decimals)
        is Toggle -> Toggle(common, codec)
        is Pick -> Pick(common, codec, options, searchable)
        is Text -> Text(common, codec)
        is Gcode -> Gcode(common, codec, placeholders, infoGroupsId)
        is Areas -> Areas(common, codec)
        is ReadOnly -> ReadOnly(common, format)
        is Colour -> Colour(common, codec, fallback)
    }

    /** Null for fields that only show something (ReadOnly) or edit the profile name (Text with null key). */
    abstract val codec: Codec?

    /** [unit] null = not set (schema integrity error), "" = explicitly unitless. */
    class Number(
        common: Common,
        override val codec: Codec,
        val unit: String?,
        val min: Double?,
        val max: Double?,
        val decimals: Int,
    ) : Field(common) {
        val autoSentinel: Double? get() = (codec as? Auto)?.sentinel
    }

    class Toggle(common: Common, override val codec: Codec) : Field(common)

    class Pick(common: Common, override val codec: Codec, val options: List<Option>, val searchable: Boolean) : Field(common)

    /** Single line text; `key == null` edits the profile name. */
    class Text(common: Common, override val codec: Codec?) : Field(common)

    class Gcode(common: Common, override val codec: Codec, val placeholders: List<Placeholder>, val infoGroupsId: String?) :
        Field(common)

    class Areas(common: Common, override val codec: Codec) : Field(common)

    /** [format] renders the display string from the draft. */
    class ReadOnly(common: Common, val format: (DraftReader) -> String) : Field(common) {
        override val codec: Codec? = null
    }

    /** [fallback] gives the colour shown (not stored) while the draft holds none, as "#RRGGBB". */
    class Colour(common: Common, override val codec: Codec, val fallback: ((DraftReader) -> String?)? = null) : Field(common)
}

internal class Group(val id: String, val title: String?, val fields: List<Field>)

/** What a tab summary line may read: the draft, the display formatting and whether the editor shows Advanced rows. */
internal class SummaryScope(val reader: DraftReader, val fmt: de.crysxd.pocketknife.settings.editor.Formatting, val advanced: Boolean)

internal class Tab(
    val id: String,
    val title: String,
    val icon: SectionIcon?,
    val groups: List<Group>,
    val advancedOnlyListed: Boolean,
    val rules: List<Rule>,
    /** One line of current values on the Pages menu ("350 × 350 × 340 mm · 0.4 nozzle · Klipper"); null = "N settings". */
    val summary: ((SummaryScope) -> String)? = null,
    /** Plain page (Notes): no Simple / Advanced control and no search button on its page; its rows are Simple. */
    val plain: Boolean = false,
) {
    val fields: List<Field> = groups.flatMap { it.fields }
}

internal class Schema(val kind: Kind, val navigation: Navigation, val jumpMenu: Boolean, val tabs: List<Tab>) {
    /**
     * Copy with only the fields [keep] accepts; groups and tabs that end up empty are dropped (AC21: a per-object
     * override editor edits a subset of the print schema). [adjust] maps each kept field (view / label changes).
     */
    fun subset(navigation: Navigation = this.navigation, adjust: (Field) -> Field = { it }, keep: (Field) -> Boolean): Schema = Schema(
        kind = kind,
        navigation = navigation,
        jumpMenu = jumpMenu,
        tabs = tabs.mapNotNull { tab ->
            val groups = tab.groups.mapNotNull { g ->
                val fields = g.fields.filter(keep).map(adjust)
                if (fields.isEmpty()) null else Group(id = g.id, title = g.title, fields = fields)
            }
            if (groups.isEmpty()) {
                null
            } else {
                Tab(
                    id = tab.id,
                    title = tab.title,
                    icon = tab.icon,
                    groups = groups,
                    advancedOnlyListed = tab.advancedOnlyListed,
                    rules = tab.rules,
                    summary = tab.summary,
                    plain = tab.plain,
                )
            }
        },
    )
}
