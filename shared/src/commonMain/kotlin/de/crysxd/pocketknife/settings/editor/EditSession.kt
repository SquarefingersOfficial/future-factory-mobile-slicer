package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.settings.schema.ProfileFacts

/**
 * What the profile layer gives the editor (implemented per feature in Kotlin; demo: [InMemoryEditSession]).
 * The editor never knows about overrides files: it hands back the raw values that changed.
 */
internal interface EditSession {
    val title: String
    val caption: String

    /** Profile name for `Text(key = null)` fields. */
    val name: String

    /** Library flattened values (or project settings); null for custom profiles (no modified / reset). */
    val base: Map<String, String>?

    /**
     * Where the draft starts: the saved profile + this project's changes (project-changes.md). Equals [savedValues] for a session that
     * writes the profile itself ("Create").
     */
    val current: Map<String, String>

    /** The saved profile values (what the unsaved markers, undo and the changes are measured against). */
    val savedValues: Map<String, String> get() = current

    /** Header action text: "Done" (changes go to the project), "Create" (a just created profile). */
    val primaryLabel: String get() = Strings.EDIT_DONE

    val facts: ProfileFacts

    /**
     * Model settings of several objects: keys whose effective value differs between them. The draft starts with the first object's value;
     * the row shows "Mixed" until the user sets or resets it ([EditorModel.mixed]); untouched keys are not in the saved changes.
     */
    val mixedKeys: Set<String> get() = emptySet()

    /** Plate settings: an empty name is fine (the session falls back to a default) and typed names are cut at [nameMaxLength]. */
    val blankNameAllowed: Boolean get() = false
    val nameMaxLength: Int? get() = null

    /** Texts of an editor whose [base] is the plate, not a library (Model settings); null = a profile editor. */
    val overrideTexts: OverrideTexts? get() = null

    /** [changes]: keys whose raw value differs from [savedValues] (incl. keys reset to the base value). */
    suspend fun save(changes: Map<String, String>, name: String): Result<Unit>

    /**
     * True for a just created profile ("Create"): it is already stored, so Save is enabled without a change and just confirms
     * (an unchanged Create must not look broken).
     */
    val saveWithoutChanges: Boolean get() = false
}

/**
 * Wording of the per-object override editor (arrange-objects AC24 / AC25): [note] under the header, [resetAllLabel] on the list's reset
 * button, [resetAllTitle] / [resetAllMessage] in its changes sheet (buttons Reset / Cancel), [overriddenA11y] the spoken marker of an
 * overridden row.
 */
internal class OverrideTexts(
    val note: String,
    val resetAllLabel: String,
    val resetAllTitle: String,
    val resetAllMessage: (count: Int) -> String,
    val overriddenA11y: (label: String) -> String,
    /**
     * Value text of a row that still has the base value (Plate settings: "Same as process", multi-plate AC35); null = the row shows its
     * value as usual (Model settings).
     */
    val unsetValue: String? = null,
)

/**
 * Project mode: what Done does with the changes (measured against the saved profile); runs on the editor's scope. False = the project did
 * not take the changes (the profile no longer resolves, the project moved on): the editor stays open and shows the save failure.
 */
internal typealias ApplyChanges = suspend (Map<String, String>) -> Boolean

/** Runs [values] through the apply; a false answer or an error is a failed save (CancellationException is rethrown). */
internal suspend fun ApplyChanges.applyChecked(values: Map<String, String>): Result<Unit> = try {
    if (invoke(values)) Result.success(Unit) else Result.failure(IllegalStateException())
} catch (e: kotlin.coroutines.cancellation.CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}
