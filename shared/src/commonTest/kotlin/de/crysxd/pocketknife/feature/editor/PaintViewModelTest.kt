package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.canvas.CanvasEvent
import de.crysxd.pocketknife.canvas.PlateScript
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.arrange.ArrangeTool
import de.crysxd.pocketknife.feature.arrange.FakePlateArranger
import de.crysxd.pocketknife.feature.paint.PaintBrush
import de.crysxd.pocketknife.feature.paint.FakePaintBridge
import de.crysxd.pocketknife.feature.paint.PaintFile
import de.crysxd.pocketknife.feature.paint.PaintMode
import de.crysxd.pocketknife.feature.paint.PaintStorage
import de.crysxd.pocketknife.feature.paint.PaintSwatch
import de.crysxd.pocketknife.feature.paint.PaintTool
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

/** One test per acceptance criterion of the painting spec that the shared logic implements (over a fake engine session; the brush itself is Orca's `TriangleSelector`, checked by PaintEngineTest). */
@OptIn(ExperimentalCoroutinesApi::class)
class PaintViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private var repoClock = 1L
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { repoClock++ })
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)
    private val bridge = FakePaintBridge()
    private val preferences = InMemoryPreferences()
    private val viewModels = mutableListOf<EditorViewModel>()
    private var closed = 0
    private var penSystem = false

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        viewModels.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun viewModel(
        projectId: String? = null,
        io: kotlinx.coroutines.CoroutineDispatcher = dispatcher,
        engine: SlicingEngine = object : SlicingEngine {
            override val version = "test"
            override fun slice(request: SliceRequest): Flow<SliceEvent> = emptyFlow()
        },
    ) = EditorViewModel(
        threeMf = FakeThreeMf(),
        projectId = projectId,
        repository = repository,
        profiles = profiles,
        engine = engine,
        arranger = FakePlateArranger(),
        importFile = Files::copy,
        workDir = "$dir/work",
        ioDispatcher = io,
        revealDuration = Duration.ZERO,
        preferences = preferences,
        paintBridge = bridge,
        penSignal = { penSystem },
        onClose = { closed++ },
    ).also { viewModels += it }

    private val EditorViewModel.s get() = state.value

    private fun EditorViewModel.add(name: String = "cube.stl") {
        val path = "$dir/$name"
        TestFiles.write(path, TestFiles.boxStl(x = 20f, y = 20f, z = 20f))
        onFilePicked(source = path, fileName = name)
    }

    /** A box: 12 triangles. Opens the workspace on the selected object. */
    private fun EditorViewModel.open() {
        add()
        onToolPicked(ArrangeTool.Paint)
    }

    private var seq = 0

    /**
     * A stroke the way the canvas reports it: one PaintStep per triangle in [from] until [to] (the fake engine paints the triangle named by
     * the ray) with the current brush, then the stroke end. Applied renders are confirmed, as the page does.
     */
    private fun EditorViewModel.stroke(mode: PaintMode = PaintMode.Supports, state: Int = 1, from: Int = 0, to: Int = 3, mesh: Int = 0, end: Boolean = true) {
        for (t in from until to) step(mode = mode, state = state, triangle = t, mesh = mesh, first = t == from)
        if (end) onCanvasEvent(CanvasEvent.PaintStrokeEnd)
    }

    private fun EditorViewModel.step(
        mode: PaintMode = PaintMode.Supports,
        state: Int = 1,
        triangle: Int = 0,
        mesh: Int = 0,
        first: Boolean = false,
        fill: Boolean = false,
        angle: Int = 0,
    ) {
        onCanvasEvent(
            CanvasEvent.PaintStep(
                seq = ++seq, mode = mode, state = state, radiusMm = 2.0, first = first, fill = fill, angleDeg = angle,
                origin = listOf(0.0, 0.0, 0.0), dir = listOf(triangle.toDouble(), mesh.toDouble(), 0.0), camera = listOf(0.0, 0.0, 0.0),
            ),
        )
    }

    private fun EditorViewModel.legend() = s.paint!!.legend.map { it.value }

    private val EditorViewModel.painted get() = s.canvas.objects.single()

    // AC1
    @Test
    fun `AC1 the tools grid has 4 columns with Paint under Move`() {
        val vm = viewModel()
        vm.add()
        val sheet = vm.s.arrange!!
        assertEquals(listOf("Move", "Rotate", "Scale", "Lay on face", "Paint", "Copy", "Cut", "Delete"), sheet.tools.map { it.label })
        assertEquals(listOf(4, 4), sheet.toolRows.map { it.size })
        assertEquals(4, de.crysxd.pocketknife.feature.arrange.ArrangeRenderer.TOOLS_PER_ROW)
        assertEquals(listOf(false, false, false, false, false, false, false, true), sheet.tools.map { it.destructive })
    }

    // AC2
    @Test
    fun `AC2 Paint is enabled for one selected object and needs a selection`() {
        val vm = viewModel()
        vm.add()
        assertTrue(vm.s.arrange!!.tools.first { it.tool == ArrangeTool.Paint }.enabled)
        vm.onEmptyCanvasTapped()
        vm.onPaintOpened()
        assertNull(vm.s.paint, "nothing selected: the workspace does not open")
    }

    // chip-navigation AC18
    @Test
    fun `AC18 no canvas back button while painting with a hidden sidebar`() {
        val vm = viewModel()
        vm.onWindowSizeChanged(widthDp = 1000, heightDp = 700)
        vm.add()
        vm.onSidebarToggleClicked()
        assertNotNull(vm.s.backButton)
        vm.onPaintOpened()
        assertNotNull(vm.s.paint)
        assertNull(vm.s.backButton)
        vm.onPaintCancel()
        assertNotNull(vm.s.backButton)
    }

    // AC3
    @Test
    fun `AC3 the Paint tile shows a dot once the object has paint`() {
        val vm = viewModel()
        vm.open()
        vm.stroke()
        vm.onPaintDone()
        val tile = vm.s.arrange!!.tools.first { it.tool == ArrangeTool.Paint }
        assertTrue(tile.dot)
        assertEquals("Painted", tile.dotLabel)
        assertEquals("cube", vm.s.arrange!!.title, "the object chip is unchanged")
    }

    // AC4
    @Test
    fun `AC4 the workspace opens on the selected object and hides the Arrange sheet`() {
        val vm = viewModel()
        vm.open()
        val paint = assertNotNull(vm.s.paint)
        assertNull(vm.s.arrange)
        assertEquals("Paint", paint.title)
        assertEquals("cube", paint.subtitle)
        assertEquals("Cancel", paint.cancelLabel)
        assertEquals("Done", paint.doneLabel)
        val canvas = assertNotNull(vm.s.canvas.paint)
        assertEquals(vm.painted.id, canvas.objectId)
        assertTrue(canvas.ready)
        assertTrue(vm.s.canvas.paintRenders.isNotEmpty(), "the session's paint comes as a render")
        assertEquals(canvas.epoch, vm.s.canvas.paintRenders.first().epoch)
        assertNull(vm.s.canvas.paintPreview)
        // The Arrange sheet comes back with Done.
        vm.onPaintDone()
        assertNull(vm.s.paint)
        assertNull(vm.s.canvas.paint)
        assertNotNull(vm.s.arrange)
    }

    // AC5
    @Test
    fun `AC5 entering opens an engine session while it shows Preparing model`() {
        val scheduler = dispatcher.scheduler
        val io = StandardTestDispatcher(scheduler)
        val vm = viewModel(io = io)
        vm.add()
        scheduler.advanceUntilIdle()
        vm.onToolPicked(ArrangeTool.Paint)
        assertTrue(vm.s.paint!!.preparing)
        assertEquals("Preparing model…", vm.s.paint!!.preparingText)
        assertFalse(vm.s.paint!!.doneEnabled)
        assertFalse(vm.s.canvas.paint!!.ready, "the canvas isolates the object but waits")
        scheduler.advanceUntilIdle()
        assertFalse(vm.s.paint!!.preparing)
        assertTrue(vm.s.canvas.paint!!.ready)
        assertEquals(1, bridge.opens)
        vm.onPaintCancel()
        scheduler.advanceUntilIdle()
        assertEquals(1, bridge.closed, "leaving closes the engine session")
    }

    @Test
    fun `AC5 leaving while the session is still loading closes it without opening the workspace`() {
        val scheduler = dispatcher.scheduler
        val vm = viewModel(io = StandardTestDispatcher(scheduler))
        vm.add()
        scheduler.advanceUntilIdle()
        vm.onToolPicked(ArrangeTool.Paint)
        vm.onPaintCancel()
        scheduler.advanceUntilIdle()
        assertNull(vm.s.paint)
        assertEquals(bridge.opens, bridge.closed, "a session that did open is closed again")
    }

    @Test
    fun `AC5 a mesh the engine cannot open shows the toast and closes the workspace`() {
        val vm = viewModel()
        vm.add()
        bridge.failOpen = true
        vm.onToolPicked(ArrangeTool.Paint)
        assertNull(vm.s.paint)
        assertEquals("This model can't be painted because the model is not repairable", vm.s.toast?.message)
        assertNotNull(vm.s.arrange)
    }

    // AC6, AC7
    @Test
    fun `AC6 AC7 the top bar and the floating Undo and Clear buttons come from the state`() {
        val vm = viewModel()
        vm.open()
        val paint = vm.s.paint!!
        assertTrue(paint.doneEnabled)
        assertFalse(paint.undoEnabled, "nothing to undo")
        // The Clear trash button sits under Undo (the Reset view button is gone), labelled by mode, disabled without paint.
        assertEquals("Clear support paint", paint.clearAccessibilityLabel)
        assertFalse(paint.clearEnabled)
        vm.onPaintModeSelected(PaintMode.Seam)
        assertEquals("Clear seam paint", vm.s.paint!!.clearAccessibilityLabel)
    }

    // AC8
    @Test
    fun `AC8 each mode has three brushes and remembers its brush`() {
        val vm = viewModel()
        vm.open()
        var paint = vm.s.paint!!
        assertEquals(listOf("Supports", "Seam", "Color"), paint.modes.map { it.label })
        assertEquals(PaintMode.Supports, paint.modes.single { it.selected }.id)
        assertEquals(listOf("Add support", "Block support", "Erase"), paint.brushes.map { it.label })
        assertEquals(listOf(PaintSwatch.Add, PaintSwatch.Block, PaintSwatch.Erase), paint.brushes.map { it.swatch })
        assertEquals(PaintBrush.AddSupport, paint.brushes.single { it.selected }.id)
        vm.onPaintBrushSelected(PaintBrush.BlockSupport)
        assertEquals(PaintBrush.BlockSupport, vm.s.canvas.paint!!.brush)
        vm.onPaintBrushSelected(PaintBrush.NoSeam) // not a Supports brush
        assertEquals(PaintBrush.BlockSupport, vm.s.canvas.paint!!.brush)
        vm.onPaintModeSelected(PaintMode.Seam)
        paint = vm.s.paint!!
        assertEquals(listOf("Seam here", "No seam", "Erase"), paint.brushes.map { it.label })
        assertEquals(PaintBrush.SeamHere, paint.brushes.single { it.selected }.id)
        assertEquals(PaintMode.Seam, vm.s.canvas.paint!!.mode)
        vm.onPaintBrushSelected(PaintBrush.Erase)
        vm.onPaintModeSelected(PaintMode.Supports)
        assertEquals(PaintBrush.BlockSupport, vm.s.paint!!.brushes.single { it.selected }.id, "Supports remembers Block support")
        vm.onPaintModeSelected(PaintMode.Seam)
        assertEquals(PaintBrush.Erase, vm.s.paint!!.brushes.single { it.selected }.id)
    }

    // AC9
    @Test
    fun `AC9 the hint shows while nothing is painted and no warning or toast is up`() {
        val vm = viewModel()
        vm.open()
        assertEquals("One finger to paint · two fingers to move", vm.s.paint!!.hint)
        vm.stroke()
        assertNull(vm.s.paint!!.hint)
        vm.onPaintUndo()
        assertNotNull(vm.s.paint!!.hint)
        vm.stroke(mode = PaintMode.Seam)
        vm.onPaintClear() // the toast hides the hint, as does paint
        assertNull(vm.s.paint!!.hint)
    }

    @Test
    fun `AC9 AC31 the hint names the pen in pen mode`() {
        penSystem = true
        val vm = viewModel()
        vm.open()
        assertTrue(vm.s.paint!!.hint!!.endsWith("fingers to move"))
        assertTrue(vm.s.paint!!.hint!!.startsWith("Pen paints") || vm.s.paint!!.hint!!.startsWith("Pencil paints"))
    }

    // Mac spec
    @Test
    fun `AC11 the hint speaks of the mouse once one was used`() {
        val vm = viewModel()
        vm.open()
        vm.onCanvasEvent(assertNotNull(PlateScript.parseEvent("mouseDetected|")))
        assertEquals("Drag to paint \u00b7 right-drag to turn", vm.s.paint!!.hint)
        vm.onPaintToolSelected(PaintTool.Fill)
        assertEquals("Click to fill \u00b7 right-drag to turn", vm.s.paint!!.hint)
        vm.onPaintCancel()
        vm.onToolPicked(ArrangeTool.Paint)
        vm.onPaintToolSelected(PaintTool.Brush)
        assertEquals("Drag to paint \u00b7 right-drag to turn", vm.s.paint!!.hint, "remembered beyond the workspace")
    }

    @Test
    fun `AC12 a mouse does not switch pen mode on and wins the hint over the pen`() {
        val vm = viewModel()
        vm.open()
        vm.onCanvasEvent(CanvasEvent.MouseDetected)
        assertFalse(vm.s.canvas.paint!!.penMode)
        assertNull(vm.s.paint!!.fingerToggle)
        assertFalse(preferences.penUsed)
        vm.onCanvasEvent(CanvasEvent.PenDetected)
        assertEquals("Drag to paint \u00b7 right-drag to turn", vm.s.paint!!.hint)
    }

    // AC10
    @Test
    fun `AC10 the legend says Painted or None per brush and dims the other mode`() {
        val vm = viewModel()
        vm.open()
        assertEquals(listOf("Add support", "Block support", "Seam here", "No seam"), vm.s.paint!!.legend.map { it.label })
        assertEquals(listOf("None", "None", "None", "None"), vm.legend())
        vm.stroke(state = 2)
        vm.stroke(mode = PaintMode.Seam, from = 5, to = 6)
        assertEquals(listOf("None", "Painted", "Painted", "None"), vm.legend())
        assertEquals(listOf(false, false, true, true), vm.s.paint!!.legend.map { it.dimmed })
        vm.onPaintModeSelected(PaintMode.Seam)
        assertEquals(listOf(true, true, false, false), vm.s.paint!!.legend.map { it.dimmed })
        assertEquals("ON THIS MODEL", vm.s.paint!!.legendTitle)
    }

    // AC11
    @Test
    fun `AC11 brush steps go to the engine in order and each is answered by a render`() {
        val vm = viewModel()
        vm.open()
        vm.onPaintBrushSelected(PaintBrush.BlockSupport)
        assertEquals(2, vm.s.canvas.paint!!.brush.state)
        vm.onPaintBrushSelected(PaintBrush.Erase)
        assertEquals(0, vm.s.canvas.paint!!.brush.state)
        vm.onPaintBrushSelected(PaintBrush.AddSupport)
        bridge.log.clear()
        vm.stroke(from = 2, to = 5, end = false)
        assertEquals(listOf("step tri=2 state=1 first=true", "step tri=3 state=1 first=false", "step tri=4 state=1 first=false"), bridge.log)
        val answers = vm.s.canvas.paintRenders.filter { it.answers != 0 }
        assertEquals(listOf(seq - 2, seq - 1, seq), answers.map { it.answers }, "one render per step, in order")
        assertTrue(answers.all { it.hit && it.data.isNotEmpty() })
        assertEquals(answers.map { it.id }.sorted(), answers.map { it.id })
        vm.onCanvasEvent(CanvasEvent.PaintStrokeEnd)
        assertEquals("Painted", vm.s.paint!!.legend[0].value)
    }

    @Test
    fun `AC11 AC13 a step off the model is answered with a miss and paints nothing`() {
        val vm = viewModel()
        vm.open()
        vm.step(triangle = -1, first = true)
        val miss = vm.s.canvas.paintRenders.last()
        assertFalse(miss.hit)
        assertEquals("", miss.data)
        assertEquals(seq, miss.answers)
        vm.onCanvasEvent(CanvasEvent.PaintStrokeEnd)
        assertFalse(vm.s.paint!!.undoEnabled, "a stroke that painted nothing is no step")
    }

    @Test
    fun `AC11 a stroke that changes nothing is no undo step and renders are forgotten once applied`() {
        val vm = viewModel()
        vm.open()
        vm.stroke()
        vm.stroke() // the same triangles, the same state
        vm.onPaintUndo()
        assertFalse(vm.s.paint!!.undoEnabled, "only the first stroke was a step")
        val last = vm.s.canvas.paintRenders.last().id
        vm.onCanvasEvent(CanvasEvent.PaintApplied(last))
        assertTrue(vm.s.canvas.paintRenders.isEmpty())
    }

    // AC12
    @Test
    fun `AC12 a stroke the canvas takes back leaves no trace`() {
        val vm = viewModel()
        vm.open()
        vm.stroke(from = 0, to = 2)
        vm.stroke(state = 2, from = 5, to = 6, end = false)
        vm.onCanvasEvent(CanvasEvent.PaintStrokeCancel)
        assertTrue(bridge.log.any { it.startsWith("set mesh=0 mode=0 2") }, "the engine went back to the two painted triangles")
        vm.onPaintUndo()
        assertFalse(vm.s.paint!!.undoEnabled, "the cancelled stroke was never a step: one undo took the first stroke back")
        assertEquals(listOf("None", "None", "None", "None"), vm.legend())
    }

    // AC14
    @Test
    fun `AC14 the brush size is 1 to 20 mm and remembered`() {
        val vm = viewModel()
        vm.open()
        assertEquals(4, vm.s.paint!!.sizeMm)
        assertEquals("4 mm", vm.s.paint!!.sizeLabel)
        assertEquals(1, vm.s.paint!!.sizeMinMm)
        assertEquals(20, vm.s.paint!!.sizeMaxMm)
        vm.onPaintSizeChanged(12)
        assertEquals("12 mm", vm.s.paint!!.sizeLabel)
        assertEquals(12, vm.s.canvas.paint!!.sizeMm)
        vm.onPaintSizeChanged(99)
        assertEquals(20, vm.s.paint!!.sizeMm)
        vm.onPaintSizeChanged(0)
        assertEquals(1, vm.s.paint!!.sizeMm)
        assertEquals(1, preferences.paintBrushMm)
        vm.onPaintCancel()
        vm.onToolPicked(ArrangeTool.Paint)
        assertEquals(1, vm.s.paint!!.sizeMm, "the next session starts with the last size")
    }

    // AC35
    @Test
    fun `AC35 the panel switches between Brush and Fill and starts as Brush every time`() {
        val vm = viewModel()
        vm.open()
        var paint = vm.s.paint!!
        assertEquals(listOf("Brush", "Fill"), paint.tools.map { it.label })
        assertEquals(PaintTool.Brush, paint.tools.single { it.selected }.id)
        assertFalse(paint.fillSelected)
        assertFalse(vm.s.canvas.paint!!.fill)
        vm.onPaintToolSelected(PaintTool.Fill)
        paint = vm.s.paint!!
        assertEquals(PaintTool.Fill, paint.tools.single { it.selected }.id)
        assertTrue(paint.fillSelected)
        assertTrue(vm.s.canvas.paint!!.fill, "the canvas sends fill steps now")
        assertEquals(listOf("Add support", "Block support", "Erase"), paint.brushes.map { it.label }, "Fill paints with the selected brush")
        assertEquals("Tap to fill · two fingers to move", paint.hint)
        assertEquals("Stop at edges sharper than", paint.sliderLabel)
        vm.stroke(mode = PaintMode.Seam) // seam paint: no support warning in the way
        assertEquals("Tap to fill · two fingers to move", vm.s.paint!!.hint, "in Fill the hint stays even when paint exists")
        vm.onPaintToolSelected(PaintTool.Brush)
        assertNull(vm.s.paint!!.hint, "the brush hint hides once something is painted")
        assertEquals("Brush size", vm.s.paint!!.sliderLabel)
        vm.onPaintToolSelected(PaintTool.Fill)
        vm.onPaintModeSelected(PaintMode.Seam)
        assertTrue(vm.s.paint!!.fillSelected, "the tool is the same in both modes")
        assertEquals(listOf("Seam here", "No seam", "Erase"), vm.s.paint!!.brushes.map { it.label })
        vm.onPaintToolSelected(PaintTool.Brush)
        assertFalse(vm.s.canvas.paint!!.fill)
        vm.onPaintToolSelected(PaintTool.Fill)
        vm.onPaintCancel()
        vm.onToolPicked(ArrangeTool.Paint)
        assertFalse(vm.s.paint!!.fillSelected, "a new workspace starts with the brush")
    }

    // AC36
    @Test
    fun `AC36 the fill angle is 1 to 10 degrees with 2 by default and remembered`() {
        val vm = viewModel()
        vm.open()
        assertEquals(2, vm.s.paint!!.fillAngleDeg)
        assertEquals("2°", vm.s.paint!!.fillAngleLabel)
        assertEquals(1, vm.s.paint!!.fillAngleMinDeg)
        assertEquals(10, vm.s.paint!!.fillAngleMaxDeg)
        vm.onPaintFillAngleChanged(5)
        assertEquals("5°", vm.s.paint!!.fillAngleLabel)
        assertEquals(5, vm.s.canvas.paint!!.fillAngleDeg)
        assertEquals(4, vm.s.paint!!.sizeMm, "the brush size is separate")
        vm.onPaintFillAngleChanged(200)
        assertEquals(10, vm.s.paint!!.fillAngleDeg)
        vm.onPaintFillAngleChanged(-5)
        assertEquals(1, vm.s.paint!!.fillAngleDeg)
        assertEquals(1, preferences.paintFillAngleDeg)
        vm.onPaintFillAngleChanged(7)
        vm.onPaintCancel()
        vm.onToolPicked(ArrangeTool.Paint)
        assertEquals(7, vm.s.paint!!.fillAngleDeg, "the next session starts with the last angle")
    }

    // AC37
    @Test
    fun `AC37 a fill tap sends one fill step with the angle and is one undo step`() {
        val vm = viewModel()
        vm.open()
        vm.onPaintToolSelected(PaintTool.Fill)
        vm.onPaintFillAngleChanged(45)
        vm.step(triangle = 4, first = true, fill = true, angle = 45)
        vm.onCanvasEvent(CanvasEvent.PaintStrokeEnd)
        assertTrue(bridge.log.contains("fill angle=45"), "the engine got fill and the angle: ${bridge.log}")
        assertEquals(listOf("Painted", "None", "None", "None"), vm.legend())
        assertTrue(vm.s.paint!!.undoEnabled)
        vm.onPaintUndo()
        assertEquals(listOf("None", "None", "None", "None"), vm.legend())
        assertFalse(vm.s.paint!!.undoEnabled, "the fill was one step")
    }

    // AC38a
    @Test
    fun `AC38a the fills of one drag are one undo step`() {
        val vm = viewModel()
        vm.open()
        vm.onPaintToolSelected(PaintTool.Fill)
        for (t in 0 until 3) vm.step(triangle = t, first = t == 0, fill = true, angle = 2)
        vm.onCanvasEvent(CanvasEvent.PaintStrokeEnd)
        assertEquals(3, bridge.log.count { it == "fill angle=2" }, "one engine fill per area: ${bridge.log}")
        assertTrue(vm.s.paint!!.undoEnabled)
        vm.onPaintUndo()
        assertEquals(listOf("None", "None", "None", "None"), vm.legend())
        assertFalse(vm.s.paint!!.undoEnabled, "the drag was one step")
    }

    // AC15
    @Test
    fun `AC15 a multi-part object is painted as one object with a canvas mesh per part`() {
        val vm = viewModel()
        vm.add()
        val project = repository.list().single().id
        val loaded = repository.load(project)!!
        val merged = "$dir/pm.stl"
        val a = "$dir/pa.stl"
        val b = "$dir/pb.stl"
        for (f in listOf(merged, a, b)) TestFiles.write(f, TestFiles.boxStl(x = 10f, y = 10f, z = 10f))
        val multi = repository.create(
            name = "multi",
            objects = listOf(
                de.crysxd.pocketknife.feature.project.NewObject(
                    name = "duo",
                    meshTempPath = merged,
                    parts = listOf(de.crysxd.pocketknife.feature.project.NewPart("a", a), de.crysxd.pocketknife.feature.project.NewPart("b", b)),
                ),
            ),
        )
        assertNotNull(loaded)
        val vm2 = viewModel(projectId = multi.id)
        vm2.onObjectTapped(vm2.s.canvas.objects.single().id)
        vm2.onToolPicked(ArrangeTool.Paint)
        assertEquals(2, vm2.s.canvas.objects.single().parts.size)
        vm2.stroke(mesh = 1)
        vm2.onPaintDone()
        vm2.onBackClicked() // writes the plate now
        dispatcher.scheduler.advanceUntilIdle()
        val saved = repository.load(multi.id)!!.objects.single()
        assertNull(saved.parts[0].supportPaint)
        assertNotNull(saved.parts[1].supportPaint)
    }

    // AC16
    @Test
    fun `AC16 Undo takes strokes back one by one through the engine snapshots`() {
        val vm = viewModel()
        vm.open()
        vm.stroke(state = 1, from = 0, to = 4)
        vm.stroke(state = 2, from = 2, to = 6) // over a part of the first
        assertTrue(vm.s.paint!!.undoEnabled)
        assertEquals(listOf("Painted", "Painted", "None", "None"), vm.legend())
        val before = vm.s.canvas.paintRenders.size
        vm.onPaintUndo()
        assertEquals(before + 1, vm.s.canvas.paintRenders.size, "the engine renders the restored paint")
        assertTrue(vm.s.canvas.paintRenders.last().data.isNotEmpty())
        assertEquals(listOf("Painted", "None", "None", "None"), vm.legend(), "the blocker stroke is gone")
        vm.onPaintUndo()
        assertFalse(vm.s.paint!!.undoEnabled)
        assertEquals(listOf("None", "None", "None", "None"), vm.legend())
        val count = vm.s.canvas.paintRenders.size
        vm.onPaintUndo() // nothing left: no new render
        assertEquals(count, vm.s.canvas.paintRenders.size)
    }

    // AC17
    @Test
    fun `AC17 Clear removes the current mode toasts with Undo and is a step of Undo`() {
        val vm = viewModel()
        vm.open()
        assertFalse(vm.s.paint!!.clearEnabled)
        vm.stroke()
        vm.stroke(mode = PaintMode.Seam, from = 4, to = 7)
        assertTrue(vm.s.paint!!.clearEnabled)
        vm.onPaintClear()
        assertEquals("Support paint cleared", vm.s.toast?.message)
        assertEquals("Undo", vm.s.toast?.actionLabel)
        assertTrue(bridge.log.contains("clear mode=0"))
        assertFalse(vm.s.paint!!.clearEnabled)
        assertEquals(listOf("None", "None", "Painted", "None"), vm.legend(), "the other mode keeps its paint")
        // The toast's Undo brings the cleared paint back.
        vm.onToastActionClicked()
        assertEquals(listOf("Painted", "None", "Painted", "None"), vm.legend())
        // Clear is also a step of the in-workspace Undo.
        vm.onPaintModeSelected(PaintMode.Seam)
        vm.onPaintClear()
        assertEquals("Seam paint cleared", vm.s.toast?.message)
        vm.onPaintUndo()
        assertNull(vm.s.toast, "the Clear toast goes with its step")
        assertEquals("Painted", vm.s.paint!!.legend[2].value)
        // A newer stroke ends the Clear toast's Undo.
        vm.onPaintClear()
        vm.stroke(mode = PaintMode.Seam, from = 8, to = 9)
        assertNull(vm.s.toast)
    }

    // AC18
    @Test
    fun `AC18 Done applies the session as one undo step and a session without changes pushes none`() {
        val vm = viewModel()
        vm.open()
        vm.onPaintDone()
        assertFalse(vm.s.undo.enabled, "nothing changed: no step")
        vm.onToolPicked(ArrangeTool.Paint)
        vm.stroke()
        vm.stroke(mode = PaintMode.Seam, from = 6, to = 12, state = 2)
        vm.onPaintDone()
        assertNull(vm.s.paint)
        assertEquals(de.crysxd.pocketknife.feature.arrange.ArrangePanel.Tools, vm.s.arrange!!.panel)
        val preview = assertNotNull(vm.s.canvas.paintPreview, "the plate points at the new paint")
        assertTrue(vm.s.canvas.paintRenders.any { it.epoch == preview.epoch })
        assertTrue(vm.s.undo.enabled)
        vm.onUndo()
        assertNull(vm.s.canvas.paintPreview, "one undo step takes the paint back")
        assertFalse(vm.s.undo.enabled, "and it was the only step")
    }

    @Test
    fun `AC21 Done writes immutable PKP2 files the project points at`() {
        val vm = viewModel()
        vm.open()
        vm.stroke()
        vm.stroke(mode = PaintMode.Seam, from = 6, to = 12, state = 2)
        vm.onPaintDone()
        val id = repository.list().single().id
        vm.onBackClicked() // writes the plate now
        dispatcher.scheduler.advanceUntilIdle()
        val storage = PaintStorage(repository)
        val painted = repository.load(id)!!.objects.single()
        assertNotNull(painted.supportPaint)
        assertNotNull(painted.seamPaint)
        assertTrue(painted.supportPaint!!.endsWith(".pkp"))
        assertTrue(Files.exists(repository.filePath(id, painted.supportPaint!!)))
        assertEquals(12, storage.header(id, painted.supportPaint!!)!!.triangles)
        assertTrue(storage.header(id, painted.supportPaint!!)!!.has(1))
        assertTrue(storage.header(id, painted.seamPaint!!)!!.has(2))
        // A second session over the stored paint starts from it.
        val reopened = viewModel(projectId = id)
        dispatcher.scheduler.advanceUntilIdle()
        reopened.onObjectTapped(reopened.s.canvas.objects.single().id)
        assertNotNull(reopened.s.canvas.paintPreview)
        reopened.onToolPicked(ArrangeTool.Paint)
        assertEquals(listOf("Painted", "None", "None", "Painted"), reopened.legend())
        assertFalse(reopened.s.paint!!.undoEnabled)
    }

    // AC19
    @Test
    fun `AC19 Cancel discards the session and a toast Undo applies it after all`() {
        val vm = viewModel()
        vm.open()
        vm.onPaintCancel()
        assertNull(vm.s.toast, "no changes: no toast")
        vm.onToolPicked(ArrangeTool.Paint)
        vm.stroke()
        vm.onPaintCancel()
        assertNull(vm.s.paint)
        assertNull(vm.s.canvas.paintPreview)
        assertEquals("Paint changes discarded", vm.s.toast?.message)
        assertEquals("Undo", vm.s.toast?.actionLabel)
        assertFalse(vm.s.undo.enabled)
        vm.onToastActionClicked()
        assertNotNull(vm.s.canvas.paintPreview, "applied as if Done")
        assertTrue(vm.s.undo.enabled)
    }

    // AC20
    @Test
    fun `AC20 back while the workspace is open leaves the workspace not the editor`() {
        val vm = viewModel()
        vm.open()
        vm.stroke()
        vm.onBackClicked()
        assertNull(vm.s.paint)
        assertEquals(0, closed)
        assertNull(vm.s.canvas.paintPreview, "discarded")
        // The arrange back handler (Android back) does the same.
        vm.onToolPicked(ArrangeTool.Paint)
        vm.onArrangeBack()
        assertNull(vm.s.paint)
    }

    // AC21, AC22
    @Test
    fun `AC21 AC22 paint is stored per mesh and linked copies share it`() {
        val vm = viewModel()
        vm.add()
        vm.onObjectDragged(vm.s.canvas.objects.single().id, 100.0, 100.0)
        vm.onToolPicked(ArrangeTool.Copy)
        vm.onLinkCopiesChanged(true)
        vm.onAddCopies()
        assertEquals(2, vm.s.canvas.objects.size)
        val first = vm.s.canvas.objects.first().id
        vm.onObjectTapped(first)
        vm.onToolPicked(ArrangeTool.Paint)
        vm.stroke()
        vm.onPaintDone()
        vm.onBackClicked() // writes the plate now
        dispatcher.scheduler.advanceUntilIdle()
        val project = repository.load(repository.list().single().id)!!
        assertEquals(2, project.objects.size)
        assertNotNull(project.objects[0].supportPaint)
        assertEquals(project.objects[0].supportPaint, project.objects[1].supportPaint, "the clone shares the paint file")
        assertTrue(project.objects[0].supportPaint!!.startsWith("objects/"))
        assertFalse(project.objects[0].supportPaint!!.startsWith("/"), "never an absolute path")
        // Entering again starts from the stored paint.
        vm.onObjectTapped(vm.s.canvas.objects.last().id)
        vm.onToolPicked(ArrangeTool.Paint)
        assertEquals("Painted", vm.s.paint!!.legend[0].value)
    }

    // AC23
    @Test
    fun `AC23 Done makes the result stale and Cancel does not touch the plate`() {
        val vm = viewModel()
        vm.open()
        vm.stroke()
        val editsBefore = vm.s.undo.enabled
        vm.onPaintCancel()
        assertEquals(editsBefore, vm.s.undo.enabled)
        vm.onToastActionClicked() // apply after all
        assertTrue(vm.s.undo.enabled)
    }

    // AC25
    @Test
    fun `AC25 paint that does not match its mesh is dropped by the engine when the workspace opens`() {
        val vm = viewModel()
        vm.open()
        vm.stroke()
        vm.onPaintDone()
        val id = repository.list().single().id
        vm.onBackClicked()
        dispatcher.scheduler.advanceUntilIdle()
        vm.close()
        val project = repository.load(id)!!
        val obj = project.objects.single()
        // A paint file made for a mesh of 30 triangles.
        val bad = PaintStorage(repository).write(id, obj.id, PaintMode.Seam, bridge.pkp2(mapOf(0 to 1), triangles = 30))!!
        repository.save(project.withObjects(listOf(obj.copy(seamPaint = bad))))
        val reopened = viewModel(projectId = id)
        reopened.onObjectTapped(reopened.s.canvas.objects.single().id)
        reopened.onToolPicked(ArrangeTool.Paint)
        assertEquals("Paint on cube was removed because the model changed", reopened.s.toast?.message)
        reopened.onPaintCancel()
        reopened.onBackClicked()
        dispatcher.scheduler.advanceUntilIdle()
        val after = repository.load(id)!!.objects.single()
        assertNull(after.seamPaint)
        assertNotNull(after.supportPaint, "the matching paint stays")
    }

    @Test
    fun `AC21 a PKP1 file of a development build is dropped when the project opens without a toast`() {
        val vm = viewModel()
        vm.open()
        vm.stroke()
        vm.onPaintDone()
        val id = repository.list().single().id
        vm.onBackClicked()
        dispatcher.scheduler.advanceUntilIdle()
        vm.close()
        val project = repository.load(id)!!
        val obj = project.objects.single()
        val old = "objects/${obj.id}.seam.0000.pkp"
        Files.writeBytes(repository.filePath(id, old), byteArrayOf(80, 75, 80, 49, 3, 0, 0, 0, 0, 1, 2))
        repository.save(project.withObjects(listOf(obj.copy(seamPaint = old))))
        val reopened = viewModel(projectId = id)
        assertNull(reopened.s.toast)
        assertNull(repository.load(id)!!.objects.single().seamPaint)
        assertNotNull(repository.load(id)!!.objects.single().supportPaint)
    }

    // AC26, AC27
    @Test
    fun `AC26 AC27 painted support with support off shows the warning and Enable support turns it on`() {
        val vm = viewModel()
        vm.open()
        assertNull(vm.s.paint!!.warning, "no paint yet")
        vm.stroke()
        val warning = vm.s.paint!!.warning
        assertNotNull(warning, "support is off in the default print settings")
        assertEquals("Support is off in the print settings, so painted support does nothing.", warning.text)
        assertEquals("Enable support", warning.actionLabel)
        assertNull(vm.s.paint!!.hint)
        vm.onPaintModeSelected(PaintMode.Seam)
        assertNull(vm.s.paint!!.warning, "Seam mode hides it")
        vm.onPaintModeSelected(PaintMode.Supports)
        vm.onPaintEnableSupportClicked()
        val choice = assertNotNull(vm.s.paint!!.enableSupportChoice)
        assertEquals("This object", choice.objectLabel)
        assertEquals("Whole project", choice.projectLabel)
        vm.onPaintEnableSupportDismissed()
        assertNull(vm.s.paint!!.enableSupportChoice)
        vm.onPaintEnableSupportClicked()
        vm.onPaintEnableSupportPicked(project = false)
        assertNull(vm.s.paint!!.warning, "hides as soon as support is on")
        assertEquals("Support turned on for cube", vm.s.toast?.message)
        // One editor undo step: undo of the plate (after leaving) takes the override back.
        vm.onPaintCancel()
        vm.onUndo()
        vm.onToolPicked(ArrangeTool.Paint)
        vm.stroke()
        assertNotNull(vm.s.paint!!.warning)
    }

    @Test
    fun `AC27 Whole project sets enable_support in the print settings`() {
        val vm = viewModel()
        vm.open()
        vm.stroke()
        assertNotNull(vm.s.paint!!.warning)
        vm.onPaintEnableSupportClicked()
        vm.onPaintEnableSupportPicked(project = true)
        assertNull(vm.s.paint!!.warning)
        assertEquals("Support turned on for the project", vm.s.toast?.message)
    }

    // AC28
    @Test
    fun `AC28 the plate warning after leaving offers Enable support with the same choice`() {
        val vm = viewModel()
        vm.open()
        vm.stroke()
        vm.onPaintDone()
        vm.onArrangeDone()
        assertEquals("Painted support on cube does nothing: support is off.", vm.s.warning)
        assertEquals("Enable support", vm.s.warningActionLabel)
        assertNull(vm.s.enableSupportChoice)
        vm.onEnableSupportWarningClicked()
        val choice = assertNotNull(vm.s.enableSupportChoice)
        assertEquals("This object", choice.objectLabel)
        vm.onPaintEnableSupportDismissed()
        assertNull(vm.s.enableSupportChoice)
        vm.onEnableSupportWarningClicked()
        vm.onPaintEnableSupportPicked(project = false)
        assertNull(vm.s.enableSupportChoice)
        assertNull(vm.s.warning, "support is on for the object")
        assertNull(vm.s.warningActionLabel)
        assertEquals("Support turned on for cube", vm.s.toast?.message)
    }

    @Test
    fun `AC28 the result warns about painted support with support off and Enable support opens the choice`() {
        val engine = object : SlicingEngine {
            override val version = "test"
            override fun slice(request: SliceRequest): Flow<SliceEvent> = kotlinx.coroutines.flow.flow {
                Files.writeText(request.outputPath, "G1 X1 E1\n")
                emit(SliceEvent.Completed(gcodePath = request.outputPath, printTime = Duration.parse("1h"), filamentGrams = 1.0, filamentMillimetres = 10.0))
            }
        }
        val vm = viewModel(engine = engine)
        vm.open()
        vm.stroke()
        vm.onPaintDone()
        vm.onArrangeDone()
        vm.onSliceClicked()
        val warning = vm.s.preview!!.warnings.single()
        assertEquals("Painted support on cube does nothing: support is off.", warning.text)
        assertEquals("Enable support", warning.actionLabel)
        vm.onResultWarningClicked(warning.id)
        assertNotNull(vm.s.enableSupportChoice)
        vm.onPaintEnableSupportPicked(project = true)
        assertEquals("Support turned on for the project", vm.s.toast?.message)
        assertNull(vm.s.preview, "the result is stale: slice again")
    }

    @Test
    fun `AC28 blockers alone do not warn and Whole project clears the plate warning`() {
        val vm = viewModel()
        vm.open()
        vm.stroke(state = 2)
        vm.onPaintDone()
        vm.onArrangeDone()
        assertNull(vm.s.warning, "a blocker works with support off")
        vm.onObjectTapped(vm.s.canvas.objects.single().id)
        vm.onToolPicked(ArrangeTool.Paint)
        vm.stroke(from = 3, to = 6)
        vm.onPaintDone()
        vm.onArrangeDone()
        assertNotNull(vm.s.warning)
        vm.onEnableSupportWarningClicked()
        vm.onPaintEnableSupportPicked(project = true)
        assertNull(vm.s.warning)
    }

    // AC30
    @Test
    fun `AC30 the plate shows paint of the selected object only`() {
        val vm = viewModel()
        vm.open()
        vm.stroke()
        vm.onPaintDone()
        val preview = assertNotNull(vm.s.canvas.paintPreview)
        assertTrue(vm.s.canvas.paintRenders.any { it.epoch == preview.epoch && it.data.isNotEmpty() }, "the engine made the preview geometry")
        vm.onArrangeDone()
        assertNull(vm.s.canvas.paintPreview, "not selected: as before")
        vm.onObjectTapped(vm.s.canvas.objects.single().id)
        assertNotNull(vm.s.canvas.paintPreview)
        vm.onToolPicked(ArrangeTool.Paint)
        assertNull(vm.s.canvas.paintPreview, "the workspace draws it instead")
    }

    // AC31
    @Test
    fun `AC31 pen mode starts from the system the remembered pen or the first pen touch`() {
        var vm = viewModel()
        vm.open()
        assertNull(vm.s.paint!!.fingerToggle)
        assertTrue(vm.s.canvas.paint!!.fingerPaints)
        vm.onCanvasEvent(CanvasEvent.PenDetected)
        assertTrue(vm.s.canvas.paint!!.penMode)
        assertTrue(preferences.penUsed, "remembered")
        assertFalse(vm.s.canvas.paint!!.fingerPaints, "fingers turn")
        vm.onPaintCancel()
        // Remembered pen: pen mode from the start.
        vm.onToolPicked(ArrangeTool.Paint)
        assertTrue(vm.s.canvas.paint!!.penMode)
        vm.onPaintCancel()
        preferences.penUsed = false
        penSystem = true
        vm.onToolPicked(ArrangeTool.Paint)
        assertTrue(vm.s.canvas.paint!!.penMode, "iPadOS Only Draw with Apple Pencil / Android stylus device")
        assertFalse(preferences.penUsed, "the system signal alone is not remembered")
    }

    // AC32
    @Test
    fun `AC32 Paint with finger is off each session and only shown in pen mode`() {
        preferences.penUsed = true
        val vm = viewModel()
        vm.open()
        val toggle = assertNotNull(vm.s.paint!!.fingerToggle)
        assertEquals("Paint with finger", toggle.label)
        assertFalse(toggle.on)
        assertFalse(vm.s.canvas.paint!!.fingerPaints)
        vm.onPaintFingerToggled(true)
        assertTrue(vm.s.paint!!.fingerToggle!!.on)
        assertTrue(vm.s.canvas.paint!!.fingerPaints)
        vm.onPaintCancel()
        vm.onToolPicked(ArrangeTool.Paint)
        assertFalse(vm.s.paint!!.fingerToggle!!.on, "off again in the next session")
    }

    // Canvas wiring
    @Test
    fun `a restarted canvas page gets a new epoch and the session's paint again`() {
        val vm = viewModel()
        vm.open()
        vm.stroke(from = 0, to = 4)
        val epoch = vm.s.canvas.paint!!.epoch
        vm.onCanvasEvent(CanvasEvent.Ready)
        assertNotEquals(epoch, vm.s.canvas.paint!!.epoch)
        val renders = vm.s.canvas.paintRenders
        assertEquals(1, renders.size, "the old renders are forgotten")
        assertEquals(vm.s.canvas.paint!!.epoch, renders.single().epoch)
        assertTrue(renders.single().data.isNotEmpty())
    }

    @Test
    fun `step events of a closed workspace are ignored`() {
        val vm = viewModel()
        vm.add()
        vm.stroke()
        assertNull(vm.s.paint)
        assertNull(vm.s.canvas.paintPreview)
        assertEquals(0, bridge.steps)
        assertContentEquals(emptyList(), repository.load(repository.list().single().id)!!.objects.flatMap { it.paintFiles })
    }
}
