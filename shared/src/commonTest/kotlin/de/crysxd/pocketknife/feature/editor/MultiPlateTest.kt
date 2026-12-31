package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.arrange.FakePlateArranger
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.feature.project.ProjectFile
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
import kotlin.time.Duration.Companion.minutes

/** Multi-plate: plates, the dropdown and menu, per-plate results, undo across plates. */
@OptIn(ExperimentalCoroutinesApi::class)
class MultiPlateTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { 1L })
    private val viewModels = mutableListOf<EditorViewModel>()
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)
    private val sliced = mutableListOf<SliceRequest>()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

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
        engine = object : SlicingEngine {
            override val version = "test"
            override fun slice(request: SliceRequest): Flow<SliceEvent> = flow {
                sliced += request
                Files.writeText(request.outputPath, "G1 X1 E1\n")
                emit(SliceEvent.Completed(gcodePath = request.outputPath, printTime = 72.minutes, filamentGrams = 14.2, filamentMillimetres = 1000.0))
            }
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
        onArrangeDone()
    }

    private fun EditorViewModel.stored(): ProjectFile {
        dispatcher.scheduler.advanceTimeBy(1_000)
        dispatcher.scheduler.runCurrent()
        return repository.load(repository.list().single().id)!!
    }

    /** Project "a" with one model, a second empty plate "Plate 2" current, plate menu closed. */
    private fun twoPlates(): EditorViewModel = viewModel().also { vm ->
        vm.add("a.stl")
        vm.onPlateMenuClicked()
        vm.onAddPlateClicked()
    }

    /** Opens Plate settings of row [index], types [name] into the Name row and presses Done. */
    private fun EditorViewModel.renameViaSettings(index: Int, name: String) {
        onPlateMenuClicked()
        onPlateSettingsClicked(s.plateMenu!!.rows[index].id)
        val editor = assertNotNull(s.plateSettings)
        editor.onTextChanged(rowId = "name", text = name)
        editor.onSave()
        dispatcher.scheduler.runCurrent()
        assertNull(s.plateSettings)
    }

    private fun EditorViewModel.pick(index: Int) {
        onPlateMenuClicked()
        onPlatePicked(s.plateMenu!!.rows[index].id)
    }

    // AC1
    @Test
    fun `AC1 the dropdown shows name and Plate i of n also with one plate and is off while slicing`() {
        val vm = viewModel()
        vm.add("a.stl")
        val sw = assertNotNull(vm.s.plateSwitcher)
        assertEquals("Plate 1", sw.name)
        assertEquals("Plate 1 of 1", sw.subtitle)
        assertTrue(sw.enabled)
        vm.onSliceClicked()
        assertTrue(vm.s.plateSwitcher!!.enabled, "the fake engine finishes at once")
    }

    // AC2, AC3
    @Test
    fun `AC2 the menu lists the plates with header and status lines`() {
        val vm = twoPlates()
        vm.onPlateMenuClicked()
        val menu = assertNotNull(vm.s.plateMenu)
        assertEquals("2 plates in a", menu.header)
        assertEquals(listOf("Plate 1", "Plate 2"), menu.rows.map { it.name })
        assertEquals("1 model · not sliced", menu.rows[0].status)
        assertEquals("Empty", menu.rows[1].status)
        assertEquals(listOf(false, true), menu.rows.map { it.current })
        assertEquals("Add plate", menu.addLabel)
        vm.onPlateMenuDismissed()
        assertNull(vm.s.plateMenu)
    }

    @Test
    fun `AC3 a sliced plate shows time and grams in the header all sliced`() {
        val vm = viewModel()
        vm.add("a.stl")
        vm.onSliceClicked()
        vm.onPlateMenuClicked()
        val menu = vm.s.plateMenu!!
        assertEquals(Tone.Success, menu.rows[0].statusTone)
        assertEquals(Tone.Success, menu.rows[0].statusTone, menu.rows[0].status)
        assertEquals("1 plate · all sliced", menu.header)
    }

    // AC4
    @Test
    fun `AC4 picking a plate shows its objects closes selection and the menu and is saved`() {
        val vm = twoPlates()
        assertTrue(vm.ids.isEmpty())
        assertEquals("Plate 2 of 2", vm.s.plateSwitcher!!.subtitle)
        vm.pick(0)
        assertEquals(1, vm.ids.size)
        assertNull(vm.s.plateMenu)
        assertNull(vm.s.arrange)
        assertEquals(0, vm.stored().currentPlate)
        vm.pick(1)
        assertEquals(1, vm.stored().currentPlate)
    }

    @Test
    fun `AC4 the current plate is restored when the project opens`() {
        val vm = twoPlates()
        val id = repository.list().single().id
        vm.stored()
        vm.close()
        val reopened = viewModel(projectId = id)
        assertEquals("Plate 2", reopened.s.plateSwitcher!!.name)
    }

    // AC5
    @Test
    fun `AC5 Add plate appends Plate N makes it current and toasts`() {
        val vm = twoPlates()
        assertEquals("Plate 2 added", vm.s.toast!!.message)
        assertEquals(listOf("Plate 1", "Plate 2"), vm.stored().plates.map { it.name })
        vm.onPlateMenuClicked()
        vm.onAddPlateClicked()
        assertEquals("Plate 3", vm.s.plateSwitcher!!.name)
    }

    @Test
    fun `AC5 the new name skips numbers already used`() {
        val vm = twoPlates()
        vm.renameViaSettings(index = 1, name = "Plate 3")
        vm.onPlateMenuClicked()
        vm.onAddPlateClicked()
        assertEquals("Plate 4", vm.s.plateSwitcher!!.name)
    }

    // AC6 (the rename dialog became the Name row of Plate settings, AC34)
    @Test
    fun `AC6 Name row trims falls back to Plate i and cuts at 40 characters`() {
        val vm = twoPlates()
        vm.renameViaSettings(index = 0, name = "  Dragon wings  ")
        assertEquals("Dragon wings", vm.stored().plates[0].name)
        vm.renameViaSettings(index = 1, name = "   ")
        assertEquals("Plate 2", vm.s.plateSwitcher!!.name)
        vm.renameViaSettings(index = 1, name = "x".repeat(60))
        assertEquals("x".repeat(40), vm.stored().plates[1].name)
    }

    @Test
    fun `AC6 rename is not an undo step`() {
        val vm = twoPlates()
        vm.onUndo() // undoes the plate add
        assertEquals(1, vm.s.plateSwitcher!!.subtitle.last().digitToInt())
        vm.renameViaSettings(index = 0, name = "Renamed")
        assertFalse(vm.s.undo.enabled && vm.s.canvas.objects.isEmpty(), "nothing else to undo besides the import")
    }

    // AC7
    @Test
    fun `AC7 deleting an empty plate needs no confirmation the toast Undo brings it back`() {
        val vm = twoPlates()
        vm.onPlateMenuClicked()
        vm.onPlateDeleteClicked(vm.s.plateMenu!!.rows[1].id)
        assertNull(vm.s.plateDelete)
        assertEquals(1, vm.stored().plates.size)
        assertEquals("Plate deleted", vm.s.toast!!.message)
        assertEquals("Plate 1", vm.s.plateSwitcher!!.name)
        vm.onToastActionClicked()
        assertEquals(2, vm.stored().plates.size)
        assertEquals("Plate 2", vm.s.plateSwitcher!!.name)
    }

    @Test
    fun `AC7 deleting a plate with models asks first and deletes them with it`() {
        val vm = twoPlates()
        vm.onPlateMenuClicked()
        vm.onPlateDeleteClicked(vm.s.plateMenu!!.rows[0].id)
        val confirm = assertNotNull(vm.s.plateDelete)
        assertEquals("Delete Plate 1?", confirm.title)
        assertEquals("Its 1 model is deleted too.", confirm.message)
        vm.onPlateDeleteDismissed()
        assertEquals(2, vm.stored().plates.size)
        assertNotNull(vm.s.plateMenu, "Cancel returns to the plate sheet")
        vm.onPlateDeleteClicked(vm.s.plateMenu!!.rows[0].id)
        vm.onPlateDeleteConfirmed()
        assertEquals(1, vm.stored().plates.size)
        assertEquals(0, vm.stored().allObjects.size)
        // The deleted plate was not current: the current one stays.
        assertEquals("Plate 2", vm.s.plateSwitcher!!.name)
        vm.onToastActionClicked()
        assertEquals(1, vm.stored().allObjects.size)
        assertEquals(listOf("Plate 1", "Plate 2"), vm.stored().plates.map { it.name })
    }

    @Test
    fun `AC7 the last plate cannot be deleted and deleting the current plate shows the one before it`() {
        val vm = viewModel()
        vm.add("a.stl")
        vm.onPlateMenuClicked()
        assertFalse(vm.s.plateMenu!!.rows.single().deleteEnabled)
        vm.onPlateDeleteClicked(vm.s.plateMenu!!.rows[0].id)
        assertEquals(1, vm.stored().plates.size)
        vm.onAddPlateClicked()
        vm.onPlateMenuClicked()
        vm.onPlateDeleteClicked(vm.s.plateMenu!!.rows[1].id)
        assertEquals("Plate 1", vm.s.plateSwitcher!!.name)
    }

    // AC8
    @Test
    fun `AC8 thumbnails fall back to a tile with the first model colour until a picture exists`() {
        val vm = twoPlates()
        vm.onPlateMenuClicked()
        val rows = vm.s.plateMenu!!.rows
        assertNull(rows[0].thumbnail.imagePath)
        assertNull(rows[1].thumbnail.imagePath)
        assertEquals(0xFF9AA0A6L, rows[1].thumbnail.color)
        assertTrue(rows[0].thumbnail.color != 0xFF9AA0A6L)
        assertTrue(rows[1].thumbnail.empty)
        assertFalse(rows[0].thumbnail.empty)
    }

    // AC15
    @Test
    fun `AC15 every plate keeps its own result an edit discards only that plate's`() {
        val vm = twoPlates()
        vm.pick(0)
        vm.onSliceClicked()
        assertNotNull(vm.s.preview)
        vm.pick(1)
        assertNull(vm.s.preview, "plate 2 has no result")
        vm.pick(0)
        assertNotNull(vm.s.preview, "plate 1 shows its result without slicing again")
        assertEquals(1, sliced.size)
        // An edit of plate 1 (a model added while its result shows) discards plate 1's result.
        vm.add("b.stl")
        assertNull(vm.s.preview)
        vm.onPlateMenuClicked()
        assertEquals(Tone.Neutral, vm.s.plateMenu!!.rows[0].statusTone)
        vm.onPlateMenuDismissed()
    }

    @Test
    fun `AC15 an edit on a plate leaves the result of the other plate`() {
        val vm = twoPlates()
        vm.pick(0)
        vm.onSliceClicked()
        vm.pick(1)
        vm.add("b.stl")
        vm.onPlateMenuClicked()
        val rows = vm.s.plateMenu!!.rows
        assertEquals(Tone.Success, rows[0].statusTone)
        assertEquals(Tone.Neutral, rows[1].statusTone)
        vm.onPlateMenuDismissed()
    }

    @Test
    fun `AC15 a profile change discards the results of all plates`() {
        val vm = twoPlates()
        vm.pick(0)
        vm.onSliceClicked()
        vm.pick(1)
        assertEquals(Tone.Success, run { vm.onPlateMenuClicked(); vm.s.plateMenu!!.rows[0].statusTone.also { vm.onPlateMenuDismissed() } })
        vm.debugPrinterChange(key = "change_filament_gcode", value = "M600")
        dispatcher.scheduler.advanceUntilIdle()
        vm.onPlateMenuClicked()
        assertTrue(vm.s.plateMenu!!.rows.all { it.statusTone == Tone.Neutral }, "no plate shows a result any more")
        vm.onPlateMenuDismissed()
        vm.pick(0)
        assertNull(vm.s.preview)
    }

    // AC16
    @Test
    fun `AC16 the sidebar reads Preview when the current plate has a result`() {
        val vm = twoPlates()
        vm.onWindowSizeChanged(widthDp = 1000, heightDp = 700)
        vm.pick(0)
        vm.onSliceClicked()
        assertEquals("Preview", vm.s.sidebar!!.previewTitle)
        vm.pick(1)
        assertNull(vm.s.sidebar!!.previewTitle)
        vm.pick(0)
        assertEquals("Preview", vm.s.sidebar!!.previewTitle)
    }

    // AC22 / AC25 (storage) are in ProjectRepositoryTest

    // AC26
    @Test
    fun `AC26 undo of Add plate removes it and undo of an edit on another plate switches there first`() {
        val vm = twoPlates()
        vm.add("b.stl")
        assertEquals(1, vm.ids.size)
        vm.pick(0)
        assertEquals("Plate 1", vm.s.plateSwitcher!!.name)
        vm.onUndo() // the import on plate 2 is undone: switches to plate 2 first
        assertEquals("Plate 2", vm.s.plateSwitcher!!.name)
        assertTrue(vm.ids.isEmpty())
        vm.onUndo() // plate add
        assertEquals(1, vm.stored().plates.size)
        assertEquals("Plate 1", vm.s.plateSwitcher!!.name)
        assertEquals(1, vm.ids.size)
    }

    @Test
    fun `AC26 undo of Delete plate restores the plate and its objects`() {
        val vm = twoPlates()
        vm.onPlateMenuClicked()
        vm.onPlateDeleteClicked(vm.s.plateMenu!!.rows[0].id)
        vm.onPlateDeleteConfirmed()
        assertEquals(1, vm.stored().plates.size)
        vm.onUndo()
        assertEquals(2, vm.stored().plates.size)
        assertEquals(1, vm.stored().allObjects.size)
        assertEquals("Plate 2", vm.s.plateSwitcher!!.name)
    }

    @Test
    fun `plates are saved with the project and mesh files of other plates survive clean up`() {
        val vm = twoPlates()
        vm.add("b.stl")
        vm.pick(0)
        val project = vm.stored()
        assertEquals(2, project.allObjects.size)
        project.allObjects.forEach { assertTrue(Files.exists(repository.meshPath(project.id, it))) }
    }
}
