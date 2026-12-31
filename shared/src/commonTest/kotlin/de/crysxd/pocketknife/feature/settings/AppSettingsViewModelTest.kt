package de.crysxd.pocketknife.feature.settings

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.TestPaths
import de.crysxd.pocketknife.canvas.CanvasOptions
import de.crysxd.pocketknife.core.Appearance
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.FilePreferences
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.profileimport.ProfileImportEntry
import de.crysxd.pocketknife.feature.pro.PaywallEntry
import de.crysxd.pocketknife.feature.pro.ProAccess
import de.crysxd.pocketknife.feature.pro.ProPlan
import de.crysxd.pocketknife.feature.pro.StoreKind
import de.crysxd.pocketknife.feature.project.FakeDateFormatter
import de.crysxd.pocketknife.feature.pro.ProFeature
import de.crysxd.pocketknife.feature.pro.ProTier
import de.crysxd.pocketknife.feature.pro.TestPro
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.core.logging.CachedAntiLog
import de.crysxd.pocketknife.feature.report.CreateBugReport
import de.crysxd.pocketknife.feature.report.ProjectExport
import de.crysxd.pocketknife.feature.report.FakeDevice
import de.crysxd.pocketknife.feature.report.FakeMail
import de.crysxd.pocketknife.feature.report.FakePlatform
import de.crysxd.pocketknife.feature.report.FakeUpload
import de.crysxd.pocketknife.feature.report.ReportKind
import de.crysxd.pocketknife.feature.report.ReportSheetViewModel
import de.crysxd.pocketknife.profiles.export.ProfileExporter
import de.crysxd.pocketknife.profiles.importer.ImportSelection
import de.crysxd.pocketknife.profiles.importer.ProfileImporter
import de.crysxd.pocketknife.profiles.importer.fixture
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.sharedTestLibrary
import de.crysxd.pocketknife.profiles.store.P2S
import de.crysxd.pocketknife.profiles.store.Repos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.openZip
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** One test per acceptance criterion of the app-settings spec the settings view model owns (AC4 / AC5 live in the editor tests). */
@OptIn(ExperimentalCoroutinesApi::class)
class AppSettingsViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val repos = Repos(io = dispatcher)
    private val preferences: Preferences = repos.preferences
    private val exportDir = TestFiles.newDir()
    private var closed = 0
    private var helpOpened = 0
    private val entry = object : ProfileImportEntry {
        override fun onChooseFile() = Unit
        override fun onHowToExport() {
            helpOpened++
        }
    }
    private val viewModels = mutableListOf<AppSettingsViewModel>()
    private val opened = mutableListOf<ReportKind>()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() {
        viewModels.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun viewModel(
        prefs: Preferences = preferences,
        engine: String = "2.5.0",
        pro: ProAccess? = null,
        paywall: PaywallEntry? = null,
    ) = AppSettingsViewModel(
        preferences = prefs,
        printers = repos.printers,
        filaments = repos.filaments,
        prints = repos.prints,
        exporter = ProfileExporter(repos.printers, repos.filaments, repos.prints, clock = { 1L }, io = dispatcher),
        profileImport = entry,
        engineVersion = { engine },
        appVersion = "1.2.3",
        exportDir = exportDir,
        reportSheetFactory = { kind, close ->
            opened += kind
            ReportSheetViewModel(
                kind = kind,
                platform = FakePlatform(filesDir = exportDir, cacheDir = exportDir),
                mail = FakeMail(),
                upload = FakeUpload(),
                deviceInfo = FakeDevice(),
                preferences = prefs,
                projects = FileProjectRepository(dir = "$exportDir/projects", clock = { 1L }),
                exporter = ProfileExporter(repos.printers, repos.filaments, repos.prints, clock = { 1L }, io = dispatcher),
                createReport = CreateBugReport(
                    platform = FakePlatform(filesDir = exportDir, cacheDir = exportDir),
                    deviceInfo = FakeDevice(),
                    preferences = prefs,
                    log = CachedAntiLog(),
                    printers = repos.printers,
                    filaments = repos.filaments,
                    prints = repos.prints,
                    exporter = ProfileExporter(repos.printers, repos.filaments, repos.prints, clock = { 1L }, io = dispatcher),
                    projectExport = ProjectExport { _, _ -> Result.failure(IllegalStateException()) },
                    engineVersion = { "" },
                    io = dispatcher,
                ),
                onClose = close,
                ioDispatcher = dispatcher,
            )
        },
        onClose = { closed++ },
        pro = pro,
        paywall = paywall,
        dateFormatter = FakeDateFormatter(),
        clock = { 1_800_000_000_000L },
        storeKind = StoreKind.GooglePlay,
    ).also { viewModels += it }

    private val AppSettingsViewModel.s get() = state.value
    private fun AppSettingsViewModel.row(id: SettingsRowId) = s.groups.flatMap { it.rows }.first { it.id == id }

    private suspend fun importVoron() {
        val importer = ProfileImporter(sharedTestLibrary, repos.printers, repos.filaments, repos.prints, io = dispatcher)
        val plan = importer.read(fixture("Voron 2.4.orca_printer")).getOrThrow()
        importer.store(plan, ImportSelection.defaultFor(plan)).getOrThrow()
    }

    @Test
    fun `AC1 Done and back close from the main page back goes up from a sub page`() {
        val vm = viewModel()
        vm.onCloseClicked()
        assertEquals(1, closed)
        vm.onBackClicked()
        assertEquals(2, closed)
        vm.onLicensesClicked()
        vm.onLicenseClicked("orcaslicer")
        vm.onBackClicked()
        assertEquals(AppSettingsPage.Licenses, vm.s.page)
        vm.onBackClicked()
        assertEquals(AppSettingsPage.Main, vm.s.page)
        assertEquals(2, closed)
        vm.onLicensesClicked()
        vm.onCloseClicked()
        assertEquals(3, closed)
    }

    @Test
    fun `smooth edges is on by default and persists and feeds the canvas options`() {
        val vm = viewModel()
        val row = vm.s.groups.first { it.label == Strings.AppSettings.GROUP_PREVIEW }.rows.last()
        assertEquals(SettingsRowId.SmoothEdges, row.id)
        assertEquals(SettingsRowKind.Toggle, row.kind)
        assertTrue(row.checked)
        assertTrue(preferences.smoothEdges)

        vm.onSmoothEdgesToggled(false)
        assertFalse(vm.row(SettingsRowId.SmoothEdges).checked)
        assertFalse(preferences.smoothEdges)
        assertFalse(CanvasOptions.smoothEdges)
        assertEquals("?aa=0", CanvasOptions.query(debugBuild = false))
        assertEquals("?aa=0&debug=1", CanvasOptions.query(debugBuild = true))
        // A new view model (next app start) shows what was stored.
        assertFalse(viewModel().row(SettingsRowId.SmoothEdges).checked)

        vm.onSmoothEdgesToggled(true)
        assertTrue(preferences.smoothEdges)
        assertTrue(CanvasOptions.smoothEdges)
        assertEquals("", CanvasOptions.query(debugBuild = false))
        assertEquals("?debug=1", CanvasOptions.query(debugBuild = true))
    }

    @Test
    fun `smooth edges is stored in a file and defaults to on`() {
        val dir = TestFiles.newDir()
        assertTrue(FilePreferences(dir).smoothEdges)
        FilePreferences(dir).smoothEdges = false
        assertFalse(FilePreferences(dir).smoothEdges)
        FilePreferences(dir).smoothEdges = true
        assertTrue(FilePreferences(dir).smoothEdges)
    }

    @Test
    fun `dark-mode AC1 Appearance is the first group with one Theme choice that defaults to System`() {
        val group = viewModel().s.groups.first()
        assertEquals("Appearance", group.label)
        val row = group.rows.single()
        assertEquals(SettingsRowId.Appearance, row.id)
        assertEquals(SettingsRowKind.Choice, row.kind)
        assertEquals("Theme", row.label)
        assertEquals(listOf("System", "Light", "Dark"), row.options)
        assertEquals(0, row.selectedIndex)
        assertEquals("System", row.value)
    }

    @Test
    fun `dark-mode AC2 the choice is persisted and survives a restart`() {
        val dir = TestFiles.newDir()
        val first = viewModel(prefs = FilePreferences(dir))
        first.onAppearanceSelected(2)
        assertEquals("Dark", first.row(SettingsRowId.Appearance).value)
        assertEquals(Appearance.Dark, FilePreferences(dir).appearance)
        assertEquals(2, viewModel(prefs = FilePreferences(dir)).row(SettingsRowId.Appearance).selectedIndex)
        first.onAppearanceSelected(0) // System = the default, stored as no file
        assertFalse(Files.exists("$dir/appearance"))
        first.onAppearanceSelected(7)
        assertEquals("System", first.row(SettingsRowId.Appearance).value)
    }

    @Test
    fun `dark-mode AC2 unknown stored value reads as System`() {
        val dir = TestFiles.newDir()
        Files.mkdirs(dir)
        Files.writeText("$dir/appearance", "Sepia")
        assertEquals(Appearance.Dark, FilePreferences(dir).appearance)
    }

    @Test
    fun `AC2 groups and rows are in the specified order`() {
        val vm = viewModel()
        assertEquals(listOf("Appearance", "Slicing", "Preview", "Profiles", "Privacy", "Help"), vm.s.groups.map { it.label })
        assertEquals(
            listOf(
                listOf(SettingsRowId.Appearance),
                listOf(SettingsRowId.AnimatePreview, SettingsRowId.BackgroundSlicing, SettingsRowId.AllowMixedTemperatures),
                listOf(SettingsRowId.PreviewDetail, SettingsRowId.SmoothEdges),
                listOf(SettingsRowId.ImportProfiles, SettingsRowId.ExportProfiles, SettingsRowId.DeleteAllProfiles),
                listOf(SettingsRowId.CrashReporting),
                listOf(SettingsRowId.Faq, SettingsRowId.BugReport, SettingsRowId.Feedback, SettingsRowId.RateApp),
            ),
            vm.s.groups.map { g -> g.rows.map { it.id } },
        )
        assertEquals(SettingsRowKind.Toggle, vm.row(SettingsRowId.AnimatePreview).kind)
        assertEquals(SettingsRowKind.ExternalLink, vm.row(SettingsRowId.Faq).kind)
        assertEquals(SettingsRowKind.Link, vm.row(SettingsRowId.BugReport).kind)
        assertTrue(vm.row(SettingsRowId.DeleteAllProfiles).danger)
        assertEquals("From Orca or Bambu Studio", vm.row(SettingsRowId.ImportProfiles).subtitle)
    }

    @Test
    fun `preview-performance AC1 preview detail defaults to Auto and survives a restart`() {
        val dir = TestFiles.newDir()
        val first = viewModel(prefs = FilePreferences(dir))
        with(first.row(SettingsRowId.PreviewDetail)) {
            assertEquals(SettingsRowKind.Choice, kind)
            assertEquals(listOf("Auto", "All layers", "Top 100 layers", "Top 50 layers", "Top 10 layers", "Top 3 layers", "Top layer"), options)
            assertEquals(0, selectedIndex)
            assertEquals("Auto", value)
        }
        first.onPreviewDetailSelected(5)
        assertEquals("Top 3 layers", first.row(SettingsRowId.PreviewDetail).value)
        val second = viewModel(prefs = FilePreferences(dir))
        assertEquals(5, second.row(SettingsRowId.PreviewDetail).selectedIndex)
        assertEquals(de.crysxd.pocketknife.core.PreviewLayers.Top3, FilePreferences(dir).previewLayers)
        second.onPreviewDetailSelected(0) // Auto = the default, stored as no file
        assertFalse(Files.exists("$dir/preview-layers"))
    }

    @Test
    fun `AC3 toggles default to on and survive a restart`() {
        val dir = TestFiles.newDir()
        val first = viewModel(prefs = FilePreferences(dir))
        assertTrue(listOf(SettingsRowId.AnimatePreview, SettingsRowId.BackgroundSlicing, SettingsRowId.CrashReporting).all { first.row(it).checked })
        first.onAnimatePreviewToggled(false)
        first.onBackgroundSlicingToggled(false)
        first.onCrashReportingToggled(false)
        val second = viewModel(prefs = FilePreferences(dir))
        assertFalse(second.row(SettingsRowId.AnimatePreview).checked)
        assertFalse(second.row(SettingsRowId.BackgroundSlicing).checked)
        assertFalse(second.row(SettingsRowId.CrashReporting).checked)
        // Stored inverted: switching back on removes the file, a missing file is on.
        second.onAnimatePreviewToggled(true)
        assertTrue(FilePreferences(dir).animatePreview)
        assertFalse(Files.exists("$dir/animate-preview-off"))
        assertTrue(Files.exists("$dir/background-slicing-off"))
    }

    @Test
    fun `Multi-color AC21 Allow mixed temperatures is off by default and survives a restart`() {
        val dir = TestFiles.newDir()
        val first = viewModel(prefs = FilePreferences(dir))
        val row = first.row(SettingsRowId.AllowMixedTemperatures)
        assertEquals(SettingsRowKind.Toggle, row.kind)
        assertEquals("Allow mixed temperatures", row.label)
        assertEquals("Slice plates whose filament temperatures do not overlap. Layers may not bond.", row.subtitle)
        assertFalse(row.checked)
        first.onAllowMixedTemperaturesToggled(true)
        assertTrue(first.row(SettingsRowId.AllowMixedTemperatures).checked)
        assertTrue(viewModel(prefs = FilePreferences(dir)).row(SettingsRowId.AllowMixedTemperatures).checked)
        first.onAllowMixedTemperaturesToggled(false)
        assertFalse(FilePreferences(dir).allowMixedTemperatures)
    }

    @Test
    fun `AC6 export sheet lists the kinds that have profiles all ticked Export needs one`() = runTest(dispatcher) {
        importVoron()
        val vm = viewModel()
        vm.onExportClicked()
        val sheet = vm.s.exportSheet!!
        assertEquals("Export profiles", sheet.title)
        assertEquals("Future Factory Mobile Slicer profiles.zip · library profiles are not included", sheet.footnote)
        assertEquals(listOf("Printers", "Filaments", "Print profiles"), sheet.rows.map { it.label })
        assertEquals("1 custom printer", sheet.rows[0].subtitle)
        assertTrue(sheet.rows[1].subtitle.endsWith("custom filaments"))
        assertTrue(sheet.rows.all { it.checked })
        assertTrue(sheet.exportEnabled)
        vm.onExportRowToggled(LibraryKind.Machine)
        vm.onExportRowToggled(LibraryKind.Filament)
        vm.onExportRowToggled(LibraryKind.Process)
        assertFalse(vm.s.exportSheet!!.exportEnabled)
        vm.onExportConfirmed()
        assertNull(vm.s.share)
        vm.onExportDismissed()
        assertNull(vm.s.exportSheet)
    }

    @Test
    fun `AC6 a row without profiles is hidden`() = runTest(dispatcher) {
        repos.printers.createCustom().getOrThrow()
        val vm = viewModel()
        vm.onExportClicked()
        assertEquals(listOf("Printers"), vm.s.exportSheet!!.rows.map { it.label })
    }

    @Test
    fun `AC7 export writes the zip and hands it to the share sheet`() = runTest(dispatcher) {
        importVoron()
        val vm = viewModel()
        vm.onExportClicked()
        vm.onExportConfirmed()
        val share = vm.s.share!!
        assertEquals("Future Factory Mobile Slicer profiles.zip", share.fileName)
        assertEquals("application/zip", share.mimeType)
        assertNull(vm.s.exportSheet)
        assertNull(vm.s.blockingLoader)
        val zip = FileSystem.SYSTEM.openZip(share.path.toPath())
        val names = zip.listRecursively("/".toPath()).map { it.toString().removePrefix("/") }.toList()
        assertTrue("bundle_structure.json" in names)
        assertTrue(names.any { it.startsWith("printer/") } && names.any { it.startsWith("filament/") } && names.any { it.startsWith("process/") })
        vm.onShareDismissed()
        assertNull(vm.s.share)
    }

    @Test
    fun `AC7 a failing export ends the loader with a toast and shares nothing`() = runTest(dispatcher) {
        repos.printers.createCustom().getOrThrow()
        // A file where the export folder should be: the folder cannot be created.
        val blocker = "${TestFiles.newDir()}/blocker"
        Files.writeText(blocker, "x")
        val vm = AppSettingsViewModel(
            preferences = preferences,
            printers = repos.printers,
            filaments = repos.filaments,
            prints = repos.prints,
            exporter = ProfileExporter(repos.printers, repos.filaments, repos.prints, clock = { 1L }, io = dispatcher),
            profileImport = entry,
            engineVersion = { "2.5.0" },
            appVersion = "1",
            exportDir = "$blocker/sub",
            reportSheetFactory = { _, _ -> error("unused") },
            onClose = {},
        ).also { viewModels += it }
        vm.onExportClicked()
        vm.onExportConfirmed()
        assertNull(vm.s.share)
        assertNull(vm.s.blockingLoader)
        assertEquals("Could not export profiles", vm.s.toast?.message)
    }

    @Test
    fun `AC8 export and delete are disabled without profiles and do nothing`() {
        val vm = viewModel()
        assertFalse(vm.row(SettingsRowId.ExportProfiles).enabled)
        assertFalse(vm.row(SettingsRowId.DeleteAllProfiles).enabled)
        vm.onExportClicked()
        vm.onDeleteAllClicked()
        assertNull(vm.s.exportSheet)
        assertNull(vm.s.deleteDialog)
    }

    @Test
    fun `AC8 library printers alone are no custom profiles to export`() = runTest(dispatcher) {
        repos.printers.createFromLibrary(P2S).getOrThrow()
        val vm = viewModel()
        assertFalse(vm.row(SettingsRowId.ExportProfiles).enabled)
        assertTrue(vm.row(SettingsRowId.DeleteAllProfiles).enabled)
    }

    @Test
    fun `AC9 delete all asks with the counts then removes everything and clears the ids`() = runTest(dispatcher) {
        importVoron()
        repos.filaments.markUsed(repos.filaments.profiles.value.first().id).getOrThrow()
        repos.prints.markUsed(repos.prints.profiles.value.first().id).getOrThrow()
        assertNotNull(preferences.activePrinterId)
        val printers = repos.printers.profiles.value.size
        val filaments = repos.filaments.profiles.value.size
        val vm = viewModel()
        vm.onDeleteAllClicked()
        val dialog = vm.s.deleteDialog!!
        assertEquals("Delete all custom profiles?", dialog.title)
        assertTrue(dialog.message.startsWith("Your $printers custom printer"), dialog.message)
        assertTrue(dialog.message.contains("$filaments custom filaments"), dialog.message)
        assertTrue(dialog.message.endsWith("Library profiles stay. Export them first if you want a backup; this cannot be undone."))
        assertEquals("Delete all profiles", dialog.confirmLabel)
        assertEquals("Delete all", dialog.dialogConfirmLabel)
        vm.onDeleteAllCancelled()
        assertNull(vm.s.deleteDialog)
        assertEquals(printers, repos.printers.profiles.value.size)
        vm.onDeleteAllClicked()
        vm.onDeleteAllConfirmed()
        assertTrue(repos.printers.profiles.value.isEmpty() && repos.filaments.profiles.value.isEmpty() && repos.prints.profiles.value.isEmpty())
        assertNull(preferences.activePrinterId)
        assertNull(preferences.lastFilamentId)
        assertNull(preferences.lastPrintProfileId)
        assertNull(repos.printers.activeId.value)
        assertEquals("All custom profiles deleted", vm.s.toast?.message)
        assertFalse(vm.row(SettingsRowId.DeleteAllProfiles).enabled)
    }

    @Test
    fun `AC9 the message leaves out parts that are zero and counts singular`() {
        assertEquals(
            "Your 1 custom printer is removed from this device. Library profiles stay. Export them first if you want a backup; this cannot be undone.",
            Strings.AppSettings.deleteMessage(printers = 1, filaments = 0, prints = 0),
        )
        assertEquals(
            "Your 3 custom printers, 8 custom filaments and 2 custom print profiles are removed from this device. Library profiles stay. " +
                "Export them first if you want a backup; this cannot be undone.",
            Strings.AppSettings.deleteMessage(printers = 3, filaments = 8, prints = 2),
        )
        assertTrue(Strings.AppSettings.deleteMessage(printers = 0, filaments = 2, prints = 1).startsWith("Your 2 custom filaments and 1 custom print profile are removed"))
    }

    @Test
    fun `AC9a Import profiles opens the profile import help screen`() {
        val vm = viewModel()
        vm.onImportProfilesClicked()
        assertEquals(1, helpOpened)
    }

    @Test
    fun `AC10 crash reporting is persisted and applied at the next start`() {
        val vm = viewModel()
        vm.onCrashReportingToggled(false)
        assertFalse(preferences.crashReporting)
        assertFalse(vm.row(SettingsRowId.CrashReporting).checked)
        assertEquals("Anonymous; no models or files are sent", vm.row(SettingsRowId.CrashReporting).subtitle)
    }

    @Test
    fun `AC11 FAQ shows Coming soon`() {
        val vm = viewModel()
        vm.onFaqClicked()
        assertEquals("Coming soon", vm.s.toast?.message)
        val id = vm.s.toast!!.id
        vm.onToastExpired()
        assertNull(vm.s.toast)
        vm.onFaqClicked()
        assertTrue(vm.s.toast!!.id != id)
    }

    @Test
    fun `store review AC11 the Rate row follows Send feedback and opens the store page without touching the prompt counters`() {
        preferences.reviewSliceCount = 4
        preferences.reviewSliceDays = 3
        val vm = viewModel()
        val help = vm.s.groups.last().rows
        assertEquals(SettingsRowId.Feedback, help[help.lastIndex - 1].id)
        val row = vm.row(SettingsRowId.RateApp)
        assertEquals("Rate Future Factory Mobile Slicer", row.label)
        assertEquals(Strings.AppSettings.rateSubtitle, row.subtitle)
        assertTrue(row.subtitle in listOf("Leave a review in the App Store", "Leave a review on Google Play"))
        vm.onRateAppClicked()
        assertEquals(Strings.AppSettings.rateUrl, vm.s.openUrl)
        assertTrue(vm.s.openUrl in listOf("https://apps.apple.com/app/id6837209652?action=write-review", "market://details?id=de.crysxd.pocketknife"))
        vm.onUrlOpened()
        assertNull(vm.s.openUrl)
        assertEquals(4, preferences.reviewSliceCount)
        assertEquals(3, preferences.reviewSliceDays)
        assertNull(preferences.reviewLastAskedAt)
        assertNull(preferences.reviewLastAskedVersion)
    }

    @Test
    fun `AC12 bug report and feedback open the report sheet in their variant`() {
        val vm = viewModel()
        assertNull(vm.s.reportSheet)
        vm.onBugReportClicked()
        assertEquals(ReportKind.Bug, vm.s.reportSheet?.kind)
        assertEquals("Bug report", vm.s.reportSheet?.title)
        vm.reportSheet!!.onCancelClicked()
        assertNull(vm.s.reportSheet)
        assertNull(vm.reportSheet)
        vm.onFeedbackClicked()
        assertEquals(ReportKind.Feedback, vm.s.reportSheet?.kind)
        // System back closes the open sheet, not settings.
        vm.onBackClicked()
        assertNull(vm.s.reportSheet)
        assertEquals(0, closed)
        assertEquals(listOf(ReportKind.Bug, ReportKind.Feedback), opened)
        // The sheet's text lives in the embedded state.
        vm.onBugReportClicked()
        vm.reportSheet!!.onTextChanged("hello")
        assertEquals("hello", vm.s.reportSheet?.text)
    }

    @Test
    fun `AC13 footer shows data privacy and terms links`() {
        val footer = viewModel().s.footer
        assertEquals("Data privacy", footer.privacyLabel)
        assertEquals("Terms", footer.termsLabel)
        assertEquals("Licenses", footer.licensesLabel)
        assertEquals(" \u2013 ", footer.linkSeparator)
    }

    @Test
    fun `AC13 privacy and terms open the hosted pages`() {
        val vm = viewModel()
        vm.onPrivacyClicked()
        assertEquals("https://pocketknife-app.web.app/privacy", vm.s.openUrl)
        vm.onUrlOpened()
        assertNull(vm.s.openUrl)
        vm.onTermsClicked()
        assertEquals("https://pocketknife-app.web.app/terms", vm.s.openUrl)
        vm.onUrlOpened()
        assertNull(vm.s.openUrl)
        assertEquals(AppSettingsPage.Main, vm.s.page)
    }

    @Test
    fun `AC13 footer shows the app and the engine version hides the engine line when unknown`() {
        val footer = viewModel().s.footer
        assertEquals("Version 1.2.3 was", footer.versionLine)
        assertEquals("made for you with love in Europe 🇪🇺", footer.madeLine)
        assertEquals("Using Orca 2.5.0 slicing engine", footer.engineLine)
        assertEquals(listOf("1.2.3", "for you"), footer.boldParts)
        assertEquals("Licenses", footer.licensesLabel)
        assertNull(viewModel(engine = "unknown").s.footer.engineLine)
        assertNull(viewModel(engine = "").s.footer.engineLine)
    }

    @Test
    fun `AC14 licenses page has the lead the GitLab link and sorts the components alphabetically`() {
        val vm = viewModel()
        vm.onLicensesClicked()
        val page = vm.s.licenses!!
        assertEquals("Open source licenses", vm.s.title)
        assertEquals("Future Factory Mobile Slicer is free software under the GNU AGPL 3.0. The source code is on GitLab.", page.lead)
        assertTrue(page.lead.endsWith(page.linkText + "."))
        val names = page.rows.map { it.name.lowercase() }
        assertEquals(names.sorted(), names)
        assertEquals("GNU AGPL 3.0", page.rows.first { it.name == "OrcaSlicer" }.license)
        assertEquals(listOf("Settings", "Open source licenses"), vm.s.stackTitles)
        vm.onSourceLinkClicked()
        assertEquals("https://gitlab.com/realoctoapp/pocketknife", vm.s.openUrl)
        vm.onUrlOpened()
        assertNull(vm.s.openUrl)
    }

    @Test
    fun `AC15 the bundled list has the hand-kept components and every license text`() {
        val bundled = LicenseCatalog.components
        assertTrue(bundled.size >= 6, "components found: ${bundled.map { it.name }}")
        // Every component has a license text.
        for (c in bundled) assertTrue(c.textIds.all { GeneratedLicenses.texts[it].orEmpty().length > 100 }, "no text for ${c.name}")
        // The Gradle dependencies come from the licensee reports.
        assertTrue(bundled.any { it.name == "okio" } && bundled.any { it.name == "Kotlin" })
    }

    @Test
    fun `AC16 a component opens its full text and project link`() {
        val vm = viewModel()
        vm.onLicensesClicked()
        vm.onLicenseClicked("orcaslicer")
        assertEquals(AppSettingsPage.License, vm.s.page)
        assertEquals("OrcaSlicer", vm.s.title)
        val detail = vm.s.license!!
        assertTrue(detail.paragraphs.size > 50, "AGPL in paragraphs: ${detail.paragraphs.size}")
        assertTrue(detail.paragraphs.any { it.contains("GNU AFFERO GENERAL PUBLIC LICENSE") })
        assertEquals("https://github.com/OrcaSlicer/OrcaSlicer", detail.url)
        vm.onLicenseUrlClicked()
        assertEquals("https://github.com/OrcaSlicer/OrcaSlicer", vm.s.openUrl)
        vm.onLicenseClicked("does-not-exist")
        assertEquals("OrcaSlicer", vm.s.title)
    }

    @Test
    fun `AC17 copy has no em dashes and says Future Factory Mobile Slicer with a space`() {
        val source = Files.readText("${TestPaths.REPO_ROOT}/shared/src/commonMain/kotlin/de/crysxd/pocketknife/core/Strings.kt")!!
        val appSettings = source.substring(source.indexOf("object AppSettings"))
        assertFalse(appSettings.contains('—'), "em dash in the AppSettings strings")
        assertFalse(source.contains("PocketKnife"), "user-facing copy says \"Future Factory Mobile Slicer\"")
        assertEquals("Future Factory Mobile Slicer", Strings.APP_NAME)
    }

    // ---- Pro gates (pro spec AC5, AC6, AC8) ----

    @Test
    fun `AC8 Import profiles is free with no badge and opens the import at once`() {
        val pro = TestPro(ProTier.Free)
        val vm = viewModel(pro = pro.access)
        assertNull(vm.row(SettingsRowId.ImportProfiles).badge)
        vm.onImportProfilesClicked()
        assertEquals(1, helpOpened)
        assertNull(pro.pending)
    }

    private class FakePaywall : PaywallEntry {
        val calls = mutableListOf<String>()
        override fun onOpenFromSettings() { calls += "open" }
        override fun onRestoreFromSettings() { calls += "restore" }
        override fun onSwitchToLifetime() { calls += "switch" }
        override fun onOpenSale() { calls += "sale" }
    }

    @Test
    fun `AC26 subscribers get Switch to lifetime and a switched lifetime keeps Manage subscription while it renews`() {
        val pro = TestPro(ProTier.Pro)
        val paywall = FakePaywall()
        val vm = viewModel(pro = pro.access, paywall = paywall)
        pro.state.value = pro.state.value.copy(plan = ProPlan.Monthly)
        assertEquals("Switch to lifetime", vm.row(SettingsRowId.SwitchToLifetime).label)
        vm.onSwitchToLifetimeClicked()
        assertEquals(listOf("switch"), paywall.calls)

        pro.state.value = pro.state.value.copy(plan = ProPlan.Lifetime, subscriptionRenews = true)
        assertFalse(vm.s.groups.flatMap { it.rows }.any { it.id == SettingsRowId.SwitchToLifetime })
        assertEquals("Change or cancel in Google Play", vm.row(SettingsRowId.ManageSubscription).subtitle)
        vm.onProRowClicked()
        assertEquals("https://play.google.com/store/account/subscriptions?package=de.crysxd.pocketknife", vm.s.openUrl)

        pro.state.value = pro.state.value.copy(subscriptionRenews = false)
        assertFalse(vm.s.groups.any { it.label == "Purchases" })
    }

    @Test
    fun `AC16 the Pro row opens the paywall for Free and Trial and Restore sits in Purchases`() {
        val pro = TestPro(ProTier.Free)
        val paywall = FakePaywall()
        val vm = viewModel(pro = pro.access, paywall = paywall)
        assertEquals("Future Factory Mobile Slicer Pro", vm.s.proRow?.title)
        assertEquals("Free \u00b7 try Future Factory Mobile Slicer Pro for 3 days", vm.s.proRow?.subtitle)
        assertEquals(listOf("Appearance", "Slicing", "Preview", "Profiles", "Privacy", "Purchases", "Help"), vm.s.groups.map { it.label })
        assertEquals("Already bought Future Factory Mobile Slicer Pro on this account?", vm.row(SettingsRowId.RestorePurchase).subtitle)
        vm.onProRowClicked()
        vm.onRestoreClicked()
        assertEquals(listOf("open", "restore"), paywall.calls)
        pro.set(ProTier.Trial)
        assertTrue(vm.s.groups.flatMap { it.rows }.any { it.id == SettingsRowId.RestorePurchase })
    }

    @Test
    fun `AC16 a Pro subscription opens the store management and lifetime does nothing`() {
        val pro = TestPro(ProTier.Pro)
        val paywall = FakePaywall()
        val vm = viewModel(pro = pro.access, paywall = paywall)
        pro.state.value = pro.state.value.copy(plan = ProPlan.Lifetime)
        assertEquals("Unlocked; thank you for the support", vm.s.proRow?.subtitle)
        assertFalse(vm.s.groups.any { it.label == "Purchases" })
        vm.onProRowClicked()
        assertNull(vm.s.openUrl)
        assertTrue(paywall.calls.isEmpty())

        pro.state.value = pro.state.value.copy(plan = ProPlan.Yearly)
        assertEquals("Change or cancel in Google Play", vm.row(SettingsRowId.ManageSubscription).subtitle)
        vm.onProRowClicked()
        assertEquals("https://play.google.com/store/account/subscriptions?package=de.crysxd.pocketknife", vm.s.openUrl)
        vm.onUrlOpened()
        vm.onManageSubscriptionClicked()
        assertNotNull(vm.s.openUrl)
        assertTrue(paywall.calls.isEmpty())
    }

    @Test
    fun `AC16 beta Pro without a plan shows no manage row and no action`() {
        val pro = TestPro(ProTier.Pro)
        val vm = viewModel(pro = pro.access, paywall = FakePaywall())
        assertFalse(vm.s.groups.any { it.label == "Purchases" })
        vm.onProRowClicked()
        assertNull(vm.s.openUrl)
    }
}
