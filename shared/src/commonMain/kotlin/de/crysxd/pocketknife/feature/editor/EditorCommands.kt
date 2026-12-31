package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.core.PAINT_BRUSH_MAX_MM
import de.crysxd.pocketknife.core.PAINT_BRUSH_MIN_MM
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.arrange.ArrangeTool
import de.crysxd.pocketknife.feature.paint.PaintBrush
import de.crysxd.pocketknife.feature.paint.PaintTool

/*
 * Keyboard shortcuts and the right-click menu of the editor (mac spec AC14, AC18 to AC25). Pure functions of the rendered state: what a
 * shortcut or a menu item may do is read from the buttons of [EditorState], so there is no second set of rules.
 */

/** What a shortcut does ([EditorViewModel.onShortcut]). */
enum class EditorAction { Copy, Cut, SelectAll, Paste, Duplicate, Delete, Undo, Slice, AddModel, BrushSmaller, BrushLarger, Escape, Done }

/** The keys of the shortcuts; [Delete] stands for Backspace and forward delete. */
enum class ShortcutKey { A, C, X, V, D, Z, R, O, Delete, BracketLeft, BracketRight, Escape, Return }

/** [command]: with Cmd (iPad, Mac) or Ctrl (Android). */
data class KeyShortcut(val key: ShortcutKey, val command: Boolean)

/** One shortcut of the editor. The UI handles the key only while [enabled]; [title] names it where the system lists shortcuts. */
data class ShortcutState(
    val action: EditorAction,
    val shortcut: KeyShortcut,
    val title: String,
    val enabled: Boolean,
)

/** The right-click menu (AC19): opened at [x] / [y] (canvas points from its top left corner); [id] changes with every click. */
data class ContextMenuState(
    val id: Int,
    val x: Double,
    val y: Double,
    /** Divided by separators. */
    val sections: List<ContextMenuSectionState>,
)

data class ContextMenuSectionState(val items: List<ContextMenuItemState>)

/** One row; picked with [EditorViewModel.onContextMenuItemPicked]. [shortcut] is shown on iPad and Mac. */
data class ContextMenuItemState(
    val id: String,
    val label: String,
    val enabled: Boolean,
    val checked: Boolean = false,
    val destructive: Boolean = false,
    val icon: ContextMenuIcon? = null,
    val shortcut: KeyShortcut? = null,
)

enum class ContextMenuIcon { SelectAll, Center, Copy, Cut, Paste, Duplicate, LayOnFace, Paint, Settings, Delete, Add, Arrange, ResetView, Undo, Back, Brush, Fill }

/** Ids of the menu rows; paint brushes and colour slots carry their value after the prefix. */
internal object ContextMenuIds {
    const val SELECT_ALL = "selectAll"
    const val CENTER = "center"
    const val COPY = "copy"
    const val CUT = "cut"
    const val PASTE = "paste"
    const val DUPLICATE = "duplicate"
    const val LAY_ON_FACE = "layOnFace"
    const val PAINT = "paint"
    const val SETTINGS = "settings"
    const val DELETE = "delete"
    const val DELETE_ALL = "deleteAll"
    const val ADD_MODEL = "addModel"
    const val ARRANGE_ALL = "arrangeAll"
    const val RESET_VIEW = "resetView"
    const val BACK_TO_EDITING = "backToEditing"
    const val UNDO_STROKE = "undoStroke"
    const val BRUSH = "brush:"
    const val SLOT = "slot:"
    const val ERASE_COLOR = "eraseColor"
    const val TOOL = "tool:"
}

/** What the rules need beyond the rendered state. */
internal data class CommandFacts(
    /** There are objects on the plate to select. */
    val hasObjects: Boolean,
    /** The Objects list's selection mode is on, with [ticked] objects; [allTicked]: every object of the plate. */
    val selecting: Boolean,
    val ticked: Int,
    val allTicked: Boolean,
    /** Ticked objects can be deleted as they are (no single part among the ticks). */
    val canDeleteTicked: Boolean,
    /** Something can be pasted onto the plate now. */
    val canPaste: Boolean,
    /** Copy and Duplicate need Pro and the user has none (AC25). */
    val copyingLocked: Boolean,
    /** A screen or sheet of the app lies over the editor that [EditorState] does not carry (paywall, a printer editor, ...). */
    val covered: Boolean,
)

internal object EditorCommands {
    /** A sheet, dialog or full screen page of ours is open (or the editor waits): nothing may act on the plate behind it. */
    fun covered(state: EditorState): Boolean = with(state) {
        dialog != null || changesPrompt != null || gcodeError != null || filePicker || addSourceSheet != null || addSheet != null ||
            zipPicker != null || share != null || notificationExplainer != null || notificationPermissionRequest || renameDialog != null ||
            outsideBedDialog != null || modelSettings != null || plateSettings != null || plateDelete != null || platesOverview != null ||
            plateMenu != null || objects != null || cantSlice != null || sliceGate != null || matchFilaments != null ||
            enableSupportChoice != null || paint?.addSlotSheet != null || paint?.enableSupportChoice != null || preview?.detailsOpen == true ||
            preview?.layerItems?.sheet != null || preview?.layerItems?.menu != null || arrange?.fieldDialog != null ||
            sliceButton?.menu != null || blockingLoader != null
    }

    /** The plate is on screen and can be edited (no workspace, no preview, not slicing). */
    private fun EditorState.plateView() = paint == null && layOnFace == null && preview == null && progress == null

    private fun EditorState.tool(tool: ArrangeTool) = arrange?.tools?.firstOrNull { it.tool == tool }?.enabled == true

    private fun EditorState.sheetShown() = navBar?.open == true

    /** Whether [action] does something now. */
    fun enabled(action: EditorAction, state: EditorState, facts: CommandFacts): Boolean {
        if (facts.covered || covered(state) || state.contextMenu != null) return false
        val paint = state.paint
        return when (action) {
            EditorAction.Copy -> state.arrange != null && !facts.copyingLocked
            EditorAction.Cut -> if (facts.ticked > 0) state.plateView() else state.tool(ArrangeTool.Cut)
            EditorAction.SelectAll -> state.plateView() && facts.hasObjects
            EditorAction.Paste -> facts.canPaste
            EditorAction.Duplicate -> state.tool(ArrangeTool.Copy) && !facts.copyingLocked
            EditorAction.Delete -> if (facts.ticked > 0) state.plateView() && facts.canDeleteTicked else state.tool(ArrangeTool.Delete)
            EditorAction.Undo -> if (paint != null) paint.undoEnabled else state.undo.visible && state.undo.enabled && state.layOnFace == null
            EditorAction.Slice -> state.sliceButton?.enabled == true && state.plateView() || state.preview?.stale != null
            EditorAction.AddModel -> state.plateView() && state.addButton.enabled
            EditorAction.BrushSmaller -> paint != null && !paint.preparing && !paint.fillSelected && paint.sizeMm > PAINT_BRUSH_MIN_MM
            EditorAction.BrushLarger -> paint != null && !paint.preparing && !paint.fillSelected && paint.sizeMm < PAINT_BRUSH_MAX_MM
            EditorAction.Escape -> paint != null || state.layOnFace != null || state.sheetShown() || state.views.open || state.arrange != null ||
                state.tower != null || state.preview != null || state.progress != null || facts.selecting
            EditorAction.Done -> paint?.doneEnabled == true
        }
    }

    private val SHORTCUTS: List<Triple<EditorAction, KeyShortcut, String>> = listOf(
        Triple(EditorAction.Copy, KeyShortcut(ShortcutKey.C, command = true), Strings.Commands.COPY),
        Triple(EditorAction.Cut, KeyShortcut(ShortcutKey.X, command = true), Strings.Commands.CUT),
        Triple(EditorAction.SelectAll, KeyShortcut(ShortcutKey.A, command = true), Strings.Commands.SELECT_ALL),
        Triple(EditorAction.Paste, KeyShortcut(ShortcutKey.V, command = true), Strings.Commands.PASTE),
        Triple(EditorAction.Duplicate, KeyShortcut(ShortcutKey.D, command = true), Strings.Commands.DUPLICATE),
        Triple(EditorAction.Delete, KeyShortcut(ShortcutKey.Delete, command = false), Strings.Commands.DELETE),
        Triple(EditorAction.Undo, KeyShortcut(ShortcutKey.Z, command = true), Strings.Commands.UNDO),
        Triple(EditorAction.Slice, KeyShortcut(ShortcutKey.R, command = true), Strings.Commands.SLICE),
        Triple(EditorAction.AddModel, KeyShortcut(ShortcutKey.O, command = true), Strings.Commands.ADD_MODEL),
        Triple(EditorAction.BrushSmaller, KeyShortcut(ShortcutKey.BracketLeft, command = false), Strings.Commands.BRUSH_SMALLER),
        Triple(EditorAction.BrushLarger, KeyShortcut(ShortcutKey.BracketRight, command = false), Strings.Commands.BRUSH_LARGER),
        Triple(EditorAction.Escape, KeyShortcut(ShortcutKey.Escape, command = false), Strings.Commands.CANCEL),
        Triple(EditorAction.Done, KeyShortcut(ShortcutKey.Return, command = false), Strings.Commands.DONE),
    )

    private fun shortcutOf(action: EditorAction): KeyShortcut = SHORTCUTS.first { it.first == action }.second

    fun shortcuts(state: EditorState, facts: CommandFacts): List<ShortcutState> =
        SHORTCUTS.map { (action, key, title) -> ShortcutState(action = action, shortcut = key, title = title, enabled = enabled(action, state, facts)) }

    /** The rows of the right-click menu for what is on screen; [onObject]: the click hit a model (which is selected by now). */
    fun menu(state: EditorState, facts: CommandFacts, onObject: Boolean): List<ContextMenuSectionState> {
        // The menu itself must not disable its rows.
        val s = state.copy(contextMenu = null)
        val resetView = ContextMenuItemState(id = ContextMenuIds.RESET_VIEW, label = Strings.Commands.RESET_VIEW, enabled = true, icon = ContextMenuIcon.ResetView)
        fun sections(vararg rows: List<ContextMenuItemState>) = rows.map { ContextMenuSectionState(it) }
        fun item(id: String, label: String, icon: ContextMenuIcon, action: EditorAction, destructive: Boolean = false) = ContextMenuItemState(
            id = id, label = label, enabled = enabled(action, s, facts), destructive = destructive, icon = icon, shortcut = shortcutOf(action),
        )
        val selectAll = ContextMenuItemState(
            id = ContextMenuIds.SELECT_ALL,
            label = if (facts.allTicked) Strings.Commands.DESELECT_ALL else Strings.Commands.SELECT_ALL,
            enabled = enabled(EditorAction.SelectAll, s, facts), icon = ContextMenuIcon.SelectAll, shortcut = shortcutOf(EditorAction.SelectAll),
        )
        val deleteAll = ContextMenuItemState(
            id = ContextMenuIds.DELETE_ALL, label = Strings.Commands.DELETE_ALL, enabled = s.plateView() && facts.hasObjects,
            destructive = true, icon = ContextMenuIcon.Delete,
        )
        val paint = s.paint
        return when {
            paint != null -> {
                val ready = !paint.preparing
                val choices = paint.slotRow?.let { row ->
                    row.swatches.map {
                        ContextMenuItemState(id = ContextMenuIds.SLOT + it.slot, label = it.accessibilityLabel, enabled = ready, checked = it.selected)
                    } + ContextMenuItemState(id = ContextMenuIds.ERASE_COLOR, label = row.erase.accessibilityLabel, enabled = ready, checked = row.erase.selected)
                } ?: paint.brushes.map {
                    ContextMenuItemState(id = ContextMenuIds.BRUSH + it.id.name, label = it.label, enabled = ready, checked = it.selected)
                }
                val tools = paint.tools.map {
                    ContextMenuItemState(
                        id = ContextMenuIds.TOOL + it.id.name, label = it.label, enabled = ready, checked = it.selected,
                        icon = if (it.id == PaintTool.Fill) ContextMenuIcon.Fill else ContextMenuIcon.Brush,
                    )
                }
                sections(choices + tools, listOf(item(ContextMenuIds.UNDO_STROKE, Strings.Commands.UNDO_STROKE, ContextMenuIcon.Undo, EditorAction.Undo), resetView))
            }
            s.layOnFace != null || s.progress != null -> sections(listOf(resetView))
            s.preview != null -> sections(
                listOf(
                    resetView,
                    ContextMenuItemState(
                        id = ContextMenuIds.BACK_TO_EDITING, label = Strings.Commands.BACK_TO_EDITING, enabled = true, icon = ContextMenuIcon.Back,
                        shortcut = shortcutOf(EditorAction.Escape),
                    ),
                ),
            )
            onObject && facts.ticked > 0 -> sections(
                listOf(selectAll),
                listOf(item(ContextMenuIds.CUT, Strings.Commands.CUT, ContextMenuIcon.Cut, EditorAction.Cut)),
                listOf(item(ContextMenuIds.DELETE, Strings.Commands.DELETE, ContextMenuIcon.Delete, EditorAction.Delete, destructive = true), deleteAll),
            )
            onObject && s.arrange != null -> {
                // Without Pro, Copy and Duplicate are disabled, say why and show no shortcut (AC25).
                fun locked(row: ContextMenuItemState, label: String) = if (facts.copyingLocked) row.copy(label = label, enabled = false, shortcut = null) else row
                val copy = item(ContextMenuIds.COPY, Strings.Commands.COPY, ContextMenuIcon.Copy, EditorAction.Copy)
                val duplicate = item(ContextMenuIds.DUPLICATE, Strings.Commands.DUPLICATE, ContextMenuIcon.Duplicate, EditorAction.Duplicate)
                sections(
                    listOf(selectAll),
                    listOf(
                        locked(copy, Strings.Commands.COPY_PRO),
                        item(ContextMenuIds.CUT, Strings.Commands.CUT, ContextMenuIcon.Cut, EditorAction.Cut),
                        item(ContextMenuIds.PASTE, Strings.Commands.PASTE, ContextMenuIcon.Paste, EditorAction.Paste),
                        locked(duplicate, Strings.Commands.DUPLICATE_PRO),
                    ),
                    listOf(
                        ContextMenuItemState(ContextMenuIds.CENTER, Strings.Commands.CENTER, enabled = s.tool(ArrangeTool.Move), icon = ContextMenuIcon.Center),
                        ContextMenuItemState(ContextMenuIds.LAY_ON_FACE, Strings.Commands.LAY_ON_FACE, enabled = s.tool(ArrangeTool.LayOnFace), icon = ContextMenuIcon.LayOnFace),
                        ContextMenuItemState(ContextMenuIds.PAINT, Strings.Commands.PAINT, enabled = s.tool(ArrangeTool.Paint), icon = ContextMenuIcon.Paint),
                        ContextMenuItemState(ContextMenuIds.SETTINGS, Strings.Commands.SETTINGS, enabled = true, icon = ContextMenuIcon.Settings),
                    ),
                    listOf(item(ContextMenuIds.DELETE, Strings.Commands.DELETE, ContextMenuIcon.Delete, EditorAction.Delete, destructive = true), deleteAll),
                )
            }
            else -> sections(
                listOf(selectAll),
                listOf(
                    item(ContextMenuIds.PASTE, Strings.Commands.PASTE, ContextMenuIcon.Paste, EditorAction.Paste),
                    item(ContextMenuIds.ADD_MODEL, Strings.Commands.ADD_MODEL, ContextMenuIcon.Add, EditorAction.AddModel),
                    ContextMenuItemState(
                        ContextMenuIds.ARRANGE_ALL, Strings.Commands.ARRANGE_ALL,
                        enabled = s.arrangeAll.canArrange, icon = ContextMenuIcon.Arrange,
                    ),
                ),
                listOf(resetView),
                listOf(deleteAll),
            )
        }
    }

    /** The brush of a [ContextMenuIds.BRUSH] row. */
    fun brushOf(id: String): PaintBrush? = PaintBrush.entries.firstOrNull { ContextMenuIds.BRUSH + it.name == id }

    /** The tool of a [ContextMenuIds.TOOL] row. */
    fun toolOf(id: String): PaintTool? = PaintTool.entries.firstOrNull { ContextMenuIds.TOOL + it.name == id }
}
