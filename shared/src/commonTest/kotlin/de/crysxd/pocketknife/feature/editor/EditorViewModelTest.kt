package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.canvas.CameraRequest
import de.crysxd.pocketknife.canvas.CameraView
import de.crysxd.pocketknife.canvas.CanvasEvent
import de.crysxd.pocketknife.engine.PlateLayerItem
import de.crysxd.pocketknife.feature.project.LayerItem
import de.crysxd.pocketknife.feature.project.LayerItemType
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.project.SwitchAction
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceFailure
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import de.crysxd.pocketknife.core.BlockingLoaderState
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
import kotlin.time.Duration.Companion.minutes

/** One test (or more) per acceptance criterion of the slice-loop spec. */
@OptIn(ExperimentalCoroutinesApi::class)
class EditorViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private val engine = FakeEngine()
    private var repoClock = 1L
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { repoClock++ })
    private val viewModels = mutableListOf<EditorViewModel>()
    private val background = FakeBackgroundSlicing(notificationsEnabled = true)
    private var clock = 1_000_000L
    private val preferences = de.crysxd.pocketknife.core.InMemoryPreferences()
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)
    private val arranger = de.crysxd.pocketknife.feature.arrange.FakePlateArranger()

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
        importFile: (String, String) -> Unit = Files::copy,
        projectId: String? = null,
        onClose: () -> Unit = {},
        threeMf: de.crysxd.pocketknife.feature.project.ThreeMf = de.crysxd.pocketknife.feature.project.FakeThreeMf(),
        pro: de.crysxd.pocketknife.feature.pro.ProAccess? = null,
        review: de.crysxd.pocketknife.feature.review.ReviewPrompter? = null,
        darkAppearance: kotlinx.coroutines.flow.StateFlow<Boolean> = kotlinx.coroutines.flow.MutableStateFlow(false),
    ) = EditorViewModel(
        darkAppearance = darkAppearance,
        threeMf = threeMf,
        projectId = projectId,
        repository = repository,
        profiles = profiles,
        onClose = onClose,
        engine = engine,
        arranger = arranger,
        importFile = importFile,
        workDir = "$dir/work",
        ioDispatcher = dispatcher,
        revealDuration = Duration.ZERO,
        background = background,
        preferences = preferences,
        now = { clock },
        printSheet = printSheet,
        pro = pro,
        review = review,
    ).also { viewModels += it }

    /** Store build prompter one slice short of eligible (two slices on one day; the next slice is on a new day). */
    private fun reviewPrompter(overlay: () -> Boolean = { false }): de.crysxd.pocketknife.feature.review.ReviewPrompter {
        preferences.reviewSliceCount = 2
        preferences.reviewSliceDays = 1
        preferences.reviewLastSliceDay = "1969-12-31"
        return de.crysxd.pocketknife.feature.review.ReviewPrompter(
            preferences = preferences, appVersion = "1.0.8", clock = { clock }, localDay = { it / 86_400_000L }, overlayShowing = overlay,
        ).also { it.debugBuild = false }
    }

    /** Records what Print opens (the sheet itself is tested in feature/print). */
    private class FakePrintEntry : de.crysxd.pocketknife.feature.print.PrintEntry {
        val jobs = mutableListOf<de.crysxd.pocketknife.feature.print.PrintJob>()
        var stale = 0
        override fun open(job: de.crysxd.pocketknife.feature.print.PrintJob, onSliceAgain: () -> Unit) {
            jobs += job
        }
        override fun onResultStale() {
            stale++
        }
        override fun onEditorClosed() = Unit
    }

    private val printSheet = FakePrintEntry()

    private val EditorViewModel.s get() = state.value

    /** The printer setup chip's printer name. */
    private fun EditorViewModel.printerName() = state.value.navBar!!.chips[0].value

    /** The process preset's name as the setup chip shows it: "0.20mm Standard" is split into value and kicker. */
    private fun EditorViewModel.printName() = state.value.navBar!!.chips[2].let { if (it.value.endsWith("mm")) "${it.value} ${it.kicker}" else it.value }

    /** The project's filament as the filament list marks it (the setup chip only counts the slots). */
    private fun EditorViewModel.filamentName() = filaments.state.value.rows.single { it.selected }.name.substringBefore(" @")

    private fun EditorViewModel.filamentColor() = state.value.navBar!!.chips[1].slotDots.first()

    /** Mesh path of the last object on the canvas (null = empty plate). */
    private val EditorViewModel.modelPath get() = s.canvas.objects.lastOrNull()?.meshPath

    private fun stl(name: String, x: Float = 20f, y: Float = 20f, z: Float = 20f): String {
        val path = "$dir/$name"
        TestFiles.write(path, TestFiles.boxStl(x = x, y = y, z = z))
        return path
    }

    private fun EditorViewModel.import(name: String = "cube.stl", x: Float = 20f) {
        onFilePicked(source = stl(name = name, x = x), fileName = name)
    }

    private fun EditorViewModel.sliceToPreview(): String {
        import()
        onSliceClicked()
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        return output
    }

    // projects AC15
    @Test
    fun projectsAC15NewProjectIsWrittenOnlyOnFirstImport() {
        val vm = viewModel()
        assertEquals(0, repository.list().size)
        assertNull(vm.s.projectMenu)
        vm.import(name = "benchy.stl")
        val project = repository.list().single()
        assertEquals("benchy", project.name)
        assertNotNull(vm.s.projectMenu)
    }

    // projects AC17 / AC18 / AC20
    @Test
    fun projectsAC17BackLeavesEditorAndCancelsSlice() {
        var closed = 0
        val vm = viewModel(onClose = { closed++ })
        vm.import()
        vm.onSliceClicked()
        assertNotNull(vm.s.progress)
        vm.onBackClicked() // thumbnail is stale: waits for the snapshot
        assertEquals(0, closed)
        assertNull(vm.s.progress)
        vm.onCanvasEvent(CanvasEvent.Snapshot(dataUrl = "data:image/png;base64,AAECAw=="))
        assertEquals(1, closed)
    }

    @Test
    fun projectsAC20SnapshotAfterImportIsStoredAsThumbnail() {
        val vm = viewModel()
        vm.import()
        val id = repository.list().single().id
        val before = vm.s.canvas.snapshotRequest
        vm.onCanvasEvent(CanvasEvent.ModelLoaded(triangles = 12))
        assertEquals(before + 1, vm.s.canvas.snapshotRequest)
        vm.onCanvasEvent(CanvasEvent.Snapshot(dataUrl = "data:image/png;base64,AAECAw=="))
        assertTrue(repository.hasThumbnail(id))
        // Fresh thumbnail: leaving is immediate.
        var closed = 0
        val reopened = viewModel(projectId = id, onClose = { closed++ })
        reopened.onBackClicked()
        assertEquals(1, closed)
    }

    @Test
    fun projectsAC20ReopenedProjectWithoutThumbnailGetsOne() {
        val stlPath = "$dir/c.stl".also { TestFiles.write(it, TestFiles.boxStl(x = 10f, y = 10f, z = 10f)) }
        val id = repository.create(name = "cube", meshTempPath = stlPath).id
        var closed = 0
        val vm = viewModel(projectId = id, onClose = { closed++ })
        val before = vm.s.canvas.snapshotRequest
        vm.onCanvasEvent(CanvasEvent.ModelLoaded(triangles = 12))
        assertEquals(before + 1, vm.s.canvas.snapshotRequest)
        vm.onCanvasEvent(CanvasEvent.Snapshot(dataUrl = "data:image/png;base64,AAECAw=="))
        assertTrue(repository.hasThumbnail(id))
    }

    @Test
    fun unreadableProjectShowsErrorAndLeavesOnDismiss() {
        var closed = 0
        val vm = viewModel(projectId = "does-not-exist", onClose = { closed++ })
        assertEquals(Strings.OPEN_FAILED_TITLE, vm.s.dialog?.title)
        vm.onDialogDismissed()
        assertEquals(1, closed)
    }

    @Test
    fun projectsAC17BackWithoutModelLeavesImmediately() {
        var closed = 0
        val vm = viewModel(onClose = { closed++ })
        vm.onBackClicked()
        assertEquals(1, closed)
        assertEquals(0, repository.list().size)
    }

    // projects AC19 + AC22
    @Test
    fun projectsAC22PlusAddsModelAndAutosaves() {
        val vm = viewModel()
        vm.import(name = "one.stl")
        val id = repository.list().single().id
        val firstMesh = vm.modelPath
        vm.import(name = "two.stl", x = 30f)
        val project = repository.load(id)!!
        assertEquals("one", project.name) // the project keeps its name
        assertEquals(listOf("one", "two"), project.objects.map { it.name })
        assertNotEquals(firstMesh, vm.modelPath)
        assertEquals(2, vm.s.canvas.objects.size)
    }

    @Test
    fun projectsAC19ReopenedProjectShowsEditStateWithModel() {
        val vm = viewModel()
        vm.import(name = "cube.stl")
        val id = repository.list().single().id
        val reopened = viewModel(projectId = id)
        assertEquals(vm.modelPath, reopened.modelPath)
        assertNotNull(reopened.s.sliceButton)
        assertNull(reopened.s.preview)
    }

    // projects AC21
    @Test
    fun projectsAC21MenuDuplicateExportRename() {
        val vm = viewModel()
        vm.import(name = "cube.stl")
        assertEquals(listOf("Duplicate", "Export 3MF", "Rename project"), vm.s.projectMenu!!.items.map { it.label })

        vm.onProjectMenuAction(de.crysxd.pocketknife.feature.project.ProjectAction.Duplicate)
        assertEquals("Duplicated as “cube copy”", vm.s.toast?.message)
        assertEquals(2, repository.list().size)
        vm.onToastExpired()
        assertNull(vm.s.toast)

        vm.onProjectMenuAction(de.crysxd.pocketknife.feature.project.ProjectAction.Rename)
        assertEquals("cube", vm.s.renameDialog?.text)
        vm.onRenameTextChanged(" bigger ")
        vm.onRenameConfirmed()
        assertNull(vm.s.renameDialog)
        assertEquals("bigger", repository.load(repository.list().first { it.name == "bigger" }.id)?.name)

        vm.onProjectMenuAction(de.crysxd.pocketknife.feature.project.ProjectAction.Export)
        assertEquals("bigger.3mf", vm.s.share?.fileName)
    }

    // projects AC23
    @Test
    fun projectsAC23GcodeIsNamedAfterTheProject() {
        val vm = viewModel()
        vm.sliceToPreview()
        val id = repository.list().single().id
        repository.rename(id, "my vase")
        // Rename inside the editor updates the shared name.
        vm.onProjectMenuAction(de.crysxd.pocketknife.feature.project.ProjectAction.Rename)
        vm.onRenameTextChanged("my vase")
        vm.onRenameConfirmed()
        vm.onPrintClicked()
        assertEquals("my vase - Plate 1", printSheet.jobs.single().fileBaseName)
    }

    // AC1
    @Test
    fun launchOpensEditorWithNoSheetAndNoSelectedChip() {
        val vm = viewModel()
        assertEquals(listOf(Tab.Printer, Tab.Filaments, Tab.Settings), vm.s.navBar!!.chips.map { it.tab })
        assertTrue(vm.s.navBar!!.chips.none { it.selected })
        assertNull(vm.s.sheet)
    }

    // empty-plate AC1, AC2, AC4
    @Test
    fun emptyBedShowsTheEmptyCardInsteadOfSlice() {
        val vm = viewModel()
        val card = assertNotNull(vm.s.emptyPlate)
        assertEquals("Your plate is empty", card.title)
        assertEquals("Import an STL, 3MF or ZIP file.", card.message)
        assertEquals("Add model", card.importLabel)
        assertNull(vm.modelPath)
        assertNull(vm.s.sliceButton)
        assertTrue(vm.s.canvas.ghostCube)
        assertEquals(350.0, vm.s.canvas.bed.width)
    }

    // tablet-layout AC1
    @Test
    fun tabletLayoutAC1LayoutChangeIsStoredInState() {
        val vm = viewModel()
        assertEquals(de.crysxd.pocketknife.core.WindowLayout.Compact, vm.s.layout)
        vm.onWindowSizeChanged(widthDp = 1000, heightDp = 700)
        assertEquals(de.crysxd.pocketknife.core.WindowLayout.Expanded, vm.s.layout)
        vm.onWindowSizeChanged(widthDp = 1000, heightDp = 700) // unchanged: no-op
        vm.onWindowSizeChanged(widthDp = 700, heightDp = 900)
        assertEquals(de.crysxd.pocketknife.core.WindowLayout.Medium, vm.s.layout)
    }


    private fun EditorViewModel.expand(width: Int = 1000) = onWindowSizeChanged(widthDp = width, heightDp = 700)

    // tablet-layout AC6
    @Test
    fun tabletLayoutAC6SidebarOnlyInExpanded() {
        val vm = viewModel()
        assertNull(vm.s.sidebar)
        vm.expand(width = 700)
        assertNull(vm.s.sidebar)
        vm.expand()
        val sidebar = assertNotNull(vm.s.sidebar)
        assertTrue(sidebar.visible)
        vm.expand(width = 500)
        assertNull(vm.s.sidebar)
    }

    // tablet-layout AC7
    @Test
    fun tabletLayoutAC7BackLabelAndNoBackButtonInExpanded() {
        val vm = viewModel()
        assertNotNull(vm.s.backButton)
        vm.expand()
        assertNull(vm.s.backButton)
        assertEquals("Projects", vm.s.sidebar?.backLabel)
        vm.sliceToPreview()
        assertEquals("Back to editing", vm.s.sidebar?.backLabel)
        assertNull(vm.s.sidebar?.objects)
        vm.onBackClicked()
        assertEquals("Projects", vm.s.sidebar?.backLabel)
    }

    // tablet-layout AC8
    @Test
    fun tabletLayoutAC8ModelRowsSelectAndDeselect() {
        val vm = viewModel()
        vm.expand()
        vm.import(name = "cube.stl")
        vm.onArrangeDone() // an import selects the new model
        val models = assertNotNull(vm.s.sidebar?.objects)
        val row = models.rows.single()
        assertEquals("Objects", models.title)
        assertEquals("cube", row.name)
        assertEquals("1 object · 1 part", models.subtitle)
        assertFalse(row.selected)
        assertNull(models.emptyLabel)
        vm.onObjectRowTapped(objectId = row.objectId)
        assertNotNull(vm.s.arrange)
        assertTrue(vm.s.sidebar!!.objects!!.rows.single().selected)
        vm.onObjectRowTapped(objectId = row.objectId)
        assertNull(vm.s.arrange)
        assertFalse(vm.s.sidebar!!.objects!!.rows.single().selected)
    }

    // tablet-layout AC9
    @Test
    fun tabletLayoutAC9EmptyPlateShowsEmptyLabel() {
        val vm = viewModel()
        vm.expand()
        val models = assertNotNull(vm.s.sidebar?.objects)
        assertTrue(models.rows.isEmpty())
        assertEquals("No models yet", models.emptyLabel)
    }

    // chip-navigation AC11
    @Test
    fun chipNavigationAC11SplitViewHasTheSameChipsAndNoCanvasProfileChips() {
        val vm = viewModel()
        val phone = vm.s.navBar!!
        vm.expand()
        assertTrue(vm.s.sidebar!!.visible)
        assertEquals(phone, vm.s.navBar)
        vm.sliceToPreview()
        assertEquals(phone.chips.map { it.tab }, vm.s.navBar!!.chips.map { it.tab }, "no Slice / Preview chip")
    }

    // chip-navigation AC12
    @Test
    fun chipNavigationAC12ChipContentReplacesTheListAndTogglesBack() {
        val vm = viewModel()
        vm.expand()
        vm.import()
        vm.onArrangeDone()
        vm.onTabClicked(Tab.Printer)
        assertEquals(Tab.Printer, vm.s.sheet?.tab)
        assertNull(vm.s.sidebar!!.objects)
        assertTrue(vm.s.navBar!!.open)
        assertEquals(listOf(true, false, false), vm.s.navBar!!.chips.map { it.selected })
        assertNotNull(vm.s.sliceButton, "the primary action stays")
        vm.onTabClicked(Tab.Settings)
        assertEquals(Tab.Settings, vm.s.sheet?.tab, "switches in place")
        vm.onTabClicked(Tab.Settings)
        assertNull(vm.s.sheet)
        assertNotNull(vm.s.sidebar!!.objects)
        assertFalse(vm.s.navBar!!.open)
    }

    // chip-navigation AC12: the preview comes back, content opened while slicing cancels the slice (AC9)
    @Test
    fun chipNavigationAC12PreviewComesBackAndAChipCancelsTheSlice() {
        val vm = viewModel()
        vm.expand()
        vm.sliceToPreview()
        vm.onTabClicked(Tab.Filaments)
        assertNotNull(vm.s.preview, "the primary action stays")
        vm.onTabClicked(Tab.Filaments)
        assertNull(vm.s.sheet)
        assertEquals("Preview", vm.s.sidebar!!.previewTitle)
        vm.onBackClicked()
        vm.onSliceClicked()
        assertNotNull(vm.s.progress)
        vm.onTabClicked(Tab.Printer)
        assertNull(vm.s.progress)
        assertEquals(Tab.Printer, vm.s.sheet?.tab)
    }

    // chip-navigation AC13
    @Test
    fun chipNavigationAC13BackRowAndBackCloseTheContentFirst() {
        var closed = 0
        val vm = viewModel(onClose = { closed++ })
        vm.expand()
        vm.onTabClicked(Tab.Printer)
        assertEquals("Objects", vm.s.sidebar!!.backLabel)
        vm.onBackClicked()
        assertNull(vm.s.sheet)
        assertEquals("Projects", vm.s.sidebar!!.backLabel)
        assertEquals(0, closed)
        vm.sliceToPreview()
        vm.onTabClicked(Tab.Settings)
        assertEquals("Preview", vm.s.sidebar!!.backLabel)
        vm.onBackClicked()
        assertNull(vm.s.sheet)
        assertNotNull(vm.s.preview)
        assertEquals("Back to editing", vm.s.sidebar!!.backLabel)
    }

    // chip-navigation AC13: Slice from open content shows the progress over the Objects list again, so there is nothing to close
    @Test
    fun chipNavigationAC13SlicingFromOpenContentClosesIt() {
        val vm = viewModel()
        vm.expand()
        vm.import()
        vm.onTabClicked(Tab.Printer)
        vm.onSliceClicked()
        assertNotNull(vm.s.progress)
        assertNull(vm.s.sheet)
        assertNotNull(vm.s.sidebar!!.objects)
        assertEquals("Projects", vm.s.sidebar!!.backLabel)
    }

    // chip-navigation AC14
    @Test
    fun chipNavigationAC14HiddenSidebarOpensACardAtTheChips() {
        val vm = viewModel()
        vm.expand()
        vm.import()
        vm.onArrangeDone()
        vm.onTabClicked(Tab.Filaments)
        assertFalse(vm.s.sheetFloats, "the sidebar shows it")
        vm.onSidebarToggleClicked()
        assertNull(vm.s.sheet, "hiding the sidebar shows the canvas")
        assertFalse(vm.s.navBar!!.open)
        assertTrue(vm.s.actionInCorner)
        val focus = vm.s.canvas.focusRequest?.id
        vm.onTabClicked(Tab.Filaments)
        assertFalse(vm.s.sidebar!!.visible, "the sidebar stays hidden")
        assertTrue(vm.s.sheetFloats)
        assertEquals(Tab.Filaments, vm.s.sheet?.tab)
        assertTrue(vm.s.navBar!!.chips.single { it.tab == Tab.Filaments }.selected)
        assertTrue(vm.s.actionInCorner, "Slice stays beside the card")
        assertEquals(focus, vm.s.canvas.focusRequest?.id, "the camera stays")
        vm.onTabClicked(Tab.Printer)
        assertEquals(Tab.Printer, vm.s.sheet?.tab)
        vm.onTabClicked(Tab.Printer)
        assertNull(vm.s.sheet)
        vm.onTabClicked(Tab.Printer)
        vm.onEmptyCanvasTapped()
        assertNull(vm.s.sheet, "a click on the canvas closes the card")
    }

    // chip-navigation AC14
    @Test
    fun chipNavigationAC14BackClosesTheSheetFirst() {
        var closed = 0
        val vm = viewModel(onClose = { closed++ })
        vm.expand()
        vm.onSidebarToggleClicked()
        assertNotNull(vm.s.emptyPlate)
        vm.onTabClicked(Tab.Printer)
        assertNull(vm.s.emptyPlate, "covered by the card")
        vm.onBackClicked()
        assertNull(vm.s.sheet)
        assertEquals(0, closed)
        vm.onBackClicked()
        assertEquals(1, closed)
    }

    // chip-navigation AC14: the preview card and the row cover the bottom of the canvas
    @Test
    fun chipNavigationAC14HiddenSidebarPreviewKeepsThePhonesBottomInset() {
        val vm = viewModel()
        vm.expand()
        vm.sliceToPreview()
        val preview = de.crysxd.pocketknife.canvas.ViewportInsets.Preview
        assertEquals(de.crysxd.pocketknife.canvas.ViewportInsets.PreviewExpanded.bottom, vm.s.canvas.insets.bottom)
        vm.onSidebarToggleClicked()
        assertEquals(preview.bottom, vm.s.canvas.insets.bottom)
    }

    // chip-navigation AC18
    @Test
    fun chipNavigationAC18HiddenSidebarHasABackButtonOnTheCanvas() {
        var closed = 0
        val vm = viewModel(onClose = { closed++ })
        vm.expand()
        vm.import()
        vm.onArrangeDone()
        assertNull(vm.s.backButton, "the visible sidebar has its own back row")
        val id = vm.s.sidebar!!.objects!!.rows.single().objectId
        vm.onSidebarToggleClicked()
        assertNotNull(vm.s.backButton)
        vm.onObjectTapped(id = id)
        vm.onLayOnFaceOpened()
        assertNull(vm.s.backButton, "not in lay on face")
        vm.onLayOnFaceCancel()
        vm.sliceToPreview()
        assertNotNull(vm.s.backButton)
        vm.onBackClicked()
        assertNull(vm.s.preview, "preview -> editing")
        assertEquals(0, closed)
        vm.onSidebarToggleClicked()
        assertNull(vm.s.backButton)

        // Editing -> Projects, on an empty plate (with objects the editor waits for the thumbnail first).
        val empty = viewModel(onClose = { closed++ })
        empty.expand()
        empty.onSidebarToggleClicked()
        assertNotNull(empty.s.backButton)
        empty.onBackClicked()
        assertEquals(1, closed)
    }

    // chip-navigation AC16
    @Test
    fun chipNavigationAC16NoChipsInLayOnFaceAndSelectingAModelClosesTheContent() {
        val vm = viewModel()
        vm.expand()
        vm.import()
        vm.onArrangeDone()
        val id = vm.s.sidebar!!.objects!!.rows.single().objectId
        vm.onTabClicked(Tab.Printer)
        vm.onObjectTapped(id = id)
        assertNull(vm.s.sheet)
        assertNotNull(vm.s.sidebar!!.objects)
        vm.onLayOnFaceOpened()
        assertNull(vm.s.navBar)
        vm.onLayOnFaceCancel()
        assertNotNull(vm.s.navBar)
    }

    // chip-navigation AC2
    @Test
    fun chipNavigationAC2ChipTextsFollowTheProfiles() {
        val vm = viewModel()
        val bar = vm.s.navBar!!
        assertEquals(listOf(Tab.Printer, Tab.Filaments, Tab.Settings), bar.chips.map { it.tab })
        assertEquals("Voron 2.4 350", bar.chips[0].value)
        assertTrue(bar.chips[0].kicker.startsWith("0.4 mm"), bar.chips[0].kicker)
        // Filament: "N Filament(s)" over the slot colour dots and the material(s).
        assertEquals("1 Filament", bar.chips[1].value)
        assertEquals("PLA", bar.chips[1].kicker)
        assertEquals(1, bar.chips[1].slotDots.size)
        // "0.20mm Standard" splits into "0.20mm" / "Standard".
        assertEquals("0.20mm", bar.chips[2].value)
        assertEquals("Standard", bar.chips[2].kicker)
        assertEquals("0.20mm, Standard", bar.chips[2].a11y)
        // Any other name = name / layer height.
        val custom = kotlinx.coroutines.runBlocking { profiles.prints.createCustom().getOrThrow().id }
        vm.prints.onPrintProfilePicked(custom)
        val other = vm.s.navBar!!.chips[2]
        assertEquals(Strings.CUSTOM_PRINT_NAME, other.value)
        assertTrue(other.kicker.endsWith(" mm layers"), other.kicker)
        // Several slots of one material: the count, the material once, a dot per slot.
        val multi = viewModel()
        multi.withSlots(newFilament(), newFilament())
        val chip = multi.s.navBar!!.chips[1]
        assertEquals("2 Filaments", chip.value)
        assertEquals("PLA", chip.kicker)
        assertEquals(2, chip.slotDots.size)
    }

    // chip-navigation AC3
    @Test
    fun chipNavigationAC3TapTogglesAndSwitchesTheSheet() {
        val vm = viewModel()
        assertFalse(vm.s.navBar!!.open)
        vm.onTabClicked(Tab.Printer)
        assertTrue(vm.s.navBar!!.open)
        assertEquals(listOf(true, false, false), vm.s.navBar!!.chips.map { it.selected })
        vm.onTabClicked(Tab.Filaments)
        assertEquals(Tab.Filaments, vm.s.sheet?.tab, "switches in place")
        assertEquals(listOf(false, true, false), vm.s.navBar!!.chips.map { it.selected })
        assertTrue(vm.s.sheet!!.expanded, "the sheet is always full height")
        vm.onTabClicked(Tab.Filaments)
        assertNull(vm.s.sheet)
        assertFalse(vm.s.navBar!!.open)
    }

    // chip-navigation AC6
    @Test
    fun chipNavigationAC6BackClosesTheOpenSheetFirst() {
        val vm = viewModel()
        vm.onTabClicked(Tab.Settings)
        vm.onBackClicked()
        assertNull(vm.s.sheet)
        assertFalse(vm.s.backButton == null)
        assertFalse(vm.s.navBar!!.open)
    }

    // tablet-layout AC11
    @Test
    fun tabletLayoutAC11SelectingAModelWhilePrinterIsShownSwitchesToSlice() {
        val vm = viewModel()
        vm.expand()
        vm.import()
        val id = vm.s.sidebar!!.objects!!.rows.single().objectId
        vm.onTabClicked(Tab.Printer)
        assertNotNull(vm.s.sheet)
        vm.onObjectTapped(id = id)
        assertNull(vm.s.sheet)
        assertNotNull(vm.s.arrange)
        vm.onTabClicked(Tab.Slice)
        vm.onTabClicked(Tab.Printer)
        assertNull(vm.s.arrange)
        vm.onTabClicked(Tab.Slice)
        vm.onObjectRowTapped(objectId = id)
        assertNotNull(vm.s.arrange)
        assertNull(vm.s.sheet)
    }

    // tablet-layout AC16
    @Test
    fun tabletLayoutAC16ToggleSurvivesSliceStartAndLayOnFaceHides() {
        val vm = viewModel()
        vm.expand()
        vm.import()
        assertEquals("Hide sidebar", vm.s.sidebar!!.toggleAccessibilityLabel)
        vm.onSidebarToggleClicked()
        assertFalse(vm.s.sidebar!!.visible)
        assertEquals("Show sidebar", vm.s.sidebar!!.toggleAccessibilityLabel)
        vm.onSliceClicked()
        assertNotNull(vm.s.progress)
        assertFalse(vm.s.sidebar!!.visible)
        vm.onCancelClicked()
        vm.onSidebarToggleClicked()
        assertTrue(vm.s.sidebar!!.visible)
        val id = vm.s.sidebar!!.objects!!.rows.single().objectId
        vm.onObjectTapped(id = id)
        vm.onLayOnFaceOpened()
        assertFalse(vm.s.sidebar!!.visible)
        vm.onLayOnFaceCancel()
        assertTrue(vm.s.sidebar!!.visible) // the stored flag did not change
    }

    // tablet-layout AC22: the split view's Slice button and progress card sit in the canvas' corner, with the sidebar shown or hidden
    @Test
    fun tabletLayoutAC22SliceButtonAndProgressAreInTheCorner() {
        val vm = viewModel()
        vm.import()
        assertFalse(vm.s.actionInCorner) // phone
        vm.expand()
        assertTrue(vm.s.actionInCorner)
        assertNotNull(vm.s.sliceButton)
        vm.onSidebarToggleClicked()
        assertTrue(vm.s.actionInCorner)
        vm.onSliceClicked()
        assertNotNull(vm.s.progress)
        assertTrue(vm.s.actionInCorner)
        vm.onCancelClicked()
        vm.onSidebarToggleClicked()
        vm.onObjectTapped(id = vm.s.sidebar!!.objects!!.rows.single().objectId)
        vm.onLayOnFaceOpened()
        assertFalse(vm.s.actionInCorner)
    }

    // tablet-layout AC25: width live within 300..520, canvas at least 420; the plate is centred again only when the drag ends
    @Test
    fun tabletLayoutAC25DraggingTheHandleChangesTheWidthAndCentresAtTheEnd() {
        val vm = viewModel()
        vm.import()
        val phoneLeft = vm.s.canvas.insets.left
        vm.expand(width = 1200)
        val handle = vm.sidebarSize
        assertEquals(336, handle.state.value.width)
        val canvas = vm.s.canvas
        handle.onDragStarted()
        handle.onDragged(translation = 100)
        assertEquals(436, handle.state.value.width)
        assertEquals(480, handle.state.value.footprint)
        assertTrue(handle.state.value.dragging)
        assertEquals(canvas, vm.s.canvas) // nothing moves and nothing is stored during the drag
        assertEquals(336, preferences.sidebarWidth)
        handle.onDragged(translation = 900)
        assertEquals(520, handle.state.value.width)
        handle.onDragged(translation = -900)
        assertEquals(300, handle.state.value.width)
        handle.onDragged(translation = 64)
        handle.onDragEnded()
        assertFalse(handle.state.value.dragging)
        assertEquals(phoneLeft + 444.0 / 1200, vm.s.canvas.insets.left, 1e-9)
        assertEquals((canvas.focusRequest?.id ?: 0) + 1, vm.s.canvas.focusRequest?.id)
        // 800 wide: 800 - 44 - 420 = 336 at most.
        vm.expand(width = 850)
        handle.onDragStarted()
        handle.onDragged(translation = 500)
        handle.onDragEnded()
        assertEquals(386, handle.state.value.width)
    }

    // tablet-layout AC26: remembered for all projects, double tap = 336, a narrow window limits the shown width only, adjustable in steps
    @Test
    fun tabletLayoutAC26SidebarWidthIsRemembered() {
        val vm = viewModel()
        vm.expand(width = 1200)
        vm.sidebarSize.onStepped(direction = 1)
        assertEquals(356, preferences.sidebarWidth)
        vm.sidebarSize.onDragStarted()
        vm.sidebarSize.onDragged(translation = 144)
        vm.sidebarSize.onDragEnded()
        assertEquals(500, preferences.sidebarWidth)
        val other = viewModel()
        other.expand(width = 850)
        assertEquals(386, other.sidebarSize.state.value.width)
        // A tap on the handle of the narrow window keeps the remembered width.
        other.sidebarSize.onDragStarted()
        other.sidebarSize.onDragEnded()
        assertEquals(500, preferences.sidebarWidth)
        other.expand(width = 1200)
        assertEquals(500, other.sidebarSize.state.value.width)
        other.sidebarSize.onReset()
        assertEquals(336, other.sidebarSize.state.value.width)
        assertEquals(336, preferences.sidebarWidth)
        assertEquals(Strings.SIDEBAR_WIDTH_A11Y, other.sidebarSize.state.value.handleLabel)
    }

    // multi-plate AC2a: the split view shows the plate menu as a popover, the phone as the sheet; same content
    @Test
    fun multiPlateAC2aPlateMenuIsAPopoverInTheSplitView() {
        val vm = viewModel()
        vm.import()
        vm.onPlateMenuClicked()
        val sheet = assertNotNull(vm.s.plateMenu)
        assertFalse(sheet.popover)
        vm.expand()
        assertEquals(sheet.copy(popover = true), vm.s.plateMenu)
        vm.onPlateMenuDismissed()
        assertNull(vm.s.plateMenu)
    }

    // tablet-layout AC24: Print / Export stay with the stats in the sidebar
    @Test
    fun tabletLayoutAC24PreviewHasNothingInTheCorner() {
        val vm = viewModel()
        vm.expand()
        vm.sliceToPreview()
        assertNotNull(vm.s.preview)
        assertFalse(vm.s.actionInCorner)
    }

    // tablet-layout AC6: the camera centres in the area right of the sidebar
    @Test
    fun tabletLayoutAC6CanvasInsetsLeftGrowWithVisibleSidebar() {
        val vm = viewModel()
        vm.import()
        val phoneLeft = vm.s.canvas.insets.left
        vm.expand(width = 1000)
        assertEquals(phoneLeft + 380.0 / 1000, vm.s.canvas.insets.left, 1e-9)
        vm.onSidebarToggleClicked()
        assertEquals(phoneLeft, vm.s.canvas.insets.left, 1e-9)
        vm.onSidebarToggleClicked()
        vm.expand(width = 700)
        assertEquals(phoneLeft, vm.s.canvas.insets.left, 1e-9)
    }

    // tablet-layout AC17
    @Test
    fun tabletLayoutAC17BackDoesNotShowAHiddenSidebar() {
        val vm = viewModel()
        vm.expand()
        vm.sliceToPreview()
        vm.onSidebarToggleClicked()
        vm.onBackClicked()
        assertNull(vm.s.preview)
        assertFalse(vm.s.sidebar!!.visible)
    }

    // tablet-layout AC13: progress replaces the Slice button, the Models list stays but is disabled
    @Test
    fun tabletLayoutAC13SlicingShowsProgressAndDisabledModelsList() {
        val vm = viewModel()
        vm.expand()
        vm.import()
        assertTrue(vm.s.sidebar!!.objects!!.enabled)
        vm.onSliceClicked()
        assertNull(vm.s.sliceButton)
        assertNotNull(vm.s.progress)
        val models = assertNotNull(vm.s.sidebar!!.objects)
        assertFalse(models.enabled)
        assertEquals(1, models.rows.size)
        // Rows do nothing while slicing.
        vm.onObjectRowTapped(objectId = models.rows.single().objectId)
        assertNull(vm.s.arrange)
        vm.onCancelClicked()
        assertTrue(vm.s.sidebar!!.objects!!.enabled)
    }

    // tablet-layout AC14: preview state, back label, stats and tab label for the sidebar
    @Test
    fun tabletLayoutAC14PreviewFillsTheSidebar() {
        val vm = viewModel()
        vm.expand()
        vm.sliceToPreview()
        assertEquals("Back to editing", vm.s.sidebar!!.backLabel)
        assertEquals("Preview", vm.s.sidebar!!.previewTitle)
        assertNull(vm.s.sidebar!!.objects)
        val preview = assertNotNull(vm.s.preview)
        assertTrue(preview.time.isNotEmpty())
        assertTrue(preview.material.isNotEmpty())
        assertNull(vm.s.progress)
    }

    // tablet-layout AC14: the plate is framed in the area right of the sidebar, and a toggle re-frames it
    @Test
    fun tabletLayoutAC14PreviewInsetsFollowSidebarAndToggleReframes() {
        val vm = viewModel()
        vm.expand(width = 1000)
        vm.sliceToPreview()
        val expandedPreview = de.crysxd.pocketknife.canvas.ViewportInsets.PreviewExpanded
        assertEquals(expandedPreview.left + 380.0 / 1000, vm.s.canvas.insets.left, 1e-9)
        val before = vm.s.canvas.focusRequest?.id ?: 0
        vm.onSidebarToggleClicked()
        assertEquals(expandedPreview.left, vm.s.canvas.insets.left, 1e-9)
        val request = assertNotNull(vm.s.canvas.focusRequest)
        assertEquals(before + 1, request.id)
        assertNull(request.objectId)
        vm.onSidebarToggleClicked()
        assertEquals(before + 2, vm.s.canvas.focusRequest?.id)
    }

    // tablet-layout AC13 / AC14: phone layouts keep today's insets, progress and preview state
    @Test
    fun tabletLayoutPhonePreviewAndProgressUnchanged() {
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        assertNotNull(vm.s.progress)
        assertNull(vm.s.sidebar)
        vm.onCancelClicked()
        vm.sliceToPreview()
        assertEquals(de.crysxd.pocketknife.canvas.ViewportInsets.Preview, vm.s.canvas.insets)
        vm.expand(width = 700)
        assertEquals(de.crysxd.pocketknife.canvas.ViewportInsets.Preview, vm.s.canvas.insets)
        assertNull(vm.s.sidebar)
    }

    private fun widthOf(layout: de.crysxd.pocketknife.core.WindowLayout) = when (layout) {
        de.crysxd.pocketknife.core.WindowLayout.Compact -> 411
        de.crysxd.pocketknife.core.WindowLayout.Medium -> 700
        de.crysxd.pocketknife.core.WindowLayout.Expanded -> 1000
    }

    // tablet-layout AC2: tab sheet, model selection and a running slice survive layout changes
    @Test
    fun tabletLayoutAC2LayoutChangeKeepsTabSheetSelectionAndSlice() {
        val layouts = de.crysxd.pocketknife.core.WindowLayout.entries
        val vm = viewModel()
        vm.import()
        // Selection + Arrange card
        val id = vm.s.canvas.objects.single().id
        vm.onObjectTapped(id)
        assertNotNull(vm.s.arrange)
        layouts.forEach { vm.onWindowSizeChanged(widthDp = widthOf(it), heightDp = 800) }
        assertNotNull(vm.s.arrange)
        assertEquals(id, vm.s.canvas.objects.singleOrNull { it.selected }?.id)
        // Tab sheet
        vm.onTabClicked(Tab.Filaments)
        val sheet = vm.s.sheet
        assertNotNull(sheet)
        layouts.reversed().forEach { vm.onWindowSizeChanged(widthDp = widthOf(it), heightDp = 800) }
        assertEquals(sheet, vm.s.sheet)
        // Running slice keeps running and completes into the preview
        vm.onTabClicked(Tab.Slice)
        vm.onSliceClicked()
        engine.progress(percent = 42, stage = "Generating perimeters")
        val progress = assertNotNull(vm.s.progress)
        layouts.forEach { vm.onWindowSizeChanged(widthDp = widthOf(it), heightDp = 800) }
        assertEquals(progress, vm.s.progress)
        assertEquals(1, engine.requests.size)
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        assertNotNull(vm.s.preview)
    }

    // empty-plate AC1: the card hides under an open sheet, the ghost stays, no Slice button
    @Test
    fun emptyCardHidesWhileASheetIsOpen() {
        val vm = viewModel()
        vm.onTabClicked(Tab.Filaments)
        assertNull(vm.s.emptyPlate)
        assertNull(vm.s.sliceButton)
        assertTrue(vm.s.canvas.ghostCube)
        vm.onTabClicked(Tab.Slice)
        assertNotNull(vm.s.emptyPlate)
    }

    // empty-plate AC1, AC6
    @Test
    fun cardAndGhostGoWhenAModelLandsAndSliceReturns() {
        val vm = viewModel()
        vm.import()
        assertNull(vm.s.emptyPlate)
        assertFalse(vm.s.canvas.ghostCube)
        assertEquals(true, vm.s.sliceButton?.enabled)
    }

    // empty-plate AC7
    @Test
    fun emptyCardIsHiddenWhileAnImportRuns() {
        var card: EmptyPlateState? = null
        var ghost = true
        lateinit var vm: EditorViewModel
        vm = viewModel(importFile = { from, to ->
            card = vm.s.emptyPlate
            ghost = vm.s.canvas.ghostCube
            Files.copy(from, to)
        })
        assertNotNull(vm.s.emptyPlate)
        vm.import()
        assertNull(card)
        assertFalse(ghost)
    }

    // AC3
    @Test
    fun addOpensPickerAndCancelClosesIt() {
        val vm = viewModel()
        vm.onAddModelClicked()
        vm.onAddSourceContinueClicked() // add-model AC4: the Open file sheet comes first
        assertTrue(vm.s.filePicker)
        vm.onFilePickCancelled()
        assertFalse(vm.s.filePicker)
    }

    // AC4
    @Test
    fun importShowsBlockingLoader() {
        var loaderDuringImport: BlockingLoaderState? = null
        lateinit var vm: EditorViewModel
        vm = viewModel(importFile = { from, to ->
            loaderDuringImport = vm.s.blockingLoader
            Files.copy(from, to)
        })
        vm.import()
        assertEquals(BlockingLoaderState(title = "Opening cube.stl", subtitle = "Reading the model"), loaderDuringImport)
        assertNull(vm.s.blockingLoader)
        assertFalse(vm.s.filePicker)
    }

    // AC5
    @Test
    fun importPlacesModelAndPlusAddsAnother() {
        val vm = viewModel()
        vm.import(name = "first.stl")
        val first = assertNotNull(vm.modelPath)
        assertNull(vm.s.emptyPlate)
        assertEquals(0xFFFF9A4D, vm.s.canvas.objects.single().color)
        assertEquals(true, vm.s.sliceButton?.enabled)

        // "+" adds (arrange-objects AC2): the first model stays, both are on the canvas.
        vm.import(name = "second.stl")
        val second = assertNotNull(vm.modelPath)
        assertNotEquals(first, second)
        assertTrue(Files.exists(first))
        assertTrue(Files.exists(second))
        assertEquals(listOf(first, second), vm.s.canvas.objects.map { it.meshPath })
    }

    // AC6
    @Test
    fun invalidFileShowsDialogAndKeepsPlate() {
        val vm = viewModel()
        vm.import(name = "good.stl")
        val before = vm.modelPath
        TestFiles.write("$dir/bad.stl", "not an stl file at all".encodeToByteArray())
        vm.onFilePicked(source = "$dir/bad.stl", fileName = "bad.stl")
        assertEquals("Couldn't open “bad.stl”", vm.s.dialog?.title)
        assertEquals("The file is not a valid STL file.", vm.s.dialog?.message)
        assertEquals(before, vm.modelPath)
        vm.onDialogDismissed()
        assertNull(vm.s.dialog)
    }

    // AC7
    @Test
    fun tooBigModelIsHighlightedAndCannotBeSliced() {
        val vm = viewModel()
        vm.import(x = 400f)
        assertTrue(vm.s.canvas.objects.single().error)
        // arrange-objects AC6: Slice offers Arrange all instead of starting.
        assertEquals(true, vm.s.sliceButton?.enabled)
        vm.onSliceClicked()
        assertTrue(engine.requests.isEmpty())
        assertNotNull(vm.s.outsideBedDialog)
    }

    // AC8
    @Test
    fun slicingShowsProgress() {
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        engine.progress(percent = 42, stage = "Generating perimeters")
        val progress = assertNotNull(vm.s.progress)
        assertEquals("Slicing… 42%", progress.title)
        assertEquals("Generating walls", progress.stage)
        assertEquals(0.42f, progress.fraction)
        assertNull(vm.s.sliceButton)
        // profiles AC12: the request carries the assembled config file and no profile concepts.
        val request = engine.requests.single()
        assertTrue(request.overrides.isEmpty())
        val config = assertNotNull(request.configPath)
        assertTrue(Files.readText(config)!!.contains("\"printable_height\":\"325\""))
    }

    // gcode-thumbnails.md AC1 / AC4: the canvas renders the pictures at slice start, the engine gets their folder
    @Test
    fun sliceCarriesCanvasThumbnails() {
        val vm = viewModel()
        vm.onCanvasEvent(CanvasEvent.Ready)
        vm.import()
        vm.onSliceClicked()
        assertTrue(engine.requests.isEmpty()) // waits for the canvas
        val request = assertNotNull(vm.s.canvas.thumbnailRequest)
        assertEquals(
            listOf(de.crysxd.pocketknife.canvas.ThumbnailSize(48, 48), de.crysxd.pocketknife.canvas.ThumbnailSize(300, 300), de.crysxd.pocketknife.canvas.ThumbnailSize(256, 256)),
            request.sizes,
        )
        vm.onCanvasEvent(
            CanvasEvent.Thumbnails(
                id = request.id,
                images = request.sizes.map { CanvasEvent.ThumbnailImage(width = it.width, height = it.height, dataUrl = "data:image/png;base64,iVBORw0KGgo=") },
            ),
        )
        val slice = engine.requests.single()
        val dir = assertNotNull(slice.overrides[de.crysxd.pocketknife.engine.GcodeThumbnails.DIR_KEY])
        assertTrue(Files.exists("$dir/48x48.png"))
        assertTrue(Files.exists("$dir/300x300.png"))
        Files.writeText(slice.outputPath, "G1 X1 E1\n")
        engine.complete(slice.outputPath)
        // Back to edit drops the slice files incl. the pictures.
        vm.onBackClicked()
        dispatcher.scheduler.advanceUntilIdle()
        assertFalse(Files.exists(dir))
    }

    // gcode-thumbnails.md AC4: no answer within 2 s -> slice without thumbnails
    @Test
    fun sliceDoesNotWaitLongerForThumbnails() {
        val vm = viewModel()
        vm.onCanvasEvent(CanvasEvent.Ready)
        vm.import()
        vm.onSliceClicked()
        assertTrue(engine.requests.isEmpty())
        dispatcher.scheduler.advanceTimeBy(2_001) // THUMBNAIL_TIMEOUT + 1 ms
        val slice = engine.requests.single()
        assertNull(slice.overrides[de.crysxd.pocketknife.engine.GcodeThumbnails.DIR_KEY])
    }

    // AC9
    @Test
    fun cancelOrOtherTabCancelsSlice() {
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        vm.onCancelClicked()
        assertEquals(1, engine.cancelled)
        assertNull(vm.s.progress)
        assertNotNull(vm.s.sliceButton)

        vm.onSliceClicked()
        vm.onTabClicked(Tab.Slice) // active tab: nothing
        assertNotNull(vm.s.progress)
        vm.onTabClicked(Tab.Printer)
        assertEquals(2, engine.cancelled)
        assertNull(vm.s.progress)
        assertEquals(Tab.Printer, vm.s.sheet?.tab)
    }

    @Test
    fun `store review AC1 a slice that ends with a G-code result counts and a failed or cancelled one does not`() {
        val prompter = reviewPrompter()
        val vm = viewModel(review = prompter)
        vm.sliceToPreview()
        assertNotNull(vm.s.preview)
        assertEquals(3, preferences.reviewSliceCount)
        assertEquals(2, preferences.reviewSliceDays)

        val failing = viewModel(review = prompter)
        failing.import()
        failing.onSliceClicked()
        engine.fail(SliceFailure(kind = SliceFailure.Kind.Validation, message = "Nothing to print"))
        assertEquals(3, preferences.reviewSliceCount, "failed")

        val cancelled = viewModel(review = prompter)
        cancelled.import()
        cancelled.onSliceClicked()
        cancelled.onBackClicked() // leaving cancels the running slice
        assertEquals(3, preferences.reviewSliceCount, "cancelled")
    }

    @Test
    fun `store review AC1 a slice that finishes while the app is in the background counts`() {
        val vm = viewModel(review = reviewPrompter())
        vm.import()
        vm.onSliceClicked()
        vm.onAppBackgrounded()
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        assertEquals(3, preferences.reviewSliceCount)
        assertFalse(vm.s.requestReview, "the prompt waits for a calm moment")
    }

    @Test
    fun `store review AC6b back from the preview to the plate fires and the flag is a one-shot`() {
        val vm = viewModel(review = reviewPrompter())
        vm.sliceToPreview()
        assertNotNull(vm.s.preview)
        assertFalse(vm.s.requestReview, "never on the preview")
        assertNull(preferences.reviewLastAskedAt)
        vm.onBackClicked()
        assertNull(vm.s.preview)
        assertTrue(vm.s.requestReview)
        assertEquals(clock, preferences.reviewLastAskedAt, "AC7: written when the flag is set")
        assertEquals("1.0.8", preferences.reviewLastAskedVersion)
        vm.onReviewRequestHandled()
        assertFalse(vm.s.requestReview)
    }

    @Test
    fun `store review AC6b an overlay or a failed slice in the session keeps the prompt for a later moment`() {
        var overlay = true
        val vm = viewModel(review = reviewPrompter(overlay = { overlay }))
        vm.sliceToPreview()
        vm.onBackClicked()
        assertFalse(vm.s.requestReview, "a paywall or sheet is showing")
        assertNull(preferences.reviewLastAskedAt)
        overlay = false
        vm.onSliceClicked()
        engine.complete(engine.requests.last().outputPath.also { Files.writeText(it, "G1 X1 E1\n") })
        vm.onBackClicked()
        assertTrue(vm.s.requestReview, "the next return to the plate")
    }

    @Test
    fun `store review AC4 a failed slice blocks the prompt for the session`() {
        val vm = viewModel(review = reviewPrompter())
        vm.import()
        vm.onSliceClicked()
        engine.fail(SliceFailure(kind = SliceFailure.Kind.Engine, message = "boom"))
        vm.onSliceClicked()
        engine.complete(engine.requests.last().outputPath.also { Files.writeText(it, "G1 X1 E1\n") })
        vm.onBackClicked()
        assertFalse(vm.s.requestReview)
    }

    // AC10
    @Test
    fun failureShowsDialog() {
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        engine.fail(SliceFailure(kind = SliceFailure.Kind.Validation, message = "Some objects are outside of the printable area"))
        assertEquals("Slicing failed", vm.s.dialog?.title)
        assertEquals("The model is outside the printable area.", vm.s.dialog?.message)
        assertNull(vm.s.progress)
        assertNotNull(vm.s.sliceButton)
    }

    // AC11
    @Test
    fun successShowsPreviewWithHaptic() {
        val vm = viewModel()
        val output = vm.sliceToPreview()
        assertEquals(1, vm.s.successHaptic)
        assertNotNull(vm.s.preview)
        assertEquals(output, vm.s.canvas.gcodePath)
        assertEquals(de.crysxd.pocketknife.canvas.ViewportInsets.Preview, vm.s.canvas.insets)
        assertNull(vm.s.sliceButton)
    }

    @Test
    fun `stopped AC1 the slice marker exists while the engine runs and every end deletes it`() {
        val vm = viewModel()
        vm.import()
        val id = repository.list().single().id
        assertTrue(repository.sliceRunningMarkers().isEmpty())

        vm.onSliceClicked()
        assertEquals(listOf(id), repository.sliceRunningMarkers().map { it.first }, "running")
        vm.onAppBackgrounded()
        assertEquals(1, repository.sliceRunningMarkers().size, "background slicing keeps it")
        vm.onAppForegrounded()
        vm.onCancelClicked()
        assertTrue(repository.sliceRunningMarkers().isEmpty(), "cancelled")

        vm.onSliceClicked()
        engine.fail(SliceFailure(kind = SliceFailure.Kind.Validation, message = "Some objects are outside of the printable area"))
        assertTrue(repository.sliceRunningMarkers().isEmpty(), "failed")

        vm.onDialogDismissed()
        vm.sliceToPreview()
        assertTrue(repository.sliceRunningMarkers().isEmpty(), "done")
    }

    // AC12
    @Test
    fun backgroundKillShowsDialogAndRestoresPlate() {
        val vm = viewModel()
        vm.import()
        val model = vm.modelPath
        vm.onSliceClicked()
        vm.onAppBackgrounded()
        val id = repository.list().single().id
        assertTrue(repository.isSlicingInterrupted(id))
        // Process dies here (no cleanup) → next launch:
        val next = EditorViewModel(projectId = id, repository = repository, profiles = profiles, engine = FakeEngine(), importFile = Files::copy, workDir = "$dir/work", ioDispatcher = dispatcher)
        viewModels += next
        assertEquals("Slicing was interrupted because the app was closed in the background.", next.s.dialog?.message)
        assertEquals(model, next.modelPath)
        assertNotNull(next.s.sliceButton)
        assertFalse(repository.isSlicingInterrupted(id))
    }

    @Test
    fun `dark-mode AC13 the canvas follows the resolved appearance`() {
        val dark = kotlinx.coroutines.flow.MutableStateFlow(true)
        val vm = viewModel(darkAppearance = dark)
        vm.import()
        assertTrue(vm.s.canvas.dark, "right from the first state")
        val camera = vm.s.canvas.cameraRequest
        dark.value = false
        assertFalse(vm.s.canvas.dark)
        assertEquals(camera, vm.s.canvas.cameraRequest, "no camera move")
    }

    @Test
    fun foregroundClearsInterruptedFlag() {
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        vm.onAppBackgrounded()
        vm.onAppForegrounded()
        assertFalse(repository.isSlicingInterrupted(repository.list().single().id))
    }

    // AC13
    @Test
    fun toolpathsLoadedShowLegend() {
        val vm = viewModel()
        vm.sliceToPreview()
        assertTrue(vm.s.preview!!.loading)
        vm.onCanvasEvent(
            CanvasEvent.ToolpathsLoaded(
                layerEnds = listOf(10, 25, 30),
                features = listOf(CanvasEvent.Feature("Outer wall", 0xFFFF7D38), CanvasEvent.Feature("Internal solid infill", 0xFF9654CC)),
            ),
        )
        val preview = vm.s.preview!!
        assertFalse(preview.loading)
        assertEquals(listOf("Outer wall", "Solid infill"), preview.legend.map { it.label })
    }

    // AC14
    @Test
    fun layerAndMoveSliders() {
        val vm = viewModel()
        vm.sliceToPreview()
        vm.onCanvasEvent(CanvasEvent.ToolpathsLoaded(layerEnds = listOf(10, 25, 30), features = emptyList()))
        with(vm.s.preview!!) {
            assertEquals(3, layer)
            assertEquals("3", layerLabel)
            assertEquals("of 3", layerCountLabel)
            assertEquals(5, moveCount)
            assertEquals("5/5", moveLabel)
        }
        assertEquals(30, vm.s.canvas.visibleMoves)

        vm.onLayerChanged(2)
        assertEquals(15, vm.s.preview!!.moveCount)
        assertEquals(15, vm.s.preview!!.move)
        assertEquals(25, vm.s.canvas.visibleMoves)

        vm.onMoveChanged(4)
        assertEquals("4/15", vm.s.preview!!.moveLabel)
        assertEquals(14, vm.s.canvas.visibleMoves)

        vm.onLayerChanged(1) // changing the layer resets moves to the end of the layer
        assertEquals(10, vm.s.preview!!.move)
        assertEquals(10, vm.s.canvas.visibleMoves)
    }

    // preview-performance AC2 to AC4
    @Test
    fun previewLayerWindow() {
        preferences.previewLayers = de.crysxd.pocketknife.core.PreviewLayers.Auto
        val vm = viewModel()
        vm.sliceToPreview()
        // Slow full frame (40 ms for 30 moves): 3 and 10 layers do not fit 20 ms, the busiest single layer (15 moves = 20 ms) does.
        vm.onCanvasEvent(CanvasEvent.ToolpathsLoaded(layerEnds = listOf(10, 25, 30), features = emptyList(), alwaysMoves = 0, fullFrameMs = 40.0))
        assertEquals(25, vm.s.canvas.windowFrom) // layers 1 and 2 as the model
        vm.onLayerChanged(2)
        assertEquals(10, vm.s.canvas.windowFrom)
        vm.onLayerChanged(1)
        assertEquals(0, vm.s.canvas.windowFrom)

        preferences.previewLayers = de.crysxd.pocketknife.core.PreviewLayers.All
        val all = viewModel()
        all.sliceToPreview()
        all.onCanvasEvent(CanvasEvent.ToolpathsLoaded(layerEnds = listOf(10, 25, 30), features = emptyList(), alwaysMoves = 0, fullFrameMs = 400.0))
        assertNull(all.s.canvas.windowFrom)
        preferences.previewLayers = de.crysxd.pocketknife.core.PreviewLayers.Auto
    }

    // preview-performance AC13: a GPU context loss shrinks the window now and is remembered for the next G-code of this app run
    @Test
    fun previewGpuLost() {
        preferences.previewLayers = de.crysxd.pocketknife.core.PreviewLayers.All
        preferences.previewGpuLost = false
        val ends = (1..400).map { it * 5000 } // 2M moves
        val vm = viewModel()
        vm.sliceToPreview()
        vm.onCanvasEvent(CanvasEvent.ToolpathsLoaded(layerEnds = ends, features = emptyList(), fullFrameMs = 0.9))
        assertNull(vm.s.canvas.windowFrom) // All: everything drawn
        vm.onCanvasEvent(CanvasEvent.GpuLost)
        assertTrue(preferences.previewGpuLost)
        assertEquals(ends[400 - 50 - 1], vm.s.canvas.windowFrom) // top 50 layers (250k moves) at the top layer

        val next = viewModel()
        next.sliceToPreview()
        next.onCanvasEvent(CanvasEvent.ToolpathsLoaded(layerEnds = ends, features = emptyList(), fullFrameMs = 0.9))
        assertEquals(ends[400 - 50 - 1], next.s.canvas.windowFrom) // remembered: window right away
        preferences.previewLayers = de.crysxd.pocketknife.core.PreviewLayers.Auto
        preferences.previewGpuLost = false
    }

    // AC14a: step buttons for layer and move
    @Test
    fun stepButtons() {
        val vm = viewModel()
        vm.sliceToPreview()
        vm.onCanvasEvent(CanvasEvent.ToolpathsLoaded(layerEnds = listOf(10, 25, 30), features = emptyList()))
        with(vm.s.preview!!) {
            assertFalse(layerUp.enabled) // at the top layer
            assertTrue(layerDown.enabled)
            assertTrue(movePrevious.enabled)
            assertFalse(moveNext.enabled) // at the end of the layer
        }
        vm.onLayerStepped(-1)
        assertEquals(2, vm.s.preview!!.layer)
        assertEquals(15, vm.s.preview!!.move)
        vm.onMoveStepped(-1)
        assertEquals(14, vm.s.preview!!.move)
        assertTrue(vm.s.canvas.nozzle) // move buttons scrub
        vm.onMoveStepped(+1)
        assertEquals(15, vm.s.preview!!.move)
        vm.onLayerStepped(-1)
        assertFalse(vm.s.canvas.nozzle) // layer change ends scrubbing
        assertFalse(vm.s.preview!!.layerDown.enabled)
        vm.onLayerStepped(-1) // clamped
        assertEquals(1, vm.s.preview!!.layer)
    }

    // AC14: scrubbing moves fades the other layers and shows the nozzle until the layer changes
    @Test
    fun scrubbingMovesFocusesLayer() {
        val vm = viewModel()
        vm.sliceToPreview()
        vm.onCanvasEvent(CanvasEvent.ToolpathsLoaded(layerEnds = listOf(10, 25, 30), features = emptyList()))
        assertNull(vm.s.canvas.focusFrom)
        assertFalse(vm.s.canvas.nozzle)
        vm.onLayerChanged(2)
        vm.onMoveChanged(4)
        assertEquals(10, vm.s.canvas.focusFrom)
        assertEquals(25, vm.s.canvas.focusTo)
        assertTrue(vm.s.canvas.nozzle)
        vm.onLayerChanged(3)
        assertNull(vm.s.canvas.focusFrom)
        assertFalse(vm.s.canvas.nozzle)
    }

    // AC11 (transition): preview builds up layer by layer, slider follows, touching a slider stops it
    @Test
    fun previewBuildsUpFromBottom() = runTest {
        val main = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(main)
        val vm = EditorViewModel(
            engine = engine,
            projectId = null,
            repository = repository,
            profiles = profiles,
            importFile = Files::copy,
            workDir = "$dir/work",
            ioDispatcher = main,
            timeSource = testScheduler.timeSource,
            revealDuration = 1800.milliseconds,
        ).also { viewModels += it }
        advanceUntilIdle()
        vm.import()
        advanceUntilIdle()
        vm.onSliceClicked()
        runCurrent()
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        advanceUntilIdle()

        vm.onCanvasEvent(CanvasEvent.ToolpathsLoaded(layerEnds = (1..100).map { it * 10 }, features = emptyList()))
        assertEquals(1, vm.s.preview!!.layer)
        assertEquals(10, vm.s.canvas.visibleMoves)
        advanceTimeBy(900)
        runCurrent()
        val mid = vm.s.preview!!.layer
        assertTrue(mid in 30..70, "mid-way layer was $mid")
        advanceUntilIdle()
        assertEquals(100, vm.s.preview!!.layer)
        assertEquals(1000, vm.s.canvas.visibleMoves)
    }

    // preview-performance AC6: no build-up when a layer window is active
    @Test
    fun previewWithWindowSkipsBuildUp() = runTest {
        val main = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(main)
        val vm = EditorViewModel(
            engine = engine,
            projectId = null,
            repository = repository,
            profiles = profiles,
            importFile = Files::copy,
            workDir = "$dir/work",
            ioDispatcher = main,
            timeSource = testScheduler.timeSource,
            revealDuration = 1800.milliseconds,
        ).also { viewModels += it }
        advanceUntilIdle()
        vm.import()
        advanceUntilIdle()
        vm.onSliceClicked()
        runCurrent()
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        advanceUntilIdle()

        // 500 ms for 1000 moves: Auto picks a window.
        vm.onCanvasEvent(CanvasEvent.ToolpathsLoaded(layerEnds = (1..100).map { it * 10 }, features = emptyList(), fullFrameMs = 500.0))
        assertEquals(100, vm.s.preview!!.layer) // straight to the top, no build-up
        assertEquals(1000, vm.s.canvas.visibleMoves)
    }

    @Test
    fun touchingSliderStopsBuildUp() = runTest {
        val main = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(main)
        val vm = EditorViewModel(
            engine = engine,
            projectId = null,
            repository = repository,
            profiles = profiles,
            importFile = Files::copy,
            workDir = "$dir/work",
            ioDispatcher = main,
            timeSource = testScheduler.timeSource,
            revealDuration = 1800.milliseconds,
        ).also { viewModels += it }
        advanceUntilIdle()
        vm.import()
        advanceUntilIdle()
        vm.onSliceClicked()
        runCurrent()
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        advanceUntilIdle()
        vm.onCanvasEvent(CanvasEvent.ToolpathsLoaded(layerEnds = (1..100).map { it * 10 }, features = emptyList()))
        advanceTimeBy(300)
        vm.onLayerChanged(5)
        advanceUntilIdle()
        assertEquals(5, vm.s.preview!!.layer)
    }

    // AC15
    @Test
    fun statsAndPrintShares() {
        val vm = viewModel()
        vm.sliceToPreview()
        assertEquals("2h 14m", vm.s.preview!!.time)
        assertEquals("38 g · Generic PLA", vm.s.preview!!.material)
        vm.onPrintClicked()
        val job = printSheet.jobs.single()
        assertEquals("cube - Plate 1", job.fileBaseName)
        assertTrue(Files.exists(job.gcodePath))
        assertEquals(2 * 3600L + 14 * 60, job.timeSeconds)
    }

    // AC17
    @Test
    fun backButtonLeavesPreview() {
        val vm = viewModel()
        assertNotNull(vm.s.backButton) // projects AC17: always shown
        val output = vm.sliceToPreview()
        vm.onBackClicked()
        assertNull(vm.s.preview)
        assertNotNull(vm.s.backButton)
        assertNull(vm.s.canvas.gcodePath)
        assertEquals(true, vm.s.sliceButton?.enabled)
        assertFalse(Files.exists(output))
    }

    // AC16
    @Test
    fun plateChangeLeavesPreview() {
        val vm = viewModel()
        vm.sliceToPreview()
        vm.onTabClicked(Tab.Slice) // the Preview tab keeps showing the preview
        assertNotNull(vm.s.preview)
        vm.import(name = "other.stl")
        assertNull(vm.s.preview)
        assertNull(vm.s.canvas.gcodePath)
        assertEquals(true, vm.s.sliceButton?.enabled)
    }

    // AC18
    @Test
    fun tabsOpenAndCloseSheets() {
        val vm = viewModel()
        vm.onTabClicked(Tab.Filaments)
        assertEquals(Tab.Filaments, vm.s.sheet?.tab)
        assertTrue(vm.s.sheet!!.expanded) // opens full height
        assertEquals(Tab.Filaments, vm.s.navBar!!.chips.single { it.selected }.tab)
        vm.onSheetExpandedChanged(false)
        assertFalse(vm.s.sheet!!.expanded)
        vm.onTabClicked(Tab.Filaments) // active tab closes
        assertNull(vm.s.sheet)

        vm.onTabClicked(Tab.Settings)
        vm.onCanvasEvent(CanvasEvent.Tap) // canvas tap closes
        assertNull(vm.s.sheet)

        vm.onTabClicked(Tab.Printer)
        vm.onTabClicked(Tab.Slice)
        assertNull(vm.s.sheet)
    }

    // AC18a
    @Test
    fun sheetsShowTheResolvedProfiles() {
        val vm = viewModel()
        vm.onTabClicked(Tab.Printer)
        val printer = vm.s.sheet!!
        assertEquals("Printer", printer.title)
        assertNull(printer.sectionTitle)
        assertEquals("Voron 2.4 350", printer.rows.single { it.selected }.title)
        assertEquals("0.4 nozzle · 350 × 350 × 325 mm", printer.rows.first().subtitle)
        vm.onTabClicked(Tab.Filaments)
        // The Filaments sheet is rendered from FilamentsViewModel; the editor only knows tab and title.
        assertEquals("Filaments", vm.s.sheet!!.title)
        assertTrue(vm.s.sheet!!.rows.isEmpty())
        assertEquals("Generic PLA", vm.filamentName())
        vm.onTabClicked(Tab.Settings)
        // The Settings sheet is rendered from PrintsViewModel; the editor only knows tab and title.
        assertEquals(Strings.SHEET_SETTINGS, vm.s.sheet!!.title)
        assertTrue(vm.s.sheet!!.rows.isEmpty())
        assertEquals("0.20mm Standard", vm.printName())
    }

    // profiles AC11: the canvas bed is the bounding box of the resolved printable_area
    @Test
    fun canvasBedComesFromPrintableArea() {
        val vm = viewModel()
        assertEquals(de.crysxd.pocketknife.canvas.Bed(width = 350.0, depth = 350.0, height = 325.0), vm.s.canvas.bed)
    }

    // profiles AC9 / AC10 / AC15: a v1 project with an unknown mock id falls back, warns, slices with the real config and stores the fix
    @Test
    fun profilesAC9V1ProjectFallsBackWarnsAndIsRewrittenOnSlice() {
        val folder = "$dir/projects/old"
        Files.mkdirs("$folder/objects")
        TestFiles.write("$folder/objects/o.stl", TestFiles.boxStl(x = 20f, y = 20f, z = 20f))
        Files.writeText(
            "$folder/project.json",
            """{"formatVersion":1,"id":"old","name":"old","createdAt":1,"modifiedAt":2,"printerId":"voron24","processId":"standard",
              |"filamentIds":["pla"],"objects":[{"id":"o","name":"o","meshFile":"objects/o.stl"}]}""".trimMargin(),
        )
        val vm = viewModel(projectId = "old")
        assertEquals(Strings.PROFILE_FALLBACK, vm.s.toast?.message)
        assertEquals(listOf("Voron 2.4 350", "Generic PLA", "0.20mm Standard"), listOf(vm.printerName(), vm.filamentName(), vm.printName()))
        vm.onSliceClicked()
        assertNotNull(engine.requests.single().configPath)
        val stored = assertNotNull(repository.load("old"))
        assertEquals(3, stored.formatVersion)
        assertTrue(stored.printerId.isNotEmpty() && stored.printerId != "voron24", "the real printer id is stored: ${stored.printerId}")
        assertEquals("Voron 2.4 350", stored.profileNames.printer)
        assertNotNull(repository.loadSnapshots("old"), "profiles.json written on the first slice")
    }

    // AC20a: cube button opens camera views; picking one requests the camera move and closes the list
    @Test
    fun cameraViews() {
        val vm = viewModel()
        assertFalse(vm.s.views.open)
        assertTrue(vm.s.views.options.isEmpty())
        vm.onViewsToggled()
        assertEquals(listOf("Top", "Front", "Right", "Back", "Left", "Bottom"), vm.s.views.options.map { it.label })
        vm.onViewPicked(CameraView.Front)
        assertFalse(vm.s.views.open)
        assertEquals(CameraRequest(view = CameraView.Front, id = 1), vm.s.canvas.cameraRequest)
        vm.onViewsToggled()
        vm.onViewPicked(CameraView.Front) // same view again → new request
        assertEquals(2, vm.s.canvas.cameraRequest?.id)
        vm.onViewsToggled()
        vm.onCanvasEvent(CanvasEvent.Tap) // canvas tap closes the list
        assertFalse(vm.s.views.open)
    }

    // AC19
    @Test
    fun chipsShowProfiles() {
        val vm = viewModel()
        assertEquals(listOf("Voron 2.4 350", "Generic PLA", "0.20mm Standard"), listOf(vm.printerName(), vm.filamentName(), vm.printName()))
        assertEquals(0xFFFF9A4D, vm.filamentColor())
    }

    // ---- Background slicing --------------------------------------

    // bg AC1
    @Test
    fun bgAC1ExplainerThenSystemPromptThenSlice() {
        background.notificationsEnabled = false
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        val explainer = assertNotNull(vm.s.notificationExplainer)
        assertEquals("Slice in the background", explainer.title)
        assertEquals(listOf(ExplainerIcon.Phone, ExplainerIcon.Bell, ExplainerIcon.Shield), explainer.bullets.map { it.icon })
        assertEquals("Benchy test plate is ready to print.", explainer.previewText)
        assertFalse(vm.s.notificationPermissionRequest)
        assertTrue(engine.requests.isEmpty())
        vm.onSliceClicked() // second tap while the sheet is up does nothing
        assertTrue(engine.requests.isEmpty())

        vm.onNotificationExplainerAllowClicked()
        assertNull(vm.s.notificationExplainer)
        assertTrue(vm.s.notificationPermissionRequest)
        assertTrue(engine.requests.isEmpty(), "slice waits for the system prompt")

        vm.onNotificationPermissionResult(granted = false)
        assertFalse(vm.s.notificationPermissionRequest)
        assertEquals(1, engine.requests.size)
        assertNotNull(vm.s.progress)
        assertTrue(preferences.notificationPromptAnswered)
    }

    // bg AC1: answered system prompt → never again
    @Test
    fun bgAC1NoExplainerAfterSystemPromptWasAnswered() {
        background.notificationsEnabled = false
        preferences.notificationPromptAnswered = true
        preferences.notificationExplainerShownAt = 0
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        assertNull(vm.s.notificationExplainer)
        assertEquals(1, engine.requests.size)
    }

    // bg AC1b: "Not now" / dismiss → quiet notifications, slice starts, asked again after 14 days
    @Test
    fun bgAC1bNotNowSlicesAndAsksAgainAfter14Days() {
        background.notificationsEnabled = false
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        vm.onNotificationExplainerDismissed()
        assertNull(vm.s.notificationExplainer)
        assertFalse(vm.s.notificationPermissionRequest)
        assertEquals(1, background.quietRequested)
        assertEquals(1, engine.requests.size)
        vm.onCancelClicked()

        clock += 13L * 24 * 60 * 60 * 1000
        vm.onSliceClicked()
        assertNull(vm.s.notificationExplainer, "not again within 14 days")
        assertEquals(2, engine.requests.size)
        vm.onCancelClicked()

        clock += 1L * 24 * 60 * 60 * 1000
        vm.onSliceClicked()
        assertNotNull(vm.s.notificationExplainer, "again after 14 days")
        assertEquals(2, engine.requests.size)
    }

    // bg AC1 (Android < 13 / already allowed)
    @Test
    fun bgAC1NoExplainerWhenNotificationsEnabled() {
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        assertNull(vm.s.notificationExplainer)
        assertEquals(1, engine.requests.size)
        assertNull(preferences.notificationExplainerShownAt)
    }

    // bg AC3 + AC4
    @Test
    fun bgAC3EverySliceStartsBackgroundWorkWithProgress() {
        val vm = viewModel()
        vm.import(name = "benchy.stl")
        vm.onSliceClicked()
        assertTrue(background.running)
        assertEquals("Slicing benchy", background.title)
        assertEquals("Preparing", background.subtitle)
        engine.progress(percent = 40, stage = "Generating support material")
        assertEquals("Generating supports", background.subtitle)
        assertEquals(vm.s.progress!!.fraction, background.fraction)
    }

    // bg AC6
    @Test
    fun bgAC6SystemCancelEqualsInAppCancel() {
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        vm.onAppBackgrounded()
        background.onCancelled!!.invoke()
        assertEquals(1, engine.cancelled)
        assertNull(vm.s.progress)
        assertNotNull(vm.s.sliceButton)
        assertNull(vm.s.dialog)
        assertFalse(background.running)
        assertEquals(listOf<Any?>(null), background.notifications)
    }

    // bg AC7
    @Test
    fun bgAC7DoneInBackgroundNotifies() {
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        vm.onAppBackgrounded()
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        assertNotNull(vm.s.preview)
        assertFalse(background.running)
        val notification = background.notifications.single()!!
        assertEquals("Slicing finished", notification.title)
        assertEquals("cube is ready to print.", notification.text)
    }

    // bg AC7
    @Test
    fun bgAC7DoneInForegroundDoesNotNotify() {
        val vm = viewModel()
        vm.sliceToPreview()
        assertFalse(background.running)
        assertEquals(listOf<Any?>(null), background.notifications)
    }

    // bg AC8
    @Test
    fun bgAC8FailureInBackgroundNotifiesAndShowsDialog() {
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        vm.onAppBackgrounded()
        engine.fail(SliceFailure(kind = SliceFailure.Kind.Validation, message = "Nothing to print"))
        assertEquals("Slicing failed", background.notifications.single()?.title)
        assertEquals("Slicing failed", vm.s.dialog?.title)
        assertFalse(background.running)
    }

    // bg AC9
    @Test
    fun bgAC9BuildUpWaitsUntilVisible() = runTest {
        val main = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(main)
        val vm = EditorViewModel(
            engine = engine,
            projectId = null,
            repository = repository,
            profiles = profiles,
            importFile = Files::copy,
            workDir = "$dir/work",
            ioDispatcher = main,
            timeSource = testScheduler.timeSource,
            revealDuration = 1800.milliseconds,
            background = background,
            preferences = preferences,
        ).also { viewModels += it }
        advanceUntilIdle()
        vm.import()
        advanceUntilIdle()
        vm.onSliceClicked()
        runCurrent()
        vm.onAppBackgrounded()
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        advanceUntilIdle()
        vm.onCanvasEvent(CanvasEvent.ToolpathsLoaded(layerEnds = (1..100).map { it * 10 }, features = emptyList()))
        advanceTimeBy(5000)
        runCurrent()
        assertEquals(1, vm.s.preview!!.layer, "no build-up while hidden")

        vm.onAppForegrounded()
        advanceTimeBy(900)
        runCurrent()
        assertTrue(vm.s.preview!!.layer in 30..70)
        advanceUntilIdle()
        assertEquals(100, vm.s.preview!!.layer)
    }

    // bg AC10
    @Test
    fun bgAC10BackgroundWorkEndsOncePerSlice() {
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        vm.onCancelClicked()
        assertFalse(background.running)
        vm.onSliceClicked()
        assertTrue(background.running)
        vm.onTabClicked(Tab.Printer)
        assertFalse(background.running)
        assertEquals(2, background.started)
        assertEquals(2, background.finished)
    }

    // ---- Printers ------------------------------------------------------

    private fun addP2s(): String = kotlinx.coroutines.runBlocking {
        profiles.printers.createFromLibrary(de.crysxd.pocketknife.profiles.store.P2S).getOrThrow().id
    }

    private fun EditorViewModel.saveEditor(rowId: String, text: String) {
        val editor = printers.state.value.editor!!
        editor.onTextChanged(rowId = rowId, text = text)
        editor.onSave()
    }

    // printers AC1
    @Test
    fun printersAC1PickingAPrinterSwitchesTheProjectTheActivePrinterAndAnIncompatiblePrintPreset() {
        val vm = viewModel()
        vm.import()
        val voronPrint = repository.list().single().let { repository.load(it.id)!!.printProfileId }
        val second = addP2s()
        vm.onTabClicked(Tab.Printer)
        assertNotNull(vm.s.sheet)
        vm.printers.onPrinterPicked(second)
        assertNotNull(vm.s.sheet, "picking a printer keeps the sheet open")
        assertEquals("Bambu Lab P2S", vm.printerName())
        assertEquals(second, profiles.printers.activeId.value, "the global active printer follows")
        val stored = repository.load(repository.list().single().id)!!
        assertEquals(second, stored.printerId)
        assertNotEquals(voronPrint, stored.printProfileId, "a library preset of the old printer is replaced")
        assertTrue(stored.printProfileId.contains("BBL"), stored.printProfileId)
        assertEquals(stored.profileNames.printer, "Bambu Lab P2S")
        assertEquals(de.crysxd.pocketknife.canvas.Bed(width = 256.0, depth = 256.0, height = 256.0), vm.s.canvas.bed)
        assertTrue(vm.printers.state.value.rows.single { it.id == second }.selected)
        // A compatible print preset stays when the next printer is a copy of the same model.
        val copy = kotlinx.coroutines.runBlocking { profiles.printers.duplicate(second).getOrThrow().id }
        val before = stored.printProfileId
        vm.printers.onPrinterPicked(copy)
        assertEquals(before, repository.load(stored.id)!!.printProfileId)
    }

    // printers AC21 / AC24
    @Test
    fun printersAC21AC24EditingTheProjectsPrinterDropsTheResult() {
        val vm = viewModel()
        vm.sliceToPreview()
        assertTrue(vm.s.preview!!.printEnabled)
        val id = vm.printers.state.value.rows.single().id
        vm.printers.onEditClicked(id)
        vm.saveEditor(rowId = "z_offset", text = "0.2")
        // The result is dropped, back to the slice state (no stale banner).
        assertNull(vm.s.preview)
        assertNotNull(vm.s.sliceButton)
        // The edit reached the resolved config used by the next slice.
        vm.onSliceClicked()
        assertNotNull(vm.s.progress)
        assertEquals(2, engine.requests.size)
        // Done writes no profile (project-changes AC1): the change lives in the project.
        assertEquals("0.2", repository.load(repository.list().single().id)!!.changes.printer["z_offset"])
    }

    // printers AC24: no dimmed stale toolpaths; the canvas goes back to the model
    @Test
    fun printersAC24ChangedSettingsLeaveNoDimmedToolpaths() {
        val vm = viewModel()
        vm.sliceToPreview()
        vm.printers.onEditClicked(vm.printers.state.value.rows.single().id)
        vm.saveEditor(rowId = "z_offset", text = "0.2")
        assertFalse(vm.s.canvas.gcodeDimmed)
        assertNull(vm.s.preview)
    }

    // printers AC26
    @Test
    fun printersAC26GcodeFailureOpensTheErrorSheetAndEditOpensTheField() {
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        engine.fail(
            SliceFailure(
                kind = SliceFailure.Kind.Gcode,
                message = "Failed to generate G-code for invalid custom G-code.\n\nmachine_start_gcode Line 5: unknown variable layer_nm\nPlease check the custom G-code.",
                configKey = "machine_start_gcode",
            ),
        )
        val sheet = assertNotNull(vm.s.gcodeError)
        assertEquals("Printer G-code has an error", sheet.title)
        assertEquals("Line 5: unknown variable layer_nm", sheet.message)
        assertEquals("Edit Machine start G-code", sheet.editLabel)
        assertEquals("Close", sheet.closeLabel)
        assertNull(vm.s.dialog)
        assertNull(vm.s.progress)
        assertNotNull(vm.s.sliceButton)
        vm.onGcodeErrorEditClicked()
        assertNull(vm.s.gcodeError)
        val editor = assertNotNull(vm.printers.state.value.editor, "the printer editor opens")
        assertNotNull(editor.state.value.gcode, "with the G-code field open")
        // Close just dismisses.
        val vm2 = viewModel()
        vm2.import()
        vm2.onSliceClicked()
        engine.fail(SliceFailure(kind = SliceFailure.Kind.Gcode, message = "x", configKey = "machine_end_gcode"))
        assertNotNull(vm2.s.gcodeError)
        vm2.onGcodeErrorDismissed()
        assertNull(vm2.s.gcodeError)
    }

    @Test
    fun printersAC26GcodeFailureOfAnotherKeyShowsTheGenericDialog() {
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        engine.fail(SliceFailure(kind = SliceFailure.Kind.Gcode, message = "bad", configKey = "filament_start_gcode"))
        assertNull(vm.s.gcodeError)
        assertEquals("Slicing failed", vm.s.dialog?.title)
    }

    @Test
    fun printersAC24SelectingAnotherPrinterAlsoDropsTheResult() {
        val vm = viewModel()
        vm.sliceToPreview()
        vm.printers.onPrinterPicked(addP2s())
        assertNull(vm.s.preview)
        // project-changes AC6: the pencil on a printer the project does not use makes it the project's printer first.
        val vm2 = viewModel()
        vm2.sliceToPreview()
        val other = addP2s()
        vm2.printers.onEditClicked(other)
        assertNull(vm2.s.preview)
        assertTrue(vm2.printers.state.value.rows.single { it.id == other }.selected)
        assertNotNull(vm2.printers.state.value.editor)
    }

    // printers AC21: a running slice is cancelled first
    @Test
    fun printersAC21EditingTheProjectsPrinterCancelsARunningSlice() {
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        assertNotNull(vm.s.progress)
        vm.printers.onEditClicked(vm.printers.state.value.rows.single().id)
        vm.saveEditor(rowId = "z_offset", text = "0.2")
        assertNull(vm.s.progress)
        assertTrue(vm.s.sliceButton!!.enabled)
        assertTrue(engine.cancelled > 0 || vm.s.progress == null)
    }

    // printers AC25 + AC5 + carry-over f
    @Test
    fun printersAC25WithoutAPrinterTheChipOffersAddAndSliceIsDisabledUntilOneIsAdded() {
        val bare = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/bare-root", io = dispatcher, seedPrinter = false)
        val vm = EditorViewModel(
            threeMf = de.crysxd.pocketknife.feature.project.FakeThreeMf(),
            projectId = null,
            repository = repository,
            profiles = bare,
            engine = engine,
            importFile = Files::copy,
            workDir = "$dir/work-bare",
            ioDispatcher = dispatcher,
            revealDuration = Duration.ZERO,
            background = background,
            preferences = preferences,
            now = { clock },
        ).also { viewModels += it }
        // chip-navigation AC8: the bottom chips: accent Printer chip, the others disabled; a tap answers with a toast.
        val bar = vm.s.navBar!!
        assertEquals(listOf("No printer", "Filament", "Profile"), bar.chips.map { it.value })
        assertEquals(listOf("Tap to add one", "Needs a printer", "Needs a printer"), bar.chips.map { it.kicker })
        assertEquals(listOf(true, false, false), bar.chips.map { it.enabled })
        assertTrue(bar.chips[0].accent)
        vm.onTabClicked(Tab.Filaments)
        assertEquals("Add a printer", vm.s.toast?.message)
        assertNull(vm.s.sheet, "dimmed chips open nothing")
        vm.onToastExpired()
        vm.onTabClicked(Tab.Settings)
        assertEquals("Add a printer", vm.s.toast?.message)
        assertNull(vm.s.sheet, "dimmed chips open nothing")
        vm.onToastExpired()
        vm.onTabClicked(Tab.Printer)
        assertEquals("Not set up yet", vm.s.navBar!!.chips[0].kicker)
        vm.onTabClicked(Tab.Printer)
        // chip-navigation AC15: the same in the split view.
        vm.expand()
        for (tab in listOf(Tab.Filaments, Tab.Settings)) {
            vm.onTabClicked(tab)
            assertEquals("Add a printer", vm.s.toast?.message)
            assertNull(vm.s.sheet)
            vm.onToastExpired()
        }
        vm.onTabClicked(Tab.Printer)
        assertEquals(Tab.Printer, vm.s.sheet?.tab)
        assertNotNull(vm.printers.state.value.empty)
        vm.onTabClicked(Tab.Printer)
        vm.onWindowSizeChanged(widthDp = 400, heightDp = 900)
        assertNull(vm.s.hint, "no hint while the plate is empty (the empty card shows)")
        assertNotNull(vm.printers.state.value.empty, "AC5 empty state")
        // Settings without a printer: the empty state says to add one first; its button opens Add printer.
        val printsEmpty = assertNotNull(vm.prints.state.value.empty)
        assertEquals(Strings.Prints.EMPTY_NO_PRINTER_TITLE, printsEmpty.title)
        assertEquals(Strings.Printers.EMPTY_BUTTON, printsEmpty.primaryLabel)
        vm.prints.onAddClicked()
        assertEquals(Tab.Printer, vm.s.sheet?.tab)
        assertNotNull(vm.printers.state.value.add, "Settings' Add printer opens the printer add flow")
        vm.printers.onAddCancelled()
        vm.onTabClicked(Tab.Printer) // closes the sheet again
        vm.import()
        assertFalse(vm.s.sliceButton!!.enabled, "Slice is disabled without a printer")
        assertEquals(Strings.NO_PRINTER_HINT, vm.s.hint)
        assertFalse(vm.s.projectMenu!!.items.single { it.action == de.crysxd.pocketknife.feature.project.ProjectAction.Export }.enabled)
        vm.onTabClicked(Tab.Printer)
        assertEquals(Tab.Printer, vm.s.sheet?.tab)
        vm.printers.onAddClicked()
        assertNotNull(vm.printers.state.value.add, "the Printer tab's add opens the add flow")
        // Adding a printer: the project adopts it and Slice works.
        vm.printers.onGenericPicked()
        assertFalse(vm.s.navBar!!.chips[0].accent)
        assertEquals(Strings.CUSTOM_PRINTER_NAME, vm.printerName())
        assertTrue(vm.s.sliceButton!!.enabled)
        assertEquals(bare.printers.activeId.value, repository.load(repository.list().single().id)!!.printerId)
    }

    // ---- Filaments ----------------------------------------------------

    private val filamentRepo get() = profiles.filaments
    private val genericPetg = de.crysxd.pocketknife.profiles.library.LibraryRef(de.crysxd.pocketknife.profiles.library.LibraryKind.Filament, "OrcaFilamentLibrary", "Generic PETG @System")
    private val genericPetgId = de.crysxd.pocketknife.profiles.ProfileRef.formatPreset(genericPetg)
    private val bambuPlaId = de.crysxd.pocketknife.profiles.ProfileRef.formatPreset(de.crysxd.pocketknife.profiles.store.BAMBU_PLA)
    /** Adds a library filament through the add flow ("+") and returns the new user profile id (it is the project's filament then). */
    private fun EditorViewModel.addFilament(libId: String): String {
        filaments.onAddClicked()
        filaments.onAddRowPicked(libId)
        return filamentRepo.profiles.value.last().id
    }

    private val EditorViewModel.storedFilament get() = repository.load(repository.list().single().id)!!.filamentIds.single()

    // filaments AC3 + AC9
    @Test
    fun filamentsAC3AC9PickingAFilamentSwitchesTheProjectShowsItOnTheChipAndDropsTheResult() {
        val vm = viewModel()
        vm.sliceToPreview()
        // The library is reached through the add flow: the filament is added to the user list and becomes the project's.
        vm.filaments.onAddClicked()
        vm.filaments.onAddRowPicked(genericPetgId)
        val petgId = filamentRepo.profiles.value.single().id
        assertEquals(petgId, vm.storedFilament)
        assertEquals("Generic PETG", vm.filamentName())
        assertEquals(0xFF3D8BFFL, vm.filamentColor(), "PETG falls back to the type colour")
        assertEquals(petgId, filamentRepo.activeId.value, "last used seeds the next new project")
        assertNull(vm.s.preview, "the result is dropped")
        assertTrue(vm.filaments.state.value.rows.single { it.selected }.id == petgId)
        vm.onSliceClicked()
        engine.requests.last().let { request -> assertNotNull(request.configPath) }
        // The slice stats line shows the filament name.
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        assertTrue(vm.s.preview!!.material.endsWith("Generic PETG"), vm.s.preview!!.material)
        // Picking the filament it already has changes nothing.
        vm.filaments.onFilamentPicked(petgId)
        assertNotNull(vm.s.preview)
    }

    // filaments AC4 + chip-navigation: a filament added through "+" keeps the sheet open (it shows the new row); a pick from the list closes it
    @Test
    fun filamentsAC4AnAddedFilamentKeepsTheSheetOpenAPickClosesIt() {
        val vm = viewModel()
        vm.import()
        vm.onTabClicked(Tab.Filaments)
        val petgId = vm.addFilament(genericPetgId)
        assertEquals(petgId, vm.storedFilament)
        assertEquals(Tab.Filaments, vm.s.sheet?.tab, "the sheet stays open after an add")
        val secondId = vm.addFilament(genericPetgId)
        assertEquals(secondId, vm.storedFilament)
        assertEquals(Tab.Filaments, vm.s.sheet?.tab)
        vm.filaments.onFilamentPicked(petgId)
        assertEquals(petgId, vm.storedFilament)
        assertNull(vm.s.sheet, "a pick from the list closes the sheet")
    }

    // filaments: the lazy bed temperature work only runs while the Filaments sheet is open
    @Test
    fun filamentsTheListResolvesTemperaturesOnlyWhileTheFilamentsSheetIsOpen() {
        val vm = viewModel()
        vm.import()
        assertFalse(vm.filaments.state.value.resolving)
        vm.onTabClicked(Tab.Filaments)
        assertTrue(vm.filaments.state.value.rows.isNotEmpty())
        assertFalse(vm.filaments.state.value.resolving, "everything is resolved by the time the unconfined test dispatcher returns")
        assertTrue(vm.filaments.state.value.rows.none { it.subtitle.endsWith("–") })
    }

    // filaments AC9: a running slice is cancelled first
    @Test
    fun filamentsAC9PickingAFilamentCancelsARunningSlice() {
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        assertNotNull(vm.s.progress)
        val petg = vm.addFilament(genericPetgId)
        assertNull(vm.s.progress)
        assertNotNull(vm.s.sliceButton)
        assertEquals(petg, vm.storedFilament)
    }

    // filaments AC9 + project-changes AC1: Done keeps the filament and stores the change in the project; the next slice sees it
    @Test
    fun filamentsAC9EditingTheProjectsFilamentDropsTheResultAndReachesTheNextSlice() {
        val vm = viewModel()
        vm.import()
        val preset = de.crysxd.pocketknife.profiles.ProfileRef.formatPreset(de.crysxd.pocketknife.profiles.library.Library.SEED_FILAMENT)
        vm.filaments.onEditClicked(preset)
        vm.filaments.state.value.editor!!.onTextChanged(rowId = "price", text = "33")
        vm.filaments.state.value.editor!!.onSave()
        val stored = repository.load(repository.list().single().id)!!
        assertEquals(listOf(preset), stored.filamentIds, "no profile is created: the project keeps the preset")
        assertEquals("33", stored.changes.filament["filament_cost"])
        assertTrue(profiles.filaments.profiles.value.isEmpty())
        vm.onSliceClicked()
        val output = engine.requests.last().outputPath
        assertTrue(Files.readText(engine.requests.last().configPath!!)!!.contains("\"filament_cost\":\"33\""), "the change reaches the engine config")
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        assertNotNull(vm.s.preview)
        val other = kotlinx.coroutines.runBlocking { filamentRepo.createCustom().getOrThrow().id }
        // AC6 / AC9: the pencil on another filament asks about the unsaved changes first; Discard switches and opens the editor.
        vm.filaments.onEditClicked(other)
        assertNotNull(vm.filaments.state.value.switchPrompt)
        vm.filaments.onSwitchPromptPicked(SwitchAction.Discard)
        assertNotNull(vm.filaments.state.value.editor)
        assertNull(vm.s.preview)
        assertTrue(repository.load(repository.list().single().id)!!.changes.isEmpty)
    }

    // ---- multi-color slots (multi-color spec AC2 to AC7) ----

    private val EditorViewModel.stored get() = repository.load(repository.list().single().id)!!

    private fun newFilament() = kotlinx.coroutines.runBlocking { filamentRepo.createCustom().getOrThrow().id }

    /** A project with the filaments [ids] as slots 1..N (slot 1 picked, the others added through "Add color"). */
    private fun EditorViewModel.withSlots(vararg ids: String) {
        import()
        filaments.onFilamentPicked(ids.first())
        ids.drop(1).forEach { id ->
            filaments.onAddSlotClicked()
            filaments.onFilamentPicked(id)
        }
    }

    /** Re-opens the stored project with its objects' slots set (no editor intent sets them). */
    private fun EditorViewModel.reopenWithObjectSlots(vararg slots: Int): EditorViewModel {
        val project = stored
        val objects = slots.mapIndexed { i, slot ->
            (project.objects.getOrNull(i) ?: project.objects.first().copy(id = "extra$i", name = "Extra $i")).copy(filamentSlot = slot)
        }
        repository.save(project.withObjects(objects))
        return viewModel(projectId = project.id)
    }

    @Test
    fun multiColorAC2AddColorPicksANewSlotAndSelectsIt() {
        val vm = viewModel()
        val a = newFilament()
        val b = newFilament()
        vm.withSlots(a, b)
        assertEquals(listOf(a, b), vm.stored.filamentIds)
        val tray = vm.filaments.state.value.tray!!
        assertEquals(listOf("1", "2"), tray.pills.map { it.number })
        assertTrue(tray.pills[1].active, "the new slot is the active one")
        assertEquals("2", vm.filaments.state.value.rows.single { it.id == b }.slotBadges.single().number)
        assertNull(vm.s.preview)
    }

    @Test
    fun multiColorAC2APickIntoTheActiveSlotKeepsTheOthers() {
        val vm = viewModel()
        val a = newFilament()
        val b = newFilament()
        val c = newFilament()
        vm.withSlots(a, b)
        vm.filaments.onFilamentPicked(c)
        assertEquals(listOf(a, c), vm.stored.filamentIds, "the active slot 2 got the filament")
        vm.filaments.onSlotPillTapped(0)
        vm.filaments.onFilamentPicked(b)
        assertEquals(listOf(b, c), vm.stored.filamentIds)
    }

    @Test
    fun multiColorAC4ASlotColourIsOnlyTheDisplayColour() {
        val vm = viewModel()
        val a = newFilament()
        val b = newFilament()
        vm.withSlots(a, b)
        vm.filaments.onSlotPillTapped(1)
        vm.filaments.onActiveSlotColorClicked()
        vm.filaments.onSlotColorPicked(0xFFE5484DL)
        assertEquals(0xFFE5484DL, vm.stored.slotColors[1])
        assertTrue(vm.stored.changes.isEmpty, "no profile or project change")
        assertEquals(0xFFE5484DL, vm.filaments.state.value.tray!!.pills[1].color)
        vm.filaments.onFilamentPicked(a)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(0xFFE5484DL, vm.stored.slotColors[1], "the slot's own colour survives a filament change")
        val menu = run { vm.filaments.onActiveSlotColorClicked(); vm.filaments.state.value.tray!!.menu!! }
        assertEquals("Use filament color", menu.resetLabel)
        vm.filaments.onSlotColorReset()
        dispatcher.scheduler.advanceUntilIdle()
        assertNotEquals(0xFFE5484DL, vm.stored.slotColors[1], "reset: the filament's own colour")
        vm.filaments.onActiveSlotColorClicked()
        assertNull(vm.filaments.state.value.tray!!.menu!!.resetLabel, "no override, no reset")
    }

    @Test
    fun multiColorPreviewUsesTheSlotColourNotTheFilamentColour() {
        val vm = twoSlotsWithParts()
        vm.filaments.onSlotPillTapped(1)
        vm.filaments.onActiveSlotColorClicked()
        vm.filaments.onSlotColorPicked(0xFFE5484DL)
        dispatcher.scheduler.advanceUntilIdle()
        vm.sliceAndComplete(filaments = listOf(usage(1, 14.0, 4000.0), usage(2, 21.0, 7000.0)), changes = 46)
        vm.toolpathsLoaded(tools = listOf(0, 1))
        vm.onColorModeSelected(byFilament = true)
        assertEquals(0xFFE5484DL, vm.s.canvas.toolColors!![1], "tool colour = the slot's colour")
        assertEquals(0xFFE5484DL, vm.s.preview!!.legend[1].color, "legend swatch = the slot's colour")
    }

    // multi-color AC9 as replaced by chip-navigation AC2: count, materials, a dot per slot
    @Test
    fun multiColorAC9FilamentChipFollowsTheSlotsAndMaterialTypes() {
        fun EditorViewModel.chip() = state.value.navBar!!.chips[1]
        val mixed = viewModel()
        val petg = kotlinx.coroutines.runBlocking { filamentRepo.createCustomOfType("PETG").getOrThrow().id }
        mixed.withSlots(newFilament(), petg)
        assertEquals("2 Filaments", mixed.chip().value)
        assertEquals("PLA, PETG", mixed.chip().kicker)
        assertEquals(2, mixed.chip().slotDots.size)
        assertNull(mixed.chip().more)
        val many = viewModel()
        many.withSlots(newFilament(), newFilament(), newFilament(), newFilament(), newFilament())
        assertEquals("5 Filaments", many.chip().value)
        assertEquals("PLA", many.chip().kicker)
        assertEquals(4, many.chip().slotDots.size)
        assertEquals("+1", many.chip().more)
    }

    @Test
    fun multiColorAC5MoveSwapsSlotsAndPartsFollow() {
        val a = newFilament()
        val b = newFilament()
        val first = viewModel()
        first.withSlots(a, b)
        first.filaments.onSlotPillTapped(0)
        first.filaments.onActiveSlotColorClicked()
        first.filaments.onSlotColorPicked(0xFFE5484DL)
        val vm = first.reopenWithObjectSlots(1)
        vm.filaments.onSlotPillTapped(0)
        vm.filaments.onActiveSlotMoved(1)
        assertEquals(listOf(b, a), vm.stored.filamentIds)
        assertEquals(1, vm.filaments.state.value.tray!!.pills.single { it.active }.index, "the moved slot stays the active one")
        assertEquals(0, vm.stored.objects.single().filamentSlot, "the object still prints with its filament, now slot 1")
        assertEquals(0xFFE5484DL, vm.stored.slotColors[1], "the colour moved with its slot")
    }

    @Test
    fun multiColorAC6RemoveMovesPartsToTheReplacementAndShiftsTheRest() {
        val a = newFilament()
        val b = newFilament()
        val c = newFilament()
        val first = viewModel()
        first.withSlots(a, b, c)
        val vm = first.reopenWithObjectSlots(1, 2)
        vm.filaments.onSlotPillTapped(1)
        vm.filaments.onActiveSlotRemoveClicked()
        vm.filaments.onSlotRemoveReplacementPicked(0)
        assertEquals(listOf(a, c), vm.stored.filamentIds)
        assertEquals(listOf(0, 1), vm.stored.objects.map { it.filamentSlot }, "removed slot's object to the replacement, higher slot shifted down")
        assertEquals(0, vm.filaments.state.value.tray!!.pills.single { it.active }.index)
    }

    @Test
    fun `AC6 undo restores the slot and its colour and parts and active slot`() {
        val a = newFilament()
        val b = newFilament()
        val c = newFilament()
        val first = viewModel()
        first.withSlots(a, b, c)
        first.filaments.onSlotPillTapped(1)
        first.filaments.onActiveSlotColorClicked()
        first.filaments.onSlotColorPicked(0xFFE5484DL)
        val vm = first.reopenWithObjectSlots(1, 2)
        val colorsBefore = vm.stored.slotColors
        vm.filaments.onSlotPillTapped(1)
        vm.filaments.onActiveSlotRemoveClicked()
        vm.filaments.onSlotRemoveReplacementPicked(0)
        assertEquals(listOf(a, c), vm.stored.filamentIds)
        assertEquals(listOf(0, 1), vm.stored.objects.map { it.filamentSlot })
        assertEquals("Undo", vm.filaments.state.value.toast!!.actionLabel)
        vm.filaments.onUndoDelete()
        assertEquals(listOf(a, b, c), vm.stored.filamentIds, "the slot is back at its index with its filament")
        assertEquals(colorsBefore, vm.stored.slotColors, "its colour override came back")
        assertEquals(0xFFE5484DL, vm.stored.slotColors[1])
        assertEquals(listOf(1, 2), vm.stored.objects.map { it.filamentSlot }, "the parts that used it print with it again")
        assertEquals(1, vm.filaments.state.value.tray!!.pills.single { it.active }.index, "the slot is the active one again")
    }

    @Test
    fun `AC6 picking a higher slot remaps parts and filament change items to its shifted index and undo restores both`() {
        val a = newFilament()
        val b = newFilament()
        val c = newFilament()
        val d = newFilament()
        val first = viewModel()
        first.withSlots(a, b, c, d)
        val vm = first.reopenWithObjectSlots(1, 2, 3, 0)
        val project = vm.stored
        repository.save(project.withLayerItems(listOf(LayerItem(id = "fc", printZ = 1.0, type = LayerItemType.FilamentChange, slot = 1))))
        val reopened = viewModel(projectId = project.id)
        reopened.filaments.onSlotPillTapped(1)
        reopened.filaments.onActiveSlotRemoveClicked()
        assertEquals(listOf(0, 2, 3), reopened.filaments.state.value.tray!!.removePicker!!.rows.map { it.slot })
        reopened.filaments.onSlotRemoveReplacementPicked(3)
        assertEquals(listOf(a, c, d), reopened.stored.filamentIds)
        assertEquals(listOf(2, 1, 2, 0), reopened.stored.objects.map { it.filamentSlot }, "slot 2 -> d (now index 2), c shifted to 1, d shifted to 2")
        assertEquals(2, reopened.stored.layerItems.single().slot, "the filament change follows")
        assertEquals(2, reopened.filaments.state.value.tray!!.pills.single { it.active }.index)
        reopened.filaments.onUndoDelete()
        assertEquals(listOf(a, b, c, d), reopened.stored.filamentIds)
        assertEquals(listOf(1, 2, 3, 0), reopened.stored.objects.map { it.filamentSlot })
        assertEquals(1, reopened.stored.layerItems.single().slot)
    }

    @Test
    fun `AC6 remove on a slot nothing uses removes at once`() {
        val a = newFilament()
        val b = newFilament()
        val c = newFilament()
        val first = viewModel()
        first.withSlots(a, b, c)
        val vm = first.reopenWithObjectSlots(0, 2)
        vm.filaments.onSlotPillTapped(1)
        vm.filaments.onActiveSlotRemoveClicked()
        assertNull(vm.filaments.state.value.tray!!.removePicker)
        assertEquals(listOf(a, c), vm.stored.filamentIds)
        assertEquals(listOf(0, 1), vm.stored.objects.map { it.filamentSlot })
        assertEquals("Slot 2 removed", vm.filaments.state.value.toast!!.message)
    }

    @Test
    fun multiColorAC7MaxSlotsAreEnforcedByTheEditor() {
        val vm = viewModel()
        val a = newFilament()
        vm.withSlots(a)
        repeat(23) {
            vm.filaments.onAddSlotClicked()
            vm.filaments.onFilamentPicked(a)
        }
        assertEquals(24, vm.stored.filamentIds.size)
        assertNull(vm.filaments.state.value.tray!!.addLabel, "Add color is hidden at 24 slots")
        vm.filaments.onAddSlotClicked()
        assertEquals(24, vm.stored.filamentIds.size)
    }

    private val EditorViewModel.storedPrint get() = repository.load(repository.list().single().id)!!.printProfileId

    private fun EditorViewModel.sliceDone() {
        onSliceClicked()
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
    }

    // print-settings AC3: picking a print profile changes the project's profile and drops the previous result
    @Test
    fun printsAC3PickingAPrintProfileFollowsAndDropsTheResult() {
        val vm = viewModel()
        vm.import()
        vm.sliceDone()
        assertNotNull(vm.s.preview)
        val custom = kotlinx.coroutines.runBlocking { profiles.prints.createCustom().getOrThrow().id }
        vm.onTabClicked(Tab.Settings)
        assertNotNull(vm.s.sheet)
        vm.prints.onPrintProfilePicked(custom)
        assertNotNull(vm.s.sheet, "picking a process keeps the sheet open")
        assertEquals(custom, vm.storedPrint)
        assertEquals("Custom print profile", vm.printName())
        assertNull(vm.s.preview)
    }

    // print-settings AC8 / AC5: editing the active profile marks the result stale, deleting it falls back to the printer's default
    @Test
    fun printsAC8EditingAndDeletingTheProjectsPrintProfileFollows() {
        val vm = viewModel()
        vm.import()
        val custom = kotlinx.coroutines.runBlocking { profiles.prints.createCustom().getOrThrow().id }
        vm.prints.onPrintProfilePicked(custom)
        vm.sliceDone()
        assertNotNull(vm.s.preview)
        vm.prints.onEditClicked(custom)
        vm.prints.state.value.editor!!.onTextChanged(rowId = "name", text = "Fast")
        vm.prints.state.value.editor!!.onSave()
        assertEquals("Fast", vm.printName(), "the chip shows the edited name")
        assertNull(vm.s.preview, "AC8: editing the active profile drops the result")
        vm.prints.onMenuActionPicked(custom, de.crysxd.pocketknife.feature.prints.PrintMenuAction.Delete)
        assertEquals("0.20mm Standard", vm.printName(), "AC5: the printer's default library profile takes over")
        assertTrue(vm.storedPrint.startsWith("lib:"))
    }

    // print-settings AC7: the switch lands on the user's unchanged copy of the preset, not the bare preset (no twin row)
    @Test
    fun printAC7TheSwitchPicksTheUsersUnchangedCopyOfThePreset() {
        val vm = viewModel()
        vm.import()
        val p2s = addP2s()
        val copies = kotlinx.coroutines.runBlocking { profiles.prints.addLibraryPresetsFor(p2s).getOrThrow() }
        vm.printers.onPrinterPicked(p2s)
        val picked = copies.single { it.id == vm.storedPrint }
        assertEquals(0, picked.overrideCount)
        assertEquals(1, vm.prints.state.value.rows.count { it.name.startsWith("0.20mm Standard") }, "one 0.20mm Standard row")
    }

    // print-settings AC7: a printer without library print profiles takes a user profile that fits, not the seed (like Orca)
    @Test
    fun printAC7APrinterWithoutLibraryProfilesTakesAFittingUserProfile() {
        val vm = viewModel()
        vm.import()
        assertTrue(vm.storedPrint.startsWith("lib:"))
        val (custom, parts) = kotlinx.coroutines.runBlocking {
            // Like Orca's exported "Voron Parts": no compatible_printers, so it fits every printer.
            val parts = profiles.prints.createCustom().getOrThrow()
            profiles.prints.update(parts.id, de.crysxd.pocketknife.profiles.store.ProfileChange.values(mapOf("compatible_printers" to "", "compatible_printers_condition" to ""))).getOrThrow()
            profiles.printers.createCustom().getOrThrow().id to parts
        }
        vm.printers.onPrinterPicked(custom)
        assertEquals(parts.id, vm.storedPrint)
        assertEquals(listOf(parts.id), vm.prints.state.value.rows.map { it.id }, "no seed row")
    }

    // Orca "Voron 0.2" case: the project still runs on the bare seed (a Custom preset fits a custom printer, so nothing switches)
    @Test
    fun printAC7ACustomPrinterReplacesTheBareSeedWithAFittingUserProfile() {
        val vm = viewModel()
        vm.import()
        val (custom, parts) = kotlinx.coroutines.runBlocking {
            val parts = profiles.prints.createCustom().getOrThrow()
            profiles.prints.update(parts.id, de.crysxd.pocketknife.profiles.store.ProfileChange.values(mapOf("compatible_printers" to "", "compatible_printers_condition" to ""))).getOrThrow()
            profiles.printers.createCustom().getOrThrow().id to parts
        }
        vm.printers.onPrinterPicked(custom)
        vm.prints.onPrintProfilePicked(de.crysxd.pocketknife.profiles.ProfileRef.formatPreset(de.crysxd.pocketknife.profiles.library.Library.SEED_PRINT))
        vm.printers.onPrinterPicked(vm.printers.state.value.rows.first { it.id != custom }.id)
        vm.printers.onPrinterPicked(custom)
        assertEquals(parts.id, vm.storedPrint)
    }

    // filaments AC8 + printers AC1: one pass, saved once; no toast
    @Test
    fun filamentsAC8AnIncompatibleFilamentSwitchesAndACompatibleOneStays() {
        val vm = viewModel()
        vm.import()
        val voron = vm.printers.state.value.rows.single().id
        val p2s = addP2s()
        vm.printers.onPrinterPicked(p2s)
        assertEquals(de.crysxd.pocketknife.profiles.ProfileRef.formatPreset(de.crysxd.pocketknife.profiles.library.Library.SEED_FILAMENT), vm.storedFilament)
        vm.addFilament(bambuPlaId)
        assertEquals("Bambu PLA Basic", vm.filamentName())
        vm.printers.onPrinterPicked(voron)
        val stored = repository.load(repository.list().single().id)!!
        assertEquals(voron, stored.printerId)
        val newFilament = de.crysxd.pocketknife.profiles.ProfileRef.parsePreset(stored.filamentIds.single())!!
        assertTrue(newFilament != de.crysxd.pocketknife.profiles.store.BAMBU_PLA)
        assertTrue(newFilament in kotlinx.coroutines.runBlocking { filamentRepo.compatibleLibraryRefs(voron).getOrThrow() }, "the new filament is compatible with the Voron")
        assertEquals(newFilament.name.substringBefore(" @"), vm.filamentName())
        // Same type (PLA) first.
        val table = sharedTestLibraryTable()
        assertEquals("PLA", table.summary(table.indexOf(newFilament)!!, "filament_type"))
        // A compatible filament stays when the printer changes back.
        vm.printers.onPrinterPicked(p2s)
        assertEquals(newFilament.name.substringBefore(" @"), vm.filamentName(), "the filament stays")
    }

    private fun sharedTestLibraryTable() = de.crysxd.pocketknife.profiles.sharedTestLibrary.presets().getOrThrow()

    // filaments AC8: custom filaments never switch
    @Test
    fun filamentsAC8ACustomFilamentNeverSwitches() {
        val vm = viewModel()
        vm.import()
        val custom = kotlinx.coroutines.runBlocking { filamentRepo.createCustom().getOrThrow().id }
        vm.filaments.onFilamentPicked(custom)
        vm.printers.onPrinterPicked(addP2s())
        assertEquals(custom, vm.storedFilament)
        assertEquals("My PLA", vm.filamentName())
    }

    // filaments AC6: deleting the project's filament makes it Generic PLA
    @Test
    fun filamentsAC6DeletingTheProjectsFilamentSwitchesToGenericPla() {
        val vm = viewModel()
        vm.import()
        val custom = kotlinx.coroutines.runBlocking { filamentRepo.createCustom().getOrThrow().id }
        vm.filaments.onFilamentPicked(custom)
        assertEquals(custom, vm.storedFilament)
        vm.filaments.onMenuActionPicked(custom, de.crysxd.pocketknife.feature.filaments.FilamentMenuAction.Delete)
        assertEquals(de.crysxd.pocketknife.profiles.ProfileRef.formatPreset(de.crysxd.pocketknife.profiles.library.Library.SEED_FILAMENT), vm.storedFilament)
        assertEquals("Generic PLA", vm.filamentName())
        vm.filaments.onUndoDelete()
        assertEquals(custom, vm.storedFilament, "undo brings the filament back and makes it the project's again")
    }

    // filaments edge case: a project whose filament no longer exists (and has no snapshot) opens with Generic PLA and one toast
    @Test
    fun filamentsMissingFilamentOnOpenFallsBackToGenericPlaWithOneToast() {
        val first = viewModel()
        first.import()
        val id = repository.list().single().id
        repository.save(repository.load(id)!!.let { it.copy(filamentIds = listOf("gone-for-good")) })
        Files.delete("$dir/projects/$id/profiles.json")
        val vm = viewModel(projectId = id)
        assertEquals(Strings.Filaments.MISSING, vm.s.toast?.message)
        assertEquals("Generic PLA", vm.filamentName())
        assertEquals(de.crysxd.pocketknife.profiles.ProfileRef.formatPreset(de.crysxd.pocketknife.profiles.library.Library.SEED_FILAMENT), repository.load(id)!!.filamentIds.single(), "the fallback is stored")
        val again = viewModel(projectId = id)
        assertNull(again.s.toast, "one time only")
    }

    // filaments AC3 / profiles AC11: a new project starts with the last used filament while it is compatible
    @Test
    fun filamentsNewProjectStartsWithTheLastUsedFilamentOnlyIfCompatible() {
        kotlinx.coroutines.runBlocking { filamentRepo.markUsed(genericPetgId).getOrThrow() }
        val vm = viewModel()
        vm.import()
        assertEquals(genericPetgId, vm.storedFilament)
        // A last used filament of another vendor is not compatible with the active printer.
        kotlinx.coroutines.runBlocking { filamentRepo.markUsed(bambuPlaId).getOrThrow() }
        val vm2 = viewModel()
        vm2.import(name = "second.stl")
        val second = repository.list().map { repository.load(it.id)!! }.first { it.name == "second" }
        assertEquals(de.crysxd.pocketknife.profiles.ProfileRef.formatPreset(de.crysxd.pocketknife.profiles.library.Library.SEED_FILAMENT), second.filamentIds.single())
        // A deleted custom filament is not used either.
        val custom = kotlinx.coroutines.runBlocking { filamentRepo.createCustom().getOrThrow().id.also { filamentRepo.markUsed(it) } }
        kotlinx.coroutines.runBlocking { filamentRepo.delete(custom).getOrThrow() }
        val vm3 = viewModel()
        vm3.import(name = "third.stl")
        assertEquals("Generic PLA", vm3.filamentName())
    }

    // filaments AC9: an explicit default colour wins on the chip, the type colour is the fallback
    @Test
    fun filamentsAC9ChipColourIsTheExplicitColourElseTheTypeColour() {
        val vm = viewModel()
        vm.import()
        val custom = kotlinx.coroutines.runBlocking {
            filamentRepo.createCustom().getOrThrow().also {
                filamentRepo.update(id = it.id, change = de.crysxd.pocketknife.profiles.store.ProfileChange.values(mapOf("default_filament_colour" to "#12AB34"))).getOrThrow()
            }.id
        }
        vm.filaments.onFilamentPicked(custom)
        assertEquals(0xFF12AB34L, vm.filamentColor())
        vm.addFilament(genericPetgId)
        assertEquals(0xFF3D8BFFL, vm.filamentColor())
    }

    // ---- multi-color validation sheet, gate and result (multi-color spec AC19 to AC26, AC44) ----

    private fun EditorViewModel.sliceAndFail(failure: SliceFailure) {
        onSliceClicked()
        engine.fail(failure)
        dispatcher.scheduler.advanceUntilIdle()
    }

    private fun EditorViewModel.sliceAndComplete(filaments: List<de.crysxd.pocketknife.engine.FilamentUsage> = emptyList(), changes: Int = 0) {
        onSliceClicked()
        dispatcher.scheduler.runCurrent()
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output, filaments = filaments, changes = changes)
        dispatcher.scheduler.advanceUntilIdle()
    }

    private fun usage(slot: Int, grams: Double, mm: Double, flush: Double = 0.0, tower: Double = 0.0) =
        de.crysxd.pocketknife.engine.FilamentUsage(slot = slot, grams = grams, millimetres = mm, modelGrams = grams - flush - tower, supportGrams = 0.0, towerGrams = tower, flushGrams = flush)

    @Test
    fun multiColorAC19ValidationFailureOnAMultiColorPlateListsTheProblemInASheetNotADialog() {
        val vm = twoSlotsWithParts()
        vm.sliceAndFail(SliceFailure(SliceFailure.Kind.Validation, "Something Orca does not like."))
        val sheet = vm.s.cantSlice!!
        assertEquals("Can\u2019t slice this plate", sheet.title)
        assertEquals("Fix this before slicing:", sheet.lead)
        assertEquals(1, sheet.cards.size)
        assertNull(vm.s.dialog)
        assertNotNull(vm.s.sliceButton, "back in the edit state")
        vm.onCantSliceDismissed()
        assertNull(vm.s.cantSlice)
    }

    @Test
    fun multiColorAC19SinglefilamentValidationFailureKeepsTheDialog() {
        val vm = viewModel()
        vm.import()
        vm.sliceAndFail(SliceFailure(SliceFailure.Kind.Validation, "Something Orca does not like."))
        assertNull(vm.s.cantSlice)
        assertNotNull(vm.s.dialog)
    }

    @Test
    fun multiColorAC20MixedTemperaturesCardNamesBothFilamentsAndOpensAppSettings() {
        var opened = 0
        var closed = 0
        val first = viewModel()
        first.withSlots(newFilament(), newFilament())
        val project = first.stored
        val cube = project.objects.first().copy(id = "cube", name = "Cube", filamentSlot = 0)
        repository.save(project.withObjects(listOf(cube, cube.copy(id = "other", name = "Other", filamentSlot = 1))))
        val vm = EditorViewModel(
            engine = engine, projectId = project.id, repository = repository, profiles = profiles, importFile = Files::copy, workDir = "$dir/work",
            ioDispatcher = dispatcher, revealDuration = Duration.ZERO, background = background, preferences = preferences, onClose = { closed++ },
            onOpenSettings = { opened++ },
        ).also { viewModels += it }
        dispatcher.scheduler.advanceUntilIdle()
        vm.sliceAndFail(SliceFailure(SliceFailure.Kind.Validation, "Selected nozzle temperatures are incompatible. Each filament's nozzle temperature must fall within the range."))
        val card = vm.s.cantSlice!!.cards.single()
        assertEquals("mixed", card.id)
        assertTrue(card.text.startsWith("Filament temperatures do not overlap"), card.text)
        assertEquals("To slice anyway, turn on Allow mixed temperatures.", card.hint)
        assertEquals("Open App settings", card.actionLabel)
        vm.onCantSliceActionClicked("mixed")
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, opened, "the editor closed into App settings")
        assertEquals(0, closed)
        assertNull(vm.s.cantSlice)
    }

    @Test
    fun multiColorAC21AllowMixedTemperaturesSendsTheEngineOverrideOnlyOnMultiColorPlatesAndOnlyWhenOn() {
        val vm = twoSlotsWithParts()
        vm.sliceAndFail(SliceFailure(SliceFailure.Kind.Validation, "x"))
        assertNull(engine.requests.last().overrides["pk_allow_mix_temp"], "off by default")
        vm.onCantSliceDismissed()
        preferences.allowMixedTemperatures = true
        vm.sliceAndFail(SliceFailure(SliceFailure.Kind.Validation, "x"))
        assertEquals("1", engine.requests.last().overrides["pk_allow_mix_temp"])
        vm.onCantSliceDismissed()
        val single = viewModel()
        single.import()
        single.sliceAndFail(SliceFailure(SliceFailure.Kind.Validation, "x"))
        assertNull(engine.requests.last().overrides["pk_allow_mix_temp"], "one filament: unchanged")
    }

    @Test
    fun multiColorAC22LayerHeightCardNamesTheObjectAndTheActionUsesThePlateValueThenSliceIsReady() {
        val vm = twoSlotsWithParts()
        vm.debugObjectOverride(index = 0, key = "layer_height", value = "0.12")
        vm.sliceAndFail(SliceFailure(SliceFailure.Kind.Validation, "A prime tower requires that all objects are sliced with the same layer height."))
        val card = vm.s.cantSlice!!.cards.single()
        assertTrue(card.text.startsWith("A prime tower requires that all objects are sliced with the same layer height. Cube uses 0.12 mm; the plate uses 0.20 mm."), card.text)
        assertEquals("Use plate layer height", card.actionLabel)
        vm.onCantSliceActionClicked("layers")
        dispatcher.scheduler.advanceUntilIdle()
        assertNull(vm.stored.objects.first { it.id == "cube" }.overrides["layer_height"])
        assertEquals("Cube now uses the plate layer height", vm.s.toast!!.message)
        val ready = vm.s.cantSlice!!
        assertEquals("Ready to slice", ready.title)
        assertEquals("All fixed. You can slice now.", ready.lead)
        assertEquals("Slice", ready.sliceLabel)
        val before = engine.requests.size
        vm.onCantSliceSliceClicked()
        dispatcher.scheduler.runCurrent()
        assertNull(vm.s.cantSlice)
        assertEquals(before + 1, engine.requests.size)
    }

    @Test
    fun multiColorAC23UnknownValidationErrorsShowOrcasTextWithoutAnAction() {
        val vm = twoSlotsWithParts()
        vm.sliceAndFail(SliceFailure(SliceFailure.Kind.Validation, "Spiral vase mode does not work when an object contains more than one material."))
        val card = vm.s.cantSlice!!.cards.single()
        assertEquals("Spiral vase mode does not work when an object contains more than one material.", card.text)
        assertNull(card.actionLabel)
        assertNull(card.hint)
    }

    @Test
    fun multiColorAC25ResultListsOneRowPerUsedSlotWasteAndChanges() {
        val vm = twoSlotsWithParts()
        vm.sliceAndComplete(filaments = listOf(usage(1, 14.2, 4760.0, flush = 2.0, tower = 1.0), usage(2, 21.8, 7310.0, flush = 4.1, tower = 2.3)), changes = 46)
        val preview = vm.s.preview!!
        val details = preview.details!!
        assertEquals("46 changes", details.changes)
        assertEquals(listOf("1", "2"), details.rows.map { it.number })
        assertEquals(listOf("14 g", "22 g"), details.rows.map { it.grams })
        assertEquals(listOf("4.8 m", "7.3 m"), details.rows.map { it.length })
        assertEquals("Flush 6.1 g \u00b7 prime tower 3.3 g", details.waste!!.detail)
        assertEquals("9.4 g", details.waste!!.total)
        assertTrue("2 filaments" in preview.material && "46 changes" in preview.material, preview.material)
        vm.onResultDetailsClicked()
        assertTrue(vm.s.preview!!.detailsOpen)
        vm.onResultDetailsDismissed()
        assertFalse(vm.s.preview!!.detailsOpen)
    }

    @Test
    fun multiColorAC25SingleFilamentResultsHaveNoDetails() {
        val vm = viewModel()
        vm.sliceToPreview()
        assertNull(vm.s.preview!!.details)
        assertTrue(vm.s.preview!!.warnings.isEmpty())
    }

    /** [project] (two slots) reopened on the Engineering Plate with [slot2Bed] as slot 2's bed temperature there (slot 1: 60). */
    private fun reopenWithBedTemperature(project: de.crysxd.pocketknife.feature.project.ProjectFile, slot2Bed: String, printer: Map<String, String>, cubeOnly: Boolean = false): EditorViewModel {
        // Apart from each other: the overlap note would win over this one.
        val objects = project.objects.map { o ->
            o.copy(transform = o.transform.copy(position = listOf(if (o.id == "cube") 60.0 else 160.0, 100.0, 0.0)))
        }
        repository.save(
            project.copy(
                plateType = "Engineering Plate",
                changes = project.changes.copy(
                    printer = mapOf("printer_model" to "Some printer") + printer,
                    filaments = listOf(mapOf("eng_plate_temp" to "60"), mapOf("eng_plate_temp" to slot2Bed, "hot_plate_temp" to "60")),
                ),
            ).withObjects(objects.filter { !cubeOnly || it.id == "cube" }),
        )
        return viewModel(projectId = project.id).also {
            dispatcher.scheduler.advanceUntilIdle()
            assertTrue(it.s.sliceButton!!.enabled, "ready to slice")
        }
    }

    @Test
    fun nozzleAndPlateAC18BedTemperatureZeroForTheChosenPlateWarnsAboveSliceAndOnTheResult() {
        val vm = reopenWithBedTemperature(twoSlotsWithParts().stored, slot2Bed = "0", printer = mapOf("support_multi_bed_types" to "1"))
        val text = vm.s.warning
        assertNotNull(text)
        assertTrue(text.startsWith("Bed temperature is 0 \u00b0C for ") && text.endsWith(" on the Engineering bed surface; the bed will not heat."), text)
        assertNull(vm.s.warningActionLabel)
        vm.sliceAndComplete(filaments = listOf(usage(1, 10.0, 3000.0), usage(2, 12.0, 4000.0)), changes = 5)
        val warning = vm.s.preview!!.warnings.single { it.id == "bed" }
        assertEquals(text, warning.text)
        assertNull(warning.actionLabel)
    }

    @Test
    fun nozzleAndPlateAC18NoBedWarningWhereOrcaGivesNone() {
        val project = twoSlotsWithParts().stored
        val multi = mapOf("support_multi_bed_types" to "1")
        assertNotNull(reopenWithBedTemperature(project, slot2Bed = "0", printer = multi).s.warning)
        assertNull(reopenWithBedTemperature(project, slot2Bed = "55", printer = multi).s.warning, "the bed heats")
        assertNull(reopenWithBedTemperature(project, slot2Bed = "0", printer = mapOf("support_multi_bed_types" to "0")).s.warning, "one bed type")
        assertNull(reopenWithBedTemperature(project, slot2Bed = "0", printer = multi, cubeOnly = true).s.warning, "slot 2 is not used on the plate")
        assertNull(reopenWithBedTemperature(project, slot2Bed = "0", printer = multi + ("printer_model" to "Bambu Lab A1")).s.warning, "the slice fails with Orca's reason")
    }

    @Test
    fun multiColorAC26NoFilamentChangeScriptWarnsAndTheActionWritesM600AsPrinterChangesAndDropsTheResult() {
        val vm = twoSlotsWithParts()
        vm.debugPrinterChange(key = "change_filament_gcode", value = "")
        dispatcher.scheduler.advanceUntilIdle()
        vm.sliceAndComplete(filaments = listOf(usage(1, 10.0, 3000.0), usage(2, 12.0, 4000.0)), changes = 5)
        val warning = vm.s.preview!!.warnings.single()
        assertEquals("m600", warning.id)
        assertTrue(warning.text.endsWith("has no filament change script, so the printer will not stop to swap filaments."), warning.text)
        assertEquals("Set up manual filament change (M600)", warning.actionLabel)
        vm.onResultWarningClicked("m600")
        dispatcher.scheduler.advanceUntilIdle()
        assertNull(vm.s.preview, "the result is stale: slice again")
        assertEquals("Manual filament change set up. Slice again.", vm.s.toast!!.message)
        vm.sliceAndComplete(filaments = listOf(usage(1, 10.0, 3000.0), usage(2, 12.0, 4000.0)), changes = 5)
        assertTrue(vm.s.preview!!.warnings.isEmpty(), "the printer now has a change script")
    }

    @Test
    fun multiColorAC23aUsedSlotBeyondTheToolCountWarnsAndMovesItsPartsToTheLastTool() {
        val first = viewModel()
        first.withSlots(newFilament(), newFilament(), newFilament())
        val project = first.stored
        val cube = project.objects.first().copy(id = "cube", name = "Cube", filamentSlot = 0)
        repository.save(project.withObjects(listOf(cube, cube.copy(id = "far", name = "Far", filamentSlot = 2))))
        val vm = viewModel(projectId = project.id).also { dispatcher.scheduler.advanceUntilIdle() }
        vm.debugPrinterChange(key = "nozzle_diameter", value = "0.4,0.4")
        dispatcher.scheduler.advanceUntilIdle()
        vm.sliceAndComplete(filaments = listOf(usage(1, 10.0, 3000.0), usage(3, 12.0, 4000.0)), changes = 5)
        val warning = vm.s.preview!!.warnings.single { it.id.startsWith("tool") }
        assertTrue(warning.text.endsWith("has 2 tools; slot 3 (used by Far) has no tool."), warning.text)
        assertEquals("Move to slot 2", warning.actionLabel)
        vm.onResultWarningClicked(warning.id)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, vm.stored.objects.first { it.id == "far" }.filamentSlot)
        assertNull(vm.s.preview)
    }

    private val fourTools = "0.4,0.4,0.4,0.4"

    private fun EditorViewModel.pills() = filaments.state.value.tray!!.pills

    @Test
    fun multiColorAC55OpeningAOneSlotProjectOnAToolChangerPadsItToOneSlotPerToolWithDistinctColorsAndStoresThem() {
        val first = viewModel()
        first.import()
        val project = first.stored
        assertEquals(1, project.filamentIds.size)
        repository.save(project.copy(changes = project.changes.copy(printer = mapOf("nozzle_diameter" to fourTools))))
        val vm = viewModel(projectId = project.id).also { dispatcher.scheduler.advanceUntilIdle() }
        val stored = vm.stored
        assertEquals(4, stored.filamentIds.size)
        assertEquals(List(4) { project.filamentIds.first() }, stored.filamentIds, "copies of slot 1's filament")
        assertEquals(4, stored.slotColors.size)
        assertEquals(4, stored.slotColors.toSet().size, "every slot has its own color: ${stored.slotColors}")
        assertEquals(stored.slotColors, vm.pills().map { it.color })
        assertEquals(4, vm.pills().size)
        assertFalse(vm.s.undo.enabled, "padding is not an undo step")
        // Opened again: nothing more to pad, the stored colors stay.
        val again = viewModel(projectId = project.id).also { dispatcher.scheduler.advanceUntilIdle() }
        assertEquals(stored.slotColors, again.stored.slotColors)
    }

    @Test
    fun multiColorAC55SwitchingToAToolChangerPadsAndKeepsTheExistingSlotColors() {
        val vm = viewModel()
        vm.import()
        vm.filaments.onAddSlotClicked()
        vm.filaments.onFilamentPicked(newFilament())
        val before = vm.stored
        assertEquals(2, before.filamentIds.size)
        vm.debugPrinterChange(key = "nozzle_diameter", value = fourTools)
        dispatcher.scheduler.advanceUntilIdle()
        val stored = vm.stored
        assertEquals(4, stored.filamentIds.size)
        assertEquals(before.filamentIds, stored.filamentIds.take(2))
        assertEquals(before.filamentIds.first(), stored.filamentIds[2])
        assertEquals(before.filamentIds.first(), stored.filamentIds[3])
        val colors = stored.slotColors
        assertEquals(2, colors.drop(2).toSet().size, "the new slots differ from each other: $colors")
        assertTrue(colors.drop(2).none { it in colors.take(2) }, "and from the existing ones: $colors")
        assertEquals(vm.pills().take(2).map { it.color }, colors.take(2), "existing slots keep their colors")
        // Switching away keeps the slots.
        vm.debugPrinterChange(key = "nozzle_diameter", value = "0.4")
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(4, vm.stored.filamentIds.size)
    }

    @Test
    fun multiColorAC55TheEmptyPlateOfAToolChangerStartsWithOneSlotPerTool() {
        val vm = viewModel()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, vm.filaments.state.value.tray?.pills?.size ?: 1)
        vm.debugPrinterChange(key = "nozzle_diameter", value = fourTools)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(4, vm.pills().size)
        assertEquals(4, vm.pills().map { it.color }.toSet().size)
        // The first import keeps the scratch slots as the project's.
        vm.import()
        assertEquals(4, vm.stored.filamentIds.size)
    }

    @Test
    fun multiColorAC55MoreSlotsThanToolsStay() {
        val vm = viewModel()
        vm.withSlots(newFilament(), newFilament(), newFilament(), newFilament(), newFilament())
        assertEquals(5, vm.stored.filamentIds.size)
        vm.debugPrinterChange(key = "nozzle_diameter", value = fourTools)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(5, vm.stored.filamentIds.size, "AC23a: no trimming")
    }

    @Test
    fun multiColorAC55ABambuDualNozzlePrinterIsNotAToolChanger() {
        val vm = viewModel()
        vm.import()
        vm.debugPrinterChange(key = "printer_model", value = "Bambu Lab X1 Carbon")
        vm.debugPrinterChange(key = "nozzle_diameter", value = "0.4,0.4")
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, vm.stored.filamentIds.size)
    }

    @Test
    fun multiColorAC44FreeUserSlicingAMultiColorPlateSeesTheGateAndSlicesInOneColorWithoutChangingTheProject() {
        val pro = de.crysxd.pocketknife.feature.pro.TestPro(de.crysxd.pocketknife.feature.pro.ProTier.Free)
        val vm = twoSlotsWithParts(pro = pro)
        val requestsBefore = engine.requests.size
        vm.onSliceClicked()
        dispatcher.scheduler.advanceUntilIdle()
        val gate = vm.s.sliceGate!!
        assertEquals("Slice in one color?", gate.title)
        assertTrue(gate.text.startsWith("Multi-color is part of Pro. Without it this plate slices in one color with slot 1, "), gate.text)
        assertEquals(listOf("stays slot 1", "prints as slot 1"), gate.rows.map { it.note })
        assertEquals("Try Pro free for 3 days", gate.trialLabel)
        assertEquals(requestsBefore, engine.requests.size, "nothing sliced yet")
        vm.onSliceGateOneColorClicked()
        dispatcher.scheduler.runCurrent()
        assertNull(vm.s.sliceGate)
        val request = engine.requests.last()
        assertTrue(request.plate!!.objects.all { it.filament == null && it.parts == null }, "every part prints on slot 1 (no filament keys)")
        val output = request.outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm.s.toast!!.message.startsWith("Sliced in one color with "), vm.s.toast!!.message)
        assertNull(vm.s.preview!!.details)
        assertEquals(1, vm.stored.objects.first { it.id == "dragon" }.parts[1].filamentSlot, "the project keeps its slots")
        assertEquals(2, vm.stored.filamentIds.size)
    }

    @Test
    fun multiColorAC44TryProOpensThePaywallAndAGrantStartsAMultiColorSlice() {
        val pro = de.crysxd.pocketknife.feature.pro.TestPro(de.crysxd.pocketknife.feature.pro.ProTier.Free)
        val vm = twoSlotsWithParts(pro = pro)
        vm.onSliceClicked()
        val requestsBefore = engine.requests.size
        vm.onSliceGateTrialClicked()
        assertNull(vm.s.sliceGate)
        assertEquals(de.crysxd.pocketknife.feature.pro.ProFeature.MultiColor, pro.pending?.feature)
        pro.set(de.crysxd.pocketknife.feature.pro.ProTier.Trial)
        pro.gate.grant()
        dispatcher.scheduler.runCurrent()
        assertEquals(requestsBefore + 1, engine.requests.size)
        assertNotNull(engine.requests.last().plate!!.objects.firstOrNull { it.filament != null }, "multi-color plate")
    }

    @Test
    fun multiColorAC44SingleColorPlatesOfFreeUsersSliceWithoutTheGate() {
        val free = de.crysxd.pocketknife.feature.pro.TestPro(de.crysxd.pocketknife.feature.pro.ProTier.Free)
        val oneSlotFree = viewModel(pro = free.access)
        oneSlotFree.import()
        oneSlotFree.onSliceClicked()
        assertNull(oneSlotFree.s.sliceGate, "one used slot is not multi-color")
        assertEquals(1, engine.requests.size)
    }

    @Test
    fun multiColorAC44ProUsersSliceMultiColorPlatesWithoutTheGate() {
        val trial = de.crysxd.pocketknife.feature.pro.TestPro(de.crysxd.pocketknife.feature.pro.ProTier.Pro)
        val vm = twoSlotsWithParts(pro = trial)
        trial.set(de.crysxd.pocketknife.feature.pro.ProTier.Pro)
        vm.onSliceClicked()
        assertNull(vm.s.sliceGate)
        assertEquals(1, engine.requests.size)
    }

    // ---- Multi color settings tab (multi-color spec AC46 to AC52) ----

    private val EditorViewModel.mcs get() = filaments.state.value.settings!!

    /** Two slots, the settings tab open and the engine's matrix there. */
    private fun mcsVm(): EditorViewModel {
        val vm = towerVm()
        vm.filaments.onSettingsTabTapped()
        settleTower(vm)
        return vm
    }

    private val EditorViewModel.sheet get() = mcs.flush!!.sheet!!

    /** Auto off (seeded with the shown values) and the "Flushing volumes" sheet open: the only place cells are edited. */
    private fun EditorViewModel.openTable() {
        if (mcs.flush!!.isAuto) {
            filaments.onFlushAutoChanged(false)
            settleTower(this)
        }
        if (mcs.flush!!.sheet == null) filaments.onFlushTableClicked()
    }

    private fun EditorViewModel.editCell(from: Int, to: Int, text: String) {
        openTable()
        filaments.onFlushCellTapped(from = from, to = to)
        filaments.onFlushEditChanged(text)
        filaments.onFlushEditSaved()
        settleTower(this)
    }

    @Test
    fun `AC46 one slot has no settings tab`() {
        val one = viewModel()
        one.import()
        settleTower(one)
        assertNull(one.filaments.state.value.tray?.settingsTab, "one slot: no tab")
        one.filaments.onSettingsTabTapped()
        assertNull(one.filaments.state.value.settings)
    }

    @Test
    fun `AC46 the settings tab is there with several slots`() {
        val vm = towerVm()
        val tab = vm.filaments.state.value.tray!!.settingsTab!!
        assertEquals("Multi color settings", tab.label)
        assertFalse(tab.active)
        assertNull(vm.filaments.state.value.settings)
    }

    @Test
    fun `AC46 selecting the settings tab shows its panel and a slot tab leaves it`() {
        val vm = mcsVm()
        val tray = vm.filaments.state.value.tray!!
        assertTrue(tray.settingsTab!!.active)
        assertTrue(tray.pills.none { it.active }, "no slot tab is active")
        assertNull(tray.active, "no slot row")
        assertNotNull(tray.listTint, "neutral tint")
        assertNotNull(vm.mcs.tower)
        assertNotNull(vm.mcs.flush)
        assertTrue(vm.filaments.state.value.typeChips.isEmpty())
        vm.filaments.onSlotPillTapped(0)
        assertNull(vm.filaments.state.value.settings)
        assertTrue(vm.filaments.state.value.tray!!.pills[0].active)
        assertFalse(vm.filaments.state.value.tray!!.settingsTab!!.active)
    }

    @Test
    fun `AC47 the matrix shows the engines values times the multiplier`() {
        val vm = mcsVm()
        assertTrue(vm.mcs.flush!!.isAuto)
        assertNull(vm.mcs.flush!!.tableRow, "auto: no row")
        vm.openTable()
        val flush = vm.mcs.flush!!
        val sheet = vm.sheet
        assertFalse(sheet.loading)
        assertEquals("0.3", flush.multiplierValue)
        assertEquals(listOf("1", "2"), sheet.slots.map { it.number })
        // Engine: 1 to 2 = 102, 2 to 1 = 201 (raw); shown = round(raw * 0.3).
        assertEquals(listOf("-", "31"), sheet.rows[0].cells.map { it.text })
        assertEquals(listOf("60", "-"), sheet.rows[1].cells.map { it.text })
        assertTrue(sheet.rows[0].cells[0].diagonal)
        assertTrue(sheet.rows.flatMap { it.cells }.none { it.edited })
        assertTrue(sheet.nozzles.isEmpty(), "one nozzle: no selector")
    }

    @Test
    fun `AC49 editing a cell in the sheet is sent to the engine`() {
        val vm = mcsVm()
        vm.openTable()
        assertFalse(vm.mcs.flush!!.isAuto, "the sheet needs auto off")
        vm.filaments.onFlushCellTapped(from = 0, to = 1)
        assertEquals("31", vm.sheet.edit!!.text)
        vm.filaments.onFlushEditChanged("500")
        assertTrue(vm.sheet.edit!!.valid)
        vm.filaments.onFlushEditSaved()
        settleTower(vm)
        val flush = vm.mcs.flush!!
        assertFalse(flush.isAuto)
        assertNull(vm.sheet.edit)
        assertEquals("500", vm.sheet.rows[0].cells[1].text)
        assertTrue(vm.sheet.rows[0].cells[1].edited)
        assertFalse(vm.sheet.rows[1].cells[0].edited, "the other values stay")
        assertEquals("Edited", flush.tableRow!!.value)
        // Stored raw: 500 / 0.3, the other cell as shown before.
        vm.onSliceClicked()
        val request = engine.requests.last()
        assertEquals("0", request.overrides["pk_flush_auto"])
        val config = de.crysxd.pocketknife.core.Files.readText(request.configPath!!).orEmpty()
        assertTrue("\"flush_volumes_matrix\":\"0,1667,201,0\"" in config, config.substringAfter("flush_volumes_matrix").take(40))
        assertEquals(listOf(0.0, 1667.0, 201.0, 0.0), vm.s.let { vm.mcsStoredMatrix() })
    }

    private fun EditorViewModel.mcsStoredMatrix(): List<Double> {
        dispatcher.scheduler.advanceTimeBy(2000)
        return stored.flush!!.matrix!!
    }

    @Test
    fun `AC49 the field only accepts values in range and cancel changes nothing`() {
        val vm = mcsVm()
        vm.openTable()
        vm.filaments.onFlushCellTapped(from = 0, to = 0)
        assertNull(vm.sheet.edit, "the diagonal has no field")
        vm.filaments.onFlushCellTapped(from = 0, to = 1)
        vm.filaments.onFlushEditChanged("99999")
        assertFalse(vm.sheet.edit!!.valid)
        vm.filaments.onFlushEditSaved()
        assertNotNull(vm.sheet.edit, "Save does nothing out of range")
        assertEquals("0 to 20000 mm\u00B3", vm.sheet.edit!!.range)
        vm.filaments.onFlushEditCancelled()
        assertNull(vm.sheet.edit)
        assertEquals("31", vm.sheet.rows[0].cells[1].text)
    }

    @Test
    fun `AC48 auto back on drops the edits and keeps the multiplier`() {
        val vm = mcsVm()
        vm.filaments.onFlushMultiplierStepped(1)
        settleTower(vm)
        vm.editCell(from = 0, to = 1, text = "500")
        assertFalse(vm.mcs.flush!!.isAuto)
        vm.filaments.onFlushAutoChanged(true)
        settleTower(vm)
        val flush = vm.mcs.flush!!
        assertTrue(flush.isAuto)
        assertEquals("0.4", flush.multiplierValue, "the multiplier stays")
        assertNull(flush.tableRow)
        assertNull(flush.sheet)
        dispatcher.scheduler.advanceTimeBy(2000)
        assertNull(vm.stored.flush!!.matrix)
        assertEquals(listOf(0.4), vm.stored.flush!!.multiplier)
    }

    @Test
    fun `AC48 auto off keeps the values as they are`() {
        val vm = mcsVm()
        vm.filaments.onFlushAutoChanged(false)
        settleTower(vm)
        val flush = vm.mcs.flush!!
        assertFalse(flush.isAuto)
        assertEquals("2 \u00D7 2", flush.tableRow!!.value)
        assertNull(flush.sheet, "closed until the row is tapped")
        vm.filaments.onFlushTableClicked()
        assertEquals(listOf("-", "31"), vm.sheet.rows[0].cells.map { it.text })
        assertTrue(vm.sheet.rows.flatMap { it.cells }.none { it.edited })
        vm.filaments.onFlushTableDismissed()
        assertNull(vm.mcs.flush!!.sheet)
    }

    @Test
    fun `AC48 the table row and sheet are not offered with auto on`() {
        val vm = mcsVm()
        assertNull(vm.mcs.flush!!.tableRow)
        vm.filaments.onFlushTableClicked()
        assertNull(vm.mcs.flush!!.sheet, "auto: nothing to open")
        vm.openTable()
        assertNotNull(vm.mcs.flush!!.sheet)
        vm.filaments.onFlushAutoChanged(true)
        settleTower(vm)
        assertNull(vm.mcs.flush!!.sheet)
        vm.filaments.onFlushAutoChanged(false)
        settleTower(vm)
        assertNull(vm.mcs.flush!!.sheet, "it does not pop up again")
    }

    @Test
    fun `AC48 Reset to auto in the sheet turns auto on and closes it`() {
        val vm = mcsVm()
        vm.editCell(from = 0, to = 1, text = "500")
        vm.filaments.onFlushResetClicked()
        settleTower(vm)
        assertTrue(vm.mcs.flush!!.isAuto)
        assertNull(vm.mcs.flush!!.sheet)
        assertNull(vm.mcs.flush!!.tableRow)
    }

    @Test
    fun `AC50 the multiplier is sent to the engine and scales the values`() {
        val vm = mcsVm()
        vm.filaments.onFlushMultiplierStepped(1)
        settleTower(vm)
        assertEquals("0.4", vm.mcs.flush!!.multiplierValue)
        vm.onSliceClicked()
        val config = de.crysxd.pocketknife.core.Files.readText(engine.requests.last().configPath!!).orEmpty()
        assertTrue("\"flush_multiplier\":\"0.4\"" in config)
        assertNull(engine.requests.last().overrides["pk_flush_auto"], "auto: the engine still computes the matrix")
        assertTrue(vm.mcs.flush!!.isAuto)
        vm.filaments.onFlushAutoChanged(false)
        dispatcher.scheduler.advanceTimeBy(2000)
        vm.filaments.onFlushTableClicked()
        assertEquals("41", vm.sheet.rows[0].cells[1].text)
    }

    @Test
    fun `AC51 add remove and move of slots resize and permute an edited matrix`() {
        val vm = mcsVm()
        vm.editCell(from = 0, to = 1, text = "500")
        // Add: a row and column from the colours (engine), the rest kept.
        vm.filaments.onAddSlotClicked()
        vm.filaments.onFilamentPicked(newFilament())
        settleTower(vm)
        assertEquals(listOf(0.0, 1667.0, 103.0, 201.0, 0.0, 203.0, 301.0, 302.0, 0.0), vm.mcsStoredMatrix())
        // Move slot 3 left: slots 2 and 3 swap, their entries with them.
        vm.filaments.onActiveSlotMoved(-1)
        settleTower(vm)
        assertEquals(listOf(0.0, 103.0, 1667.0, 301.0, 0.0, 302.0, 201.0, 203.0, 0.0), vm.mcsStoredMatrix())
        // Remove slot 2: its row and column go.
        vm.filaments.onSlotPillTapped(1)
        vm.filaments.onActiveSlotRemoveClicked()
        assertEquals(listOf(0.0, 1667.0, 201.0, 0.0), vm.mcsStoredMatrix())
        // Undo (while the toast is up) brings the row and column back with the edited values.
        vm.filaments.onUndoDelete()
        assertEquals(listOf(0.0, 103.0, 1667.0, 301.0, 0.0, 302.0, 201.0, 203.0, 0.0), vm.mcsStoredMatrix())
    }

    @Test
    fun `AC51 slot changes with auto on store no matrix`() {
        val vm = mcsVm()
        vm.filaments.onAddSlotClicked()
        vm.filaments.onFilamentPicked(newFilament())
        settleTower(vm)
        dispatcher.scheduler.advanceTimeBy(2000)
        assertNull(vm.stored.flush)
        vm.filaments.onSettingsTabTapped()
        settleTower(vm)
        vm.openTable()
        assertEquals(3, vm.sheet.rows.size)
    }

    @Test
    fun `AC52 the prime tower estimate sees an edited matrix`() {
        val vm = mcsVm()
        vm.editCell(from = 0, to = 1, text = "500")
        assertEquals("0", engine.towerRequests.last().overrides["pk_flush_auto"])
    }

    @Test
    fun `AC46 the tower switch and steppers of the tab do what the canvas panel does`() {
        val vm = mcsVm()
        val tower = vm.mcs.tower!!.panel
        assertTrue(tower.on)
        vm.filaments.onSettingsTowerWallTypeSelected(id = "rectangle")
        settleTower(vm)
        val width = vm.mcs.tower!!.panel.widthValue
        vm.filaments.onSettingsTowerWidthStepped(direction = 1)
        settleTower(vm)
        assertNotEquals(width, vm.mcs.tower!!.panel.widthValue)
        assertNotNull(vm.stored.changes.print["prime_tower_width"])
        vm.filaments.onSettingsTowerBrimStepped(direction = 1)
        settleTower(vm)
        assertNotNull(vm.stored.changes.print["prime_tower_brim_width"])
        vm.filaments.onSettingsTowerSwitchToggled()
        settleTower(vm)
        assertFalse(vm.mcs.tower!!.panel.on)
        assertEquals("0", vm.stored.changes.print["enable_prime_tower"])
        assertNull(vm.s.canvas.tower, "a tower that is off is not drawn")
        vm.filaments.onSettingsTowerSwitchToggled()
        settleTower(vm)
        assertTrue(vm.mcs.tower!!.panel.on)
        assertNotNull(vm.s.canvas.tower)
    }

    @Test
    fun `AC53 the settings tab has the wall type row and a hidden width with Rib`() {
        val vm = mcsVm()
        val rib = vm.mcs.tower!!.panel
        assertEquals("Rib", rib.wallValue)
        assertFalse(rib.widthShown)
        vm.filaments.onSettingsTowerWallTypeSelected(id = "rectangle")
        settleTower(vm)
        assertEquals("rectangle", vm.stored.changes.print["wipe_tower_wall_type"])
        assertTrue(vm.mcs.tower!!.panel.widthShown)
    }

    @Test
    fun `AC46 All prime tower settings opens the Multi-color section as its own sheet without a tab switch`() {
        val vm = mcsVm()
        val tabBefore = vm.s.sheet?.tab
        vm.filaments.onSettingsTowerAllSettingsClicked()
        settleTower(vm)
        assertEquals(tabBefore, vm.s.sheet?.tab, "no tab switch")
        assertNotNull(vm.filaments.state.value.settings, "the Multi color settings tab stays selected")
        val editor = vm.prints.state.value.editor!!
        val state = editor.state.value
        assertTrue(state.direct)
        assertFalse(state.onMenu)
        assertEquals("multicolor", state.openSectionId)
        assertEquals(listOf("multicolor"), state.sections.map { it.id })
        val keys = state.sections.single().groups.flatMap { it.rows }.map { it.id }
        assertTrue("prime_volume" in keys, keys.toString())
        assertFalse("prime_tower_width" in keys, "width is hidden with the default Rib walls")
        editor.onBackToMenu()
        assertFalse(editor.state.value.onMenu, "no way back to the section list")
        editor.onLayoutChanged(wide = true)
        assertFalse(editor.state.value.wide, "no two-pane layout")
    }

    @Test
    fun `AC46 Done closes the direct section and leaves the origin as it was`() {
        val vm = mcsVm()
        vm.filaments.onSettingsTowerAllSettingsClicked()
        settleTower(vm)
        val tabBefore = vm.s.sheet?.tab
        vm.prints.state.value.editor!!.onSave()
        settleTower(vm)
        assertNull(vm.prints.state.value.editor)
        assertEquals(tabBefore, vm.s.sheet?.tab)
        assertNotNull(vm.filaments.state.value.settings)
    }

    @Test
    fun `AC46 an edit in the direct section reaches the project and the tab shows it`() {
        val vm = mcsVm()
        // The width is greyed (and its edit ignored) with Rib walls, see AC53.
        vm.filaments.onSettingsTowerWallTypeSelected(id = "rectangle")
        settleTower(vm)
        val before = vm.mcs.tower!!.panel.widthValue
        vm.filaments.onSettingsTowerAllSettingsClicked()
        settleTower(vm)
        val editor = vm.prints.state.value.editor!!
        editor.onTextChanged(rowId = "prime_tower_width", text = "77")
        editor.onSave()
        settleTower(vm)
        assertNull(vm.prints.state.value.editor)
        assertEquals("77", vm.stored.changes.print["prime_tower_width"])
        assertNotEquals(before, vm.mcs.tower!!.panel.widthValue)
    }

    @Test
    fun `AC46 without a flush answer from the engine the tab still shows the tower`() {
        engine.flushSupported = false
        val vm = mcsVm()
        assertNotNull(vm.mcs.tower)
        assertNull(vm.mcs.flush!!.sheet)
        vm.filaments.onFlushTableClicked()
        assertNull(vm.mcs.flush!!.sheet, "auto: nothing to open")
    }

    private class FakeEngine : SlicingEngine {
        override val version = "test"
        val requests = mutableListOf<SliceRequest>()
        var cancelled = 0
        private var script = Channel<Any>(Channel.UNLIMITED)

        /** The prime tower estimate the fake returns (position = the request's wipe_tower_x / y when given); null = none. */
        var tower: de.crysxd.pocketknife.engine.WipeTowerEstimate? = null
        val towerRequests = mutableListOf<SliceRequest>()

        /** pk_flush_matrix of the fake: value (from + 1) * 100 + (to + 1) for n = the config's colour count, multiplier 0.3; null = unsupported. */
        var flushSupported = true
        var nozzles = 1
        val flushRequests = mutableListOf<SliceRequest>()

        override suspend fun flushMatrix(request: SliceRequest): de.crysxd.pocketknife.engine.FlushMatrix? {
            flushRequests += request
            if (!flushSupported) return null
            val text = de.crysxd.pocketknife.core.Files.readText(request.configPath!!).orEmpty()
            val n = Regex("\"filament_colour\":\"([^\"]*)\"").find(text)!!.groupValues[1].split(';').size
            val matrix = (0 until nozzles).flatMap { _ -> (0 until n).flatMap { from -> (0 until n).map { to -> if (from == to) 0.0 else ((from + 1) * 100 + (to + 1)).toDouble() } } }
            return de.crysxd.pocketknife.engine.FlushMatrix(n = n, nozzles = nozzles, matrix = if (n > 1) matrix else emptyList(), multiplier = List(nozzles) { 0.3 })
        }

        override suspend fun wipeTower(request: SliceRequest): de.crysxd.pocketknife.engine.WipeTowerEstimate? {
            towerRequests += request
            val t = tower ?: return null
            val x = request.overrides["wipe_tower_x"]?.toDoubleOrNull() ?: return t
            val y = request.overrides["wipe_tower_y"]?.toDoubleOrNull() ?: return t
            return t.copy(x = x, y = y)
        }

        fun progress(percent: Int, stage: String) {
            script.trySend(SliceEvent.Progress(percent = percent, stage = stage))
        }

        fun complete(output: String, filaments: List<de.crysxd.pocketknife.engine.FilamentUsage> = emptyList(), changes: Int = 0) {
            script.trySend(SliceEvent.Completed(gcodePath = output, printTime = 134.minutes, filamentGrams = 38.2, filamentMillimetres = 12000.0, filaments = filaments, filamentChanges = changes))
        }

        fun fail(failure: SliceFailure) {
            script.trySend(failure)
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
                cancelled++
                throw e
            }
        }
    }

    // App settings AC4
    @Test
    fun `AC4 animate preview off skips build-up`() = runTest {
        preferences.animatePreview = false
        val main = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(main)
        val vm = EditorViewModel(
            engine = engine, projectId = null, repository = repository, profiles = profiles, importFile = Files::copy,
            workDir = "$dir/work", ioDispatcher = main, timeSource = testScheduler.timeSource,
            revealDuration = 1800.milliseconds, background = background, preferences = preferences,
        ).also { viewModels += it }
        advanceUntilIdle()
        vm.import()
        advanceUntilIdle()
        vm.onSliceClicked()
        runCurrent()
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        advanceUntilIdle()
        vm.onCanvasEvent(CanvasEvent.ToolpathsLoaded(layerEnds = (1..100).map { it * 10 }, features = emptyList()))
        assertEquals(100, vm.s.preview!!.layer)
        assertEquals(1000, vm.s.canvas.visibleMoves)
    }

    // App settings AC5
    @Test
    fun `AC5 background slicing off registers no background work and shows no explainer`() {
        preferences.backgroundSlicing = false
        background.notificationsEnabled = false
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        assertNull(vm.s.notificationExplainer)
        assertNotNull(vm.s.progress)
        assertEquals(0, background.started)
    }

    // App settings AC5
    @Test
    fun `AC5 background slicing off cancels the slice when the app leaves and shows the interrupted dialog on return`() {
        preferences.backgroundSlicing = false
        val vm = viewModel()
        vm.import()
        vm.onSliceClicked()
        vm.onAppBackgrounded()
        assertEquals(1, engine.cancelled)
        assertNull(vm.s.progress)
        val id = repository.list().single().id
        assertTrue(repository.isSlicingInterrupted(id))
        vm.onAppForegrounded()
        assertEquals("Slicing interrupted", vm.s.dialog?.title)
        assertFalse(repository.isSlicingInterrupted(id))
    }

    // ---- Pro gates (pro spec AC9, AC17 recency, AC20) ----

    @Test
    fun `AC9 project duplicate is not gated`() {
        val pro = de.crysxd.pocketknife.feature.pro.TestPro(de.crysxd.pocketknife.feature.pro.ProTier.Free)
        val vm = viewModel(pro = pro.access)
        vm.import(name = "cube.stl")
        vm.onProjectMenuAction(de.crysxd.pocketknife.feature.project.ProjectAction.Duplicate)
        assertEquals("Duplicated as “cube copy”", vm.s.toast?.message)
        assertEquals(2, repository.list().size)
        assertNull(pro.pending)
    }

    @Test
    fun `AC20 locked printer still slices`() {
        val pro = de.crysxd.pocketknife.feature.pro.TestPro(de.crysxd.pocketknife.feature.pro.ProTier.Free, canAddPrinter = false)
        val vm = viewModel(pro = pro.access)
        vm.import()
        pro.lockPrinters(profiles.printers.profiles.value.map { it.id }.toSet() + "any-printer")
        vm.onSliceClicked()
        assertNotNull(vm.s.progress, "slicing starts although the printer is locked")
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        assertNotNull(vm.s.preview)
        assertNull(pro.pending, "no paywall for a slice")
    }

    @Test
    fun `AC17 a project opening with its printer records it as used`() {
        val pro = de.crysxd.pocketknife.feature.pro.TestPro(de.crysxd.pocketknife.feature.pro.ProTier.Pro)
        val first = viewModel(pro = pro.access)
        first.import()
        val id = repository.list().single().id
        pro.used.clear()
        viewModel(projectId = id, pro = pro.access)
        val printerIds = profiles.printers.profiles.value.map { it.id }
        assertTrue(pro.used.isNotEmpty() && pro.used.all { it in printerIds }, "recorded ${pro.used}, printers $printerIds")
    }

    // ---- multi-color Objects bar, sheet, slot picker, canvas (multi-color spec AC10 to AC14, AC42, AC43) ----

    private fun mcPart(id: String, name: String, slot: Int) =
        de.crysxd.pocketknife.feature.project.ProjectPart(id = id, name = name, meshFile = "objects/obj-$id.stl", filamentSlot = slot)

    /**
     * A project with two slots and these objects (name to slot, or name to parts): "Cube" one-part in [cubeSlot], "Dragon" with two parts (slot 1 and 2).
     * Returns the re-opened view model.
     */
    private fun twoSlotsWithParts(pro: de.crysxd.pocketknife.feature.pro.TestPro? = null, cubeSlot: Int = 0): EditorViewModel {
        val first = viewModel(pro = pro?.access)
        pro?.set(de.crysxd.pocketknife.feature.pro.ProTier.Pro)
        first.withSlots(newFilament(), newFilament())
        val project = first.stored
        val cube = project.objects.first().copy(id = "cube", name = "Cube", filamentSlot = cubeSlot)
        val dragon = cube.copy(id = "dragon", name = "Dragon.3mf", filamentSlot = 0, parts = listOf(mcPart("body", "Body", 0), mcPart("wing", "Wing", 1)))
        repository.save(project.withObjects(listOf(cube, dragon)))
        pro?.set(de.crysxd.pocketknife.feature.pro.ProTier.Free)
        return viewModel(projectId = project.id, pro = pro?.access).also { dispatcher.scheduler.advanceUntilIdle() }
    }

    @Test
    fun multiColorAC10PhoneBarShowsObjectsAndPartsAndTabletHasTheCardInTheSidebar() {
        val vm = twoSlotsWithParts()
        val bar = vm.s.objectsBar!!
        assertEquals("Objects", bar.label)
        assertEquals("3 parts", bar.sub)
        assertEquals(2, bar.dots.size, "one dot per used slot")
        assertNull(vm.s.objects, "the sheet is closed")
        assertNotNull(vm.s.sliceButton, "Slice stays next to the bar")
        vm.onObjectsClicked()
        assertEquals("Objects", vm.s.objects!!.title)
        vm.onObjectsDismissed()
        assertNull(vm.s.objects)
        vm.onObjectTapped("cube")
        assertNull(vm.s.objectsBar, "the Arrange sheet takes the bar's place")
        assertEquals("3 parts", vm.s.arrange!!.countLabel, "the Arrange header opens the Objects sheet instead of the models menu")
        vm.onWindowSizeChanged(widthDp = 1000, heightDp = 700)
        vm.onArrangeDone()
        assertNull(vm.s.objectsBar, "tablet: no bar")
        assertEquals("2 objects · 3 parts", vm.s.sidebar!!.objects!!.subtitle, "tablet: the object card replaces the models list")
    }

    @Test
    fun multiColorAC11ObjectsSheetListsObjectsAndExpandsMultiPartObjects() {
        val vm = twoSlotsWithParts()
        vm.onObjectsClicked()
        val list = vm.s.objects!!
        assertEquals("2 objects · 3 parts", list.subtitle)
        assertEquals(listOf("Cube", "Dragon.3mf"), list.rows.map { it.name })
        val slot1 = vm.filaments.state.value.tray!!.pills[0].name!!
        assertEquals("Slot 1 · $slot1", list.rows[0].sub)
        assertEquals("2 parts", list.rows[1].sub)
        assertTrue(list.rows[1].expandable && !list.rows[1].expanded)
        assertEquals(2, list.rows[1].swatchColors.size, "a split swatch for the parts' two slots")
        assertEquals("", list.rows[1].swatchNumber)
        assertEquals("1", list.rows[0].swatchNumber)
        vm.onObjectExpandToggled("dragon")
        val expanded = vm.s.objects!!.rows
        assertEquals(listOf("Cube", "Dragon.3mf", "Body", "Wing"), expanded.map { it.name })
        assertEquals(listOf(0, 0, 1, 1), expanded.map { it.level })
        assertEquals("2", expanded[3].swatchNumber)
        vm.onObjectExpandToggled("dragon")
        assertEquals(2, vm.s.objects!!.rows.size)
    }

    @Test
    fun multiColorAC11TappingANameSelectsTheObjectOrPartOnThePlate() {
        val vm = twoSlotsWithParts()
        vm.onObjectsClicked()
        vm.onObjectRowTapped(objectId = "cube")
        assertNull(vm.s.objects, "the sheet closes, the Arrange sheet shows")
        assertEquals("Cube", vm.s.arrange!!.title)
        assertTrue(vm.s.canvas.objects.single { it.id == "cube" }.selected)
        vm.onObjectsClicked()
        vm.onObjectExpandToggled("dragon")
        vm.onObjectRowTapped(objectId = "dragon", partId = "wing")
        assertEquals("Dragon.3mf", vm.s.arrange!!.title, "move / rotate / scale work on the object")
        vm.onObjectsClicked()
        val rows = vm.s.objects!!.rows
        assertTrue(rows.single { it.partId == "wing" }.selected)
        assertFalse(rows.single { it.key == "dragon" }.selected, "the part, not the object row, is highlighted")
    }

    @Test
    fun multiColorAC12SwatchOpensThePickerAndPickingSetsThePartWithAToast() {
        val vm = twoSlotsWithParts()
        vm.onObjectsClicked()
        vm.onObjectExpandToggled("dragon")
        vm.onObjectSwatchTapped(objectId = "dragon", partId = "body")
        val picker = vm.s.objects!!.picker!!
        assertEquals("Dragon.3mf · Body", picker.target)
        assertEquals(listOf("1", "2"), picker.rows.map { it.number })
        assertEquals(listOf(true, false), picker.rows.map { it.current })
        assertEquals("Manage filaments", picker.manageLabel)
        vm.onSlotPicked(1)
        assertEquals(Strings.MultiColor.toastSlot(n = 2, name = picker.rows[1].name), vm.s.toast?.message)
        assertNull(vm.s.objects!!.picker)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(1, 1), vm.stored.objects.single { it.id == "dragon" }.parts.map { it.filamentSlot }, "saved with the project")
        vm.onUndo()
        assertEquals(listOf(0, 1), internalSlots(vm, "dragon"), "undo restores the plate")
    }

    private fun internalSlots(vm: EditorViewModel, id: String): List<Int> {
        dispatcher.scheduler.advanceUntilIdle()
        return vm.stored.objects.single { it.id == id }.parts.map { it.filamentSlot }
    }

    @Test
    fun multiColorAC12SwatchOnAMultiPartObjectSetsAllItsPartsAndManageOpensTheFilamentsTab() {
        val vm = twoSlotsWithParts()
        vm.onObjectsClicked()
        vm.onObjectSwatchTapped(objectId = "dragon")
        assertEquals("Dragon.3mf · all parts", vm.s.objects!!.picker!!.target)
        assertTrue(vm.s.objects!!.picker!!.rows.none { it.current }, "parts use different slots: no check")
        vm.onSlotPicked(0)
        assertEquals(listOf(0, 0), internalSlots(vm, "dragon"))
        assertEquals(0, vm.stored.objects.single { it.id == "dragon" }.filamentSlot)
        vm.onObjectSwatchTapped(objectId = "cube")
        vm.onManageFilamentsClicked()
        assertNull(vm.s.objects)
        assertEquals(Tab.Filaments, vm.s.sheet?.tab)
    }

    @Test
    fun multiColorAC13SelectModeTicksRowsAndAssignsOneSlotToAll() {
        val vm = twoSlotsWithParts()
        vm.onObjectsClicked()
        vm.onObjectSelectModeToggled()
        var list = vm.s.objects!!
        assertTrue(list.selecting)
        assertEquals("Cancel", list.selectLabel)
        assertEquals("Set filament", list.footer!!.label)
        assertFalse(list.footer!!.enabled)
        vm.onAssignSlotClicked()
        assertNull(vm.s.objects!!.picker, "nothing ticked: the button does nothing")
        vm.onObjectRowChecked(objectId = "cube")
        vm.onObjectRowChecked(objectId = "dragon")
        list = vm.s.objects!!
        assertEquals("Set filament", list.footer!!.label)
        assertTrue(list.footer!!.enabled)
        vm.onAssignSlotClicked()
        assertEquals(SlotPickerState.FOOTER_ANCHOR, vm.s.objects!!.picker!!.anchor)
        assertEquals("2 selected", vm.s.objects!!.picker!!.target)
        vm.onSlotPicked(1)
        assertEquals("Slot 2 set for 2 items", vm.s.toast?.message)
        assertFalse(vm.s.objects!!.selecting, "select mode ends")
        assertEquals(listOf(1, 1), internalSlots(vm, "dragon"))
        assertEquals(1, vm.stored.objects.single { it.id == "cube" }.filamentSlot)
    }

    @Test
    fun multiColorAC13TickingOnePartOfATickedObjectKeepsTheOthers() {
        val vm = twoSlotsWithParts()
        vm.onObjectsClicked()
        vm.onObjectExpandToggled("dragon")
        vm.onObjectSelectModeToggled()
        vm.onObjectRowChecked(objectId = "dragon", partId = "wing")
        assertEquals(listOf("Wing"), vm.s.objects!!.rows.filter { it.checked }.map { it.name })
        vm.onAssignSlotClicked()
        vm.onSlotPicked(0)
        assertEquals("Slot 1 set for 1 items", vm.s.toast?.message)
        assertEquals(listOf(0, 0), internalSlots(vm, "dragon"))
        assertEquals(0, vm.stored.objects.single { it.id == "cube" }.filamentSlot, "unticked objects are untouched")
    }

    @Test
    fun multiColorAC14CanvasDrawsEachPartInItsSlotColourAndSelectedPartIsOutlined() {
        val vm = twoSlotsWithParts(cubeSlot = 1)
        val colors = vm.filaments.state.value.tray!!.pills.map { it.color }
        val cube = vm.s.canvas.objects.single { it.id == "cube" }
        val dragon = vm.s.canvas.objects.single { it.id == "dragon" }
        assertEquals(colors[1], cube.color, "a one-part object in its slot colour")
        assertEquals(colors, dragon.parts.map { it.color }, "each part in its slot colour")
        assertTrue(dragon.parts.none { it.outlined || it.dimmed })
        vm.onObjectsClicked()
        vm.onObjectExpandToggled("dragon")
        vm.onObjectRowTapped(objectId = "dragon", partId = "wing")
        val selected = vm.s.canvas.objects.single { it.id == "dragon" }.parts
        assertEquals(listOf(false, true), selected.map { it.outlined }, "the selected part gets the outline")
        assertEquals(listOf(true, false), selected.map { it.dimmed }, "the other parts of its object dim")
        vm.onObjectTapped("dragon")
        assertEquals(listOf(true, true), vm.s.canvas.objects.single { it.id == "dragon" }.parts.map { it.outlined }, "a canvas tap selects the whole object")
    }

    @Test
    fun multiColorAC14SingleSlotProjectsLookAsBefore() {
        val vm = viewModel()
        vm.import()
        vm.onArrangeDone()
        val obj = vm.s.canvas.objects.single()
        assertEquals(vm.filamentColor(), obj.color)
        assertTrue(obj.parts.isEmpty())
        assertEquals("1 part", vm.s.objectsBar!!.sub)
    }

    @Test
    fun multiColorAC11PickingASlotMarksAShownResultStale() {
        val vm = twoSlotsWithParts()
        vm.onObjectSwatchTapped(objectId = "cube")
        vm.onSlotPicked(1)
        assertNull(vm.s.preview, "a plate edit leaves the preview like other plate edits")
        assertNotNull(vm.s.sliceButton)
    }

    @Test
    fun multiColorAC42FreeUsersPickingAnotherSlotThanOneSeeThePaywall() {
        val pro = de.crysxd.pocketknife.feature.pro.TestPro(de.crysxd.pocketknife.feature.pro.ProTier.Free)
        val vm = twoSlotsWithParts(pro = pro)
        vm.onObjectsClicked()
        vm.onObjectSwatchTapped(objectId = "cube")
        assertEquals(listOf(null, "Pro"), vm.s.objects!!.picker!!.rows.map { it.badge }, "slots other than 1 carry the Pro badge")
        vm.onSlotPicked(0)
        assertNull(pro.pending, "slot 1 stays free")
        vm.onObjectSwatchTapped(objectId = "cube")
        vm.onSlotPicked(1)
        assertEquals(de.crysxd.pocketknife.feature.pro.ProFeature.MultiColor, pro.pending?.feature)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, vm.stored.objects.single { it.id == "cube" }.filamentSlot, "nothing changed yet")
        pro.gate.grant()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, vm.stored.objects.single { it.id == "cube" }.filamentSlot, "granted: the pick is applied")
    }

    @Test
    fun multiColorAC43FreeUsersKeepAllSlotsAndColoursOnCanvasAndInTheSheet() {
        val pro = de.crysxd.pocketknife.feature.pro.TestPro(de.crysxd.pocketknife.feature.pro.ProTier.Free)
        val vm = twoSlotsWithParts(pro = pro, cubeSlot = 1)
        val colors = vm.filaments.state.value.tray!!.pills.map { it.color }
        assertEquals(colors[1], vm.s.canvas.objects.single { it.id == "cube" }.color)
        assertEquals(colors, vm.s.canvas.objects.single { it.id == "dragon" }.parts.map { it.color })
        vm.onObjectsClicked()
        assertEquals(colors[1], vm.s.objects!!.rows.single { it.key == "cube" }.swatchColors.single())
        assertEquals("Slot 2", vm.s.objects!!.rows.single { it.key == "cube" }.sub.substringBefore(" ·"))
        assertEquals(2, vm.s.objects!!.rows.single { it.key == "dragon" }.swatchColors.size)
    }

    // ---- multi-color prime tower (multi-color spec AC15 to AC18) ----

    private fun estimate(
        printed: Boolean = true,
        collides: List<Int> = emptyList(),
        outside: Boolean = false,
        slots: List<Int> = listOf(1, 2),
        compacted: de.crysxd.pocketknife.engine.CompactedTower? = null,
    ) = de.crysxd.pocketknife.engine.WipeTowerEstimate(
        printed = printed,
        width = 45.0,
        depth = 40.0,
        brimWidth = 3.0,
        autoX = 190.0,
        autoY = 200.0,
        x = 15.0,
        y = 220.0,
        rotation = 0.0,
        outline = listOf(0.0 to 0.0, 45.0 to 0.0, 45.0 to 40.0, 0.0 to 40.0),
        usedSlots = slots,
        collides = collides,
        outside = outside,
        compacted = compacted,
    )

    /** Two slots, objects "Cube" and "Dragon.3mf", the prime tower switched on, the engine's estimate [e] settled. */
    private fun towerVm(e: de.crysxd.pocketknife.engine.WipeTowerEstimate? = estimate()): EditorViewModel {
        engine.tower = e
        val vm = twoSlotsWithParts()
        settleTower(vm)
        if (vm.s.canvas.tower == null && e != null) {
            // The profile has the tower off: select it through the print changes (what the panel's switch writes) via the debug path.
            vm.debugEnableTower()
            settleTower(vm)
        }
        return vm
    }

    private fun settleTower(vm: EditorViewModel) {
        dispatcher.scheduler.advanceTimeBy(1000)
        dispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun multiColorAC15CanvasShowsTheTowerAtTheAutomaticPositionInBandsOfTheUsedSlots() {
        val vm = towerVm()
        val tower = vm.s.canvas.tower!!
        assertEquals(190.0, tower.x)
        assertEquals(200.0, tower.y)
        assertEquals(4, tower.outline.size)
        assertEquals(3.0, tower.brim)
        assertEquals(2, tower.colors.size, "one band per used slot")
        assertTrue(tower.height > 1.0, "as tall as the tallest object")
        assertFalse(tower.selected)
        assertFalse(tower.error)
        // The estimate asked for the automatic position first, then checked collisions there.
        assertTrue(engine.towerRequests.any { it.overrides["wipe_tower_x"] == "190.0" })
    }

    @Test
    fun multiColorAC15TheTowerStaysWhileSlicingAndIsBackAtOnceAfterThePreview() {
        val vm = towerVm()
        vm.onSliceClicked()
        dispatcher.scheduler.runCurrent()
        assertNotNull(vm.s.progress)
        assertNotNull(vm.s.canvas.tower, "the plate is still on screen while slicing")
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output)
        dispatcher.scheduler.runCurrent()
        assertNull(vm.s.canvas.tower, "the toolpath preview draws the real tower")
        vm.onBackClicked()
        dispatcher.scheduler.runCurrent()
        assertNotNull(vm.s.canvas.tower, "back on the plate at once (the estimate was kept)")
    }

    @Test
    fun multiColorAC15NoTowerWithOneUsedSlotOrWhenOrcaPrintsNone() {
        val vm = towerVm(estimate(printed = false))
        assertNull(vm.s.canvas.tower)
        val single = viewModel()
        single.import()
        settleTower(single)
        assertNull(single.s.canvas.tower, "one slot: no tower")
    }

    @Test
    fun multiColorAC16DragStoresThePositionWithTheProjectAndArrangeKeepsTheTowerFree() {
        val vm = towerVm()
        vm.onTowerTapped()
        vm.onTowerMoved(x = 120.04, y = 80.0)
        settleTower(vm)
        val tower = vm.s.canvas.tower!!
        assertEquals(120.0, tower.x)
        assertEquals(80.0, tower.y)
        vm.onTowerDone()
        // Saved (debounced) with the project, in plate coordinates.
        dispatcher.scheduler.advanceTimeBy(2000)
        assertEquals(120.0, vm.stored.primeTower!!.x)
        // Arrange all treats the tower footprint (body + brim) as a fixed obstacle.
        vm.onArrangeAll()
        settleTower(vm)
        val fixed = arranger.requests.last().items.filter { it.fixed && it.id.startsWith("fixed-area") }
        assertEquals(1, fixed.size)
        assertEquals(120.0 - 3.0, fixed.single().hull.minOf { it[0] })
        assertEquals(120.0 + 45.0 + 3.0, fixed.single().hull.maxOf { it[0] })
    }

    @Test
    fun multiColorAC16CompactedTowerSendsItsKeepOutAndObjectHeightsToArrange() {
        // Orca 2.5.3: "No sparse layers" keeps the tower low; arrange gets its zone (at the tower's position) and the clearances.
        val zone = listOf(-5.0 to -5.0, 50.0 to -5.0, 50.0 to 45.0, -5.0 to 45.0)
        val vm = towerVm(estimate(compacted = de.crysxd.pocketknife.engine.CompactedTower(zone = zone, bodyRadius = 65.0, nozzleHeight = 4.0, rodHeight = 36.0, rodDistance = 34.0)))
        vm.onArrangeAll()
        settleTower(vm)
        val request = arranger.requests.last()
        val tower = assertNotNull(request.tower)
        assertEquals(190.0 - 5.0, tower.hull.minOf { it[0] }, "zone relative to the automatic anchor")
        assertEquals(200.0 + 45.0, tower.hull.maxOf { it[1] })
        assertEquals(65.0, tower.bodyRadius)
        assertEquals(4.0, tower.nozzleHeight)
        assertEquals(36.0, tower.rodHeight)
        assertEquals(34.0, tower.rodDistance)
        assertTrue(request.items.filter { !it.id.startsWith("fixed-area") }.all { it.height > 0.0 }, "object heights are sent: ${request.items}")
        // The plain footprint stays a fixed obstacle as before.
        assertEquals(1, request.items.count { it.fixed && it.id.startsWith("fixed-area") })
    }

    @Test
    fun multiColorAC16TowerWithSparseLayersArrangesWithoutKeepOutOrHeights() {
        val vm = towerVm()
        vm.onArrangeAll()
        settleTower(vm)
        val request = arranger.requests.last()
        assertNull(request.tower)
        assertTrue(request.items.all { it.height == 0.0 })
    }

    @Test
    fun `AC17 tab change closes the tower panel`() {
        val vm = towerVm()
        for (act in listOf<() -> Unit>({ vm.onTabClicked(Tab.Filaments) }, { vm.onTabClicked(Tab.Slice) }, { vm.onTabClicked(Tab.Printer) })) {
            vm.onTowerTapped()
            assertNotNull(vm.s.tower)
            act()
            assertNull(vm.s.tower)
        }
    }

    @Test
    fun `AC53 Rib walls hide the tower width`() {
        val vm = towerVm()
        vm.onTowerTapped()
        val panel = vm.s.tower!!
        assertEquals("Rib", panel.wallValue)
        assertFalse(panel.widthShown)
        assertFalse(panel.canNarrower)
        assertFalse(panel.canWider)
        vm.onTowerWidthStepped(direction = 1)
        settleTower(vm)
        assertNull(vm.stored.changes.print["prime_tower_width"], "a stepper tap does nothing with Rib walls")
        assertEquals(listOf("rib", "rectangle"), panel.wallOptions.map { it.id }.filter { it != "cone" })
    }

    @Test
    fun `AC53 Rectangle walls show the width and refresh the engine estimate`() {
        val vm = towerVm()
        vm.onTowerTapped()
        val requests = engine.towerRequests.size
        vm.onTowerWallTypeSelected(id = "rectangle")
        settleTower(vm)
        assertEquals("rectangle", vm.stored.changes.print["wipe_tower_wall_type"])
        assertTrue(engine.towerRequests.size > requests, "a new wall type asks the engine for the tower again")
        val panel = vm.s.tower!!
        assertEquals("Rectangle", panel.wallValue)
        assertTrue(panel.widthShown)
        vm.onTowerWidthStepped(direction = 1)
        settleTower(vm)
        assertNotNull(vm.stored.changes.print["prime_tower_width"])
        vm.onTowerWallTypeSelected(id = "bogus")
        settleTower(vm)
        assertEquals("rectangle", vm.stored.changes.print["wipe_tower_wall_type"], "unknown ids are ignored")
    }

    @Test
    fun `AC15 a project that opens with its tower does not animate it`() {
        engine.tower = estimate()
        val vm = twoSlotsWithParts()
        settleTower(vm)
        vm.debugEnableTower()
        settleTower(vm)
        val toggles = vm.s.canvas.towerToggle
        vm.onBackClicked()
        dispatcher.scheduler.advanceUntilIdle()
        val reopened = viewModel(projectId = vm.stored.id)
        settleTower(reopened)
        assertNotNull(reopened.s.canvas.tower)
        assertEquals(0, reopened.s.canvas.towerToggle, "opening is not the tower arriving (the first editor counted $toggles)")
    }

    @Test
    fun `AC15 the canvas animates the tower coming and going on the same plate`() {
        val vm = towerVm()
        val start = vm.s.canvas.towerToggle
        vm.onTowerTapped()
        vm.onTowerSwitchToggled()
        settleTower(vm)
        assertEquals(start + 1, vm.s.canvas.towerToggle, "switched off")
        vm.onTowerTapped()
        vm.filaments.onSettingsTowerSwitchToggled()
        settleTower(vm)
        assertEquals(start + 2, vm.s.canvas.towerToggle, "switched on")
        vm.onTowerWallTypeSelected(id = "rectangle")
        settleTower(vm)
        assertEquals(start + 2, vm.s.canvas.towerToggle, "a new look is not coming or going")
    }

    @Test
    fun `AC53 the canvas changes the tower's rib look together with its new size`() {
        val vm = towerVm()
        assertEquals(8.0, vm.s.canvas.tower!!.ribWidth, "Rib walls (the default) draw the ribs")
        vm.onTowerTapped()
        vm.onTowerWallTypeSelected(id = "rectangle")
        dispatcher.scheduler.runCurrent()
        assertEquals(8.0, vm.s.canvas.tower!!.ribWidth, "until the engine's estimate for Rectangle arrives, the old look stays")
        settleTower(vm)
        assertNull(vm.s.canvas.tower!!.ribWidth, "the new estimate brings the plain look")
    }

    @Test
    fun `AC53 Cone is offered only where Orca supports it and a stored cone shows as Rectangle elsewhere`() {
        val vm = towerVm()
        vm.onTowerTapped()
        val offersCone = vm.s.tower!!.wallOptions.any { it.id == "cone" }
        vm.onTowerWallTypeSelected(id = "cone")
        settleTower(vm)
        if (offersCone) {
            assertEquals("Cone", vm.s.tower!!.wallValue)
        } else {
            assertNull(vm.stored.changes.print["wipe_tower_wall_type"], "cone cannot be chosen here")
        }
    }

    @Test
    fun `brim width minus 1 reads Auto and other values in mm`() {
        assertEquals("Auto", Strings.MultiColor.towerBrim(-1))
        assertEquals("0 mm", Strings.MultiColor.towerBrim(0))
        assertEquals("3 mm", Strings.MultiColor.towerBrim(3))
    }

    @Test
    fun multiColorAC17TapSelectsTheTowerAndThePanelEditsTheProjectsPrintSettings() {
        val vm = towerVm()
        vm.onObjectTapped("cube")
        assertNotNull(vm.s.arrange)
        vm.onTowerTapped()
        assertNull(vm.s.arrange, "objects are deselected")
        assertNull(vm.s.objectsBar)
        assertTrue(vm.s.canvas.tower!!.selected)
        val panel = vm.s.tower!!
        assertEquals("Prime tower", panel.title)
        assertTrue(panel.subtitle.endsWith(" · 45 × 40 mm"), panel.subtitle)
        assertTrue(panel.on)
        vm.onTowerWallTypeSelected(id = "rectangle")
        settleTower(vm)
        val width = vm.s.tower!!.widthValue
        vm.onTowerWidthStepped(direction = 1)
        settleTower(vm)
        assertNotEquals(width, vm.s.tower!!.widthValue)
        assertEquals("prime_tower_width", vm.stored.changes.print.keys.single { it == "prime_tower_width" })
        vm.onTowerBrimStepped(direction = 1)
        settleTower(vm)
        assertEquals("4 mm", vm.s.tower!!.brimValue)
        vm.onTowerSwitchToggled()
        settleTower(vm)
        assertFalse(vm.s.tower!!.on)
        assertEquals("Off", vm.s.tower!!.subtitle)
        assertNull(vm.s.canvas.tower, "switched off: no tower block")
        vm.onTowerSwitchToggled()
        settleTower(vm)
        assertTrue(vm.s.tower!!.on)
        // All settings: the Multi-color section as its own sheet; the tower panel and the tab stay.
        val sheetBefore = vm.s.sheet?.tab
        vm.onTowerAllSettingsClicked()
        assertNotNull(vm.s.tower, "the tower stays selected under the sheet")
        assertEquals(sheetBefore, vm.s.sheet?.tab)
        assertTrue(vm.prints.state.value.editor!!.state.value.direct)
        vm.prints.state.value.editor!!.onCancel()
        settleTower(vm)
        assertNull(vm.prints.state.value.editor)
        assertNotNull(vm.s.tower)
        vm.onEmptyCanvasTapped()
        assertNull(vm.s.tower, "an empty tap deselects the tower")
    }

    @Test
    fun multiColorAC18CollisionTurnsTheTowerRedDisablesSliceAndPlaceAutomaticallyResets() {
        val vm = towerVm(estimate(collides = listOf(0)))
        assertTrue(vm.s.canvas.tower!!.error)
        assertFalse(vm.s.sliceButton!!.enabled, "Slice waits until the tower is free")
        assertEquals("The prime tower touches Cube. Drag it to a free spot or tap Place automatically.", vm.s.warning)
        vm.onSliceClicked()
        assertTrue(engine.requests.isEmpty(), "no slice starts")
        vm.onTowerTapped()
        val panel = vm.s.tower!!
        assertTrue(panel.error)
        assertEquals("The prime tower touches Cube. Drag it to a free spot or tap Place automatically.", panel.errorText)
        assertEquals("Touches Cube", panel.subtitle)
        vm.onTowerMoved(x = 60.0, y = 60.0)
        settleTower(vm)
        assertEquals(60.0, vm.s.canvas.tower!!.x)
        vm.onTowerPlaceAutomatically()
        settleTower(vm)
        assertEquals(190.0, vm.s.canvas.tower!!.x, "back at the automatic position")
        dispatcher.scheduler.advanceTimeBy(2000)
        assertNull(vm.stored.primeTower)
        // Free again: Slice is back.
        engine.tower = estimate()
        vm.onTowerMoved(x = 100.0, y = 100.0)
        settleTower(vm)
        vm.onTowerDone()
        assertTrue(vm.s.sliceButton!!.enabled)
        assertTrue(vm.s.warning?.contains("prime tower") != true, "no tower text any more")
    }

    @Test
    fun multiColorAC18TowerOffTheBedBlocksSliceWithItsOwnText() {
        val vm = towerVm(estimate(outside = true))
        assertTrue(vm.s.canvas.tower!!.error)
        assertFalse(vm.s.sliceButton!!.enabled)
        assertEquals("The prime tower is off the bed. Drag it onto the bed or tap Place automatically.", vm.s.warning)
    }

    // ---- Multi-color: preview colour + layer items (AC29 to AC36) -----------------------------------------------------------------

    /** The canvas parsed the G-code: [layers] layers of 10 moves at Z = 0.2 mm steps, printing with [tools]. */
    private fun EditorViewModel.toolpathsLoaded(layers: Int = 240, tools: List<Int> = listOf(0)) {
        onCanvasEvent(
            CanvasEvent.ToolpathsLoaded(
                layerEnds = (1..layers).map { it * 10 },
                features = listOf(CanvasEvent.Feature(name = "Outer wall", color = 0xFFFF7D38)),
                layerZ = (1..layers).map { kotlin.math.round(it * 0.2 * 1000) / 1000 },
                tools = tools,
            ),
        )
        dispatcher.scheduler.advanceUntilIdle()
    }

    /** Finishes the slice that is running (the re-slice after an item change) and loads its toolpaths. */
    private fun EditorViewModel.finishRunningSlice(tools: List<Int> = listOf(0), filaments: List<de.crysxd.pocketknife.engine.FilamentUsage> = emptyList()) {
        dispatcher.scheduler.runCurrent()
        val output = engine.requests.last().outputPath
        Files.writeText(output, "G1 X1 E1\n")
        engine.complete(output, filaments = filaments, changes = if (filaments.size > 1) 5 else 0)
        dispatcher.scheduler.advanceUntilIdle()
        toolpathsLoaded(tools = tools)
    }

    /** One filament on the plate (one cube), sliced and with its toolpaths at layer 150 (Z 30 mm). */
    private fun singleFilamentPreview(pro: de.crysxd.pocketknife.feature.pro.ProAccess? = null, pauseScript: String? = null): EditorViewModel {
        val vm = viewModel(pro = pro)
        vm.import()
        if (pauseScript != null) vm.debugPrinterChange(key = "machine_pause_gcode", value = pauseScript)
        dispatcher.scheduler.advanceUntilIdle()
        vm.sliceAndComplete()
        vm.toolpathsLoaded()
        vm.onLayerChanged(150)
        return vm
    }

    /** Two slots, one cube on slot 1: a filament change is possible. */
    private fun twoSlotsOneCube(): EditorViewModel {
        val first = viewModel()
        first.withSlots(newFilament(), newFilament())
        val vm = viewModel(projectId = first.stored.id).also { dispatcher.scheduler.advanceUntilIdle() }
        vm.sliceAndComplete(filaments = listOf(usage(1, 20.0, 6000.0)))
        vm.toolpathsLoaded()
        vm.onLayerChanged(150)
        return vm
    }

    @Test
    fun multiColorAC29PreviewColoursByFilamentWithASwitchOnlyWhenSeveralFilamentsWereUsed() {
        val vm = twoSlotsWithParts()
        vm.sliceAndComplete(filaments = listOf(usage(1, 14.0, 4000.0), usage(2, 21.0, 7000.0)), changes = 46)
        vm.toolpathsLoaded(tools = listOf(0, 1))
        val items = vm.s.preview!!.layerItems!!
        val mode = items.colorMode!!
        assertFalse(mode.byFilament, "multi-color results default to by feature")
        assertEquals("Color by feature", mode.currentLabel)
        assertNull(vm.s.canvas.toolColors)
        vm.onColorModeSelected(byFilament = true)
        assertEquals("Color by filament", mode.filamentLabel)
        assertEquals("Color by feature", mode.featureLabel)
        val colors = vm.s.canvas.toolColors!!
        assertEquals(2, colors.size, "one colour per slot, the page picks by the G-code's T<n>")
        assertEquals(colors, vm.s.preview!!.legend.map { it.color }, "legend chips = the used slots' swatches")
        assertEquals(2, vm.s.preview!!.legend.size)
        assertEquals("Color by filament", vm.s.preview!!.layerItems!!.colorMode!!.currentLabel)
        vm.onColorModeSelected(byFilament = false)
        assertNull(vm.s.canvas.toolColors)
        assertEquals(listOf("Outer wall"), vm.s.preview!!.legend.map { it.label })
        assertFalse(vm.s.preview!!.layerItems!!.colorMode!!.byFilament)
        // One filament: no switch, colour by feature as before.
        val single = singleFilamentPreview()
        assertNull(single.s.preview!!.layerItems!!.colorMode)
        assertNull(single.s.canvas.toolColors)
    }

    @Test
    fun multiColorAC30PlusAtTheCurrentLayerOpensTheMenuWithPauseFilamentChangeAndCustom() {
        val vm = singleFilamentPreview()
        val items = vm.s.preview!!.layerItems!!
        assertEquals("Add at layer 150", items.addLabel)
        assertNull(items.menu)
        vm.onLayerAddClicked()
        val menu = vm.s.preview!!.layerItems!!.menu!!
        assertEquals("At layer 150 \u00b7 30.00 mm", menu.title)
        assertEquals(listOf("Pause", "Filament change", "Custom G-code"), menu.items.map { it.label })
        vm.onLayerAddDismissed()
        assertNull(vm.s.preview!!.layerItems!!.menu)
    }

    @Test
    fun multiColorAC31PauseAddsDirectlyWithAnUndoToastAndTheEngineGetsTheItem() {
        val vm = singleFilamentPreview()
        vm.onLayerAddPicked(LayerItemType.Pause)
        assertEquals("Pause added at layer 150", vm.s.toast!!.message)
        assertEquals("Undo", vm.s.toast!!.actionLabel)
        val item = vm.s.preview?.layerItems?.markers.orEmpty().singleOrNull()
        assertNull(item, "the result is being sliced again")
        val request = engine.requests.last()
        assertEquals(listOf(PlateLayerItem(printZ = 30.0, type = "pause")), request.plate!!.layerItems)
        vm.finishRunningSlice()
        val marker = vm.s.preview!!.layerItems!!.markers.single()
        assertEquals(LayerItemType.Pause, marker.type)
        assertEquals(150, marker.layer)
        vm.onToastActionClicked()
        assertNull(engine.requests.last().plate!!.layerItems, "undo slices without the item")
        vm.finishRunningSlice()
        assertTrue(vm.s.preview!!.layerItems!!.markers.isEmpty())
    }

    @Test
    fun multiColorAC31PrinterWithoutPauseScriptWarnsAndTheActionWritesM601AsAPrinterChange() {
        val vm = singleFilamentPreview(pauseScript = "")
        assertTrue(vm.s.preview!!.warnings.isEmpty(), "no pause item, no warning")
        vm.onLayerAddPicked(LayerItemType.Pause)
        vm.finishRunningSlice()
        val warning = vm.s.preview!!.warnings.single()
        assertEquals("pause", warning.id)
        assertEquals("Set up pause (M601)", warning.actionLabel)
        vm.onResultWarningClicked("pause")
        dispatcher.scheduler.advanceUntilIdle()
        assertNull(vm.s.preview, "the result is stale: slice again")
        assertEquals("Pause set up. Slice again.", vm.s.toast!!.message)
        vm.onSliceClicked()
        vm.finishRunningSlice()
        assertTrue(vm.s.preview!!.warnings.isEmpty(), "the printer now has a pause script")
        assertEquals("M601", engine.requests.last().configPath!!.let { Files.readText(it)!! }.substringAfter("\"machine_pause_gcode\":\"").substringBefore("\""))
    }

    @Test
    fun multiColorAC32FilamentChangeIsOffWithOneSlot() {
        val one = singleFilamentPreview()
        one.onLayerAddClicked()
        val off = one.s.preview!!.layerItems!!.menu!!.items.single { it.type == LayerItemType.FilamentChange }
        assertFalse(off.enabled)
        assertEquals("Add a second color first", off.hint)
        one.onLayerAddPicked(LayerItemType.FilamentChange)
        assertNull(one.s.preview!!.layerItems!!.sheet, "disabled: nothing opens")
    }

    @Test
    fun multiColorAC32AC36FilamentChangeIsNotOfferedWhenObjectsUseDifferentFilaments() {
        val multi = twoSlotsWithParts()
        multi.sliceAndComplete(filaments = listOf(usage(1, 14.0, 4000.0), usage(2, 21.0, 7000.0)))
        multi.toolpathsLoaded(tools = listOf(0, 1))
        multi.onLayerAddClicked()
        val items = multi.s.preview!!.layerItems!!.menu!!.items
        assertEquals(listOf(LayerItemType.Pause, LayerItemType.Custom), items.map { it.type }, "Filament change is hidden, not greyed out")
    }

    @Test
    fun multiColorAC32FilamentChangeSheetPicksTheSlotAndTheEngineGetsAToolChange() {
        val vm = twoSlotsOneCube()
        vm.onLayerAddPicked(LayerItemType.FilamentChange)
        val sheet = vm.s.preview!!.layerItems!!.sheet!!
        assertEquals(2, sheet.slots.size)
        assertEquals(1, sheet.slots.single { it.selected }.slot, "starts on the slot the plate does not print with")
        vm.onLayerItemSlotSelected(1)
        vm.onLayerItemDone()
        assertEquals(listOf(PlateLayerItem(printZ = 30.0, type = "tool_change", extruder = 2)), engine.requests.last().plate!!.layerItems)
        dispatcher.scheduler.advanceTimeBy(1_000) // the autosave; the slice's progress ticker never goes idle
        assertEquals(LayerItemType.FilamentChange, vm.stored.layerItems.single().type)
        assertEquals(1, vm.stored.layerItems.single().slot)
    }

    @Test
    fun multiColorAC33CustomGcodeSheetHasTheLayerZAMonospaceFieldAndAnEmptyFieldIsNotCreated() {
        val vm = singleFilamentPreview()
        vm.onLayerAddPicked(LayerItemType.Custom)
        val sheet = vm.s.preview!!.layerItems!!.sheet!!
        assertEquals("Custom G-code", sheet.selectorName)
        assertEquals("1 of 1 \u00b7 1 item in this file", sheet.selectorSubtitle)
        assertEquals("150", sheet.layerValue)
        assertEquals("30.00 mm", sheet.zText)
        assertEquals("Runs once when layer 150 starts.", sheet.note)
        val slices = engine.requests.size
        vm.onLayerItemDone()
        assertNull(vm.s.preview!!.layerItems!!.sheet)
        assertTrue(vm.stored.layerItems.isEmpty(), "an empty field creates nothing")
        assertEquals(slices, engine.requests.size, "no re-slice")
        assertNull(vm.s.toast, "no toast")
        vm.onLayerAddPicked(LayerItemType.Custom)
        vm.onLayerItemGcodeChanged("M117 Check the wings\nG4 S5")
        vm.onLayerItemDone()
        assertEquals(listOf(PlateLayerItem(printZ = 30.0, type = "custom", gcode = "M117 Check the wings\nG4 S5")), engine.requests.last().plate!!.layerItems)
    }

    /** Pause at 150 and custom G-code "M300" at 80, sliced, slider at 80; the sheet is closed. */
    private fun EditorViewModel.pauseAt150AndCustomAt80() {
        onLayerAddPicked(LayerItemType.Pause)
        finishRunningSlice()
        onLayerChanged(80)
        onLayerAddPicked(LayerItemType.Custom)
        onLayerItemGcodeChanged("M300")
        onLayerItemDone()
        finishRunningSlice()
    }

    @Test
    fun multiColorAC34MarkersOpenTheirSheetAndTrashDeletesWithAnUndoToast() {
        val vm = singleFilamentPreview()
        vm.pauseAt150AndCustomAt80()
        assertEquals(80, vm.s.preview!!.layer, "the slider stays where it was")
        val markers = vm.s.preview!!.layerItems!!.markers
        assertEquals(setOf(LayerItemType.Pause to 150, LayerItemType.Custom to 80), markers.map { it.type to it.layer }.toSet())
        assertTrue(markers.any { it.accessibilityLabel == "Pause at layer 150" })
        vm.onLayerMarkerTapped(markers.single { it.type == LayerItemType.Custom }.id)
        val sheet = vm.s.preview!!.layerItems!!.sheet!!
        assertEquals("80", sheet.layerValue)
        assertEquals("M300", sheet.gcode)
        assertEquals("Custom G-code", sheet.selectorName)
        vm.onLayerItemDeleted()
        assertNull(vm.s.preview?.layerItems?.sheet)
        assertEquals("Custom G-code removed", vm.s.toast!!.message)
        vm.finishRunningSlice()
        assertEquals(1, vm.s.preview!!.layerItems!!.markers.size)
        vm.onToastActionClicked()
        vm.finishRunningSlice()
        assertEquals(2, vm.s.preview!!.layerItems!!.markers.size, "undo brings the custom item back")
        assertEquals("M300", vm.stored.layerItems.single { it.type == LayerItemType.Custom }.gcode)
    }

    @Test
    fun multiColorAC34SelectorListGroupsItemsByTypeAndCountsWithinTheType() {
        val vm = singleFilamentPreview()
        vm.pauseAt150AndCustomAt80()
        vm.onLayerChanged(10)
        vm.onLayerAddPicked(LayerItemType.Pause)
        vm.onLayerItemDone()
        vm.finishRunningSlice()
        val pause150 = vm.s.preview!!.layerItems!!.markers.single { it.layer == 150 }
        vm.onLayerMarkerTapped(pause150.id)
        val sheet = vm.s.preview!!.layerItems!!.sheet!!
        assertEquals("Pause", sheet.selectorName)
        assertEquals("2 of 2 \u00b7 3 items in this file", sheet.selectorSubtitle)
        assertEquals(listOf("PAUSES", "CUSTOM G-CODE"), sheet.listGroups.map { it.title }, "empty groups are left out")
        assertEquals(listOf("Layer 10", "Layer 150"), sheet.listGroups[0].rows.map { it.label })
        assertEquals(listOf(false, true), sheet.listGroups[0].rows.map { it.selected })
        assertEquals("30.00 mm", sheet.listGroups[0].rows[1].z)
    }

    @Test
    fun multiColorAC34SwitchingItemsKeepsDraftsAndDoneAppliesAllWithOneReSlice() {
        val vm = singleFilamentPreview()
        vm.pauseAt150AndCustomAt80()
        val markers = vm.s.preview!!.layerItems!!.markers
        vm.onLayerMarkerTapped(markers.single { it.type == LayerItemType.Custom }.id)
        vm.onLayerItemGcodeChanged("M301")
        vm.onLayerItemPicked(markers.single { it.type == LayerItemType.Pause }.id)
        vm.onLayerItemLayerStepped(1)
        assertEquals("151", vm.s.preview!!.layerItems!!.sheet!!.layerValue)
        vm.onLayerItemPicked(markers.single { it.type == LayerItemType.Custom }.id)
        assertEquals("M301", vm.s.preview!!.layerItems!!.sheet!!.gcode, "the draft survives the switch")
        val slices = engine.requests.size
        assertEquals(setOf("M300"), vm.stored.layerItems.mapNotNull { it.gcode.takeIf { g -> g.isNotEmpty() } }.toSet(), "nothing stored while the sheet is open")
        vm.onLayerItemDone()
        assertEquals(slices + 1, engine.requests.size, "one re-slice for both edits")
        val sent = engine.requests.last().plate!!.layerItems!!
        assertEquals(setOf(PlateLayerItem(printZ = 30.2, type = "pause"), PlateLayerItem(printZ = 16.0, type = "custom", gcode = "M301")), sent.toSet())
        assertEquals("Layer items updated", vm.s.toast!!.message)
        vm.finishRunningSlice()
        vm.onToastActionClicked()
        assertEquals(setOf(PlateLayerItem(printZ = 30.0, type = "pause"), PlateLayerItem(printZ = 16.0, type = "custom", gcode = "M300")), engine.requests.last().plate!!.layerItems!!.toSet(), "undo restores all items as before the sheet opened")
    }

    @Test
    fun multiColorAC34NothingChangedMeansNoReSliceAndNoToast() {
        val vm = singleFilamentPreview()
        vm.pauseAt150AndCustomAt80()
        vm.onToastExpired()
        val slices = engine.requests.size
        vm.onLayerMarkerTapped(vm.s.preview!!.layerItems!!.markers.first().id)
        vm.onLayerItemDone()
        assertNull(vm.s.preview!!.layerItems!!.sheet)
        assertEquals(slices, engine.requests.size)
        assertNull(vm.s.toast)
    }

    @Test
    fun multiColorAC34LayerStepperSkipsOccupiedLayersAndStopsAtTheEnds() {
        val vm = singleFilamentPreview()
        vm.pauseAt150AndCustomAt80()
        vm.onLayerChanged(148)
        vm.onLayerAddPicked(LayerItemType.Custom)
        vm.onLayerItemGcodeChanged("M1")
        assertEquals("148", vm.s.preview!!.layerItems!!.sheet!!.layerValue)
        vm.onLayerItemLayerStepped(1)
        assertEquals("149", vm.s.preview!!.layerItems!!.sheet!!.layerValue)
        vm.onLayerItemLayerStepped(1)
        assertEquals("151", vm.s.preview!!.layerItems!!.sheet!!.layerValue, "layer 150 has the pause")
        vm.onLayerItemLayerStepped(-1)
        assertEquals("149", vm.s.preview!!.layerItems!!.sheet!!.layerValue)
        repeat(300) { vm.onLayerItemLayerStepped(1) }
        val top = vm.s.preview!!.layerItems!!.sheet!!
        assertEquals("240", top.layerValue)
        assertFalse(top.canLayerUp)
        assertTrue(top.canLayerDown)
        repeat(158) { vm.onLayerItemLayerStepped(-1) }
        assertEquals("81", vm.s.preview!!.layerItems!!.sheet!!.layerValue)
        vm.onLayerItemLayerStepped(-1)
        assertEquals("79", vm.s.preview!!.layerItems!!.sheet!!.layerValue, "layer 80 has the custom item")
        repeat(300) { vm.onLayerItemLayerStepped(-1) }
        val bottom = vm.s.preview!!.layerItems!!.sheet!!
        assertEquals("1", bottom.layerValue)
        assertFalse(bottom.canLayerDown)
        assertTrue(bottom.canLayerUp)
    }

    @Test
    fun multiColorAC35ChangingItemsSlicesAgainAndTheResultComesBackAtTheSameLayer() {
        val vm = singleFilamentPreview()
        val slices = engine.requests.size
        vm.onLayerAddPicked(LayerItemType.Pause)
        assertNotNull(vm.s.progress, "assumption: a full slice, not only G-code export")
        assertEquals(slices + 1, engine.requests.size)
        vm.finishRunningSlice()
        assertNull(vm.s.progress)
        assertEquals(150, vm.s.preview!!.layer)
        assertEquals(1, vm.s.preview!!.layerItems!!.markers.size)
    }

    @Test
    fun multiColorAC36PauseAndCustomGcodeAreFreeFilamentChangeNeedsTwoSlots() {
        val pro = de.crysxd.pocketknife.feature.pro.TestPro(de.crysxd.pocketknife.feature.pro.ProTier.Free)
        val vm = singleFilamentPreview(pro = pro.access)
        vm.onLayerAddClicked()
        val items = vm.s.preview!!.layerItems!!.menu!!.items
        assertTrue(items.single { it.type == LayerItemType.Pause }.enabled)
        assertTrue(items.single { it.type == LayerItemType.Custom }.enabled)
        assertFalse(items.single { it.type == LayerItemType.FilamentChange }.enabled)
        vm.onLayerAddPicked(LayerItemType.Custom)
        assertNotNull(vm.s.preview!!.layerItems!!.sheet, "no paywall for custom G-code")
        assertNull(pro.pending, "nothing asks for Pro")
        vm.onLayerItemDone()
        vm.onLayerAddPicked(LayerItemType.Pause)
        assertEquals("Pause added at layer 150", vm.s.toast!!.message)
    }

    // ---- clones together with multi-color (instances + multi-color specs) ----

    /** Selects the object, opens Copy with "Link copies" on and adds [count] clones. */
    private fun EditorViewModel.cloneOf(id: String, count: Int = 1) {
        onObjectTapped(id)
        onToolPicked(de.crysxd.pocketknife.feature.arrange.ArrangeTool.Copy)
        onLinkCopiesChanged(true)
        repeat(count - 1) { onCopiesStep(1) }
        onAddCopies()
        settleTower(this)
    }

    @Test
    fun `clones keep slot parts and part colours of the original`() {
        val vm = twoSlotsWithParts(cubeSlot = 1)
        val colors = vm.filaments.state.value.tray!!.pills.map { it.color }
        vm.cloneOf("dragon", count = 2)
        val stored = vm.stored.objects
        assertEquals(4, stored.size)
        val dragons = stored.filter { it.name == "Dragon.3mf" }
        assertEquals(3, dragons.size)
        assertEquals(1, dragons.mapNotNull { it.cloneGroup }.distinct().size, "one clone group")
        assertTrue(dragons.all { it.cloneGroup != null })
        assertTrue(dragons.all { d -> d.parts == dragons[0].parts && d.meshFile == dragons[0].meshFile }, "parts and meshes are shared")
        assertEquals(listOf(0, 1), dragons[2].parts.map { it.filamentSlot })
        val canvas = vm.s.canvas.objects.filter { it.parts.isNotEmpty() }
        assertEquals(3, canvas.size)
        for (c in canvas) assertEquals(colors, c.parts.map { it.color }, "every clone draws its parts in the slot colours")
    }

    @Test
    fun `slicing clones of a multi-part object sends one plate object with one instance per clone and the parts filaments`() {
        val vm = twoSlotsWithParts(cubeSlot = 1)
        vm.cloneOf("dragon", count = 2)
        vm.onArrangeDone()
        vm.onSliceClicked()
        val plate = engine.requests.last().plate!!
        assertEquals(listOf("Cube", "Dragon.3mf"), plate.objects.map { it.name })
        val dragon = plate.objects.single { it.name == "Dragon.3mf" }
        assertEquals(3, dragon.instances.size)
        assertEquals(listOf(1, 2), dragon.parts!!.map { it.filament })
        assertEquals(2, plate.objects.single { it.name == "Cube" }.filament)
    }

    @Test
    fun `the Objects sheet lists a clone group as one row with its clones and slot picks apply to the whole group`() {
        val vm = twoSlotsWithParts()
        vm.cloneOf("dragon", count = 2)
        vm.onObjectsClicked()
        val rows = vm.s.objects!!.rows
        assertEquals(listOf("Cube", "Dragon.3mf", "Clone 1", "Clone 2", "Clone 3"), rows.filter { it.level == 0 || it.clone }.map { it.name })
        val group = rows.single { it.countLabel == "×3" }
        assertEquals("Dragon.3mf", group.name)
        assertEquals(listOf(false, false, true), rows.filter { it.clone }.map { it.selected }, "the selected clone is checked")
        vm.onObjectSwatchTapped(objectId = vm.stored.objects.last().id)
        assertEquals("dragon", vm.s.objects!!.picker!!.anchor, "a swatch always works on the group's first clone")
        vm.onSlotPicked(1)
        dispatcher.scheduler.advanceUntilIdle()
        val dragons = vm.stored.objects.filter { it.name == "Dragon.3mf" }
        assertTrue(dragons.all { d -> d.filamentSlot == 1 && d.parts.map { it.filamentSlot } == listOf(1, 1) }, "all linked clones changed: ${dragons.map { it.parts }}")
        vm.onUndo()
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm.stored.objects.filter { it.name == "Dragon.3mf" }.all { d -> d.parts.map { it.filamentSlot } == listOf(0, 1) }, "undo restores every clone")
    }

    @Test
    fun `a part slot pick on the group row reaches the part of every clone`() {
        val vm = twoSlotsWithParts()
        vm.cloneOf("dragon")
        vm.onObjectsClicked()
        vm.onObjectExpandToggled("dragon")
        vm.onObjectSwatchTapped(objectId = "dragon", partId = "wing")
        vm.onSlotPicked(0)
        dispatcher.scheduler.advanceUntilIdle()
        val dragons = vm.stored.objects.filter { it.name == "Dragon.3mf" }
        assertEquals(2, dragons.size)
        assertTrue(dragons.all { d -> d.parts.map { it.filamentSlot } == listOf(0, 0) })
    }

    @Test
    fun `Fill bed with a prime tower on keeps every clone clear of the tower and undo restores the plate with its slots`() {
        val vm = towerVm()
        val before = vm.stored.objects
        vm.onObjectTapped("cube")
        vm.onToolPicked(de.crysxd.pocketknife.feature.arrange.ArrangeTool.Copy)
        vm.onLinkCopiesChanged(true)
        vm.onFillBed()
        settleTower(vm)
        val tower = vm.s.canvas.tower!!
        val rect = de.crysxd.pocketknife.model.Polygons.rectangle(
            tower.x - tower.brim, tower.y - tower.brim,
            45.0 + 2 * tower.brim, 40.0 + 2 * tower.brim,
        )
        val after = vm.stored.objects
        assertTrue(after.size > before.size + 5, "Fill bed added clones: ${after.size}")
        for (o in after.filter { it.id !in before.map { b -> b.id } }) {
            val hull = de.crysxd.pocketknife.feature.arrange.MeshHull.load(repository.meshPath(vm.stored.id, o))
            val footprint = de.crysxd.pocketknife.feature.arrange.PlateGeometry.footprint(hull, o.transform)
            assertFalse(de.crysxd.pocketknife.model.Polygons.overlap(footprint, rect), "${o.id} touches the prime tower")
            assertEquals(0, o.filamentSlot, "filament slot of the source is copied")
        }
        vm.onUndo()
        settleTower(vm)
        assertEquals(before.map { it.id to it.filamentSlot to it.parts }, vm.stored.objects.map { it.id to it.filamentSlot to it.parts }, "undo restores the objects, slots untouched")
    }

    @Test
    fun `deleting the original keeps the part meshes a clone still uses`() {
        val vm = twoSlotsWithParts()
        val project = vm.stored
        val dir = repository.meshesDir(project.id)
        for (name in listOf("obj-body.stl", "obj-wing.stl")) TestFiles.write("$dir/$name", TestFiles.boxStl(x = 1f, y = 1f, z = 1f))
        vm.cloneOf("dragon")
        vm.onObjectTapped("dragon")
        vm.onDeleteSelected()
        vm.onToastExpired()
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(Files.exists("$dir/obj-body.stl") && Files.exists("$dir/obj-wing.stl"), "the clone still needs the part meshes")
    }

    @Test
    fun `a delete toast keeps the part meshes of the deleted object for undo`() {
        val vm = twoSlotsWithParts()
        val dir = repository.meshesDir(vm.stored.id)
        TestFiles.write("$dir/obj-body.stl", TestFiles.boxStl(x = 1f, y = 1f, z = 1f))
        vm.onObjectTapped("dragon")
        vm.onDeleteSelected()
        vm.onToastExpired()
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(Files.exists("$dir/obj-body.stl"), "undo can still bring the object back")
        vm.onUndo()
        assertTrue(vm.s.canvas.objects.any { it.id == "dragon" && it.parts.size == 2 })
    }

    @Test
    fun `multi-plate AC33 Filament tile shows the slot of one object and a split dot for a multi-slot object`() {
        val vm = twoSlotsWithParts()
        vm.onObjectTapped("cube")
        val one = vm.s.arrange!!.filament
        assertEquals("Filament", one.label)
        assertEquals(1, one.colors.size)
        assertTrue(one.value.isNotEmpty() && !one.value.endsWith("filaments"))
        assertNull(one.picker)
        vm.onObjectTapped("dragon")
        val many = vm.s.arrange!!.filament
        assertEquals("2 filaments", many.value)
        assertEquals(2, many.colors.size)
        assertTrue(many.accessibilityLabel.contains("Dragon.3mf"))
    }

    @Test
    fun `multi-plate AC33 Filament tile opens the slot picker for the selected object and picking sets its slot`() {
        val vm = twoSlotsWithParts()
        vm.onObjectTapped("cube")
        vm.onArrangeFilamentClicked()
        val picker = vm.s.arrange!!.filament.picker!!
        assertEquals(SlotPickerState.ARRANGE_ANCHOR, picker.anchor)
        assertEquals("Cube", picker.target)
        assertEquals(2, picker.rows.size)
        assertTrue(picker.rows[0].current)
        vm.onSlotPicked(0)
        assertNull(vm.s.arrange!!.filament.picker)
        vm.onArrangeFilamentClicked()
        vm.onSlotPickerDismissed()
        assertNull(vm.s.arrange!!.filament.picker)
        vm.onObjectTapped("dragon")
        vm.onArrangeFilamentClicked()
        assertEquals("Dragon.3mf · all parts", vm.s.arrange!!.filament.picker!!.target)
        vm.onSlotPicked(0)
        assertEquals(listOf(0, 0), internalSlots(vm, "dragon"))
        assertTrue(!vm.s.arrange!!.filament.value.endsWith("filaments"), "all parts on one slot: its filament name")
        assertEquals(1, vm.s.arrange!!.filament.colors.size)
    }
}
