package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.canvas.CanvasEvent
import de.crysxd.pocketknife.canvas.TransformAnimation
import de.crysxd.pocketknife.canvas.ViewportInsets
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.ArrangeRequest
import de.crysxd.pocketknife.engine.ArrangedItem
import de.crysxd.pocketknife.engine.PlateArranger
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.arrange.ArrangeField
import de.crysxd.pocketknife.feature.arrange.ArrangePanel
import de.crysxd.pocketknife.feature.arrange.ArrangeTool
import de.crysxd.pocketknife.feature.arrange.FakePlateArranger
import de.crysxd.pocketknife.feature.arrange.MeshHull
import de.crysxd.pocketknife.feature.arrange.NudgeDirection
import de.crysxd.pocketknife.feature.arrange.PlateAxis
import de.crysxd.pocketknife.feature.arrange.PlateGeometry
import de.crysxd.pocketknife.feature.arrange.PlateOps
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.feature.project.ImportedObject
import de.crysxd.pocketknife.feature.project.Transform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.math.abs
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
import kotlin.time.Duration.Companion.seconds

/** One test per acceptance criterion of the arrange-objects spec that the shared logic implements. */
@OptIn(ExperimentalCoroutinesApi::class)
class ArrangeObjectsTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private val engine = RecordingEngine()
    private val arranger = FakePlateArranger()
    private var repoClock = 1L
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { repoClock++ })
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

    private fun viewModel(
        projectId: String? = null,
        fitsDispatcher: kotlinx.coroutines.CoroutineDispatcher? = null,
        pro: de.crysxd.pocketknife.feature.pro.ProAccess? = null,
    ) = EditorViewModel(
        pro = pro,
        fitsDispatcher = fitsDispatcher,
        threeMf = threeMf,
        projectId = projectId,
        repository = repository,
        profiles = profiles,
        engine = engine,
        arranger = arranger,
        importFile = Files::copy,
        workDir = "$dir/work",
        ioDispatcher = dispatcher,
        revealDuration = Duration.ZERO,
    ).also { viewModels += it }

    private val EditorViewModel.s get() = state.value

    private fun stl(name: String, x: Float = 20f, y: Float = 20f, z: Float = 20f): String {
        val path = "$dir/$name"
        TestFiles.write(path, TestFiles.boxStl(x = x, y = y, z = z))
        return path
    }

    private fun EditorViewModel.add(name: String = "cube.stl", x: Float = 20f, y: Float = 20f, z: Float = 20f) {
        onFilePicked(source = stl(name = name, x = x, y = y, z = z), fileName = name)
    }

    private val EditorViewModel.ids get() = s.canvas.objects.map { it.id }

    private fun EditorViewModel.hullOf(id: String) = MeshHull.load(s.canvas.objects.first { it.id == id }.meshPath)

    private fun EditorViewModel.centre(id: String): Pair<Double, Double> =
        PlateOps.centre(hullOf(id), s.canvas.objects.first { it.id == id }.transform).let { (x, y) -> x.r() to y.r() }

    private fun EditorViewModel.transform(id: String) = s.canvas.objects.first { it.id == id }.transform

    private fun Double.r() = kotlin.math.round(this * 1000) / 1000

    private fun EditorViewModel.selectedId() = s.canvas.objects.singleOrNull { it.selected }?.id

    /** Selects an object like a tap on its row of the Objects card does. */
    private fun EditorViewModel.onMenuPicked(id: String) = onObjectRowTapped(objectId = id)

    // AC1
    @Test
    fun AC1CanvasShowsEveryObjectAndSliceUsesAllAtTheirTransforms() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl", x = 30f)
        assertEquals(2, vm.s.canvas.objects.size)
        vm.onArrangeDone()
        vm.onSliceClicked()
        val plate = assertNotNull(engine.requests.single().plate)
        assertEquals(listOf("a", "b"), plate.objects.map { it.name })
        for ((i, o) in vm.s.canvas.objects.withIndex()) {
            // The transform is handed over unchanged, Z included (the engine drops the instance onto the bed from there).
            assertEquals(o.transform.position, plate.objects[i].instances.single().position, "positions are handed over unchanged")
            assertEquals(o.transform.rotation, plate.objects[i].instances.single().rotation)
            assertEquals(o.transform.scale, plate.objects[i].instances.single().scale)
            assertEquals(o.meshPath, plate.objects[i].meshPath)
        }
    }

    // AC2
    @Test
    fun AC2PlusPlacesNewModelsInFreeSpaceAndSelectsTheLastOne() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        val first = vm.ids.single()
        val firstCentre = vm.centre(first)
        vm.add(name = "b.stl")
        assertEquals(2, vm.ids.size)
        assertEquals(firstCentre, vm.centre(first), "existing objects stay")
        assertEquals(vm.ids.last(), vm.selectedId(), "the last added object is selected")
        assertTrue(arranger.requests.last().items.first { it.id == first }.fixed)
        assertFalse(vm.s.canvas.objects.any { it.error })
        assertNotNull(vm.s.arrange)
    }

    @Test
    fun AC2ModelThatDoesNotFitIsAddedOutsideTheBedWithAToast() {
        val vm = viewModel()
        vm.add(name = "a.stl", x = 340f, y = 340f)
        vm.add(name = "b.stl", x = 100f, y = 100f)
        assertEquals("Doesn't fit on the bed", vm.s.toast?.message)
        val b = vm.s.canvas.objects.last()
        assertTrue(b.error)
        assertTrue(vm.centre(b.id).first > vm.s.canvas.bed.width, "parked beside the bed")
    }

    // AC3
    private fun importedCubes(vararg at: Pair<Double, Double>) {
        threeMf.objects = at.mapIndexed { i, (x, y) ->
            ImportedObject(name = "part$i", meshPath = stl("part$i.stl"), transform = Transform(position = listOf(x, y, 10.0)))
        }
    }

    @Test
    fun AC3ThreeMfKeepsFilePositionsWhenEverythingFits() {
        importedCubes(100.0 to 100.0, 200.0 to 150.0)
        val vm = viewModel()
        vm.add(name = "plate.3mf")
        // Orca's object origin = mesh origin: the mesh in the test is 0..20, so the footprint centre is position + 10.
        assertEquals(listOf(110.0 to 110.0, 210.0 to 160.0), vm.ids.map { vm.centre(it) })
        assertTrue(arranger.requests.isEmpty(), "nothing arranged")
    }

    @Test
    fun AC3ThreeMfIsArrangedWhenObjectsOverlap() {
        importedCubes(100.0 to 100.0, 105.0 to 100.0)
        val vm = viewModel()
        vm.add(name = "plate.3mf")
        assertEquals(1, arranger.requests.size)
        assertFalse(vm.s.canvas.objects.any { it.error })
    }

    @Test
    fun AC3ThreeMfObjectsLandBesideExistingOnes() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        val a = vm.ids.single()
        val before = vm.centre(a)
        importedCubes(before.first - 10 to before.second - 10)
        vm.add(name = "plate.3mf")
        assertEquals(before, vm.centre(a))
        assertEquals(2, vm.ids.size)
        assertFalse(vm.s.canvas.objects.any { it.error })
    }

    // AC4 + AC16 (projects)
    @Test
    fun AC4APlateChangeLeavesPreview() {
        val vm = viewModel()
        vm.add()
        vm.onArrangeDone()
        vm.onSliceClicked()
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        assertNotNull(vm.s.preview)
        vm.add(name = "b.stl")
        assertNull(vm.s.preview)
        assertNotNull(vm.s.sliceButton)
    }

    // AC5
    @Test
    fun AC5FitStatesMarkObjectsRed() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl")
        val (a, b) = vm.ids
        assertFalse(vm.s.canvas.objects.any { it.error })
        // b onto a: overlap, a warning (not blocking).
        vm.onMenuPicked(b)
        val (ax, ay) = vm.centre(a)
        vm.onObjectDragged(b, ax + 5, ay)
        assertTrue(vm.s.canvas.objects.all { it.error })
        assertEquals("Models overlap", vm.s.warning)
        // b off the bed: red + blocking.
        vm.onObjectDragged(b, 1000.0, 10.0)
        assertTrue(vm.s.canvas.objects.first { it.id == b }.error)
        assertFalse(vm.s.canvas.objects.first { it.id == a }.error)
    }

    // AC5, async: the red state is published when the background check finishes; the edit itself never waits for it
    @Test
    fun AC5RedStateFollowsTheBackgroundFitCheckAndTheLatestPlateWins() {
        val fits = kotlinx.coroutines.test.StandardTestDispatcher(dispatcher.scheduler)
        val vm = viewModel(fitsDispatcher = fits)
        vm.add(name = "a.stl")
        vm.add(name = "b.stl")
        dispatcher.scheduler.advanceUntilIdle()
        val b = vm.ids.last()
        vm.onObjectDragged(b, 1000.0, 10.0)
        vm.onObjectDragged(b, 100.0, 100.0)
        // Check not run yet: the plate moved at once, no stale red.
        assertFalse(vm.s.canvas.objects.any { it.error })
        dispatcher.scheduler.advanceUntilIdle()
        assertFalse(vm.s.canvas.objects.any { it.error })
        vm.onObjectDragged(b, 1000.0, 10.0)
        assertFalse(vm.s.canvas.objects.first { it.id == b }.error)
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm.s.canvas.objects.first { it.id == b }.error)
    }

    // AC6, async: Slice does not decide on a pending check
    @Test
    fun AC6SliceUsesAFreshFitResultWhileTheCheckIsPending() {
        val fits = kotlinx.coroutines.test.StandardTestDispatcher(dispatcher.scheduler)
        val vm = viewModel(fitsDispatcher = fits)
        vm.add(name = "a.stl")
        dispatcher.scheduler.advanceUntilIdle()
        vm.onObjectDragged(vm.ids.last(), 1000.0, 10.0)
        vm.onSliceClicked()
        assertTrue(engine.requests.isEmpty())
        assertEquals("Some models are outside the bed", vm.s.outsideBedDialog?.title)
    }

    // AC6
    @Test
    fun AC6SliceWithAModelOutsideTheBedAsksToArrangeAll() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl")
        vm.onObjectDragged(vm.ids.last(), 1000.0, 10.0)
        vm.onSliceClicked()
        assertTrue(engine.requests.isEmpty())
        assertEquals("Some models are outside the bed", vm.s.outsideBedDialog?.title)
        vm.onOutsideBedCancelled()
        assertNull(vm.s.outsideBedDialog)
        vm.onSliceClicked()
        vm.onOutsideBedArrangeAll()
        assertNull(vm.s.outsideBedDialog)
        assertFalse(vm.s.canvas.objects.any { it.error })
        vm.onSliceClicked()
        assertEquals(1, engine.requests.size)
    }

    // AC7
    @Test
    fun AC7TappingAnObjectSelectsItAndTheOpenPanelStaysOpen() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl")
        val (a, b) = vm.ids
        vm.onArrangeDone()
        assertNull(vm.s.arrange)
        vm.onObjectTapped(a)
        assertEquals("a", vm.s.arrange?.title)
        assertTrue(vm.s.canvas.objects.first { it.id == a }.selected)
        vm.onToolPicked(ArrangeTool.Move)
        vm.onObjectTapped(b)
        assertEquals("b", vm.s.arrange?.title)
        assertEquals(ArrangePanel.Move, vm.s.arrange?.panel)
    }

    // AC8
    @Test
    fun AC8DoneEmptyTapAndTabsCloseTheSheet() {
        val vm = viewModel()
        vm.add()
        assertNotNull(vm.s.arrange)
        vm.onArrangeDone()
        assertNull(vm.s.arrange)
        val id = vm.ids.single()
        vm.onObjectTapped(id)
        vm.onEmptyCanvasTapped()
        assertNull(vm.s.arrange)
        vm.onObjectTapped(id)
        vm.onTabClicked(Tab.Printer)
        assertNull(vm.s.arrange)
        vm.onTabClicked(Tab.Slice)
        vm.onObjectTapped(id)
        vm.onTabClicked(Tab.Slice) // reselecting the Slice tab = Done
        assertNull(vm.s.arrange)
        vm.onObjectTapped(id)
        vm.onToolPicked(ArrangeTool.Rotate)
        vm.onArrangeBack()
        assertEquals(ArrangePanel.Tools, vm.s.arrange?.panel)
        vm.onArrangeBack()
        assertNull(vm.s.arrange)
    }

    // AC9 + AC10 + AC11
    @Test
    fun AC9To11SheetHeaderMenuSettingsAndTools() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        assertEquals("1 part", vm.s.arrange?.countLabel)
        vm.add(name = "b.stl")
        vm.add(name = "c.stl")
        val sheet = assertNotNull(vm.s.arrange)
        assertEquals("c", sheet.title)
        assertEquals("3 parts", sheet.countLabel, "the header opens the Objects sheet (multi-color AC10)")
        vm.onObjectsClicked()
        assertEquals(listOf("a", "b", "c"), vm.s.objects?.rows?.map { it.name })
        assertEquals(listOf(false, false, true), vm.s.objects?.rows?.map { it.selected })
        vm.onObjectsDismissed()
        assertEquals("Plate defaults", sheet.settingsSummary)
        assertEquals(listOf("Move", "Rotate", "Scale", "Lay on face", "Paint", "Copy", "Cut", "Delete"), sheet.tools.map { it.label })
        assertEquals(listOf(4, 4), sheet.toolRows.map { it.size })
        assertEquals(listOf(false, false, false, false, false, false, false, true), sheet.tools.map { it.destructive })
        vm.onMenuPicked(vm.ids.first())
        assertEquals("a", vm.s.arrange?.title)
    }

    // AC12
    @Test
    fun AC12SelectionIsNotPersistedAndTapsDuringSlicingDoNothing() {
        val vm = viewModel()
        vm.add()
        val project = repository.list().single().id
        assertNull(viewModel(projectId = project).s.arrange)
        vm.onArrangeDone()
        vm.onSliceClicked()
        vm.onObjectTapped(vm.ids.single())
        assertNull(vm.s.arrange)
    }

    // AC13
    @Test
    fun AC13OnlyTheSelectedObjectDragsAndItIsNotClamped() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl")
        val (a, b) = vm.ids
        val aBefore = vm.centre(a)
        vm.onObjectDragged(a, 50.0, 60.0)
        assertEquals(aBefore, vm.centre(a), "a is not selected")
        vm.onObjectDragged(b, 400.0, -20.0)
        assertEquals(400.0 to -20.0, vm.centre(b))
        assertTrue(vm.s.canvas.objects.first { it.id == b }.error)
    }

    // AC14
    @Test
    fun AC14NudgeCenterStepAndTypedPosition() {
        val vm = viewModel()
        vm.add()
        val id = vm.ids.single()
        vm.onToolPicked(ArrangeTool.Move)
        val bed = vm.s.canvas.bed
        vm.onCenter()
        assertEquals(bed.width / 2 to bed.depth / 2, vm.centre(id))
        vm.onNudge(NudgeDirection.Right)
        assertEquals(bed.width / 2 + 10 to bed.depth / 2, vm.centre(id))
        vm.onStepCycle()
        assertEquals("1 mm", vm.s.arrange?.move?.stepLabel)
        vm.onNudge(NudgeDirection.Up)
        assertEquals(bed.depth / 2 + 1, vm.centre(id).second)
        vm.onStepCycle()
        assertEquals("5 mm", vm.s.arrange?.move?.stepLabel)
        vm.onNudge(NudgeDirection.Left)
        vm.onNudge(NudgeDirection.Down)
        assertEquals(bed.width / 2 + 5 to bed.depth / 2 - 4, vm.centre(id))
        vm.onPositionTyped(PlateAxis.X, "40.5")
        vm.onPositionTyped(PlateAxis.Y, "70")
        assertEquals(40.5 to 70.0, vm.centre(id))
        assertEquals("40.5", vm.s.arrange?.move?.xLabel)
        assertEquals("70", vm.s.arrange?.move?.yLabel)
        vm.onPositionTyped(PlateAxis.X, "abc")
        assertEquals(40.5 to 70.0, vm.centre(id))
    }

    // AC15 + AC16
    @Test
    fun AC15And16RotateStepsTypedAnglesResetAndKeepTheFootprintCentre() {
        val vm = viewModel()
        vm.add(x = 10f, y = 20f, z = 40f)
        val id = vm.ids.single()
        vm.onObjectDragged(id, 100.0, 120.0)
        vm.onToolPicked(ArrangeTool.Rotate)
        val panel = assertNotNull(vm.s.arrange?.rotate)
        assertEquals(listOf("Z", "X", "Y"), panel.axes.map { it.label })
        assertEquals(listOf("Spin", "Tilt", "Roll"), panel.axes.map { it.hint })
        assertEquals("15°", panel.stepLabel)
        vm.onRotate(1)
        assertEquals("15°", vm.s.arrange?.rotate?.valueLabel)
        assertTrue(vm.s.arrange!!.rotate!!.axes.first().accent)
        vm.onRotateStepCycle()
        assertEquals("45°", vm.s.arrange?.rotate?.stepLabel)
        vm.onAxisPicked(PlateAxis.X)
        vm.onAngleTyped("90")
        assertEquals("90°", vm.s.arrange?.rotate?.valueLabel)
        assertEquals(100.0 to 120.0, vm.centre(id))
        val b = PlateGeometry.bounds(vm.hullOf(id), vm.transform(id))
        assertEquals(0.0, b.minZ.r(), "dropped onto the bed")
        assertTrue(vm.s.arrange!!.rotate!!.resetEnabled)
        vm.onResetRotation()
        assertEquals(listOf(0.0, 0.0, 0.0), vm.transform(id).rotation)
        assertFalse(vm.s.arrange!!.rotate!!.resetEnabled)
        assertEquals(40.0, PlateGeometry.bounds(vm.hullOf(id), vm.transform(id)).sizeZ.r())
    }

    // AC17 to AC19
    @Test
    fun AC17To19ScaleUniformPerAxisToFitAndReset() {
        val vm = viewModel()
        vm.add()
        val id = vm.ids.single()
        vm.onToolPicked(ArrangeTool.Scale)
        assertEquals("100 %", vm.s.arrange?.scale?.uniformLabel)
        assertEquals(listOf("20 mm", "20 mm", "20 mm"), vm.s.arrange?.scale?.sizeLabels)
        vm.onScaleStep(1)
        assertEquals("105 %", vm.s.arrange?.scale?.uniformLabel)
        vm.onScaleStepCycle()
        assertEquals("10 %", vm.s.arrange?.scale?.stepLabel)
        vm.onScaleTyped(null, "200")
        assertEquals(listOf(2.0, 2.0, 2.0), vm.transform(id).scale)
        vm.onSizeTyped(PlateAxis.X, "100")
        assertEquals(listOf(5.0, 5.0, 5.0), vm.transform(id).scale, "locked: uniform")
        vm.onLockToggled()
        assertFalse(vm.s.arrange!!.scale!!.locked)
        vm.onSizeTyped(PlateAxis.Y, "50")
        assertEquals(listOf(5.0, 2.5, 5.0), vm.transform(id).scale)
        vm.onScaleTyped(PlateAxis.Z, "150")
        assertEquals(listOf(5.0, 2.5, 1.5), vm.transform(id).scale)
        vm.onLockToggled()
        vm.onResetScale()
        assertEquals(listOf(1.0, 1.0, 1.0), vm.transform(id).scale)
        assertFalse(vm.s.arrange!!.scale!!.resetEnabled)
        vm.onScaleTyped(null, "5000")
        assertTrue(vm.s.canvas.objects.single().error, "scaling past the bed is allowed and shows red")
        vm.onScaleToFit()
        assertFalse(vm.s.canvas.objects.single().error)
        val bed = vm.s.canvas.bed
        assertEquals(bed.width / 2 to bed.depth / 2, vm.centre(id))
        // The tallest limit wins: the printer is 325 mm high, so a cube scales to 325 mm.
        assertEquals(minOf(bed.width - 10, bed.depth - 10, bed.height), PlateGeometry.bounds(vm.hullOf(id), vm.transform(id)).sizeX.r())
    }

    @Test
    fun AC17ScaleIsClampedToOnePercentAndTenThousandPercent() {
        val vm = viewModel()
        vm.add()
        vm.onToolPicked(ArrangeTool.Scale)
        vm.onScaleTyped(null, "0")
        assertEquals(0.01, vm.transform(vm.ids.single()).scale[0])
        vm.onScaleTyped(null, "999999")
        assertEquals(100.0, vm.transform(vm.ids.single()).scale[0])
    }

    // AC20 + AC21
    @Test
    fun AC20And21LayOnFaceNeedsAFaceAndKeepsXY() {
        val vm = viewModel()
        vm.add(x = 10f, y = 20f, z = 40f)
        val id = vm.ids.single()
        vm.onObjectDragged(id, 80.0, 90.0)
        vm.onToolPicked(ArrangeTool.LayOnFace)
        val lay = assertNotNull(vm.s.layOnFace)
        assertNull(vm.s.arrange)
        assertFalse(lay.applyEnabled)
        assertEquals("No face selected", lay.cardTitle)
        vm.onLayOnFaceApply()
        assertEquals(40.0, PlateGeometry.bounds(vm.hullOf(id), vm.transform(id)).sizeZ.r(), "nothing happens without a face")
        vm.onFacePicked(1.0, 0.0, 0.0)
        assertTrue(vm.s.layOnFace!!.applyEnabled)
        assertEquals("Face selected", vm.s.layOnFace?.cardTitle)
        vm.onFaceCleared()
        assertFalse(vm.s.layOnFace!!.applyEnabled)
        vm.onFacePicked(1.0, 0.0, 0.0)
        vm.onLayOnFaceApply()
        assertNull(vm.s.layOnFace)
        assertEquals(ArrangePanel.Tools, vm.s.arrange?.panel)
        assertEquals(10.0, PlateGeometry.bounds(vm.hullOf(id), vm.transform(id)).sizeZ.r())
        assertEquals(80.0 to 90.0, vm.centre(id))
        // One undo step.
        vm.onUndo()
        assertEquals(listOf(0.0, 0.0, 0.0), vm.transform(id).rotation)
    }

    @Test
    fun AC21CancelLeavesWithoutChange() {
        val vm = viewModel()
        vm.add()
        val before = vm.transform(vm.ids.single())
        vm.onToolPicked(ArrangeTool.LayOnFace)
        vm.onFacePicked(0.0, 1.0, 0.0)
        vm.onArrangeBack()
        assertNull(vm.s.layOnFace)
        assertNotNull(vm.s.arrange)
        assertEquals(before, vm.transform(vm.ids.single()))
    }

    // AC22
    @Test
    fun AC22DeleteOffersUndoAndKeepsTheMeshForTheUndoWindow() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl")
        val b = vm.ids.last()
        val mesh = vm.s.canvas.objects.last().meshPath
        vm.onDeleteSelected()
        assertEquals(1, vm.ids.size)
        assertNull(vm.s.arrange)
        assertEquals("Deleted “b”", vm.s.toast?.message)
        assertEquals("Undo", vm.s.toast?.actionLabel)
        assertEquals(5000L, vm.s.toast?.durationMs)
        assertTrue(Files.exists(mesh))
        vm.onUndoDelete()
        assertEquals(2, vm.ids.size)
        assertEquals(b, vm.selectedId())
        assertNull(vm.s.toast)
    }

    @Test
    fun AC22DeletingTheLastModelShowsTheEmptyPlate() {
        val vm = viewModel()
        vm.add()
        vm.onDeleteSelected()
        assertNotNull(vm.s.emptyPlate)
        assertNull(vm.s.sliceButton)
        assertTrue(vm.s.canvas.ghostCube)
        // empty-plate AC6: the undo brings the model back, card and ghost go.
        vm.onUndoDelete()
        assertNull(vm.s.emptyPlate)
        assertFalse(vm.s.canvas.ghostCube)
        assertNotNull(vm.s.sliceButton)
    }

    @Test
    fun AC22MeshFilesGoWhenNothingReferencesThemAnyMore() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl")
        val mesh = vm.s.canvas.objects.last().meshPath
        vm.onDeleteSelected()
        vm.onToastExpired()
        assertTrue(Files.exists(mesh), "the undo stack can still bring the model back")
        vm.close()
        assertFalse(Files.exists(mesh))
        assertFalse(Files.exists(MeshHull.hullPath(mesh)))
    }

    // instances.md AC4 (was arrange-objects AC23)
    @Test
    fun `AC4 Copy with Link copies off adds independent copies with numbered names`() {
        val vm = viewModel()
        vm.add(name = "part.stl")
        val source = vm.ids.single()
        vm.onObjectDragged(source, 100.0, 100.0)
        vm.onToolPicked(ArrangeTool.Copy)
        vm.onLinkCopiesChanged(false)
        assertEquals(ArrangePanel.Copy, vm.s.arrange?.panel)
        assertEquals("Add 1 copy", vm.s.arrange?.copyPanel?.addLabel)
        vm.onCopiesStep(1)
        vm.onCopiesStep(1)
        assertEquals("Add 3 copies", vm.s.arrange?.copyPanel?.addLabel)
        vm.onAddCopies()
        vm.onObjectsClicked()
        assertEquals(listOf("part", "part (2)", "part (3)", "part (4)"), vm.s.objects?.rows?.map { it.name })
        vm.onObjectsDismissed()
        assertEquals(vm.ids.last(), vm.selectedId(), "the last copy is selected")
        assertEquals(ArrangePanel.Tools, vm.s.arrange?.panel)
        assertEquals("3 copies added", vm.s.toast?.message)
        assertFalse(vm.s.canvas.objects.any { it.error })
        assertTrue(storedProject().objects.all { it.cloneGroup == null }, "copies are independent")
        assertEquals("4 parts", vm.s.arrange?.countLabel)
        vm.onUndo()
        assertEquals(1, vm.ids.size)
    }

    @Test
    fun `AC4 Add follows the stepper and puts what does not fit beside the bed`() {
        val vm = viewModel()
        vm.add(name = "big.stl", x = 200f, y = 200f)
        vm.onToolPicked(ArrangeTool.Copy)
        vm.onLinkCopiesChanged(false)
        settleRoom()
        vm.onCopiesStep(1)
        assertEquals("Add 2 copies", vm.s.arrange!!.copyPanel!!.addLabel, "the button follows the stepper, not the fit")
        assertTrue(vm.s.arrange!!.copyPanel!!.addEnabled, "also when nothing fits")
        vm.onAddCopies()
        assertEquals(3, vm.ids.size)
        assertEquals(2, vm.s.canvas.objects.count { it.error }, "both copies wait beside the bed")
        assertEquals("2 copies added · 2 off the bed", vm.s.toast?.message)
        val vm2 = viewModel()
        vm2.add(name = "mid.stl", x = 160f, y = 160f)
        vm2.onToolPicked(ArrangeTool.Copy)
        vm2.onLinkCopiesChanged(false)
        repeat(3) { vm2.onCopiesStep(1) }
        vm2.onAddCopies()
        assertEquals(5, vm2.ids.size)
        val off = vm2.s.canvas.objects.count { it.error }
        assertTrue(off in 1..3, "some fit, the rest are beside the bed: $off")
        assertEquals("4 copies added · $off off the bed", vm2.s.toast?.message)
    }

    @Test
    fun `AC4 with Arrange all afterwards on the count is for the arranged bed and the plate does not move`() {
        val vm = viewModel()
        // Two parts spread over the bed leave little free space; packed together they leave much more.
        vm.add(name = "a.stl", x = 70f, y = 70f)
        val a = vm.ids.single()
        vm.onObjectDragged(a, 80.0, 80.0)
        vm.add(name = "b.stl", x = 70f, y = 70f)
        val b = vm.ids.last()
        vm.onObjectDragged(b, 170.0, 170.0)
        vm.onMenuPicked(b)
        vm.onToolPicked(ArrangeTool.Copy)
        settleRoom()
        val spread = vm.s.arrange!!.copyPanel!!.fillLabel.substringAfter("Fill bed · ", "0").toIntOrNull() ?: 0
        vm.onArrangeAfterCopyChanged(true)
        assertEquals("Calculating copies…", vm.s.arrange!!.copyPanel!!.hint, "the old count is not shown")
        settleRoom()
        val packed = vm.s.arrange!!.copyPanel!!.fillLabel.substringAfter("Fill bed · ").toInt()
        assertTrue(packed >= spread, "arranged first: $packed, as is: $spread")
        assertEquals(80.0 to 80.0, vm.centre(a), "the count does not move anything")
        assertEquals(170.0 to 170.0, vm.centre(b))
        vm.onFillBed()
        assertEquals(packed + 2, vm.ids.size, "Fill bed adds what the label said")
    }

    @Test
    fun `AC4 Arrange after copy also arranges the bed for Fill bed`() {
        val vm = viewModel()
        vm.add(name = "a.stl", x = 60f, y = 60f)
        val a = vm.ids.single()
        vm.onObjectDragged(a, 40.0, 40.0)
        vm.onToolPicked(ArrangeTool.Copy)
        vm.onArrangeAfterCopyChanged(true)
        vm.onFillBed()
        val added = vm.ids.size - 1
        assertTrue(added > 1)
        assertEquals("$added clones added · bed full", vm.s.toast?.message)
        assertTrue(vm.centre(a) != 40.0 to 40.0, "the original was arranged as well")
        assertFalse(vm.s.canvas.objects.any { it.error })
        vm.onUndo()
        assertEquals(40.0 to 40.0, vm.centre(a))
    }

    @Test
    fun `AC4 Arrange after copy arranges the whole bed in the same undo step`() {
        val vm = viewModel()
        vm.add(name = "a.stl", x = 60f, y = 60f)
        val a = vm.ids.single()
        vm.onObjectDragged(a, 40.0, 40.0)
        vm.onToolPicked(ArrangeTool.Copy)
        assertFalse(vm.s.arrange!!.copyPanel!!.arrangeAfter, "off by default")
        assertEquals("Arrange all afterwards", vm.s.arrange!!.copyPanel!!.arrangeLabel)
        vm.onArrangeAfterCopyChanged(true)
        vm.onAddCopies()
        assertEquals(2, vm.ids.size)
        assertEquals("1 clone added", vm.s.toast?.message)
        assertTrue(vm.centre(a) != 40.0 to 40.0, "the original was arranged as well")
        assertFalse(vm.s.canvas.objects.any { it.error })
        vm.onUndo()
        assertEquals(listOf(a), vm.ids)
        assertEquals(40.0 to 40.0, vm.centre(a))
        vm.onToolPicked(ArrangeTool.Copy)
        assertTrue(vm.s.arrange!!.copyPanel!!.arrangeAfter, "the choice is kept")
    }

    @Test
    fun `AC4 copies are limited to fifty`() {
        val vm = viewModel()
        vm.add()
        vm.onToolPicked(ArrangeTool.Copy)
        vm.onLinkCopiesChanged(false)
        repeat(60) { vm.onCopiesStep(1) }
        assertEquals(50, vm.s.arrange?.copyPanel?.copies)
        assertFalse(vm.s.arrange!!.copyPanel!!.plusEnabled)
        repeat(60) { vm.onCopiesStep(-1) }
        assertFalse(vm.s.arrange!!.copyPanel!!.minusEnabled)
    }

    // AC26
    @Test
    fun AC26UndoStepsBackThroughMoveRotateScaleAndAdd() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        val a = vm.ids.single()
        assertFalse(vm.s.undo.enabled)
        val start = vm.transform(a)
        vm.onObjectDragged(a, 50.0, 50.0)
        vm.onToolPicked(ArrangeTool.Rotate)
        vm.onRotate(1)
        vm.onToolPicked(ArrangeTool.Scale)
        vm.onScaleTyped(null, "200")
        vm.add(name = "b.stl")
        assertTrue(vm.s.undo.enabled)
        vm.onUndo() // add b
        assertEquals(listOf(a), vm.ids)
        vm.onMenuPicked(a)
        vm.onUndo() // scale
        assertEquals(listOf(1.0, 1.0, 1.0), vm.transform(a).scale)
        assertEquals(a, vm.selectedId())
        vm.onUndo() // rotate
        assertEquals(listOf(0.0, 0.0, 0.0), vm.transform(a).rotation)
        vm.onUndo() // drag
        assertEquals(start, vm.transform(a))
        assertFalse(vm.s.undo.enabled)
        vm.onUndo()
        assertEquals(start, vm.transform(a))
    }

    @Test
    fun AC26NudgeRunsMergeIntoOneStep() {
        val vm = viewModel()
        vm.add()
        val id = vm.ids.single()
        val start = vm.centre(id)
        vm.onToolPicked(ArrangeTool.Move)
        repeat(5) { vm.onNudge(NudgeDirection.Right) }
        assertEquals(start.first + 50, vm.centre(id).first)
        vm.onUndo()
        assertEquals(start, vm.centre(id))
        assertFalse(vm.s.undo.enabled)
    }

    // AC27
    @Test
    fun AC27ArrangeAllPacksEverythingAndOffersUndo() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl")
        val (a, b) = vm.ids
        vm.onMenuPicked(a)
        vm.onObjectDragged(a, 100.0, 100.0)
        vm.onMenuPicked(b)
        vm.onObjectDragged(b, 105.0, 100.0)
        assertTrue(vm.s.canvas.objects.all { it.error })
        assertTrue(vm.s.arrangeAll.visible)
        vm.onArrangeAll()
        assertFalse(vm.s.canvas.objects.any { it.error })
        assertEquals("Arranged", vm.s.toast?.message)
        assertEquals("Undo", vm.s.toast?.actionLabel)
        val request = arranger.requests.last()
        assertEquals(6.0, request.spacing)
        assertFalse(request.allowRotation)
        assertTrue(request.items.none { it.fixed })
        vm.onToastActionClicked()
        assertEquals(100.0 to 100.0, vm.centre(a))
        assertEquals(105.0 to 100.0, vm.centre(b))
    }

    @Test
    fun AC27ModelsThatDoNotFitStayOutsideWithAToast() {
        val vm = viewModel()
        vm.add(name = "a.stl", x = 340f, y = 340f)
        vm.add(name = "b.stl", x = 100f, y = 100f)
        vm.onArrangeAll()
        assertEquals("1 model doesn't fit", vm.s.toast?.message)
        assertTrue(vm.s.canvas.objects.last().error)
    }

    @Test
    fun AC27ArrangeAllIsHiddenWithoutModelsAndInPreview() {
        val vm = viewModel()
        assertFalse(vm.s.arrangeAll.visible)
        vm.add()
        assertTrue(vm.s.arrangeAll.visible)
        vm.onArrangeDone()
        vm.onSliceClicked()
        assertFalse(vm.s.arrangeAll.visible, "hidden while slicing")
    }

    // Item 4: Undo in the top bar, Arrange all in the "..." sheet next to the project actions, Delete in the tools grid.
    @Test
    fun TopBarUndoIsEnabledWithTheStackAlsoWithNothingSelected() {
        val vm = viewModel()
        assertFalse(vm.s.undo.visible, "no project yet")
        vm.add()
        val id = vm.ids.single()
        assertTrue(vm.s.undo.visible)
        assertFalse(vm.s.undo.enabled)
        vm.onObjectDragged(id, 50.0, 60.0)
        assertTrue(vm.s.undo.enabled)
        vm.onArrangeDone()
        assertNull(vm.s.arrange)
        assertTrue(vm.s.undo.enabled, "also with nothing selected")
        vm.onUndo()
        assertFalse(vm.s.undo.enabled)
        vm.onSliceClicked()
        assertFalse(vm.s.undo.visible, "hidden while slicing")
    }

    @Test
    fun MoreSheetHasProjectAndToolsSections() {
        val vm = viewModel()
        vm.add()
        val menu = assertNotNull(vm.s.projectMenu)
        assertEquals("Project", menu.projectTitle)
        assertEquals("Tools", menu.toolsTitle)
        assertEquals(listOf("Duplicate", "Export 3MF", "Rename project"), menu.items.map { it.label })
        assertEquals(listOf("Arrange all", "Select all", "Delete all"), menu.tools.map { it.label })
        assertTrue(menu.tools.all { it.enabled })
        vm.onSliceClicked()
        assertTrue(vm.s.projectMenu!!.tools.isEmpty(), "no tools while slicing")
    }

    @Test
    fun MoreSheetArrangeAllPacksTheModels() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl")
        val (a, b) = vm.ids
        vm.onMenuPicked(a)
        vm.onObjectDragged(a, 100.0, 100.0)
        vm.onMenuPicked(b)
        vm.onObjectDragged(b, 105.0, 100.0)
        vm.onMoreToolPicked(MoreTool.ArrangeAll)
        assertFalse(vm.s.canvas.objects.any { it.error })
        assertEquals("Arranged", vm.s.toast?.message)
    }

    @Test
    fun DeleteTileDeletesTheSelectedModelWithAnUndoToast() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl")
        val (a, b) = vm.ids
        vm.onToolPicked(ArrangeTool.Delete)
        assertEquals(listOf(a), vm.ids)
        assertNull(vm.s.arrange)
        assertEquals("Deleted “b”", vm.s.toast?.message)
        vm.onToastActionClicked()
        assertEquals(listOf(a, b), vm.ids)
    }

    // Item 2: camera focus on the selection (AC11a): exactly one move per selection.
    private fun focusId(vm: EditorViewModel) = vm.s.canvas.focusRequest?.id ?: 0

    @Test
    fun OpeningTheSheetWaitsForTheSettledCoverageAndMovesTheCameraOnce() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        assertNull(vm.s.canvas.focusRequest, "sheet opening: no move before the coverage settled")
        vm.onArrangeSheetCoverage(0.45)
        vm.onArrangeSheetCoverage(0.43)
        assertNull(vm.s.canvas.focusRequest, "debounced while the sheet animates")
        dispatcher.scheduler.advanceTimeBy(300)
        val first = assertNotNull(vm.s.canvas.focusRequest)
        assertEquals(vm.ids.single(), first.objectId)
        assertFalse(first.onlyIfNeeded)
        assertEquals(ViewportInsets.arrange(bottom = 0.43), vm.s.canvas.insets)
        dispatcher.scheduler.advanceTimeBy(5000)
        assertEquals(first, vm.s.canvas.focusRequest, "no second request (no fallback after the coverage, no move on open)")
        vm.onArrangeSheetCoverage(0.43)
        dispatcher.scheduler.advanceTimeBy(300)
        assertEquals(first, vm.s.canvas.focusRequest, "the same coverage again is not a change")
    }

    @Test
    fun WithoutAReportTheFocusFallsBackToTheLastKnownCoverage() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        dispatcher.scheduler.advanceTimeBy(1000)
        assertNull(vm.s.canvas.focusRequest, "never measured: keeps waiting for the real value")
        dispatcher.scheduler.advanceTimeBy(1000)
        assertNotNull(vm.s.canvas.focusRequest, "unmeasured timeout")
        vm.onArrangeSheetCoverage(0.4)
        dispatcher.scheduler.advanceTimeBy(300)
        vm.onArrangeDone()
        val closed = focusId(vm)
        vm.onObjectTapped(vm.ids.single())
        assertEquals(closed, focusId(vm), "opening again: waiting")
        dispatcher.scheduler.advanceTimeBy(350)
        assertEquals(closed + 1, focusId(vm), "measured before: fallback after about 300 ms")
        assertEquals(ViewportInsets.arrange(bottom = 0.4), vm.s.canvas.insets, "uses the last known coverage")
    }

    @Test
    fun SelectingAnotherModelWithTheSheetOpenFocusesAtOnce() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl")
        val (a, b) = vm.ids
        vm.onArrangeSheetCoverage(0.45)
        dispatcher.scheduler.advanceTimeBy(300)
        val first = assertNotNull(vm.s.canvas.focusRequest)
        assertEquals(b, first.objectId)
        vm.onToolPicked(ArrangeTool.Move)
        assertEquals(first, vm.s.canvas.focusRequest, "a panel change alone does not move the camera")
        vm.onMenuPicked(a)
        val second = assertNotNull(vm.s.canvas.focusRequest)
        assertEquals(a, second.objectId)
        assertEquals(first.id + 1, second.id, "immediately, current coverage")
        assertFalse(second.onlyIfNeeded)
        vm.onObjectTapped(a)
        assertEquals(second, vm.s.canvas.focusRequest, "same selection: no new request")
    }

    @Test
    fun ASettledSheetHeightChangeOnlyAsksForARecheckAndFlickerDoesNot() {
        val vm = viewModel()
        vm.add()
        vm.onArrangeSheetCoverage(0.4)
        dispatcher.scheduler.advanceTimeBy(300)
        val id = focusId(vm)
        vm.onArrangeSheetCoverage(0.40)
        vm.onArrangeSheetCoverage(0.55)
        vm.onArrangeSheetCoverage(0.53)
        assertEquals(id, focusId(vm), "debounced while the sheet animates")
        dispatcher.scheduler.advanceTimeBy(300)
        val recheck = assertNotNull(vm.s.canvas.focusRequest)
        assertEquals(id + 1, recheck.id)
        assertTrue(recheck.onlyIfNeeded, "the canvas moves only if the model is hidden or off centre")
        assertEquals(vm.ids.single(), recheck.objectId)
        assertEquals(ViewportInsets.arrange(bottom = 0.53), vm.s.canvas.insets)
        vm.onArrangeSheetCoverage(0.535)
        dispatcher.scheduler.advanceTimeBy(300)
        assertEquals(id + 1, focusId(vm), "a change under 2 percent is ignored")
    }

    @Test
    fun `AC20 the thumbnail is taken while editing after the plate settles`() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.onCanvasEvent(de.crysxd.pocketknife.canvas.CanvasEvent.Snapshot(dataUrl = "data:image/png;base64,AAECAw=="))
        val a = vm.ids.single()
        val before = vm.s.canvas.snapshotRequest
        vm.onObjectDragged(a, 90.0, 90.0)
        dispatcher.scheduler.advanceTimeBy(1_000)
        assertEquals(before, vm.s.canvas.snapshotRequest, "waits until the plate settles")
        dispatcher.scheduler.advanceTimeBy(600)
        assertEquals(before + 1, vm.s.canvas.snapshotRequest)
        vm.onObjectDragged(a, 100.0, 100.0) // changes before the answer arrives
        vm.onCanvasEvent(de.crysxd.pocketknife.canvas.CanvasEvent.Snapshot(dataUrl = "data:image/png;base64,AAECAw=="))
        dispatcher.scheduler.advanceTimeBy(1_600)
        assertEquals(before + 2, vm.s.canvas.snapshotRequest, "the older picture does not count: another one follows")
    }

    @Test
    fun AShorterSheetWhileOpenKeepsTheViewWhereItIs() {
        val vm = viewModel()
        vm.add()
        vm.onArrangeSheetCoverage(0.4)
        dispatcher.scheduler.advanceTimeBy(300)
        vm.onArrangeSheetCoverage(0.55)
        dispatcher.scheduler.advanceTimeBy(300)
        val id = focusId(vm)
        assertEquals(ViewportInsets.arrange(bottom = 0.55), vm.s.canvas.insets, "a taller panel pushes the view up")
        vm.onArrangeSheetCoverage(0.4)
        dispatcher.scheduler.advanceTimeBy(300)
        assertEquals(ViewportInsets.arrange(bottom = 0.55), vm.s.canvas.insets, "back to the tools grid: the view stays")
        assertEquals(id, focusId(vm), "no camera move")
        vm.onArrangeDone()
        vm.onObjectTapped(vm.ids.single())
        vm.onArrangeSheetCoverage(0.4)
        dispatcher.scheduler.advanceTimeBy(300)
        assertEquals(ViewportInsets.arrange(bottom = 0.4), vm.s.canvas.insets, "a fresh open measures again")
    }

    @Test
    fun ClosingTheSheetGlidesBackToThePlateOnceAndOpeningAgainWaitsAgain() {
        val vm = viewModel()
        vm.add()
        val a = vm.ids.single()
        vm.onArrangeSheetCoverage(0.45)
        dispatcher.scheduler.advanceTimeBy(300)
        val opened = focusId(vm)
        vm.onArrangeDone()
        val closed = assertNotNull(vm.s.canvas.focusRequest)
        assertEquals(opened + 1, closed.id)
        assertNull(closed.objectId, "no object: the canvas frames the plate")
        assertEquals(ViewportInsets.Edit, vm.s.canvas.insets)
        dispatcher.scheduler.advanceTimeBy(5000)
        assertEquals(closed, vm.s.canvas.focusRequest, "one glide only")
        vm.onArrangeDone()
        assertEquals(closed, vm.s.canvas.focusRequest, "nothing selected: nothing to close")
        vm.onObjectTapped(a)
        assertEquals(closed, vm.s.canvas.focusRequest, "selecting again: waits for the sheet")
        vm.onArrangeSheetCoverage(0.45)
        dispatcher.scheduler.advanceTimeBy(300)
        assertEquals(closed.id + 1, focusId(vm))
        assertEquals(a, vm.s.canvas.focusRequest!!.objectId)
    }

    @Test
    fun TheOtherWaysToCloseTheSheetAlsoRecentreOnce() {
        val vm = viewModel()
        vm.add()
        vm.onArrangeSheetCoverage(0.45)
        dispatcher.scheduler.advanceTimeBy(300)
        val opened = focusId(vm)
        vm.onArrangeBack()
        vm.onArrangeBack()
        assertEquals(opened + 1, focusId(vm), "back from the tools menu closes the sheet")
        assertNull(vm.s.canvas.focusRequest!!.objectId)
    }

    // Item 3: lay on face enter / leave / result animation.
    @Test
    fun LayOnFaceApplyAsksTheCanvasToAnimateTheResultButCancelDoesNot() {
        val vm = viewModel()
        vm.add(x = 10f, y = 20f, z = 40f)
        val id = vm.ids.single()
        vm.onArrangeSheetCoverage(0.45)
        dispatcher.scheduler.advanceTimeBy(300)
        val focus = assertNotNull(vm.s.canvas.focusRequest)
        val from = vm.transform(id)
        vm.onToolPicked(ArrangeTool.LayOnFace)
        assertEquals(ViewportInsets.LayOnFace, vm.s.canvas.insets)
        assertEquals(focus, vm.s.canvas.focusRequest, "entering lay on face is the canvas' own transition")
        vm.onFacePicked(0.0, 1.0, 0.0)
        vm.onArrangeBack()
        assertNull(vm.s.canvas.transformAnimation)
        vm.onToolPicked(ArrangeTool.LayOnFace)
        vm.onFacePicked(1.0, 0.0, 0.0)
        vm.onLayOnFaceApply()
        val animation = assertNotNull(vm.s.canvas.transformAnimation)
        assertEquals(id, animation.objectId)
        assertEquals(from, animation.from)
        assertEquals(vm.transform(id), animation.to)
        assertTrue(animation.from != animation.to)
        assertEquals(focus, vm.s.canvas.focusRequest, "leaving lay on face restores the old view, no new focus")
    }

    // Scale changes animate on the canvas (short, so hold-to-repeat stays responsive).
    @Test
    fun ScaleStepsAndResetAskTheCanvasToAnimateTheChange() {
        val vm = viewModel()
        vm.add(x = 10f, y = 20f, z = 40f)
        val id = vm.ids.single()
        vm.onToolPicked(ArrangeTool.Scale)
        val from = vm.transform(id)
        vm.onScaleStep(1)
        val step = assertNotNull(vm.s.canvas.transformAnimation)
        assertEquals(id, step.objectId)
        assertEquals(from, step.from)
        assertEquals(vm.transform(id), step.to)
        assertEquals(TransformAnimation.SCALE_MS, step.durationMs)
        vm.onResetScale()
        val reset = assertNotNull(vm.s.canvas.transformAnimation)
        assertTrue(reset.id > step.id, "every change is a new one-shot animation")
        assertEquals(vm.transform(id), reset.to)
        vm.onResetScale()
        assertEquals(reset.id, vm.s.canvas.transformAnimation!!.id, "a reset that changes nothing does not animate")
    }

    // After scaling, the camera reframes the object once the change settled (one move per hold-to-repeat run).
    @Test
    fun ScalingReframesTheCameraOnceAfterTheRunSettles() {
        val vm = viewModel()
        vm.add(x = 10f, y = 20f, z = 40f)
        val id = vm.ids.single()
        vm.onArrangeSheetCoverage(0.45)
        dispatcher.scheduler.advanceTimeBy(2000)
        val before = assertNotNull(vm.s.canvas.focusRequest).id
        vm.onToolPicked(ArrangeTool.Scale)
        vm.onScaleStep(1)
        dispatcher.scheduler.advanceTimeBy(120)
        vm.onScaleStep(1)
        dispatcher.scheduler.advanceTimeBy(120)
        vm.onScaleStep(1)
        assertEquals(before, vm.s.canvas.focusRequest!!.id, "no camera move while the run goes on")
        dispatcher.scheduler.advanceTimeBy(600)
        val reframe = assertNotNull(vm.s.canvas.focusRequest)
        assertEquals(before + 1, reframe.id, "exactly one reframe")
        assertEquals(id, reframe.objectId)
        assertTrue(reframe.reframe)
        assertTrue(!reframe.onlyIfNeeded)
    }

    // The camera follows moves: nudge runs reframe once, a drag asks for a re-check only (no pull under the finger).
    @Test
    fun MovingFollowsTheCameraWithoutZoomingAndADragOnlyRechecks() {
        val vm = viewModel()
        vm.add(x = 10f, y = 20f, z = 40f)
        val id = vm.ids.single()
        vm.onArrangeSheetCoverage(0.45)
        dispatcher.scheduler.advanceTimeBy(2000)
        val before = assertNotNull(vm.s.canvas.focusRequest).id
        vm.onToolPicked(ArrangeTool.Move)
        vm.onNudge(NudgeDirection.Right)
        dispatcher.scheduler.advanceTimeBy(150)
        vm.onNudge(NudgeDirection.Right)
        assertEquals(before, vm.s.canvas.focusRequest!!.id)
        dispatcher.scheduler.advanceTimeBy(800)
        val follow = assertNotNull(vm.s.canvas.focusRequest)
        assertEquals(before + 1, follow.id, "one camera check per nudge run")
        assertTrue(follow.onlyIfNeeded, "move follows at the same distance, no zoom (reframing zoomed in on every tap)")
        assertTrue(!follow.reframe)
        vm.onObjectDragged(id, 60.0, 60.0)
        val drag = assertNotNull(vm.s.canvas.focusRequest)
        assertEquals(before + 2, drag.id)
        assertTrue(drag.onlyIfNeeded)
        assertTrue(!drag.reframe)
    }

    // Move (nudge, centre, typed) and rotate (steps, typed, reset) animate too; drag stays live in the canvas.
    @Test
    fun NudgeAndRotateStepsAskTheCanvasToAnimateTheChange() {
        val vm = viewModel()
        vm.add(x = 10f, y = 20f, z = 40f)
        val id = vm.ids.single()
        vm.onToolPicked(ArrangeTool.Move)
        val beforeNudge = vm.transform(id)
        vm.onNudge(NudgeDirection.Right)
        val nudge = assertNotNull(vm.s.canvas.transformAnimation)
        assertEquals(beforeNudge, nudge.from)
        assertEquals(vm.transform(id), nudge.to)
        assertEquals(TransformAnimation.MOVE_MS, nudge.durationMs)
        vm.onToolPicked(ArrangeTool.Rotate)
        val beforeRotate = vm.transform(id)
        vm.onRotate(1)
        val rotate = assertNotNull(vm.s.canvas.transformAnimation)
        assertTrue(rotate.id > nudge.id)
        assertEquals(beforeRotate, rotate.from)
        assertEquals(TransformAnimation.ROTATE_MS, rotate.durationMs)
    }

    // Autosave (implementation note)
    @Test
    fun plateChangesAreSavedDebounced() {
        val vm = viewModel()
        vm.add()
        val id = repository.list().single().id
        val obj = vm.ids.single()
        vm.onObjectDragged(obj, 77.0, 66.0)
        val saved = { repository.load(id)!!.objects.single().transform }
        assertTrue(saved() != vm.transform(obj), "not written immediately")
        dispatcher.scheduler.advanceTimeBy(600)
        assertEquals(vm.transform(obj), saved())
        // Leaving writes pending edits at once.
        vm.onObjectDragged(obj, 10.0, 10.0)
        vm.onBackClicked()
        assertEquals(vm.transform(obj), saved())
    }

    @Test
    fun aReopenedProjectKeepsAllTransforms() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl")
        vm.onObjectDragged(vm.ids.last(), 200.0, 50.0)
        vm.onToolPicked(ArrangeTool.Rotate)
        vm.onRotate(1)
        vm.close()
        val reopened = viewModel(projectId = repository.list().single().id)
        assertEquals(vm.s.canvas.objects.map { it.transform }, reopened.s.canvas.objects.map { it.transform })
        assertEquals(2, reopened.s.canvas.objects.size)
    }

    @Test
    fun anOldProjectWithAnUnplacedObjectIsPlacedOnOpen() {
        val mesh = stl("old.stl", x = 40f, y = 30f, z = 10f)
        val created = repository.create(name = "old", meshTempPath = mesh)
        val vm = viewModel(projectId = created.id)
        val id = vm.ids.single()
        assertFalse(vm.s.canvas.objects.single().error)
        assertEquals(0.0, PlateGeometry.bounds(vm.hullOf(id), vm.transform(id)).minZ.r())
        assertEquals(vm.transform(id), repository.load(created.id)!!.objects.single().transform, "stored")
    }

    @Test
    fun AC7CanvasObjectTapSelectsAndShowsTheFootprint() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl", x = 30f)
        vm.onCanvasEvent(CanvasEvent.Tap)
        assertNull(vm.selectedId())
        assertTrue(vm.s.canvas.objects.all { it.footprint == null })
        assertFalse(vm.s.canvas.dragEnabled)
        val (a, b) = vm.ids
        vm.onCanvasEvent(CanvasEvent.ObjectTapped(a))
        assertEquals(a, vm.selectedId())
        assertNotNull(vm.s.arrange)
        assertTrue(vm.s.canvas.dragEnabled)
        assertNotNull(vm.s.canvas.objects.first { it.id == a }.footprint)
        assertNull(vm.s.canvas.objects.first { it.id == b }.footprint)
        vm.onCanvasEvent(CanvasEvent.ObjectTapped(b))
        assertEquals(b, vm.selectedId())
        vm.onCanvasEvent(CanvasEvent.ObjectTapped("gone"))
        assertEquals(b, vm.selectedId())
    }

    @Test
    fun AC13DragEventMovesTheSelectedObjectOnly() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl", x = 30f)
        val (a, b) = vm.ids
        vm.onCanvasEvent(CanvasEvent.ObjectTapped(b))
        val aBefore = vm.transform(a)
        vm.onCanvasEvent(CanvasEvent.ObjectMoved(id = a, x = 50.0, y = 60.0))
        assertEquals(aBefore, vm.transform(a), "an unselected object is not moved")
        vm.onCanvasEvent(CanvasEvent.ObjectMoved(id = b, x = 300.0, y = -20.0))
        assertEquals(300.0 to -20.0, vm.centre(b), "not clamped to the bed")
        assertTrue(vm.s.canvas.objects.first { it.id == b }.error, "pushed off the bed: red")
        val footprint = vm.s.canvas.objects.first { it.id == b }.footprint!!
        assertEquals(300.0, (footprint.minOf { it.first } + footprint.maxOf { it.first }) / 2, 1e-6)
    }

    @Test
    fun dragIsOffInLayOnFaceAndWhileSlicing() {
        val vm = viewModel()
        vm.add()
        assertTrue(vm.s.canvas.dragEnabled)
        vm.onToolPicked(ArrangeTool.LayOnFace)
        assertFalse(vm.s.canvas.dragEnabled)
        vm.onArrangeBack()
        assertTrue(vm.s.canvas.dragEnabled)
        vm.onArrangeDone()
        assertFalse(vm.s.canvas.dragEnabled, "nothing selected")
    }

    @Test
    fun AC20CanvasShowsOnlyTheSelectedObjectInLayOnFaceAndFaceEventsReachTheState() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl", x = 30f)
        val (a, b) = vm.ids
        vm.onCanvasEvent(CanvasEvent.ObjectTapped(a))
        assertNull(vm.s.canvas.layOnFaceObjectId)
        vm.onToolPicked(ArrangeTool.LayOnFace)
        assertEquals(a, vm.s.canvas.layOnFaceObjectId)
        assertEquals(ViewportInsets.LayOnFace, vm.s.canvas.insets)
        vm.onCanvasEvent(CanvasEvent.ObjectTapped(b))
        assertEquals(a, vm.selectedId(), "taps on objects are ignored in lay on face")
        vm.onCanvasEvent(CanvasEvent.Tap)
        assertNotNull(vm.s.layOnFace, "an empty tap does not leave lay on face")
        vm.onCanvasEvent(CanvasEvent.FacePicked(x = 1.0, y = 0.0, z = 0.0))
        assertTrue(vm.s.layOnFace!!.applyEnabled)
        vm.onCanvasEvent(CanvasEvent.FaceCleared)
        assertFalse(vm.s.layOnFace!!.applyEnabled)
        val resets = vm.s.canvas.resetViewRequest
        vm.onLayOnFaceResetView()
        assertEquals(resets + 1, vm.s.canvas.resetViewRequest)
        vm.onCanvasEvent(CanvasEvent.FacePicked(x = 0.0, y = 0.0, z = 1.0))
        vm.onLayOnFaceApply()
        assertNull(vm.s.canvas.layOnFaceObjectId)
        assertEquals(ViewportInsets.arrange(bottom = 0.5), vm.s.canvas.insets)
    }

    @Test
    fun canvasTapEventsCloseTheSheet() {
        val vm = viewModel()
        vm.add()
        vm.onCanvasEvent(CanvasEvent.Tap)
        assertNull(vm.s.arrange)
    }

    private class RecordingEngine : SlicingEngine {
        override val version = "test"
        val requests = mutableListOf<SliceRequest>()
        private var script = Channel<Any>(Channel.UNLIMITED)

        fun complete(output: String) {
            script.trySend(SliceEvent.Completed(gcodePath = output, printTime = 134.minutes, filamentGrams = 38.2, filamentMillimetres = 12000.0))
        }

        override fun slice(request: SliceRequest): Flow<SliceEvent> = flow {
            requests += request
            script = Channel(Channel.UNLIMITED)
            try {
                for (item in script) {
                    when (item) {
                        is Throwable -> throw item
                        is SliceEvent.Completed -> {
                            emit(item)
                            return@flow
                        }
                        is SliceEvent -> emit(item)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    // Numeric field dialog (AC14 / AC15 / AC17 fields are tappable)
    @Test
    fun tappingAFieldOpensTheDialogWithTheCurrentNumberAndConfirmCommits() {
        val vm = viewModel()
        vm.add()
        vm.onToolPicked(ArrangeTool.Move)
        val move = assertNotNull(vm.s.arrange?.move)
        assertEquals(ArrangeField.PositionX, move.xField.field)
        vm.onFieldEditStarted(ArrangeField.PositionX)
        val dialog = assertNotNull(vm.s.arrange?.fieldDialog)
        assertEquals(move.xField.value, dialog.text)
        vm.onFieldTextChanged("42")
        vm.onFieldConfirmed()
        assertNull(vm.s.arrange?.fieldDialog)
        assertEquals(42.0, vm.centre(vm.ids.single()).first)
        vm.onFieldEditStarted(ArrangeField.PositionY)
        vm.onFieldDismissed()
        assertNull(vm.s.arrange?.fieldDialog)
    }

    @Test
    fun scaleAndRotateFieldsCommitThroughTheSameIntents() {
        val vm = viewModel()
        vm.add()
        vm.onToolPicked(ArrangeTool.Scale)
        vm.onFieldEditStarted(ArrangeField.Scale)
        vm.onFieldTextChanged("50")
        vm.onFieldConfirmed()
        assertEquals(0.5, vm.transform(vm.ids.single()).scale[0])
        vm.onToolPicked(ArrangeTool.Rotate)
        vm.onFieldEditStarted(ArrangeField.Angle)
        vm.onFieldTextChanged("30")
        vm.onFieldConfirmed()
        assertEquals(30.0, vm.transform(vm.ids.single()).rotation[2])
    }

    /** An arrange that waits until the test opens the gate (the engine "works"). */
    private class GatedArranger(private val inner: FakePlateArranger) : PlateArranger {
        var gate = CompletableDeferred<Unit>().also { it.complete(Unit) }
        var calls = 0

        override suspend fun arrange(request: ArrangeRequest): List<ArrangedItem> {
            calls++
            gate.await()
            return inner.arrange(request)
        }
    }

    private fun gatedViewModel(): Pair<EditorViewModel, GatedArranger> {
        val gated = GatedArranger(arranger)
        val vm = EditorViewModel(
            threeMf = threeMf,
            projectId = null,
            repository = repository,
            profiles = profiles,
            engine = engine,
            arranger = gated,
            importFile = Files::copy,
            workDir = "$dir/work",
            ioDispatcher = dispatcher,
            revealDuration = Duration.ZERO,
        ).also { viewModels += it }
        return vm to gated
    }

    @Test
    fun toastUndoOfADeleteKeepsTheModelWhenTheUndoToolRunsLater() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl")
        val (a, b) = vm.ids
        val bStart = vm.centre(b)
        vm.onMenuPicked(a)
        vm.onDeleteSelected()
        vm.onMenuPicked(b)
        vm.onObjectDragged(b, 150.0, 150.0)
        assertEquals(150.0 to 150.0, vm.centre(b))
        vm.onToastActionClicked()
        assertEquals(listOf(a, b), vm.ids.sorted().let { listOf(a, b) }.filter { it in vm.ids })
        assertTrue(a in vm.ids, "the toast brought the model back")
        vm.onUndo()
        assertTrue(a in vm.ids, "the Undo tool must not remove it again")
        assertEquals(bStart, vm.centre(b), "the drag of b is undone")
        vm.onUndo()
        assertTrue(a in vm.ids && b in vm.ids, "the delete step itself is gone from the history")
        assertEquals(2, vm.ids.size)
    }

    @Test
    fun holdToRepeatRotateAndScaleStepsMergeIntoOneUndoStep() {
        val vm = viewModel()
        vm.add()
        val id = vm.ids.single()
        vm.onToolPicked(ArrangeTool.Rotate)
        repeat(6) { vm.onRotate(1) }
        assertEquals(90.0, vm.transform(id).rotation[2])
        vm.onToolPicked(ArrangeTool.Scale)
        repeat(4) { vm.onScaleStep(1) }
        assertEquals(1.2, vm.transform(id).scale[0], 1e-9)
        vm.onUndo()
        assertEquals(listOf(1.0, 1.0, 1.0), vm.transform(id).scale)
        vm.onUndo()
        assertEquals(listOf(0.0, 0.0, 0.0), vm.transform(id).rotation)
        assertFalse(vm.s.undo.enabled)
    }

    @Test
    fun duplicateRunsOnceAndDisablesAddArrangeAllAndSliceWhileTheEngineWorks() {
        val (vm, gated) = gatedViewModel()
        vm.add(name = "a.stl")
        gated.gate = CompletableDeferred()
        val calls = gated.calls
        vm.onToolPicked(ArrangeTool.Copy)
        vm.onAddCopies()
        vm.onAddCopies()
        assertEquals(calls + 1, gated.calls, "the second tap is ignored")
        assertFalse(vm.s.arrange!!.copyPanel!!.addEnabled)
        assertFalse(vm.s.arrangeAll.enabled)
        assertFalse(vm.s.sliceButton!!.enabled)
        vm.onArrangeAll()
        assertEquals(calls + 1, gated.calls, "Arrange all waits as well")
        gated.gate.complete(Unit)
        assertEquals(2, vm.ids.size)
        assertTrue(vm.s.arrangeAll.enabled)
        assertTrue(vm.s.sliceButton!!.enabled)
    }

    @Test
    fun arrangeResultIsDroppedWhenThePlateChangedMeanwhile() {
        val (vm, gated) = gatedViewModel()
        vm.add(name = "a.stl")
        val a = vm.ids.single()
        gated.gate = CompletableDeferred()
        vm.onToolPicked(ArrangeTool.Copy)
        vm.onAddCopies()
        vm.onObjectDragged(a, 90.0, 90.0)
        gated.gate.complete(Unit)
        assertEquals(listOf(a), vm.ids, "no copy was added to a plate that moved on")
        assertEquals(90.0 to 90.0, vm.centre(a))
        assertTrue(vm.s.sliceButton!!.enabled)
        gated.gate = CompletableDeferred()
        vm.onArrangeAll()
        vm.onObjectDragged(a, 120.0, 120.0)
        gated.gate.complete(Unit)
        assertEquals(120.0 to 120.0, vm.centre(a))
        assertNull(vm.s.toast?.actionLabel, "no undo toast for an arrange that was dropped")
    }

    @Test
    fun AC27ArrangeAllShowsTheBlockingLoaderWhenItTakesLong() {
        val (vm, gated) = gatedViewModel()
        vm.add(name = "a.stl")
        vm.onObjectDragged(vm.ids.single(), 90.0, 90.0)
        gated.gate = CompletableDeferred()
        vm.onArrangeAll()
        assertNull(vm.s.blockingLoader, "a quick arrange shows no loader")
        dispatcher.scheduler.advanceTimeBy(250)
        assertEquals("Arranging models", vm.s.blockingLoader?.title)
        gated.gate.complete(Unit)
        assertNull(vm.s.blockingLoader)
        assertEquals("Undo", vm.s.toast?.actionLabel)
    }

    @Test
    fun AC27AQuickArrangeNeverShowsTheLoaderLater() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.onArrangeAll()
        dispatcher.scheduler.advanceTimeBy(1000)
        assertNull(vm.s.blockingLoader)
    }

    @Test
    fun AC21ArrangeAllPlatesShowsTheBlockingLoaderWhenItTakesLong() {
        val (vm, gated) = gatedViewModel()
        vm.add(name = "a.stl")
        gated.gate = CompletableDeferred()
        vm.onArrangeAllPlates()
        dispatcher.scheduler.advanceTimeBy(250)
        assertEquals("Finding space on all plates", vm.s.blockingLoader?.subtitle)
        gated.gate.complete(Unit)
        assertNull(vm.s.blockingLoader)
    }

    @Test
    fun arrangeAllThatMovesNothingPushesNoUndoStep() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        val a = vm.ids.single()
        vm.onObjectDragged(a, 120.0, 130.0)
        val start = vm.centre(a)
        vm.onArrangeAll()
        val arranged = vm.centre(a)
        assertTrue(arranged != start)
        vm.onArrangeAll()
        assertEquals(arranged, vm.centre(a))
        assertNull(vm.s.toast?.actionLabel, "nothing moved: no undo offer")
        assertEquals("Already arranged", vm.s.toast?.message)
        vm.onUndo()
        assertEquals(start, vm.centre(a), "one undo goes back past the first arrange only")
    }

    // AC18
    @Test
    fun turningTheLockBackOnScalesAllAxesByTheSameFactor() {
        val vm = viewModel()
        vm.add()
        val id = vm.ids.single()
        vm.onToolPicked(ArrangeTool.Scale)
        vm.onLockToggled()
        vm.onScaleTyped(PlateAxis.X, "200")
        vm.onScaleTyped(PlateAxis.Y, "100")
        vm.onScaleTyped(PlateAxis.Z, "50")
        vm.onLockToggled()
        assertEquals("200 %", vm.s.arrange!!.scale!!.uniformLabel, "the uniform value is X")
        vm.onScaleTyped(null, "400")
        assertEquals(listOf(4.0, 2.0, 1.0), vm.transform(id).scale, "ratios are kept")
        vm.onScaleStep(1)
        assertEquals(4.05, vm.transform(id).scale[0], 1e-9)
        assertEquals(2.025, vm.transform(id).scale[1], 1e-9)
        assertEquals(1.0125, vm.transform(id).scale[2], 1e-9)
    }

    @Test
    fun aSaveThatIsStillWaitingDoesNotOverwriteAnImportAndLeavingWritesTheLatestPlate() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        val a = vm.ids.single()
        vm.onObjectDragged(a, 80.0, 70.0)
        vm.add(name = "b.stl")
        dispatcher.scheduler.advanceTimeBy(2000)
        val saved = repository.load(vm.s.canvas.objects.first().meshPath.substringBeforeLast("/objects/").substringAfterLast('/'))!!
        assertEquals(2, saved.objects.size, "the import survives the debounced save")
        assertEquals(listOf(80.0, 70.0), PlateOps.centre(vm.hullOf(a), saved.objects.first { it.id == a }.transform).toList().map { it.r() })
        vm.close()
        var closed = false
        val leaving = EditorViewModel(
            threeMf = threeMf,
            projectId = saved.id,
            repository = repository,
            profiles = profiles,
            engine = engine,
            arranger = arranger,
            onClose = { closed = true },
            importFile = Files::copy,
            workDir = "$dir/work2",
            ioDispatcher = dispatcher,
            revealDuration = Duration.ZERO,
        ).also { viewModels += it }
        leaving.onObjectTapped(leaving.ids.first())
        leaving.onObjectDragged(leaving.ids.first(), 60.0, 60.0)
        leaving.onBackClicked()
        assertTrue(closed || leaving.s.canvas.objects.isNotEmpty())
        dispatcher.scheduler.advanceTimeBy(2000)
        val after = repository.load(saved.id)!!
        assertEquals(listOf(60.0, 60.0), PlateOps.centre(leaving.hullOf(leaving.ids.first()), after.objects.first().transform).toList().map { it.r() })
    }

    @Test
    fun objectsFlushWithTheBedEdgeAreInsideAndTenthsOfAMillimetreOutsideAreNot() {
        val bed = de.crysxd.pocketknife.canvas.Bed(width = 100.0, depth = 100.0, height = 100.0)
        fun square(x0: Double, x1: Double) = listOf(x0 to 10.0, x1 to 10.0, x1 to 30.0, x0 to 30.0)
        assertTrue(bed.contains(square(-0.005, 20.0), 10.0))
        assertTrue(bed.contains(square(80.0, 100.009), 10.0))
        assertFalse(bed.contains(square(80.0, 100.02), 10.0))
    }

    @Test
    fun arrangeGetsAPolygonBedPulledInSoTheEnginesCircleStaysInsideTheEdges() {
        val centre = 128.0
        val circle = (0 until 64).map { (centre + 100 * kotlin.math.cos(it * 2 * kotlin.math.PI / 64)) to (centre + 100 * kotlin.math.sin(it * 2 * kotlin.math.PI / 64)) }
        val bed = de.crysxd.pocketknife.canvas.Bed(width = 256.0, depth = 256.0, height = 200.0, polygon = circle)
        val file = stl("hullbox.stl")
        val hull = MeshHull.load(file).let { it }
        val obj = de.crysxd.pocketknife.feature.project.ProjectObject(id = "x", name = "x", meshFile = "x.stl", transform = Transform(position = listOf(centre, centre, 0.0)))
        val recorded = FakePlateArranger()
        kotlinx.coroutines.runBlocking {
            de.crysxd.pocketknife.feature.arrange.PlateArrangement(recorded).arrange(objects = listOf(obj), hullOf = { hull }, movableIds = setOf("x"), bed = bed)
        }
        val sent = recorded.requests.single().bed
        val inner = 100 * kotlin.math.cos(kotlin.math.PI / 64)
        // The average radius of the sent polygon (what the engine's circle gets) is no bigger than the apothem of the real one.
        val average = sent.map { kotlin.math.hypot(it[0] - centre, it[1] - centre) }.average()
        assertTrue(average <= inner - 0.05, "average radius $average must be inside the polygon's edges ($inner)")
    }

    @Test
    fun parkedModelsDoNotLieOnTopOfEachOther() {
        val bed = de.crysxd.pocketknife.canvas.Bed(width = 100.0, depth = 100.0, height = 100.0)
        val hull = MeshHull.load(stl("park.stl"))
        fun obj(id: String) = de.crysxd.pocketknife.feature.project.ProjectObject(id = id, name = id, meshFile = "$id.stl", transform = Transform(position = listOf(50.0, 50.0, 0.0)))
        val arrangement = de.crysxd.pocketknife.feature.arrange.PlateArrangement(arranger)
        val first = arrangement.park(objects = listOf(obj("a"), obj("b")), ids = listOf("a"), hullOf = { hull }, bed = bed)
        val second = arrangement.park(objects = first.map { if (it.id == "b") it else it }, ids = listOf("b"), hullOf = { hull }, bed = bed)
        val a = PlateGeometry.bounds(hull, second.first { it.id == "a" }.transform)
        val b = PlateGeometry.bounds(hull, second.first { it.id == "b" }.transform)
        assertTrue(a.minX >= bed.width, "beside the bed")
        assertTrue(b.minX >= a.maxX, "b parks beside a, not on it")
    }

    // ---- Pro gates (pro spec AC5, AC6, AC9) ----

    @Test
    fun `AC7 Copy has the Pro badge for Free and Trial and not for Pro`() {
        val pro = de.crysxd.pocketknife.feature.pro.TestPro(de.crysxd.pocketknife.feature.pro.ProTier.Free)
        val vm = viewModel(pro = pro.access)
        vm.add(name = "part.stl")
        fun badges() = vm.s.arrange!!.tools.associate { it.tool to it.badge }
        assertEquals(mapOf(ArrangeTool.Copy to "Pro"), badges().filterValues { it != null })
        pro.set(de.crysxd.pocketknife.feature.pro.ProTier.Trial)
        assertEquals("Pro", badges()[ArrangeTool.Copy])
        pro.set(de.crysxd.pocketknife.feature.pro.ProTier.Pro)
        assertTrue(badges().values.all { it == null })
    }

    @Test
    fun `AC7 the Copy tool in Free asks the gate and opens its panel after Pro`() {
        val pro = de.crysxd.pocketknife.feature.pro.TestPro(de.crysxd.pocketknife.feature.pro.ProTier.Free)
        val vm = viewModel(pro = pro.access)
        vm.add(name = "part.stl")
        vm.onToolPicked(ArrangeTool.Copy)
        assertEquals(ArrangePanel.Tools, vm.s.arrange!!.panel)
        assertEquals(de.crysxd.pocketknife.feature.pro.ProFeature.Duplicate, pro.pending?.feature)
        pro.gate.grant()
        assertEquals(ArrangePanel.Copy, vm.s.arrange!!.panel)
    }

    @Test
    fun `AC7 Fill bed sits behind the Copy gate in Free`() {
        val pro = de.crysxd.pocketknife.feature.pro.TestPro(de.crysxd.pocketknife.feature.pro.ProTier.Free)
        val vm = viewModel(pro = pro.access)
        vm.add(name = "part.stl", x = 30f, y = 30f)
        vm.onToolPicked(ArrangeTool.Copy)
        assertNull(vm.s.arrange!!.copyPanel, "nothing opens before the gate")
        pro.gate.grant()
        vm.onFillBed()
        assertTrue(vm.ids.size > 1)
    }

    @Test
    fun `AC6 closing the paywall leaves the tools grid and the other tools are not gated`() {
        val pro = de.crysxd.pocketknife.feature.pro.TestPro(de.crysxd.pocketknife.feature.pro.ProTier.Free)
        val vm = viewModel(pro = pro.access)
        vm.add(name = "part.stl")
        vm.onToolPicked(ArrangeTool.Copy)
        pro.gate.cancel()
        assertEquals(ArrangePanel.Tools, vm.s.arrange!!.panel)
        vm.onToolPicked(ArrangeTool.Move)
        assertEquals(ArrangePanel.Move, vm.s.arrange!!.panel)
        assertNull(pro.pending)
    }

    @Test
    fun `AC7 trial and Pro open the Copy panel at once`() {
        for (tier in listOf(de.crysxd.pocketknife.feature.pro.ProTier.Trial, de.crysxd.pocketknife.feature.pro.ProTier.Pro)) {
            val pro = de.crysxd.pocketknife.feature.pro.TestPro(tier)
            val vm = viewModel(pro = pro.access)
            vm.add(name = "part.stl")
            vm.onToolPicked(ArrangeTool.Copy)
            assertEquals(ArrangePanel.Copy, vm.s.arrange!!.panel, "$tier")
        }
    }

    // ---- Fill bed, Clone, Copy ----

    private fun storedProject(): de.crysxd.pocketknife.feature.project.ProjectFile {
        dispatcher.scheduler.advanceTimeBy(1_000)
        dispatcher.scheduler.runCurrent()
        return repository.load(repository.list().single().id)!!
    }

    /** Lets the debounced room check (instances.md AC5) run. */
    private fun settleRoom() {
        dispatcher.scheduler.advanceTimeBy(400)
        dispatcher.scheduler.runCurrent()
    }

    private fun EditorViewModel.tool(tool: ArrangeTool) = s.arrange!!.tools.first { it.tool == tool }

    /** Copy tile with "Link copies" on, then Fill bed. */
    private fun EditorViewModel.fill() {
        onToolPicked(ArrangeTool.Copy)
        onLinkCopiesChanged(true)
        onFillBed()
    }

    /** Copy tile with "Link copies" on, then Add ([count] clones). */
    private fun EditorViewModel.clone(count: Int = 1) {
        onToolPicked(ArrangeTool.Copy)
        onLinkCopiesChanged(true)
        repeat(count - 1) { onCopiesStep(1) }
        onAddCopies()
    }

    @Test
    fun `AC1 tools grid rows are Move Rotate Scale Lay on face then Paint Copy Cut Delete painting AC1`() {
        val vm = viewModel()
        vm.add()
        assertEquals(
            listOf(
                listOf(ArrangeTool.Move, ArrangeTool.Rotate, ArrangeTool.Scale, ArrangeTool.LayOnFace),
                listOf(ArrangeTool.Paint, ArrangeTool.Copy, ArrangeTool.Cut, ArrangeTool.Delete),
            ),
            vm.s.arrange!!.toolRows.map { row -> row.map { it.tool } },
        )
    }

    @Test
    fun `AC2 Copy with Link copies on asks how many and adds clones in free space`() {
        val vm = viewModel()
        vm.add(name = "part.stl")
        val source = vm.ids.single()
        vm.onToolPicked(ArrangeTool.Copy)
        assertEquals(ArrangePanel.Copy, vm.s.arrange!!.panel)
        assertEquals("Copy", vm.s.arrange!!.panelTitle)
        val panel = vm.s.arrange!!.copyPanel!!
        assertTrue(panel.linked, "Link copies is on by default")
        assertEquals("Link copies", panel.linkLabel)
        assertEquals("Clones share settings and filament with the original", panel.linkSub)
        assertEquals("Add 1 clone", panel.addLabel)
        vm.onCopiesStep(1)
        assertEquals("Add 2 clones", vm.s.arrange!!.copyPanel!!.addLabel)
        vm.onCopiesStep(-1)
        vm.onAddCopies()
        assertEquals(ArrangePanel.Tools, vm.s.arrange!!.panel)
        assertEquals(2, vm.ids.size)
        val clone = vm.ids.last()
        assertEquals(clone, vm.selectedId())
        assertEquals("1 clone added", vm.s.toast?.message)
        assertEquals("Undo", vm.s.toast?.actionLabel)
        assertFalse(vm.s.canvas.objects.any { it.error })
        assertEquals(1, vm.s.canvas.objects.map { it.meshPath }.distinct().size, "clones share the mesh")
        val stored = storedProject().objects
        assertEquals(1, stored.map { it.cloneGroup }.distinct().size)
        assertNotNull(stored.first().cloneGroup)
        assertEquals(stored.first { it.id == source }.transform.rotation, stored.first { it.id == clone }.transform.rotation)
    }

    @Test
    fun `AC2 Link copies off switches the panel to copies and is kept while the editor is open`() {
        val vm = viewModel()
        vm.add(name = "part.stl")
        vm.onToolPicked(ArrangeTool.Copy)
        vm.onLinkCopiesChanged(false)
        val panel = vm.s.arrange!!.copyPanel!!
        assertFalse(panel.linked)
        assertEquals("Each copy is its own model with its own settings", panel.linkSub)
        assertEquals("Add 1 copy", panel.addLabel)
        vm.onEmptyCanvasTapped()
        assertNull(vm.s.arrange)
        vm.onObjectTapped(vm.ids.single())
        vm.onToolPicked(ArrangeTool.Copy)
        assertFalse(vm.s.arrange!!.copyPanel!!.linked, "the choice survives closing the sheet")
        vm.onLinkCopiesChanged(true)
        assertEquals("Add 1 clone", vm.s.arrange!!.copyPanel!!.addLabel)
    }

    @Test
    fun `AC3 Fill bed adds clones until the bed is full and keeps the selection`() {
        val vm = viewModel()
        vm.add(name = "part.stl", x = 40f, y = 40f)
        val source = vm.ids.single()
        vm.fill()
        val added = vm.ids.size - 1
        assertTrue(added > 3, "a 40 mm part fits many times, got $added")
        assertEquals("$added clones added · bed full", vm.s.toast?.message)
        assertEquals(source, vm.selectedId())
        assertEquals(ArrangePanel.Tools, vm.s.arrange!!.panel)
        assertFalse(vm.s.canvas.objects.any { it.error }, "every clone is on the bed")
        assertEquals(1, storedProject().objects.map { it.cloneGroup }.distinct().size)
        vm.clone()
        assertEquals(added + 2, vm.ids.size, "Add still adds it")
        assertEquals("1 clone added · 1 off the bed", vm.s.toast?.message)
    }

    @Test
    fun `AC3 Fill bed shows the count it will add and makes copies with Link copies off`() {
        val vm = viewModel()
        vm.add(name = "part.stl", x = 40f, y = 40f)
        vm.onToolPicked(ArrangeTool.Copy)
        assertEquals("Fill bed", vm.s.arrange!!.copyPanel!!.fillLabel, "count not worked out yet")
        assertEquals("Calculating copies…", vm.s.arrange!!.copyPanel!!.hint)
        assertTrue(vm.s.arrange!!.copyPanel!!.hintBusy)
        assertFalse(vm.s.arrange!!.copyPanel!!.hintError)
        vm.onLinkCopiesChanged(false)
        settleRoom()
        val label = vm.s.arrange!!.copyPanel!!.fillLabel
        val fit = label.substringAfter("Fill bed · ").toInt()
        assertFalse(vm.s.arrange!!.copyPanel!!.hintBusy)
        vm.onFillBed()
        assertEquals(fit + 1, vm.ids.size, "the label matches what Fill bed adds")
        assertEquals("$fit copies added · bed full", vm.s.toast?.message)
        assertTrue(storedProject().objects.all { it.cloneGroup == null }, "copies are independent")
        vm.onObjectsClicked()
        assertEquals("part (2)", vm.s.objects!!.rows[1].name)
        vm.onObjectsDismissed()
        vm.onToolPicked(ArrangeTool.Copy)
        settleRoom()
        assertEquals("Bed is full", vm.s.arrange!!.copyPanel!!.fillLabel)
        assertFalse(vm.s.arrange!!.copyPanel!!.fillEnabled)
    }

    @Test
    fun `AC3 Fill bed shows a spinner on its button while it runs`() {
        val (vm, gated) = gatedViewModel()
        vm.add(name = "a.stl", x = 40f, y = 40f)
        vm.onToolPicked(ArrangeTool.Copy)
        assertFalse(vm.s.arrange!!.copyPanel!!.fillBusy)
        gated.gate = CompletableDeferred()
        vm.onFillBed()
        val panel = vm.s.arrange!!.copyPanel!!
        assertTrue(panel.fillBusy)
        assertEquals("Filling…", panel.fillLabel)
        assertFalse(panel.fillEnabled, "a second tap does nothing")
        assertFalse(panel.addEnabled)
        gated.gate.complete(Unit)
        assertTrue(vm.ids.size > 1)
        assertEquals(ArrangePanel.Tools, vm.s.arrange!!.panel)
        vm.onToolPicked(ArrangeTool.Copy)
        assertFalse(vm.s.arrange!!.copyPanel!!.fillBusy)
    }

    @Test
    fun `new copies and added models spawn in on the canvas`() {
        val vm = viewModel()
        vm.add(name = "part.stl", x = 30f, y = 30f)
        val source = vm.ids.single()
        assertEquals(listOf(source), vm.s.canvas.spawnAnimation?.objectIds, "the imported model spawns in")
        vm.clone(count = 3)
        val spawn = assertNotNull(vm.s.canvas.spawnAnimation)
        assertEquals(vm.ids.filter { it != source }, spawn.objectIds, "only the new ones, in plate order")
        vm.fill()
        val next = assertNotNull(vm.s.canvas.spawnAnimation)
        assertEquals(spawn.id + 1, next.id)
        assertEquals(vm.ids.size - 4, next.objectIds.size)
        val before = vm.ids.toSet()
        vm.add(name = "other.stl")
        val imported = assertNotNull(vm.s.canvas.spawnAnimation)
        assertEquals(next.id + 1, imported.id)
        assertEquals(vm.ids.filter { it !in before }, imported.objectIds, "an added model spawns in too")
    }

    @Test
    fun `AC3 Fill bed leaves the other models where they are`() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        val a = vm.ids.single()
        vm.onObjectDragged(a, 120.0, 120.0)
        vm.add(name = "b.stl", x = 30f, y = 30f)
        vm.fill()
        assertEquals(120.0 to 120.0, vm.centre(a))
    }

    @Test
    fun `AC4 Copy panel shows how many more fit`() {
        val vm = viewModel()
        vm.add(name = "big.stl", x = 100f, y = 100f)
        vm.onToolPicked(ArrangeTool.Copy)
        vm.onLinkCopiesChanged(false)
        settleRoom()
        val copy = vm.s.arrange!!.copyPanel!!
        val fit = copy.hint.substringBefore(' ').toInt()
        assertEquals("$fit more fit on the bed", copy.hint)
        repeat(fit) { vm.onCopiesStep(1) }
        assertEquals("Only $fit fit on the bed", vm.s.arrange!!.copyPanel!!.hint)
        assertTrue(vm.s.arrange!!.copyPanel!!.hintError)
        assertEquals("Add ${fit + 1} copies", vm.s.arrange!!.copyPanel!!.addLabel, "the button follows the stepper")
    }

    @Test
    fun `AC5 no room shows a note and Copy stays available`() {
        val vm = viewModel()
        vm.add(name = "part.stl", x = 60f, y = 60f)
        vm.fill()
        settleRoom()
        val arrange = vm.s.arrange!!
        assertEquals("No room on the bed. Move, scale or delete a model to make space.", arrange.toolNote?.text)
        assertFalse(arrange.toolNote!!.error)
        assertTrue(vm.tool(ArrangeTool.Copy).enabled, "the user can still add copies")
        assertTrue(vm.tool(ArrangeTool.Delete).enabled)
        vm.onDeleteSelected()
        vm.onMenuPicked(vm.ids.first())
        settleRoom()
        assertNull(vm.s.arrange!!.toolNote, "room again after a delete")
        assertTrue(vm.tool(ArrangeTool.Copy).enabled)
    }

    @Test
    fun `AC5 picking another clone keeps the no room note without waiting for a new check`() {
        val vm = viewModel()
        vm.add(name = "part.stl", x = 60f, y = 60f)
        vm.fill()
        settleRoom()
        assertNotNull(vm.s.arrange!!.toolNote)
        vm.onMenuPicked(vm.ids[2])
        assertNotNull(vm.s.arrange!!.toolNote, "same shape: the answer still holds")
        assertTrue(vm.tool(ArrangeTool.Copy).enabled)
    }

    @Test
    fun `AC6 a model too big for the bed disables the tools with the reason`() {
        val vm = viewModel()
        vm.add(name = "helmet.stl", x = 900f, y = 20f)
        val note = assertNotNull(vm.s.arrange!!.toolNote)
        assertTrue(note.error)
        assertTrue(note.text.startsWith("helmet is 900 mm wide and the "), note.text)
        assertTrue(note.text.endsWith("so it does not fit even once. Scale it down first."), note.text)
        assertFalse(vm.tool(ArrangeTool.Copy).enabled)
    }

    @Test
    fun `AC8 AC9 a clone shows Clone k of n and Shared by n and the group in the Objects card`() {
        val vm = viewModel()
        vm.add(name = "other.stl")
        vm.add(name = "part.stl")
        vm.clone(count = 2)
        val arrange = vm.s.arrange!!
        assertEquals("Clone 3 of 3", arrange.countLabel)
        assertTrue(arrange.countAccent)
        assertEquals("Plate defaults · Shared by 3 clones", arrange.settingsSummary)
        vm.onObjectsClicked()
        val rows = vm.s.objects!!.rows
        assertEquals(listOf("other", "part", "Clone 1", "Clone 2", "Clone 3"), rows.map { it.name })
        assertEquals("×3", rows[1].countLabel)
        assertEquals(listOf(0, 0, 1, 1, 1), rows.map { it.level })
        assertEquals(listOf(false, false, false, false, true), rows.map { it.selected })
        assertEquals(listOf(false, false, true, true, true), rows.map { it.clone })
        vm.onObjectsDismissed()
        vm.onWindowSizeChanged(widthDp = 1000, heightDp = 700)
        val sidebar = vm.s.sidebar!!.objects!!.rows
        assertEquals(listOf("other", "part", "Clone 1", "Clone 2", "Clone 3"), sidebar.map { it.name })
        assertEquals("×3", sidebar[1].countLabel)
        vm.onMenuPicked(vm.ids[0])
        assertEquals(listOf("other", "part"), vm.s.sidebar!!.objects!!.rows.map { it.name }, "other groups stay collapsed")
        assertNull(vm.s.arrange!!.cloneMenu)
    }

    @Test
    fun `AC10 AC11 Make independent keeps the spot and gets a new name`() {
        val vm = viewModel()
        vm.add(name = "part.stl")
        vm.clone()
        vm.clone()
        val second = vm.ids[1]
        vm.onMenuPicked(second)
        val menu = assertNotNull(vm.s.arrange!!.cloneMenu)
        assertEquals("part · clone 2 of 3", menu.header)
        assertEquals("Delete all 3 clones", menu.deleteAllLabel)
        val before = vm.centre(second)
        vm.onMakeIndependent()
        assertEquals("Clone 2 is now part (2)", vm.s.toast?.message)
        assertEquals("part (2)", vm.s.arrange!!.title)
        assertNull(vm.s.arrange!!.cloneMenu)
        assertEquals(before, vm.centre(second))
        val stored = storedProject().objects
        assertNull(stored.first { it.id == second }.cloneGroup)
        assertEquals(2, stored.count { it.cloneGroup != null && it.cloneGroup == stored.first().cloneGroup })
        vm.onToastActionClicked()
        assertEquals("Clone 2 of 3", vm.s.arrange!!.countLabel, "undo puts it back into the group")
    }

    @Test
    fun `AC12 AC13 delete one clone or all of them and a group of one is a normal model`() {
        val vm = viewModel()
        vm.add(name = "other.stl")
        vm.add(name = "part.stl")
        vm.clone()
        vm.clone()
        vm.onDeleteThisClone()
        assertEquals("Clone 3 deleted", vm.s.toast?.message)
        vm.onMenuPicked(vm.ids[1])
        assertEquals("Clone 1 of 2", vm.s.arrange!!.countLabel)
        vm.onDeleteSelected()
        vm.onMenuPicked(vm.ids[1])
        assertEquals("2 parts", vm.s.arrange!!.countLabel, "AC13")
        assertNull(vm.s.arrange!!.cloneMenu)
        vm.clone()
        vm.clone()
        assertEquals(4, vm.ids.size)
        vm.onDeleteAllClones()
        assertEquals("3 clones deleted", vm.s.toast?.message)
        assertEquals(1, vm.ids.size)
        assertNull(vm.s.arrange)
        vm.onUndo()
        assertEquals(4, vm.ids.size, "AC16: one undo step brings all back")
    }

    @Test
    fun `deleting asks the canvas to animate the deleted models away`() {
        val vm = viewModel()
        vm.add(name = "part.stl")
        vm.clone()
        vm.clone()
        val deleted = vm.ids.last()
        vm.onDeleteSelected()
        val first = vm.s.canvas.removeAnimation!!
        assertEquals(listOf(deleted), first.objectIds)
        vm.onMenuPicked(vm.ids[0])
        val all = vm.ids.toSet()
        vm.onDeleteAllClones()
        val second = vm.s.canvas.removeAnimation!!
        assertEquals(all, second.objectIds.toSet())
        assertTrue(second.id > first.id, "a new id plays it again")
    }

    @Test
    fun `AC14 moving one clone moves only that clone`() {
        val vm = viewModel()
        vm.add(name = "part.stl")
        val source = vm.ids.single()
        vm.clone()
        val clone = vm.ids.last()
        val before = vm.centre(source)
        vm.onObjectDragged(clone, 150.0, 150.0)
        assertEquals(before, vm.centre(source))
        assertEquals(150.0 to 150.0, vm.centre(clone))
    }

    @Test
    fun `AC12 Delete other clones keeps the selected clone as a model of its own`() {
        val vm = viewModel()
        vm.add(name = "part.stl", x = 30f, y = 30f)
        vm.clone(count = 3)
        val keep = vm.ids[2]
        vm.onMenuPicked(keep)
        assertEquals("Delete other 3 clones", vm.s.arrange!!.cloneMenu!!.deleteOthersLabel)
        vm.onDeleteOtherClones()
        assertEquals(listOf(keep), vm.ids)
        assertEquals(keep, vm.selectedId())
        assertNull(vm.s.arrange!!.cloneMenu, "a group of one is a normal model")
        assertEquals("3 clones deleted", vm.s.toast?.message)
        vm.onToastActionClicked()
        assertEquals(4, vm.ids.size)
    }

    @Test
    fun `AC16 undo after Fill bed removes every clone it added in one step`() {
        val vm = viewModel()
        vm.add(name = "part.stl", x = 40f, y = 40f)
        vm.fill()
        assertTrue(vm.ids.size > 2)
        vm.onToastActionClicked()
        assertEquals(1, vm.ids.size)
    }

    @Test
    fun `AC17 AC18 clones are stored with their group and sliced as one object with instances`() {
        val vm = viewModel()
        vm.add(name = "other.stl")
        vm.add(name = "part.stl")
        vm.clone()
        vm.clone()
        val project = storedProject()
        assertEquals(1, project.objects.filter { it.cloneGroup != null }.map { it.meshFile }.distinct().size)
        vm.onArrangeDone()
        vm.onSliceClicked()
        val plate = assertNotNull(engine.requests.last().plate)
        assertEquals(listOf("other", "part"), plate.objects.map { it.name })
        assertEquals(listOf(1, 3), plate.objects.map { it.instances.size })
        val reopened = viewModel(projectId = project.id)
        assertEquals(4, reopened.ids.size)
    }
}
