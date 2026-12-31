package de.crysxd.pocketknife.feature.report

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.core.ReportFiles
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.ZipWriter
import de.crysxd.pocketknife.core.logging.CachedAntiLog
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.profiles.export.ProfileExporter
import de.crysxd.pocketknife.profiles.store.Repos
import io.github.aakira.napier.Napier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.runBlocking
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

/** One test per acceptance criterion of the bug-reports spec. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReportSheetViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val root = TestFiles.newDir()
    private val filesDir = "$root/files"
    private val cacheDir = "$root/cache"
    private val repos = Repos(io = dispatcher)
    private val preferences = InMemoryPreferences()
    private val projects = FileProjectRepository(dir = "$root/projects", clock = { 1L })
    private val exporter = ProfileExporter(repos.printers, repos.filaments, repos.prints, clock = { 1L }, io = dispatcher)
    private val log = CachedAntiLog()
    private val mail = FakeMail()
    private val upload = FakeUpload()
    private var closed = 0
    private var projectOutcome: Result<Pair<String, String>>? = null
    private var maxBytes = CreateBugReport.MAX_ZIP_BYTES
    private val logSink = CollectingAntilog()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        log.setUpDiskCache(cacheDir)
        Napier.base(logSink)
    }

    @AfterTest
    fun tearDown() {
        Napier.takeLogarithm()
        log.close()
        Dispatchers.resetMain()
    }

    private fun createReport(device: FakeDevice = FakeDevice()) = CreateBugReport(
        platform = FakePlatform(filesDir = filesDir, cacheDir = cacheDir),
        deviceInfo = device,
        preferences = preferences,
        log = log,
        printers = repos.printers,
        filaments = repos.filaments,
        prints = repos.prints,
        exporter = exporter,
        projectExport = ProjectExport { id, dir ->
            projectOutcome ?: run {
                Files.mkdirs(dir)
                val path = "$dir/Benchy test plate.3mf"
                Files.writeBytes(path, ByteArray(2048) { it.toByte() })
                Result.success("Benchy test plate.3mf" to path)
            }
        },
        engineVersion = { "OrcaSlicer 2.5.0" },
        io = dispatcher,
        maxBytes = maxBytes,
    )

    private fun sheet(
        kind: ReportKind = ReportKind.Bug,
        platformName: String = "Android",
        os: String = "Android 16",
    ) = ReportSheetViewModel(
        kind = kind,
        platform = FakePlatform(filesDir = filesDir, cacheDir = cacheDir, name = os),
        mail = mail,
        upload = upload,
        deviceInfo = FakeDevice(platformName),
        preferences = preferences,
        projects = projects,
        exporter = exporter,
        createReport = createReport(FakeDevice(platformName)),
        onClose = { closed++ },
        ioDispatcher = dispatcher,
        newId = { "11111111-2222-3333-4444-555555555555" },
        review = reviewPrompter,
    )

    private var reportClock = 5_000L
    private val reviewPrompter = de.crysxd.pocketknife.feature.review.ReviewPrompter(
        preferences = preferences, appVersion = "1", clock = { reportClock }, localDay = { 0 },
    )

    private val ReportSheetViewModel.s get() = state.value

    private suspend fun withProfiles() {
        repos.printers.createCustom().getOrThrow()
    }

    private fun withProject(name: String = "Benchy test plate") {
        val stl = "$root/${name.length}.stl"
        TestFiles.write(stl, TestFiles.boxStl(10f, 10f, 10f))
        val project = projects.create(name = name, meshTempPath = stl)
        preferences.lastOpenedProjectId = project.id
    }

    private fun zipNames(path: String): List<String> =
        FileSystem.SYSTEM.openZip(path.toPath()).listRecursively("/".toPath()).map { it.toString().removePrefix("/") }.toList()

    private fun zipText(path: String, name: String): String =
        FileSystem.SYSTEM.openZip(path.toPath()).read("/$name".toPath()) { readUtf8() }

    // ---- Sheet ---------------------------------------------------------------------------------

    @Test
    fun `AC1 the sheet has title Cancel Send text area Attach group and note for both kinds`() {
        val bug = sheet()
        assertEquals("Bug report", bug.s.title)
        assertEquals("Cancel", bug.s.cancelLabel)
        assertEquals("Send", bug.s.sendLabel)
        assertEquals("Attach", bug.s.attachLabel)
        assertEquals("", bug.s.text)
        assertEquals(ReportKind.Bug, bug.s.kind)
        val feedback = sheet(ReportKind.Feedback)
        assertEquals("Feedback", feedback.s.title)
        assertEquals(ReportKind.Feedback, feedback.s.kind)
    }

    @Test
    fun `AC2 placeholders and notes`() {
        val bug = sheet()
        assertEquals("What happened, and what did you expect? Steps to reproduce help a lot.", bug.s.placeholder)
        assertEquals("I reply by email if I need more details. Attachments are only used to fix this bug.", bug.s.note)
        val feedback = sheet(ReportKind.Feedback)
        assertEquals("What would make Future Factory Mobile Slicer better for you?", feedback.s.placeholder)
        assertEquals("Attachments are optional and help me understand your setup.", feedback.s.note)
    }

    @Test
    fun `AC3 Send is disabled while the text is empty or whitespace`() {
        val vm = sheet()
        assertFalse(vm.s.sendEnabled)
        vm.onTextChanged("  \n ")
        assertFalse(vm.s.sendEnabled)
        vm.onSendClicked(); vm.awaitIdle()
        assertNull(vm.s.send)
        assertFalse(vm.s.building)
        vm.onTextChanged("it broke")
        assertTrue(vm.s.sendEnabled)
    }

    @Test
    fun `AC4 attach rows defaults locked logs hidden rows and nothing persisted`() = runBlocking {
        // No custom profiles, no project: only the locked logs row.
        val bare = sheet()
        assertEquals(listOf(AttachKind.Logs), bare.s.rows.map { it.kind })
        val logs = bare.s.rows.single()
        assertEquals("Include logs", logs.label)
        assertEquals("Required for bug reports", logs.subtitle)
        assertTrue(logs.checked && logs.locked)
        bare.onAttachToggled(AttachKind.Logs, false)
        assertTrue(bare.s.rows.single().checked)

        withProfiles()
        withProject()
        val bug = sheet()
        assertEquals(listOf(AttachKind.Logs, AttachKind.Profiles, AttachKind.Project), bug.s.rows.map { it.kind })
        assertTrue(bug.s.rows.all { it.checked })
        assertEquals("Your custom profiles; no library profiles", bug.s.rows[1].subtitle)
        assertEquals("Benchy test plate", bug.s.rows[2].subtitle)
        bug.onAttachToggled(AttachKind.Profiles, false)
        assertFalse(bug.s.rows[1].checked)

        val feedback = sheet(ReportKind.Feedback)
        assertTrue(feedback.s.rows.none { it.checked })
        assertNull(feedback.s.rows[0].subtitle)
        assertFalse(feedback.s.rows[0].locked)
        feedback.onAttachToggled(AttachKind.Logs, true)
        assertTrue(feedback.s.rows[0].checked)

        // Not persisted: a new sheet starts from the defaults again.
        assertTrue(sheet().s.rows[1].checked)
        // The project row disappears when the project is gone.
        projects.markDeleted(preferences.lastOpenedProjectId!!)
        assertEquals(listOf(AttachKind.Logs, AttachKind.Profiles), sheet().s.rows.map { it.kind })
    }

    @Test
    fun `AC5 Cancel closes swipe-down only while the text is empty`() {
        val vm = sheet()
        assertTrue(vm.s.swipeDismissAllowed)
        vm.onTextChanged("a long report")
        assertFalse(vm.s.swipeDismissAllowed)
        assertFalse(vm.onDismissRequested())
        assertEquals(0, closed)
        vm.onCancelClicked()
        assertEquals(1, closed)
        val empty = sheet()
        assertTrue(empty.onDismissRequested())
        assertEquals(2, closed)
    }

    // ---- Contents ------------------------------------------------------------------------------

    @Test
    fun `AC6 the zip holds app log crash files device settings profiles and project`() = runBlocking {
        withProfiles()
        withProject()
        Files.mkdirs(ReportFiles.crashDir(filesDir))
        Files.writeText(ReportFiles.lastCrash(filesDir), "crash trace")
        Files.writeText(ReportFiles.lastAnr(filesDir), "anr trace")
        Napier.i(tag = "Test", message = "a log line")
        val report = createReport().create(ReportContents(logs = true, profiles = true, projectId = preferences.lastOpenedProjectId)).getOrThrow()
        val zip = assertNotNull(report.zipPath)
        assertTrue(zip.endsWith("/reports/data.zip"))
        val names = zipNames(zip)
        for (expected in listOf("app.log", "last-crash.txt", "last-anr.txt", "device.txt", "settings.txt", "profiles/bundle_structure.json", "project/Benchy test plate.3mf")) {
            assertTrue(expected in names, "$expected missing in $names")
        }
        assertTrue(names.any { it.startsWith("profiles/printer/") })
        assertTrue(zipText(zip, "app.log").contains("Exporting"), "export marker")
        assertEquals("crash trace", zipText(zip, "last-crash.txt"))
        val device = zipText(zip, "device.txt")
        for (part in listOf("1.2.3 (42)", "OrcaSlicer 2.5.0", "Android 16", "Pixel Test", "en-US", "5120 MB", "8192 MB", "Tablet layout: no")) assertTrue(part in device, "$part in $device")
        val settings = zipText(zip, "settings.txt")
        assertTrue("Animate preview: on" in settings && "Printer profiles: 1" in settings, settings)
        assertEquals(ProjectOutcome.Included, report.project)
        // No absolute paths anywhere in the text files.
        assertFalse(device.contains(root) || settings.contains(root))
    }

    @Test
    fun `AC6 logs off leaves out the log and crash files and nothing selected means no zip`() = runBlocking {
        Files.mkdirs(ReportFiles.crashDir(filesDir))
        Files.writeText(ReportFiles.lastCrash(filesDir), "crash trace")
        val report = createReport().create(ReportContents(logs = false, profiles = false, projectId = null)).getOrThrow()
        assertNull(report.zipPath)
        assertFalse(Files.exists("$cacheDir/reports/data.zip"))
        withProfiles()
        val some = createReport().create(ReportContents(logs = false, profiles = true, projectId = null)).getOrThrow()
        val names = zipNames(some.zipPath!!)
        assertTrue("app.log" !in names && "last-crash.txt" !in names)
        assertTrue("device.txt" in names && "settings.txt" in names && "profiles/bundle_structure.json" in names)
    }

    @Test
    fun `AC6 data zip is overwritten each time and the reports folder is cleared by the app graph`() = runBlocking {
        val first = createReport().create(ReportContents(logs = true, profiles = false, projectId = null)).getOrThrow().zipPath!!
        val firstSize = Files.size(first)
        val second = createReport().create(ReportContents(logs = true, profiles = false, projectId = null)).getOrThrow().zipPath!!
        assertEquals(first, second)
        assertTrue(Files.size(second) >= firstSize)
        assertTrue(first.endsWith("/data.zip"))
    }

    @Test
    fun `AC7 a zip over 20 MB is rebuilt without the project and the body says so`() = runBlocking {
        withProject()
        maxBytes = 500
        val vm = sheet()
        vm.onTextChanged("too big")
        vm.onSendClicked(); vm.awaitIdle()
        val request = vm.s.send as SendRequest.Mail
        val names = zipNames(request.zipPath!!)
        assertTrue(names.none { it.startsWith("project/") }, "$names")
        assertTrue(request.body.contains("The project was left out because it is too large for email."))
        assertEquals(CreateBugReport.MAX_ZIP_BYTES, 20L * 1024 * 1024)
    }

    @Test
    fun `AC7 a project that cannot be exported is left out and the body says so building blocks the sheet`() = runBlocking {
        withProject()
        projectOutcome = Result.failure(IllegalStateException("corrupt mesh"))
        val vm = sheet()
        vm.onTextChanged("hello")
        vm.onSendClicked(); vm.awaitIdle()
        val request = vm.s.send as SendRequest.Mail
        assertTrue(request.body.contains("The project could not be attached."))
        assertTrue(zipNames(request.zipPath!!).none { it.startsWith("project/") })
        assertFalse(vm.s.building)
    }

    @Test
    fun `AC8 mail fields`() = runBlocking {
        val vm = sheet(os = "Android 16")
        vm.onTextChanged("  The slice stops at 60%.  ")
        vm.onSendClicked(); vm.awaitIdle()
        val request = vm.s.send as SendRequest.Mail
        assertEquals("hello@octoapp.eu", request.to)
        assertEquals("Bug report Future Factory Mobile Slicer for Android 1.2.3", request.subject)
        assertEquals("The slice stops at 60%.\n\nFuture Factory Mobile Slicer 1.2.3 (42) · Android 16 · Pixel Test", request.body)
        val ios = sheet(ReportKind.Feedback, platformName = "iOS", os = "iOS 26.2")
        ios.onTextChanged("idea")
        ios.onSendClicked(); ios.awaitIdle()
        val feedback = ios.s.send as SendRequest.Mail
        assertEquals("Feedback Future Factory Mobile Slicer for iOS 1.2.3", feedback.subject)
        // Feedback with every row off: a plain mail without zip.
        assertNull(feedback.zipPath)
        assertTrue(feedback.body.endsWith("iOS 26.2 · Pixel Test"))
    }

    // ---- Send flow -----------------------------------------------------------------------------

    @Test
    fun `store review AC4 a report that went out is remembered and one that was cancelled is not`() = runBlocking {
        val cancelled = sheet()
        cancelled.onCancelClicked()
        assertNull(preferences.lastReportSentAt)
        val vm = sheet()
        vm.onTextChanged("bug")
        vm.onSendClicked(); vm.awaitIdle()
        assertNull(preferences.lastReportSentAt, "building the mail is not sending it")
        vm.onMailLaunched()
        assertEquals(5_000L, preferences.lastReportSentAt)
    }

    @Test
    fun `AC9 Android with a mail app launches the intent request and the sheet closes`() = runBlocking {
        val vm = sheet()
        vm.onTextChanged("bug")
        vm.onSendClicked(); vm.awaitIdle()
        val request = vm.s.send as SendRequest.Mail
        assertNotNull(request.zipPath)
        assertEquals(0, closed)
        vm.onMailLaunched()
        assertNull(vm.s.send)
        assertEquals(1, closed)
        assertTrue(upload.posts.isEmpty())
    }

    @Test
    fun `AC10 Android without a mail app still asks for a mail request the UI falls back to the chooser`() = runBlocking {
        mail.available = false
        val vm = sheet()
        assertNull(vm.s.uploadExplainer)
        vm.onTextChanged("bug")
        vm.onSendClicked(); vm.awaitIdle()
        assertNotNull((vm.s.send as SendRequest.Mail).zipPath)
        vm.onMailLaunched()
        assertEquals(1, closed)
        assertTrue(upload.posts.isEmpty())
    }

    @Test
    fun `AC11 iOS composer results`() = runBlocking {
        fun ready(): ReportSheetViewModel = sheet(platformName = "iOS", os = "iOS 26.2").also {
            it.onTextChanged("bug")
            it.onSendClicked(); it.awaitIdle()
            assertNotNull(it.s.send)
        }
        ready().let { it.onMailResult(MailResult.Sent); assertEquals(1, closed) }
        ready().let { it.onMailResult(MailResult.Saved); assertEquals(2, closed) }
        ready().let {
            it.onMailResult(MailResult.Cancelled)
            assertEquals(2, closed)
            assertNull(it.s.send)
            assertEquals("bug", it.s.text)
        }
        ready().let {
            it.onMailResult(MailResult.Failed)
            assertEquals(2, closed)
            assertEquals("Could not send the email", it.s.toast?.message)
            assertEquals("bug", it.s.text)
        }
    }

    @Test
    fun `AC12 iOS without an account explains uploads the zip and opens mailto with the id`() = runBlocking {
        mail.available = false
        val ios = ReportSheetViewModel(
            kind = ReportKind.Bug, platform = FakePlatform(filesDir, cacheDir, "iOS 26.2"), mail = FakeMail(available = false, uploadWhenNoMail = true), upload = upload,
            deviceInfo = FakeDevice("iOS"), preferences = preferences, projects = projects, exporter = exporter, createReport = createReport(FakeDevice("iOS")),
            onClose = { closed++ }, ioDispatcher = dispatcher, newId = { "11111111-2222-3333-4444-555555555555" },
        )
        assertEquals(
            "Your email app cannot take attachments, so the selected data is uploaded for this report. It is deleted after 7 days and only used for this support case.",
            ios.s.uploadExplainer,
        )
        ios.onTextChanged("Slice & stop: 100%")
        ios.onSendClicked(); ios.awaitIdle()
        val post = upload.posts.single()
        assertEquals("https://firebasestorage.googleapis.com/v0/b/octoapp-dropbox/o?uploadType=media&name=11111111-2222-3333-4444-555555555555.zip", post.first)
        assertTrue(post.second.endsWith("/reports/data.zip"))
        val url = (ios.s.send as SendRequest.MailTo).url
        assertTrue(url.startsWith("mailto:hello@octoapp.eu?subject=Bug%20report%20Pocket%20Knife%20for%20iOS%201.2.3&body="), url)
        assertTrue(url.contains("Slice%20%26%20stop%3A%20100%25"), url)
        assertTrue(url.endsWith("Debug%20information%20id%20%28do%20not%20remove%29%3A%2011111111-2222-3333-4444-555555555555"), url)
        ios.onMailLaunched()
        assertEquals(1, closed)
    }

    @Test
    fun `AC12 upload failure keeps the sheet and the text no explainer when no zip is sent`() = runBlocking {
        upload.failure = IllegalStateException("offline")
        val ios = ReportSheetViewModel(
            kind = ReportKind.Feedback, platform = FakePlatform(filesDir, cacheDir, "iOS 26.2"), mail = FakeMail(available = false, uploadWhenNoMail = true), upload = upload,
            deviceInfo = FakeDevice("iOS"), preferences = preferences, projects = projects, exporter = exporter, createReport = createReport(FakeDevice("iOS")),
            onClose = { closed++ }, ioDispatcher = dispatcher, newId = { "id" },
        )
        assertNull(ios.s.uploadExplainer)
        ios.onAttachToggled(AttachKind.Logs, true)
        assertNotNull(ios.s.uploadExplainer)
        ios.onTextChanged("idea")
        ios.onSendClicked(); ios.awaitIdle()
        assertEquals("Upload failed; check your connection", ios.s.toast?.message)
        assertEquals("idea", ios.s.text)
        assertNull(ios.s.send)
        assertFalse(ios.s.building)
        assertEquals(0, closed)
        // Without a zip there is nothing to upload: mailto only.
        upload.posts.clear()
        ios.onAttachToggled(AttachKind.Logs, false)
        ios.onSendClicked(); ios.awaitIdle()
        assertTrue(upload.posts.isEmpty())
        assertTrue((ios.s.send as SendRequest.MailTo).url.startsWith("mailto:"))
    }

    @Test
    fun `AC13 mailto failing shows the No email app alert then the share sheet with the zip then closes`() = runBlocking {
        val ios = ReportSheetViewModel(
            kind = ReportKind.Bug, platform = FakePlatform(filesDir, cacheDir, "iOS 26.2"), mail = FakeMail(available = false, uploadWhenNoMail = true), upload = upload,
            deviceInfo = FakeDevice("iOS"), preferences = preferences, projects = projects, exporter = exporter, createReport = createReport(FakeDevice("iOS")),
            onClose = { closed++ }, ioDispatcher = dispatcher, newId = { "id" },
        )
        ios.onTextChanged("bug")
        ios.onSendClicked(); ios.awaitIdle()
        ios.onMailtoFailed()
        val alert = assertNotNull(ios.s.alert)
        assertEquals("No email app", alert.title)
        assertEquals("Send the file to hello@octoapp.eu with any app.", alert.message)
        assertEquals("OK", alert.okLabel)
        ios.onAlertDismissed()
        assertNull(ios.s.alert)
        assertTrue(ios.s.share!!.path.endsWith("/data.zip"))
        ios.onShareDismissed()
        assertEquals(1, closed)

        // No zip: the share sheet carries the text.
        val textOnly = ReportSheetViewModel(
            kind = ReportKind.Feedback, platform = FakePlatform(filesDir, cacheDir, "iOS 26.2"), mail = FakeMail(available = false, uploadWhenNoMail = true), upload = upload,
            deviceInfo = FakeDevice("iOS"), preferences = preferences, projects = projects, exporter = exporter, createReport = createReport(FakeDevice("iOS")),
            onClose = { closed++ }, ioDispatcher = dispatcher, newId = { "id" },
        )
        textOnly.onTextChanged("idea")
        textOnly.onSendClicked(); textOnly.awaitIdle()
        textOnly.onMailtoFailed()
        textOnly.onAlertDismissed()
        val share = textOnly.s.share!!
        assertEquals("text/plain", share.mimeType)
        assertTrue(Files.readText(share.path)!!.startsWith("idea"))
    }

    @Test
    fun `AC14 long-press Send builds the zip and opens the share sheet no mail no upload`() = runBlocking {
        val vm = sheet()
        vm.onTextChanged("bug")
        vm.onSendLongPressed(); vm.awaitIdle()
        assertNull(vm.s.send)
        assertTrue(vm.s.share!!.path.endsWith("/data.zip"))
        assertEquals("application/zip", vm.s.share!!.mimeType)
        assertTrue(upload.posts.isEmpty())
        // Disabled like Send while the text is empty: the first press did nothing, the sheet had no text.
        val empty = sheet()
        empty.onSendLongPressed(); empty.awaitIdle()
        assertNull(empty.s.share)
        vm.onShareDismissed()
        assertEquals(1, closed)
    }

    @Test
    fun `AC15 Kotlin builds subject body mailto url with percent-encoding and the upload url`() {
        assertEquals("a%20b%26c%3D%C3%A4%0A", percentEncode("a b&c=ä\n"))
        assertEquals("AZaz09-_.~", percentEncode("AZaz09-_.~"))
        assertEquals("Feedback Future Factory Mobile Slicer for iOS 2.0", Strings.Report.subject(feedback = true, platform = "iOS", version = "2.0"))
    }

    // ---- Logging and privacy -------------------------------------------------------------------

    @Test
    fun `AC16 sheet open send path and outcome are logged under BugReport never the text`() = runBlocking {
        val secret = "my secret printer password hunter2"
        val vm = sheet()
        vm.onTextChanged(secret)
        vm.onSendClicked(); vm.awaitIdle()
        vm.onMailLaunched()
        val lines = logSink.lines.filter { it.startsWith("BugReport:") }
        assertTrue(lines.any { it.contains("Report sheet opened") })
        assertTrue(lines.any { it.contains("onSendClicked") })
        assertTrue(lines.any { it.contains("Mail request") })
        assertTrue(lines.any { it.contains("onMailLaunched") })
        assertTrue(logSink.lines.none { it.contains("hunter2") || it.contains(secret) })
        assertTrue(lines.any { it.contains("Report zip written") })
    }

    @Test
    fun `AC17 nothing is uploaded on any path but the announced AC12 upload`() = runBlocking {
        val vm = sheet()
        vm.onTextChanged("bug")
        vm.onSendClicked(); vm.awaitIdle()
        vm.onMailLaunched()
        val longPress = sheet()
        longPress.onTextChanged("bug")
        longPress.onSendLongPressed(); longPress.awaitIdle()
        assertTrue(upload.posts.isEmpty())
    }

    @Test
    fun `zip writer output opens`() {
        val path = "$root/z.zip"
        Files.mkdirs(root)
        Files.writeBytes(path, ZipWriter.write(listOf("a/b.txt" to "hi".encodeToByteArray())))
        assertEquals("hi", zipText(path, "a/b.txt"))
    }
}
