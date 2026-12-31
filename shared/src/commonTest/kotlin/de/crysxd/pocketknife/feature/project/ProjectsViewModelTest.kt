package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.profiles.testProjectProfiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.copyForIos
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.feature.editor.FileScratchProjectStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import de.crysxd.pocketknife.core.BlockingLoaderState
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import de.crysxd.pocketknife.feature.app.AppViewModel
import de.crysxd.pocketknife.feature.pro.DAY
import de.crysxd.pocketknife.feature.pro.InMemoryProPrefs
import de.crysxd.pocketknife.feature.pro.PaywallEntry
import de.crysxd.pocketknife.feature.pro.ProHarness
import de.crysxd.pocketknife.feature.pro.ProjectSaleBanner
import de.crysxd.pocketknife.feature.pro.SaleBannerState
import de.crysxd.pocketknife.feature.pro.SaleBanners
import de.crysxd.pocketknife.feature.pro.StoreEntitlement
import de.crysxd.pocketknife.feature.pro.StoreKind
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** One test per AC of the projects spec (Projects screen part). */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectsViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private var repoClock = FakeDateFormatter.at(2026, 11, 12, 14, 20)
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { repoClock })
    private val scratch = FileScratchProjectStore("$dir/scratch")
    private val preferences = InMemoryPreferences()
    private val threeMf = FakeThreeMf()
    private val profiles = testProjectProfiles(root = "$dir/profile-root", io = dispatcher)
    private val viewModels = mutableListOf<ProjectsViewModel>()
    private val pendingImports = PendingImportStore()
    private val now = FakeDateFormatter.at(2026, 11, 12, 18, 0)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() {
        viewModels.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private val crashFile = "$dir/last-crash.txt"

    private fun viewModel(saleBanner: ProjectSaleBanner? = null, review: de.crysxd.pocketknife.feature.review.ReviewPrompter? = null) = ProjectsViewModel(
        repository = repository,
        threeMf = threeMf,
        profiles = profiles,
        preferences = preferences,
        dateFormatter = FakeDateFormatter(),
        importFile = Files::copy,
        workDir = "$dir/work",
        ioDispatcher = dispatcher,
        scratch = scratch,
        scratchDir = "$dir/scratch",
        now = { now },
        pendingImports = pendingImports,
        saleBanner = saleBanner,
        review = review,
        crashFile = crashFile,
    ).also { viewModels += it }

    // region stopped-while-slicing

    private fun emptyProject(name: String) = repository.create(name = name, objects = emptyList()).id

    /** Far from the real clock so the crash file's write time is clearly before or after. */
    private val longAgo = 1_000L
    private val farAhead = 4_000_000_000_000L

    @Test
    fun `stopped AC2 a marker with the interrupted flag is deleted and shows nothing`() {
        val id = emptyProject("Vase")
        repository.markSliceRunning(id = id, startedAt = longAgo)
        repository.setSlicingInterrupted(id = id, value = true)
        val vm = viewModel()
        assertNull(vm.s.stoppedDialog)
        assertTrue(repository.sliceRunningMarkers().isEmpty())
        assertTrue(repository.isSlicingInterrupted(id), "left for the editor")
    }

    @Test
    fun `stopped AC2 a crash written after the slice start shows nothing and an older one does not count`() {
        val id = emptyProject("Vase")
        Files.writeText(crashFile, "crash")
        repository.markSliceRunning(id = id, startedAt = longAgo)
        assertNull(viewModel().s.stoppedDialog)
        assertTrue(repository.sliceRunningMarkers().isEmpty())

        repository.markSliceRunning(id = id, startedAt = farAhead)
        assertNotNull(viewModel().s.stoppedDialog)
    }

    @Test
    fun `stopped AC3 the dialog names the project and the OS`() {
        repository.markSliceRunning(id = emptyProject("Vase"), startedAt = longAgo)
        val dialog = assertNotNull(viewModel().s.stoppedDialog)
        val os = if (copyForIos) "iOS" else "Android"
        assertEquals("Slicing stopped", dialog.title)
        assertEquals(
            "$os stopped Future Factory Mobile Slicer while it was slicing “Vase”, most likely because slicing needed more memory than this device allows. " +
                "Try fewer or smaller objects per plate, or split them across plates.",
            dialog.message,
        )
        assertEquals("Open project", dialog.openLabel)
        assertEquals("OK", dialog.okLabel)
    }

    @Test
    fun `stopped AC4 every marker is deleted and the newest one is shown once`() {
        val old = emptyProject("Old")
        val new = emptyProject("New")
        repository.markSliceRunning(id = new, startedAt = 2_000L)
        repository.markSliceRunning(id = old, startedAt = 1_000L)
        val vm = viewModel()
        assertTrue("“New”" in assertNotNull(vm.s.stoppedDialog).message)
        assertTrue(repository.sliceRunningMarkers().isEmpty())
        assertNull(viewModel().s.stoppedDialog)
    }

    @Test
    fun `stopped AC5 Open project opens the editor and OK only dismisses`() {
        val id = emptyProject("Vase")
        repository.markSliceRunning(id = id, startedAt = longAgo)
        val open = viewModel()
        open.onStoppedDialogOpenClicked()
        assertNull(open.s.stoppedDialog)
        assertEquals(id, open.s.openEditor?.projectId)

        repository.markSliceRunning(id = id, startedAt = longAgo)
        val ok = viewModel()
        ok.onStoppedDialogDismissed()
        assertNull(ok.s.stoppedDialog)
        assertNull(ok.s.openEditor)
    }

    @Test
    fun `stopped AC6 a deleted project shows nothing`() {
        val id = emptyProject("Vase")
        repository.markSliceRunning(id = id, startedAt = longAgo)
        repository.markDeleted(id)
        repository.purgePending()
        assertNull(viewModel().s.stoppedDialog)
        assertTrue(repository.sliceRunningMarkers().isEmpty())
    }

    // endregion

    /** An eligible prompter (three slices on two days, store build). */
    private fun eligiblePrompter(): de.crysxd.pocketknife.feature.review.ReviewPrompter {
        preferences.reviewSliceCount = 3
        preferences.reviewSliceDays = 2
        return de.crysxd.pocketknife.feature.review.ReviewPrompter(preferences = preferences, appVersion = "1.0.8", clock = { now }, localDay = { 0 })
            .also { it.debugBuild = false }
    }

    // region store review AC6a / AC7

    @Test
    fun `store review AC6a the list asks when it becomes visible and after the editor closes and after settings close`() {
        val vm = viewModel(review = eligiblePrompter())
        val app = AppViewModel()
        vm.bindNavigation(app.state)
        assertTrue(vm.s.requestReview, "app start with the list visible")
        assertEquals(now, preferences.reviewLastAskedAt, "AC7: written when the flag is set")
        assertEquals("1.0.8", preferences.reviewLastAskedVersion)
        vm.onReviewRequestHandled()
        assertFalse(vm.s.requestReview, "AC7: the UI answers, the flag clears")

        // Asked in this version: later list visits do not fire again.
        app.onNewProject()
        app.onEditorClosed()
        assertFalse(vm.s.requestReview)
        app.close()
    }

    @Test
    fun `store review AC6a not eligible at app start waits for the next list visit`() {
        val prompter = eligiblePrompter()
        preferences.reviewSliceCount = 2
        val vm = viewModel(review = prompter)
        val app = AppViewModel()
        vm.bindNavigation(app.state)
        assertFalse(vm.s.requestReview)
        app.onNewProject()
        preferences.reviewSliceCount = 3 // a slice in the editor
        assertFalse(vm.s.requestReview, "never while the editor is on top")
        app.onEditorClosed()
        assertTrue(vm.s.requestReview, "back from the editor")
        vm.onReviewRequestHandled()
        app.close()
    }

    @Test
    fun `store review AC6a closing settings is a moment`() {
        val prompter = eligiblePrompter()
        preferences.reviewSliceCount = 2
        val vm = viewModel(review = prompter)
        val app = AppViewModel()
        vm.bindNavigation(app.state)
        app.onOpenSettings()
        preferences.reviewSliceCount = 3
        assertFalse(vm.s.requestReview, "settings on top")
        app.onSettingsClosed()
        assertTrue(vm.s.requestReview)
        app.close()
    }

    @Test
    fun `store review AC6a a dialog on the list blocks the moment and the prompt waits`() {
        val vm = viewModel(review = eligiblePrompter())
        val app = AppViewModel()
        vm.onOpenFileClicked() // file picker open on the list
        vm.bindNavigation(app.state)
        assertFalse(vm.s.requestReview)
        assertNull(preferences.reviewLastAskedAt)
        vm.onFilePickCancelled()
        app.onNewProject()
        app.onEditorClosed()
        assertTrue(vm.s.requestReview, "the next moment")
        app.close()
    }

    // endregion

    // region AC28 sale card on the project list

    private class FakePaywallEntry : PaywallEntry {
        val calls = mutableListOf<String>()
        override fun onOpenFromSettings() { calls += "open" }
        override fun onRestoreFromSettings() { calls += "restore" }
        override fun onSwitchToLifetime() { calls += "switch" }
        override fun onOpenSale() { calls += "sale" }
    }

    private class SaleEnv(val prefs: InMemoryProPrefs = InMemoryProPrefs(), bannerId: String? = null) {
        val h = ProHarness(prefs = prefs)
        val paywall = FakePaywallEntry()

        init {
            val end = SaleBanners.iso(h.now + 3 * DAY)
            val id = bannerId?.let { ""","id":"$it"""" }.orEmpty()
            h.http.body = """{"version":1,"purchase":{
                "android":{"monthly":"pro_monthly","yearly":"pro_yearly","lifetime":"pro_lifetime"},
                "ios":{"monthly":"pro_monthly","yearly":"pro_yearly","lifetime":"pro_lifetime"},
                "sale":{"plan":"lifetime","android":"pro_lifetime_sale","ios":"pro_lifetime_sale","endsAt":"$end",
                "banner":{"title":"Launch","text":"30% off","countdown":true$id}}}}"""
            runBlocking { h.appConfig.refreshIfStale() }
        }

        fun banner() = ProjectSaleBanner(
            appConfig = h.appConfig,
            entitlements = h.entitlements,
            prefs = prefs,
            paywall = paywall,
            clock = { h.now },
            storeKind = StoreKind.GooglePlay,
        )
    }

    @Test
    fun `AC28 the project list shows the sale card to Free and Trial users and not to Pro users`() {
        val env = SaleEnv()
        val vm = viewModel(env.banner())
        assertEquals("LAUNCH", vm.s.saleBanner?.title)
        assertEquals("3d 00h 00m 00s", vm.s.saleBanner.tiles())
        assertEquals(Strings.Pro.SALE_BANNER_DISMISS, vm.s.saleBanner?.dismissLabel)

        env.h.store.grant(StoreEntitlement(productId = "pro_lifetime", purchasedAt = env.h.now, expiresAt = null))
        assertNull(vm.s.saleBanner)

        val trial = SaleEnv()
        trial.prefs.trialStartedAt = trial.h.now - DAY
        assertEquals("LAUNCH", viewModel(trial.banner()).s.saleBanner?.title)
    }

    @Test
    fun `AC28 the sale card counts down on the project list and leaves when the sale ends`() {
        val env = SaleEnv()
        val vm = viewModel(env.banner())
        env.h.advance(1_000)
        dispatcher.scheduler.advanceTimeBy(1_000)
        dispatcher.scheduler.runCurrent()
        assertEquals("2d 23h 59m 59s", vm.s.saleBanner.tiles())
        env.h.advance(4 * DAY)
        dispatcher.scheduler.advanceTimeBy(1_000)
        dispatcher.scheduler.runCurrent()
        assertNull(vm.s.saleBanner)
    }

    private fun SaleBannerState?.tiles() = this?.countdownTiles?.joinToString(" ") { it.number + it.unit }

    private fun SaleEnv.pass(ms: Long) {
        h.advance(ms)
        dispatcher.scheduler.advanceTimeBy(ms)
        dispatcher.scheduler.runCurrent()
    }

    @Test
    fun `AC28 the project list countdown pauses in the background and catches up on return`() {
        val env = SaleEnv()
        val vm = viewModel(env.banner())
        env.pass(2_000)
        assertEquals("2d 23h 59m 58s", vm.s.saleBanner.tiles())

        vm.onAppBackgrounded()
        env.pass(10_000)
        assertEquals("2d 23h 59m 58s", vm.s.saleBanner.tiles(), "no timer ran in the background")

        vm.onAppForegrounded()
        assertEquals("2d 23h 59m 48s", vm.s.saleBanner.tiles(), "one render on return")
        env.pass(1_000)
        assertEquals("2d 23h 59m 47s", vm.s.saleBanner.tiles(), "ticking again")
    }

    @Test
    fun `AC28 the project list countdown pauses while an editor covers the list`() {
        val env = SaleEnv()
        val vm = viewModel(env.banner())
        val app = AppViewModel()
        vm.bindNavigation(app.state)
        env.pass(1_000)
        assertEquals("2d 23h 59m 59s", vm.s.saleBanner.tiles())

        app.onNewProject()
        env.pass(10_000)
        assertEquals("2d 23h 59m 59s", vm.s.saleBanner.tiles(), "no timer while the editor is open")

        app.onEditorClosed()
        assertEquals("2d 23h 59m 49s", vm.s.saleBanner.tiles(), "one render on return")
        env.pass(1_000)
        assertEquals("2d 23h 59m 48s", vm.s.saleBanner.tiles())
        app.close()
    }

    @Test
    fun `AC28 a tap on the project list card opens the paywall with the sale plan`() {
        val env = SaleEnv()
        val vm = viewModel(env.banner())
        vm.onSaleBannerClicked()
        assertEquals(listOf("sale"), env.paywall.calls)
    }

    @Test
    fun `AC28 the X hides the card for this sale for good and a new sale shows it again`() {
        val env = SaleEnv(bannerId = "launch-1")
        val vm = viewModel(env.banner())
        vm.onSaleBannerDismissed()
        assertNull(vm.s.saleBanner)
        assertEquals(setOf("launch-1"), env.prefs.dismissedSaleBanners)

        // a restart on the same device keeps it hidden
        assertNull(viewModel(env.banner()).s.saleBanner)

        // a sale with another key shows again
        val next = SaleEnv(prefs = env.prefs, bannerId = "launch-2")
        assertEquals("LAUNCH", viewModel(next.banner()).s.saleBanner?.title)

        // without an id the key is plan + end: a new end shows again
        val plain = SaleEnv()
        assertTrue(plain.banner().current() != null)
        plain.banner().dismiss()
        assertNull(plain.banner().current())
        plain.h.http.body = plain.h.http.body!!.replace(Regex("\"endsAt\":\"[^\"]*\""), "\"endsAt\":\"${SaleBanners.iso(plain.h.now + 9 * DAY)}\"")
        plain.h.advance(2 * DAY)
        runBlocking { plain.h.appConfig.refreshIfStale() }
        assertTrue(plain.banner().current() != null)
    }

    // endregion

    // region select multiple

    @Test
    fun ac27SelectStartsEmptyAndMenuOrLongPressStartsWithTheCardTicked() {
        assertNull(viewModel().s.selectLabel, "hidden without projects")
        val a = project("a")
        project("b")
        val vm = viewModel()
        assertEquals("Select", vm.s.selectLabel)
        vm.onSelectClicked()
        assertEquals("Select projects", vm.s.title)
        assertEquals(listOf(false, false), vm.s.cards.map { it.selected })
        vm.onSelectionCancelled()
        assertNull(vm.s.selection)
        assertTrue(vm.s.cards.all { it.selected == null })
        vm.onCardMenuAction(a.id, ProjectAction.Select)
        assertEquals("1 selected", vm.s.title)
        vm.onSelectionCancelled()
        vm.onCardLongPressed(a.id)
        assertEquals(true, vm.s.cards.single { it.id == a.id }.selected)
    }

    @Test
    fun ac28TapTogglesAndSelectAllActsOnVisibleCardsOnly() {
        val a = project("benchy")
        project("bracket")
        project("lid")
        val vm = viewModel()
        vm.onSelectClicked()
        vm.onCardClicked(a.id)
        assertNull(vm.s.openEditor)
        assertEquals("1 selected", vm.s.title)
        vm.onSearchChanged("lid")
        vm.onSelectAllClicked()
        assertEquals("2 selected", vm.s.title, "the hidden tick stays")
        assertEquals("Deselect all", vm.s.selection?.selectAllLabel)
        vm.onSelectAllClicked()
        assertEquals("1 selected", vm.s.title)
        vm.onSearchChanged("")
        vm.onCardClicked(a.id)
        assertEquals("Select projects", vm.s.title)
        assertEquals(false, vm.s.selection?.deleteEnabled)
    }

    @Test
    fun ac29ConfirmNamesTheProjectsAndCancelKeepsTheSelection() {
        val ids = listOf("a", "b", "c", "d").mapIndexed { i, n -> project(n, at = repoClock + i + 1).id }
        val vm = viewModel()
        vm.onSelectClicked()
        vm.onDeleteSelectedClicked()
        assertNull(vm.s.confirmDelete, "nothing ticked")
        ids.take(3).forEach(vm::onCardClicked)
        assertEquals("Delete 3 projects", vm.s.selection?.deleteLabel)
        vm.onDeleteSelectedClicked()
        assertEquals("Delete 3 projects?", vm.s.confirmDelete?.title)
        assertEquals("c, b and a will be removed from this device. This cannot be undone.", vm.s.confirmDelete?.message)
        vm.onDeleteSelectedDismissed()
        assertNull(vm.s.confirmDelete)
        assertEquals("3 selected", vm.s.title)
        vm.onCardClicked(ids[3])
        vm.onDeleteSelectedClicked()
        assertEquals("d, c and 2 more will be removed from this device. This cannot be undone.", vm.s.confirmDelete?.message)
    }

    @Test
    fun ac30ConfirmDeletesForGoodWithoutUndoAndFinishesAPendingDelete() {
        val a = project("a")
        val b = project("b")
        val c = project("c")
        project("d")
        val vm = viewModel()
        vm.onCardMenuAction(c.id, ProjectAction.Delete)
        preferences.lastOpenedProjectId = a.id
        vm.onSelectClicked()
        assertNull(vm.s.toast)
        vm.onUndoClicked()
        vm.onCardClicked(a.id)
        vm.onCardClicked(b.id)
        vm.onDeleteSelectedClicked()
        vm.onDeleteSelectedConfirmed()
        assertNull(vm.s.selection)
        assertEquals("2 projects deleted", vm.s.toast?.message)
        assertNull(vm.s.toast?.actionLabel)
        assertEquals(listOf("d"), vm.s.cards.map { it.name })
        listOf(a, b, c).forEach { assertNull(repository.load(it.id)) }
        assertNull(preferences.lastOpenedProjectId)
    }

    // endregion

    private val ProjectsViewModel.s get() = state.value

    private fun stl(name: String = "m${repoClock++}.stl", x: Float = 10f): String =
        "$dir/$name".also { TestFiles.write(it, TestFiles.boxStl(x = x, y = 10f, z = 10f)) }

    private fun project(name: String, at: Long = repoClock): ProjectFile {
        repoClock = at
        return repository.create(
            name = name,
            objects = listOf(NewObject(name = name, meshTempPath = stl())),
            profiles = ProjectProfileSet(
                printerId = "p_voron",
                printProfileId = "lib:process/Voron/0.20mm Standard @Voron",
                filamentIds = listOf("lib:filament/OrcaFilamentLibrary/Generic PLA @System"),
                names = ProfileNames(printer = "Voron 2.4 350", print = "0.20mm Standard @Voron", filaments = listOf(FilamentLabel("Generic PLA", 0xFFFF9A4DL))),
            ),
        )
    }

    @Test
    fun ac2ScratchModelBecomesAProjectOnLaunch() {
        scratch.saveModel(tempPath = stl("s.stl"), name = "benchy")
        val vm = viewModel()
        assertEquals(listOf("benchy"), vm.s.cards.map { it.name })
        assertFalse(Files.exists("$dir/scratch"))
    }

    @Test
    fun ac4CardShowsMetaAndFilamentDot() {
        project("cube")
        val card = viewModel().s.cards.single()
        assertEquals("Voron 2.4 350 · 1 model", card.meta)
        assertEquals(listOf(0xFFFF9A4DL), card.filamentColors)
        assertNull(card.thumbnailPath)
        assertEquals("1 project", viewModel().s.countLabel)
    }

    @Test
    fun ac5DatesAreTodayAndYesterdayAndThisYearAndOlder() {
        project("a", FakeDateFormatter.at(2026, 11, 12, 9, 5))
        project("b", FakeDateFormatter.at(2026, 11, 11, 23, 0))
        project("c", FakeDateFormatter.at(2026, 11, 9))
        project("d", FakeDateFormatter.at(2025, 11, 9))
        assertEquals(
            listOf("Today, 09:05", "Yesterday", "9 Nov", "9 Nov 2025"),
            viewModel().s.cards.map { it.date },
        )
    }

    @Test
    fun ac6SortTogglesAndPersists() {
        project("beta", 3_000)
        project("Alpha", 2_000)
        project("gamma", 5_000)
        val vm = viewModel()
        assertEquals(listOf("gamma", "beta", "Alpha"), vm.s.cards.map { it.name })
        assertEquals("Sort: Recent", vm.s.sortLabel)
        vm.onSortClicked()
        assertEquals(listOf("Alpha", "beta", "gamma"), vm.s.cards.map { it.name })
        assertEquals("Sort: Name", vm.s.sortLabel)
        assertEquals("Sort: Name", viewModel().s.sortLabel)
        vm.onSortClicked()
        assertEquals("Sort: Recent", vm.s.sortLabel)
    }

    @Test
    fun ac7SearchFiltersByNameOrPrinterAndUpdatesCount() {
        project("Benchy")
        project("Vase")
        val vm = viewModel()
        vm.onSearchChanged("  BEN ")
        assertEquals(listOf("Benchy"), vm.s.cards.map { it.name })
        assertEquals("1 project", vm.s.countLabel)
        vm.onSearchChanged("voron")
        assertEquals("2 projects", vm.s.countLabel)
        vm.onSearchChanged("zzz")
        assertEquals("No projects match your search.", vm.s.emptyTitle)
        assertNull(vm.s.emptyMessage)
    }

    @Test
    fun ac8NoProjectsShowsEmptyStateAndHidesSearchAndSort() {
        val vm = viewModel()
        assertEquals("No projects yet", vm.s.emptyTitle)
        assertEquals("Tap New project or open an STL, 3MF or ZIP file.", vm.s.emptyMessage)
        assertFalse(vm.s.searchVisible)
        assertFalse(vm.s.sortVisible)
    }

    @Test
    fun ac9CardTapOpensEditorAndMenuHasTheFiveActions() {
        val p = project("cube")
        val vm = viewModel()
        assertEquals(
            listOf("Open", "Rename", "Select", "Duplicate", "Export 3MF", "Delete"),
            vm.s.cards.single().menu.map { it.label },
        )
        assertTrue(vm.s.cards.single().menu.last().destructive)
        vm.onCardClicked(p.id)
        assertEquals(OpenEditorEvent(projectId = p.id, counter = 1), vm.s.openEditor)
        vm.onEditorOpened()
        assertNull(vm.s.openEditor)
    }

    @Test
    fun ac10RenameTrimsAndCapsAndDisablesBlankAndMovesToTop() {
        val a = project("old", 1_000)
        project("other", 2_000)
        val vm = viewModel()
        vm.onCardMenuAction(a.id, ProjectAction.Rename)
        assertEquals("old", vm.s.renameDialog?.text)
        vm.onRenameTextChanged("   ")
        assertFalse(vm.s.renameDialog!!.saveEnabled)
        vm.onRenameConfirmed()
        assertNotNull(vm.s.renameDialog)
        vm.onRenameTextChanged("  new name  ")
        repoClock = 9_000
        vm.onRenameConfirmed()
        assertNull(vm.s.renameDialog)
        assertEquals(listOf("new name", "other"), vm.s.cards.map { it.name })
        vm.onCardMenuAction(a.id, ProjectAction.Rename)
        vm.onRenameTextChanged("x".repeat(200))
        assertEquals(80, vm.s.renameDialog!!.text.length)
        vm.onRenameDismissed()
        assertNull(vm.s.renameDialog)
    }

    @Test
    fun ac11DuplicatePutsTheCopyFirst() {
        val a = project("cube", 1_000)
        project("other", 2_000)
        val vm = viewModel()
        repoClock = 9_000
        vm.onCardMenuAction(a.id, ProjectAction.Duplicate)
        assertEquals(listOf("cube copy", "other", "cube"), vm.s.cards.map { it.name })
    }

    @Test
    fun ac12ShareExports3MFWithLoaderThenShareSheetAndProfilesAC13ResolvedConfig() {
        val a = project("my cube")
        val vm = viewModel()
        vm.onCardMenuAction(a.id, ProjectAction.Share)
        val share = assertNotNull(vm.s.share)
        assertEquals("my cube.3mf", share.fileName)
        assertEquals("model/3mf", share.mimeType)
        assertTrue(Files.exists(share.path))
        assertNull(vm.s.blockingLoader)
        assertEquals(1, threeMf.exported?.size)
        // profiles AC13: the export carries the resolved printer + filament + print config, not the legacy mock overrides.
        val config = assertNotNull(threeMf.exportedConfigText)
        assertTrue(config.contains("\"printable_area\":\"0x0,350x0,350x350,0x350\""), "printer keys in the config")
        assertTrue(config.contains("\"filament_type\":\"PLA\""), "filament keys in the config")
        assertTrue(config.contains("\"layer_height\":\"0.2\""), "print keys in the config")
        vm.onShareDismissed()
        assertNull(vm.s.share)
    }

    @Test
    fun multiPlateAC24ExportWritesAllPlatesWithTheirNames() {
        val a = project("two plates")
        val second = ProjectPlate(id = "p2", name = "Lid", objects = listOf(ProjectObject(id = "o2", name = "lid", meshFile = "objects/o2.stl")))
        TestFiles.write(repository.meshPath(a.id, second.objects.single()), TestFiles.boxStl(x = 10f, y = 10f, z = 10f))
        repository.save(repository.load(a.id)!!.let { it.copy(plates = it.plates + second) })
        val vm = viewModel()
        vm.onCardMenuAction(a.id, ProjectAction.Share)
        assertNotNull(vm.s.share)
        assertEquals(listOf(0, 1), threeMf.exported!!.map { it.plate })
        assertEquals(listOf("", "Lid"), threeMf.exportedPlateNames, "the default name goes out unnamed")
    }

    @Test
    fun multiPlateAC23ImportOf3MFWithPlatesCreatesAPlatePerFilePlate() {
        threeMf.objects = listOf("a", "b").mapIndexed { i, n ->
            ImportedObject(name = n, meshPath = stl("o$i.stl"), transform = Transform(position = listOf(110.0, 110.0, 0.0)), plate = i)
        }
        threeMf.plateNames = listOf("Base", "")
        TestFiles.write("$dir/plates.3mf", ByteArray(4))
        val vm = viewModel()
        vm.onFilePicked(source = "$dir/plates.3mf", fileName = "plates.3mf")
        val loaded = assertNotNull(repository.load(vm.s.cards.single().id))
        assertEquals(listOf("Base", "Plate 2"), loaded.plates.map { it.name })
        assertEquals(listOf(listOf("a"), listOf("b")), loaded.plates.map { p -> p.objects.map { it.name } })
    }

    @Test
    fun ac12ExportFailureShowsErrorDialog() {
        val a = project("cube")
        threeMf.failure = ThreeMfException(ThreeMfException.Reason.Unreadable)
        val vm = viewModel()
        vm.onCardMenuAction(a.id, ProjectAction.Share)
        assertEquals("Export failed", vm.s.dialog?.title)
        assertNull(vm.s.share)
        assertNull(vm.s.blockingLoader)
    }

    @Test
    fun ac13DeleteHidesCardWithUndoToastAndUndoRestoresAndExpiryPurges() {
        val a = project("cube")
        val vm = viewModel()
        vm.onCardMenuAction(a.id, ProjectAction.Delete)
        assertEquals(0, vm.s.cards.size)
        assertEquals("Deleted “cube”", vm.s.toast?.message)
        assertEquals("Undo", vm.s.toast?.actionLabel)
        vm.onUndoClicked()
        assertEquals(1, vm.s.cards.size)
        assertNull(vm.s.toast)
        vm.onCardMenuAction(a.id, ProjectAction.Delete)
        vm.onToastExpired()
        assertFalse(Files.exists("$dir/projects/${a.id}"))
        assertNull(vm.s.toast)
    }

    @Test
    fun ac13AKilledAppFinishesPendingDeletesOnNextLaunch() {
        val a = project("cube")
        repository.markDeleted(a.id)
        viewModel()
        assertFalse(Files.exists("$dir/projects/${a.id}"))
    }

    @Test
    fun ac15NewProjectOpensEditorWithoutWritingAnything() {
        val vm = viewModel()
        vm.onNewProjectClicked()
        assertEquals(OpenEditorEvent(projectId = null, counter = 1), vm.s.openEditor)
        assertEquals(0, repository.list().size)
    }

    @Test
    fun exportingShows3mfLoaderMessageAndHidesItAfterwards() {
        val a = project("my cube")
        val vm = viewModel()
        val seen = mutableListOf<BlockingLoaderState?>()
        kotlinx.coroutines.CoroutineScope(dispatcher).launch { vm.state.collect { seen += it.blockingLoader } }
        vm.onCardMenuAction(a.id, ProjectAction.Share)
        assertTrue(BlockingLoaderState(title = "Preparing 3MF", subtitle = "Packing models and settings") in seen)
        assertNull(vm.s.blockingLoader)
    }

    @Test
    fun filePickerShowsTheOpeningFileCardUntilCancelled() {
        val vm = viewModel()
        vm.onOpenFileClicked()
        assertEquals(BlockingLoaderState(title = "Opening file", subtitle = null), vm.s.blockingLoader)
        vm.onFilePickCancelled()
        assertNull(vm.s.blockingLoader)
    }

    @Test
    fun ac16PickingAnSTLCreatesAProjectNamedAfterTheFileAndOpensIt() {
        val vm = viewModel()
        vm.onOpenFileClicked()
        assertTrue(vm.s.filePicker)
        vm.onFilePicked(source = stl("benchy.stl"), fileName = "benchy.stl")
        val card = vm.s.cards.single()
        assertEquals("benchy", card.name)
        assertEquals(card.id, vm.s.openEditor?.projectId)
        assertFalse(vm.s.filePicker)
        assertNull(vm.s.blockingLoader)
    }

    @Test
    fun `an imported project carries the active printer so the card names it`() {
        val vm = viewModel()
        vm.onFilePicked(source = stl("benchy.stl"), fileName = "benchy.stl")
        val card = vm.s.cards.single()
        assertEquals(true, card.meta.endsWith(" · 1 model") && !card.meta.startsWith(" "), card.meta)
        assertEquals(false, repository.load(card.id)!!.printerId.isEmpty())
    }

    @Test
    fun `a project without a printer name shows no leading separator`() {
        repository.create(name = "cube", objects = listOf(NewObject(name = "cube", meshTempPath = stl())))
        assertEquals("1 model", viewModel().s.cards.single().meta)
        assertEquals("a · c", Strings.dotted("a", null, " ", "c"))
        assertEquals("", Strings.dotted(null, ""))
    }

    @Test
    fun ac16CancelledPickerClosesIt() {
        val vm = viewModel()
        vm.onOpenFileClicked()
        vm.onFilePickCancelled()
        assertFalse(vm.s.filePicker)
    }

    @Test
    fun ac16InvalidFileShowsDialogAndCreatesNothing() {
        val vm = viewModel()
        TestFiles.write("$dir/bad.stl", ByteArray(10))
        vm.onFilePicked(source = "$dir/bad.stl", fileName = "bad.stl")
        assertEquals("Couldn't open “bad.stl”", vm.s.dialog?.title)
        assertEquals(0, repository.list().size)
        assertNull(vm.s.openEditor)
        vm.onDialogDismissed()
        assertNull(vm.s.dialog)
    }

    @Test
    fun ac16AndAC243MFWithSeveralObjectsBecomesOneProjectWithAllObjects() {
        val objs = listOf("a", "b").mapIndexed { i, n ->
            ImportedObject(name = n, meshPath = stl("o$i.stl"), transform = Transform(position = listOf(i * 10.0, 0.0, 0.0)))
        }
        threeMf.objects = objs
        val vm = viewModel()
        TestFiles.write("$dir/plate.3mf", ByteArray(4))
        vm.onFilePicked(source = "$dir/plate.3mf", fileName = "plate.3mf")
        val card = vm.s.cards.single()
        assertEquals("plate", card.name)
        assertTrue(card.meta.endsWith("2 models"))
        val loaded = assertNotNull(repository.load(card.id))
        assertEquals(listOf("a", "b"), loaded.objects.map { it.name })
        assertEquals(10.0, loaded.objects[1].transform.position[0])
    }

    @Test
    fun ac243MFWithoutModelsAndUnreadable3MFShowErrors() {
        val vm = viewModel()
        TestFiles.write("$dir/empty.3mf", ByteArray(4))
        vm.onFilePicked(source = "$dir/empty.3mf", fileName = "empty.3mf")
        assertEquals("No models in this 3MF.", vm.s.dialog?.message)
        vm.onDialogDismissed()
        threeMf.failure = ThreeMfException(ThreeMfException.Reason.Unreadable)
        vm.onFilePicked(source = "$dir/empty.3mf", fileName = "empty.3mf")
        assertEquals("The file is not a valid 3MF file.", vm.s.dialog?.message)
        assertEquals(0, repository.list().size)
    }

    @Test
    fun ac26DamagedAndTooNewProjectsGetRestrictedCards() {
        val tooNew = project("future")
        Files.writeText("$dir/projects/${tooNew.id}/project.json", """{"formatVersion":9,"name":"future","modifiedAt":1}""")
        val damaged = project("x")
        Files.writeText("$dir/projects/${damaged.id}/project.json", "{")
        val cards = viewModel().s.cards.associateBy { it.id }
        assertEquals("Damaged project", cards.getValue(damaged.id).name)
        assertEquals(listOf("Select", "Delete"), cards.getValue(damaged.id).menu.map { it.label })
        assertFalse(cards.getValue(damaged.id).openEnabled)
        assertEquals("Can't open; update the app", cards.getValue(tooNew.id).meta)
        assertFalse(cards.getValue(tooNew.id).openEnabled)
        val vm = viewModel()
        vm.onCardClicked(damaged.id)
        assertNull(vm.s.openEditor)
    }

    // App settings AC1
    @Test
    fun `AC1 the gear asks the UI to open settings`() {
        val vm = viewModel()
        val before = vm.s.openSettings
        vm.onSettingsClicked()
        assertTrue(vm.s.openSettings != before)
        assertEquals("Settings", vm.s.settingsLabel)
    }

    // multi-color AC38: a file with several filaments is imported by the editor, after "Match filaments"
    @Test
    fun `AC38 a 3MF with several filaments creates no project and goes to the editor with the file`() {
        threeMf.objects = listOf(
            ImportedObject(
                name = "Dragon",
                meshPath = stl("d.stl"),
                transform = Transform(),
                parts = listOf(ImportedPart(name = "Body", meshPath = stl("b.stl"), extruder = 1), ImportedPart(name = "Eyes", meshPath = stl("e.stl"), extruder = 2)),
            ),
        )
        threeMf.info = ThreeMfInfo(filaments = listOf(FileFilament(color = 0xFFFF0000, name = "", orcaId = "", type = ""), FileFilament(color = 0xFF0000FF, name = "", orcaId = "", type = "")))
        val vm = viewModel()
        TestFiles.write("$dir/dragon.3mf", ByteArray(4))
        vm.onFilePicked(source = "$dir/dragon.3mf", fileName = "dragon.3mf")
        assertEquals(0, repository.list().size, "nothing is created before Match filaments")
        assertNull(vm.s.openEditor!!.projectId, "a new project in the editor")
        val pending = assertNotNull(pendingImports.take())
        assertEquals("dragon.3mf", pending.fileName)
        assertTrue(Files.exists(pending.path), "the editor reads this copy")
        assertNull(pendingImports.take(), "taken once")
    }

    @Test
    fun `AC37 a 3MF with one filament imports as before and keeps no hand-over`() {
        threeMf.objects = listOf(
            ImportedObject(name = "Dragon", meshPath = stl("d.stl"), transform = Transform(), parts = listOf(ImportedPart(name = "Body", meshPath = stl("b.stl"), extruder = 1), ImportedPart(name = "Eyes", meshPath = stl("e.stl"), extruder = 1))),
        )
        threeMf.info = ThreeMfInfo(filaments = listOf(FileFilament(color = 0xFFFF0000, name = "", orcaId = "", type = "")))
        val vm = viewModel()
        TestFiles.write("$dir/dragon.3mf", ByteArray(4))
        vm.onFilePicked(source = "$dir/dragon.3mf", fileName = "dragon.3mf")
        val project = repository.load(repository.list().single().id)!!
        assertEquals(1, project.objects.size)
        assertTrue(project.objects.single().parts.isEmpty())
        assertNull(pendingImports.take())
    }

    private fun nestedZip(): String {
        val zip = "$dir/Benchy.zip"
        val box = TestFiles.boxStl(x = 10f, y = 10f, z = 10f)
        Files.writeBytes(zip, de.crysxd.pocketknife.core.ZipWriter.write(listOf(
            "Benchy/parts/a.stl" to box,
            "Benchy/parts/b.stl" to box,
            "Benchy/d.stl" to box,
        )))
        return zip
    }

    @Test
    fun `zip-picker AC1 a zip with several models opens the picker and creates no project`() {
        val vm = viewModel()
        var finished = 0
        vm.onFilePicked(source = nestedZip(), fileName = "Benchy.zip", onFinished = { finished++ })
        assertEquals(listOf("parts", "a.stl", "b.stl", "d.stl"), vm.s.zipPicker!!.rows.map { it.name })
        assertEquals(0, finished)
        assertNull(vm.s.blockingLoader)
        assertTrue(vm.s.cards.isEmpty())
        // Importing stays on while the sheet is open: Open file is ignored.
        vm.onOpenFileClicked()
        assertFalse(vm.s.filePicker)
    }

    @Test
    fun `zip-picker AC9 import creates one project from the checked models`() {
        val vm = viewModel()
        var finished = 0
        vm.onFilePicked(source = nestedZip(), fileName = "Benchy.zip", onFinished = { finished++ })
        vm.onZipEntryToggled("Benchy/parts/a.stl")
        vm.onZipImportClicked()
        assertNull(vm.s.zipPicker)
        assertEquals(1, finished)
        val card = vm.s.cards.single()
        assertEquals("Benchy", card.name)
        assertEquals(listOf("b", "d"), repository.load(card.id)!!.objects.map { it.name })
        assertNotNull(vm.s.openEditor)
    }

    @Test
    fun `zip-picker AC10 dismissing creates nothing and releases the source`() {
        val vm = viewModel()
        var finished = 0
        vm.onFilePicked(source = nestedZip(), fileName = "Benchy.zip", onFinished = { finished++ })
        vm.onZipPickerDismissed()
        assertNull(vm.s.zipPicker)
        assertEquals(1, finished)
        assertTrue(vm.s.cards.isEmpty())
        assertFalse(Files.exists("$dir/work/import-projects.zip"))
        vm.onOpenFileClicked()
        assertTrue(vm.s.filePicker)
    }

    @Test
    fun `zip-picker AC1 a zip with exactly one model imports directly`() {
        val vm = viewModel()
        val zip = "$dir/one.zip"
        Files.writeBytes(zip, de.crysxd.pocketknife.core.ZipWriter.write(listOf("only.stl" to TestFiles.boxStl(x = 10f, y = 10f, z = 10f))))
        vm.onFilePicked(source = zip, fileName = "one.zip")
        assertNull(vm.s.zipPicker)
        assertEquals("one", vm.s.cards.single().name)
    }
}
