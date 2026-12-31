package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.arrange.FakePlateArranger
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.settings.editor.EditRow
import de.crysxd.pocketknife.settings.editor.EditState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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

/** Multi-color AC13a (delete) and AC13b (Model settings) of the objects ticked in select mode. */
@OptIn(ExperimentalCoroutinesApi::class)
class MultiObjectActionsTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { 1L })
    private val viewModels = mutableListOf<EditorViewModel>()
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        viewModels.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun viewModel() = EditorViewModel(
        threeMf = FakeThreeMf(),
        projectId = null,
        repository = repository,
        profiles = profiles,
        engine = object : SlicingEngine {
            override val version = "test"
            override fun slice(request: SliceRequest): Flow<SliceEvent> = flow { kotlinx.coroutines.awaitCancellation() }
        },
        arranger = FakePlateArranger(),
        importFile = Files::copy,
        workDir = "$dir/work",
        ioDispatcher = dispatcher,
        revealDuration = Duration.ZERO,
    ).also { viewModels += it }

    private val EditorViewModel.s get() = state.value

    private val EditorViewModel.ids get() = s.canvas.objects.map { it.id }

    private fun EditorViewModel.add(name: String, x: Float = 20f) {
        val path = "$dir/$name"
        TestFiles.write(path, TestFiles.boxStl(x = x, y = 20f, z = 20f))
        onFilePicked(source = path, fileName = name)
    }

    /** Three models "a", "b", "c" on the plate, Objects sheet open. */
    private fun threeObjects(): EditorViewModel = viewModel().also { vm ->
        vm.add("a.stl")
        vm.add("b.stl", x = 25f)
        vm.add("c.stl", x = 30f)
        vm.onArrangeDone()
    }

    private fun EditorViewModel.stored(): de.crysxd.pocketknife.feature.project.ProjectFile {
        dispatcher.scheduler.advanceTimeBy(1_000)
        dispatcher.scheduler.runCurrent()
        return repository.load(repository.list().single().id)!!
    }

    private fun EditorViewModel.overridesOf(id: String) = stored().objects.first { it.id == id }.overrides

    /** Sets [key] = [text] as an override of one model through its own Model settings. */
    private fun EditorViewModel.override(id: String, key: String, text: String) {
        onObjectRowTapped(objectId = id)
        onModelSettingsOpened()
        s.modelSettings!!.onTextChanged(rowId = key, text = text)
        s.modelSettings!!.onSave()
        onArrangeDone()
    }

    private fun EditorViewModel.tick(vararg ids: String) {
        onObjectsClicked()
        onObjectSelectModeToggled()
        ids.forEach { onObjectRowChecked(objectId = it) }
    }

    private fun EditState.row(key: String): EditRow = sections.flatMap { it.rows }.first { it.id == key }

    // AC13a
    @Test
    fun multiColorAC13aFooterHasSettingsAndDeleteButtonsForWholeObjects() {
        val vm = threeObjects()
        vm.tick()
        var footer = vm.s.objects!!.footer!!
        assertFalse(footer.settingsEnabled)
        assertFalse(footer.deleteEnabled)
        assertEquals("Edit settings", footer.settingsA11y)
        vm.onObjectRowChecked(objectId = vm.ids[0])
        vm.onObjectRowChecked(objectId = vm.ids[1])
        footer = vm.s.objects!!.footer!!
        assertTrue(footer.settingsEnabled && footer.deleteEnabled)
        assertEquals("Edit settings of 2 objects", footer.settingsA11y)
        assertEquals("Delete 2 objects", footer.deleteA11y)
        assertEquals("Set filament", footer.label)
    }

    @Test
    fun multiColorAC13aATickedPartDisablesDeleteAndSettingsAndShowsTheHint() {
        val vm = threeObjects()
        vm.tick(vm.ids[0])
        // A part row ticked (here: the object's own single part key) behaves like any part.
        vm.onObjectRowChecked(objectId = vm.ids[1], partId = "p")
        // Unknown part keys still count as parts: the footer must not offer whole-object actions.
        val list = vm.s.objects!!
        assertFalse(list.footer!!.deleteEnabled)
        assertFalse(list.footer!!.settingsEnabled)
        assertEquals("Delete and settings work on whole objects", list.note)
        assertTrue(list.footer!!.enabled, "Set filament still works")
        val before = vm.ids
        vm.onObjectsDeleteClicked()
        vm.onObjectsSettingsClicked()
        assertEquals(before, vm.ids, "nothing deleted")
        assertNull(vm.s.modelSettings)
    }

    @Test
    fun multiColorAC13aDeleteRemovesTheTickedObjectsInOneUndoStepAndLeavesSelectMode() {
        val vm = threeObjects()
        val (a, b, c) = vm.ids
        vm.override(id = c, key = "wall_loops", text = "5")
        vm.tick(a, c)
        vm.onObjectsDeleteClicked()
        assertEquals(listOf(b), vm.ids)
        assertEquals("2 objects deleted", vm.s.toast?.message)
        assertEquals("Undo", vm.s.toast?.actionLabel)
        assertNull(vm.s.objects, "the sheet closes so the toast shows, select mode ended")
        assertEquals(listOf(b), vm.stored().objects.map { it.id })
        // The Undo tool reverts the whole delete in one step.
        vm.onUndo()
        assertEquals(listOf(a, b, c), vm.ids)
        assertEquals("5", vm.overridesOf(c)["wall_loops"])
    }

    @Test
    fun multiColorAC13aToastUndoRestoresAllAtTheirOriginalIndicesWithTheirSettings() {
        val vm = threeObjects()
        val (a, b, c) = vm.ids
        vm.override(id = a, key = "wall_loops", text = "4")
        vm.tick(a, c)
        vm.onObjectsDeleteClicked()
        vm.onToastActionClicked()
        assertEquals(listOf(a, b, c), vm.ids)
        assertEquals("4", vm.overridesOf(a)["wall_loops"])
        assertNull(vm.s.toast)
    }

    @Test
    fun multiColorAC13aDeletingOneObjectReusesTheSingleDeleteText() {
        val vm = threeObjects()
        vm.tick(vm.ids[1])
        vm.onObjectsDeleteClicked()
        assertEquals("Deleted “b”", vm.s.toast?.message)
    }

    @Test
    fun multiColorAC13aDeletingEverythingShowsTheEmptyPlate() {
        val vm = threeObjects()
        vm.tick(*vm.ids.toTypedArray())
        vm.onObjectsDeleteClicked()
        assertEquals(emptyList(), vm.ids)
        assertNull(vm.s.objects, "the sheet closes with nothing left")
        vm.onToastActionClicked()
        assertEquals(3, vm.ids.size)
    }

    // AC13b
    @Test
    fun multiColorAC13bSettingsOpensModelSettingsForTheTickedObjectsAndShowsMixed() {
        val vm = threeObjects()
        val (a, b, c) = vm.ids
        vm.override(id = a, key = "wall_loops", text = "5")
        vm.override(id = b, key = "sparse_infill_density", text = "40")
        vm.tick(a, b)
        vm.onObjectsSettingsClicked()
        assertNull(vm.s.objects, "the sheet closes")
        val state = vm.s.modelSettings!!.state.value
        assertEquals("Model settings", state.title)
        assertEquals("2 objects", state.caption)
        assertEquals("Mixed", state.row("wall_loops").value)
        assertEquals("Mixed", state.row("sparse_infill_density").value)
        assertTrue(state.row("wall_loops").fromLibrary, "marked as overridden")
        assertNotEquals("Mixed", state.row("layer_height").value, "equal across the objects: the value")
        vm.s.modelSettings!!.onCancel()
        // One object: its name, no Mixed.
        vm.tick(c)
        vm.onObjectsSettingsClicked()
        assertEquals("c", vm.s.modelSettings!!.state.value.caption)
    }

    @Test
    fun multiColorAC13bAChangedRowIsSetOnEveryObjectAndUntouchedRowsKeepTheirOwnValue() {
        val vm = threeObjects()
        val (a, b, c) = vm.ids
        vm.override(id = a, key = "wall_loops", text = "5")
        vm.override(id = b, key = "sparse_infill_density", text = "40")
        vm.tick(a, b)
        vm.onObjectsSettingsClicked()
        vm.s.modelSettings!!.onTextChanged(rowId = "layer_height", text = "0.12")
        assertEquals("Mixed", vm.s.modelSettings!!.state.value.row("wall_loops").value, "untouched stays Mixed")
        vm.s.modelSettings!!.onTextChanged(rowId = "sparse_infill_density", text = "20")
        assertNotEquals("Mixed", vm.s.modelSettings!!.state.value.row("sparse_infill_density").value)
        vm.s.modelSettings!!.onSave()
        assertNull(vm.s.modelSettings)
        for (id in listOf(a, b)) {
            assertEquals("0.12", vm.overridesOf(id)["layer_height"])
            assertEquals("20%", vm.overridesOf(id)["sparse_infill_density"])
        }
        assertEquals("5", vm.overridesOf(a)["wall_loops"], "untouched row keeps the object's own override")
        assertNull(vm.overridesOf(b)["wall_loops"])
        assertTrue(vm.overridesOf(c).isEmpty(), "unticked object untouched")
    }

    @Test
    fun multiColorAC13bSettingAMixedRowToTheValueOfTheFirstObjectStillAppliesToAll() {
        val vm = threeObjects()
        val (a, b) = vm.ids
        vm.override(id = a, key = "wall_loops", text = "5")
        vm.tick(a, b)
        vm.onObjectsSettingsClicked()
        vm.s.modelSettings!!.onTextChanged(rowId = "wall_loops", text = "5")
        vm.s.modelSettings!!.onSave()
        assertEquals("5", vm.overridesOf(b)["wall_loops"])
    }

    @Test
    fun multiColorAC13bResetRemovesTheOverrideOnAllTickedObjects() {
        val vm = threeObjects()
        val (a, b, c) = vm.ids
        vm.override(id = a, key = "wall_loops", text = "5")
        vm.override(id = b, key = "wall_loops", text = "3")
        vm.override(id = b, key = "layer_height", text = "0.1")
        vm.tick(a, b)
        vm.onObjectsSettingsClicked()
        vm.s.modelSettings!!.onResetFieldRequested("wall_loops")
        vm.s.modelSettings!!.onPromptConfirmed()
        assertNotEquals("Mixed", vm.s.modelSettings!!.state.value.row("wall_loops").value)
        vm.s.modelSettings!!.onSave()
        assertNull(vm.overridesOf(a)["wall_loops"])
        assertNull(vm.overridesOf(b)["wall_loops"])
        assertEquals("0.1", vm.overridesOf(b)["layer_height"], "other overrides stay")
        assertTrue(vm.overridesOf(c).isEmpty())
    }

    @Test
    fun multiColorAC13bResetAllRemovesEveryOverrideOfTheTickedObjects() {
        val vm = threeObjects()
        val (a, b) = vm.ids
        vm.override(id = a, key = "wall_loops", text = "5")
        vm.override(id = b, key = "layer_height", text = "0.1")
        vm.tick(a, b)
        vm.onObjectsSettingsClicked()
        assertTrue(vm.s.modelSettings!!.state.value.canResetAll)
        vm.s.modelSettings!!.onResetAll()
        vm.s.modelSettings!!.onPromptConfirmed()
        vm.s.modelSettings!!.onSave()
        assertTrue(vm.overridesOf(a).isEmpty())
        assertTrue(vm.overridesOf(b).isEmpty())
    }

    @Test
    fun multiColorAC13bDoneIsOneUndoStepForAllObjects() {
        val vm = threeObjects()
        val (a, b) = vm.ids
        vm.tick(a, b)
        vm.onObjectsSettingsClicked()
        vm.s.modelSettings!!.onTextChanged(rowId = "wall_loops", text = "6")
        vm.s.modelSettings!!.onSave()
        assertEquals("6", vm.overridesOf(a)["wall_loops"])
        assertEquals("6", vm.overridesOf(b)["wall_loops"])
        vm.onUndo()
        assertNull(vm.overridesOf(a)["wall_loops"])
        assertNull(vm.overridesOf(b)["wall_loops"])
    }

    private fun assertNotEquals(unexpected: String, actual: String, message: String? = null) =
        assertTrue(unexpected != actual, message ?: "unexpected <$unexpected>")
}
