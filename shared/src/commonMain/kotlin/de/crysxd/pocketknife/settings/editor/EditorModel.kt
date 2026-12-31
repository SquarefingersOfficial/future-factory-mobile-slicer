package de.crysxd.pocketknife.settings.editor

internal enum class AreaCell { X, Y, W, D;
    companion object {
        fun parse(text: String): AreaCell? = entries.firstOrNull { it.name.equals(text, ignoreCase = true) }
    }
}

/** Typed input buffer key of one area cell. */
internal data class AreaCellKey(val rowId: String, val index: Int, val cell: AreaCell)

internal sealed interface Nav {
    /** Scroll schemas: everything in one list. */
    data object All : Nav

    /** Pages schemas: the section menu page. */
    data object Menu : Nav

    data class Section(val id: String) : Nav
}

internal sealed interface Prompt {
    data object Discard : Prompt
    /** Dirty G-code editor: confirm closes the G-code editor only. */
    data object DiscardGcode : Prompt
    data object FixInvalid : Prompt
    /** Accent marker tap: undo one unsaved change, confirmed. */
    data class UndoField(val rowId: String) : Prompt
    data class ResetField(val rowId: String) : Prompt
    data class ResetSection(val tabId: String) : Prompt
    /** Reset one group of a section (Scroll editors, one reset button per sticky header). */
    data class ResetGroup(val groupId: String) : Prompt
    data object ResetAll : Prompt
    data class SaveFailed(val message: String) : Prompt
}

/**
 * Open G-code editor. [original] = the draft text when it opened (Save is enabled when [text] differs). [loaded] is what the
 * native view shows; it only changes with [revision] (open, insert). [text] follows the view through `onGcodeChanged`.
 */
internal data class GcodeSession(
    val rowId: String,
    val original: String,
    val loaded: String,
    val text: String,
    val lines: Int,
    val revision: Int,
    val cursor: Int,
    val infoOpen: Boolean,
) {
    val canSave: Boolean get() = text != original
}

internal data class SearchSession(val query: String)

/** Immutable data of one editing session. */
internal data class EditorModel(
    /** Raw Orca values: session.current + valid edits (keys no field edits stay untouched). */
    val draft: Map<String, String>,
    /** Profile name (Text fields without key). */
    val name: String,
    /** rowId -> text typed and not committed to the draft because it is invalid. */
    val inputs: Map<String, String>,
    val areaInputs: Map<AreaCellKey, String>,
    val mode: EditMode,
    val nav: Nav,
    /** Keys of [EditSession.mixedKeys] the user has not touched yet (row shows "Mixed"). */
    val mixed: Set<String> = emptySet(),
    val prompt: Prompt?,
    val picker: String?,
    /** Search text of the searchable picker sheet. */
    val pickerQuery: String = "",
    val help: String?,
    val gcode: GcodeSession?,
    val search: SearchSession?,
    val scrollTo: String?,
    val flash: String?,
    val saving: Boolean,
    val closed: Boolean,
    /** The UI renders the tablet two-pane layout (section list always visible, no menu page). */
    val wide: Boolean = false,
    /** Direct-section launch: the section is the root, no menu page, no two-pane layout, no search (it could leave the section). */
    val direct: Boolean = false,
    /** Id of the group (Pages) or section (Scroll) at the top of the list, reported by the UI; drives the jump label. */
    val groupInView: String? = null,
    /** Debug only (editorAutoScroll): the UI scrolls the list programmatically, then answers with `onDebugScrollFinished`. */
    val debugScroll: Boolean = false,
) {
    val hasInvalidInput: Boolean get() = inputs.isNotEmpty() || areaInputs.isNotEmpty()
}
