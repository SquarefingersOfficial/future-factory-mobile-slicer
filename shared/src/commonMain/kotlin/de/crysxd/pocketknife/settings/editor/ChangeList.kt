package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.platformDecimalSeparator
import de.crysxd.pocketknife.feature.project.ChangeGroup
import de.crysxd.pocketknife.feature.project.ChangeRow
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.Field

/**
 * The list of the "Unsaved changes" sheet (project-changes AC9, AC10): one row per changed key with the values formatted like the editor
 * ([Formatting.describe]), grouped by schema section in schema order. Keys no schema field knows come last as "Other" with raw values.
 */
internal object ChangeList {
    /**
     * AC9: [changes] of [kind] against [saved]. With [newSaved] (Transfer target, named [newName]) rows that already equal the new profile are
     * noted "Same in <new>" since they vanish on transfer.
     */
    fun sections(
        kind: ChangeKind,
        changes: Map<String, String>,
        saved: Map<String, String>,
        newSaved: Map<String, String>?,
        newName: String,
        fmt: Formatting = Formatting(platformDecimalSeparator()),
    ): List<ChangeGroup> {
        val schema = ChangeTransfer.schemaOf(kind)
        val kept = if (newSaved == null) null else ChangeTransfer.transfer(schema, changes, saved, newSaved).keys
        fun note(key: String) = if (kept != null && key !in kept) Strings.Changes.sameIn(newName) else ""
        val groups = mutableListOf<ChangeGroup>()
        val done = HashSet<String>()
        for (tab in schema.tabs) {
            val rows = mutableListOf<ChangeRow>()
            for (group in tab.groups) {
                for (field in group.fields) {
                    val key = field.key ?: continue
                    if (key !in changes || field.codec == null || !done.add(key)) continue
                    rows += row(field = field, raw = changes.getValue(key), saved = saved[key], fmt = fmt, note = note(key))
                }
            }
            if (rows.isNotEmpty()) groups += ChangeGroup(title = tab.title, rows = rows)
        }
        val other = other(changes = changes, saved = saved, known = done) { note(it) }
        return if (other.isEmpty()) groups else groups + ChangeGroup(title = Strings.Changes.OTHER, rows = other)
    }

    /** AC10: every changed key of one profile in one block named after the profile; the saved values are the old profile's. */
    fun profile(
        name: String,
        kind: ChangeKind,
        changes: Map<String, String>,
        saved: Map<String, String>,
        fmt: Formatting = Formatting(platformDecimalSeparator()),
    ): ChangeGroup {
        val sections = sections(kind = kind, changes = changes, saved = saved, newSaved = null, newName = "", fmt = fmt)
        return ChangeGroup(title = name, rows = sections.flatMap { it.rows })
    }

    private fun other(changes: Map<String, String>, saved: Map<String, String>, known: Set<String>, note: (String) -> String): List<ChangeRow> =
        changes.filterKeys { it !in known }.map { (key, raw) ->
            ChangeRow(label = key, value = Strings.Changes.change(from = saved[key] ?: Strings.Changes.NOT_SET, to = raw), note = note(key))
        }

    /**
     * The sheet of a multi-value reset: each of [fields] as "[draft] value → [base] value", grouped by schema section in the order given.
     * The sheet answers Reset / Cancel only.
     */
    fun resets(
        schema: CompiledSchema,
        fields: List<Field>,
        draft: Map<String, String>,
        base: Map<String, String>,
        fmt: Formatting,
        /** Model settings of several objects: rows still "Mixed" show that as their old value. */
        mixed: Set<String> = emptySet(),
    ): List<ChangeGroup> =
        fields.filter { it.key != null && it.codec != null }
            .groupBy { schema.tabOf(it) }
            .map { (tab, inTab) ->
                ChangeGroup(
                    title = tab.title,
                    rows = inTab.map { field -> row(field = field, raw = base[field.key!!], saved = draft[field.key!!], fmt = fmt, note = "", savedText = Strings.Arrange.MIXED.takeIf { field.key in mixed }) },
                )
            }

    private fun row(field: Field, raw: String?, saved: String?, fmt: Formatting, note: String, savedText: String? = null): ChangeRow {
        val codec = field.codec!!
        val from = savedText ?: saved?.let { fmt.describe(field, codec.decode(it)) }?.takeIf { it.isNotEmpty() } ?: Strings.Changes.NOT_SET
        val to = raw?.let { fmt.describe(field, codec.decode(it)) }?.takeIf { it.isNotEmpty() } ?: Strings.Changes.NOT_SET
        return ChangeRow(label = field.label, value = Strings.Changes.change(from = from, to = to), note = note)
    }
}
