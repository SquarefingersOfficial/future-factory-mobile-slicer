package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.canvas.CanvasEvent
import de.crysxd.pocketknife.canvas.PlateScript
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.feature.paint.PaintMode
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.arrange.ArrangeTool
import de.crysxd.pocketknife.feature.arrange.FakePlateArranger
import de.crysxd.pocketknife.feature.paint.FakePaintBridge
import de.crysxd.pocketknife.feature.paint.PaintBrush
import de.crysxd.pocketknife.feature.paint.PaintTool
import de.crysxd.pocketknife.feature.pro.ProFeature
import de.crysxd.pocketknife.feature.pro.ProTier
import de.crysxd.pocketknife.feature.pro.TestPro
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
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

/** Keyboard shortcuts, Copy and the right-click menu (mac spec AC14, AC18 to AC25). */
@OptIn(ExperimentalCoroutinesApi::class)
class EditorCommandsTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { 1L })
    private val viewModels = mutableListOf<EditorViewModel>()
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)
    private var overlay = false

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        viewModels.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun viewModel(pro: TestPro? = null) = EditorViewModel(
        threeMf = FakeThreeMf(),
        projectId = null,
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
        paintBridge = FakePaintBridge(),
        pro = pro?.access,
        appOverlayShowing = { overlay },
    ).also { viewModels += it }

    private val EditorViewModel.s get() = state.value

    private val EditorViewModel.ids get() = s.canvas.objects.map { it.id }

    private fun EditorViewModel.add(name: String = "a.stl") {
        val path = "$dir/$name"
        TestFiles.write(path, TestFiles.boxStl(x = 20f, y = 20f, z = 20f))
        onFilePicked(source = path, fileName = name)
    }

    private fun EditorViewModel.stored(): de.crysxd.pocketknife.feature.project.ProjectFile {
        dispatcher.scheduler.advanceTimeBy(1_000)
        dispatcher.scheduler.runCurrent()
        return repository.load(repository.list().single().id)!!
    }

    private fun EditorViewModel.enabled(action: EditorAction) = s.shortcuts.first { it.action == action }.enabled

    private fun EditorViewModel.rows() = s.contextMenu!!.sections.map { section -> section.items.map { it.label } }

    private fun EditorViewModel.row(id: String) = s.contextMenu!!.sections.flatMap { it.items }.first { it.id == id }

    private fun EditorViewModel.rightClick(objectId: String? = null) = onContextMenuRequested(x = 100.0, y = 80.0, objectId = objectId)

    private fun EditorViewModel.paintStroke() {
        repeat(3) { triangle ->
            onCanvasEvent(
                CanvasEvent.PaintStep(
                    seq = triangle + 1, mode = PaintMode.Supports, state = 1, radiusMm = 2.0, first = triangle == 0, fill = false, angleDeg = 0,
                    origin = listOf(0.0, 0.0, 0.0), dir = listOf(triangle.toDouble(), 0.0, 0.0), camera = listOf(0.0, 0.0, 0.0),
                ),
            )
        }
        onCanvasEvent(CanvasEvent.PaintStrokeEnd)
    }

    // AC14
    @Test
    fun `AC14 the shortcuts are the keys of the table`() {
        val vm = viewModel()
        val keys = vm.s.shortcuts.associate { it.action to (it.shortcut.key to it.shortcut.command) }
        assertEquals(EditorAction.entries.toSet(), keys.keys)
        val command = mapOf(
            EditorAction.Copy to ShortcutKey.C, EditorAction.Cut to ShortcutKey.X, EditorAction.Paste to ShortcutKey.V,
            EditorAction.Duplicate to ShortcutKey.D, EditorAction.Undo to ShortcutKey.Z, EditorAction.Slice to ShortcutKey.R,
            EditorAction.AddModel to ShortcutKey.O,
        )
        command.forEach { (action, key) -> assertEquals(key to true, keys[action], action.name) }
        val plain = mapOf(
            EditorAction.Delete to ShortcutKey.Delete, EditorAction.BrushSmaller to ShortcutKey.BracketLeft,
            EditorAction.BrushLarger to ShortcutKey.BracketRight, EditorAction.Escape to ShortcutKey.Escape, EditorAction.Done to ShortcutKey.Return,
        )
        plain.forEach { (action, key) -> assertEquals(key to false, keys[action], action.name) }
    }

    // AC14
    @Test
    fun `AC14 a shortcut works while its button is enabled and does the same`() {
        val vm = viewModel()
        assertTrue(vm.enabled(EditorAction.AddModel))
        listOf(EditorAction.Delete, EditorAction.Cut, EditorAction.Slice, EditorAction.Paste, EditorAction.Done, EditorAction.Undo)
            .forEach { assertFalse(vm.enabled(it), "$it on an empty plate") }
        vm.add()
        assertTrue(vm.enabled(EditorAction.Delete))
        assertEquals(vm.s.sliceButton!!.enabled, vm.enabled(EditorAction.Slice))
        vm.onShortcut(EditorAction.Delete)
        assertTrue(vm.ids.isEmpty())
        vm.onShortcut(EditorAction.Undo)
        assertEquals(1, vm.ids.size)
        vm.onShortcut(EditorAction.Cut)
        assertTrue(vm.ids.isEmpty())
        vm.onShortcut(EditorAction.Paste)
        assertEquals(1, vm.ids.size)
        vm.onShortcut(EditorAction.Slice)
        assertNotNull(vm.s.preview)
        assertFalse(vm.enabled(EditorAction.Delete), "no editing in the preview")
        vm.onShortcut(EditorAction.Escape)
        assertNull(vm.s.preview)
        vm.onShortcut(EditorAction.AddModel)
        assertNotNull(vm.s.addSheet ?: vm.s.addSourceSheet ?: vm.s.filePicker.takeIf { it })
    }

    // AC14
    @Test
    fun `AC14 brush keys and Return and Esc act in the paint workspace`() {
        val vm = viewModel()
        vm.add()
        vm.onToolPicked(ArrangeTool.Paint)
        val size = vm.s.paint!!.sizeMm
        vm.onShortcut(EditorAction.BrushLarger)
        assertEquals(size + 1, vm.s.paint!!.sizeMm)
        vm.onShortcut(EditorAction.BrushSmaller)
        assertEquals(size, vm.s.paint!!.sizeMm)
        assertFalse(vm.enabled(EditorAction.Delete))
        assertFalse(vm.enabled(EditorAction.Undo), "no stroke yet")
        vm.paintStroke()
        vm.onShortcut(EditorAction.Undo)
        assertFalse(vm.s.paint!!.undoEnabled)
        vm.paintStroke()
        vm.onShortcut(EditorAction.Done)
        assertNull(vm.s.paint)
        assertNotNull(vm.stored().objects.single().supportPaint)

        vm.onPaintOpened()
        vm.onShortcut(EditorAction.Escape)
        assertNull(vm.s.paint, "Esc is Cancel")
    }

    // AC14
    @Test
    fun `AC14 nothing acts behind a sheet a dialog a menu or a screen of the app`() {
        val vm = viewModel()
        vm.add()
        vm.onModelSettingsOpened()
        assertTrue(vm.s.shortcuts.none { it.enabled })
        vm.onShortcut(EditorAction.Delete)
        assertEquals(1, vm.ids.size)
        vm.s.modelSettings!!.onSave()

        vm.rightClick()
        assertTrue(vm.s.shortcuts.none { it.enabled })
        vm.onContextMenuDismissed()

        overlay = true
        assertFalse(vm.onShortcut(EditorAction.Delete), "not taken: the key goes to what lies over the editor")
        vm.rightClick()
        assertNull(vm.s.contextMenu)
        assertEquals(1, vm.ids.size)
        overlay = false
        vm.onShortcut(EditorAction.Delete)
        assertTrue(vm.ids.isEmpty())
    }

    // AC18
    @Test
    fun `AC18 Copy leaves the plate alone and each Paste adds an independent copy with settings and paint in one undo step`() {
        val vm = viewModel()
        vm.add()
        val original = vm.ids.single()
        vm.onToolPicked(ArrangeTool.Paint)
        vm.paintStroke()
        vm.onPaintDone()
        vm.onModelSettingsOpened()
        vm.s.modelSettings!!.onTextChanged(rowId = "wall_loops", text = "5")
        vm.s.modelSettings!!.onSave()

        vm.onShortcut(EditorAction.Copy)
        assertEquals(listOf(original), vm.ids)
        vm.onShortcut(EditorAction.Paste)
        assertEquals(2, vm.ids.size)
        vm.onShortcut(EditorAction.Paste)
        assertEquals(3, vm.ids.size)

        val objects = vm.stored().objects
        val source = objects.first { it.id == original }
        assertEquals(3, objects.map { it.id }.toSet().size)
        assertEquals(3, objects.map { it.transform.position.take(2) }.toSet().size, "into free space")
        objects.forEach {
            assertNull(it.cloneGroup)
            assertEquals("5", it.overrides["wall_loops"])
            assertEquals(source.supportPaint, it.supportPaint)
            assertNotNull(it.supportPaint)
        }
        vm.onShortcut(EditorAction.Undo)
        assertEquals(2, vm.ids.size)
    }

    // AC18
    @Test
    fun `AC18 Paste adds what was copied also after the object was changed or deleted and Cut and Copy take turns`() {
        val vm = viewModel()
        vm.add("a.stl")
        vm.add("b.stl")
        val (a, b) = vm.ids
        vm.onObjectRowTapped(objectId = a)
        vm.onCopySelected()
        vm.onDeleteSelected()
        vm.onPasteRequested()
        assertEquals(listOf("b", "a (2)"), vm.stored().objects.map { it.name })

        // Cut came last: Paste puts the cut model back.
        vm.onObjectRowTapped(objectId = b)
        vm.onCutSelected()
        vm.onPasteRequested()
        assertTrue(vm.ids.contains(b))
        // Copy came last: the cut clipboard stays as it is.
        vm.onObjectRowTapped(objectId = b)
        vm.onCutSelected()
        vm.onObjectRowTapped(objectId = vm.ids.single())
        vm.onCopySelected()
        vm.onPasteRequested()
        assertFalse(vm.ids.contains(b))
        assertEquals(listOf("b"), vm.stored().clipboard.map { it.name })
    }

    // AC19
    @Test
    fun `AC19 the canvas reports a right click and the menu opens at that point until it is dismissed`() {
        assertEquals(CanvasEvent.MenuRequested(x = 12.5, y = 40.0, objectId = "o1"), PlateScript.parseEvent("menu|{\"x\":12.5,\"y\":40,\"id\":\"o1\"}"))
        assertEquals(CanvasEvent.MenuRequested(x = 1.0, y = 2.0), PlateScript.parseEvent("menu|{\"x\":1,\"y\":2}"))
        val vm = viewModel()
        assertNull(vm.s.contextMenu)
        vm.onCanvasEvent(CanvasEvent.MenuRequested(x = 12.5, y = 40.0))
        val first = assertNotNull(vm.s.contextMenu)
        assertEquals(12.5 to 40.0, first.x to first.y)
        vm.rightClick()
        assertTrue(vm.s.contextMenu!!.id != first.id, "a new menu")
        vm.onContextMenuDismissed()
        assertNull(vm.s.contextMenu)
    }

    // AC20
    @Test
    fun `AC20 a right click on an object selects it and offers the object actions`() {
        val vm = viewModel()
        vm.add("a.stl")
        vm.add("b.stl")
        val (a, _) = vm.ids
        vm.onArrangeDone()
        vm.rightClick(a)
        assertNull(vm.s.arrange, "marked only")
        assertEquals(listOf(a), vm.marked)
        assertEquals(listOf(listOf("Select all"), listOf("Copy", "Cut", "Paste", "Duplicate"), listOf("Center", "Lay on face", "Paint", "Settings"), listOf("Delete", "Delete all")), vm.rows())
        assertTrue(vm.row("delete").destructive)
        assertEquals(KeyShortcut(ShortcutKey.C, command = true), vm.row("copy").shortcut)
        assertNull(vm.row("paint").shortcut)
        vm.onContextMenuItemPicked("delete")
        assertNull(vm.s.contextMenu)
        assertEquals(1, vm.ids.size)

        vm.rightClick(vm.ids.single())
        vm.onContextMenuItemPicked("duplicate")
        assertEquals(2, vm.ids.size)
        vm.rightClick(vm.ids.first())
        vm.onContextMenuItemPicked("settings")
        assertNotNull(vm.s.modelSettings)
        vm.s.modelSettings!!.onSave()
        vm.rightClick(vm.ids.first())
        vm.onContextMenuItemPicked("layOnFace")
        assertNotNull(vm.s.layOnFace)
    }

    // AC20: the menu action arrives after the menu closed (iOS order).
    @Test
    fun `AC20 a row picked after the dismissal still runs`() {
        val vm = viewModel()
        vm.add()
        vm.rightClick(vm.ids.single())
        vm.onContextMenuDismissed()
        vm.onContextMenuItemPicked("cut")
        assertTrue(vm.ids.isEmpty())
    }

    // AC21
    @Test
    fun `AC21 the empty bed offers Paste Add model Arrange all and Reset view and keeps the selection`() {
        val vm = viewModel()
        vm.add("a.stl")
        vm.add("b.stl")
        val title = vm.s.arrange!!.title
        vm.rightClick()
        assertEquals(listOf(listOf("Select all"), listOf("Paste", "Add model", "Arrange all"), listOf("Reset view"), listOf("Delete all")), vm.rows())
        assertEquals(title, vm.s.arrange!!.title)
        assertFalse(vm.row("paste").enabled)
        assertTrue(vm.row("addModel").enabled)
        assertEquals(vm.s.arrangeAll.visible && vm.s.arrangeAll.enabled, vm.row("arrangeAll").enabled)
        val before = vm.s.canvas.resetViewRequest
        vm.onContextMenuItemPicked("resetView")
        assertEquals(before + 1, vm.s.canvas.resetViewRequest)
    }

    // AC22
    @Test
    fun `AC22 the paint menu has the paint choices with a check mark Brush and Fill Undo and Reset view`() {
        val vm = viewModel()
        vm.add()
        vm.onToolPicked(ArrangeTool.Paint)
        vm.rightClick()
        assertEquals(listOf(listOf("Add support", "Block support", "Erase", "Brush", "Fill"), listOf("Undo last stroke", "Reset view")), vm.rows())
        assertEquals(listOf("Add support", "Brush"), vm.s.contextMenu!!.sections.first().items.filter { it.checked }.map { it.label })
        assertFalse(vm.row("undoStroke").enabled)
        vm.onContextMenuItemPicked("brush:${PaintBrush.BlockSupport.name}")
        vm.rightClick()
        vm.onContextMenuItemPicked("tool:${PaintTool.Fill.name}")
        assertTrue(vm.s.paint!!.fillSelected)
        vm.rightClick()
        assertEquals(listOf("Block support", "Fill"), vm.s.contextMenu!!.sections.first().items.filter { it.checked }.map { it.label })
        assertFalse(vm.s.paint!!.undoEnabled, "the click itself never paints")
    }

    // AC23
    @Test
    fun `AC23 preview offers Reset view and Back to editing and lay on face only Reset view`() {
        val vm = viewModel()
        vm.add()
        vm.onLayOnFaceOpened()
        vm.rightClick()
        assertEquals(listOf(listOf("Reset view")), vm.rows())
        vm.onContextMenuDismissed()
        vm.onLayOnFaceCancel()

        vm.onSliceClicked()
        vm.rightClick()
        assertEquals(listOf(listOf("Reset view", "Back to editing")), vm.rows())
        vm.onContextMenuItemPicked("backToEditing")
        assertNull(vm.s.preview)
    }

    // AC24
    @Test
    fun `AC24 rows that cannot be used are shown disabled and do nothing`() {
        val vm = viewModel()
        vm.add()
        vm.rightClick(vm.ids.single())
        assertFalse(vm.row("paste").enabled)
        assertEquals(KeyShortcut(ShortcutKey.V, command = true), vm.row("paste").shortcut)
        vm.onContextMenuItemPicked("paste")
        assertEquals(1, vm.ids.size)
    }

    // AC25
    @Test
    fun `AC25 without Pro the copy shortcuts do nothing and open no paywall`() {
        val pro = TestPro(ProTier.Free)
        val vm = viewModel(pro)
        vm.add()
        assertFalse(vm.enabled(EditorAction.Copy))
        assertFalse(vm.enabled(EditorAction.Duplicate))
        vm.onShortcut(EditorAction.Copy)
        vm.onShortcut(EditorAction.Duplicate)
        assertNull(pro.pending)
        assertEquals(1, vm.ids.size)
        assertFalse(vm.enabled(EditorAction.Paste), "nothing was copied")
        // Cut and Paste are free.
        vm.onShortcut(EditorAction.Cut)
        vm.onShortcut(EditorAction.Paste)
        assertEquals(1, vm.ids.size)
        assertNull(pro.pending)
    }

    // AC25
    @Test
    fun `AC25 without Pro menu Copy and Duplicate are disabled and say Pro`() {
        val pro = TestPro(ProTier.Free)
        val vm = viewModel(pro)
        vm.add()
        listOf("copy" to "Copy (Pro)", "duplicate" to "Duplicate (Pro)").forEach { (id, label) ->
            vm.rightClick(vm.ids.single())
            assertEquals(label, vm.row(id).label)
            assertFalse(vm.row(id).enabled)
            assertNull(vm.row(id).shortcut)
            vm.onContextMenuItemPicked(id)
        }
        assertNull(pro.pending, "no paywall from the menu")
        assertEquals(1, vm.ids.size)
    }

    // AC25
    @Test
    fun `AC25 with Pro Copy and Duplicate work from shortcuts and menu`() {
        val pro = TestPro(ProTier.Pro)
        val vm = viewModel(pro)
        vm.add()
        assertTrue(vm.enabled(EditorAction.Copy))
        vm.onShortcut(EditorAction.Duplicate)
        assertEquals(2, vm.ids.size)
        vm.onShortcut(EditorAction.Copy)
        vm.onShortcut(EditorAction.Paste)
        assertEquals(3, vm.ids.size)
        vm.rightClick(vm.ids.first())
        assertEquals(KeyShortcut(ShortcutKey.D, command = true), vm.row("duplicate").shortcut)
        vm.onContextMenuItemPicked("duplicate")
        assertEquals(4, vm.ids.size)
        assertNull(pro.pending)
    }

    // ---- AC20: a right click only marks ----

    private val EditorViewModel.marked get() = s.canvas.objects.filter { it.selected }.map { it.id }

    private fun settle() {
        dispatcher.scheduler.advanceTimeBy(5_000)
        dispatcher.scheduler.runCurrent()
    }

    /** Two objects and no selection; the camera has settled. */
    private fun twoObjects(pro: TestPro? = null): EditorViewModel {
        val vm = viewModel(pro)
        vm.add("a.stl")
        vm.add("b.stl")
        settle()
        vm.onArrangeDone()
        settle()
        return vm
    }

    @Test
    fun `AC20 right click and dismiss leaves the sheet and camera and insets as they were`() {
        val vm = twoObjects()
        val focus = vm.s.canvas.focusRequest
        val insets = vm.s.canvas.insets
        vm.rightClick(vm.ids.first())
        settle()
        vm.onContextMenuDismissed()
        settle()
        assertNull(vm.s.arrange)
        assertEquals(focus, vm.s.canvas.focusRequest)
        assertEquals(insets, vm.s.canvas.insets)
        assertEquals(listOf(vm.ids.first()), vm.marked)
    }

    @Test
    fun `AC20 Delete after a right click deletes the marked object`() {
        val vm = twoObjects()
        val (a, b) = vm.ids
        vm.rightClick(a)
        vm.onContextMenuDismissed()
        assertTrue(vm.enabled(EditorAction.Delete))
        assertTrue(vm.onShortcut(EditorAction.Delete))
        assertEquals(listOf(b), vm.ids)
    }

    @Test
    fun `AC20 Paint and Settings and Lay on face from the menu open no sheet when closed again`() {
        val vm = twoObjects()
        val a = vm.ids.first()
        vm.rightClick(a)
        vm.onContextMenuItemPicked("paint")
        assertNotNull(vm.s.paint)
        vm.onPaintCancel()
        assertNull(vm.s.arrange)
        vm.rightClick(a)
        vm.onContextMenuItemPicked("layOnFace")
        assertNotNull(vm.s.layOnFace)
        vm.onLayOnFaceCancel()
        assertNull(vm.s.arrange)
        vm.rightClick(a)
        vm.onContextMenuItemPicked("settings")
        vm.s.modelSettings!!.onSave()
        assertNull(vm.s.arrange)
        assertEquals(listOf(a), vm.marked)
    }

    @Test
    fun `AC20 Duplicate and Paste from the menu mark the new object without a sheet`() {
        val vm = twoObjects()
        vm.rightClick(vm.ids.first())
        vm.onContextMenuItemPicked("duplicate")
        settle()
        assertEquals(3, vm.ids.size)
        assertEquals(listOf(vm.ids.last()), vm.marked)
        assertNull(vm.s.arrange)

        vm.onContextMenuItemPicked("copy")
        vm.onEmptyCanvasTapped()
        vm.rightClick()
        vm.onContextMenuItemPicked("paste")
        settle()
        assertEquals(4, vm.ids.size)
        assertNull(vm.s.arrange, "also from the empty bed")
    }

    @Test
    fun `AC20 a left click opens the sheet and a click on the empty bed clears the mark`() {
        val vm = twoObjects()
        val a = vm.ids.first()
        vm.rightClick(a)
        vm.onContextMenuDismissed()
        vm.onObjectTapped(a)
        assertEquals("a", vm.s.arrange!!.title)
        vm.onArrangeDone()
        vm.rightClick(a)
        vm.onContextMenuDismissed()
        vm.onEmptyCanvasTapped()
        assertTrue(vm.marked.isEmpty())
        assertFalse(vm.enabled(EditorAction.Delete))
    }

    @Test
    fun `AC20 a sheet open for the object stays and one for another object closes`() {
        val vm = twoObjects()
        val (a, b) = vm.ids
        vm.onObjectTapped(a)
        vm.rightClick(a)
        assertEquals("a", vm.s.arrange!!.title)
        vm.onContextMenuDismissed()
        vm.rightClick(b)
        assertNull(vm.s.arrange)
        assertEquals(listOf(b), vm.marked)
    }

    @Test
    fun `AC20 dragging a marked object moves it and leaves the camera and sheet alone`() {
        val vm = twoObjects()
        val a = vm.ids.first()
        vm.rightClick(a)
        vm.onContextMenuDismissed()
        assertTrue(vm.s.canvas.dragEnabled)
        val focus = vm.s.canvas.focusRequest
        val before = vm.s.canvas.objects.first { it.id == a }.transform
        vm.onObjectDragged(id = a, x = 40.0, y = 40.0)
        settle()
        assertTrue(before != vm.s.canvas.objects.first { it.id == a }.transform)
        assertEquals(focus, vm.s.canvas.focusRequest)
        assertNull(vm.s.arrange)
    }

    @Test
    fun `AC20 Center centres the object without moving the camera`() {
        val vm = twoObjects()
        val a = vm.ids.first()
        vm.onObjectTapped(a)
        settle()
        vm.onObjectDragged(id = a, x = 30.0, y = 30.0)
        settle()
        vm.onArrangeDone()
        settle()
        val focus = vm.s.canvas.focusRequest
        val before = vm.s.canvas.objects.first { it.id == a }.transform
        vm.rightClick(a)
        vm.onContextMenuItemPicked("center")
        settle()
        assertTrue(before != vm.s.canvas.objects.first { it.id == a }.transform)
        assertEquals(focus, vm.s.canvas.focusRequest)
        assertNull(vm.s.arrange)
    }

    @Test
    fun `AC20 on a phone the Objects bar stays with a marked object`() {
        val vm = twoObjects()
        assertNotNull(vm.s.objectsBar)
        vm.rightClick(vm.ids.first())
        assertNotNull(vm.s.objectsBar)
        assertNotNull(vm.s.sliceButton)
    }

    // ---- AC27: Select all ----

    @Test
    fun `AC27 Select all ticks and marks every object and reads Deselect all then`() {
        val vm = twoObjects()
        vm.onWindowSizeChanged(widthDp = 1000, heightDp = 700)
        vm.onSidebarToggleClicked()
        assertFalse(vm.s.sidebar!!.visible)
        vm.rightClick()
        vm.onContextMenuItemPicked("selectAll")
        assertTrue(vm.s.sidebar!!.visible, "a hidden sidebar is shown")
        assertTrue(vm.s.sidebar!!.objects!!.selecting)
        assertTrue(vm.s.sidebar!!.objects!!.rows.all { it.checked })
        assertEquals(vm.ids, vm.marked)
        assertNull(vm.s.arrange)
        vm.rightClick()
        assertEquals("Deselect all", vm.row("selectAll").label)
        vm.onContextMenuItemPicked("selectAll")
        assertFalse(vm.s.sidebar!!.objects!!.selecting)
        assertTrue(vm.marked.isEmpty())
    }

    @Test
    fun `AC27 ticks made in the list are marked on the canvas`() {
        val vm = twoObjects()
        vm.onObjectSelectModeToggled()
        assertTrue(vm.marked.isEmpty())
        vm.onObjectRowChecked(vm.ids.last())
        assertEquals(listOf(vm.ids.last()), vm.marked)
    }

    @Test
    fun `AC27 Cmd A then Delete or Cmd X acts on all in one undo step and Esc leaves the mode`() {
        val vm = twoObjects()
        vm.onWindowSizeChanged(widthDp = 1000, heightDp = 700)
        val all = vm.ids
        assertTrue(vm.onShortcut(EditorAction.SelectAll))
        assertEquals(all, vm.marked)
        assertTrue(vm.onShortcut(EditorAction.Delete))
        assertTrue(vm.ids.isEmpty())
        assertFalse(vm.enabled(EditorAction.SelectAll), "disabled on an empty plate")
        vm.onShortcut(EditorAction.Undo)
        assertEquals(all.toSet(), vm.ids.toSet())
        vm.onShortcut(EditorAction.SelectAll)
        assertTrue(vm.onShortcut(EditorAction.Cut))
        assertTrue(vm.ids.isEmpty())
        vm.onShortcut(EditorAction.Undo)
        vm.onShortcut(EditorAction.SelectAll)
        assertTrue(vm.onShortcut(EditorAction.Escape))
        assertTrue(vm.marked.isEmpty())
        assertEquals(2, vm.ids.size)
    }

    @Test
    fun `AC27 a right click on an object while ticked offers Cut and Delete and keeps the ticks`() {
        val vm = twoObjects()
        vm.onWindowSizeChanged(widthDp = 1000, heightDp = 700)
        vm.onShortcut(EditorAction.SelectAll)
        val all = vm.ids
        vm.rightClick(all.first())
        assertEquals(listOf(listOf("Deselect all"), listOf("Cut"), listOf("Delete", "Delete all")), vm.rows())
        assertEquals(all, vm.marked)
        vm.onContextMenuItemPicked("delete")
        assertTrue(vm.ids.isEmpty())
    }

    // multi-color AC13
    @Test
    fun `multiColorAC13 Select in the Objects list closes the sheet of the selected object`() {
        val vm = twoObjects()
        vm.onWindowSizeChanged(widthDp = 1000, heightDp = 700)
        vm.onObjectTapped(vm.ids.first())
        assertNotNull(vm.s.arrange)
        vm.onObjectSelectModeToggled()
        assertTrue(vm.s.sidebar!!.objects!!.selecting)
        assertNull(vm.s.arrange)
        assertTrue(vm.marked.isEmpty())
        vm.onObjectRowChecked(vm.ids.last())
        vm.onUndo()
        assertNull(vm.s.arrange, "an undo does not bring it back")
        vm.onObjectSelectModeToggled()
        assertNull(vm.s.arrange)
    }

    // ---- AC28: Delete all ----

    @Test
    fun `AC28 Delete all empties the plate from a model and from the empty bed and Undo brings all back`() {
        val vm = twoObjects()
        vm.onWindowSizeChanged(widthDp = 1000, heightDp = 700)
        val all = vm.ids
        for (target in listOf(all.first(), null)) {
            vm.rightClick(target)
            assertTrue(vm.row("deleteAll").destructive)
            vm.onContextMenuItemPicked("deleteAll")
            assertTrue(vm.ids.isEmpty())
            assertEquals("2 objects deleted", vm.s.toast?.message)
            vm.onToastActionClicked()
            assertEquals(all, vm.ids)
        }
    }

    @Test
    fun `AC28 Delete all also takes what is not ticked and ends the selection mode`() {
        val vm = twoObjects()
        vm.onObjectSelectModeToggled()
        vm.onObjectRowChecked(vm.ids.first())
        vm.onMoreToolPicked(MoreTool.DeleteAll)
        assertTrue(vm.ids.isEmpty())
        assertTrue(vm.marked.isEmpty())
        assertFalse(vm.s.contextMenu != null)
        vm.rightClick()
        assertFalse(vm.row("deleteAll").enabled, "disabled on an empty plate")
        assertTrue(vm.s.projectMenu!!.tools.none { it.enabled })
    }

    @Test
    fun `AC28 Select all in the project menu ticks all and reads Deselect all then`() {
        val vm = twoObjects()
        vm.onWindowSizeChanged(widthDp = 1000, heightDp = 700)
        vm.onMoreToolPicked(MoreTool.SelectAll)
        assertEquals(vm.ids, vm.marked)
        assertEquals("Deselect all", vm.s.projectMenu!!.tools.first { it.tool == MoreTool.SelectAll }.label)
        vm.onMoreToolPicked(MoreTool.SelectAll)
        assertTrue(vm.marked.isEmpty())
    }

    // tablet-layout AC27
    @Test
    fun `tabletLayoutAC27 the project menu is a popover in the split view only`() {
        val vm = twoObjects()
        assertFalse(vm.s.projectMenu!!.popover)
        vm.onWindowSizeChanged(widthDp = 1000, heightDp = 700)
        assertTrue(vm.s.projectMenu!!.popover)
    }

    // tablet-layout AC30
    @Test
    fun `tabletLayoutAC30 Arrange all is a top bar button on tablets and stays in the menu on phones`() {
        val vm = twoObjects()
        assertFalse(vm.s.arrangeAll.inTopBar)
        assertEquals(listOf("Arrange all", "Select all", "Delete all"), vm.s.projectMenu!!.tools.map { it.label })
        for (width in listOf(700, 1000)) {
            vm.onWindowSizeChanged(widthDp = width, heightDp = 1000)
            assertTrue(vm.s.arrangeAll.inTopBar, "$width")
            assertTrue(vm.s.arrangeAll.canArrange, "$width")
            assertEquals(listOf("Select all", "Delete all"), vm.s.projectMenu!!.tools.map { it.label }, "$width")
        }
        vm.onSliceClicked()
        assertFalse(vm.s.arrangeAll.inTopBar, "hidden while slicing")
    }

    @Test
    fun `tabletLayoutAC30 the top bar button stays but is disabled without models`() {
        val vm = twoObjects()
        vm.onWindowSizeChanged(widthDp = 1000, heightDp = 700)
        vm.onShortcut(EditorAction.SelectAll)
        vm.rightClick(vm.ids.first())
        vm.onContextMenuItemPicked("delete")
        assertTrue(vm.ids.isEmpty())
        assertTrue(vm.s.arrangeAll.inTopBar)
        assertFalse(vm.s.arrangeAll.canArrange)
    }
}
