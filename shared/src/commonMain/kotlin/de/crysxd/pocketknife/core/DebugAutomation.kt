package de.crysxd.pocketknife.core

import io.github.aakira.napier.Napier
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.editor.Tab
import de.crysxd.pocketknife.feature.project.SwitchAction
import de.crysxd.pocketknife.feature.filaments.FilamentMenuAction
import de.crysxd.pocketknife.feature.printers.PrinterMenuAction
import de.crysxd.pocketknife.feature.prints.PrintMenuAction
import de.crysxd.pocketknife.settings.demo.runEditorDebugCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Debug-only driver for verifying flows where no touch injection exists (iOS simulator).
 * Commands (comma separated, run in order), e.g. PK_DEBUG="slice,layer:150,sheet:Printer,expand":
 *   slice          wait for an enabled Slice button, slice, wait for the preview + toolpaths
 *   layer:N        set preview layer
 *   layerStep:±N   layer step button
 *   moveStep:±N    move step button
 *   sheet:Tab      tap a tab (Printer, Filaments, Settings, Slice)
 *   expand         expand the open sheet
 *   views          toggle the camera views chips
 *   view:Front     pick a camera view (Top, Front, Right, Back, Left, Bottom)
 *   wait:MS        pause
 *   chip:Tab       tap a chip (Printer with no printer opens the add flow, AC25)
 *   back           the back button (preview: discard; otherwise leave the editor)
 *   notNow         "Not now" in the notification explainer (first slice of a fresh install)
 *   import:PATH    put the STL / 3MF at the absolute PATH on the plate (simulator: any Mac path)
 *   matchImport    "Import" of the Match filaments sheet (a multi-color 3MF opens it)
 *   zipToggle:I zipExpand:I zipSelectAll zipImport zipDismiss   drive the ZIP picker sheet (I = row index in the visible list)
 * Printer sheet (rows / models are addressed by index or title text, ids are random):
 *   printersPick:I  printersEdit:I  printersMenu:I  printersMenuAction:I:Duplicate|AddOtherNozzle|ResetToLibrary|Delete
 *   printersConfirm  printersConfirmCancel  printersDuplicate:I
 *   printersProGrant (ungates the printer limit)  printersAdd  printersSearch:TEXT  printersVendor:NAME(jump to vendor, empty = top)  printersModel:TEXT  printersGeneric  printersCustom(top row: jump to Custom section)  printersNozzle:I  printersPlate:TEXT
 *   printersRowNozzle:SIZE  printersRowPlate:TEXT   pick on the selected row's Nozzle / Bed surface card (nozzle-and-plate AC9)
 *   printersNext  printersBack  printersCancel
 *   editor...      any `editor*` command of the settings editor, applied to the printer editor once it is open
 * Filament sheet (rows = the user's filaments, addressed by index in display order, or by name text; ids are random):
 *   slotAdd  slotPill:I  slotColorOpen  slotColor:I  slotColorReset  filamentsSearchToggle  slotMove:D  slotRemove  filamentsUndo (also undoes a slot removal)  proGrant  (multi-color tray)
 *   mcsTab  mcsTowerSwitch  mcsTowerWidth:±1  mcsTowerWall:ID  mcsTowerBrim:±1  mcsTowerSettings  mcsAuto:on|off  mcsMultiplier:±1  mcsNozzle:I  mcsCell:FROM:TO  mcsEdit:TEXT  mcsSave  mcsCancel
 *       (Multi color settings tab; slots / cells 0-based; mcsTab waits for the engine's matrix)
 *   filamentsOpen  (sheet:Filaments + waits until the list is loaded)
 *   filamentsPick:I  filamentsPickName:TEXT  filamentsEdit:I  filamentsEditName:TEXT  filamentsMenuAction:I:Duplicate|ResetToLibrary|Delete
 *   filamentsConfirm  filamentsConfirmCancel  filamentsUndo  filamentsToastDismiss
 * Filament add flow ("+"; list = library filaments compatible with the printer by vendor, Custom section last):
 *   filamentsAdd  filamentsAddSearch:TEXT  filamentsAddVendor:NAME|All  filamentsAddPick:TEXT (adds the first filament whose name contains TEXT; closes the flow)
 *   filamentsAddCustom (jump to the Custom section)  filamentsAddCustomType:TYPE (e.g. PETG: creates "My PETG" and opens the editor)  filamentsAddCancel
 *   editor...      also drives the filament editor (`filamentsEdit` / `filamentsAddCustomType`, then e.g. `editorSection:cooling`)
 * To trigger filaments AC8 / print profiles AC7 switch the printer (`printersPick:I`); the Slice tab shows the switch toast.
 * Print profile sheet (Settings tab; rows = the user's print profiles, addressed by index in display order, or by name text; ids are random):
 *   printsOpen  (sheet:Settings + waits until the list is loaded)
 *   printsPick:I  printsPickName:TEXT  printsEdit:I  printsEditName:TEXT  printsMenuAction:I:Duplicate|ResetToLibrary|Delete
 *   printsConfirm  printsConfirmCancel  printsUndo  printsToastDismiss
 * Print profile add flow ("+"; list = library profiles compatible with the printer by layer height, Custom section last):
 *   printsAdd  printsAddSearch:TEXT  printsAddLayer:"0.20 mm"|All (jump chip)  printsAddPick:TEXT (adds the first profile whose name contains TEXT; closes the flow)
 *   printsAddCustom (jump to the Custom section)  printsAddCustomProfile (creates "My profile" and opens the editor)  printsAddCancel
 *   editor...      also drives the print profile editor (`printsEdit` / `printsAddCustomProfile`, then e.g. `editorSection:quality`,
 *                  `editorSearchOpen`, `editorSearch:...`, `editorSearchPick:...`)
 * Project changes: the menu actions are `printersMenuAction:I:Save|SaveAsNew|DiscardChanges` (same for filaments / prints);
 *   printersSwitch:ACTION  filamentsSwitch:ACTION  printsSwitch:ACTION   answer "Unsaved changes to <name>" (ACTION = Transfer|Discard|SaveFirst|Cancel)
 *   changesPrompt:ACTION                                              answer "Your changes to <name>" after a printer change (Transfer|Discard)
 *   editorSave is Done; `editorPrompt:confirm` answers the nozzle confirm.
 * Print sheet: print (tap Print, waits for the sheet)  printPick:I (row index; a dimmed row then needs printMismatchConfirm)
 *   printMismatchConfirm  printMismatchCancel  printUploadPrint  printUploadOnly  printShare  printDismiss  printStale  printPromoDismiss  printPromoReopen
 *   printGetOctoApp  printOpenOctoApp  printResult:printing|uploaded|offline|busy|failed|cancelled (OctoApp's result for the last send, as the iOS return URL)
 *   At launch (iOS env PK_DEBUG, Android pk_debug extra): octoAppSeed:/abs/path.json is the OctoApp printer list (iOS: written into the App Group key); octoApp:installed|old|missing
 *   fakes the OctoApp availability (no OctoApp on the simulator).
 * "Project only" rows (project-changes AC17 to AC19): `orphan:printer|filament|print` deletes the profile the project uses behind its back (printer: a copy stays;
 *   filament / print: a custom one is created and picked first) and re-resolves, so the matching sheet shows the "Project only" row; its menu is
 *   `printersMenuAction:0:Save` (same for filaments / prints).
 */
fun EditorViewModel.runDebugCommands(commands: String?) {
    val list = commands?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    if (list.isEmpty()) return
    CoroutineScope(Dispatchers.Main).launch {
        list.forEach { command ->
            val argument = command.substringAfter(':', "")
            when (command.substringBefore(':')) {
                "matchImport" -> onMatchImportClicked()
                "slice" -> {
                    state.first { it.sliceButton?.enabled == true }
                    onSliceClicked()
                    state.first { it.preview?.loading == false || it.dialog != null || it.cantSlice != null || it.sliceGate != null }
                }
                "layer" -> onLayerChanged(argument.toInt())
                "layerStep" -> onLayerStepped(argument.toInt())
                "moveStep" -> onMoveStepped(argument.toInt())
                "sheet" -> onTabClicked(Tab.valueOf(argument))
                "expand" -> onSheetExpandedChanged(true)
                "views" -> onViewsToggled()
                "view" -> onViewPicked(de.crysxd.pocketknife.canvas.CameraView.valueOf(argument))
                "wait" -> delay(argument.toLong())
                // stallWatch: logs "PK_TIMING mainStall <ms> late at=<clock>" whenever the Main thread was busy for more than 25 ms (a 5 ms ticker on Main)
                "stallWatch" -> CoroutineScope(Dispatchers.Main).launch {
                    var last = kotlin.time.TimeSource.Monotonic.markNow()
                    while (true) {
                        delay(5)
                        val late = last.elapsedNow().inWholeMilliseconds - 5
                        if (late > 25) Napier.i(tag = "DebugAutomation", message = "PK_TIMING mainStall $late ms late, ended at=${kotlin.time.Clock.System.now().toEpochMilliseconds() % 100000}")
                        last = kotlin.time.TimeSource.Monotonic.markNow()
                    }
                }
                // Opens the chip's content without toggling it closed; Printer without a printer also opens the add flow.
                "chip" -> {
                    val tab = Tab.valueOf(argument)
                    if (state.value.sheet?.tab != tab || state.value.sidebar?.visible == false) onTabClicked(tab)
                    if (tab == Tab.Printer && printers.state.value.let { it.loaded && it.rows.isEmpty() }) printers.onAddClicked()
                }
                "back" -> onBackClicked()
                // Right-click menu and shortcuts (no pointer or keys on the simulator): rightClick:X:Y:I (canvas points, I = model index, -1 = empty bed),
                // menuPick:ID, menuDismiss, shortcut:ACTION
                "rightClick" -> argument.split(':').let { (x, y, index) ->
                    onContextMenuRequested(x = x.toDouble(), y = y.toDouble(), objectId = state.value.canvas.objects.getOrNull(index.toInt())?.id)
                }
                "menuPick" -> onContextMenuItemPicked(argument)
                "menuDismiss" -> onContextMenuDismissed()
                "shortcut" -> onShortcut(de.crysxd.pocketknife.feature.editor.EditorAction.valueOf(argument))
                "notNow" -> onNotificationExplainerDismissed()
                "orphan" -> debugOrphan(argument)
                // Arrange objects: select:I (canvas order), done, arrangeAll, drag:X:Y (selected model, footprint centre),
                // copies:N (Duplicate the selected model N times), delete, undo, rotate:DEG (about Z), scale:PERCENT
                "select" -> state.value.canvas.objects.getOrNull(argument.toInt())?.let { onObjectTapped(it.id) }
                "done" -> onArrangeDone()
                "sidebar" -> onSidebarToggleClicked()
                // Multi-plate: plateMenu (toggle), plateAdd, platePick:I, plateSettings:I (then the editor* commands), plateDelete:I, plateDeleteConfirm (I = row index), platesOverview (open), plateLock:I (toggle row I)
                "plateMenu" -> onPlateMenuClicked()
                "plateAdd" -> onAddPlateClicked()
                "platePick" -> state.value.plateMenu?.rows?.getOrNull(argument.toInt())?.let { onPlatePicked(it.id) }
                "plateSettings" -> state.value.plateMenu?.rows?.getOrNull(argument.toInt())?.let { onPlateSettingsClicked(it.id) }
                "plateArrangeAll" -> onArrangeAllPlates()
                "plateDeleteEmpty" -> onDeleteEmptyPlatesClicked()
                "plateDelete" -> state.value.plateMenu?.rows?.getOrNull(argument.toInt())?.let { onPlateDeleteClicked(it.id) }
                "platesOverview" -> onPlatesOverviewClicked()
                "plateLock" -> state.value.plateMenu?.rows?.getOrNull(argument.toInt())?.let { onPlateLockToggled(it.id) }
                "plateDeleteConfirm" -> onPlateDeleteConfirmed()
                // Slice all (multi-plate): sliceMenu (toggle the split button's menu), sliceAll, sliceAllDone (waits until the card is gone)
                "sliceMenu" -> onSliceMenuClicked()
                "sliceAll" -> onSliceAllClicked()
                "sliceAllDone" -> state.first { it.progress == null }
                                // Objects bar / sheet / slot picker (multi-color; rows by index in the Objects list, expanded parts included): objects (bar), objectsDone,
                // objRow:I, objExpand:I, objSwatch:I, objSelectMode, objCheck:I, objAssign, objDelete, objSettings (footer buttons), slotPick:N (1-based), objManage, pickerDismiss,
                // splitObject:I (debug: splits the I-th canvas object into two parts, no multi-part import yet), proGrant (no Pro gate in the picker)
                "objects" -> onObjectsClicked()
                "objectsDone" -> onObjectsDismissed()
                "objRow" -> objectRows()?.getOrNull(argument.toInt())?.let { onObjectRowTapped(objectId = it.objectId, partId = it.partId) }
                "objExpand" -> objectRows()?.getOrNull(argument.toInt())?.let { onObjectExpandToggled(it.objectId) }
                "objSwatch" -> objectRows()?.getOrNull(argument.toInt())?.let { onObjectSwatchTapped(objectId = it.objectId, partId = it.partId) }
                "objSelectMode" -> onObjectSelectModeToggled()
                "objCheck" -> objectRows()?.getOrNull(argument.toInt())?.let { onObjectRowChecked(objectId = it.objectId, partId = it.partId) }
                "objAssign" -> onAssignSlotClicked()
                "objDelete" -> onObjectsDeleteClicked()
                // Cut / Paste / Arrange all plates (multi-plate): objCut (select bar), cut (Arrange sheet tool), paste (the + menu item), arrangeAllPlates (… sheet)
                "objCut" -> onObjectsCutClicked()
                "cut" -> onCutSelected()
                "paste" -> onPasteClicked()
                "arrangeAllPlates" -> onArrangeAllPlates()
                "objSettings" -> onObjectsSettingsClicked()
                "slotPick" -> onSlotPicked(argument.toInt() - 1)
                "objManage" -> onManageFilamentsClicked()
                "pickerDismiss" -> onSlotPickerDismissed()
                "arrangeFilament" -> onArrangeFilamentClicked()
                // Prime tower (multi-color): tower (waits for the estimate, then taps it), towerDrag:X:Y (new anchor, plate mm), towerPlace, towerSwitch,
                // towerWidth:±1, towerWall:rib|rectangle|cone, towerBrim:±1, towerSettings, towerDone
                "tower" -> {
                    kotlinx.coroutines.withTimeoutOrNull(DEBUG_WAIT_MS) { state.first { it.canvas.tower != null } }
                    onTowerTapped()
                }
                "towerDrag" -> onTowerMoved(x = argument.substringBefore(':').toDouble(), y = argument.substringAfter(':').toDouble())
                "towerPlace" -> onTowerPlaceAutomatically()
                "towerSwitch" -> onTowerSwitchToggled()
                "towerWidth" -> onTowerWidthStepped(argument.toInt())
                "towerWall" -> onTowerWallTypeSelected(argument)
                "towerBrim" -> onTowerBrimStepped(argument.toInt())
                "towerSettings" -> onTowerAllSettingsClicked()
                "towerDone" -> onTowerDone()
                // Slice checks and result (multi-color): cantAction:ID (mixed|layers), cantDone, cantSlice (Slice of "Ready to slice"), gateTrial, gateOneColor,
                // gateDismiss, resultDetails, resultDetailsDone, resultWarning:ID (m600|tool<slot>), mixTemps:on|off (App settings toggle), objOverride:I:KEY:VALUE
                // (per-object Orca key on the I-th canvas object)
                "cantAction" -> onCantSliceActionClicked(argument)
                "cantDone" -> onCantSliceDismissed()
                "cantSlice" -> onCantSliceSliceClicked()
                "gateTrial" -> onSliceGateTrialClicked()
                "gateOneColor" -> onSliceGateOneColorClicked()
                "gateDismiss" -> onSliceGateDismissed()
                "resultDetails" -> onResultDetailsClicked()
                "resultDetailsDone" -> onResultDetailsDismissed()
                "resultWarning" -> onResultWarningClicked(argument)
                "mixTemps" -> debugMixedTemperatures(argument == "on")
                "objOverride" -> debugObjectOverride(index = argument.substringBefore(':').toInt(), key = argument.substringAfter(':').substringBefore(':'), value = argument.substringAfterLast(':'))
                // Preview colour + layer items (multi-color): colorMode:filament|feature, layerAdd, layerPick:pause|fc|custom, layerMarker:N (N-th item),
                // layerType:pause|fc|custom, layerSlot:I, layerGcode:TEXT (use \n), layerItem:N (N-th row of the sheet's list), layerItemStep:+1|-1 (the sheet's layer stepper; layerStep is the slider's), layerDone, layerDelete
                // printerChange:KEY:VALUE (project printer change, e.g. machine_pause_gcode: with an empty value, set before slicing)
                "printerChange" -> debugPrinterChange(key = argument.substringBefore(':'), value = argument.substringAfter(':', ""))
                "colorMode" -> onColorModeSelected(argument == "filament")
                "layerAdd" -> onLayerAddClicked()
                "layerPick" -> onLayerAddPicked(debugLayerType(argument))
                "layerMarker" -> state.value.preview?.layerItems?.markers?.getOrNull(argument.toInt())?.let { onLayerMarkerTapped(it.id) }
                "layerType" -> onLayerItemTypeSelected(debugLayerType(argument))
                "layerSlot" -> onLayerItemSlotSelected(argument.toInt())
                "layerGcode" -> onLayerItemGcodeChanged(argument.replace("\\n", "\n"))
                "layerDone" -> onLayerItemDone()
                "layerItem" -> state.value.preview?.layerItems?.sheet?.listGroups?.flatMap { it.rows }?.getOrNull(argument.toInt())?.let { onLayerItemPicked(it.id) }
                "layerItemStep" -> onLayerItemLayerStepped(argument.toInt())
                "layerDelete" -> onLayerItemDeleted()
                "splitObject" -> debugSplitObject(argument.toInt())
                "proGrant" -> { debugUngated = true; filaments.pro = null }
                // proRevoke: the editor treats the user as free again (only the gate of Slice; the tabs stay ungated)
                "proRevoke" -> debugUngated = false
                "arrangeAll" -> onArrangeAll()
                // arrangeTime: Arrange all through the app path, logs "PK_TIMING arrangeAll <n> models <ms> ms"
                "arrangeTime" -> {
                    val mark = kotlin.time.TimeSource.Monotonic.markNow()
                    onArrangeAll()
                    state.first { it.arrangeAll.enabled }
                    Napier.i(tag = "DebugAutomation", message = "PK_TIMING arrangeAll ${state.value.canvas.objects.size} models ${mark.elapsedNow().inWholeMilliseconds} ms")
                }
                "drag" -> state.value.canvas.objects.firstOrNull { it.selected }?.let { onObjectDragged(it.id, argument.substringBefore(':').toDouble(), argument.substringAfter(':').toDouble()) }
                // copies:n = n independent copies, clone[:n] = n clones (Copy panel with "Link copies" off / on)
                "copies", "clone" -> {
                    onToolPicked(de.crysxd.pocketknife.feature.arrange.ArrangeTool.Copy)
                    onLinkCopiesChanged(command.startsWith("clone"))
                    repeat((argument.toIntOrNull() ?: 1) - 1) { onCopiesStep(1) }
                    onAddCopies()
                }
                "fillBed" -> {
                    onToolPicked(de.crysxd.pocketknife.feature.arrange.ArrangeTool.Copy)
                    onFillBed()
                }
                "makeIndependent" -> onMakeIndependent()
                "deleteAllClones" -> onDeleteAllClones()
                "deleteOtherClones" -> onDeleteOtherClones()
                "delete" -> onDeleteSelected()
                // Lay on face: layOnFace (open), layApply, layCancel, layResetView; empty = tap on empty canvas
                "layOnFace" -> onLayOnFaceOpened()
                "layApply" -> onLayOnFaceApply()
                "layCancel" -> onLayOnFaceCancel()
                "layResetView" -> onLayOnFaceResetView()
                // Paint workspace: paintEnableSupport, paintEnablePick:object|project, enableSupportWarning, paintDone, paintCancel, paintUndo, paintClear, paintMode:Supports|Seam, paintTool:Brush|Fill, paintFillAngle:0..90, paintBrush:AddSupport|BlockSupport|SeamHere|NoSeam|Erase, paintSize:MM
                "paintEnableSupport" -> onPaintEnableSupportClicked()
                "paintEnablePick" -> onPaintEnableSupportPicked(project = argument == "project")
                "enableSupportWarning" -> onEnableSupportWarningClicked()
                "paintDone" -> onPaintDone()
                "paintCancel" -> onPaintCancel()
                "paintUndo" -> onPaintUndo()
                "paintClear" -> onPaintClear()
                "paintMode" -> onPaintModeSelected(de.crysxd.pocketknife.feature.paint.PaintMode.valueOf(argument))
                "paintBrush" -> onPaintBrushSelected(de.crysxd.pocketknife.feature.paint.PaintBrush.valueOf(argument))
                "paintSize" -> onPaintSizeChanged(argument.toInt())
                "paintTool" -> onPaintToolSelected(de.crysxd.pocketknife.feature.paint.PaintTool.valueOf(argument))
                "paintFillAngle" -> onPaintFillAngleChanged(argument.toInt())
                // Color painting: paintSlot:N (1-based), paintErase, paintAddSlot (the + / Add a color), paintAddSearch:TEXT, paintAddChip:ID (empty = All),
                // paintAddPick:I (I-th filament row of the Add slot sheet), paintAddDismiss, paintDab:X:Y (a brush dab from above at mesh file point X Y, paintRay:OX:OY:OZ:DX:DY:DZ along any ray,
                // as a finger would, then the stroke ends; the brush / slot / mode are the current ones)
                "paintSlot" -> onPaintSlotSelected(argument.toInt())
                "paintErase" -> onPaintEraseSelected()
                "paintAddSlot" -> onPaintAddSlotClicked()
                "paintAddSearch" -> onPaintAddSlotSearchChanged(argument)
                "paintAddChip" -> onPaintAddSlotTypeChipPicked(argument)
                "paintAddPick" -> state.value.paint?.addSlotSheet?.sections?.flatMap { it.rows }?.getOrNull(argument.toInt())?.let { onPaintAddSlotPicked(it.id) }
                "paintAddDismiss" -> onPaintAddSlotDismissed()
                "paintDab" -> argument.split(':').map { it.toDouble() }.let { xy ->
                    debugPaintRay(origin = listOf(xy[0], xy[1], 500.0), dir = listOf(0.0, 0.0, -1.0))
                }
                // paintRay:OX:OY:OZ:DX:DY:DZ = a dab along any ray (mesh file coordinates), e.g. from the side to reach overhangs and hull flanks
                "paintRay" -> argument.split(':').map { it.toDouble() }.let { r ->
                    debugPaintRay(origin = r.subList(0, 3), dir = r.subList(3, 6))
                }
                "empty" -> onEmptyCanvasTapped()
                "undo" -> onUndo()
                // Model settings: modelSettings opens the editor on the selected model; drive it with the editor* commands (editorMode:advanced,
                // editorText:ROWID:VALUE, editorToggle:ROWID:on, editorChoose:ROWID:OPTION, editorSave = Done, editorResetAll then editorPrompt:confirm)
                "modelSettings" -> onModelSettingsOpened()
                // Arrange sheet UI: tool:Move|Rotate|Duplicate|Scale|LayOnFace|Delete, tools (back to the tools menu), nudge:Up|Down|Left|Right, axis:X|Y|Z,
                // lock (Keep proportions), field:PositionX|... (opens the number dialog), fieldType:TEXT, fieldOk, face:X:Y:Z (a picked face normal), toastUndo
                "tool" -> onToolPicked(de.crysxd.pocketknife.feature.arrange.ArrangeTool.valueOf(argument))
                "tools" -> onBackToTools()
                "nudge" -> onNudge(de.crysxd.pocketknife.feature.arrange.NudgeDirection.valueOf(argument))
                "axis" -> onAxisPicked(de.crysxd.pocketknife.feature.arrange.PlateAxis.valueOf(argument))
                "lock" -> onLockToggled()
                "field" -> onFieldEditStarted(de.crysxd.pocketknife.feature.arrange.ArrangeField.valueOf(argument))
                "fieldType" -> onFieldTextChanged(argument)
                "fieldOk" -> onFieldConfirmed()
                "face" -> argument.split(':').map { it.toDouble() }.let { onFacePicked(it[0], it[1], it[2]) }
                "toastUndo" -> onToastActionClicked()
                "sliceClick" -> onSliceClicked()
                "rotate" -> {
                    onAxisPicked(de.crysxd.pocketknife.feature.arrange.PlateAxis.Z)
                    onAngleTyped(argument)
                }
                "scale" -> onScaleTyped(axis = null, text = argument)
                // gap: logs "PK_GAP <a> <b> <mm>" = footprint distance of every pair of models
                "gap" -> {
                    val footprints = state.value.canvas.objects.map { o ->
                        o.id to de.crysxd.pocketknife.feature.arrange.PlateGeometry.footprint(de.crysxd.pocketknife.feature.arrange.MeshHull.load(o.meshPath), o.transform)
                    }
                    for (i in footprints.indices) for (j in i + 1 until footprints.size) {
                        Napier.i(tag = "DebugAutomation", message = "PK_GAP $i $j ${de.crysxd.pocketknife.feature.arrange.PlateGeometry.gap(footprints[i].second, footprints[j].second)}")
                    }
                }
                // `import:cache:NAME` reads <cacheDir>/NAME: on a device the container path is unknown, so copy the file there first
                // (`devicectl device copy to --domain-type appDataContainer --destination Library/Caches/NAME`).
                "import" -> {
                    val source = if (argument.startsWith("cache:")) debugCachePath(argument.removePrefix("cache:")) else argument
                    onFilePicked(source = source, fileName = source.substringAfterLast('/'))
                }
                // Match filaments (multi-color; `import:PATH` of a multi-filament 3MF opens the sheet): matchWait, matchRow:I (tap a file filament's slot),
                // matchPick:N (1-based slot of the open picker, "Same as slot N"), matchFilament:N (Nth filament row of the open picker, yours then library, 1-based), matchSearch:TEXT, matchPickerDismiss, matchImport, matchCancel
                "matchWait" -> kotlinx.coroutines.withTimeoutOrNull(DEBUG_WAIT_MS) { state.first { it.matchFilaments != null || it.dialog != null } }
                "matchRow" -> onMatchSlotTapped(argument.toInt())
                "matchPick" -> onMatchSlotPicked(argument.toInt() - 1)
                "matchFilament" -> state.value.matchFilaments?.picker?.let { p -> (p.yours + p.library).getOrNull(argument.toInt() - 1)?.let { onMatchFilamentPicked(it.ref) } }
                "matchSearch" -> onMatchSearchChanged(argument)
                "matchPickerDismiss" -> onMatchPickerDismissed()
                "matchImport" -> onMatchImportClicked()
                "matchCancel" -> onMatchCancelled()
                // ZIP picker, rows by index in the visible list: zipToggle:I, zipExpand:I, zipSelectAll, zipImport, zipDismiss
                "zipToggle" -> state.value.zipPicker?.rows?.getOrNull(argument.toInt())?.let { onZipEntryToggled(it.id) }
                "zipExpand" -> state.value.zipPicker?.rows?.getOrNull(argument.toInt())?.let { onZipFolderExpandToggled(it.id) }
                "zipSelectAll" -> onZipSelectAllToggled()
                "zipImport" -> onZipImportClicked()
                "zipDismiss" -> onZipPickerDismissed()
                // addSource:Printables = the add menu item (add-model sheet); addSourceGo = its main button
                "addSource" -> onAddSourcePicked(de.crysxd.pocketknife.feature.editor.AddSource.valueOf(argument))
                "addSourceDontShow" -> onAddSourceDontShowToggled()
                "addSourceGo" -> onAddSourceContinueClicked()
                "addSourceClose" -> onAddSourceDismissed()
                // addOpen / addClose = the add sheet; handyPick:Benchy = one of its model tiles
                "addOpen" -> onAddClicked()
                "addClose" -> onAddSheetDismissed()
                "handyPick" -> {
                    onAddClicked()
                    onHandyModelPicked(de.crysxd.pocketknife.feature.models.HandyModel.valueOf(argument))
                }
                else -> if (command.startsWith("print") && !command.startsWith("prints") && !command.startsWith("printers")) runPrintSheetCommand(command) else runPrinterCommand(command)
            }
        }
    }
}

/** The rows of the Objects card currently shown (sheet on phones, sidebar on tablets). */
private fun EditorViewModel.objectRows() = (state.value.objects ?: state.value.sidebar?.objects)?.rows

private suspend fun EditorViewModel.runPrintSheetCommand(command: String) {
    val argument = command.substringAfter(':', "")
    val vm = printSheetViewModel ?: return
    when (command.substringBefore(':')) {
        "print" -> {
            onPrintClicked()
            withTimeoutOrNull(DEBUG_WAIT_MS) { vm.state.first { it.visible } }
        }
        "printPick" -> (vm.state.value.content as? de.crysxd.pocketknife.feature.print.PrintSheetContent.Printers)?.rows?.getOrNull(argument.toInt())?.let { vm.onPrinterClicked(it.id) }
        "printMismatchConfirm" -> vm.onMismatchConfirmed()
        "printMismatchCancel" -> vm.onMismatchCancelled()
        "printUploadPrint" -> vm.onUploadAndPrintClicked()
        "printUploadOnly" -> vm.onUploadOnlyClicked()
        "printShare" -> vm.onShareClicked()
        "printDismiss" -> vm.onDismissed()
        "printStale" -> vm.onResultStale()
        "printPromoDismiss" -> vm.onPromoDismissed()
        "printPromoReopen" -> vm.onPromoReopened()
        "printGetOctoApp" -> vm.onGetOctoAppClicked()
        "printOpenOctoApp" -> vm.onOpenOctoAppClicked()
        "printResult" -> vm.debugResult(argument)
    }
}

private suspend fun EditorViewModel.runPrinterCommand(command: String) {
    val argument = command.substringAfter(':', "")
    val vm = printers
    val state = vm.state.value
    when (command.substringBefore(':')) {
        "printersPick" -> state.rows.getOrNull(argument.toInt())?.let { vm.onPrinterPicked(it.id) }
        "printersEdit" -> state.rows.getOrNull(argument.toInt())?.let { vm.onEditClicked(it.id) }
        // "printersMenuAction:<row index>:<action name>", e.g. "printersMenuAction:0:Delete" (commas separate commands, so ':' separates the parts).
        "printersMenuAction" -> state.rows.getOrNull(argument.substringBefore(':').toInt())?.let {
            vm.onMenuActionPicked(id = it.id, action = PrinterMenuAction.valueOf(argument.substringAfter(':')))
        }
        "printersSwitch" -> vm.onSwitchPromptPicked(SwitchAction.valueOf(argument))
        "changesPrompt" -> onChangesPromptPicked(SwitchAction.valueOf(argument))
        "printersConfirm" -> vm.onConfirm()
        "printersConfirmCancel" -> vm.onConfirmDismissed()
        "printersDuplicate" -> state.rows.getOrNull(argument.toInt())?.let { vm.onDuplicate(it.id) }
        "printersProGrant" -> vm.pro = null // ungates the printer limit (debug only)
        "printersAdd" -> vm.onAddClicked()
        // "printersEnsure:<model title text>": adds that printer (default nozzle and plate) only when there is none yet. Used by the
        // baseline profile generator on a fresh emulator, whose journey runs several times on the same app data.
        "printersEnsure" -> {
            val loaded = withTimeoutOrNull(DEBUG_WAIT_MS) { vm.state.first { it.loaded } } ?: return
            if (loaded.rows.isNotEmpty()) return
            vm.onAddClicked()
            val add = withTimeoutOrNull(DEBUG_WAIT_MS) { vm.state.first { it.add?.loading == false } }?.add ?: return
            val model = add.groups.flatMap { it.models }.firstOrNull { argument.lowercase() in it.title.lowercase() } ?: return
            vm.onModelPicked(model.id)
            repeat(2) {
                if (vm.state.value.add == null) return
                vm.onAddNext()
                delay(500)
            }
        }
        "printersImportHelp" -> vm.onImportHelpClicked()
        "printersSearch" -> vm.onSearchChanged(argument)
        "printersVendor" -> vm.onVendorPicked(argument)
        "printersModel" -> {
            val add = withTimeoutOrNull(DEBUG_WAIT_MS) { vm.state.first { it.add?.loading == false } }?.add
            add?.groups?.flatMap { it.models }?.firstOrNull { argument.lowercase() in it.title.lowercase() }?.let { vm.onModelPicked(it.id) }
        }
        "printersGeneric" -> vm.onGenericPicked()
        "printersCustom" -> vm.onCustomClicked()
        "printersNozzle" -> vm.state.value.add?.nozzles?.getOrNull(argument.toInt())?.let { vm.onNozzlePicked(it.id) }
        "printersPlate" -> vm.state.value.add?.plates?.firstOrNull { argument.lowercase() in it.label.lowercase() }?.let { vm.onPlatePicked(it.id) }
        // Cards of the selected row (nozzle-and-plate AC9): "printersRowNozzle:<size id>" e.g. 0.6, "printersRowPlate:<text of the plate name>".
        "printersRowNozzle" -> state.rows.firstOrNull { it.selected }?.let { vm.onRowNozzlePicked(printerId = it.id, sizeId = argument) }
        "printersRowPlate" -> state.rows.firstOrNull { it.selected }?.let { row ->
            row.cards?.plate?.options?.firstOrNull { argument.lowercase() in it.label.lowercase() }?.let { vm.onRowPlatePicked(printerId = row.id, plateId = it.id) }
        }
        "printersNext" -> vm.onAddNext()
        "printersBack" -> vm.onAddBack()
        "printersCancel" -> vm.onAddCancelled()
        else -> if (command.startsWith("editor")) {
            val editor = withTimeoutOrNull(DEBUG_WAIT_MS) { combine(vm.state, filaments.state, prints.state, this@runPrinterCommand.state) { p, f, r, m -> p.editor ?: f.editor ?: r.editor ?: m.modelSettings ?: m.plateSettings }.first { it != null } }
            if (editor != null) runEditorDebugCommand(editor = editor, command = command)
        } else if (command.startsWith("prints")) {
            runPrintCommand(command)
        } else {
            runFilamentCommand(command)
        }
    }
}

private suspend fun EditorViewModel.runFilamentCommand(command: String) {
    val argument = command.substringAfter(':', "")
    val vm = filaments
    if (command.substringBefore(':') == "filamentsOpen") onTabClicked(Tab.Filaments)
    val state = withTimeoutOrNull(DEBUG_WAIT_MS) { vm.state.first { it.loaded } } ?: return
    val rows = state.rows
    when (command.substringBefore(':')) {
        "filamentsOpen" -> Unit
        "filamentsAdd" -> vm.onAddClicked()
        "filamentsAddSearch" -> vm.onSearchChanged(argument)
        "filamentsAddVendor" -> vm.onVendorPicked(if (argument.equals("All", ignoreCase = true)) "" else argument)
        "filamentsAddPick" -> vm.state.value.add?.groups?.flatMap { it.models }?.firstOrNull { argument.lowercase() in it.title.lowercase() }?.let { vm.onAddRowPicked(it.id) }
        "filamentsAddCustom" -> vm.onCustomClicked()
        "filamentsAddCustomType" -> vm.onAddCustomTypePicked(argument)
        "filamentsAddCancel" -> vm.onAddCancelled()
        "filamentsPick" -> rows.getOrNull(argument.toInt())?.let { vm.onFilamentPicked(it.id) }
        "filamentsPickName" -> rows.firstOrNull { argument.lowercase() in it.name.lowercase() }?.let { vm.onFilamentPicked(it.id) }
        "filamentsEdit" -> rows.getOrNull(argument.toInt())?.let { vm.onEditClicked(it.id) }
        "filamentsEditName" -> rows.firstOrNull { argument.lowercase() in it.name.lowercase() }?.let { vm.onEditClicked(it.id) }
        // "filamentsMenuAction:<row index>:<action name>", e.g. "filamentsMenuAction:0:Duplicate" (commas separate commands, so ':' separates the parts).
        "filamentsMenuAction" -> rows.getOrNull(argument.substringBefore(':').toInt())?.let {
            vm.onMenuActionPicked(id = it.id, action = FilamentMenuAction.valueOf(argument.substringAfter(':')))
        }
        "filamentsSwitch" -> vm.onSwitchPromptPicked(SwitchAction.valueOf(argument))
        "slotAdd" -> vm.onAddSlotClicked()
        "mcsTab" -> {
            vm.onSettingsTabTapped()
            kotlinx.coroutines.withTimeoutOrNull(DEBUG_WAIT_MS) { vm.state.first { it.settings?.flush?.loading == false } }
        }
        "mcsTowerSwitch" -> vm.onSettingsTowerSwitchToggled()
        "mcsTowerWidth" -> vm.onSettingsTowerWidthStepped(argument.toInt())
        "mcsTowerWall" -> vm.onSettingsTowerWallTypeSelected(argument)
        "mcsTowerBrim" -> vm.onSettingsTowerBrimStepped(argument.toInt())
        "mcsTowerSettings" -> vm.onSettingsTowerAllSettingsClicked()
        "mcsAuto" -> vm.onFlushAutoChanged(argument == "on")
        "mcsMultiplier" -> vm.onFlushMultiplierStepped(argument.toInt())
        "mcsTable" -> vm.onFlushTableClicked()
        "mcsTableDone" -> vm.onFlushTableDismissed()
        "mcsReset" -> vm.onFlushResetClicked()
        "mcsNozzle" -> vm.onFlushNozzlePicked(argument.toInt())
        "mcsCell" -> vm.onFlushCellTapped(from = argument.substringBefore(':').toInt(), to = argument.substringAfter(':').toInt())
        "mcsEdit" -> vm.onFlushEditChanged(argument)
        "mcsSave" -> vm.onFlushEditSaved()
        "mcsCancel" -> vm.onFlushEditCancelled()
        "proGrant" -> vm.pro = null // ungates this tab's Pro checks and badges (debug only; the paywall view model stays untouched)
        "slotPill" -> vm.onSlotPillTapped(argument.toInt())
        "slotColorOpen" -> vm.onActiveSlotColorClicked()
        "slotColor" -> vm.state.value.tray?.menu?.colors?.getOrNull(argument.toInt())?.let { vm.onSlotColorPicked(it.argb) }
        "slotColorReset" -> vm.onSlotColorReset()
        "filamentsSearchToggle" -> vm.onSearchClicked()
        "slotMove" -> vm.onActiveSlotMoved(argument.toInt())
        "slotRemove" -> vm.onActiveSlotRemoveClicked()
        "slotRemovePick" -> vm.onSlotRemoveReplacementPicked(argument.toInt())
        "slotRemoveCancel" -> vm.onSlotRemovePickerDismissed()
        "filamentsConfirm" -> vm.onConfirm()
        "filamentsConfirmCancel" -> vm.onConfirmDismissed()
        "filamentsUndo" -> vm.onUndoDelete()
        "filamentsToastDismiss" -> vm.onToastDismissed()
    }
}

private suspend fun EditorViewModel.runPrintCommand(command: String) {
    val argument = command.substringAfter(':', "")
    val vm = prints
    if (command.substringBefore(':') == "printsOpen") onTabClicked(Tab.Settings)
    val state = withTimeoutOrNull(DEBUG_WAIT_MS) { vm.state.first { it.loaded } } ?: return
    val rows = state.rows
    when (command.substringBefore(':')) {
        "printsOpen" -> Unit
        "printsAdd" -> vm.onAddClicked()
        "printsAddSearch" -> vm.onSearchChanged(argument)
        "printsAddLayer" -> vm.onLayerHeightPicked(if (argument.equals("All", ignoreCase = true)) "" else argument)
        "printsAddPick" -> vm.state.value.add?.groups?.flatMap { it.models }?.firstOrNull { argument.lowercase() in it.title.lowercase() }?.let { vm.onAddRowPicked(it.id) }
        "printsAddCustom" -> vm.onCustomClicked()
        "printsAddCustomProfile" -> vm.onAddCustomPicked()
        "printsAddCancel" -> vm.onAddCancelled()
        "printsPick" -> rows.getOrNull(argument.toInt())?.let { vm.onPrintProfilePicked(it.id) }
        "printsPickName" -> rows.firstOrNull { argument.lowercase() in it.name.lowercase() }?.let { vm.onPrintProfilePicked(it.id) }
        "printsEdit" -> rows.getOrNull(argument.toInt())?.let { vm.onEditClicked(it.id) }
        "printsEditName" -> rows.firstOrNull { argument.lowercase() in it.name.lowercase() }?.let { vm.onEditClicked(it.id) }
        // "printsMenuAction:<row index>:<action name>", e.g. "printsMenuAction:0:Duplicate" (commas separate commands, so ':' separates the parts).
        "printsMenuAction" -> rows.getOrNull(argument.substringBefore(':').toInt())?.let {
            vm.onMenuActionPicked(id = it.id, action = PrintMenuAction.valueOf(argument.substringAfter(':')))
        }
        "printsSwitch" -> vm.onSwitchPromptPicked(SwitchAction.valueOf(argument))
        "printsConfirm" -> vm.onConfirm()
        "printsConfirmCancel" -> vm.onConfirmDismissed()
        "printsUndo" -> vm.onUndoDelete()
        // "printsNozzleCard:<size id>" picks a size on the Process sheet's Nozzle card (e.g. "0.6"); "printsPlateCard:<text>" a Bed surface option by label.
        "printsNozzleCard" -> vm.onNozzleCardPicked(argument)
        "printsPlateCard" -> vm.state.value.cards?.plate?.options?.firstOrNull { argument.lowercase() in it.label.lowercase() }?.let { vm.onPlateCardPicked(it.id) }
        "printsToastDismiss" -> vm.onToastDismissed()
    }
}

private const val DEBUG_WAIT_MS = 5000L

private fun debugLayerType(name: String) = when (name) {
    "pause" -> de.crysxd.pocketknife.feature.project.LayerItemType.Pause
    "fc" -> de.crysxd.pocketknife.feature.project.LayerItemType.FilamentChange
    else -> de.crysxd.pocketknife.feature.project.LayerItemType.Custom
}

/** One brush dab along the ray (then the stroke ends), as a finger would; brush / slot / mode are the current ones. Debug only. */
private fun EditorViewModel.debugPaintRay(origin: List<Double>, dir: List<Double>) {
    val paint = state.value.canvas.paint ?: return
    onPaintStrokeStep(
        de.crysxd.pocketknife.canvas.CanvasEvent.PaintStep(
            seq = 1,
            mode = paint.mode,
            state = paint.brushState,
            radiusMm = paint.sizeMm / 2.0,
            first = true,
            origin = origin,
            dir = dir,
            camera = origin,
        ),
    )
    onCanvasEvent(de.crysxd.pocketknife.canvas.CanvasEvent.PaintStrokeEnd)
}
