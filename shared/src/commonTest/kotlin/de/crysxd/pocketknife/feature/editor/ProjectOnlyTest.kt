package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.printers.PrinterMenuAction
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.feature.project.SwitchAction
import de.crysxd.pocketknife.feature.prints.PrintMenuAction
import de.crysxd.pocketknife.feature.filaments.FilamentMenuAction
import de.crysxd.pocketknife.profiles.ProfileRef
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.feature.filaments.FilamentTag
import de.crysxd.pocketknife.feature.prints.PrintTag
import de.crysxd.pocketknife.profiles.VORON_350
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.settings.editor.PromptKind
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

/** project-changes AC17 to AC19: "Project only" rows for a printer / filament / print profile that no longer exists, and their Save. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectOnlyTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private var repoClock = 1L
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { repoClock++ })
    private val viewModels = mutableListOf<EditorViewModel>()
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)

    private class NoEngine : SlicingEngine {
        override val version = "test"
        override fun slice(request: SliceRequest): Flow<SliceEvent> = emptyFlow()
    }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() {
        viewModels.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun viewModel(projectId: String? = null) = EditorViewModel(
        threeMf = FakeThreeMf(),
        projectId = projectId,
        repository = repository,
        profiles = profiles,
        onClose = {},
        engine = NoEngine(),
        importFile = Files::copy,
        workDir = "$dir/work",
        ioDispatcher = dispatcher,
        revealDuration = Duration.ZERO,
        background = FakeBackgroundSlicing(notificationsEnabled = true),
        preferences = de.crysxd.pocketknife.core.InMemoryPreferences(),
        now = { 1_000_000L },
    ).also { viewModels += it }

    private fun EditorViewModel.import() {
        val path = "$dir/cube.stl"
        TestFiles.write(path, TestFiles.boxStl(x = 20f, y = 20f, z = 20f))
        onFilePicked(source = path, fileName = "cube.stl")
    }

    private fun stored() = repository.load(repository.list().first().id)!!

    private fun reopen() = viewModel(projectId = stored().id)

    private fun EditorViewModel.editWalls(text: String = "4") {
        prints.onEditClicked(stored().printProfileId)
        val editor = prints.state.value.editor!!
        editor.onSectionOpened(id = "strength")
        editor.onTextChanged(rowId = "wall_loops", text = text)
        editor.onSave()
    }

    private fun EditorViewModel.editPrice(text: String = "33") {
        filaments.onEditClicked(stored().filamentIds.single())
        val editor = filaments.state.value.editor!!
        editor.onTextChanged(rowId = "price", text = text)
        editor.onSave()
    }

    /** A project on a custom print profile "Fast" with walls 4 as project change, then the profile is deleted and the project reopened. */
    private fun printProjectOnly(): EditorViewModel {
        val vm = viewModel()
        vm.import()
        val id = runBlocking { profiles.prints.createCustom().getOrThrow().also { profiles.prints.update(it.id, ProfileChange.rename("Fast")).getOrThrow() }.id }
        vm.prints.onPrintProfilePicked(id)
        vm.editWalls("4")
        runBlocking { profiles.prints.delete(id).getOrThrow() }
        return reopen()
    }

    private fun filamentProjectOnly(): EditorViewModel {
        val vm = viewModel()
        vm.import()
        val id = runBlocking { profiles.filaments.createCustom().getOrThrow().also { profiles.filaments.update(it.id, ProfileChange.rename("Silk")).getOrThrow() }.id }
        vm.filaments.onFilamentPicked(id)
        vm.editPrice("33")
        runBlocking { profiles.filaments.delete(id).getOrThrow() }
        return reopen()
    }

    /** Printers: the project's printer "Voron" is deleted while a second printer exists. */
    private fun printerProjectOnly(): EditorViewModel {
        val vm = viewModel()
        vm.import()
        val old = stored().printerId
        runBlocking { profiles.printers.createCustom().getOrThrow() }
        vm.printers.onEditClicked(old)
        val editor = vm.printers.state.value.editor!!
        editor.onTextChanged(rowId = "z_offset", text = "0.2")
        editor.onSave()
        runBlocking { profiles.printers.delete(old).getOrThrow() }
        return reopen()
    }

    // ---- AC17: the row ----

    @Test
    fun ac17PrintDeletedProfileShowsProjectOnlyRowFirstSelectedWithSaveAndNoDuplicateResetDelete() {
        val vm = printProjectOnly()
        val row = vm.prints.state.value.rows.first()
        assertEquals("Fast", row.name)
        assertEquals(PrintTag.ProjectOnly, row.tag)
        assertEquals("Project only", row.tagLabel)
        assertTrue(row.selected)
        assertTrue(row.subtitle.contains("4 walls"), "snapshot + the project's changes: ${row.subtitle}")
        assertEquals(listOf(PrintMenuAction.Save, PrintMenuAction.DiscardChanges), row.menuItems.map { it.action })
        assertTrue(profiles.prints.profiles.value.isEmpty())
        assertNull(vm.state.value.toast, "no fallback toast: the snapshot is used")
    }

    @Test
    fun `AC17 print a library profile that left the library shows a Project only row too and Save makes a custom profile`() {
        val vm = viewModel()
        vm.import()
        val project = stored()
        val snapshot = repository.loadSnapshots(project.id)!!
        val gone = "lib:process/Orca/Vanished 0.20mm @System"
        repository.save(project.copy(printProfileId = gone, profileNames = project.profileNames.copy(print = "Vanished 0.20mm @System")))
        val reopened = reopen()
        val row = reopened.prints.state.value.rows.first()
        assertEquals(gone, row.id)
        assertEquals(PrintTag.ProjectOnly, row.tag)
        assertEquals("Vanished 0.20mm", row.name)
        reopened.prints.onMenuActionPicked(row.id, PrintMenuAction.Save)
        val created = profiles.prints.profiles.value.single()
        assertTrue(created.isCustom, "the library base is gone: a custom profile with the full snapshot")
        assertEquals("Vanished 0.20mm", created.name)
        assertEquals(created.id, stored().printProfileId)
        assertEquals(snapshot.print, runBlocking { profiles.prints.resolve(created.id).getOrThrow().values })
    }

    @Test
    fun `AC17 filament a deleted filament shows a Project only row first with its snapshot subtitle`() {
        val vm = filamentProjectOnly()
        val row = vm.filaments.state.value.rows.first()
        assertEquals("Silk", row.name)
        assertEquals(FilamentTag.ProjectOnly, row.tag)
        assertEquals("Project only", row.tagLabel)
        assertTrue(row.selected)
        assertTrue(row.subtitle.startsWith("PLA"), row.subtitle)
        assertEquals(listOf(FilamentMenuAction.Save, FilamentMenuAction.DiscardChanges), row.menuItems.map { it.action })
        assertEquals("33", stored().changes.filament["filament_cost"])
    }

    @Test
    fun `AC17 filament a library filament that left the library shows a Project only row`() {
        val vm = viewModel()
        vm.import()
        val project = stored()
        val gone = "lib:filament/OrcaFilamentLibrary/Vanished PLA @System"
        repository.save(project.copy(filamentIds = listOf(gone), profileNames = project.profileNames.copy(filaments = project.profileNames.filaments.map { it.copy(name = "Vanished PLA @System") })))
        val reopened = reopen()
        val row = reopened.filaments.state.value.rows.first()
        assertEquals(gone, row.id)
        assertEquals(FilamentTag.ProjectOnly, row.tag)
        reopened.filaments.onMenuActionPicked(row.id, FilamentMenuAction.Save)
        val created = profiles.filaments.profiles.value.single()
        assertTrue(created.isCustom)
        assertEquals(created.id, stored().filamentIds.single())
    }

    @Test
    fun `AC17 printer a deleted printer shows a Project only row first with its bed and nozzle`() {
        val vm = printerProjectOnly()
        val row = vm.printers.state.value.rows.first()
        assertEquals("Project only", row.projectOnlyTag)
        assertTrue(row.selected)
        assertTrue(row.subtitle.contains("350"), row.subtitle)
        assertEquals(listOf(PrinterMenuAction.Save, PrinterMenuAction.DiscardChanges), row.menuItems.map { it.action })
        assertEquals(1, vm.printers.state.value.rows.count { it.projectOnlyTag != null })
        assertTrue(stored().changes.printer.containsKey("z_offset"))
    }

    // ---- AC18: Save ----

    @Test
    fun ac18PrintSaveCreatesTheProfileFromTheSnapshotTheProjectSwitchesAndKeepsItsChanges() {
        val vm = printProjectOnly()
        val old = stored().printProfileId
        val row = vm.prints.state.value.rows.first()
        vm.prints.onMenuActionPicked(row.id, PrintMenuAction.Save)
        val created = profiles.prints.profiles.value.single()
        assertEquals("Fast", created.name)
        assertTrue(created.isCustom)
        assertEquals("3", runBlocking { profiles.prints.resolve(created.id).getOrThrow().values["wall_loops"] }, "the snapshot values, not the changes")
        assertTrue(created.id != old)
        assertEquals(created.id, stored().printProfileId)
        assertEquals("4", stored().changes.print["wall_loops"], "the project's changes stay on top")
        assertEquals("Saved “Fast”", vm.prints.state.value.toast?.message)
        assertNull(vm.state.value.changesPrompt, "no transfer prompt")
        val rows = vm.prints.state.value.rows
        assertFalse(rows.any { it.tag == PrintTag.ProjectOnly })
        assertEquals("Modified", rows.single { it.selected }.tagLabel)
        // The project resolves live now: reopening shows no Project only row.
        assertFalse(reopen().prints.state.value.rows.any { it.tag == PrintTag.ProjectOnly })
    }

    @Test
    fun `AC18 print Save makes the name unique`() {
        val vm = printProjectOnly()
        runBlocking { profiles.prints.createCustom().getOrThrow().also { profiles.prints.update(it.id, ProfileChange.rename("Fast")).getOrThrow() } }
        vm.prints.onMenuActionPicked(vm.prints.state.value.rows.first().id, PrintMenuAction.Save)
        assertEquals(setOf("Fast", "Fast 2"), profiles.prints.profiles.value.map { it.name }.toSet())
    }

    @Test
    fun ac18FilamentSaveCreatesTheFilamentFromTheSnapshotTheProjectSwitchesAndKeepsItsChanges() {
        val vm = filamentProjectOnly()
        val row = vm.filaments.state.value.rows.first()
        vm.filaments.onMenuActionPicked(row.id, FilamentMenuAction.Save)
        val created = profiles.filaments.profiles.value.single()
        assertEquals("Silk", created.name)
        assertTrue(created.isCustom)
        assertEquals(created.id, stored().filamentIds.single())
        assertEquals("33", stored().changes.filament["filament_cost"])
        assertEquals("Saved “Silk”", vm.filaments.state.value.toast?.message)
        assertFalse(vm.filaments.state.value.rows.any { it.tag == FilamentTag.ProjectOnly })
        assertTrue(vm.filaments.state.value.rows.first { it.id == created.id }.selected)
    }

    @Test
    fun ac18PrinterSaveCreatesThePrinterWithItsNozzleTheProjectSwitchesAndKeepsItsChanges() {
        val vm = printerProjectOnly()
        val old = stored().printerId
        val row = vm.printers.state.value.rows.first()
        vm.printers.onMenuActionPicked(row.id, PrinterMenuAction.Save)
        val created = profiles.printers.profiles.value.single { it.name == stored().profileNames.printer }
        assertTrue(created.isCustom)
        assertEquals("0.4", created.nozzle)
        assertTrue(created.id != old)
        assertEquals(created.id, stored().printerId)
        assertTrue(stored().changes.printer.containsKey("z_offset"), "the project's changes stay on top")
        assertFalse(vm.printers.state.value.rows.any { it.projectOnlyTag != null })
        assertTrue(vm.printers.state.value.rows.first { it.id == created.id }.selected)
        assertTrue(vm.printers.state.value.toast!!.message.startsWith("Saved “"))
    }

    @Test
    fun `AC18 Save drops project changes that equal the saved snapshot`() {
        val vm = printProjectOnly()
        // The user sets walls back to the snapshot value: the change is gone before Save already; a stored equal key drops on Save.
        val project = stored()
        repository.save(project.copy(changes = project.changes.withPrint(project.changes.print + ("wall_loops" to "3"))))
        val reopened = reopen()
        reopened.prints.onMenuActionPicked(reopened.prints.state.value.rows.first().id, PrintMenuAction.Save)
        assertTrue(stored().changes.print.isEmpty())
    }

    // ---- AC19: other rows ----

    @Test
    fun `AC19 print tapping another row asks about the changes and the Project only row is gone after the switch`() {
        val vm = printProjectOnly()
        val other = runBlocking { profiles.prints.createCustom().getOrThrow().id }
        vm.prints.onPrintProfilePicked(other)
        assertNotNull(vm.prints.state.value.switchPrompt, "the project has changes")
        vm.prints.onSwitchPromptPicked(SwitchAction.Discard)
        assertEquals(other, stored().printProfileId)
        assertFalse(vm.prints.state.value.rows.any { it.tag == PrintTag.ProjectOnly })
    }

    @Test
    fun `AC19 print Save first on the Project only row saves it with the changes in it and then switches`() {
        val vm = printProjectOnly()
        val other = runBlocking { profiles.prints.createCustom().getOrThrow().id }
        vm.prints.onPrintProfilePicked(other)
        vm.prints.onSwitchPromptPicked(SwitchAction.SaveFirst)
        assertEquals(other, stored().printProfileId)
        val saved = profiles.prints.profiles.value.single { it.name == "Fast" }
        assertEquals("4", runBlocking { profiles.prints.resolve(saved.id).getOrThrow().values["wall_loops"] })
    }

    @Test
    fun `AC19 filament tapping another row removes the Project only row`() {
        val vm = filamentProjectOnly()
        val other = runBlocking { profiles.filaments.createFromLibrary(Library.SEED_FILAMENT).getOrThrow().id }
        vm.filaments.onFilamentPicked(other)
        vm.filaments.onSwitchPromptPicked(SwitchAction.Discard)
        assertEquals(other, stored().filamentIds.single())
        assertFalse(vm.filaments.state.value.rows.any { it.tag == FilamentTag.ProjectOnly })
    }

    @Test
    fun `AC19 printer tapping another row removes the Project only row`() {
        val vm = printerProjectOnly()
        val other = profiles.printers.profiles.value.single().id
        vm.printers.onPrinterPicked(other)
        vm.printers.onSwitchPromptPicked(SwitchAction.Discard)
        assertEquals(other, stored().printerId)
        assertFalse(vm.printers.state.value.rows.any { it.projectOnlyTag != null })
    }

    @Test
    fun `AC17 the pencil of a Project only row edits the snapshot plus changes and Done stores project changes only`() {
        val vm = printProjectOnly()
        val row = vm.prints.state.value.rows.first()
        vm.prints.onEditClicked(row.id)
        val editor = vm.prints.state.value.editor!!
        editor.onSectionOpened(id = "strength")
        editor.onTextChanged(rowId = "wall_loops", text = "5")
        editor.onSave()
        assertEquals("5", stored().changes.print["wall_loops"])
        assertTrue(profiles.prints.profiles.value.isEmpty(), "nothing is written to the profile store")
        assertEquals(PrintTag.ProjectOnly, vm.prints.state.value.rows.first().tag)
    }

    @Test
    fun `AC17 a project that keeps running on its snapshot is not moved to the active printer when another profile is picked`() {
        val vm = printerProjectOnly()
        val printer = stored().printerId
        val other = runBlocking { profiles.filaments.createFromLibrary(Library.SEED_FILAMENT).getOrThrow().id }
        vm.filaments.onFilamentPicked(other)
        vm.filaments.onSwitchPromptPicked(SwitchAction.Discard)
        assertEquals(other, stored().filamentIds.single())
        assertEquals(printer, stored().printerId)
        assertTrue(vm.printers.state.value.rows.first().projectOnlyTag != null)
    }
}
