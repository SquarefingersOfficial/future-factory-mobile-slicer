package de.crysxd.pocketknife.settings.schema

/**
 * Copy of the schema where every row whose key has an entry in [rules] is shown only while that condition holds (Orca's
 * `toggle_line`, which hides a row). A row's own `visibleWhen` stays: both must hold.
 * Rows without an entry are untouched. [Schema.subset] and the integrity checks see the result like any other schema.
 */
internal fun Schema.hiding(rules: Map<String, Condition>): Schema = Schema(
    kind = kind,
    navigation = navigation,
    jumpMenu = jumpMenu,
    tabs = tabs.map { tab ->
        Tab(
            id = tab.id,
            title = tab.title,
            icon = tab.icon,
            groups = tab.groups.map { g -> Group(id = g.id, title = g.title, fields = g.fields.map { f -> f.hiddenBy(f.key?.let(rules::get)) }) },
            advancedOnlyListed = tab.advancedOnlyListed,
            rules = tab.rules,
            summary = tab.summary,
            plain = tab.plain,
        )
    },
)

private fun Field.hiddenBy(extra: Condition?): Field {
    if (extra == null) return this
    val c = common
    val merged = Common(
        id = c.id,
        key = c.key,
        label = c.label,
        view = c.view,
        visibleWhen = c.visibleWhen?.let { Condition.And(listOf(it, extra)) } ?: extra,
        enabledWhen = c.enabledWhen,
        readOnlyWhen = c.readOnlyWhen,
        disabledHint = c.disabledHint,
        rules = c.rules,
        modifiedExempt = c.modifiedExempt,
        help = c.help,
    )
    return when (this) {
        is Field.Number -> Field.Number(common = merged, codec = codec, unit = unit, min = min, max = max, decimals = decimals)
        is Field.Toggle -> Field.Toggle(common = merged, codec = codec)
        is Field.Pick -> Field.Pick(common = merged, codec = codec, options = options, searchable = searchable)
        is Field.Text -> Field.Text(common = merged, codec = codec)
        is Field.Gcode -> Field.Gcode(common = merged, codec = codec, placeholders = placeholders, infoGroupsId = infoGroupsId)
        is Field.Areas -> Field.Areas(common = merged, codec = codec)
        is Field.ReadOnly -> Field.ReadOnly(common = merged, format = format)
        is Field.Colour -> Field.Colour(common = merged, codec = codec, fallback = fallback)
    }
}
