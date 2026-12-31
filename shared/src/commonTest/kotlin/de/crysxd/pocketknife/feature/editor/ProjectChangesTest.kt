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
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

/** One test per acceptance criterion of the project-changes spec (AC1 to AC16), driven through the project editor. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectChangesTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private val engine = RecordingEngine()
    private var repoClock = 1L
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { repoClock++ })
    private val viewModels = mutableListOf<EditorViewModel>()
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)

    private class RecordingEngine : SlicingEngine {
        override val version = "test"
        val requests = mutableListOf<SliceRequest>()
        override fun slice(request: SliceRequest): Flow<SliceEvent> {
            requests += request
            return emptyFlow()
        }
    }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() {
        viewModels.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun viewModel(projectId: String? = null, onClose: () -> Unit = {}) = EditorViewModel(
        threeMf = FakeThreeMf(),
        projectId = projectId,
        repository = repository,
        profiles = profiles,
        onClose = onClose,
        engine = engine,
        importFile = Files::copy,
        workDir = "$dir/work",
        ioDispatcher = dispatcher,
        revealDuration = Duration.ZERO,
        background = FakeBackgroundSlicing(notificationsEnabled = true),
        preferences = de.crysxd.pocketknife.core.InMemoryPreferences(),
        now = { 1_000_000L },
    ).also { viewModels += it }

    private val EditorViewModel.s get() = state.value

    private fun EditorViewModel.chips() = state.value.navBar!!.chips

    private fun EditorViewModel.import(name: String = "cube.stl") {
        val path = "$dir/$name"
        TestFiles.write(path, TestFiles.boxStl(x = 20f, y = 20f, z = 20f))
        onFilePicked(source = path, fileName = name)
    }

    private fun stored() = repository.load(repository.list().first().id)!!

    private fun projectPreset(): LibraryRef = ProfileRef.parsePreset(stored().printProfileId)!!

    /** Edits wall loops of the project's print profile in the editor and closes it with Done. */
    private fun EditorViewModel.editWalls(text: String = "4", done: Boolean = true): SettingsEditor {
        prints.onEditClicked(stored().printProfileId)
        val editor = prints.state.value.editor!!
        editor.onSectionOpened(id = "strength")
        editor.onTextChanged(rowId = "wall_loops", text = text)
        if (done) editor.onSave()
        return editor
    }

    private fun EditorViewModel.editFilamentPrice(text: String = "33") {
        filaments.onEditClicked(stored().filamentIds.single())
        val editor = filaments.state.value.editor!!
        editor.onTextChanged(rowId = "price", text = text)
        editor.onSave()
    }

    private fun EditorViewModel.editZOffset(text: String = "0.2") {
        printers.onEditClicked(stored().printerId)
        val editor = printers.state.value.editor!!
        editor.onTextChanged(rowId = "z_offset", text = text)
        editor.onSave()
    }

    private fun custom(): String = runBlocking { profiles.prints.createCustom().getOrThrow().id }

    // AC1
    @Test
    fun `AC1 Done is enabled without changes stores draft minus saved profile as project changes and marks results stale`() {
        val vm = viewModel()
        vm.import()
        vm.prints.onEditClicked(stored().printProfileId)
        val editor = vm.prints.state.value.editor!!
        assertEquals("Done", editor.state.value.primaryLabel)
        assertTrue(editor.state.value.canSave, "Done also works without a change")
        editor.onSave()
        assertTrue(stored().changes.isEmpty)
        assertNull(vm.prints.state.value.editor)

        vm.editWalls()
        assertEquals(setOf("wall_loops"), stored().changes.print.keys)
        assertEquals("4", stored().changes.print["wall_loops"])
        assertTrue(profiles.prints.profiles.value.isEmpty(), "the profile itself is not touched")
        vm.editFilamentPrice()
        assertEquals("33", stored().changes.filament["filament_cost"])
        vm.editZOffset()
        assertTrue(stored().changes.printer.getValue("z_offset").startsWith("0.2"))
        assertEquals(0, profiles.printers.profiles.value.single().overrideCount)
    }

    // AC2
    @Test
    fun `AC2 Cancel after edits since opening asks and Discard restores the changes of the editor opening`() {
        val vm = viewModel()
        vm.import()
        vm.editWalls("4")
        vm.prints.onEditClicked(stored().printProfileId)
        val editor = vm.prints.state.value.editor!!
        editor.onCancel()
        assertNull(vm.prints.state.value.editor, "no edit since opening: closes at once")
        vm.prints.onEditClicked(stored().printProfileId)
        val second = vm.prints.state.value.editor!!
        second.onSectionOpened(id = "strength")
        second.onTextChanged(rowId = "wall_loops", text = "6")
        second.onCancel()
        assertEquals(PromptKind.Discard, second.state.value.prompt?.kind)
        second.onPromptConfirmed()
        assertNull(vm.prints.state.value.editor)
        assertEquals("4", stored().changes.print["wall_loops"], "the changes are as they were when the editor opened")
    }

    // AC3
    @Test
    fun `AC3 reopening shows the changes as unsaved markers and undo goes back to the saved profile`() {
        val vm = viewModel()
        vm.import()
        vm.editWalls("4")
        vm.prints.onEditClicked(stored().printProfileId)
        val editor = vm.prints.state.value.editor!!
        assertEquals(1, editor.state.value.menu.sumOf { it.unsavedCount }, "the project change counts as unsaved against the saved profile")
        editor.onSectionOpened(id = "strength")
        val row = editor.state.value.sections.flatMap { it.rows }.first { it.id == "wall_loops" }
        assertTrue(row.unsaved)
        editor.onMarkerTapped(rowId = "wall_loops")
        assertEquals(PromptKind.UndoField, editor.state.value.prompt?.kind)
        editor.onPromptConfirmed()
        assertEquals(0, editor.state.value.menu.sumOf { it.unsavedCount })
        editor.onSave()
        assertTrue(stored().changes.isEmpty, "back at the saved value: no project change")
    }

    // AC4
    @Test
    fun `AC4 a renamed custom profile is saved straight into the profile and is never a project change`() {
        val vm = viewModel()
        vm.import()
        val id = custom()
        vm.prints.onPrintProfilePicked(id)
        vm.prints.onEditClicked(id)
        val editor = vm.prints.state.value.editor!!
        editor.onTextChanged(rowId = "name", text = "Fast")
        editor.onSectionOpened(id = "strength")
        editor.onTextChanged(rowId = "wall_loops", text = "5")
        editor.onSave()
        assertEquals("Fast", profiles.prints.profiles.value.single().name)
        assertEquals(setOf("wall_loops"), stored().changes.print.keys)
    }

    // AC6
    @Test
    fun `AC6 the pencil on a row the project does not use selects it first then opens the editor`() {
        val vm = viewModel()
        vm.import()
        val id = custom()
        vm.prints.onEditClicked(id)
        assertEquals(id, stored().printProfileId)
        assertNotNull(vm.prints.state.value.editor)
        assertTrue(vm.prints.state.value.rows.single { it.id == id }.selected)
    }

    // AC7
    @Test
    fun `AC7 Create stores the new profile which becomes the project's without project changes`() {
        val vm = viewModel()
        vm.import()
        vm.editWalls("4")
        vm.prints.onAddClicked()
        vm.prints.onAddCustomPicked()
        val editor = vm.prints.state.value.editor!!
        assertEquals("Create", editor.state.value.primaryLabel)
        editor.onSave()
        val created = profiles.prints.profiles.value.single()
        // The project's profile has changes: the same prompt as a row tap asks before the new profile becomes the project's.
        val prompt = vm.prints.state.value.switchPrompt!!
        assertEquals(listOf(SwitchAction.Transfer, SwitchAction.SaveFirst, SwitchAction.Discard, SwitchAction.Cancel), prompt.actions.map { it.action })
        vm.prints.onSwitchPromptPicked(SwitchAction.Discard)
        assertEquals(created.id, stored().printProfileId)
        assertTrue(stored().changes.print.isEmpty())
    }

    @Test
    fun `adding a library profile with project changes asks first and Cancel keeps the project's profile`() {
        val vm = viewModel()
        vm.import()
        vm.editWalls("4")
        val before = stored().printProfileId
        vm.prints.onAddClicked()
        vm.prints.onAddProfilePicked(vm.prints.state.value.add!!.groups.first().models.first().id)
        assertNull(vm.prints.state.value.add)
        assertNotNull(vm.prints.state.value.switchPrompt)
        vm.prints.onSwitchPromptPicked(SwitchAction.Cancel)
        assertEquals(before, stored().printProfileId)
        assertEquals(1, profiles.prints.profiles.value.size, "the added profile stays in the list")
        assertFalse(stored().changes.isEmpty)
        // Transfer: the added profile becomes the project's and the changes move onto it.
        vm.prints.onAddClicked()
        vm.prints.onAddProfilePicked(vm.prints.state.value.add!!.groups.first().models.first().id)
        vm.prints.onSwitchPromptPicked(SwitchAction.Transfer)
        assertEquals(profiles.prints.profiles.value.last().id, stored().printProfileId)
        assertEquals("4", stored().changes.print["wall_loops"])
    }

    // AC8
    @Test
    fun `AC8 the project's row is Modified and Save adds a library profile with the changes and switches to it`() {
        val vm = viewModel()
        vm.import()
        vm.editWalls("4")
        val row = vm.prints.state.value.rows.single { it.selected }
        assertEquals("Modified", row.tagLabel)
        assertTrue(row.modified)
        assertEquals(listOf(PrintMenuAction.Save, PrintMenuAction.SaveAsNew, PrintMenuAction.DiscardChanges), row.menuItems.take(3).map { it.action })
        vm.prints.onMenuActionPicked(row.id, PrintMenuAction.Save)
        val saved = profiles.prints.profiles.value.single()
        assertEquals(saved.id, stored().printProfileId, "the project switches to the added profile")
        assertEquals(1, saved.overrideCount)
        assertTrue(stored().changes.isEmpty)
        assertEquals("Saved “0.20mm Standard”", vm.prints.state.value.toast?.message)
        assertFalse(vm.prints.state.value.rows.any { it.modified })
    }

    @Test
    fun `AC8 Save as new makes a custom copy with profile plus changes and Discard changes asks first`() {
        val vm = viewModel()
        vm.import()
        vm.editWalls("4")
        val id = vm.prints.state.value.rows.single { it.selected }.id
        vm.prints.onMenuActionPicked(id, PrintMenuAction.SaveAsNew)
        val copy = profiles.prints.profiles.value.single()
        assertTrue(copy.isCustom)
        assertTrue(copy.name.endsWith(" copy"), copy.name)
        assertEquals(copy.id, stored().printProfileId)
        assertEquals("4", runBlocking { profiles.prints.resolve(copy.id).getOrThrow().values["wall_loops"] })
        assertTrue(stored().changes.isEmpty)
        assertEquals("Saved as “${copy.name}”", vm.prints.state.value.toast?.message)

        vm.editWalls("6")
        vm.prints.onMenuActionPicked(copy.id, PrintMenuAction.DiscardChanges)
        val prompt = assertNotNull(vm.prints.state.value.switchPrompt)
        assertEquals("Discard 1 change to ${copy.name}?", prompt.title)
        assertEquals(listOf(SwitchAction.Discard, SwitchAction.Cancel), prompt.actions.map { it.action })
        assertTrue(prompt.actions.first().destructive)
        assertEquals(1, prompt.groups.sumOf { it.rows.size }, "the sheet lists the change")
        vm.prints.onSwitchPromptPicked(SwitchAction.Cancel)
        assertNull(vm.prints.state.value.switchPrompt)
        assertEquals(1, stored().changes.print.size, "Cancel keeps the changes")
        vm.prints.onMenuActionPicked(copy.id, PrintMenuAction.DiscardChanges)
        vm.prints.onSwitchPromptPicked(SwitchAction.Discard)
        assertTrue(stored().changes.isEmpty)
        assertEquals("4", runBlocking { profiles.prints.resolve(copy.id).getOrThrow().values["wall_loops"] }, "the profile stays as it is")
    }

    @Test
    fun `AC8 Discard changes of every kind opens the changes sheet with Discard and Cancel`() {
        val vm = viewModel()
        vm.import()
        vm.editWalls("4")
        vm.editZOffset()
        vm.editFilamentPrice()
        val printer = vm.printers.state.value.rows.single().id
        val filament = vm.filaments.state.value.rows.single { it.selected }.id
        val print = vm.prints.state.value.rows.single { it.selected }.id

        vm.printers.onMenuActionPicked(printer, PrinterMenuAction.DiscardChanges)
        vm.filaments.onMenuActionPicked(filament, FilamentMenuAction.DiscardChanges)
        vm.prints.onMenuActionPicked(print, PrintMenuAction.DiscardChanges)
        val prompts = listOf(vm.printers.state.value.switchPrompt, vm.filaments.state.value.switchPrompt, vm.prints.state.value.switchPrompt).map { assertNotNull(it) }
        prompts.forEach {
            assertTrue(it.title.startsWith("Discard 1 change to "), it.title)
            assertEquals(listOf(SwitchAction.Discard, SwitchAction.Cancel), it.actions.map { a -> a.action })
            assertEquals(listOf(true, false), it.actions.map { a -> a.destructive })
            assertEquals(1, it.groups.sumOf { g -> g.rows.size })
            assertNull(vm.printers.state.value.confirm)
        }
        vm.printers.onSwitchPromptPicked(SwitchAction.Cancel)
        vm.filaments.onSwitchPromptPicked(SwitchAction.Cancel)
        vm.prints.onSwitchPromptPicked(SwitchAction.Cancel)
        assertEquals(listOf(true, true, true), vm.chips().map { it.dot }, "Cancel keeps every change")

        vm.printers.onMenuActionPicked(printer, PrinterMenuAction.DiscardChanges)
        vm.printers.onSwitchPromptPicked(SwitchAction.Discard)
        vm.filaments.onMenuActionPicked(filament, FilamentMenuAction.DiscardChanges)
        vm.filaments.onSwitchPromptPicked(SwitchAction.Discard)
        vm.prints.onMenuActionPicked(print, PrintMenuAction.DiscardChanges)
        vm.prints.onSwitchPromptPicked(SwitchAction.Discard)
        assertEquals(listOf(false, false, false), vm.chips().map { it.dot })
    }

    @Test
    fun `AC8 printer and filament rows get Modified Save and Discard too`() {
        val vm = viewModel()
        vm.import()
        vm.editZOffset()
        val printer = vm.printers.state.value.rows.single()
        assertEquals("Modified", printer.modifiedTag)
        assertEquals(PrinterMenuAction.Save, printer.menuItems.first().action)
        vm.printers.onMenuActionPicked(printer.id, PrinterMenuAction.Save)
        assertTrue(runBlocking { profiles.printers.editCurrent(printer.id) }.getValue("z_offset").startsWith("0.2"))
        assertTrue(stored().changes.printer.isEmpty())
        assertNull(vm.printers.state.value.rows.single().modifiedTag)

        vm.editFilamentPrice()
        val filament = vm.filaments.state.value.rows.single { it.selected }
        assertEquals("Modified", filament.tagLabel)
        vm.filaments.onMenuActionPicked(filament.id, FilamentMenuAction.Save)
        val saved = profiles.filaments.profiles.value.single()
        assertEquals(saved.id, stored().filamentIds.single(), "a library filament is added with the changes")
        assertTrue(stored().changes.filament.isEmpty())
    }

    // AC9
    @Test
    fun `AC9 tapping another row with changes asks and Transfer Discard and Save first do what they say`() {
        val vm = viewModel()
        vm.import()
        val original = stored().printProfileId
        vm.editWalls("4")
        val other = custom()
        vm.prints.onPrintProfilePicked(other)
        val prompt = assertNotNull(vm.prints.state.value.switchPrompt)
        assertEquals("Unsaved changes to 0.20mm Standard", prompt.title)
        assertEquals(listOf(SwitchAction.Transfer, SwitchAction.SaveFirst, SwitchAction.Discard, SwitchAction.Cancel), prompt.actions.map { it.action })
        assertTrue(prompt.canDismiss)
        // The sheet lists the change: "saved -> yours", under its section.
        val row = prompt.groups.flatMap { it.rows }.single()
        assertTrue(row.label.contains("wall", ignoreCase = true), row.label)
        assertTrue(row.value.endsWith("→ 4"), row.value)
        vm.prints.onSwitchPromptPicked(SwitchAction.Cancel)
        assertNull(vm.prints.state.value.switchPrompt)
        assertEquals(original, stored().printProfileId)

        vm.prints.onPrintProfilePicked(other)
        vm.prints.onSwitchPromptPicked(SwitchAction.Transfer)
        assertEquals(other, stored().printProfileId)
        assertEquals("4", stored().changes.print["wall_loops"], "the change moved onto the new profile")

        val third = custom()
        vm.prints.onPrintProfilePicked(third)
        vm.prints.onSwitchPromptPicked(SwitchAction.Discard)
        assertEquals(third, stored().printProfileId)
        assertTrue(stored().changes.print.isEmpty())

        vm.editWalls("5")
        vm.prints.onPrintProfilePicked(other)
        vm.prints.onSwitchPromptPicked(SwitchAction.SaveFirst)
        assertEquals(other, stored().printProfileId)
        assertTrue(stored().changes.isEmpty)
        assertEquals("5", runBlocking { profiles.prints.resolve(third).getOrThrow().values["wall_loops"] }, "Save first wrote the changes into the profile it left")
    }

    @Test
    fun `AC9 without changes the switch is immediate`() {
        val vm = viewModel()
        vm.import()
        val other = custom()
        vm.prints.onPrintProfilePicked(other)
        assertNull(vm.prints.state.value.switchPrompt)
        assertEquals(other, stored().printProfileId)
    }

    // AC10
    @Test
    fun `AC10 a printer change that switches a profile with changes asks once instead of the toast`() {
        val vm = viewModel()
        vm.import()
        vm.editWalls("4")
        val p2s = runBlocking { profiles.printers.createFromLibrary(de.crysxd.pocketknife.profiles.store.P2S).getOrThrow().id }
        vm.printers.onPrinterPicked(p2s)
        val prompt = assertNotNull(vm.s.changesPrompt)
        assertEquals("Your changes to 0.20mm Standard", prompt.title)
        assertEquals(listOf(SwitchAction.Transfer, SwitchAction.Discard), prompt.actions.map { it.action })
        assertFalse(prompt.canDismiss, "no Cancel, the sheet stays until answered")
        assertEquals(listOf("0.20mm Standard"), prompt.groups.map { it.title })
        assertTrue(prompt.groups.single().rows.single().value.endsWith("→ 4"))
        assertEquals(p2s, stored().printerId, "the switch itself happened")
        assertTrue(stored().changes.print.isEmpty())
        vm.onChangesPromptPicked(SwitchAction.Transfer)
        assertNull(vm.s.changesPrompt)
        assertEquals("4", stored().changes.print["wall_loops"])

        // Back to the Voron: the print profile switches again, this time Discard.
        vm.printers.onPrinterPicked(profiles.printers.profiles.value.first().id)
        assertNotNull(vm.s.changesPrompt)
        vm.onChangesPromptPicked(SwitchAction.Discard)
        assertTrue(stored().changes.print.isEmpty())
    }

    @Test
    fun `AC10 without changes the profile switches without a prompt`() {
        val vm = viewModel()
        vm.import()
        val before = stored().printProfileId
        vm.printers.onPrinterPicked(runBlocking { profiles.printers.createFromLibrary(de.crysxd.pocketknife.profiles.store.P2S).getOrThrow().id })
        assertNull(vm.s.changesPrompt)
        assertNotEquals(before, stored().printProfileId, "the incompatible print profile switched")
    }

    // AC11
    @Test
    fun `AC11 Reset to library discards the project's changes and Delete of the project's profile drops them`() {
        val vm = viewModel()
        vm.import()
        val added = runBlocking { profiles.prints.createFromLibrary(projectPreset()).getOrThrow() }
        vm.prints.onPrintProfilePicked(added.id)
        runBlocking { profiles.prints.update(added.id, ProfileChange.values(mapOf("top_shell_layers" to "7"))).getOrThrow() }
        vm.editWalls("4")
        vm.prints.onMenuActionPicked(added.id, PrintMenuAction.ResetToLibrary)
        val confirm = assertNotNull(vm.prints.state.value.confirm)
        assertEquals("1 setting will return to the default values. Your 1 change in this project is discarded too.", confirm.message)
        vm.prints.onConfirm()
        assertTrue(stored().changes.isEmpty)
        assertEquals(0, profiles.prints.profiles.value.single().overrideCount)

        vm.editWalls("5")
        vm.prints.onMenuActionPicked(added.id, PrintMenuAction.Delete)
        assertTrue(stored().changes.isEmpty, "the project moved to the default profile without the changes")
        assertTrue(stored().printProfileId.startsWith("lib:"))
    }

    // AC12
    @Test
    fun `AC12 the chip shows a dot while the project has changes of that kind`() {
        val vm = viewModel()
        vm.import()
        assertEquals(listOf(false, false, false), vm.chips().map { it.dot })
        vm.editWalls()
        assertEquals(listOf(false, false, true), vm.chips().map { it.dot })
        vm.editZOffset()
        vm.editFilamentPrice()
        assertEquals(listOf(true, true, true), vm.chips().map { it.dot })
        vm.prints.onMenuActionPicked(stored().printProfileId, PrintMenuAction.DiscardChanges)
        vm.prints.onSwitchPromptPicked(SwitchAction.Discard)
        assertEquals(listOf(true, true, false), vm.chips().map { it.dot })
    }

    // AC13
    @Test
    fun `AC13 changes are per project and leaving a project never prompts`() {
        var closed = 0
        val vm = viewModel(onClose = { closed++ })
        vm.import("one.stl")
        vm.editWalls("4")
        val first = stored().id
        val second = viewModel()
        second.import("two.stl")
        val secondProject = repository.list().first { it.id != first }
        assertTrue(repository.load(secondProject.id)!!.changes.isEmpty, "the other project has no changes")
        assertEquals("4", repository.load(first)!!.changes.print["wall_loops"])
        vm.onBackClicked()
        assertNull(vm.s.dialog)
        assertNull(vm.prints.state.value.switchPrompt)
    }

    // AC14
    @Test
    fun `AC14 saving the profile from another project drops the keys of this project that now equal it`() {
        val vm = viewModel()
        vm.import()
        val id = custom()
        vm.prints.onPrintProfilePicked(id)
        vm.editWalls("4")
        vm.editFilamentPrice()
        val project = stored().id
        vm.close()
        runBlocking { profiles.prints.update(id, ProfileChange.values(mapOf("wall_loops" to "4", "top_shell_layers" to "9"))).getOrThrow() }
        val reopened = viewModel(projectId = project)
        assertTrue(reopened.chips().isNotEmpty())
        assertTrue(repository.load(project)!!.changes.print.isEmpty(), "the equal key dropped and the project was rewritten")
        assertEquals("33", repository.load(project)!!.changes.filament["filament_cost"])
    }

    // AC15
    @Test
    fun `AC15 a missing profile still gets the project changes on top of its snapshot`() {
        val vm = viewModel()
        vm.import()
        val id = custom()
        vm.prints.onPrintProfilePicked(id)
        vm.editWalls("4")
        val project = repository.load(stored().id)!!
        runBlocking { profiles.prints.delete(id).getOrThrow() }
        val snapshots = repository.loadSnapshots(project.id)
        val resolved = runBlocking { profiles.resolve(project, snapshots).getOrThrow() }
        assertEquals("4", resolved.print["wall_loops"], "snapshot + changes")
        assertEquals(id, resolved.printProfileId)
        assertFalse(resolved.fallback)
    }

    // AC16
    @Test
    fun `AC16 the scratch project keeps its changes in memory and hands them to the new project`() {
        val vm = viewModel()
        vm.prints.onEditClicked(vm.prints.state.value.rows.single().id)
        val editor = vm.prints.state.value.editor!!
        editor.onSectionOpened(id = "strength")
        editor.onTextChanged(rowId = "wall_loops", text = "4")
        editor.onSave()
        assertEquals(0, repository.list().size, "no project yet")
        assertTrue(vm.chips().last().dot)
        vm.import()
        assertEquals("4", stored().changes.print["wall_loops"])
    }

    // real config: the change reaches the engine config of the slice
    @Test
    fun `changes reach the engine config`() {
        val vm = viewModel()
        vm.import()
        vm.editWalls("4")
        vm.editFilamentPrice("33")
        vm.editZOffset("0.2")
        vm.onSliceClicked()
        val config = Files.readText(engine.requests.single().configPath!!)!!
        assertTrue("\"wall_loops\":\"4\"" in config)
        assertTrue("\"filament_cost\":\"33\"" in config)
        assertTrue(Regex("\"z_offset\":\"0\\.2").containsMatchIn(config))
    }

    @Test
    fun `no Strings gap between the prompts`() {
        assertEquals("Discard 2 changes to X?", Strings.Changes.discardTitle(2, "X"))
    }

    private fun EditorViewModel.switchToP2s(): String {
        val p2s = runBlocking { profiles.printers.createFromLibrary(de.crysxd.pocketknife.profiles.store.P2S).getOrThrow().id }
        printers.onPrinterPicked(p2s)
        return p2s
    }

    // ---- review regressions --------------------------------------------------------------------

    @Test
    fun `pending transfer survives process death and the prompt comes back`() {
        val vm = viewModel()
        vm.import()
        vm.editWalls("4")
        vm.switchToP2s()
        assertNotNull(vm.s.changesPrompt)
        assertNotNull(stored().pendingTransfer, "the prompt's changes are stored with the project")
        vm.close()
        // New process: the editor opens the same project and asks again.
        val reopened = viewModel(projectId = stored().id)
        val prompt = assertNotNull(reopened.s.changesPrompt)
        assertEquals("Your changes to 0.20mm Standard", prompt.title)
        reopened.onChangesPromptPicked(SwitchAction.Transfer)
        assertNull(reopened.s.changesPrompt)
        assertEquals("4", stored().changes.print["wall_loops"])
        assertNull(stored().pendingTransfer)
    }

    @Test
    fun `pending transfer is removed when Discard answers the restored prompt`() {
        val vm = viewModel()
        vm.import()
        vm.editWalls("4")
        vm.switchToP2s()
        vm.close()
        val reopened = viewModel(projectId = stored().id)
        reopened.onChangesPromptPicked(SwitchAction.Discard)
        assertNull(stored().pendingTransfer)
        assertTrue(stored().changes.print.isEmpty())
    }

    @Test
    fun `second printer switch while the transfer prompt is up recomputes against the current profile and keeps newer edits`() {
        val vm = viewModel()
        vm.import()
        vm.editWalls("4")
        vm.editFilamentPrice("33")
        val voron = stored().printerId
        vm.switchToP2s()
        assertNotNull(vm.s.changesPrompt)
        // A newer edit while the prompt is up, then back to the first printer: the prompt stays one prompt.
        vm.editWalls("6")
        vm.printers.onPrinterPicked(voron)
        vm.onChangesPromptPicked(SwitchAction.Transfer)
        assertEquals("6", stored().changes.print["wall_loops"], "the newer edit wins over the stored one")
        assertNull(stored().pendingTransfer)
        assertNull(vm.s.changesPrompt)
    }

    @Test
    fun `second switch transfers the changes of the first one against the profile in use at answer time`() {
        val vm = viewModel()
        vm.import()
        vm.editWalls("4")
        val voron = stored().printerId
        vm.switchToP2s()
        vm.printers.onPrinterPicked(voron)
        assertNotNull(vm.s.changesPrompt)
        vm.onChangesPromptPicked(SwitchAction.Transfer)
        assertEquals("4", stored().changes.print["wall_loops"])
    }

    @Test
    fun `Done on a profile the project no longer uses fails and keeps the editor open`() {
        val vm = viewModel()
        vm.import()
        vm.prints.onEditClicked(stored().printProfileId)
        val editor = vm.prints.state.value.editor!!
        editor.onSectionOpened(id = "strength")
        editor.onTextChanged(rowId = "wall_loops", text = "4")
        // The project moves to another profile while the editor is open.
        val custom = runBlocking { profiles.prints.createCustom().getOrThrow().id }
        vm.prints.onPrintProfilePicked(custom)
        editor.onSave()
        assertFalse(editor.state.value.closed, "the editor stays open")
        assertEquals(PromptKind.SaveFailed, editor.state.value.prompt?.kind)
        assertTrue(stored().changes.print.isEmpty())
    }

    @Test
    fun `a new Generic printer stores what Done edits in the printer profile instead of the project`() {
        val vm = viewModel()
        vm.import()
        vm.printers.onAddClicked()
        vm.printers.onGenericPicked()
        val editor = vm.printers.state.value.editor!!
        editor.onTextChanged(rowId = "z_offset", text = "0.3")
        editor.onSave()
        val created = profiles.printers.profiles.value.last()
        assertTrue(created.isCustom)
        assertEquals(created.id, stored().printerId)
        assertTrue(stored().changes.printer.isEmpty(), "Create stores the profile, not a project change")
        val saved = runBlocking { profiles.printers.editCurrent(created.id) }
        assertTrue(saved.getValue("z_offset").startsWith("0.3"))
    }

    @Test
    fun `AC7 print auto switch keeps the effective layer height of the old profile including the project change`() {
        val vm = viewModel()
        vm.import()
        vm.prints.onEditClicked(stored().printProfileId)
        val editor = vm.prints.state.value.editor!!
        editor.onSectionOpened(id = "quality")
        editor.onTextChanged(rowId = "layer_height", text = "0.12")
        editor.onSave()
        vm.switchToP2s()
        val ref = ProfileRef.parsePreset(stored().printProfileId)
        assertNotNull(ref)
        assertTrue(ref.name.startsWith("0.12mm"), "the profile with the project's layer height was picked: ${ref.name}")
    }
}
