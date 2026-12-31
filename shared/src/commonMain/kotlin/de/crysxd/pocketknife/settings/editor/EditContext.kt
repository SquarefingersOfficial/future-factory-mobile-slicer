package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.DraftReader
import de.crysxd.pocketknife.settings.schema.Field
import de.crysxd.pocketknife.settings.schema.Navigation
import de.crysxd.pocketknife.settings.schema.Value
import de.crysxd.pocketknife.settings.schema.View

/** Everything the pure [Reducer] and [Projector] share: schema, session data, formatting, shared predicates. */
internal class EditContext(
    val schema: CompiledSchema,
    val session: EditSession,
    val formatting: Formatting,
) {
    val validation = Validation(formatting)

    /** Pro badge text for the Advanced segment and Advanced-only search results (AC5); null = no badge. Set by [SettingsEditor.gateAdvanced]. */
    var proBadge: String? = null

    /** AC19: Advanced-only rows are read-only (a Free user after a lapse); see [SettingsEditor.gateAdvanced]. */
    var proReadOnly: Boolean = false

    /** The row is an Advanced-only row that a Free user after a lapse may look at but not change (AC19). */
    fun proLocked(field: Field): Boolean = proReadOnly && field.view == View.Advanced
    val base: Map<String, String>? = session.base
    val current: Map<String, String> = session.current
    val saved: Map<String, String> = session.savedValues

    fun reader(draft: Map<String, String>) = DraftReader(draft = draft, facts = session.facts)

    fun conditionVisible(field: Field, reader: DraftReader): Boolean = field.visibleWhen?.eval(reader) ?: true

    fun inMode(field: Field, mode: EditMode): Boolean = field.view == View.Simple || mode == EditMode.Advanced

    fun visible(field: Field, reader: DraftReader, mode: EditMode): Boolean =
        conditionVisible(field, reader) && inMode(field, mode)

    fun enabled(field: Field, reader: DraftReader): Boolean = field.enabledWhen?.eval(reader) ?: true

    fun readOnlyByCondition(field: Field, reader: DraftReader): Boolean = field.readOnlyWhen?.eval(reader) ?: false

    /** Typed value of [field] in [raw] values (null for fields without a codec). */
    fun decode(field: Field, raw: Map<String, String>): Value? {
        val key = field.key ?: return null
        return field.codec?.decode(raw[key])
    }

    /** The user may change [field] now (visible, enabled, not read only, value decodable). */
    fun editable(field: Field, draft: Map<String, String>): Boolean {
        if (field is Field.ReadOnly || proLocked(field)) return false
        val reader = reader(draft)
        if (!conditionVisible(field, reader) || !enabled(field, reader) || readOnlyByCondition(field, reader)) return false
        return decode(field, draft) !is Value.Opaque
    }

    /** AC8: decoded draft differs from decoded library base (subtle marker). Custom profiles (no base) never. */
    fun differsFromLibrary(field: Field, draft: Map<String, String>, mixed: Set<String> = emptySet()): Boolean {
        val base = base ?: return false
        if (field.modifiedExempt || field.key == null) return false
        // Model settings of several objects: a row whose values differ between them has an override on some of them.
        if (field.key in mixed) return true
        return decode(field, draft) != decode(field, base)
    }

    fun libraryIds(draft: Map<String, String>, mixed: Set<String> = emptySet()): Set<String> =
        if (base == null) emptySet() else schema.fields.filter { differsFromLibrary(it, draft, mixed) }.mapTo(HashSet()) { it.id }

    /** A row of [EditSession.mixedKeys] the user has set or reset: it now has one value for every object. */
    fun touchedMixed(key: String?, model: EditorModel): Boolean = key != null && key in session.mixedKeys && key !in model.mixed

    /**
     * AC8: the draft value differs from the last saved one (accent marker, undo). Fields without a codec / key and read-only fields
     * never; a typed value the draft refused counts as unsaved. The re-base key (printer nozzle) counts too: a re-based session keeps
     * the saved value as `current`, and its undo writes the saved size back, which re-bases the session back (SettingsEditor).
     */
    fun unsaved(field: Field, model: EditorModel): Boolean {
        val key = field.key ?: return false
        if (field.codec == null || field is Field.ReadOnly) return false
        if (field.id in model.inputs || model.areaInputs.keys.any { it.rowId == field.id }) return true
        if (key in model.mixed) return false
        if (touchedMixed(key, model)) return true
        return decode(field, model.draft) != decode(field, saved)
    }

    fun unsavedIds(model: EditorModel): Set<String> =
        schema.fields.filter { unsaved(it, model) }.mapTo(HashSet()) { it.id }

    /** AC2: some decoded draft value (or the name) differs from where the editor started (saved profile + project changes). */
    fun dirty(model: EditorModel): Boolean =
        model.name != session.name || session.mixedKeys.any { it !in model.mixed } || schema.fields.any { f ->
            f.key != null && f.codec != null && decode(f, model.draft) != decode(f, current)
        }

    fun canSave(model: EditorModel): Boolean = (dirty(model) || session.saveWithoutChanges) && !model.hasInvalidInput && !model.saving

    /** Raw values that differ from the saved ones (including keys reset to the base value). */
    fun changes(model: EditorModel): Map<String, String> =
        model.draft.filter { (k, v) -> saved[k] != v || (k in session.mixedKeys && k !in model.mixed) }

    /** [draft] with [field] set back to the base value (encoded with the draft raw as `previousRaw` when siblings differ). */
    fun resetField(draft: Map<String, String>, field: Field): Map<String, String> {
        val base = base ?: return draft
        if (field.modifiedExempt) return draft
        return restoreField(draft, field, base)
    }

    /** [draft] with [field] set back to the saved value (undo of an unsaved change). */
    fun undoField(draft: Map<String, String>, field: Field): Map<String, String> = restoreField(draft, field, saved)

    private fun restoreField(draft: Map<String, String>, field: Field, source: Map<String, String>): Map<String, String> {
        val key = field.key ?: return draft
        val codec = field.codec ?: return draft
        val sourceRaw = source[key]
        // Verbatim source text ("0.20") when no sibling field of the same key (bed width / depth) would change with it.
        val verbatim = schema.fieldsByKey[key].orEmpty().all { it === field || decode(it, draft) == decode(it, source) }
        val raw = if (verbatim && sourceRaw != null) sourceRaw else codec.encode(value = codec.decode(sourceRaw), previousRaw = draft[key])
        return draft + (key to raw)
    }

    val pages: Boolean = schema.schema.navigation == Navigation.Pages
}
