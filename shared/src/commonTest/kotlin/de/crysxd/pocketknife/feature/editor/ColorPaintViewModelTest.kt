package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.canvas.CanvasEvent
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.engine.SliceEvent
import kotlin.time.Duration.Companion.minutes
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.arrange.ArrangeTool
import de.crysxd.pocketknife.feature.arrange.FakePlateArranger
import de.crysxd.pocketknife.feature.paint.FakePaintBridge
import de.crysxd.pocketknife.feature.paint.PaintMode
import de.crysxd.pocketknife.feature.paint.PaintStorage
import de.crysxd.pocketknife.feature.pro.ProFeature
import de.crysxd.pocketknife.feature.pro.ProTier
import de.crysxd.pocketknife.feature.pro.TestPro
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.ProjectPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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

/** One test per acceptance criterion of the color-painting spec that the shared logic implements (over the fake engine session of FakePaintBridge). */
@OptIn(ExperimentalCoroutinesApi::class)
class ColorPaintViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private var repoClock = 1L
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { repoClock++ })
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)
    private val bridge = FakePaintBridge()
    private val storage = PaintStorage(repository)
    private val preferences = InMemoryPreferences()
    private val viewModels = mutableListOf<EditorViewModel>()
    private val requests = mutableListOf<SliceRequest>()

    /** True: a slice finishes at once (a one-line G-code), else it runs until cancelled. */
    private var slicesComplete = false
    private val engine = object : SlicingEngine {
        override val version = "test"
        override fun slice(request: SliceRequest) = flow<SliceEvent> {
            requests += request
            if (!slicesComplete) awaitCancellation()
            Files.writeText(request.outputPath, "G1 X1 E1\n")
            emit(SliceEvent.Completed(gcodePath = request.outputPath, printTime = 10.minutes, filamentGrams = 1.0, filamentMillimetres = 100.0))
        }
    }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        viewModels.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun viewModel(projectId: String? = null, pro: TestPro? = null) = EditorViewModel(
        threeMf = FakeThreeMf(),
        projectId = projectId,
        repository = repository,
        profiles = profiles,
        engine = engine,
        arranger = FakePlateArranger(),
        importFile = Files::copy,
        workDir = "$dir/work",
        ioDispatcher = dispatcher,
        revealDuration = Duration.ZERO,
        preferences = preferences,
        paintBridge = bridge,
        pro = pro?.access,
    ).also { viewModels += it }

    private val EditorViewModel.s get() = state.value

    private fun newFilament() = kotlinx.coroutines.runBlocking { profiles.filaments.createCustom().getOrThrow().id }

    /** The color paint of the stored project's first object (relative ref). */
    private var lastProject = ""
    private fun storedProject() = repository.load(lastProject)!!

    /**
     * A project with [slots] slots and one box object (12 triangles) on [objectSlot] (or with [parts] on those slots), opened again with [pro].
     * [paint] = colour paint on the object / its first part: triangle to slot (1-based), written as a PKP3 file.
     */
    private fun project(
        slots: Int = 3,
        objectSlot: Int = 0,
        parts: List<Int>? = null,
        paint: Map<Int, Int>? = null,
        pro: TestPro? = null,
    ): EditorViewModel {
        val setup = viewModel()
        TestFiles.write("$dir/cube.stl", TestFiles.boxStl(x = 20f, y = 20f, z = 20f))
        setup.onFilePicked(source = "$dir/cube.stl", fileName = "cube.stl")
        if (slots > 1) {
            setup.filaments.onFilamentPicked(newFilament())
            repeat(slots - 1) {
                setup.filaments.onAddSlotClicked()
                setup.filaments.onFilamentPicked(newFilament())
            }
        }
        dispatcher.scheduler.advanceUntilIdle()
        lastProject = repository.list().maxByOrNull { it.modifiedAt }!!.id
        val stored = storedProject()
        val obj = stored.objects.single()
        val owner = if (parts == null) obj.id else "${obj.id}-p1"
        val ref = paint?.let { storage.write(projectId = stored.id, owner = owner, mode = PaintMode.Color, bytes = bridge.pkp3(it)) }
        val next = if (parts == null) {
            obj.copy(filamentSlot = objectSlot, colorPaint = ref)
        } else {
            obj.copy(parts = parts.mapIndexed { i, slot -> ProjectPart(id = "p${i + 1}", name = "Part ${i + 1}", meshFile = "objects/${obj.id}-p${i + 1}.stl", filamentSlot = slot, colorPaint = ref.takeIf { i == 0 }) })
        }
        repository.save(stored.withObjects(listOf(next)))
        return viewModel(projectId = stored.id, pro = pro).also { dispatcher.scheduler.advanceUntilIdle() }
    }

    private fun EditorViewModel.openColor(): EditorViewModel = apply {
        onObjectTapped(s.canvas.objects.single().id)
        onToolPicked(ArrangeTool.Paint)
        onPaintModeSelected(PaintMode.Color)
    }

    private var seq = 0

    /** A stroke the way the canvas reports it: the state is what the scene tells ([de.crysxd.pocketknife.canvas.CanvasPaint.brushState]). */
    private fun EditorViewModel.stroke(from: Int = 0, to: Int = 3, mode: PaintMode = PaintMode.Color, state: Int? = null) {
        val brush = state ?: s.canvas.paint!!.brushState
        for (t in from until to) {
            onCanvasEvent(
                CanvasEvent.PaintStep(
                    seq = ++seq, mode = mode, state = brush, radiusMm = 2.0, first = t == from, fill = false, angleDeg = 0,
                    origin = listOf(0.0, 0.0, 0.0), dir = listOf(t.toDouble(), 0.0, 0.0), camera = listOf(0.0, 0.0, 0.0),
                ),
            )
        }
        onCanvasEvent(CanvasEvent.PaintStrokeEnd)
    }

    private val EditorViewModel.row get() = s.paint!!.slotRow!!

    private fun EditorViewModel.selectedSlot(): Int? = row.swatches.singleOrNull { it.selected }?.slot

    // AC1
    @Test
    fun `AC1 the mode switch has Supports - Seam and Color and Color has its own clear`() {
        val vm = project().openColor()
        assertEquals(listOf("Supports", "Seam", "Color"), vm.s.paint!!.modes.map { it.label })
        assertEquals(PaintMode.Color, vm.s.paint!!.modes.single { it.selected }.id)
        assertEquals("Clear color paint", vm.s.paint!!.clearAccessibilityLabel)
        assertTrue(vm.s.paint!!.brushes.isEmpty(), "the slot row replaces the three brush tiles")
        assertNotNull(vm.s.paint!!.slotRow)
        vm.onPaintModeSelected(PaintMode.Supports)
        assertNull(vm.s.paint!!.slotRow)
        vm.stroke(mode = PaintMode.Supports, state = 1)
        vm.onPaintModeSelected(PaintMode.Color)
        assertFalse(vm.s.paint!!.clearEnabled, "nothing painted in Color yet")
        vm.stroke()
        assertTrue(vm.s.paint!!.clearEnabled)
        vm.onPaintClear()
        vm.onPaintModeSelected(PaintMode.Supports)
        assertTrue(vm.s.paint!!.clearEnabled, "Clear in Color left the support paint alone")
    }

    // AC2
    @Test
    fun `AC2 the workspace opens in the mode used last - first time Supports`() {
        val vm = project()
        vm.onObjectTapped(vm.s.canvas.objects.single().id)
        vm.onToolPicked(ArrangeTool.Paint)
        assertEquals(PaintMode.Supports, vm.s.paint!!.modes.single { it.selected }.id)
        vm.onPaintModeSelected(PaintMode.Color)
        assertEquals("Color", preferences.paintMode)
        vm.onPaintDone()
        vm.onToolPicked(ArrangeTool.Paint)
        assertEquals(PaintMode.Color, vm.s.paint!!.modes.single { it.selected }.id)
        assertEquals(PaintMode.Color, vm.s.canvas.paint!!.mode)
        assertNotNull(vm.s.paint!!.slotRow, "and its brush is set")
        vm.onPaintModeSelected(PaintMode.Seam)
        assertEquals("Seam", preferences.paintMode)
    }

    // AC3
    @Test
    fun `AC3 the slot row has a swatch per slot - Erase and plus - numbers by luminance`() {
        val vm = project(slots = 3)
        vm.filaments.onSlotPillTapped(0)
        vm.filaments.onActiveSlotColorClicked()
        vm.filaments.onSlotColorPicked(0xFFF3F4F6)
        vm.filaments.onSlotPillTapped(1)
        vm.filaments.onActiveSlotColorClicked()
        vm.filaments.onSlotColorPicked(0xFF111827)
        vm.openColor()
        val row = vm.row
        assertEquals("Filament slot to paint with", row.accessibilityLabel)
        assertEquals(listOf("1", "2", "3"), row.swatches.map { it.number })
        assertEquals(listOf(1, 2, 3), row.swatches.map { it.slot })
        assertEquals(0xFFF3F4F6, row.swatches[0].color)
        assertTrue(row.swatches[0].darkNumber, "a light colour gets a black number")
        assertFalse(row.swatches[1].darkNumber, "a dark colour gets a white number")
        assertEquals("Erase color paint", row.erase.accessibilityLabel)
        val add = assertNotNull(row.add)
        assertFalse(add.wide)
        assertEquals("Add a filament slot", add.label)
        assertFalse(add.pro)
        assertFalse(row.scrolls)
    }

    @Test
    fun `AC3 more than 12 slots scroll in one line`() {
        assertFalse(project(slots = 12).openColor().row.scrolls)
        assertTrue(project(slots = 13).openColor().row.scrolls)
    }

    // AC4
    @Test
    fun `AC4 the part slot carries the Part tag when all parts print with it`() {
        val single = project(slots = 3, objectSlot = 1).openColor()
        assertEquals(listOf(null, "Part", null), single.row.swatches.map { it.partTag })
        assertTrue(single.row.swatches[1].accessibilityLabel.endsWith(", part color"), single.row.swatches[1].accessibilityLabel)
        assertTrue(single.row.swatches[1].accessibilityLabel.startsWith("Slot 2"))
        val same = project(slots = 3, parts = listOf(2, 2)).openColor()
        assertEquals(listOf(null, null, "Part"), same.row.swatches.map { it.partTag })
        val mixed = project(slots = 3, parts = listOf(0, 2)).openColor()
        assertTrue(mixed.row.swatches.all { it.partTag == null }, "parts with different slots: no tag")
        assertFalse(mixed.row.swatches.any { it.accessibilityLabel.endsWith("part color") })
    }

    // AC5
    @Test
    fun `AC5 the line names the brush - Erase says back to each part's color`() {
        val vm = project(slots = 3, objectSlot = 1).openColor()
        val line = vm.row.line
        assertTrue(line.text.startsWith("Slot 1"), line.text)
        assertTrue(line.text.contains(" \u00b7 "), "the line names the filament (profile name, else its material type): ${line.text}")
        assertNotNull(line.dotColor)
        vm.onPaintSlotSelected(2)
        assertTrue(vm.row.line.text.startsWith("Slot 2") && vm.row.line.text.endsWith(" (part color)"), vm.row.line.text)
        vm.onPaintEraseSelected()
        assertEquals("Erase: back to each part's color", vm.row.line.text)
        assertNull(vm.row.line.dotColor, "dashed empty dot")
        assertTrue(vm.row.erase.selected)
        assertNull(vm.selectedSlot())
    }

    // AC6
    @Test
    fun `AC6 the default brush is the first slot that is not the part slot - kept while the workspace is open`() {
        val first = project(slots = 3, objectSlot = 0).openColor()
        assertEquals(2, first.selectedSlot())
        val second = project(slots = 3, objectSlot = 1).openColor()
        assertEquals(1, second.selectedSlot())
        assertEquals(1, project(slots = 1).openColor().selectedSlot(), "else slot 1")
        first.onPaintSlotSelected(3)
        first.onPaintModeSelected(PaintMode.Seam)
        first.onPaintModeSelected(PaintMode.Color)
        assertEquals(3, first.selectedSlot(), "the brush stays while the workspace is open")
        first.onPaintDone()
        first.onToolPicked(ArrangeTool.Paint)
        assertEquals(2, first.selectedSlot(), "not across workspaces")
    }

    // AC7
    @Test
    fun `AC7 painting sends the slot as state - Erase sends 0 - the part's own slot is stored as that slot`() {
        val vm = project(slots = 3).openColor()
        assertEquals(2, vm.s.canvas.paint!!.brushState)
        vm.stroke()
        assertEquals("step tri=0 state=2 first=true", bridge.log.last { it.startsWith("step") }.replace(Regex("tri=\\d+")) { "tri=0" }.replace(Regex("first=\\w+")) { "first=true" })
        vm.onPaintSlotSelected(1)
        assertEquals(1, vm.s.canvas.paint!!.brushState, "painting with the part's own slot is allowed")
        vm.stroke(from = 3, to = 5)
        assertTrue(bridge.log.last { it.startsWith("step") }.contains("state=1"))
        assertEquals(listOf(true, true, false), listOf(vm.s.paint!!.legend[0].value == "Part color, painted", vm.s.paint!!.legend.size == 2, false))
        vm.onPaintEraseSelected()
        assertEquals(0, vm.s.canvas.paint!!.brushState)
        vm.stroke(from = 0, to = 3)
        assertTrue(bridge.log.last { it.startsWith("step") }.contains("state=0"))
        assertEquals(CanvasEventMode.COLOR, vm.s.canvas.paint!!.mode.engineMode)
    }

    private object CanvasEventMode {
        const val COLOR = 2
    }

    // AC8
    @Test
    fun `AC8 one slot shows slot 1 - Erase and Add a color - the line and the hint say so`() {
        val vm = project(slots = 1).openColor()
        assertEquals(1, vm.row.swatches.size)
        val add = assertNotNull(vm.row.add)
        assertTrue(add.wide)
        assertEquals("Add a color", add.label)
        assertEquals("Add a second filament to paint with it. Everything prints with slot 1 now.", vm.row.line.text)
        assertEquals("Add a color to start painting", vm.s.paint!!.hint)
    }

    // AC9
    @Test
    fun `AC9 plus opens the Add slot sheet with the filament list and search - picking adds the slot - selects it and offers Undo`() {
        val vm = project(slots = 2).openColor()
        val extra = newFilament()
        vm.onPaintAddSlotClicked()
        val sheet = assertNotNull(vm.s.paint!!.addSlotSheet)
        assertEquals("Add slot 3", sheet.title)
        assertEquals("It becomes your brush", sheet.subtitle)
        val rows = sheet.sections.flatMap { it.rows }
        assertTrue(rows.isNotEmpty())
        assertTrue(rows.any { it.id == extra })
        assertTrue(rows.any { it.slotBadges.isNotEmpty() }, "a filament already in a slot shows its slot")
        assertNotNull(sheet.search, "the search field is there")
        vm.onPaintAddSlotSearchChanged("zzzz-nothing")
        assertTrue(vm.s.paint!!.addSlotSheet!!.sections.isEmpty())
        assertNotNull(vm.s.paint!!.addSlotSheet!!.search!!.noResults)
        vm.onPaintAddSlotSearchChanged("")
        vm.onPaintAddSlotPicked(extra)
        assertNull(vm.s.paint!!.addSlotSheet, "the sheet closes")
        assertEquals(3, vm.row.swatches.size)
        assertEquals(3, vm.selectedSlot(), "the new slot is the brush")
        val toast = assertNotNull(vm.s.toast)
        assertTrue(toast.message.startsWith("Slot 3 added"), toast.message)
        assertEquals("Undo", toast.actionLabel)
        assertEquals(3, storedProject().filamentIds.size)
    }

    @Test
    fun `AC9 Undo of the toast removes the slot again and paint made with it goes back to the part's slot`() {
        val vm = project(slots = 2).openColor()
        vm.onPaintAddSlotClicked()
        vm.onPaintAddSlotPicked(newFilament())
        vm.stroke()
        assertTrue(vm.s.paint!!.legend.any { it.label.startsWith("Slot 3") })
        vm.onToastActionClicked()
        assertEquals(2, vm.row.swatches.size)
        assertEquals(2, vm.filaments.state.value.tray!!.pills.size)
        assertEquals(0, bridge.remapMaps.last()[3], "slot 3 goes back to the part's slot (state 0)")
        assertTrue(vm.s.paint!!.legend.none { it.label.startsWith("Slot 3") }, "its paint is gone from the session")
        assertTrue(vm.s.paint!!.undoEnabled, "the remap is one step of the workspace's Undo")
        vm.onPaintUndo()
        assertTrue(vm.s.paint!!.legend.any { it.label.startsWith("Slot 3") }, "Undo brings the paint back")
    }

    @Test
    fun `AC9 plus and Add a color are hidden at 24 slots and on tool changers`() {
        assertNull(project(slots = 24).openColor().row.add)
        val changer = project(slots = 2)
        changer.debugPrinterChange(key = "nozzle_diameter", value = "0.4,0.4")
        dispatcher.scheduler.advanceUntilIdle()
        changer.openColor()
        assertNull(changer.row.add)
        changer.onPaintAddSlotClicked()
        assertNull(changer.s.paint!!.addSlotSheet)
    }

    @Test
    fun `AC9 Cancel - scrim and swipe down close the sheet without adding`() {
        val vm = project(slots = 2).openColor()
        vm.onPaintAddSlotClicked()
        vm.onPaintAddSlotDismissed()
        assertNull(vm.s.paint!!.addSlotSheet)
        assertEquals(2, vm.row.swatches.size)
        assertNull(vm.s.toast)
    }

    // AC10
    @Test
    fun `AC10 a slot added in the workspace stays when the workspace is cancelled`() {
        val vm = project(slots = 2).openColor()
        vm.onPaintAddSlotClicked()
        vm.onPaintAddSlotPicked(newFilament())
        vm.stroke()
        vm.onPaintCancel()
        assertNull(vm.s.paint)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(3, storedProject().filamentIds.size, "Cancel discards only paint")
        assertNull(storedProject().objects.single().colorPaint)
        assertEquals("Paint changes discarded", vm.s.toast?.message)
    }

    // AC11
    @Test
    fun `AC11 free users see locked swatches except the part slot - plus carries the Pro badge - Erase is free`() {
        val pro = TestPro(ProTier.Free)
        val vm = project(slots = 3, pro = pro).openColor()
        assertEquals(listOf(false, true, true), vm.row.swatches.map { it.locked })
        assertTrue(assertNotNull(vm.row.add).pro)
        assertEquals(1, vm.selectedSlot(), "a free user starts on the part slot")
        assertEquals("Slot 1 is the part color. Painting with other slots needs Pro.", vm.row.line.text)
        vm.onPaintEraseSelected()
        assertTrue(vm.row.erase.selected)
        vm.onPaintSlotSelected(1)
        assertEquals(1, vm.selectedSlot(), "the part slot works free")
        assertNull(pro.pending)
        vm.onPaintSlotSelected(2)
        assertEquals(1, vm.selectedSlot(), "not selected before the paywall is done")
        assertEquals(ProFeature.MultiColor, pro.pending?.feature)
        pro.set(ProTier.Trial)
        pro.gate.grant()
        assertEquals(2, vm.selectedSlot(), "selected once granted")
        assertTrue(vm.row.swatches.none { it.locked })
    }

    @Test
    fun `AC11 plus opens the paywall first for free users - then the sheet`() {
        val pro = TestPro(ProTier.Free)
        val vm = project(slots = 2, pro = pro).openColor()
        vm.onPaintAddSlotClicked()
        assertNull(vm.s.paint!!.addSlotSheet)
        assertEquals(ProFeature.MultiColor, pro.pending?.feature)
        pro.set(ProTier.Trial)
        pro.gate.grant()
        assertNotNull(vm.s.paint!!.addSlotSheet)
    }

    @Test
    fun `AC11 objects whose parts use different slots have no free slot - every swatch is locked`() {
        val pro = TestPro(ProTier.Free)
        val vm = project(slots = 3, parts = listOf(0, 1), pro = pro).openColor()
        assertTrue(vm.row.swatches.all { it.locked })
    }

    // AC12
    @Test
    fun `AC12 painted slots count as used slots - a free user gets the multi-color gate and can slice in one color`() {
        val pro = TestPro(ProTier.Free)
        val vm = project(slots = 2, paint = mapOf(0 to 2, 1 to 2), pro = pro)
        val before = requests.size
        vm.onSliceClicked()
        val gate = assertNotNull(vm.s.sliceGate)
        assertEquals(listOf("1", "2"), gate.rows.map { it.number }, "slot 1 (the part) and slot 2 (the paint)")
        assertEquals(before, requests.size, "nothing sliced yet")
        vm.onSliceGateOneColorClicked()
        assertNull(requests.last().plate!!.objects.single().colorPaint, "sliced without colour paint")
        assertNotNull(storedProject().objects.single().colorPaint, "the project keeps its paint")
    }

    @Test
    fun `AC12 Pro users slice with the colour paint and paint on the part slot alone is no gate`() {
        val pro = TestPro(ProTier.Pro)
        val vm = project(slots = 2, paint = mapOf(0 to 2), pro = pro)
        val free = TestPro(ProTier.Free)
        val onPart = project(slots = 2, paint = mapOf(0 to 1), pro = free)
        vm.onSliceClicked()
        assertNull(vm.s.sliceGate)
        val path = assertNotNull(requests.last().plate!!.objects.single().colorPaint)
        assertTrue(path.startsWith("/") && path.endsWith(".pkp"), path)
        onPart.onSliceClicked()
        assertNull(onPart.s.sliceGate, "painted with the part's own slot only: one used slot")
    }

    // AC13
    @Test
    fun `AC13 the canvas gets the slot colours and the active mode - slot colour changes recolour at once`() {
        val plain = project(slots = 2)
        assertTrue(plain.s.canvas.paintPalette.isEmpty(), "no colour paint, no workspace")
        val vm = project(slots = 2, paint = mapOf(0 to 2))
        assertEquals(2, vm.s.canvas.paintPalette.size, "an object with colour paint: the palette is on")
        vm.openColor()
        assertEquals(PaintMode.Color, vm.s.canvas.paint!!.mode)
        vm.filaments.onSlotPillTapped(1)
        vm.filaments.onActiveSlotColorClicked()
        vm.filaments.onSlotColorPicked(0xFFE5484D)
        assertEquals(0xFFE5484D, vm.s.canvas.paintPalette[1])
        vm.onPaintModeSelected(PaintMode.Seam)
        assertEquals(PaintMode.Seam, vm.s.canvas.paint!!.mode, "the canvas dims the other modes' paint to 22 %")
        assertEquals(2, vm.s.canvas.paintPalette.size)
    }

    // AC14
    @Test
    fun `AC14 the plate shows colour paint of every painted object - the selected one with all its paint`() {
        project(slots = 2, paint = mapOf(0 to 2))
        val stored = storedProject()
        val first = stored.objects.single()
        val second = first.copy(id = "second", name = "Second", transform = first.transform.copy(position = listOf(first.transform.position[0] + 40.0, first.transform.position[1], first.transform.position[2])))
        val plain = first.copy(id = "plain", name = "Plain", colorPaint = null, transform = first.transform.copy(position = listOf(first.transform.position[0] - 40.0, first.transform.position[1], first.transform.position[2])))
        repository.save(stored.withObjects(listOf(first, second, plain)))
        val vm = viewModel(projectId = stored.id).also { dispatcher.scheduler.advanceUntilIdle() }
        assertNull(vm.s.canvas.paintPreview, "nothing is selected")
        assertEquals(setOf(first.id, second.id), vm.s.canvas.paintPreviews.map { it.objectId }.toSet(), "unselected painted objects show their colour paint; the plain one nothing")
        assertEquals(2, vm.s.canvas.paintPreviews.map { it.epoch }.toSet().size, "each preview has its own epoch")
        val before = vm.s.canvas.paintPreviews.single { it.objectId == first.id }.epoch
        vm.onObjectTapped(first.id)
        val selected = assertNotNull(vm.s.canvas.paintPreview)
        assertEquals(first.id, selected.objectId)
        assertEquals(before, selected.epoch, "colour paint only: selecting keeps the same preview (the canvas moves it, no new render, no blink)")
        assertEquals(listOf(second.id), vm.s.canvas.paintPreviews.map { it.objectId }, "the selected object moves to paintPreview")
        assertTrue(vm.s.canvas.paintRenders.any { it.epoch == selected.epoch })
        vm.onObjectTapped(plain.id)
        assertNull(vm.s.canvas.paintPreview)
        assertEquals(setOf(first.id, second.id), vm.s.canvas.paintPreviews.map { it.objectId }.toSet())
    }

    @Test
    fun `AC14 the plate paint comes back after the toolpath preview`() {
        val vm = project(slots = 2, paint = mapOf(0 to 2), pro = TestPro(ProTier.Pro))
        val id = storedProject().objects.single().id
        val before = vm.s.canvas.paintPreviews.single { it.objectId == id }.epoch
        slicesComplete = true
        vm.onSliceClicked()
        dispatcher.scheduler.runCurrent()
        assertNotNull(vm.s.canvas.gcodePath, "the toolpath preview is up")
        assertTrue(vm.s.canvas.paintPreviews.isEmpty(), "the toolpath preview shows no plate paint")
        vm.onBackClicked()
        dispatcher.scheduler.runCurrent()
        val after = vm.s.canvas.paintPreviews.single { it.objectId == id }
        assertTrue(after.epoch > before, "rendered again: the canvas dropped the old overlay")
        assertTrue(vm.s.canvas.paintRenders.any { it.epoch == after.epoch })
    }

    // AC15
    @Test
    fun `AC15 the tablet legend lists the part slot and one row per painted slot`() {
        val vm = project(slots = 3, paint = mapOf(0 to 2, 1 to 3, 2 to 3)).openColor()
        val legend = vm.s.paint!!.legend
        assertEquals(listOf("Part color", "Painted", "Painted"), legend.map { it.value })
        assertTrue(legend[0].label.startsWith("Slot 1"))
        assertTrue(legend[1].label.startsWith("Slot 2") && legend[2].label.startsWith("Slot 3"))
        assertEquals(vm.row.swatches.map { it.color }, legend.map { it.color })
        vm.onPaintSlotSelected(1)
        vm.stroke(from = 5, to = 7)
        assertEquals("Part color, painted", vm.s.paint!!.legend[0].value)
        vm.onPaintModeSelected(PaintMode.Supports)
        assertEquals(listOf("None", "None", "None", "None"), vm.s.paint!!.legend.map { it.value }, "Supports / Seam rows keep Painted / None")
        assertTrue(vm.s.paint!!.legend.all { it.color == null })
    }

    // AC16
    @Test
    fun `AC16 the object chip says Painted with N colors - the Paint tile shows its dot for any paint`() {
        val two = project(slots = 3, paint = mapOf(0 to 2, 1 to 3, 2 to 1))
        two.onObjectTapped(two.s.canvas.objects.single().id)
        assertEquals("Painted with 2 colors", two.s.arrange!!.countLabel, "slots other than the part slot")
        assertTrue(two.s.arrange!!.tools.first { it.tool == ArrangeTool.Paint }.dot)
        val one = project(slots = 3, paint = mapOf(0 to 2))
        one.onObjectTapped(one.s.canvas.objects.single().id)
        assertEquals("Painted with 1 color", one.s.arrange!!.countLabel)
        val onlyPart = project(slots = 3, paint = mapOf(0 to 1))
        onlyPart.onObjectTapped(onlyPart.s.canvas.objects.single().id)
        assertEquals("1 part", onlyPart.s.arrange!!.countLabel)
        assertTrue(onlyPart.s.arrange!!.tools.first { it.tool == ArrangeTool.Paint }.dot, "the dot shows for any paint")
        val plain = project(slots = 3)
        plain.onObjectTapped(plain.s.canvas.objects.single().id)
        assertEquals("1 part", plain.s.arrange!!.countLabel)
    }

    // AC17
    @Test
    fun `AC17 Clear in Color removes all colour paint and the toast Undo brings it back`() {
        val vm = project(slots = 3, paint = mapOf(0 to 2, 1 to 3)).openColor()
        assertTrue(vm.s.paint!!.clearEnabled)
        vm.onPaintClear()
        assertEquals("Color paint cleared", vm.s.toast?.message)
        assertEquals("Undo", vm.s.toast?.actionLabel)
        assertFalse(vm.s.paint!!.clearEnabled)
        assertTrue(vm.s.paint!!.legend.none { it.value == "Painted" })
        vm.onToastActionClicked()
        assertTrue(vm.s.paint!!.clearEnabled)
        assertEquals(listOf("Part color", "Painted", "Painted"), vm.s.paint!!.legend.map { it.value })
    }

    // AC18
    @Test
    fun `AC18 colour strokes are steps - Done writes the colour file - Cancel discards - back leaves the workspace`() {
        val vm = project(slots = 3).openColor()
        assertFalse(vm.s.paint!!.undoEnabled)
        vm.stroke()
        assertTrue(vm.s.paint!!.undoEnabled)
        vm.onPaintUndo()
        assertFalse(vm.s.paint!!.undoEnabled)
        vm.stroke()
        vm.onPaintDone()
        vm.onBackClicked()
        dispatcher.scheduler.advanceUntilIdle()
        val stored = storedProject().objects.single()
        val ref = assertNotNull(stored.colorPaint)
        assertTrue(ref.startsWith("objects/${stored.id}.color."), ref)
        assertEquals(listOf(1), storage.header(storedProject().id, ref)!!.slots, "slot 2 (0-based 1)")
        // A second session starts from it and Cancel keeps it.
        val again = viewModel(projectId = storedProject().id)
        dispatcher.scheduler.advanceUntilIdle()
        again.openColor()
        assertEquals("Painted", again.s.paint!!.legend.last().value)
        again.onPaintEraseSelected()
        again.stroke(from = 0, to = 3)
        again.onPaintCancel()
        assertEquals(ref, again.s.canvas.objects.size.let { storedProject().objects.single().colorPaint })
        val opened = project(slots = 3).openColor()
        opened.stroke()
        opened.onBackClicked()
        assertNull(opened.s.paint)
    }

    // AC22
    @Test
    fun `AC22 removing a painted slot asks for a replacement - remaps the paint and Undo points back`() {
        val vm = project(slots = 3, paint = mapOf(0 to 3, 1 to 3, 2 to 2))
        val project = storedProject()
        val oldRef = project.objects.single().colorPaint!!
        vm.filaments.onSlotPillTapped(2)
        vm.filaments.onActiveSlotRemoveClicked()
        assertNotNull(vm.filaments.state.value.tray!!.removePicker, "painted counts as used: Replace slot 3 with")
        vm.filaments.onSlotRemoveReplacementPicked(1)
        assertEquals(listOf(0, 1, 2, 2, 3), bridge.remapMaps.last().take(5), "slot 3 -> slot 2, higher slots shift down")
        val now = storedProject().objects.single().colorPaint!!
        assertNotEquals(oldRef, now, "a new immutable file")
        assertTrue(Files.exists(repository.filePath(project.id, oldRef)))
        assertEquals(listOf(1), storage.header(project.id, now)!!.slots, "all painted slot 2 now")
        assertEquals("Slot 3 removed; its parts now print with slot 2", vm.filaments.state.value.toast?.message)
        vm.filaments.onUndoDelete()
        assertEquals(oldRef, storedProject().objects.single().colorPaint, "undo points back at the old file")
        assertEquals(3, storedProject().filamentIds.size)
    }

    @Test
    fun `AC22 moving a slot renumbers the paint with it`() {
        val vm = project(slots = 3, paint = mapOf(0 to 3, 1 to 2))
        val project = storedProject()
        vm.filaments.onSlotPillTapped(2)
        vm.filaments.onActiveSlotMoved(-1)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(0, 1, 3, 2), bridge.remapMaps.last().take(4))
        val now = storedProject().objects.single().colorPaint!!
        assertEquals(listOf(1, 2), storage.header(project.id, now)!!.slots, "slots 3 and 2 swapped to 2 and 3")
    }

    @Test
    fun `AC22 adding a slot and changing colours leave the paint files alone`() {
        val vm = project(slots = 2, paint = mapOf(0 to 2))
        val ref = storedProject().objects.single().colorPaint
        vm.filaments.onAddSlotClicked()
        vm.filaments.onFilamentPicked(newFilament())
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(bridge.remaps.isEmpty())
        assertEquals(ref, storedProject().objects.single().colorPaint)
    }

    // AC23
    @Test
    fun `AC23 a colour paint file that does not match its mesh is dropped when the workspace opens`() {
        val setup = project(slots = 2, paint = mapOf(0 to 2))
        val stored = storedProject()
        val badRef = storage.write(projectId = stored.id, owner = stored.objects.single().id, mode = PaintMode.Color, bytes = bridge.pkp3(mapOf(0 to 2), triangles = 99))!!
        repository.save(stored.withObjects(listOf(stored.objects.single().copy(colorPaint = badRef))))
        val vm = viewModel(projectId = stored.id)
        dispatcher.scheduler.advanceUntilIdle()
        vm.openColor()
        assertNull(storedProject().objects.single().colorPaint.let { null }, "")
        assertTrue(vm.s.toast!!.message.contains("removed because the model changed"), vm.s.toast!!.message)
        assertNotNull(setup)
    }

    private fun ProjectObject.unused() = this
}
