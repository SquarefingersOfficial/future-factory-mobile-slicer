package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.TestPaths
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.models.HandyModel
import de.crysxd.pocketknife.feature.models.HandyModelCatalog
import de.crysxd.pocketknife.feature.models.HandyModelWriter
import de.crysxd.pocketknife.feature.models.ShapeMesh
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.feature.settings.GeneratedLicenses
import de.crysxd.pocketknife.model.StlReader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

/** built-in models spec. */
@OptIn(ExperimentalCoroutinesApi::class)
class HandyModelsTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { 1L })
    private val preferences = InMemoryPreferences()
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)
    private val viewModels = mutableListOf<EditorViewModel>()
    private val copied = mutableListOf<String>()

    private val engine = object : SlicingEngine {
        override val version: String = "test"
        override fun slice(request: SliceRequest): Flow<SliceEvent> = flow { awaitCancellation() }
    }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() {
        viewModels.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private val bundledDir = "${TestPaths.REPO_ROOT}/tools/models/dist/models"

    private fun copyBundled(name: String, destination: String) {
        copied += name
        Files.copy(from = "$bundledDir/$name", to = destination)
    }

    private fun viewModel(
        io: kotlinx.coroutines.CoroutineDispatcher = dispatcher,
        copy: (String, String) -> Unit = ::copyBundled,
    ) = EditorViewModel(
        threeMf = de.crysxd.pocketknife.feature.project.FakeThreeMf(),
        projectId = null,
        repository = repository,
        profiles = profiles,
        engine = engine,
        arranger = de.crysxd.pocketknife.feature.arrange.FakePlateArranger(),
        importFile = Files::copy,
        copyBundledModel = copy,
        workDir = "$dir/work",
        ioDispatcher = io,
        revealDuration = Duration.ZERO,
        background = FakeBackgroundSlicing(notificationsEnabled = true),
        preferences = preferences,
    ).also { viewModels += it }

    private val EditorViewModel.s get() = state.value

    private fun EditorViewModel.pick(model: HandyModel) {
        onAddClicked()
        onHandyModelPicked(model)
    }

    private fun written(model: HandyModel): String {
        val path = "$dir/${model.name}.stl"
        HandyModelWriter(::copyBundled).write(model = model, path = path)
        return path
    }

    @Test
    fun `AC1 the sheet has the sources then the test models and the shapes`() {
        val vm = viewModel()
        vm.onAddClicked()
        val sheet = assertNotNull(vm.s.addSheet)
        assertEquals("Add model", sheet.title)
        assertEquals("Cancel", sheet.cancelLabel)
        assertEquals(listOf(AddSource.File, AddSource.Printables, AddSource.MakerWorld, AddSource.Thingiverse), sheet.sources.map { it.source })
        assertEquals(listOf("Test models", "Shapes"), sheet.sections.map { it.title })
        assertEquals(listOf("3DBenchy", "Voron cube", "FDM test", "Orca cube", "Orca tolerance test", "Orca string hell"), sheet.sections[0].items.map { it.label })
        assertEquals(listOf("Cube", "Cylinder", "Cone", "Disc", "Torus"), sheet.sections[1].items.map { it.label })
        assertTrue(sheet.sections[0].items.all { it.size == null })
        assertEquals("20 × 20 × 20 mm", sheet.sections[1].items[0].size)
        assertEquals("Ø 50 × 3 mm", sheet.sections[1].items[3].size)
        assertEquals("Ø 40 × 10 mm", sheet.sections[1].items[4].size)
        assertEquals("3DBenchy", sheet.sections[0].items[0].accessibilityLabel)
        assertEquals("Cube, 20 × 20 × 20 mm", sheet.sections[1].items[0].accessibilityLabel)
    }

    @Test
    fun `AC2 picking a model closes the sheet and creates the project with it without an explanation`() {
        val vm = viewModel()
        vm.pick(HandyModel.Benchy)
        assertNull(vm.s.addSheet)
        assertNull(vm.s.addSourceSheet)
        assertNull(vm.s.dialog)
        assertNull(vm.s.blockingLoader)
        assertEquals(1, vm.s.canvas.objects.size)
        assertEquals("3DBenchy", repository.list().single().name)
        assertEquals(listOf("benchy.stlgz"), copied)
        assertTrue(preferences.hiddenAddSourceSheets.isEmpty())
        assertTrue(Files.list("$dir/work").none { it.endsWith(".stl") || it.endsWith(".stlgz") })
    }

    @Test
    fun `AC2 a second model is added to the same project`() {
        val vm = viewModel()
        vm.pick(HandyModel.Cube)
        vm.pick(HandyModel.Disc)
        assertEquals(2, vm.s.canvas.objects.size)
        assertEquals("Cube", repository.list().single().name)
    }

    @Test
    fun `AC2 a source row closes the sheet and continues with that source`() {
        val vm = viewModel()
        vm.onAddClicked()
        vm.onAddSourcePicked(AddSource.Printables)
        assertNull(vm.s.addSheet)
        assertEquals(AddSource.Printables, vm.s.addSourceSheet?.source)
        vm.onAddSourceDismissed()
        preferences.hiddenAddSourceSheets = setOf(AddSource.File.name)
        vm.onAddClicked()
        vm.onAddSourcePicked(AddSource.File)
        assertNull(vm.s.addSheet)
        assertTrue(vm.s.filePicker)
    }

    @Test
    fun `AC3 dismissing closes the sheet and adds nothing`() {
        val vm = viewModel()
        vm.onAddClicked()
        vm.onAddSheetDismissed()
        assertNull(vm.s.addSheet)
        assertTrue(vm.s.canvas.objects.isEmpty())
        assertTrue(repository.list().isEmpty())
        // A tap that arrives after the sheet closed is ignored.
        vm.onHandyModelPicked(HandyModel.Cube)
        assertTrue(vm.s.canvas.objects.isEmpty())
    }

    @Test
    fun `AC3 plus and picks are ignored while importing so nothing is added twice`() {
        val io = StandardTestDispatcher()
        val vm = viewModel(io = io)
        vm.pick(HandyModel.Benchy)
        assertEquals(false, vm.s.addButton.enabled)
        vm.onHandyModelPicked(HandyModel.Cube)
        vm.onAddClicked()
        assertNull(vm.s.addSheet)
        var rounds = 0
        while (vm.s.canvas.objects.isEmpty() && rounds++ < 100) io.scheduler.advanceUntilIdle()
        io.scheduler.advanceUntilIdle()
        assertEquals(1, vm.s.canvas.objects.size)
        assertEquals("3DBenchy", repository.list().single().name)
    }

    @Test
    fun `AC3 an import that starts while the sheet is open closes it`() {
        val vm = viewModel(io = StandardTestDispatcher())
        vm.onAddClicked()
        vm.onFilePicked(source = "$dir/missing.stl", fileName = "missing.stl")
        assertNull(vm.s.addSheet)
        vm.onHandyModelPicked(HandyModel.Cube)
        assertTrue(copied.isEmpty())
    }

    @Test
    fun `AC3 plus is ignored while slicing and a slice closes the sheet`() {
        val vm = viewModel()
        vm.pick(HandyModel.Cube)
        vm.onAddClicked()
        assertNotNull(vm.s.addSheet)
        vm.onSliceClicked()
        if (vm.s.notificationExplainer != null) vm.onNotificationExplainerDismissed()
        assertNull(vm.s.addSheet)
        vm.onAddClicked()
        assertNull(vm.s.addSheet)
        vm.onHandyModelPicked(HandyModel.Disc)
        assertEquals(listOf<String>(), copied)
    }

    @Test
    fun `AC4 shapes are watertight and face outward and stand on the plate`() {
        for (model in listOf(HandyModel.Cube, HandyModel.Cylinder, HandyModel.Cone, HandyModel.Disc, HandyModel.Torus)) {
            val path = written(model)
            val vertices = ArrayList<Triple<Float, Float, Float>>()
            StlReader.readVertices(path = path, chunkVertices = 999) { v, count ->
                repeat(count) { vertices += Triple(v[it * 3], v[it * 3 + 1], v[it * 3 + 2]) }
            }
            val triangles = vertices.chunked(3)
            val edges = triangles.flatMap { (a, b, c) -> listOf(a to b, b to c, c to a) }
            assertEquals(edges.size, edges.toSet().size, "$model: a directed edge is used twice")
            val all = edges.toSet()
            assertTrue(edges.all { (from, to) -> (to to from) in all }, "$model: open edge")
            val volume = triangles.sumOf { (a, b, c) ->
                (a.first.toDouble() * (b.second.toDouble() * c.third - b.third.toDouble() * c.second) -
                    a.second.toDouble() * (b.first.toDouble() * c.third - b.third.toDouble() * c.first) +
                    a.third.toDouble() * (b.first.toDouble() * c.second - b.second.toDouble() * c.first)) / 6.0
            }
            assertTrue(volume > 0, "$model: volume $volume")
            assertEquals(0f, vertices.minOf { it.third }, "$model: not on Z = 0")
        }
        assertEquals(128, ShapeMesh.SEGMENTS)
        assertEquals(12L, StlReader.inspect(written(HandyModel.Cube)).triangles)
        assertEquals(512L, StlReader.inspect(written(HandyModel.Cylinder)).triangles)
        assertEquals(256L, StlReader.inspect(written(HandyModel.Cone)).triangles)
        assertEquals(64, ShapeMesh.TUBE_SEGMENTS)
        assertEquals(16384L, StlReader.inspect(written(HandyModel.Torus)).triangles)
    }

    @Test
    fun `AC4 AC5 every model has its size and shapes show it on the tile`() {
        val expected = mapOf(
            HandyModel.Benchy to Triple(60, 31, 48),
            HandyModel.VoronCube to Triple(30, 30, 30),
            HandyModel.FdmTest to Triple(75, 70, 92),
            HandyModel.OrcaCube to Triple(30, 30, 30),
            HandyModel.ToleranceTest to Triple(58, 14, 6),
            HandyModel.StringHell to Triple(40, 40, 41),
            HandyModel.Cube to Triple(20, 20, 20),
            HandyModel.Cylinder to Triple(20, 20, 20),
            HandyModel.Cone to Triple(20, 20, 20),
            HandyModel.Disc to Triple(50, 50, 3),
            HandyModel.Torus to Triple(40, 40, 10),
        )
        val tiles = HandyModelCatalog.sections.flatMap { it.items }.associateBy { it.model }
        assertEquals(HandyModel.entries.toSet(), tiles.keys)
        for ((model, size) in expected) {
            val actual = StlReader.inspect(written(model)).size
            val (x, y, z) = size
            assertEquals(size, Triple(actual.x.roundToInt(), actual.y.roundToInt(), actual.z.roundToInt()), "$model is $actual")
            val label = when (model) {
                HandyModel.Cube -> "$x × $y × $z mm"
                HandyModel.Cylinder, HandyModel.Cone, HandyModel.Disc, HandyModel.Torus -> "Ø $x × $z mm"
                else -> null
            }
            assertEquals(label, tiles.getValue(model).size)
        }
    }

    @Test
    fun `AC6 a bundled model that cannot be read shows import failed and leaves the plate`() {
        var fail = false
        val vm = viewModel(copy = { name, destination -> if (fail) error("gone") else copyBundled(name, destination) })
        vm.pick(HandyModel.Cube)
        fail = true
        vm.pick(HandyModel.VoronCube)
        assertEquals(Strings.importFailedTitle("Voron cube.stl"), assertNotNull(vm.s.dialog).title)
        assertEquals(1, vm.s.canvas.objects.size)
        assertNull(vm.s.blockingLoader)
        assertTrue(vm.s.addButton.enabled)
    }

    @Test
    fun `AC6 a damaged bundled file shows import failed`() {
        val vm = viewModel(copy = { _, destination -> TestFiles.write(destination, "not gzip".encodeToByteArray()) })
        vm.pick(HandyModel.Benchy)
        assertNotNull(vm.s.dialog)
        assertTrue(vm.s.canvas.objects.isEmpty())
        assertTrue(repository.list().isEmpty())
    }

    @Test
    fun `AC7 the licenses list all six models with author and link`() {
        val entries = GeneratedLicenses.components.associateBy { it.id }
        for ((id, author) in listOf("3dbenchy" to "Creative Tools", "voron-cube" to "Voron Design", "fdm-test" to "Autodesk", "orca-test-models" to "OrcaSlicer")) {
            val entry = assertNotNull(entries[id])
            assertTrue(author in entry.notice.orEmpty())
            assertTrue(entry.url.orEmpty().startsWith("https://"))
            assertTrue(entry.textIds.all { it in GeneratedLicenses.texts })
        }
    }
}
