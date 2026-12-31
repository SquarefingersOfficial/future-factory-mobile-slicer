package de.crysxd.pocketknife.feature.printers

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.project.ChangesUpdate
import de.crysxd.pocketknife.feature.pro.ProAccess
import de.crysxd.pocketknife.feature.pro.ProFeature
import de.crysxd.pocketknife.feature.pro.ProTier
import de.crysxd.pocketknife.feature.pro.TestPro
import de.crysxd.pocketknife.feature.catalog.GENERIC_ROW_ID
import de.crysxd.pocketknife.feature.catalog.headerRowId
import de.crysxd.pocketknife.profiles.VORON_350
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.sharedTestLibrary
import de.crysxd.pocketknife.profiles.store.BAMBU_PLA
import de.crysxd.pocketknife.profiles.store.P2S
import de.crysxd.pocketknife.profiles.store.Repos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** One test per acceptance criterion of the printers spec list and add flow (AC1 to AC11, AC13, AC20). */
@OptIn(ExperimentalCoroutinesApi::class)
class PrintersViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val repos = Repos(root = TestFiles.newDir(), library = sharedTestLibrary, io = dispatcher)
    private val logs = mutableListOf<String>()
    private val events = mutableListOf<PrinterEvent>()
    private val models = mutableListOf<PrintersViewModel>()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        models.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun vm(pro: ProAccess? = null): PrintersViewModel =
        PrintersViewModel(repository = repos.printers, log = { logs += it }).also {
            it.onEvent = { e -> events += e; true }
            it.pro = pro
            models += it
        }

    private val PrintersViewModel.s get() = state.value

    private val voron = VORON_350

    @Test
    fun `AC5 no printer shows the empty state`() = runTest(dispatcher) {
        val vm = vm()
        assertTrue(vm.s.loaded)
        assertEquals(Strings.Printers.EMPTY_TITLE, vm.s.empty?.title)
        assertTrue(vm.s.rows.isEmpty())
        repos.printers.createFromLibrary(voron).getOrThrow()
        assertNull(vm.s.empty)
    }

    @Test
    fun `AC1 rows carry name subtitle selected check and the Modified tag`() = runTest(dispatcher) {
        val a = repos.printers.createFromLibrary(voron).getOrThrow()
        val b = repos.printers.createFromLibrary(P2S).getOrThrow()
        repos.printers.update(id = b.id, change = de.crysxd.pocketknife.profiles.store.ProfileChange.values(mapOf("z_offset" to "0.1"))).getOrThrow()
        val vm = vm()
        // The changed P2S is a user preset (first section), the Voron a system preset.
        val rows = listOf(a.id, b.id).map { id -> vm.s.rows.single { it.id == id } }
        assertEquals(listOf("Voron 2.4 350", "Bambu Lab P2S"), rows.map { it.title })
        assertEquals("350 × 350 × 325 mm", rows[0].subtitle, "nozzle-and-plate AC8: the selected row's nozzle is on its card")
        assertEquals("0.4 mm", rows[0].cards?.nozzle?.value)
        assertTrue(rows[1].subtitle.startsWith("0.4 nozzle · "), "another row keeps the nozzle in its subtitle")
        assertEquals(listOf(true, false), rows.map { it.selected }, "the active printer is selected")
        assertNull(rows[0].modifiedTag)
        assertNull(rows[1].modifiedTag, "project-changes AC8: a saved difference from the library is no tag any more")
        vm.onPrinterPicked(b.id)
        assertEquals(listOf(false, true), listOf(a.id, b.id).map { id -> vm.s.rows.single { it.id == id }.selected })
        assertEquals(b.id, repos.printers.activeId.value, "tap = the active printer (profiles AC11)")
        assertEquals(listOf<PrinterEvent>(PrinterEvent.Selected(b.id)), events)
        vm.setSelected(a.id)
        assertEquals(listOf(true, false), listOf(a.id, b.id).map { id -> vm.s.rows.single { it.id == id }.selected })
    }

    @Test
    fun `AC2 the row menu is part of the row state and always lists Delete`() = runTest(dispatcher) {
        val custom = repos.printers.createCustom().getOrThrow()
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val vm = vm()
        fun actions(id: String) = vm.s.rows.first { it.id == id }.menuItems.map { it.action }
        assertEquals(listOf(PrinterMenuAction.Duplicate, PrinterMenuAction.Delete), actions(custom.id))
        assertEquals(listOf(PrinterMenuAction.Duplicate, PrinterMenuAction.AddOtherNozzle, PrinterMenuAction.Delete), actions(p2s.id))
        repos.printers.update(id = p2s.id, change = de.crysxd.pocketknife.profiles.store.ProfileChange.values(mapOf("z_offset" to "0.1"))).getOrThrow()
        assertEquals(
            listOf(PrinterMenuAction.Duplicate, PrinterMenuAction.AddOtherNozzle, PrinterMenuAction.ResetToLibrary, PrinterMenuAction.Delete),
            actions(p2s.id),
        )
        assertTrue(vm.s.rows.all { r -> r.menuItems.last().let { it.action == PrinterMenuAction.Delete && it.destructive } })
    }

    @Test
    fun `AC3 delete confirms is disabled for the only printer and activates the first remaining`() = runTest(dispatcher) {
        val a = repos.printers.createFromLibrary(voron).getOrThrow()
        val vm = vm()
        val only = vm.s.rows.single().menuItems.single { it.action == PrinterMenuAction.Delete }
        assertFalse(only.enabled)
        assertEquals(Strings.Printers.MENU_DELETE_ONLY, only.label)
        vm.onDeleteRequested(a.id)
        assertNull(vm.s.confirm, "the only printer cannot be deleted")

        val b = repos.printers.createFromLibrary(P2S).getOrThrow()
        vm.onPrinterPicked(b.id)
        events.clear()
        vm.onDeleteRequested(b.id)
        assertEquals("Delete “Bambu Lab P2S”?", vm.s.confirm?.title)
        assertEquals("Projects using it keep working.", vm.s.confirm?.message)
        vm.onConfirmDismissed()
        assertEquals(2, vm.s.rows.size)
        vm.onDeleteRequested(b.id)
        vm.onConfirm()
        assertEquals(listOf(a.id), vm.s.rows.map { it.id })
        assertEquals(a.id, repos.printers.activeId.value)
        assertEquals(listOf<PrinterEvent>(PrinterEvent.Removed(id = b.id, replacementId = a.id)), events)
        assertTrue(vm.s.rows.single().selected)
        assertEquals("Deleted “Bambu Lab P2S”", vm.s.toast?.message)
    }

    @Test
    fun `sections User presets for custom changed or renamed printers and System presets for library printers as added`() = runTest(dispatcher) {
        val plain = repos.printers.createFromLibrary(voron).getOrThrow()
        val changed = repos.printers.createFromLibrary(voron).getOrThrow()
        repos.printers.update(id = changed.id, change = de.crysxd.pocketknife.profiles.store.ProfileChange.values(mapOf("z_offset" to "0.3"))).getOrThrow()
        val custom = repos.printers.createCustom().getOrThrow()
        val vm = vm()
        assertEquals(
            listOf("User presets" to listOf(changed.id, custom.id), "System presets" to listOf(plain.id)),
            vm.s.sections.map { it.title to it.rows.map { r -> r.id } },
        )
        assertEquals(vm.s.sections.flatMap { it.rows }.map { it.id }, vm.s.rows.map { it.id })
    }

    @Test
    fun `AC4 duplicate copies overrides names it copy then copy 2 and selects the copy with a toast`() = runTest(dispatcher) {
        val a = repos.printers.createFromLibrary(voron).getOrThrow()
        repos.printers.update(id = a.id, change = de.crysxd.pocketknife.profiles.store.ProfileChange.values(mapOf("z_offset" to "0.3"))).getOrThrow()
        val vm = vm()
        vm.onDuplicate(a.id)
        val copy = vm.s.rows.single { it.title == "Voron 2.4 350 copy" }
        assertTrue(copy.selected)
        assertEquals(1, repos.printers.profiles.value.first { it.id == copy.id }.overrideCount, "overrides are copied")
        assertEquals("Duplicated as “Voron 2.4 350 copy”", vm.s.toast?.message)
        assertEquals(copy.id, repos.printers.activeId.value)
        vm.onDuplicate(a.id)
        assertTrue(vm.s.rows.any { it.title == "Voron 2.4 350 copy 2" })
        assertEquals(PrinterEvent.Selected(vm.s.rows.last().id), events.last())
    }

    @Test
    fun `AC7 search matches every word independently in any order and the chips list only vendors with matches`() = runTest(dispatcher) {
        val vm = vm()
        vm.onAddClicked()
        vm.onSearchChanged("bambu p2s")
        val a = vm.s.add!!
        assertTrue(a.groups.flatMap { it.models }.any { it.title == "Bambu Lab P2S" })
        vm.onSearchChanged("P2S   BAMBU ")
        assertEquals(a.groups.flatMap { it.models }.map { it.id }, vm.s.add!!.groups.flatMap { it.models }.map { it.id }, "order, case and extra spaces do not matter")
        assertEquals(vm.s.add!!.groups.map { it.id }, vm.s.add!!.vendorChips.drop(1).map { it.id }, "only vendors with matches get chips")
        vm.onSearchChanged("bambu zzzzq")
        assertTrue(vm.s.add!!.groups.isEmpty())
    }

    @Test
    fun `AC7 step 1 searches vendor and model case insensitively and the vendor chips follow the scroll position`() = runTest(dispatcher) {
        val vm = vm()
        vm.onAddClicked()
        val add = vm.s.add!!
        assertEquals(AddStep.Choose, add.step)
        assertFalse(add.loading)
        assertEquals("Step 1 of 3", add.stepLabel, "the longest path, the model is not known yet")
        assertEquals(Strings.Printers.CHIP_ALL, add.vendorChips.first().label)
        assertTrue(add.vendorChips.first().selected)
        assertTrue(add.vendorChips.size > 60, "about 70 vendors")
        assertEquals(Strings.Printers.GENERIC_TITLE, add.genericTitle)
        assertTrue(add.groups.size > 60)
        assertEquals(add.groups.map { it.title }, add.groups.map { it.title }.distinct(), "one group per vendor")

        vm.onSearchChanged("p2S")
        val found = vm.s.add!!.groups.flatMap { it.models }
        assertTrue(found.any { it.title == "Bambu Lab P2S" }, "model search ignores case")
        assertTrue(found.size < 10)
        vm.onSearchChanged("bambulab")
        assertTrue(vm.s.add!!.groups.single().title.equals("Bambulab", ignoreCase = true), "vendor search")
        vm.onSearchChanged("zzzz nothing")
        assertEquals(Strings.Printers.NO_RESULTS, vm.s.add!!.noResults)
        assertTrue(vm.s.add!!.groups.isEmpty())
        vm.onSearchChanged("")
        assertTrue(vm.s.add!!.groups.size > 60, "chips never filter the list")
        assertEquals("Custom", vm.s.add!!.groups.last().id, "Custom is the last section")
        assertEquals("Custom", vm.s.add!!.vendorChips.last().id, "and the last chip")
        vm.onAddScrolled()

        // Tap: selects the chip and asks the UI to jump; scroll reports mid-animation are ignored until the ack.
        vm.onVendorPicked("Voron")
        assertEquals("h:Voron", vm.s.add!!.scrollToRowId)
        assertEquals("Voron", vm.s.add!!.vendorChips.single { it.selected }.id)
        vm.onRowsInView(listOf(GENERIC_ROW_ID))
        assertEquals("Voron", vm.s.add!!.vendorChips.single { it.selected }.id, "report ignored while the jump is pending")
        vm.onAddScrolled()
        assertNull(vm.s.add!!.scrollToRowId)
        assertTrue(vm.s.add!!.groups.size > 60)

        // Scroll reports select the vendor at the top: header, one of its models, or the generic row = All.
        val second = vm.s.add!!.groups[1]
        vm.onRowsInView(listOf(second.models.first().id, vm.s.add!!.groups[2].headerId))
        assertEquals(second.id, vm.s.add!!.vendorChips.single { it.selected }.id)
        vm.onRowsInView(listOf(GENERIC_ROW_ID, vm.s.add!!.groups[0].headerId))
        assertTrue(vm.s.add!!.vendorChips.first().selected)
        vm.onVendorPicked("")
        assertEquals(GENERIC_ROW_ID, vm.s.add!!.scrollToRowId)

        // Search: chips list only vendors with matches, selection resets and the list goes back to the top.
        vm.onAddScrolled()
        vm.onRowsInView(listOf(second.headerId))
        vm.onSearchChanged("p2S")
        val searched = vm.s.add!!
        assertEquals(searched.groups.map { it.id }, searched.vendorChips.drop(1).map { it.id })
        assertTrue(searched.vendorChips.first().selected)
        assertEquals(GENERIC_ROW_ID, searched.scrollToRowId)
    }

    @Test
    fun `AC7 a library that fails to load offers only the generic printer`() = runTest(dispatcher) {
        val broken = Repos(root = TestFiles.newDir(), library = de.crysxd.pocketknife.profiles.store.unavailableLibrary(), io = dispatcher)
        val vm = PrintersViewModel(repository = broken.printers, log = { logs += it }).also { models += it }
        vm.onAddClicked()
        val add = vm.s.add!!
        assertEquals(Strings.Printers.LIBRARY_FAILED, add.error)
        assertTrue(add.groups.isEmpty() && add.vendorChips.isEmpty())
        assertNull(add.noResults)
    }

    @Test
    fun `AC8 AC9 a model with several nozzles asks for nozzle and plate then creates and selects the printer`() = runTest(dispatcher) {
        val vm = vm()
        vm.onAddClicked()
        vm.onModelPicked("BBL|Bambu Lab P2S")
        var add = vm.s.add!!
        assertEquals(AddStep.Nozzle, add.step)
        assertEquals("Step 2 of 3", add.stepLabel)
        assertEquals(listOf("0.2 mm", "0.4 mm", "0.6 mm", "0.8 mm"), add.nozzles.map { it.label })
        assertEquals(1, add.nozzles.indexOfFirst { it.selected }, "0.4 is the default")
        assertEquals("Standard", add.nozzles[1].hint?.substringBefore(" ·"))
        assertEquals(Strings.Printers.NEXT, add.primaryButton?.label)
        assertTrue(add.backVisible)
        vm.onNozzlePicked("2")
        vm.onAddNext()
        add = vm.s.add!!
        assertEquals(AddStep.Plate, add.step)
        assertEquals("Step 3 of 3", add.stepLabel)
        assertEquals(Strings.Printers.ADD_BUTTON, add.primaryButton?.label)
        assertEquals("Textured PEI Plate", add.plates.single { it.selected }.id, "the model default")
        assertEquals(5, add.plates.size)
        val other = add.plates.first { !it.selected }.id
        vm.onPlatePicked(other)
        vm.onAddBack()
        assertEquals(AddStep.Nozzle, vm.s.add!!.step)
        vm.onAddNext()
        assertEquals(other, vm.s.add!!.plates.single { it.selected }.id, "the pick survives going back")
        vm.onAddNext()
        assertNull(vm.s.add, "returns to the list")
        val row = vm.s.rows.single()
        assertEquals("Bambu Lab P2S", row.title)
        assertTrue(row.selected)
        assertEquals("0.6 mm", row.cards?.nozzle?.value)
        val stored = repos.printers.profiles.value.single()
        assertEquals(other, stored.defaultPlate)
        assertEquals(LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab P2S 0.6 nozzle"), stored.base)
        assertEquals("Bambu Lab P2S added", vm.s.toast?.message)
        assertEquals(PrinterEvent.Selected(stored.id), events.single())
    }

    @Test
    fun `AC8 a model with one nozzle and one plate choice is created at once`() = runTest(dispatcher) {
        val vm = vm()
        vm.onAddClicked()
        val single = vm.s.add!!.groups.flatMap { it.models }.first { it.subtitle.count { c -> c == ',' } == 0 && !it.subtitle.contains(",") }
        // "0.4 mm nozzle" (one size) and no plate choice unless the model is multi plate.
        vm.onModelPicked(single.id)
        val add = vm.s.add
        if (add != null) {
            assertEquals(AddStep.Plate, add.step, "only a plate choice is left")
            assertEquals("Step 2 of 2", add.stepLabel)
            vm.onAddNext()
        }
        assertNull(vm.s.add)
        assertEquals(1, vm.s.rows.size)
    }

    @Test
    fun `AC10 Add with other nozzle starts at step 2 and marks the existing size`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val vm = vm()
        vm.onAddOtherNozzle(p2s.id)
        val add = vm.s.add!!
        assertEquals(AddStep.Nozzle, add.step)
        assertFalse(add.backVisible, "no way back to the model list")
        assertEquals("Step 1 of 2", add.stepLabel)
        assertEquals(listOf(null, Strings.Printers.ALREADY_ADDED, null, null), add.nozzles.map { it.alreadyAdded })
        assertEquals(1, add.nozzles.indexOfFirst { it.selected })
        vm.onAddNext()
        vm.onAddNext()
        assertEquals(listOf("Bambu Lab P2S", "Bambu Lab P2S 2"), vm.s.rows.map { it.title }, "a second copy is allowed and named by the rule")
    }

    @Test
    fun `AC11 a generic printer is a custom printer and opens the editor on it`() = runTest(dispatcher) {
        val vm = vm()
        vm.onAddClicked()
        // The top "Custom" row opens a sheet with the library's generic presets (the same model rows as the Custom section at the end).
        vm.onCustomClicked()
        assertNotNull(vm.s.add)
        val picker = assertNotNull(vm.s.add!!.catalog().customPicker)
        assertEquals("Custom", vm.s.add!!.groups.last().id)
        assertTrue(picker.rows.size >= 6, "all generic presets")
        assertEquals(vm.s.add!!.groups.last().models, picker.rows)
        vm.onCustomPickerDismissed()
        assertNull(vm.s.add!!.catalog().customPicker)
        assertTrue(vm.s.rows.isEmpty())
        vm.onGenericPicked()
        assertNull(vm.s.add)
        val row = vm.s.rows.single()
        assertEquals(Strings.CUSTOM_PRINTER_NAME, row.title)
        assertTrue(row.selected)
        assertNotNull(vm.s.editor, "the editor is open on the new printer")
        assertTrue(repos.printers.profiles.value.single().isCustom)
    }

    @Test
    fun `adding a printer while the project's printer has changes asks first and the generic editor opens after Discard`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val vm = vm()
        vm.setSelected(p2s.id)
        vm.setChanges(mapOf("retraction_length" to "2.5"))
        vm.onAddClicked()
        vm.onGenericPicked()
        assertNotNull(vm.s.switchPrompt)
        assertNull(vm.s.editor, "no editor before the answer")
        assertEquals(p2s.id, vm.s.rows.single { it.selected }.id)
        vm.onSwitchPromptPicked(de.crysxd.pocketknife.feature.project.SwitchAction.Discard)
        assertNull(vm.s.switchPrompt)
        assertNotNull(vm.s.editor)
        assertEquals(Strings.CUSTOM_PRINTER_NAME, vm.s.rows.single { it.selected }.title)
    }

    @Test
    fun `AC13 reset to library asks first and drops the overrides`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        repos.printers.update(id = p2s.id, change = de.crysxd.pocketknife.profiles.store.ProfileChange.values(mapOf("z_offset" to "0.1", "retraction_length" to "3"))).getOrThrow()
        val vm = vm()
        vm.onMenuActionPicked(id = p2s.id, action = PrinterMenuAction.ResetToLibrary)
        assertEquals("Reset Bambu Lab P2S to default?", vm.s.confirm?.title)
        assertEquals("2 settings will return to the default values.", vm.s.confirm?.message)
        assertEquals(2, repos.printers.profiles.value.single().overrideCount, "nothing changes before the confirm")
        vm.onConfirmDismissed()
        assertEquals(2, repos.printers.profiles.value.single().overrideCount)
        vm.onResetToLibraryRequested(p2s.id)
        vm.onConfirm()
        assertEquals(0, repos.printers.profiles.value.single().overrideCount)
        assertNull(vm.s.rows.single().modifiedTag)
        assertEquals(Strings.Printers.RESET_DONE, vm.s.toast?.message)
        assertEquals(PrinterEvent.Edited(id = p2s.id, fromGcodeError = false, update = ChangesUpdate.Clear), events.last(), "AC11: the project's changes go with the reset")
        // A printer without overrides (or a custom one) has nothing to reset.
        vm.onResetToLibraryRequested(p2s.id)
        assertNull(vm.s.confirm)
    }

    @Test
    fun `AC20 saving the editor closes it shows the toast and reports the edit`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val vm = vm()
        vm.onEditClicked(p2s.id)
        val editor = assertNotNull(vm.s.editor)
        assertEquals("Bambu Lab P2S", editor.state.value.title)
        editor.onTextChanged(rowId = "retract_len", text = "2.5")
        editor.onSave()
        assertNull(vm.s.editor, "the host drops the closed editor")
        val event = events.last() as PrinterEvent.Edited
        assertEquals(p2s.id, event.id)
        assertTrue((event.update as ChangesUpdate.Set).values["retraction_length"]!!.startsWith("2.5"), "Done hands the change to the project, the profile is untouched")
        assertEquals(0, repos.printers.profiles.value.single().overrideCount)
        vm.setSelected(p2s.id)
        vm.setChanges(mapOf("retraction_length" to "2.5"))
        assertEquals(Strings.Changes.MODIFIED, vm.s.rows.single().modifiedTag)
        // Cancel without changes: no toast, no event.
        events.clear()
        vm.onToastShown()
        vm.onEditClicked(p2s.id)
        vm.s.editor!!.onCancel()
        assertNull(vm.s.editor)
        assertNull(vm.s.toast)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `a printer G-code key opens the editor on that field and unknown keys do not`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val vm = vm()
        assertTrue(vm.isPrinterGcodeKey("machine_start_gcode"))
        assertFalse(vm.isPrinterGcodeKey("filament_start_gcode"))
        vm.onEditGcodeClicked(id = p2s.id, configKey = "filament_start_gcode")
        assertNull(vm.s.editor)
        vm.onEditGcodeClicked(id = p2s.id, configKey = "layer_change_gcode")
        val state = assertNotNull(vm.s.editor).state.value
        assertNotNull(state.gcode, "the G-code editor is open")
    }

    @Test
    fun `carry-over a the add flow logs how long it took to open`() = runTest(dispatcher) {
        val vm = vm()
        vm.onAddClicked()
        val line = logs.single { it.startsWith("PK_TIMING printerAddOpen ") }
        assertTrue(line.removePrefix("PK_TIMING printerAddOpen ").toLong() >= 0)
        vm.onAddCancelled()
        vm.onAddClicked()
        assertEquals(1, logs.count { it.startsWith("PK_TIMING printerAddOpen") }, "logged once per view model")
    }

    @Test
    fun `AC6 only printers lose the nozzle suffix and the filament library is untouched`() = runTest(dispatcher) {
        assertEquals("Bambu PLA Basic @BBL P2S", repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow().name)
    }

    // ---- Pro gates (pro spec AC5, AC6, AC8, AC10a) ----

    @Test
    fun `AC10a the first printer is free and Add printer then opens at once`() = runTest(dispatcher) {
        val pro = TestPro(ProTier.Free, canAddPrinter = true)
        val vm = vm(pro.access)
        assertNull(vm.s.addMenu.addBadge, "no badge on Add printer while no printer model exists")
        vm.onAddClicked()
        assertNotNull(vm.s.add)
        assertNull(pro.pending)
    }

    @Test
    fun `AC10a Free with one printer model asks the gate for Add printer and opens after Pro`() = runTest(dispatcher) {
        repos.printers.createFromLibrary(voron).getOrThrow()
        val pro = TestPro(ProTier.Free, canAddPrinter = false)
        val vm = vm(pro.access)
        assertEquals(Strings.Pro.BADGE, vm.s.addMenu.addBadge)
        vm.onAddClicked()
        assertNull(vm.s.add, "the add flow does not open behind the paywall")
        assertEquals(ProFeature.MultiplePrinters, pro.pending?.feature)
        pro.gate.grant()
        assertNotNull(vm.s.add)
    }

    @Test
    fun `AC10a closing the paywall leaves the printer list as it was`() = runTest(dispatcher) {
        repos.printers.createFromLibrary(voron).getOrThrow()
        val pro = TestPro(ProTier.Free, canAddPrinter = false)
        val vm = vm(pro.access)
        vm.onAddClicked()
        pro.gate.cancel()
        assertNull(vm.s.add)
        assertEquals(1, vm.s.rows.size)
    }

    @Test
    fun `AC10a add with other nozzle is free`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val pro = TestPro(ProTier.Free, canAddPrinter = false)
        val vm = vm(pro.access)
        vm.onAddOtherNozzle(p2s.id)
        assertEquals(AddStep.Nozzle, vm.s.add!!.step)
        assertNull(pro.pending)
    }

    @Test
    fun `AC10a printer Duplicate is free`() = runTest(dispatcher) {
        val a = repos.printers.createFromLibrary(voron).getOrThrow()
        val pro = TestPro(ProTier.Free, canAddPrinter = false)
        val vm = vm(pro.access)
        vm.onDuplicate(a.id)
        assertEquals(2, vm.s.rows.size)
        assertNull(pro.pending)
    }

    @Test
    fun `AC5 the badge shows on Add printer for a trial with a printer and never for Pro`() = runTest(dispatcher) {
        repos.printers.createFromLibrary(voron).getOrThrow()
        val pro = TestPro(ProTier.Trial)
        val vm = vm(pro.access)
        assertEquals(Strings.Pro.BADGE, vm.s.addMenu.addBadge)
        assertNull(vm.s.addMenu.importBadge, "profile import is free")
        vm.onAddClicked()
        assertNotNull(vm.s.add, "a trial adds printers without a paywall")
        assertNull(pro.pending)
        pro.set(ProTier.Pro)
        assertNull(vm.s.addMenu.addBadge)
        assertNull(vm.s.addMenu.importBadge)
    }

    // ---- Lapse: locked printers (AC18, AC20) ----

    @Test
    fun `AC18 locked rows carry the badge and the lock and keep a readable name`() = runTest(dispatcher) {
        val a = repos.printers.createFromLibrary(voron).getOrThrow()
        val b = repos.printers.createFromLibrary(P2S).getOrThrow()
        val pro = TestPro(ProTier.Free)
        pro.lockPrinters(setOf(b.id))
        val vm = vm(pro.access)
        val kept = vm.s.rows.first { it.id == a.id }
        val locked = vm.s.rows.first { it.id == b.id }
        assertFalse(kept.locked)
        assertNull(kept.proBadge)
        assertTrue(locked.locked)
        assertEquals(Strings.Pro.BADGE, locked.proBadge)
        assertEquals(b.name, locked.title)
        assertEquals(Strings.Pro.LOCKED_A11Y, locked.lockedA11y)
        // Pro / Trial again: the locks vanish at once (AC4)
        pro.set(ProTier.Trial)
        assertTrue(vm.s.rows.none { it.locked })
    }

    @Test
    fun `AC18 locked printer cannot be selected and its tap opens the paywall`() = runTest(dispatcher) {
        val a = repos.printers.createFromLibrary(voron).getOrThrow()
        val b = repos.printers.createFromLibrary(P2S).getOrThrow()
        repos.printers.setActive(a.id)
        val pro = TestPro(ProTier.Free)
        pro.lockPrinters(setOf(b.id))
        val vm = vm(pro.access)
        vm.setSelected(a.id)
        events.clear()
        vm.onPrinterPicked(b.id)
        assertEquals(ProFeature.MultiplePrinters, pro.pending?.feature)
        assertEquals(b.id, pro.pending?.printerId)
        assertEquals(a.id, repos.printers.activeId.value, "the active printer did not change")
        assertTrue(events.none { it is PrinterEvent.Selected })
        // an unlocked printer is picked without the paywall
        pro.gate.cancel()
        vm.onPrinterPicked(a.id)
        assertNull(pro.pending)
    }

    @Test
    fun `AC18 after Pro the tapped locked printer is picked`() = runTest(dispatcher) {
        val a = repos.printers.createFromLibrary(voron).getOrThrow()
        val b = repos.printers.createFromLibrary(P2S).getOrThrow()
        repos.printers.setActive(a.id)
        val pro = TestPro(ProTier.Free)
        pro.lockPrinters(setOf(b.id))
        val vm = vm(pro.access)
        vm.onPrinterPicked(b.id)
        pro.set(ProTier.Pro)
        pro.gate.grant()
        assertEquals(b.id, repos.printers.activeId.value)
    }

    @Test
    fun `AC18 edit duplicate and other nozzle of a locked printer ask the paywall but Delete stays`() = runTest(dispatcher) {
        val a = repos.printers.createFromLibrary(voron).getOrThrow()
        val b = repos.printers.createFromLibrary(P2S).getOrThrow()
        val pro = TestPro(ProTier.Free)
        pro.lockPrinters(setOf(b.id))
        val vm = vm(pro.access)
        assertEquals(listOf(PrinterMenuAction.Delete), vm.s.rows.first { it.id == b.id }.menuItems.map { it.action })
        assertTrue(vm.s.rows.first { it.id == a.id }.menuItems.size > 1)

        vm.onEditClicked(b.id)
        assertNull(vm.s.editor)
        assertEquals(ProFeature.MultiplePrinters, pro.pending?.feature)
        pro.gate.cancel()
        vm.onDuplicate(b.id)
        assertEquals(2, vm.s.rows.size, "no copy of a locked printer")
        assertNotNull(pro.pending)
        pro.gate.cancel()
        vm.onAddOtherNozzle(b.id)
        assertNull(vm.s.add)
        assertNotNull(pro.pending)
        pro.gate.cancel()

        vm.onMenuActionPicked(b.id, PrinterMenuAction.Delete)
        assertNull(pro.pending)
        assertNotNull(vm.s.confirm, "a locked printer can still be deleted")
    }

    @Test
    fun `AC20 the project's own locked printer stays listed and selected`() = runTest(dispatcher) {
        val a = repos.printers.createFromLibrary(voron).getOrThrow()
        val b = repos.printers.createFromLibrary(P2S).getOrThrow()
        val pro = TestPro(ProTier.Free)
        pro.lockPrinters(setOf(b.id))
        val vm = vm(pro.access)
        vm.setSelected(b.id)
        val row = vm.s.rows.first { it.id == b.id }
        assertTrue(row.selected)
        assertTrue(row.locked)
        assertNotNull(vm.s.rows.firstOrNull { it.id == a.id })
    }

    @Test
    fun `AC5 an empty printer list has no badge on Add printer and Import has none in Free`() = runTest(dispatcher) {
        val vm = vm(TestPro(ProTier.Free, canAddPrinter = true).access)
        assertNull(vm.s.addMenu.addBadge)
        assertNull(vm.s.addMenu.importBadge, "profile import is free")
    }
}
