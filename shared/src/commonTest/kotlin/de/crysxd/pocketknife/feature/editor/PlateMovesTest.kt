package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.arrange.ArrangeTool
import de.crysxd.pocketknife.feature.arrange.FakePlateArranger
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.feature.project.ImportedObject
import de.crysxd.pocketknife.feature.project.ProjectFile
import de.crysxd.pocketknife.feature.project.Transform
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** Multi-plate (multi-plate spec AC17 to AC19, AC21, AC23): Cut / Paste, Arrange all plates, plates of a 3MF import. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlateMovesTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { 1L })
    private val viewModels = mutableListOf<EditorViewModel>()
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)
    private val threeMf = FakeThreeMf()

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
        threeMf = threeMf,
        projectId = projectId,
        repository = repository,
        profiles = profiles,
        engine = object : SlicingEngine {
            override val version = "test"
            override fun slice(request: SliceRequest): Flow<SliceEvent> = flow {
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

    private fun EditorViewModel.add(name: String, x: Float = 20f, y: Float = 20f) {
        val path = "$dir/$name"
        TestFiles.write(path, TestFiles.boxStl(x = x, y = y, z = 20f))
        onFilePicked(source = path, fileName = name)
        onArrangeDone()
    }

    private fun EditorViewModel.stored(): ProjectFile {
        dispatcher.scheduler.advanceTimeBy(1_000)
        dispatcher.scheduler.runCurrent()
        return repository.load(repository.list().single().id)!!
    }

    private fun EditorViewModel.cutViaList(vararg objectIds: String) {
        onObjectsClicked()
        onObjectSelectModeToggled()
        objectIds.forEach { onObjectRowChecked(it) }
        onObjectsCutClicked()
    }

    private fun EditorViewModel.addPlate() {
        onPlateMenuClicked()
        onAddPlateClicked()
    }

    private fun EditorViewModel.pasteLabel() = also { onAddClicked() }.s.addSheet?.sources?.firstOrNull { it.source == AddSource.Paste }?.label

    // AC32
    @Test
    fun `AC32 the Add model menu items come from state and list Paste first while the clipboard is not empty`() {
        val vm = viewModel()
        vm.add("a.stl")
        assertEquals("Add model", vm.s.addButton.label)
        assertTrue(vm.s.addButton.enabled)
        vm.onAddClicked()
        assertEquals(listOf(AddSource.File, AddSource.Printables, AddSource.MakerWorld, AddSource.Thingiverse), vm.s.addSheet!!.sources.map { it.source })
        vm.cutViaList(vm.ids.single())
        assertNotNull(vm.s.emptyPlate, "the empty plate card offers the same Add model button")
        vm.onAddClicked()
        assertEquals(AddSource.Paste, vm.s.addSheet!!.sources.first().source)
        assertEquals("Paste 1 model", vm.pasteLabel())
        vm.onAddSourcePicked(AddSource.Paste)
        assertEquals(1, vm.ids.size)
    }

    // AC17
    @Test
    fun `AC17 Cut in the Objects select bar moves the ticked objects to the clipboard in one undo step`() {
        val vm = viewModel()
        vm.add("a.stl")
        vm.add("b.stl")
        val (a, b) = vm.ids
        vm.onObjectsClicked()
        vm.onObjectSelectModeToggled()
        assertEquals(false, vm.s.objects!!.footer!!.cutEnabled, "nothing ticked")
        vm.onObjectRowChecked(a)
        assertTrue(vm.s.objects!!.footer!!.cutEnabled)
        vm.onObjectsCutClicked()
        assertEquals(listOf(b), vm.ids)
        assertEquals("1 model cut; paste with Add model", vm.s.toast!!.message)
        assertEquals("Paste 1 model", vm.pasteLabel())
        assertEquals(listOf(a), vm.stored().clipboard.map { it.id })
        vm.onUndo()
        assertEquals(setOf(a, b), vm.ids.toSet())
        assertNull(vm.pasteLabel(), "Undo takes the objects back out of the clipboard")
    }

    @Test
    fun `AC17 Cut tool of the Arrange sheet cuts the selected object and a cut clone keeps its group`() {
        val vm = viewModel()
        vm.add("a.stl")
        val a = vm.ids.single()
        vm.onObjectRowTapped(a)
        assertEquals(ArrangeTool.Cut, vm.s.arrange!!.tools.first { it.tool == ArrangeTool.Cut }.tool)
        assertEquals("Cut", vm.s.arrange!!.tools.first { it.tool == ArrangeTool.Cut }.label)
        vm.onToolPicked(ArrangeTool.Cut)
        assertTrue(vm.ids.isEmpty())
        assertNull(vm.s.arrange)
        assertEquals(listOf(a), vm.stored().clipboard.map { it.id })
    }

    // AC18
    @Test
    fun `AC18 the clipboard accumulates is saved with the project and keeps its meshes`() {
        val vm = viewModel()
        vm.add("a.stl")
        vm.add("b.stl")
        vm.add("c.stl")
        val (a, b, c) = vm.ids
        vm.cutViaList(a)
        vm.cutViaList(b)
        assertEquals("Paste 2 models", vm.pasteLabel())
        val project = vm.stored()
        assertEquals(listOf(a, b), project.clipboard.map { it.id })
        assertEquals(listOf(c), project.objects.map { it.id })
        // Mesh files of clipboard objects are not collected as unused.
        vm.onUndo()
        vm.onUndo()
        vm.cutViaList(a)
        dispatcher.scheduler.advanceTimeBy(5_000)
        assertTrue(Files.exists(repository.meshPath(project.id, project.clipboard.first())))
        val reopened = viewModel(project.id)
        dispatcher.scheduler.advanceTimeBy(1_000)
        assertEquals("Paste 1 model", reopened.pasteLabel())
    }

    // AC19
    @Test
    fun `AC19 Paste puts the clipboard on the current plate keeps a fitting position and Undo returns it`() {
        val vm = viewModel()
        vm.add("a.stl")
        val a = vm.ids.single()
        val position = vm.stored().objects.single().transform.position
        vm.cutViaList(a)
        vm.addPlate()
        vm.onAddClicked()
        val item = vm.s.addSheet!!.sources.first()
        assertEquals(AddSource.Paste, item.source)
        assertEquals("Paste 1 model", item.label)
        vm.onAddSourcePicked(AddSource.Paste)
        val project = vm.stored()
        assertEquals(listOf(a), project.plate.objects.map { it.id }, "on the current plate")
        assertEquals(position, project.plate.objects.single().transform.position, "it fits, so it keeps its place")
        assertTrue(project.clipboard.isEmpty())
        assertEquals("1 model pasted", vm.s.toast!!.message)
        assertNull(vm.pasteLabel())
        vm.onUndo()
        assertTrue(vm.ids.isEmpty())
        assertEquals("Paste 1 model", vm.pasteLabel())
    }

    @Test
    fun `AC19 Paste places a model into free space when its old spot is taken`() {
        val vm = viewModel()
        vm.add("a.stl")
        val a = vm.ids.single()
        val position = vm.stored().objects.single().transform.position
        vm.cutViaList(a)
        vm.add("c.stl")
        assertEquals(position, vm.stored().objects.single().transform.position, "c took the free centre")
        vm.onPasteClicked()
        val objects = vm.stored().objects
        assertEquals(2, objects.size)
        assertNotEquals(position, objects.first { it.id == a }.transform.position)
        assertTrue(vm.s.canvas.objects.none { it.error }, "nothing overlaps")
    }

    // AC21
    @Test
    fun `AC21 Arrange all plates fills the plates in order creates new ones and Undo restores all`() {
        val vm = viewModel()
        repeat(3) { vm.add("big$it.stl", x = 200f, y = 200f) }
        assertEquals(1, vm.stored().plates.size)
        val ids = vm.stored().plate.objects.map { it.id }
        vm.onArrangeAllPlates()
        val project = vm.stored()
        assertEquals(listOf("Plate 1", "Plate 2", "Plate 3"), project.plates.map { it.name })
        assertEquals(ids.map { listOf(it) }, project.plates.map { p -> p.objects.map { it.id } })
        assertEquals("Arranged on 3 plates", vm.s.toast!!.message)
        assertEquals(0, project.currentPlate, "the current plate stays")
        vm.onToastActionClicked()
        assertEquals(1, vm.stored().plates.size)
        assertEquals(ids.toSet(), vm.stored().plate.objects.map { it.id }.toSet())
    }

    @Test
    fun `AC21 Arrange all plates keeps a model larger than the bed on its plate`() {
        val vm = viewModel()
        vm.add("small.stl")
        vm.add("huge.stl", x = 900f, y = 20f)
        val huge = vm.stored().plate.objects.last().id
        vm.onArrangeAllPlates()
        val project = vm.stored()
        assertEquals(1, project.plates.size, "no plate is created for a model that fits nowhere")
        assertTrue(huge in project.plate.objects.map { it.id })
        assertEquals("1 model doesn't fit", vm.s.toast!!.message)
    }

    @Test
    fun `AC21a Arrange all plates puts objects with different filament slots on separate plates`() {
        val first = viewModel()
        repeat(4) { first.add("m$it.stl") }
        val project = first.stored()
        val slot = project.filamentIds.first()
        val objects = project.plate.objects.mapIndexed { i, o -> o.copy(filamentSlot = i % 2) }
        repository.save(project.copy(filamentIds = listOf(slot, slot)).withObjects(objects))
        val vm = viewModel(projectId = project.id)
        vm.onArrangeAllPlates()
        val plates = vm.stored().plates
        val ids = objects.map { it.id }
        assertEquals(listOf(listOf(ids[0], ids[2]), listOf(ids[1], ids[3])), plates.map { p -> p.objects.map { it.id } })
    }

    // AC23
    private fun twoPlateFile() {
        fun obj(name: String, plate: Int) = ImportedObject(name = name, meshPath = "$dir/$name.stl".also { TestFiles.write(it, TestFiles.boxStl(x = 20f, y = 20f, z = 20f)) }, transform = Transform(position = listOf(110.0, 110.0, 0.0)), plate = plate)
        threeMf.objects = listOf(obj("a", 0), obj("b", 1), obj("c", 1))
        threeMf.plateNames = listOf("Base", "")
        TestFiles.write("$dir/two.3mf", ByteArray(4))
    }

    @Test
    fun `AC23 a multi-plate 3MF becomes a new project with its plates and names`() {
        twoPlateFile()
        val vm = viewModel()
        vm.onFilePicked(source = "$dir/two.3mf", fileName = "two.3mf")
        val project = vm.stored()
        assertEquals(listOf("Base", "Plate 2"), project.plates.map { it.name })
        assertEquals(listOf(listOf("a"), listOf("b", "c")), project.plates.map { p -> p.objects.map { it.name } })
        assertEquals(0, project.currentPlate)
    }

    @Test
    fun `AC23 a multi-plate 3MF opened into an open editor appends its plates and shows the first new one`() {
        val vm = viewModel()
        vm.add("mine.stl")
        twoPlateFile()
        vm.onFilePicked(source = "$dir/two.3mf", fileName = "two.3mf")
        val project = vm.stored()
        assertEquals(listOf("Plate 1", "Base", "Plate 3"), project.plates.map { it.name })
        assertEquals(listOf(1, 1, 2), project.plates.map { it.objects.size })
        assertEquals(1, project.currentPlate)
        assertEquals(listOf("a"), project.plate.objects.map { it.name })
        assertEquals(1, vm.ids.size, "the canvas shows the first new plate")
        vm.onUndo()
        assertEquals(1, vm.stored().plates.size)
    }

    @Test
    fun `AC23 a single plate 3MF opened into an open editor goes onto the current plate`() {
        val vm = viewModel()
        vm.add("mine.stl")
        twoPlateFile()
        threeMf.plateNames = listOf("Only")
        threeMf.objects = threeMf.objects.map { it.copy(plate = 0) }
        vm.onFilePicked(source = "$dir/two.3mf", fileName = "two.3mf")
        val project = vm.stored()
        assertEquals(1, project.plates.size)
        assertEquals(4, project.plate.objects.size)
    }
}
