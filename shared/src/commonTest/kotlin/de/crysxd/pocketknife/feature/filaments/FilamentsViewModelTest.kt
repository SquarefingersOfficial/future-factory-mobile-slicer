package de.crysxd.pocketknife.feature.filaments

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.project.ChangesUpdate
import de.crysxd.pocketknife.feature.catalog.headerRowId
import de.crysxd.pocketknife.profiles.ProfileRef
import de.crysxd.pocketknife.profiles.VORON_350
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.sharedTestLibrary
import de.crysxd.pocketknife.feature.project.SwitchAction
import de.crysxd.pocketknife.profiles.store.BAMBU_PLA
import de.crysxd.pocketknife.profiles.store.P2S
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.Repos
import de.crysxd.pocketknife.settings.editor.EditRow
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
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

private val BAMBU_PLA_ID = ProfileRef.formatPreset(BAMBU_PLA)
private val SEED_ID = ProfileRef.formatPreset(Library.SEED_FILAMENT)

@OptIn(ExperimentalCoroutinesApi::class)
internal abstract class FilamentsTestBase(protected val dispatcher: TestDispatcher) {
    protected val repos = Repos(root = TestFiles.newDir(), library = sharedTestLibrary, io = dispatcher)
    protected val logs = mutableListOf<String>()
    protected val events = mutableListOf<FilamentEvent>()
    private val models = mutableListOf<FilamentsViewModel>()

    init {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        models.forEach { it.close() }
        Dispatchers.resetMain()
    }

    protected fun vm(currency: String = "€", undoMillis: Long = 5000, visible: Boolean = false): FilamentsViewModel =
        FilamentsViewModel(repository = repos.filaments, printers = repos.printers, log = { logs += it }, currency = currency, undoMillis = undoMillis, startVisible = visible).also {
            it.onEvent = { e -> events += e; true }
            models += it
        }

    protected val FilamentsViewModel.s get() = state.value
    protected fun FilamentsState.row(id: String) = rows.first { it.id == id }
    protected fun FilamentsState.byName(name: String) = rows.first { it.name == name }
    protected val FilamentsState.addRows get() = add!!.groups.flatMap { it.models }
}

/** Filament sheet, add flow, menu and editor host: one test per acceptance criterion of the filaments spec (AC1 to AC7, AC10, AC20, AC21). */
@OptIn(ExperimentalCoroutinesApi::class)
internal class FilamentsViewModelTest : FilamentsTestBase(UnconfinedTestDispatcher()) {
    private suspend fun p2s() = repos.printers.createFromLibrary(P2S).getOrThrow()

    private fun SettingsEditor.allRows(): List<EditRow> {
        onSectionOpened(id = state.value.menu.first().id)
        return state.value.sections.flatMap { it.groups }.flatMap { it.rows }
    }

    @Test
    fun `AC1 the sheet lists only the user's filaments with a type temp bed subtitle and the project's library filament`() = runTest(dispatcher) {
        val printer = p2s()
        val custom = repos.filaments.createCustom().getOrThrow()
        val user = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
        val vm = vm(visible = true)
        val s = vm.s
        assertTrue(s.loaded)
        assertEquals(listOf(custom.id, user.id), s.rows.map { it.id }, "the user's filaments in creation order, no library rows, no groups")
        val row = s.row(user.id)
        assertEquals("Bambu PLA Basic", row.name.substringBefore(" @"))
        val values = sharedTestLibrary.resolve(BAMBU_PLA).getOrThrow()
        val bed = values[de.crysxd.pocketknife.settings.filament.FilamentSchema.plateOf(printer.defaultPlate).otherKey]!!.substringBefore(',')
        assertEquals("PLA · ${values["nozzle_temperature"]!!.substringBefore(',')} °C · $bed °C", row.subtitle)
        assertEquals(FilamentTag.Library, row.tag)
        assertEquals(null, row.tagLabel, "no Library tag, the section says it")
        assertEquals(listOf("User presets" to listOf(custom.id), "System presets" to listOf(user.id)), s.sections.map { it.title to it.rows.map { r -> r.id } })
        assertEquals(FilamentTag.Custom, s.row(custom.id).tag)
        assertTrue(row.colourHex.matches(Regex("#[0-9A-F]{6}")))
        assertFalse(s.resolving)
        assertTrue(row.editA11y.startsWith("Edit filament "))

        // The project's filament is a library ref that was not added: shown, selected, with its bed temperature resolved.
        vm.setSelected(SEED_ID)
        val seed = vm.s.row(SEED_ID)
        assertTrue(seed.selected)
        assertEquals("Generic PLA", seed.name)
        assertEquals(FilamentTag.Library, seed.tag)
        assertTrue(seed.subtitle.endsWith(" °C") && !seed.subtitle.contains("–"), seed.subtitle)
        assertEquals(listOf(SEED_ID), vm.s.rows.filter { it.selected }.map { it.id })
        vm.setSelected(custom.id)
        assertTrue(vm.s.rows.none { it.id == SEED_ID }, "not selected and not added: not listed")
    }

    @Test
    fun `the pencil shows on the selected filament only`() = runTest(dispatcher) {
        p2s()
        val custom = repos.filaments.createCustom().getOrThrow()
        val user = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
        val vm = vm()
        vm.setSelected(custom.id)
        assertEquals(listOf(custom.id), vm.s.rows.filter { it.canEdit }.map { it.id })
        vm.setSelected(user.id)
        assertEquals(listOf(user.id), vm.s.rows.filter { it.canEdit }.map { it.id })
    }

    @Test
    fun `AC1b the sheet search filters the rows by every word and says when nothing matches`() = runTest(dispatcher) {
        p2s()
        val custom = repos.filaments.createCustom().getOrThrow()
        val user = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
        val vm = vm(visible = true)
        assertNull(vm.s.search, "the field opens from the search button")
        vm.onSearchClicked()
        assertEquals("", vm.s.search!!.query)
        assertNull(vm.s.search!!.noResults)
        vm.onSheetSearchChanged("pla bambu")
        assertEquals(listOf(user.id), vm.s.rows.map { it.id }, "every word, any order, name + vendor + type")
        assertEquals(listOf(user.id), vm.s.sections.flatMap { it.rows }.map { it.id })
        vm.onSheetSearchChanged("nothing like this")
        assertTrue(vm.s.rows.isEmpty())
        assertNull(vm.s.empty, "no match is not the empty state")
        assertEquals("No filaments match your search.", vm.s.search!!.noResults)
        vm.onSheetSearchChanged("")
        assertEquals(setOf(custom.id, user.id), vm.s.rows.map { it.id }.toSet())
        vm.onSheetSearchChanged("bambu")
        vm.onSearchClicked()
        assertNull(vm.s.search, "the button closes the field")
        assertEquals(2, vm.s.rows.size, "closing the field clears the text")
        vm.onSearchClicked()
        vm.onSheetSearchChanged("bambu")
        vm.setVisible(false)
        assertNull(vm.s.search, "closing the sheet closes the search")
        assertEquals(2, vm.s.rows.size)
    }

    @Test
    fun `AC1b type chips list the materials in the sheet and filter it`() = runTest(dispatcher) {
        p2s()
        val pla = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
        val petg = repos.filaments.createCustom().getOrThrow()
        repos.filaments.update(id = petg.id, change = ProfileChange.values(mapOf("filament_type" to "PETG-CF"))).getOrThrow()
        val vm = vm(visible = true)
        assertEquals(listOf("All", "PETG", "PLA"), vm.s.typeChips.map { it.label }, "most rows first, then by name; PETG-CF counts as PETG")
        assertTrue(vm.s.typeChips.first().selected)
        vm.onTypeChipPicked("PETG")
        assertEquals(listOf(petg.id), vm.s.rows.map { it.id })
        assertTrue(vm.s.typeChips.single { it.id == "PETG" }.selected)
        vm.onTypeChipPicked("")
        assertEquals(setOf(pla.id, petg.id), vm.s.rows.map { it.id }.toSet())
        repos.filaments.update(id = petg.id, change = ProfileChange.values(mapOf("filament_type" to "PLA"))).getOrThrow()
        assertTrue(vm(visible = true).s.typeChips.isEmpty(), "one material: no chips")
    }

    @Test
    fun `AC1 an edited library filament shows the edited tag`() = runTest(dispatcher) {
        p2s()
        val user = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
        val vm = vm()
        assertEquals(FilamentTag.Library, vm.s.row(user.id).tag, "a user file without changes is not modified")
        repos.filaments.update(id = user.id, change = ProfileChange.values(mapOf("filament_cost" to "40"))).getOrThrow()
        assertEquals(FilamentTag.Library, vm.s.row(user.id).tag, "project-changes AC8: a saved difference from the library is no tag any more")
        vm.setSelected(user.id)
        vm.setChanges(mapOf("filament_cost" to "45"))
        assertEquals(FilamentTag.Edited, vm.s.row(user.id).tag, "AC8: the project's filament with project changes is Modified")
        assertEquals("Modified", vm.s.row(user.id).tagLabel)
        repos.filaments.update(id = user.id, change = ProfileChange.values(mapOf("nozzle_temperature" to "210"))).getOrThrow()
        assertTrue(vm.s.row(user.id).subtitle.startsWith("PLA · 210 °C"), vm.s.row(user.id).subtitle)
    }

    @Test
    fun `two copies of one preset show different names and adding with project changes asks first`() = runTest(dispatcher) {
        p2s()
        val vm = vm(visible = true)
        vm.onAddClicked()
        vm.onAddFilamentPicked(BAMBU_PLA_ID)
        vm.onAddClicked()
        vm.onAddFilamentPicked(BAMBU_PLA_ID)
        val names = vm.s.rows.map { it.name }
        assertEquals(names.distinct(), names, "two copies of one preset must not show the same name: $names")
        assertNull(vm.s.switchPrompt)
        vm.setChanges(mapOf("filament_cost" to "45"))
        vm.onAddClicked()
        vm.onAddFilamentPicked(BAMBU_PLA_ID)
        assertNotNull(vm.s.switchPrompt, "the selected filament has changes: Transfer / Discard / Cancel first")
        val before = repos.filaments.activeId.value
        vm.onSwitchPromptPicked(SwitchAction.Cancel)
        assertEquals(before, repos.filaments.activeId.value)
        assertEquals(3, repos.filaments.profiles.value.size)
    }

    @Test
    fun `AC2 the add flow lists the compatible library filaments by vendor with Unknown and Custom last and vendor chips only`() = runTest(dispatcher) {
        val printer = p2s()
        val custom = repos.filaments.createCustom().getOrThrow()
        repos.filaments.update(id = custom.id, change = ProfileChange.values(mapOf("filament_vendor" to "(Undefined)"))).getOrThrow()
        val vm = vm(visible = true)
        assertNull(vm.s.add)
        vm.onAddClicked()
        val add = vm.s.add!!
        assertEquals("Add filament", add.title)
        assertFalse(add.loading)
        val compatible = repos.filaments.compatibleLibraryRefs(printer.id).getOrThrow().map { ProfileRef.formatPreset(it) }.toSet()
        val libraryRows = vm.s.addRows.filter { it.id.startsWith("lib:") }
        assertEquals(compatible, libraryRows.map { it.id }.toSet(), "every compatible library filament, nothing else, also those already added")
        assertTrue(libraryRows.none { it.id.contains("Creality") })
        assertEquals("Custom", add.groups.last().id, "the Custom section is last")
        assertEquals(Strings.Filaments.CUSTOM_TITLE.uppercase(), add.groups.last().header)
        val vendors = add.groups.dropLast(1).map { it.title }
        if (Strings.Filaments.UNKNOWN_VENDOR in vendors) assertEquals(Strings.Filaments.UNKNOWN_VENDOR, vendors.last())
        val named = vendors.filter { it != Strings.Filaments.UNKNOWN_VENDOR }.map { it.lowercase() }
        assertEquals(named.sorted(), named, "vendors sorted")
        assertEquals(listOf("") + add.groups.map { it.id }, add.vendorChips.map { it.id }, "All + one chip per vendor, no type chips")
        assertTrue(add.vendorChips.first().selected)
        val bambu = libraryRows.first { it.id == BAMBU_PLA_ID }
        assertEquals("Bambu PLA Basic @BBL P2S", bambu.title, "the same short name twice keeps the suffix")
        val values = sharedTestLibrary.resolve(BAMBU_PLA).getOrThrow()
        assertEquals("PLA · ${values["nozzle_temperature"]!!.substringBefore(',')} °C", bambu.subtitle, "no bed temperature in the add list")
        assertEquals("Custom", add.customTitle)
    }

    @Test
    fun `AC2 search matches every word of name vendor and type in any order and chips jump and follow the scroll`() = runTest(dispatcher) {
        p2s()
        val vm = vm()
        vm.onAddClicked()
        vm.onSearchChanged("BAMBU pla")
        val found = vm.s.addRows.filter { it.id.startsWith("lib:") }
        assertTrue(found.isNotEmpty() && found.all { it.subtitle.startsWith("PLA") })
        assertEquals(found.map { it.id }, run { vm.onSearchChanged("pla   bambu "); vm.s.addRows.filter { it.id.startsWith("lib:") }.map { it.id } }, "order and spaces do not matter")
        assertEquals(vm.s.add!!.groups.map { it.id }, vm.s.add!!.vendorChips.drop(1).map { it.id }, "chips list only vendors with matches")
        assertEquals("generic", vm.s.add!!.scrollToRowId, "a search jumps back to the top")
        vm.onAddScrolled()
        assertNull(vm.s.add!!.scrollToRowId)
        vm.onSearchChanged("custom petg")
        assertEquals(listOf("Custom"), vm.s.add!!.groups.map { it.id })
        assertEquals(listOf("Custom PETG", "Custom PETG-CF"), vm.s.addRows.map { it.title }, "words match as substrings")
        vm.onSearchChanged("zzzz nothing")
        assertEquals(Strings.Filaments.NO_RESULTS, vm.s.add!!.noResults)
        vm.onSearchChanged("")
        assertNull(vm.s.add!!.noResults)
        val second = vm.s.add!!.groups[1]
        vm.onVendorPicked(second.id)
        assertEquals(headerRowId(second.id), vm.s.add!!.scrollToRowId)
        assertTrue(vm.s.add!!.vendorChips.first { it.id == second.id }.selected)
        vm.onAddScrolled()
        vm.onRowsInView(listOf(vm.s.add!!.groups[3].headerId))
        assertTrue(vm.s.add!!.vendorChips.first { it.id == vm.s.add!!.groups[3].id }.selected, "the chip follows the vendor in view")
        // The top Custom row opens a sheet with the custom types (no scrolling); the Custom section at the end of the list stays.
        assertNull(vm.s.add!!.customPicker)
        vm.onCustomClicked()
        val picker = assertNotNull(vm.s.add!!.customPicker)
        assertEquals("Custom", picker.title)
        assertEquals(vm.s.add!!.groups.last().models, picker.rows, "the sheet lists the Custom section's entries")
        assertTrue(picker.rows.size > 1)
        vm.onCustomPickerDismissed()
        assertNull(vm.s.add!!.customPicker)
        vm.onCustomClicked()
        vm.onAddRowPicked(picker.rows.first { it.id.endsWith("PETG") }.id)
        assertNull(vm.s.add, "picking an option creates the custom filament like the section row does")
        assertNotNull(vm.s.editor)
    }

    @Test
    fun `AC2 a search narrows the list but not the Custom sheet`() = runTest(dispatcher) {
        val vm = vm()
        vm.onAddClicked()
        vm.onSearchChanged("bambu")
        vm.onCustomClicked()
        assertTrue(vm.s.add!!.customPicker!!.rows.size > 1)
        vm.onAddCancelled()
        assertNull(vm.s.add)
    }

    @Test
    fun `AC3 picking a row selects it remembers it as last used tells the project and keeps the list`() = runTest(dispatcher) {
        p2s()
        val a = repos.filaments.createCustom().getOrThrow()
        val b = repos.filaments.createCustom().getOrThrow()
        val vm = vm()
        vm.setSelected(a.id)
        assertTrue(vm.s.row(a.id).selected)
        vm.onFilamentPicked(b.id)
        assertEquals(listOf<FilamentEvent>(FilamentEvent.Selected(b.id)), events)
        assertEquals(b.id, repos.filaments.activeId.value, "no project open: this is the default for the next new project")
        assertEquals(listOf(b.id), vm.s.rows.filter { it.selected }.map { it.id }, "the check moves")
        assertNull(vm.s.editor)
        vm.onFilamentPicked("unknown")
        assertEquals(1, events.size)
        val fresh = vm()
        assertEquals(listOf(b.id), fresh.s.rows.filter { it.selected }.map { it.id }, "without a project the last used one is selected")
    }

    @Test
    fun `AC4 picking a library filament adds it to the list selects it closes the flow and toasts`() = runTest(dispatcher) {
        p2s()
        val vm = vm()
        vm.setSelected(SEED_ID)
        vm.onAddClicked()
        vm.onAddRowPicked(BAMBU_PLA_ID)
        assertNull(vm.s.add, "the flow closes")
        val added = repos.filaments.profiles.value.single()
        assertEquals(BAMBU_PLA.name, added.name)
        assertEquals(BAMBU_PLA, added.base)
        assertEquals(listOf<FilamentEvent>(FilamentEvent.Selected(added.id, keepSheet = true)), events)
        assertEquals(added.id, repos.filaments.activeId.value)
        assertEquals(listOf(added.id), vm.s.rows.filter { it.selected }.map { it.id }, "the new row is the selected one, Generic PLA is not listed any more")
        assertEquals("Added “Bambu PLA Basic”", vm.s.toast?.message)
        // The same filament again: a second row with a unique name.
        vm.onAddClicked()
        vm.onAddRowPicked(BAMBU_PLA_ID)
        assertEquals(listOf(BAMBU_PLA.name, "${BAMBU_PLA.name} 2"), repos.filaments.profiles.value.map { it.name })
        assertEquals(2, vm.s.rows.size)
        vm.onAddClicked()
        vm.onAddRowPicked("lib:filament/unknown/none")
        assertNotNull(vm.s.add, "an unknown row does nothing")
    }

    @Test
    fun `AC4 a Custom type creates My type with default values opens the editor with Create and Cancel deletes it again`() = runTest(dispatcher) {
        p2s()
        val vm = vm()
        vm.onAddClicked()
        vm.onAddCustomTypePicked("PETG")
        assertNull(vm.s.add, "the flow closes")
        val created = repos.filaments.profiles.value.single()
        assertEquals("My PETG", created.name)
        assertTrue(created.isCustom)
        val values = repos.filaments.resolve(created.id).getOrThrow().values
        assertEquals("PETG", values["filament_type"])
        assertEquals(sharedTestLibrary.resolve(de.crysxd.pocketknife.profiles.library.LibraryRef(LibraryKind.Filament, "OrcaFilamentLibrary", "Generic PETG @System")).getOrThrow()["nozzle_temperature"], values["nozzle_temperature"], "the values of Generic PETG")
        assertNotNull(vm.s.editor)
        assertEquals("Create", vm.s.editor!!.state.value.primaryLabel)
        vm.onAddClicked()
        assertNull(vm.s.add, "no add flow while the editor is open")
        vm.s.editor!!.onCancel()
        assertNull(vm.s.editor)
        assertTrue(repos.filaments.profiles.value.isEmpty(), "Cancel on a just created filament deletes it")
        assertTrue(events.isEmpty())
        // Names are unique: a kept "My PETG" makes the next one "My PETG 2".
        repos.filaments.createCustomOfType("PETG").getOrThrow()
        vm.onAddClicked()
        vm.onAddCustomTypePicked("PETG")
        assertEquals("My PETG 2", repos.filaments.profiles.value.last().name)
        vm.onAddClicked()
        vm.onAddCustomTypePicked("Nonsense")
        assertEquals(2, repos.filaments.profiles.value.size, "an unknown type creates nothing")
    }

    @Test
    fun `AC4 the Custom section offers the 14 material types and types without a Generic preset get their own temperatures`() = runTest(dispatcher) {
        p2s()
        val vm = vm()
        vm.onAddClicked()
        val custom = vm.s.add!!.groups.last()
        assertEquals("Custom", custom.id)
        assertEquals(
            listOf("PLA", "PETG", "ABS", "ASA", "TPU", "PA", "PC", "PVA", "HIPS", "PP", "PET", "PEEK", "PLA-CF", "PETG-CF").map { "Custom $it" },
            custom.models.map { it.title },
        )
        assertTrue(custom.models.all { it.id.startsWith("custom:") })
        assertEquals("PETG · 255 °C", custom.models.first { it.title == "Custom PETG" }.subtitle)
        assertEquals("PET · 255 °C", custom.models.first { it.title == "Custom PET" }.subtitle)
        for (type in listOf("PET", "PEEK", "PA", "PLA-CF")) {
            val made = repos.filaments.createCustomOfType(type).getOrThrow()
            assertEquals("My $type", made.name)
            assertEquals(type, repos.filaments.resolve(made.id).getOrThrow().values["filament_type"])
        }
        assertEquals("400", repos.filaments.resolve(repos.filaments.profiles.value.first { it.name == "My PEEK" }.id).getOrThrow().values["nozzle_temperature"])
    }

    @Test
    fun `AC4 Create works without any change and keeps and selects the new custom filament`() = runTest(dispatcher) {
        p2s()
        val vm = vm()
        vm.onAddClicked()
        vm.onAddCustomTypePicked("ABS")
        val editor = vm.s.editor!!
        assertEquals("Create", vm.s.editor!!.state.value.primaryLabel)
        assertTrue(editor.state.value.canSave, "Create is enabled on an untouched, valid new filament")
        editor.onSave()
        assertNull(vm.s.editor, "Create closes the editor")
        val custom = repos.filaments.profiles.value.single()
        assertEquals("My ABS", custom.name)
        assertEquals(listOf<FilamentEvent>(FilamentEvent.Selected(custom.id, keepSheet = true)), events)
        assertTrue(vm.s.byName("My ABS").selected)
    }

    @Test
    fun `AC10 saving a new custom filament keeps it selects it and a library filament edit stores overrides and moves the project`() = runTest(dispatcher) {
        p2s()
        val vm = vm()
        vm.onAddClicked()
        vm.onAddCustomTypePicked("PLA")
        val editor = vm.s.editor!!
        editor.onTextChanged(rowId = "name", text = "House PLA")
        editor.onSave()
        assertNull(vm.s.editor)
        val custom = repos.filaments.profiles.value.single()
        assertEquals("House PLA", custom.name)
        assertEquals("Added “House PLA”", vm.s.toast?.message)
        assertEquals(listOf<FilamentEvent>(FilamentEvent.Selected(custom.id, keepSheet = true)), events)
        assertEquals(FilamentTag.Custom, vm.s.byName("House PLA").tag)
        assertTrue(vm.s.byName("House PLA").selected)

        // The project's library filament without a user file: the editor opens on the preset itself (project-changes AC1), no profile is created.
        events.clear()
        vm.setSelected(BAMBU_PLA_ID)
        vm.onEditClicked(BAMBU_PLA_ID)
        assertNotNull(vm.s.editor)
        assertEquals(1, repos.filaments.profiles.value.size)
        vm.s.editor!!.onCancel()
        assertNull(vm.s.editor)
        assertTrue(events.isEmpty())

        vm.onEditClicked(BAMBU_PLA_ID)
        vm.s.editor!!.onTextChanged(rowId = "price", text = "33")
        vm.s.editor!!.onSave()
        assertEquals(1, repos.filaments.profiles.value.size, "Done writes no profile")
        val event = events.single() as FilamentEvent.Edited
        assertEquals(BAMBU_PLA_ID, event.id)
        assertEquals("33", (event.update as ChangesUpdate.Set).values["filament_cost"])
    }

    @Test
    fun `AC20 the price unit label carries the currency symbol of the device`() = runTest(dispatcher) {
        p2s()
        val vm = vm(currency = "€")
        vm.onAddClicked()
        vm.onAddCustomTypePicked("PLA")
        val price = vm.s.editor!!.allRows().first { it.id == "price" }
        assertEquals("€/kg", price.unit)
        vm.s.editor!!.onCancel()
        val dollar = vm(currency = "$")
        dollar.onAddClicked()
        dollar.onAddCustomTypePicked("PLA")
        assertEquals("$/kg", dollar.s.editor!!.allRows().first { it.id == "price" }.unit)
    }

    @Test
    fun `AC5 duplicate makes a custom copy and a toast`() = runTest(dispatcher) {
        p2s()
        val custom = repos.filaments.createCustom().getOrThrow()
        val vm = vm()
        vm.onMenuActionPicked(custom.id, FilamentMenuAction.Duplicate)
        assertEquals("Duplicated as custom filament", vm.s.toast?.message)
        assertNull(vm.s.toast?.actionLabel)
        val copy = vm.s.byName("My PLA copy")
        assertEquals(FilamentTag.Custom, copy.tag)
        vm.setSelected(BAMBU_PLA_ID)
        vm.onMenuActionPicked(BAMBU_PLA_ID, FilamentMenuAction.Duplicate)
        assertEquals(FilamentTag.Custom, vm.s.byName("${BAMBU_PLA.name} copy").tag, "a library filament is copied as a custom one")
        assertTrue(vm.s.rows.any { it.id == BAMBU_PLA_ID }, "the library row stays while it is the project's")
        vm.onMenuActionPicked(custom.id, FilamentMenuAction.Duplicate)
        assertTrue(vm.s.rows.any { it.name == "My PLA copy 2" })
    }

    @Test
    fun `AC5 menu items per row and reset to library with a confirmation`() = runTest(dispatcher) {
        p2s()
        val custom = repos.filaments.createCustom().getOrThrow()
        val user = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
        val vm = vm()
        vm.setSelected(SEED_ID)
        fun items(id: String) = vm.s.rows.first { it.id == id }.menuItems
        val lib = items(SEED_ID)
        assertEquals(listOf(FilamentMenuAction.Duplicate, FilamentMenuAction.Delete), lib.map { it.action })
        assertFalse(lib.last().enabled, "a library row that was not added has no file to delete")
        assertEquals(Strings.Filaments.DELETE_LIBRARY_HINT, lib.last().hint)
        assertEquals(listOf(FilamentMenuAction.Duplicate, FilamentMenuAction.Delete), items(custom.id).map { it.action })
        assertTrue(items(custom.id).last().enabled)
        assertNull(items(custom.id).last().hint)
        assertTrue(items(custom.id).last().destructive)
        assertEquals(listOf(FilamentMenuAction.Duplicate, FilamentMenuAction.Delete), items(user.id).map { it.action }, "an unedited library filament has nothing to reset")
        assertTrue(items(user.id).last().enabled, "an added library filament can be deleted")
        vm.onMenuActionPicked(user.id, FilamentMenuAction.ResetToLibrary)
        assertNull(vm.s.confirm)

        repos.filaments.update(id = user.id, change = ProfileChange.values(mapOf("filament_cost" to "40", "filament_density" to "1.3"))).getOrThrow()
        assertEquals(listOf(FilamentMenuAction.Duplicate, FilamentMenuAction.ResetToLibrary, FilamentMenuAction.Delete), items(user.id).map { it.action })
        vm.onMenuActionPicked(user.id, FilamentMenuAction.ResetToLibrary)
        val confirm = assertNotNull(vm.s.confirm)
        assertTrue(confirm.title.startsWith("Reset Bambu PLA Basic") && confirm.title.endsWith(" to defaults?"), confirm.title)
        assertEquals("2 settings will return to the default values.", confirm.message)
        assertEquals("Reset", confirm.confirm)
        assertEquals("Keep mine", confirm.cancel)
        vm.onConfirmDismissed()
        assertNull(vm.s.confirm)
        assertEquals(2, repos.filaments.profiles.value.first { it.id == user.id }.overrideCount, "Keep mine changes nothing")
        vm.onMenuActionPicked(user.id, FilamentMenuAction.ResetToLibrary)
        vm.onConfirm()
        assertEquals(0, repos.filaments.profiles.value.first { it.id == user.id }.overrideCount)
        assertEquals("Reset to defaults", vm.s.toast?.message)
        assertEquals(FilamentTag.Library, vm.s.row(user.id).tag)
        assertEquals(FilamentEvent.Edited(id = user.id, replacesRef = null, update = ChangesUpdate.Clear), events.last(), "AC11: the project's changes go with the reset")
        vm.onMenuActionPicked(SEED_ID, FilamentMenuAction.Delete)
        assertTrue(repos.filaments.profiles.value.size == 2, "a library row without a file cannot be deleted")
    }

    @Test
    fun `AC5 delete removes the row at once and offers Undo for 5 seconds that restores the filament at its old place`() = runTest(dispatcher) {
        p2s()
        val a = repos.filaments.createCustom().getOrThrow()
        val b = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
        val c = repos.filaments.createCustom().getOrThrow()
        val vm = vm()
        val before = vm.s.rows.map { it.id }
        vm.onMenuActionPicked(b.id, FilamentMenuAction.Delete)
        assertNull(vm.s.confirm, "delete has no confirmation")
        assertTrue(vm.s.rows.none { it.id == b.id })
        assertTrue(vm.s.toast?.message?.startsWith("Deleted “Bambu PLA Basic") == true)
        assertEquals("Undo", vm.s.toast?.actionLabel)
        assertEquals(listOf<FilamentEvent>(FilamentEvent.Deleted(b.id)), events)
        vm.onUndoDelete()
        assertNull(vm.s.toast)
        assertEquals(before, vm.s.rows.map { it.id }, "same id, same position")
        vm.onUndoDelete() // nothing pending: no-op
        assertEquals(before, vm.s.rows.map { it.id })

        vm.onMenuActionPicked(a.id, FilamentMenuAction.Delete)
        testScheduler.advanceTimeBy(5_001)
        testScheduler.runCurrent()
        assertNull(vm.s.toast, "the toast is gone after 5 s")
        vm.onUndoDelete()
        assertTrue(vm.s.rows.none { it.id == a.id }, "Undo after the toast is gone does nothing")
        assertTrue(vm.s.rows.any { it.id == c.id })
    }

    @Test
    fun `AC6 deleting the active filament activates Generic PLA and shows it as the project's row`() = runTest(dispatcher) {
        p2s()
        val custom = repos.filaments.createCustom().getOrThrow()
        val vm = vm()
        vm.onFilamentPicked(custom.id)
        events.clear()
        assertTrue(vm.s.rows.first { it.id == custom.id }.selected)
        vm.onMenuActionPicked(custom.id, FilamentMenuAction.Delete)
        assertEquals(SEED_ID, repos.filaments.activeId.value)
        assertEquals(listOf(SEED_ID), vm.s.rows.filter { it.selected }.map { it.id })
        assertEquals(listOf(SEED_ID), vm.s.rows.map { it.id }, "Generic PLA is listed so the user sees what is used")
        assertEquals(listOf<FilamentEvent>(FilamentEvent.Deleted(custom.id)), events)
        vm.onUndoDelete()
        assertEquals(listOf(custom.id), vm.s.rows.filter { it.selected }.map { it.id }, "Undo makes the restored filament the project's again")
        assertTrue(vm.s.rows.any { it.id == custom.id })
    }

    @Test
    fun `AC7 the empty state shows only when there is nothing to list`() = runTest(dispatcher) {
        val vm = vm()
        assertTrue(vm.s.loaded)
        assertFalse(vm.s.rows.isNotEmpty() || vm.s.empty == null, "nothing selected, nothing added")
        assertEquals("No filaments yet", vm.s.empty?.title)
        assertEquals("Add filament", vm.s.empty?.primaryLabel)
        assertEquals("Import from Orca", vm.s.empty?.secondaryLabel)
        vm.onAddClicked()
        assertNotNull(vm.s.add, "the empty state button opens the add flow; with no printer only the Custom section is offered")
        assertEquals(listOf("Custom"), vm.s.add!!.groups.map { it.id })
        vm.onAddCustomTypePicked("PLA")
        assertNotNull(vm.s.editor)
        assertTrue(vm.s.empty == null || vm.s.rows.isNotEmpty())
        vm.s.editor!!.onCancel()
        assertNotNull(vm.s.empty)
        p2s()
        vm.setSelected(SEED_ID)
        assertNull(vm.s.empty)
    }

    @Test
    fun `AC21 the add flow and the sheet follow the printer the project uses through the compat index`() = runTest(dispatcher) {
        val bambu = p2s()
        val voron = repos.printers.createFromLibrary(VORON_350).getOrThrow()
        val user = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
        val vm = vm()
        vm.setPrinter(bambu.id)
        assertTrue(vm.s.rows.any { it.id == user.id })
        vm.onAddClicked()
        assertTrue(vm.s.addRows.any { it.id == BAMBU_PLA_ID })
        vm.onAddCancelled()
        vm.setPrinter(voron.id)
        assertTrue(vm.s.rows.none { it.id == user.id }, "a Bambu filament is not listed for a Voron")
        vm.onAddClicked()
        assertTrue(vm.s.addRows.none { it.id == BAMBU_PLA_ID }, "a Bambu filament is not offered for a Voron")
        val expected = repos.filaments.compatibleLibraryRefs(voron.id).getOrThrow().map { ProfileRef.formatPreset(it) }.toSet()
        assertEquals(expected, vm.s.addRows.filter { it.id.startsWith("lib:") }.map { it.id }.toSet())
        vm.onAddCancelled()
        vm.setPrinter(bambu.id)
        assertTrue(vm.s.rows.any { it.id == user.id })
    }

    @Test
    fun `AC21 a custom printer gets the generic rule`() = runTest(dispatcher) {
        val custom = repos.printers.createCustom().getOrThrow()
        val vm = vm()
        vm.setPrinter(custom.id)
        vm.onAddClicked()
        val generic = sharedTestLibrary.compatibleForCustomPrinter(LibraryKind.Filament).getOrThrow().map { ProfileRef.formatPreset(it) }.toSet()
        assertEquals(generic, vm.s.addRows.filter { it.id.startsWith("lib:") }.map { it.id }.toSet())
    }

    @Test
    fun `Undo after delete does not re-select when the user picked another filament meanwhile`() = runTest(dispatcher) {
        p2s()
        val custom = repos.filaments.createCustom().getOrThrow()
        val other = repos.filaments.createCustom().getOrThrow()
        val vm = vm()
        vm.onFilamentPicked(custom.id)
        vm.onMenuActionPicked(custom.id, FilamentMenuAction.Delete)
        vm.onFilamentPicked(other.id)
        vm.onUndoDelete()
        assertEquals(listOf(other.id), vm.s.rows.filter { it.selected }.map { it.id }, "the pick stays the project's filament")
        assertTrue(vm.s.rows.any { it.id == custom.id }, "the filament itself is restored")
    }
}

/** Lazy bed temperature resolve: the sheet's library row first with a dash, then the temperature. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class FilamentsViewModelLazyResolveTest : FilamentsTestBase(StandardTestDispatcher()) {
    @Test
    fun `the project's library row shows a dash first and then the bed temperature`() = runTest(dispatcher) {
        repos.printers.createFromLibrary(P2S).getOrThrow()
        advanceUntilIdle()
        val seen = mutableListOf<FilamentsState>()
        val vm = vm(visible = true)
        vm.setSelected(SEED_ID)
        backgroundScope.launch { vm.state.collect { seen += it } }
        advanceUntilIdle()
        val first = seen.first { s -> s.rows.any { it.id == SEED_ID } }
        assertTrue(first.rows.first { it.id == SEED_ID }.subtitle.endsWith(" · –"), "no bed temperature yet: a dash: ${first.rows.first().subtitle}")
        assertTrue(first.rows.first { it.id == SEED_ID }.subtitle.contains(" °C · "), "type and nozzle temperature are there at once")
        val last = vm.s
        assertFalse(last.resolving)
        assertTrue(last.rows.first { it.id == SEED_ID }.subtitle.endsWith(" °C"), "resolved at the end")
        assertTrue(logs.any { it.startsWith("PK_TIMING filamentListResolved ") }, logs.toString())
    }

    @Test
    fun `nothing is resolved while the list is hidden and the work starts when it is shown`() = runTest(dispatcher) {
        repos.printers.createFromLibrary(P2S).getOrThrow()
        advanceUntilIdle()
        val vm = vm(visible = false)
        vm.setSelected(SEED_ID)
        advanceUntilIdle()
        assertTrue(vm.s.rows.isNotEmpty())
        assertFalse(vm.s.resolving)
        assertTrue(vm.s.rows.all { it.subtitle.endsWith(" · –") }, "rows are there, bed temperatures are not")
        assertTrue(logs.none { it.startsWith("PK_TIMING filamentListResolved") })
        vm.setVisible(true)
        assertTrue(vm.s.resolving)
        vm.setVisible(false)
        advanceUntilIdle()
        assertFalse(vm.s.resolving, "hiding stops the work")
        vm.setVisible(true)
        advanceUntilIdle()
        assertTrue(vm.s.rows.none { it.subtitle.endsWith("–") })
    }
}
