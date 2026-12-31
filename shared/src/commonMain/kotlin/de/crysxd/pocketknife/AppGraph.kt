package de.crysxd.pocketknife

import io.github.aakira.napier.Napier
import de.crysxd.pocketknife.core.AppearanceSetting
import de.crysxd.pocketknife.core.FilePreferences
import de.crysxd.pocketknife.core.Platform
import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.core.logging.Logging
import de.crysxd.pocketknife.engine.NativePlateArranger
import de.crysxd.pocketknife.engine.NativeSlicingEngine
import de.crysxd.pocketknife.engine.PlateArranger
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.app.AppViewModel
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.incoming.IncomingContentRouter
import de.crysxd.pocketknife.feature.print.PrintSheetViewModel
import de.crysxd.pocketknife.feature.pro.AppConfigRepository
import de.crysxd.pocketknife.feature.pro.ConfigPlan
import de.crysxd.pocketknife.feature.pro.CrossAppDiscount
import de.crysxd.pocketknife.feature.pro.OwnerStatusPublisher
import de.crysxd.pocketknife.feature.pro.Entitlements
import de.crysxd.pocketknife.feature.pro.DebugSale
import de.crysxd.pocketknife.feature.pro.FileProPrefs
import de.crysxd.pocketknife.feature.pro.ProjectSaleBanner
import de.crysxd.pocketknife.feature.pro.PaywallViewModel
import de.crysxd.pocketknife.feature.pro.PrinterModelAliases
import de.crysxd.pocketknife.feature.pro.ProAccess
import de.crysxd.pocketknife.feature.pro.ProGate
import de.crysxd.pocketknife.feature.pro.ProPrefs
import de.crysxd.pocketknife.feature.pro.PurchaseStore
import de.crysxd.pocketknife.feature.pro.RepositoryPrinterSource
import de.crysxd.pocketknife.feature.pro.platformTrialSource
import de.crysxd.pocketknife.feature.profileimport.ProfileImportViewModel
import de.crysxd.pocketknife.feature.review.ReviewPrompter
import de.crysxd.pocketknife.feature.settings.AppSettingsViewModel
import de.crysxd.pocketknife.feature.report.CreateBugReport
import de.crysxd.pocketknife.feature.report.ProjectExport
import de.crysxd.pocketknife.feature.report.ReportSheetViewModel
import de.crysxd.pocketknife.feature.project.export3mf
import de.crysxd.pocketknife.core.ReportFiles
import de.crysxd.pocketknife.profiles.export.ProfileExporter
import de.crysxd.pocketknife.feature.project.GcodeThreeMfExporter
import de.crysxd.pocketknife.feature.project.NativeGcodeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.feature.project.ProjectRepository
import de.crysxd.pocketknife.feature.project.ProjectsViewModel
import de.crysxd.pocketknife.feature.project.ThreeMf
import de.crysxd.pocketknife.feature.project.NativeThreeMf
import de.crysxd.pocketknife.core.platformPrefersPen
import de.crysxd.pocketknife.feature.editor.FileScratchProjectStore
import de.crysxd.pocketknife.feature.editor.ScratchProjectStore
import de.crysxd.pocketknife.profiles.MockMigration
import de.crysxd.pocketknife.profiles.ProjectProfiles
import de.crysxd.pocketknife.profiles.ToolSlotMemory
import de.crysxd.pocketknife.profiles.importer.ProfileImporter
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.store.FilamentRepository
import de.crysxd.pocketknife.profiles.store.PrintProfileRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import de.crysxd.pocketknife.profiles.store.ProfileChange
import kotlinx.coroutines.launch

/**
 * Composition root. One instance per app process (created in PocketKnifeApplication / PocketKnifeApp.swift).
 * View models are created fresh per screen; singletons live here as properties.
 */
class AppGraph(
    val platform: Platform,
) {
    init {
        // The platform entry point installed Napier already; this starts the log file (cache/logs/app.log) on the logging thread.
        Logging.attach(platform = platform)
        Napier.i(tag = "AppGraph", message = "App started on ${platform.name}")
        // Bug reports AC6: the report folder (data.zip, share text) never outlives a session.
        runCatching { de.crysxd.pocketknife.core.Files.deleteRecursively(ReportFiles.reportsDir(platform.cacheDir)) }
    }

    val slicingEngine: SlicingEngine by lazy {
        NativeSlicingEngine(
            bridge = platform.nativeBridge,
            workDir = platform.filesDir + "/orca",
            dispatcher = Dispatchers.IO,
        )
    }

    val plateArranger: PlateArranger by lazy {
        NativePlateArranger(
            bridge = platform.nativeBridge,
            workDir = platform.filesDir + "/orca",
            dispatcher = Dispatchers.IO,
        )
    }

    private val scratchProjectStore: ScratchProjectStore by lazy {
        FileScratchProjectStore(dir = platform.filesDir + "/scratch")
    }

    val preferences: Preferences by lazy { FilePreferences(dir = platform.filesDir + "/preferences") }

    /** Dark mode: the Theme choice and what it resolves to. */
    val appearance: AppearanceSetting by lazy { AppearanceSetting(preferences) }

    init {
        // The canvas created for the next project reads its options from here.
        de.crysxd.pocketknife.canvas.CanvasOptions.smoothEdges = preferences.smoothEdges
    }

    val projectRepository: ProjectRepository by lazy {
        FileProjectRepository(
            dir = platform.filesDir + "/projects",
            clock = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
            legacyIds = { MockMigration.idsOf(preferences) },
        )
    }

    val library: Library by lazy { Library(assets = platform.libraryAssets) }

    private val clock: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() }

    val printerRepository: PrinterRepository by lazy {
        PrinterRepository(filesDir = platform.filesDir, library = library, preferences = preferences, clock = clock).also { repository ->
            // AC10a: a duplicate of a custom printer stays the same model (Duplicate is free); the alias is saved before the copy is published.
            repository.onDuplicating = { sourceId, copyId -> printerModelAliases.recordDuplicate(sourceId = sourceId, copyId = copyId) }
        }
    }

    val filamentRepository: FilamentRepository by lazy {
        FilamentRepository(filesDir = platform.filesDir, library = library, preferences = preferences, clock = clock, printers = printerRepository)
    }

    val printProfileRepository: PrintProfileRepository by lazy {
        PrintProfileRepository(filesDir = platform.filesDir, library = library, preferences = preferences, clock = clock, printers = printerRepository)
    }

    /**
     * Startup work on IO: AC15 mock migration. Failures are logged and retried next
     * launch; everything that reads profiles waits for it ([ProjectProfiles] `ready` gate).
     */
    val startup: Job by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            MockMigration(printers = printerRepository, projects = projectRepository, preferences = preferences).run()
                .onFailure { Napier.w(tag = "AppGraph", message = "PK_STARTUP mock migration failed: $it") }
        }
    }

    val projectProfiles: ProjectProfiles by lazy {
        ProjectProfiles(
            printers = printerRepository,
            filaments = filamentRepository,
            prints = printProfileRepository,
            library = library,
            configDir = platform.cacheDir + "/engine",
            ready = { startup.join() },
            isPrinterLocked = { id -> entitlements.isPrinterLocked(id) },
            slotMemory = ToolSlotMemory(preferences),
        )
    }

    // Pro. Built on first use (the gated view models read `proAccess`); the first network call (config fetch) and the first
    // store connection happen in `onAppStarted()`, called by the platform entry points.
    private val proScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1)) }

    /** The store layer of this platform (StoreKit 2 adapter on iOS, see [Platform.purchaseStore]). */
    val purchaseStore: PurchaseStore by lazy { platform.purchaseStore }

    val appConfig: AppConfigRepository by lazy {
        AppConfigRepository(http = platform.upload, cacheDir = platform.cacheDir, clock = clock, ioDispatcher = Dispatchers.IO)
    }

    private val proPrefs: ProPrefs by lazy { FileProPrefs(dir = platform.filesDir + "/preferences") }

    private val printerModelAliases: PrinterModelAliases by lazy { PrinterModelAliases(proPrefs) }

    val entitlements: Entitlements by lazy {
        Entitlements(
            store = purchaseStore,
            appConfig = appConfig,
            prefs = proPrefs,
            trial = platformTrialSource(),
            printers = RepositoryPrinterSource(
                repository = printerRepository,
                scope = proScope,
                ioDispatcher = Dispatchers.IO,
                aliases = { printerModelAliases.get() },
            ),
            clock = clock,
            scope = proScope,
        )
    }

    val proGate: ProGate by lazy { ProGate(entitlements) }

    /**
     * The store review prompt (store-review spec). Debug, benchmark and test builds never prompt: the platform entry point sets
     * `reviewPrompter.debugBuild = false` for store builds; until then it blocks.
     */
    val reviewPrompter: ReviewPrompter by lazy {
        ReviewPrompter(
            preferences = preferences,
            appVersion = platform.appVersion,
            clock = clock,
            localDay = platform.dateFormatter::localDay,
            overlayShowing = { appOverlayShowing() || incoming.state.value.toast != null },
        )
    }

    /** A screen or dialog of the app lies over whatever is shown. */
    private fun appOverlayShowing(): Boolean =
        paywall.state.value.visible || printSheet.state.value.visible || profileImport.state.value.visible ||
            incoming.state.value.let { it.dialog != null || it.profileImportRequests.isNotEmpty() }

    /** Cross-app discount (X1, X2): OctoApp's owner status as a tier, read when the paywall opens and on foreground. */
    private val crossApp: CrossAppDiscount by lazy { CrossAppDiscount(bridge = platform.octoApp, scope = proScope, ioDispatcher = Dispatchers.IO) }

    /** Cross-app discount (X3, P5): PocketKnife's own owner status for OctoApp. */
    private val ownerStatus: OwnerStatusPublisher by lazy {
        OwnerStatusPublisher(bridge = platform.octoApp, state = entitlements.state, clock = clock, scope = proScope, ioDispatcher = Dispatchers.IO)
    }

    /** The paywall sheet (AC10 to AC15), a process singleton hosted above every screen; opens when a gate asks or App settings does. */
    val paywall: PaywallViewModel by lazy {
        PaywallViewModel(
            entitlements = entitlements,
            gate = proGate,
            appConfig = appConfig,
            dateFormatter = platform.dateFormatter,
            clock = clock,
            crossApp = crossApp,
            octoAppStoreUrl = platform.octoApp.storeUrl,
            review = reviewPrompter,
        )
    }

    /** The sale card of the project list (AC28). */
    private val projectSaleBanner: ProjectSaleBanner by lazy {
        ProjectSaleBanner(appConfig = appConfig, entitlements = entitlements, prefs = proPrefs, paywall = paywall, clock = clock)
    }

    /** What the gated view models get: badges, gate, "printer used". */
    val proAccess: ProAccess by lazy { ProAccess(entitlements = entitlements, gate = proGate) }

    /** App process start (AC3, AC24): re-checks the store, refreshes the config when older than 24 h. Called once by the platform entry point. */
    private var proDebugForced = false

    fun onAppStarted() {
        Napier.i(tag = "AppGraph", message = "onAppStarted")
        ownerStatus.start()
        // A forced debug tier (PK_DEBUG pro / trial / free / lapsed) never asks the store: the simulator's local StoreKit setup would
        // show its "Sign in with Apple Account" dialog over every screenshot.
        if (proDebugForced) return
        entitlements.onAppStarted()
    }

    /** The app went to the background: the paywall's sale countdown stops (AC28). */
    fun onAppBackgrounded() {
        Napier.i(tag = "AppGraph", message = "onAppBackgrounded")
        paywall.onAppBackgrounded()
    }

    /** The app came back to the foreground (AC3): the trial clock and the store are checked again. */
    fun onAppForegrounded() {
        Napier.i(tag = "AppGraph", message = "onAppForegrounded")
        paywall.onAppForegrounded()
        if (proDebugForced) return
        entitlements.onAppForegrounded()
    }

    val threeMf: ThreeMf by lazy { NativeThreeMf(bridge = platform.nativeBridge, workDir = platform.filesDir + "/orca") }

    /** Files the OS hands to the app; hosts call `bind` / `bindEditor`. */
    val incoming: IncomingContentRouter by lazy {
        IncomingContentRouter(filesDir = platform.filesDir, importFile = platform::importFile, ioDispatcher = Dispatchers.IO)
    }

    val profileImporter: ProfileImporter by lazy {
        ProfileImporter(library = library, printers = printerRepository, filaments = filamentRepository, prints = printProfileRepository)
    }

    /** The profile import flow, a process singleton like [incoming]: the three profile lists, the Projects screen and the OS hand-off all open it. */
    val profileImport: ProfileImportViewModel by lazy {
        ProfileImportViewModel(
            importer = profileImporter,
            incoming = incoming,
            filesDir = platform.filesDir,
            importFile = platform::importFile,
            ioDispatcher = Dispatchers.IO,
        )
    }

    val gcodeThreeMf: GcodeThreeMfExporter by lazy { NativeGcodeThreeMf(bridge = platform.nativeBridge, workDir = platform.filesDir + "/orca") }

    /** The Print sheet and the hand-off to OctoApp, a process singleton hosted above the editor. */
    val printSheet: PrintSheetViewModel by lazy {
        PrintSheetViewModel(
            bridge = platform.octoApp,
            preferences = preferences,
            ioDispatcher = Dispatchers.IO,
            shareDir = platform.cacheDir + "/editor/share",
            exporter = gcodeThreeMf,
            modelIdOf = { printerModel ->
                library.printers().getOrNull()?.vendors?.firstOrNull { it.name == "BBL" }?.models?.firstOrNull { it.name == printerModel }?.modelId
            },
        )
    }

    init {
        startup
        incoming
        profileImport
        printSheet
        incoming.printResultHandler = printSheet::onOctoAppResult
    }

    val profileExporter: ProfileExporter by lazy {
        ProfileExporter(printers = printerRepository, filaments = filamentRepository, prints = printProfileRepository, clock = clock)
    }

    val createBugReport: CreateBugReport by lazy {
        CreateBugReport(
            platform = platform,
            deviceInfo = platform.deviceInfo,
            preferences = preferences,
            log = Logging.cached,
            printers = printerRepository,
            filaments = filamentRepository,
            prints = printProfileRepository,
            exporter = profileExporter,
            projectExport = ProjectExport { projectId, dir ->
                runCatching {
                    val project = projectRepository.load(projectId) ?: error("project unreadable")
                    val share = export3mf(repository = projectRepository, threeMf = threeMf, profiles = projectProfiles, project = project, dir = dir)
                    share.fileName to share.path
                }
            },
            engineVersion = { runCatching { slicingEngine.version }.getOrDefault("") },
        )
    }

    /** Debug builds: `PK_DEBUG` / `pk_debug` tokens `pro`, `trial`, `free`, `lapsed` force the Pro tier (AC21); `reviewForce` forces the review prompt. */
    fun applyProDebug(commands: String?) {
        if (Entitlements.hasDebugToken(commands)) {
            proDebugForced = true
            entitlements.applyDebugTokens(commands)
        }
        val tokens = commands?.split(',')?.map { it.trim() }.orEmpty()
        // `reviewForce`: the review prompt skips its conditions (store-review spec AC2 to AC5) so the platform API can be checked in a debug build.
        if ("reviewForce" in tokens) reviewPrompter.debugForce = true
        // `paywall`, `paywall:advanced|import|duplicate|printers|bundle`, `paywallPhase:<phase>`: the paywall sheet with fake prices, no store.
        // `paywallSale`: a running Lifetime sale with label and banner (AC27, AC28; `paywallSale:intro` without banner), also on the project list (needs `free` or `trial`).
        DebugSale.fromTokens(tokens = tokens, now = clock())?.let { appConfig.applyDebugSale(it) }
        if (tokens.any { it.startsWith("paywall") }) {
            proDebugForced = true
            paywall.debugShow(commands)
        }
        // `seedPrinters`: four custom printers (own models) with "last used" 0 / 3 / 7 / 30 days ago and a clean keep choice, for the lapse boards:
        // `seedPrinters,lapsed` = the keep sheet, `seedPrinters,ended` = locked printer rows, `seedPrinters,ended,paywall` ...
        if ("seedPrinters" in tokens) proScope.launch { debugSeedPrinters() }
        // `storetest` (iOS simulator, Swift StoreKitDebug serves Products.storekit): loads the products and logs what the store answered;
        // `storebuy` also buys the lifetime plan. Never called by the app itself.
        if ("storetest" in tokens) {
            proScope.launch {
                entitlements.prices.collect { Napier.i(tag = "StoreTest", message = "prices loaded=${it.loaded} failed=${it.failed} ${it.prices}") }
            }
            proScope.launch {
                entitlements.purchaseOutcome.collect { Napier.i(tag = "StoreTest", message = "purchase outcome ${it?.plan?.key} ${it?.result}") }
            }
            proScope.launch {
                entitlements.state.collect { Napier.i(tag = "StoreTest", message = "tier ${it.tier} plan ${it.plan}") }
            }
            entitlements.loadProducts()
            if ("storebuy" in tokens) entitlements.purchase(ConfigPlan.Lifetime)
        }
    }

    private suspend fun debugSeedPrinters() {
        printerRepository.load()
        val names = listOf("Voron 2.4 350", "Bambu Lab X1 Carbon", "Prusa MK4S", "Workshop Ender")
        val ids = names.mapNotNull { name ->
            printerRepository.profiles.value.firstOrNull { it.name == name }?.id
                ?: printerRepository.createCustom().getOrNull()?.also { printerRepository.update(id = it.id, change = ProfileChange.rename(name)) }?.id
        }
        ids.firstOrNull()?.let { printerRepository.setActive(it) }
        entitlements.debugSeedUsage(ids = ids, daysAgo = listOf(0, 3, 7, 30))
    }

    fun appViewModel() = AppViewModel(appearance = appearance)

    /** App settings; [onClose] leaves the screen (AppViewModel.onSettingsClosed). Created per open, closed by the host. */
    fun appSettingsViewModel(onClose: () -> Unit = {}) = AppSettingsViewModel(
        preferences = preferences,
        appearance = appearance,
        printers = printerRepository,
        filaments = filamentRepository,
        prints = printProfileRepository,
        exporter = profileExporter,
        profileImport = profileImport,
        pro = proAccess,
        paywall = paywall,
        dateFormatter = platform.dateFormatter,
        clock = clock,
        engineVersion = { runCatching { slicingEngine.version }.getOrDefault("") },
        appVersion = platform.appVersion,
        exportDir = platform.cacheDir + "/settings-export",
        reportSheetFactory = { kind, close ->
            ReportSheetViewModel(
                kind = kind,
                platform = platform,
                mail = platform.mail,
                upload = platform.upload,
                deviceInfo = platform.deviceInfo,
                preferences = preferences,
                projects = projectRepository,
                exporter = profileExporter,
                createReport = createBugReport,
                onClose = close,
                review = reviewPrompter,
            )
        },
        onClose = onClose,
    )

    /** Brush steps of the paint workspace run here: one thread, off Main. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val paintStepDispatcher = Dispatchers.Default.limitedParallelism(1)

    /** Hand-over of a multi-filament 3MF from the Projects screen to the editor (multi-color AC38). */
    private val pendingImports = de.crysxd.pocketknife.feature.project.PendingImportStore()

    /** Only the first Projects view model of the process looks for stopped slices (stopped-while-slicing spec AC2). */
    private var stoppedSlicesChecked = false

    fun projectsViewModel() = ProjectsViewModel(
        repository = projectRepository,
        threeMf = threeMf,
        profiles = projectProfiles,
        preferences = preferences,
        dateFormatter = platform.dateFormatter,
        importFile = platform::importFile,
        workDir = platform.cacheDir + "/projects",
        ioDispatcher = Dispatchers.IO,
        scratch = scratchProjectStore,
        scratchDir = platform.filesDir + "/scratch",
        arranger = plateArranger,
        pendingImports = pendingImports,
        saleBanner = projectSaleBanner,
        review = reviewPrompter,
        crashFile = de.crysxd.pocketknife.core.ReportFiles.lastCrash(platform.filesDir),
        checkStoppedSlices = !stoppedSlicesChecked,
    ).also { stoppedSlicesChecked = true }

    /** [projectId] null = new, unsaved project; [onClose] leaves the editor (AppViewModel.onEditorClosed). */
    fun editorViewModel(projectId: String? = null, onClose: () -> Unit = {}, onLoaded: () -> Unit = {}, onOpenSettings: () -> Unit = {}) = EditorViewModel(
        projectId = projectId,
        repository = projectRepository,
        threeMf = threeMf,
        profiles = projectProfiles,
        onClose = onClose,
        onLoaded = onLoaded,
        onOpenSettings = onOpenSettings,
        engine = slicingEngine,
        arranger = plateArranger,
        importFile = platform::importFile,
        copyBundledModel = platform::copyBundledModel,
        workDir = platform.cacheDir + "/editor",
        ioDispatcher = Dispatchers.IO,
        background = platform.backgroundSlicing,
        preferences = preferences,
        profileImport = profileImport,
        printSheet = printSheet,
        pro = proAccess,
        pendingImports = pendingImports,
        paintBridge = platform.nativeBridge,
        paintStepDispatcher = paintStepDispatcher,
        penSignal = ::platformPrefersPen,
        review = reviewPrompter,
        darkAppearance = appearance.dark,
        appOverlayShowing = ::appOverlayShowing,
    )
}
