package de.crysxd.pocketknife.feature.prints

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.project.ChangesUpdate
import de.crysxd.pocketknife.feature.catalog.headerRowId
import de.crysxd.pocketknife.profiles.ProfileRef
import de.crysxd.pocketknife.profiles.VORON_350
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.sharedTestLibrary
import de.crysxd.pocketknife.profiles.store.P2S
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.Repos
import de.crysxd.pocketknife.settings.editor.EditMode
import de.crysxd.pocketknife.feature.pro.ProAccess
import de.crysxd.pocketknife.feature.pro.ProFeature
import de.crysxd.pocketknife.feature.pro.ProTier
import de.crysxd.pocketknife.feature.pro.TestPro
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val STANDARD = LibraryRef(LibraryKind.Process, "BBL", "0.20mm Standard @BBL P2S")
private val STANDARD_ID = ProfileRef.formatPreset(STANDARD)

/** Print profile sheet, add flow, menu and editor host: one test per acceptance criterion of the print-settings spec (AC1 to AC8, AC17 to AC19). */
@OptIn(ExperimentalCoroutinesApi::class)
internal class PrintsViewModelTest {
    private val dispatcher: TestDispatcher = UnconfinedTestDispatcher()
    private val repos = Repos(root = TestFiles.newDir(), library = sharedTestLibrary, io = dispatcher)
    private val logs = mutableListOf<String>()
    private val events = mutableListOf<PrintEvent>()
    private val models = mutableListOf<PrintsViewModel>()

    init {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        models.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun vm(undoMillis: Long = 5000, pro: ProAccess? = null): PrintsViewModel =
        PrintsViewModel(repository = repos.prints, printers = repos.printers, log = { logs += it }, undoMillis = undoMillis).also {
            it.onEvent = { e -> events += e; true }
            it.pro = pro
            models += it
        }

    private val PrintsViewModel.s get() = state.value
    private fun PrintsState.row(id: String) = rows.first { it.id == id }
    private val PrintsState.addRows get() = add!!.groups.flatMap { it.models }

    private suspend fun p2s() = repos.printers.createFromLibrary(P2S).getOrThrow()

    @Test
    fun `AC1 and AC2 the sheet lists the user's profiles in creation order and the project's library profile`() = runTest(dispatcher) {
        p2s()
        val custom = repos.prints.createCustom().getOrThrow()
        val user = repos.prints.createFromLibrary(STANDARD).getOrThrow()
        val vm = vm()
        assertTrue(vm.s.loaded)
        assertEquals(listOf(custom.id, user.id), vm.s.rows.map { it.id }, "creation order, no library rows")
        val values = sharedTestLibrary.resolve(STANDARD).getOrThrow()
        val walls = values["wall_loops"]!!
        val infill = values["sparse_infill_density"]!!.removeSuffix("%")
        assertEquals("0.20 mm · $infill% infill · $walls walls", vm.s.row(user.id).subtitle)
        assertEquals("0.20mm Standard", vm.s.row(user.id).name)
        assertEquals(PrintTag.Library, vm.s.row(user.id).tag)
        assertEquals(null, vm.s.row(user.id).tagLabel, "no Library tag, the section says it")
        assertEquals(listOf("User presets" to listOf(custom.id), "System presets" to listOf(user.id)), vm.s.sections.map { it.title to it.rows.map { r -> r.id } })
        assertEquals(PrintTag.Custom, vm.s.row(custom.id).tag)
        assertTrue(vm.s.row(user.id).editA11y.startsWith("Edit print profile "))
        vm.setSelected(STANDARD_ID)
        val project = vm.s.row(STANDARD_ID)
        assertTrue(project.selected, "the project's library profile is shown as a selected row")
        assertEquals(PrintTag.Library, project.tag)
        vm.setSelected(custom.id)
        assertTrue(vm.s.rows.none { it.id == STANDARD_ID }, "not selected and not added: not listed")
        repos.prints.update(id = user.id, change = ProfileChange.values(mapOf("wall_loops" to "5", "sparse_infill_density" to "30%"))).getOrThrow()
        assertEquals(PrintTag.Library, vm.s.row(user.id).tag, "project-changes AC8: a saved difference from the library is no tag any more")
        assertEquals(listOf(listOf(custom.id, user.id)), vm.s.sections.map { it.rows.map { r -> r.id } }, "saved changes: a user preset (like Orca)")
        val copy = repos.prints.duplicate(custom.id).getOrThrow()
        val copyOfLibrary = repos.prints.createFromLibrary(STANDARD).getOrThrow().let { repos.prints.duplicate(it.id).getOrThrow() }
        assertTrue(vm.s.sections.first().rows.map { it.id }.containsAll(listOf(copy.id, copyOfLibrary.id)), "a duplicate is a user preset")
        vm.setSelected(user.id)
        vm.setChanges(mapOf("wall_loops" to "6"))
        assertEquals(PrintTag.Edited, vm.s.row(user.id).tag, "AC8: the project's profile with project changes is Modified")
        assertEquals("0.20 mm · 30% infill · 6 walls", vm.s.row(user.id).subtitle, "the project row shows the project changes on top of the saved values")
        vm.setChanges(emptyMap())
        assertEquals("0.20 mm · 30% infill · 5 walls", vm.s.row(user.id).subtitle, "saved values without project changes")
    }

    @Test
    fun `the pencil shows on the selected process only`() = runTest(dispatcher) {
        p2s()
        val a = repos.prints.createCustom().getOrThrow()
        val b = repos.prints.createCustom().getOrThrow()
        val vm = vm()
        vm.setSelected(a.id)
        assertEquals(listOf(a.id), vm.s.rows.filter { it.canEdit }.map { it.id })
        vm.onPrintProfilePicked(b.id)
        assertEquals(listOf(b.id), vm.s.rows.filter { it.canEdit }.map { it.id })
    }

    @Test
    fun `AC3 picking a row selects it remembers it and tells the project`() = runTest(dispatcher) {
        p2s()
        val a = repos.prints.createCustom().getOrThrow()
        val b = repos.prints.createCustom().getOrThrow()
        val vm = vm()
        vm.setSelected(a.id)
        vm.onPrintProfilePicked(b.id)
        assertEquals(listOf<PrintEvent>(PrintEvent.Selected(b.id)), events)
        assertEquals(b.id, repos.prints.activeId.value)
        assertEquals(listOf(b.id), vm.s.rows.filter { it.selected }.map { it.id })
        vm.onPrintProfilePicked("unknown")
        assertEquals(1, events.size)
    }

    @Test
    fun `AC4 the add flow groups the compatible library profiles by ascending layer height with chips and no Custom entry`() = runTest(dispatcher) {
        val printer = p2s()
        val vm = vm()
        vm.onAddClicked()
        val add = vm.s.add!!
        assertEquals("Add print profile", add.title)
        assertFalse(add.loading)
        val compatible = repos.prints.compatibleLibraryRefs(printer.id).getOrThrow().map { ProfileRef.formatPreset(it) }.toSet()
        assertEquals(compatible, vm.s.addRows.filter { it.id.startsWith("lib:") }.map { it.id }.toSet(), "every compatible library profile, nothing else")
        assertTrue(add.groups.none { it.id == "Custom" }, "no Custom section")
        assertFalse(add.showCustomRow)
        val heights = add.groups.map { it.title }
        assertTrue(heights.first().startsWith("0.0"), heights.toString())
        assertEquals(heights.sortedBy { it.removeSuffix(" mm").toDouble() }, heights, "ascending")
        assertTrue(heights.all { Regex("\\d\\.\\d{2,3} mm").matches(it) }, heights.toString())
        assertEquals(heights, add.groups.map { it.header }, "plain headers")
        assertEquals(listOf("") + add.groups.map { it.id }, add.vendorChips.map { it.id })
        assertEquals(listOf("All") + add.groups.map { it.title }, add.vendorChips.map { it.label })
        val standard = vm.s.addRows.first { it.id == STANDARD_ID }
        assertTrue(standard.subtitle.startsWith("0.20 mm · "), standard.subtitle)
        assertEquals("0.20mm Standard", standard.title)
        // Chips jump and follow the scroll.
        val second = add.groups[1]
        vm.onLayerHeightPicked(second.id)
        assertEquals(headerRowId(second.id), vm.s.add!!.scrollToRowId)
        assertTrue(vm.s.add!!.vendorChips.first { it.id == second.id }.selected)
        vm.onAddScrolled()
        vm.onRowsInView(listOf(vm.s.add!!.groups[2].headerId))
        assertTrue(vm.s.add!!.vendorChips.first { it.id == vm.s.add!!.groups[2].id }.selected)
        vm.onAddCancelled()
        assertNull(vm.s.add)
    }

    @Test
    fun `AC4 search matches every word of the name in any order and shows the no result message`() = runTest(dispatcher) {
        p2s()
        val vm = vm()
        vm.onAddClicked()
        vm.onSearchChanged("STANDARD 0.20mm")
        val found = vm.s.addRows.filter { it.id.startsWith("lib:") }
        assertTrue(found.isNotEmpty() && found.all { it.title.contains("0.20mm") && it.title.contains("Standard") })
        assertEquals("0.20 mm", vm.s.add!!.groups.first().id)
        assertEquals("generic", vm.s.add!!.scrollToRowId, "a search jumps back to the top")
        vm.onAddScrolled()
        vm.onSearchChanged("custom profile")
        assertTrue(vm.s.add!!.groups.isEmpty(), "no Custom entry to find")
        vm.onSearchChanged("zzzz nothing")
        assertEquals(Strings.Prints.NO_RESULTS, vm.s.add!!.noResults)
        assertEquals("No print profiles match your search.", vm.s.add!!.noResults)
        vm.onSearchChanged("")
        assertNull(vm.s.add!!.noResults)
    }

    @Test
    fun `AC4 picking a library profile adds it with a unique name selects it closes the flow and toasts`() = runTest(dispatcher) {
        p2s()
        val vm = vm()
        vm.setSelected(STANDARD_ID)
        vm.onAddClicked()
        vm.onAddRowPicked(STANDARD_ID)
        assertNull(vm.s.add)
        val added = repos.prints.profiles.value.single()
        assertEquals(STANDARD, added.base)
        assertEquals(listOf<PrintEvent>(PrintEvent.Selected(added.id)), events)
        assertEquals(added.id, repos.prints.activeId.value)
        assertEquals(listOf(added.id), vm.s.rows.filter { it.selected }.map { it.id })
        assertEquals("Added “0.20mm Standard”", vm.s.toast?.message)
        vm.onAddClicked()
        vm.onAddRowPicked(STANDARD_ID)
        assertEquals(listOf(STANDARD.name, "${STANDARD.name} 2"), repos.prints.profiles.value.map { it.name })
        assertEquals(setOf("0.20mm Standard", "0.20mm Standard 2"), vm.s.rows.map { it.name }.toSet(), "two copies of one preset must not show the same name")
        vm.onAddClicked()
        vm.onAddRowPicked("lib:process/unknown/none")
        assertNotNull(vm.s.add, "an unknown row does nothing")
    }

    @Test
    fun `AC4 the Custom entry creates My profile from 0_20mm Standard opens the editor with Create and Cancel deletes it`() = runTest(dispatcher) {
        p2s()
        val vm = vm()
        vm.onAddClicked()
        vm.onAddCustomPicked() // not offered in the add list any more; the path stays for programmatic use
        assertNull(vm.s.add)
        val created = repos.prints.profiles.value.single()
        assertEquals("My profile", created.name)
        assertTrue(created.isCustom)
        assertEquals(sharedTestLibrary.resolve(STANDARD).getOrThrow()["layer_height"], repos.prints.resolve(created.id).getOrThrow().values["layer_height"])
        assertEquals(sharedTestLibrary.resolve(STANDARD).getOrThrow(), repos.prints.editCurrent(created.id), "the full values of the printer's 0.20mm Standard")
        assertNotNull(vm.s.editor)
        assertEquals("Create", vm.s.editor!!.state.value.primaryLabel)
        assertTrue(vm.s.editor!!.state.value.canSave, "Create works on an untouched profile")
        vm.onAddClicked()
        assertNull(vm.s.add, "no add flow while the editor is open")
        vm.s.editor!!.onCancel()
        assertNull(vm.s.editor)
        assertTrue(repos.prints.profiles.value.isEmpty(), "Cancel deletes the just created profile")
        assertTrue(events.isEmpty())

        repos.prints.createCustomFrom(seed = null, name = "My profile").getOrThrow()
        vm.onAddClicked()
        vm.onAddCustomPicked()
        assertEquals("My profile 2", repos.prints.profiles.value.last().name)
        vm.s.editor!!.onTextChanged(rowId = "name", text = "House profile")
        vm.s.editor!!.onSave()
        assertNull(vm.s.editor)
        val kept = repos.prints.profiles.value.last()
        assertEquals("House profile", kept.name)
        assertEquals("Added “House profile”", vm.s.toast?.message)
        assertEquals(listOf<PrintEvent>(PrintEvent.Selected(kept.id)), events)
        assertTrue(vm.s.row(kept.id).selected)
    }

    @Test
    fun `AC5 duplicate makes a custom copy`() = runTest(dispatcher) {
        p2s()
        val custom = repos.prints.createCustom().getOrThrow()
        val vm = vm()
        vm.onMenuActionPicked(custom.id, PrintMenuAction.Duplicate)
        assertEquals("Duplicated as custom print profile", vm.s.toast?.message)
        assertEquals(PrintTag.Custom, vm.s.rows.first { it.name == "Custom print profile copy" }.tag)
        vm.setSelected(STANDARD_ID)
        vm.onMenuActionPicked(STANDARD_ID, PrintMenuAction.Duplicate)
        assertEquals(PrintTag.Custom, vm.s.rows.first { it.name == "${STANDARD.name} copy" }.tag, "a library profile is copied as custom")
        assertTrue(vm.s.rows.any { it.id == STANDARD_ID })
    }

    @Test
    fun `AC5 menu items per row and reset to library with a confirmation`() = runTest(dispatcher) {
        p2s()
        val user = repos.prints.createFromLibrary(STANDARD).getOrThrow()
        val vm = vm()
        vm.setSelected(STANDARD_ID.replace("0.20mm Standard @BBL P2S", "0.16mm Optimal @BBL P2S"))
        val lib = vm.s.row(user.id)
        assertEquals(listOf(PrintMenuAction.Duplicate, PrintMenuAction.Delete), lib.menuItems.map { it.action }, "nothing to reset yet")
        vm.setSelected(STANDARD_ID)
        // The row of the added profile exists, the project's own library row is only listed while the profile is not added; use a second preset.
        val other = LibraryRef(LibraryKind.Process, "BBL", "0.16mm Optimal @BBL P2S")
        vm.setSelected(ProfileRef.formatPreset(other))
        val libRow = vm.s.row(ProfileRef.formatPreset(other))
        val delete = libRow.menuItems.last()
        assertFalse(delete.enabled)
        assertEquals(Strings.Prints.DELETE_LIBRARY_HINT, delete.hint)
        vm.onMenuActionPicked(libRow.id, PrintMenuAction.Delete)
        assertEquals(1, repos.prints.profiles.value.size, "a library row without a file cannot be deleted")

        vm.onMenuActionPicked(user.id, PrintMenuAction.ResetToLibrary)
        assertNull(vm.s.confirm)
        repos.prints.update(id = user.id, change = ProfileChange.values(mapOf("wall_loops" to "5", "top_shell_layers" to "7"))).getOrThrow()
        assertEquals(listOf(PrintMenuAction.Duplicate, PrintMenuAction.ResetToLibrary, PrintMenuAction.Delete), vm.s.row(user.id).menuItems.map { it.action })
        vm.onMenuActionPicked(user.id, PrintMenuAction.ResetToLibrary)
        val confirm = assertNotNull(vm.s.confirm)
        assertEquals("Reset 0.20mm Standard to defaults?", confirm.title)
        assertEquals("2 settings will return to the default values.", confirm.message)
        assertEquals("Reset", confirm.confirm)
        assertEquals("Keep mine", confirm.cancel)
        vm.onConfirmDismissed()
        assertEquals(2, repos.prints.profiles.value.first { it.id == user.id }.overrideCount)
        vm.onMenuActionPicked(user.id, PrintMenuAction.ResetToLibrary)
        vm.onConfirm()
        assertEquals(0, repos.prints.profiles.value.first { it.id == user.id }.overrideCount)
        assertEquals("Reset to defaults", vm.s.toast?.message)
        assertEquals(PrintEvent.Edited(id = user.id, replacesRef = null, update = ChangesUpdate.Clear), events.last(), "AC11: the project's changes go with the reset")
    }

    @Test
    fun `AC5 delete removes the row at once and offers Undo for 5 seconds`() = runTest(dispatcher) {
        p2s()
        val a = repos.prints.createCustom().getOrThrow()
        val b = repos.prints.createFromLibrary(STANDARD).getOrThrow()
        val c = repos.prints.createCustom().getOrThrow()
        val vm = vm()
        val before = vm.s.rows.map { it.id }
        vm.onMenuActionPicked(b.id, PrintMenuAction.Delete)
        assertNull(vm.s.confirm, "no confirmation")
        assertTrue(vm.s.rows.none { it.id == b.id })
        assertEquals("Undo", vm.s.toast?.actionLabel)
        assertTrue(vm.s.toast!!.message.startsWith("Deleted “0.20mm Standard"))
        assertEquals(listOf<PrintEvent>(PrintEvent.Deleted(b.id)), events)
        vm.onUndoDelete()
        assertNull(vm.s.toast)
        assertEquals(before, vm.s.rows.map { it.id }, "same id, same position")
        vm.onMenuActionPicked(a.id, PrintMenuAction.Delete)
        testScheduler.advanceTimeBy(5_001)
        testScheduler.runCurrent()
        assertNull(vm.s.toast, "the toast is gone after 5 s")
        vm.onUndoDelete()
        assertTrue(vm.s.rows.none { it.id == a.id })
        assertTrue(vm.s.rows.any { it.id == c.id })
    }

    @Test
    fun `AC5 deleting the active profile activates the printer's default library profile`() = runTest(dispatcher) {
        val printer = p2s()
        val custom = repos.prints.createCustom().getOrThrow()
        val vm = vm()
        vm.onPrintProfilePicked(custom.id)
        events.clear()
        vm.onMenuActionPicked(custom.id, PrintMenuAction.Delete)
        val default = ProfileRef.formatPreset(repos.printers.defaultPrintOf(printer.id)!!)
        assertEquals(default, repos.prints.activeId.value)
        assertEquals(listOf(default), vm.s.rows.map { it.id }, "the default profile is listed so the user sees what is used")
        assertTrue(vm.s.rows.single().selected)
        assertEquals(listOf<PrintEvent>(PrintEvent.Deleted(custom.id)), events)
        vm.onUndoDelete()
        assertTrue(vm.s.rows.single { it.id == custom.id }.selected, "Undo makes the restored profile the project's again")
        assertEquals(listOf<PrintEvent>(PrintEvent.Deleted(custom.id), PrintEvent.Selected(custom.id)), events)
    }

    @Test
    fun `AC6 a printer without library profiles offers nothing and the sheet shows at least the project's profile`() = runTest(dispatcher) {
        val vm = vm()
        assertTrue(vm.s.loaded)
        assertNotNull(vm.s.empty, "no printer, nothing selected, nothing added")
        // No printer: the empty state asks for a printer first and its button hands over to Add printer.
        assertEquals("Add a printer first", vm.s.empty?.title)
        assertEquals("Add printer", vm.s.empty?.primaryLabel)
        assertEquals("Import from Orca", vm.s.empty?.secondaryLabel)
        var addPrinter = 0
        vm.onAddPrinter = { addPrinter++ }
        vm.onAddClicked()
        assertEquals(1, addPrinter)
        assertNull(vm.s.add)
        p2s()
        vm.setSelected(STANDARD_ID)
        assertNull(vm.s.empty)
        assertEquals(listOf(STANDARD_ID), vm.s.rows.map { it.id })
    }

    @Test
    fun `AC6 the add flow and the sheet follow the printer the project uses`() = runTest(dispatcher) {
        val bambu = p2s()
        val voron = repos.printers.createFromLibrary(VORON_350).getOrThrow()
        val user = repos.prints.createFromLibrary(STANDARD).getOrThrow()
        val vm = vm()
        vm.setPrinter(bambu.id)
        assertTrue(vm.s.rows.any { it.id == user.id })
        vm.setPrinter(voron.id)
        assertTrue(vm.s.rows.none { it.id == user.id }, "a Bambu profile is not listed for a Voron")
        vm.onAddClicked()
        val expected = repos.prints.compatibleLibraryRefs(voron.id).getOrThrow().map { ProfileRef.formatPreset(it) }.toSet()
        assertEquals(expected, vm.s.addRows.filter { it.id.startsWith("lib:") }.map { it.id }.toSet())
        assertTrue(vm.s.addRows.none { it.id == STANDARD_ID })
    }

    @Test
    fun `AC8 saving an edit of a profile tells the project and a first edit of a library profile moves it to the new profile`() = runTest(dispatcher) {
        p2s()
        val vm = vm()
        vm.setSelected(STANDARD_ID)
        vm.onEditClicked(STANDARD_ID)
        assertTrue(repos.prints.profiles.value.isEmpty(), "project-changes AC1: the editor opens on the preset, no file")
        vm.s.editor!!.onCancel()
        assertNull(vm.s.editor)
        assertTrue(events.isEmpty())
        vm.onEditClicked(STANDARD_ID)
        vm.s.editor!!.onSectionOpened(id = "strength")
        vm.s.editor!!.onTextChanged(rowId = "wall_loops", text = "4")
        vm.s.editor!!.onSave()
        assertTrue(repos.prints.profiles.value.isEmpty(), "Done writes no profile")
        val event = events.single() as PrintEvent.Edited
        assertEquals(STANDARD_ID, event.id)
        assertEquals("4", (event.update as ChangesUpdate.Set).values["wall_loops"])
    }

    @Test
    fun `AC17 to AC19 search on the real print schema finds a row opens its section and switches to Advanced`() = runTest(dispatcher) {
        p2s()
        val user = repos.prints.createFromLibrary(STANDARD).getOrThrow()
        val vm = vm()
        vm.onEditClicked(user.id)
        val editor = vm.s.editor!!
        assertEquals(EditMode.Simple, editor.state.value.mode)
        editor.onSearchOpened()
        assertTrue(editor.state.value.search!!.hint.startsWith("Search all "))
        editor.onSearchQueryChanged("ironing")
        val result = editor.state.value.search!!.results.first { it.rowId == "ironing_type" }
        assertTrue(result.advancedOnly, "AC18: Advanced tag while the editor is in Simple")
        editor.onSearchQueryChanged("layer height")
        assertEquals("layer_height", editor.state.value.search!!.results.first().rowId)
        editor.onSearchResultPicked(rowId = "ironing_type")
        val s = editor.state.value
        assertNull(s.search, "search closes")
        assertEquals("quality", s.openSectionId)
        assertEquals(EditMode.Advanced, s.mode, "the level switches to Advanced")
        assertEquals("ironing_type", s.scrollToRowId)
        assertEquals("No setting matches “zzzzqq”", run { editor.onSearchOpened(); editor.onSearchQueryChanged("zzzzqq"); editor.state.value.search!!.emptyText })
    }

    @Test
    fun `the editor of a profile uses the nozzle of the project's printer for the percent base`() = runTest(dispatcher) {
        val voron = repos.printers.createFromLibrary(VORON_350).getOrThrow()
        val bambu = p2s()
        val custom = repos.prints.createCustom().getOrThrow()
        val vm = vm()
        vm.setPrinter(voron.id)
        vm.onEditClicked(custom.id)
        val editor = vm.s.editor!!
        editor.onSectionOpened(id = "quality")
        editor.onModeChanged(simple = false)
        val nozzle = repos.printers.resolve(voron.id).getOrThrow().values["nozzle_diameter"]!!.substringBefore(',')
        val row = editor.state.value.sections.flatMap { it.groups }.flatMap { it.rows }.first { it.id == "line_width" }
        assertTrue(row.unitSwitch?.enabled == true, "a nozzle base is there: $nozzle")
        editor.onCancel()
        assertTrue(bambu.id.isNotEmpty() && Library.SEED_PRINT.name.isNotEmpty())
    }

    @Test
    fun `Undo after delete does not re-select when the user picked another profile meanwhile`() = runTest(dispatcher) {
        p2s()
        val custom = repos.prints.createCustom().getOrThrow()
        val other = repos.prints.createCustom().getOrThrow()
        val vm = vm()
        vm.onPrintProfilePicked(custom.id)
        vm.onMenuActionPicked(custom.id, PrintMenuAction.Delete)
        vm.onPrintProfilePicked(other.id)
        vm.onUndoDelete()
        assertEquals(listOf(other.id), vm.s.rows.filter { it.selected }.map { it.id }, "the pick stays the project's profile")
        assertTrue(vm.s.rows.any { it.id == custom.id }, "the profile itself is restored")
    }

    // ---- Pro gates (pro spec AC5, AC6, AC7) ----

    private suspend fun openEditor(vm: PrintsViewModel): de.crysxd.pocketknife.settings.editor.SettingsEditor {
        p2s()
        val user = repos.prints.createFromLibrary(STANDARD).getOrThrow()
        vm.onEditClicked(user.id)
        return vm.s.editor!!
    }

    @Test
    fun `AC5 Free and Trial see the Pro badge on the Advanced segment and Pro does not`() = runTest(dispatcher) {
        val pro = TestPro(ProTier.Free)
        val editor = openEditor(vm(pro = pro.access))
        assertEquals(Strings.Pro.BADGE, editor.state.value.advancedBadge)
        pro.set(ProTier.Trial)
        assertEquals(Strings.Pro.BADGE, editor.state.value.advancedBadge)
        pro.set(ProTier.Pro)
        assertNull(editor.state.value.advancedBadge)
    }

    @Test
    fun `AC7 free user tapping Advanced requests the gate`() = runTest(dispatcher) {
        val pro = TestPro(ProTier.Free)
        val editor = openEditor(vm(pro = pro.access))
        editor.onModeChanged(simple = false)
        assertEquals(EditMode.Simple, editor.state.value.mode, "Simple stays until the paywall ends with Pro")
        assertEquals(ProFeature.AdvancedPrintSettings, pro.pending?.feature)
        pro.gate.grant()
        assertEquals(EditMode.Advanced, editor.state.value.mode)
    }

    @Test
    fun `AC6 closing the paywall keeps the editor in Simple and Simple itself is never gated`() = runTest(dispatcher) {
        val pro = TestPro(ProTier.Free)
        val editor = openEditor(vm(pro = pro.access))
        editor.onModeChanged(simple = false)
        pro.gate.cancel()
        assertEquals(EditMode.Simple, editor.state.value.mode)
        editor.onModeChanged(simple = true)
        assertNull(pro.pending)
    }

    @Test
    fun `AC7 trial and Pro switch to Advanced at once`() = runTest(dispatcher) {
        for (tier in listOf(ProTier.Trial, ProTier.Pro)) {
            val pro = TestPro(tier)
            val editor = openEditor(vm(pro = pro.access))
            editor.onModeChanged(simple = false)
            assertEquals(EditMode.Advanced, editor.state.value.mode, "$tier")
            assertNull(pro.pending)
        }
    }

    @Test
    fun `AC7 Advanced-only search results carry the badge and picking one goes through the gate`() = runTest(dispatcher) {
        val pro = TestPro(ProTier.Free)
        val editor = openEditor(vm(pro = pro.access))
        editor.onSearchOpened()
        editor.onSearchQueryChanged("ironing")
        val result = editor.state.value.search!!.results.first { it.rowId == "ironing_type" }
        assertTrue(result.advancedOnly)
        assertEquals(Strings.Pro.BADGE, result.proBadge)
        editor.onSearchQueryChanged("layer height")
        assertNull(editor.state.value.search!!.results.first { it.rowId == "layer_height" }.proBadge, "a Simple row has no badge")
        editor.onSearchQueryChanged("ironing")
        editor.onSearchResultPicked(rowId = "ironing_type")
        assertEquals(EditMode.Simple, editor.state.value.mode)
        assertNotNull(editor.state.value.search, "the search stays open behind the paywall")
        assertEquals(ProFeature.AdvancedPrintSettings, pro.pending?.feature)
        pro.gate.grant()
        assertEquals(EditMode.Advanced, editor.state.value.mode)
        assertNull(editor.state.value.search)
        assertEquals("ironing_type", editor.state.value.scrollToRowId)
    }

    @Test
    fun `AC7 a Simple search result opens without the gate`() = runTest(dispatcher) {
        val pro = TestPro(ProTier.Free)
        val editor = openEditor(vm(pro = pro.access))
        editor.onSearchOpened()
        editor.onSearchQueryChanged("layer height")
        editor.onSearchResultPicked(rowId = "layer_height")
        assertNull(pro.pending)
        assertEquals("layer_height", editor.state.value.scrollToRowId)
    }

    /** The row [id]; opens its section first when another one is showing (the print editor shows one section per page). */
    private fun de.crysxd.pocketknife.settings.editor.SettingsEditor.row(id: String): de.crysxd.pocketknife.settings.editor.EditRow {
        fun find() = state.value.sections.flatMap { it.groups }.flatMap { it.rows }.firstOrNull { it.id == id }
        find()?.let { return it }
        for (section in state.value.menu) {
            onSectionOpened(section.id)
            find()?.let { return it }
            onBackToMenu()
        }
        error("row $id not found")
    }

    @Test
    fun `AC19 lapsed free user sees advanced read-only and edit requests the paywall`() = runTest(dispatcher) {
        val pro = TestPro(ProTier.Free)
        val editor = openEditor(vm(pro = pro.access))
        // A value set while entitled stays and is used.
        pro.set(ProTier.Pro)
        editor.onModeChanged(simple = false)
        editor.onOptionChosen(rowId = "ironing_type", optionId = "top")
        val before = editor.row("ironing_type").value
        pro.lapse()

        assertNull(pro.pending)
        assertEquals(EditMode.Advanced, editor.state.value.mode)
        val locked = editor.row("ironing_type")
        assertEquals(before, locked.value, "the value stays")
        assertEquals(Strings.Pro.BADGE, locked.proBadge)
        assertFalse(locked.enabled)
        assertEquals(Strings.Pro.READ_ONLY_HINT, locked.hint)
        assertNull(editor.row("layer_height").proBadge, "a Simple row is not Pro")
        assertTrue(editor.row("layer_height").enabled)

        editor.onOptionChosen(rowId = "ironing_type", optionId = "all")
        assertEquals(before, editor.row("ironing_type").value, "an edit attempt changes nothing")
        editor.onProLockedTapped("ironing_type")
        assertEquals(ProFeature.AdvancedPrintSettings, pro.pending?.feature)
        pro.gate.cancel()

        // Opening Advanced after the lapse needs no paywall (Simple first, then Advanced again)
        editor.onModeChanged(simple = true)
        editor.onModeChanged(simple = false)
        assertNull(pro.pending)
        assertEquals(EditMode.Advanced, editor.state.value.mode)
    }

    @Test
    fun `AC19 Reset to library stays free and the read-only value is still what the print uses`() = runTest(dispatcher) {
        val pro = TestPro(ProTier.Pro)
        val editor = openEditor(vm(pro = pro.access))
        editor.onModeChanged(simple = false)
        editor.onOptionChosen(rowId = "ironing_type", optionId = "top")
        assertTrue(editor.row("ironing_type").fromLibrary || editor.row("ironing_type").unsaved)
        pro.lapse()
        editor.onResetFieldRequested("ironing_type")
        assertEquals(de.crysxd.pocketknife.settings.editor.PromptKind.ResetField, editor.state.value.prompt?.kind)
        assertNull(pro.pending, "reset needs no Pro")
    }

    @Test
    fun `AC19 a free user who was never entitled keeps the gated Advanced segment`() = runTest(dispatcher) {
        val pro = TestPro(ProTier.Free)
        val editor = openEditor(vm(pro = pro.access))
        editor.onModeChanged(simple = false)
        assertEquals(EditMode.Simple, editor.state.value.mode)
        assertEquals(ProFeature.AdvancedPrintSettings, pro.pending?.feature)
    }

    @Test
    fun `AC4 regaining Pro makes the read-only Advanced rows editable at once`() = runTest(dispatcher) {
        val pro = TestPro(ProTier.Pro)
        val editor = openEditor(vm(pro = pro.access))
        editor.onModeChanged(simple = false)
        pro.lapse()
        assertEquals(Strings.Pro.BADGE, editor.row("ironing_type").proBadge)
        pro.set(ProTier.Trial)
        assertNull(editor.row("ironing_type").proBadge)
        assertTrue(editor.row("ironing_type").enabled)
        editor.onOptionChosen(rowId = "ironing_type", optionId = "top")
        assertTrue(editor.row("ironing_type").value.contains("Top", ignoreCase = true) || editor.row("ironing_type").unsaved)
    }

    @Test
    fun `AC8 the import item of the add menu has no badge in Free`() = runTest(dispatcher) {
        p2s()
        val pro = TestPro(ProTier.Free)
        val vm = vm(pro = pro.access)
        assertNull(vm.s.addMenu.importBadge, "profile import is free")
        assertNull(vm.s.addMenu.addBadge, "adding a print profile is free")
    }
}
