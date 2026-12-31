package de.crysxd.pocketknife.settings.demo

import de.crysxd.pocketknife.settings.editor.EditMode
import de.crysxd.pocketknife.settings.editor.EditorTiming
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import kotlinx.coroutines.delay

/**
 * Debug-only: runs one `editor*` command (see [DemoEditorViewModel.runDebugCommands]) on [editor]. Shared by the demo host and the
 * printer editor driver (`PK_DEBUG` on the iOS simulator has no touch injection). False = not an editor command.
 */
internal suspend fun runEditorDebugCommand(editor: SettingsEditor, command: String): Boolean {
    val parts = command.split(':', limit = 3)
    val arg1 = parts.getOrElse(1) { "" }
    val arg2 = parts.getOrElse(2) { "" }
    when (parts[0]) {
        "editorText" -> editor.onTextChanged(rowId = arg1, text = arg2)
        "editorCommit" -> editor.onTextCommitted(rowId = arg1)
        "editorMode" -> editor.onModeChanged(simple = arg1 != EditMode.Advanced.name.lowercase())
        "editorSection" -> editor.onSectionOpened(id = arg1)
        "editorMenu" -> editor.onBackToMenu()
        "editorJump" -> editor.onJump(id = arg1)
        "editorToggle" -> editor.onToggled(rowId = arg1, on = arg2 == "on")
        "editorPick" -> editor.onPickerOpened(rowId = arg1)
        "editorPickQuery" -> editor.onPickerQueryChanged(query = arg1)
        "editorOption" -> editor.onOptionPicked(optionId = arg1)
        "editorMarker" -> editor.onMarkerTapped(rowId = arg1)
        "editorUndo" -> editor.onUndoField(rowId = arg1)
        "editorReset" -> editor.onResetFieldRequested(rowId = arg1)
        "editorResetSection" -> editor.onResetSection(sectionId = arg1)
        "editorResetAll" -> editor.onResetAll()
        "editorCancel" -> editor.onCancel()
        "editorSave" -> editor.onSave()
        "editorPrompt" -> if (arg1 == "confirm") editor.onPromptConfirmed() else editor.onPromptDismissed()
        // editorBench:rowId:count = count keystrokes into a number row, one per ~16 ms (frame cadence), for xctrace / gfxinfo runs
        "editorBench" -> repeat(arg2.toInt()) { i ->
            editor.onTextChanged(rowId = arg1, text = if (i % 2 == 0) "12.5" else "13.5")
            delay(16)
        }
        "editorChoose" -> editor.onOptionChosen(rowId = arg1, optionId = arg2)
        "editorAreaAdd" -> editor.onAreaAdded(rowId = arg1)
        "editorAreaCell" -> {
            val cell = command.split(':', limit = 5)
            editor.onAreaCellChanged(rowId = cell[1], index = cell[2].toInt(), cell = cell[3], text = cell.getOrElse(4) { "" })
        }
        "editorAreaRemove" -> editor.onAreaRemoved(rowId = arg1, index = arg2.toInt())
        "editorAuto" -> editor.onAutoCleared(rowId = arg1)
        "editorColour" -> editor.onColourPicked(rowId = arg1, hex = arg2)
        "editorUnit" -> editor.onUnitSwitched(rowId = arg1)
        // editorTiming:on|off = log PK_TIMING editorKeystroke per row / search keystroke; editorAutoScroll = the UI scrolls the open list in steps
        "editorTiming" -> EditorTiming.enabled = arg1 != "off"
        "editorAutoScroll" -> editor.onDebugScrollRequested()
        "editorSearch" -> { editor.onSearchOpened(); editor.onSearchQueryChanged(query = arg1) }
        "editorSearchPick" -> editor.onSearchResultPicked(rowId = arg1)
        "editorHelp" -> editor.onHelpOpened(rowId = arg1)
        "editorHelpClose" -> editor.onHelpDismissed()
        "editorSearchOpen" -> editor.onSearchOpened()
        "editorSearch" -> {
            editor.onSearchOpened()
            editor.onSearchQueryChanged(query = arg1)
        }
        "editorSearchPick" -> editor.onSearchResultPicked(rowId = arg1)
        "editorSearchClose" -> editor.onSearchClosed()
        // editorSearchBench:count = count query changes at frame cadence (grows and shrinks a query)
        "editorSearchBench" -> {
            editor.onSearchOpened()
            val query = "infill wall speed"
            repeat(arg1.toInt()) { i ->
                editor.onSearchQueryChanged(query = query.take(1 + i % query.length))
                delay(16)
            }
        }
        "editorGcodeEdit" -> editor.onGcodeEditRequested(rowId = arg1)
        "editorGcodeInsert" -> editor.onGcodeInsert(insert = arg1, cursor = 0)
        "editorGcodeInfo" -> editor.onGcodeInfoToggled()
        "editorGcodeSave" -> editor.onGcodeSaved()
        "editorWide" -> editor.onLayoutChanged(wide = arg1 == "on")
        else -> return false
    }
    return true
}
