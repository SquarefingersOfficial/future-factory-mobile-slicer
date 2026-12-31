package de.crysxd.pocketknife.feature.print

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.feature.project.ToastState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** One test per acceptance criterion of the octoapp-print spec. */
@OptIn(ExperimentalCoroutinesApi::class)
class PrintSheetViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private val bridge = FakeOctoApp()
    private val exporter = FakeExporter()
    private val preferences = InMemoryPreferences()
    private var ids = 0
    private var sliceAgain = 0
    private val models = mapOf("Bambu Lab P2S" to "N7")

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(loadingDelayMs: Long = 300) = PrintSheetViewModel(
        bridge = bridge,
        preferences = preferences,
        ioDispatcher = dispatcher,
        shareDir = "$dir/share",
        exporter = exporter,
        modelIdOf = { models[it] },
        newId = { "send-${ids++}" },
        loadingDelayMs = loadingDelayMs,
        printingToastDelayMs = 0,
    )

    private fun PrintSheetViewModel.opened(printer: PkPrinter = voronPrinter()): PrintSheetViewModel {
        open(job(dir, printer)) { sliceAgain++ }
        return this
    }

    private val PrintSheetViewModel.s get() = state.value
    private val PrintSheetViewModel.printers get() = assertIs<PrintSheetContent.Printers>(s.content)
    private fun PrintSheetViewModel.row(id: String) = printers.rows.first { it.id == id }

    /** Opens, picks [id] (dimmed rows through the dialog) and returns the view model. */
    private fun PrintSheetViewModel.picked(id: String): PrintSheetViewModel {
        onPrinterClicked(id)
        if (s.mismatch != null) onMismatchConfirmed()
        return this
    }

    private fun result(kind: String, id: String, printer: String = "voron350", message: String? = null) =
        "pocketknife://print-result?v=1&id=$id&result=$kind&printer=$printer" + (message?.let { "&message=$it" } ?: "")

    private val ToastState?.text get() = this?.message

    @Test
    fun `AC1 sheet opens with file name and subtitle`() {
        val vm = viewModel().opened()
        assertTrue(vm.s.visible)
        assertEquals("Benchy test plate.gcode", vm.s.title)
        assertEquals("1h 42m · 18.4 g · Voron 2.4 350", vm.s.subtitle)
        val bambu = viewModel().opened(p2sPrinter())
        assertEquals("Benchy test plate.gcode.3mf", bambu.s.title)
    }

    @Test
    fun `AC2 progress row only when the read is slow`() {
        val fast = viewModel(loadingDelayMs = 300)
        var seenWhileReading = PrintSheetState()
        bridge.onRead = { seenWhileReading = fast.s }
        fast.opened()
        assertFalse(seenWhileReading.visible)
        assertFalse(fast.s.loading)
        // A read that is still running after the delay shows the sheet with the progress row.
        val slow = viewModel(loadingDelayMs = 0)
        bridge.onRead = { seenWhileReading = slow.s }
        slow.opened()
        assertTrue(seenWhileReading.visible && seenWhileReading.loading)
        assertIs<PrintSheetContent.Loading>(seenWhileReading.content)
        assertFalse(slow.s.loading)
    }

    @Test
    fun `AC3 printers list with rows and the three actions`() {
        val vm = viewModel().opened()
        val content = vm.printers
        assertEquals("Printers in OctoApp", content.header)
        assertEquals(12, content.rows.size)
        assertEquals("Moonraker · Klipper · 355 × 355 × 340 mm", vm.row("voron350").detail)
        assertEquals("Larger print volume", vm.row("ratrig500").tag)
        assertEquals("Upload and print", content.uploadAndPrintLabel)
        assertEquals("Upload only", content.uploadOnlyLabel)
        assertEquals("Share G-code", vm.s.shareLabel)
    }

    @Test
    fun `AC4 no printers in OctoApp`() {
        bridge.raw = RawOctoApp(true, true, fixture("printers-empty.json"))
        val content = assertIs<PrintSheetContent.NoPrinters>(viewModel().opened().s.content)
        assertEquals("No printers in OctoApp yet", content.title)
        assertEquals("Add your printer in OctoApp, then come back here to print this plate.", content.message)
        assertEquals("Open OctoApp", content.openLabel)
        val vm = viewModel().opened()
        vm.onOpenOctoAppClicked()
        assertEquals(LaunchTarget.OpenOctoApp, vm.s.launch)
        vm.onLaunched()
        assertNull(vm.s.launch)
    }

    @Test
    fun `AC5 old OctoApp asks for an update`() {
        bridge.raw = RawOctoApp(installed = true, supported = false, document = null)
        val vm = viewModel().opened()
        val content = assertIs<PrintSheetContent.UpdateNeeded>(vm.s.content)
        assertEquals("Update OctoApp to print from Future Factory Mobile Slicer", content.title)
        assertEquals("Version ${OctoAppReading.MIN_VERSION} or newer is needed", content.message)
        vm.onUpdateOctoAppClicked()
        assertEquals(LaunchTarget.Store("https://store.example/octoapp"), vm.s.launch)
        // An unknown document version and a failed read count as "update needed" too (contract section 7).
        bridge.raw = RawOctoApp(true, true, fixture("printers-v2-unknown.json"))
        assertIs<PrintSheetContent.UpdateNeeded>(viewModel().opened().s.content)
        bridge.raw = RawOctoApp(true, true, null)
        assertIs<PrintSheetContent.UpdateNeeded>(viewModel().opened().s.content)
    }

    @Test
    fun `AC6 promo when OctoApp is missing`() {
        bridge.raw = RawOctoApp(installed = false, supported = false, document = null)
        val vm = viewModel().opened()
        val content = assertIs<PrintSheetContent.NotInstalled>(vm.s.content)
        assertEquals("Print straight from your phone", content.promo?.title)
        assertEquals("Get OctoApp", content.promo?.buttonLabel)
        assertNull(content.reopenLabel)
        vm.onGetOctoAppClicked()
        assertIs<LaunchTarget.Store>(vm.s.launch)
        assertTrue(vm.s.shareEnabled)
    }

    @Test
    fun `AC7 dismissed promo stays away and the quiet link brings it back for one sheet`() {
        bridge.raw = RawOctoApp(installed = false, supported = false, document = null)
        val vm = viewModel().opened()
        vm.onPromoDismissed()
        assertTrue(preferences.octoAppPromoDismissed)
        var content = assertIs<PrintSheetContent.NotInstalled>(vm.s.content)
        assertNull(content.promo)
        assertEquals("Print with OctoApp", content.reopenLabel)
        vm.onPromoReopened()
        content = assertIs<PrintSheetContent.NotInstalled>(vm.s.content)
        assertNotNull(content.promo)
        // A new sheet: still dismissed.
        val next = viewModel().opened()
        assertNull(assertIs<PrintSheetContent.NotInstalled>(next.s.content).promo)
    }

    @Test
    fun `AC8 rows carry the match tags and dimming`() {
        val vm = viewModel().opened()
        assertFalse(vm.row("voron350").dimmed)
        assertNull(vm.row("voron350").tag)
        assertEquals("Larger print volume", vm.row("ratrig500").tag)
        assertEquals(TagKind.Neutral, vm.row("ratrig500").tagKind)
        assertTrue(vm.row("mk4").dimmed)
        assertEquals("Sliced for Klipper", vm.row("mk4").tag)
        assertEquals(TagKind.Warning, vm.row("mk4").tagKind)
        assertEquals("Different print volume", vm.row("voron02").tag)
        assertEquals("Needs a Bambu Lab printer profile", vm.row("p2s").tag)
    }

    @Test
    fun `AC9 remembered printer is preselected`() {
        preferences.octoAppPrinterMemory = """{"pk-voron":"ratrig500"}"""
        val vm = viewModel().opened()
        assertTrue(vm.row("ratrig500").selected)
        assertEquals("Last used for Voron 2.4 350", vm.row("ratrig500").tag)
        assertEquals(TagKind.Accent, vm.row("ratrig500").tagKind)
        assertFalse(vm.row("voron350").selected)
    }

    @Test
    fun `AC9 the only exact match is preselected and a deleted memory is dropped`() {
        val vm = viewModel().opened(p2sPrinter().copy(id = "pk-p2s"))
        assertTrue(vm.row("p2s").selected)
        preferences.octoAppPrinterMemory = """{"pk-voron":"gone"}"""
        val voron = viewModel().opened()
        assertTrue(voron.printers.rows.none { it.selected })
        assertNull(preferences.octoAppPrinterMemory)
    }

    @Test
    fun `AC10 nothing selected disables both actions`() {
        val vm = viewModel().opened()
        assertFalse(vm.printers.actionsEnabled)
        vm.onUploadOnlyClicked()
        vm.onUploadAndPrintClicked()
        assertNull(vm.s.handoff)
        vm.onPrinterClicked("voron350")
        assertTrue(vm.printers.actionsEnabled)
    }

    @Test
    fun `AC11 dimmed rows ask first and blocked rows cannot be used`() {
        val vm = viewModel().opened()
        vm.onPrinterClicked("voron350")
        vm.onPrinterClicked("mk4")
        assertEquals("Sliced for Klipper; print on Prusa MK4 anyway?", vm.s.mismatch?.message)
        assertEquals("Use this printer", vm.s.mismatch?.confirmLabel)
        assertTrue(vm.row("voron350").selected)
        vm.onMismatchCancelled()
        assertNull(vm.s.mismatch)
        assertTrue(vm.row("voron350").selected)
        vm.onPrinterClicked("mk4")
        vm.onMismatchConfirmed()
        assertTrue(vm.row("mk4").selected)
        vm.onPrinterClicked("p2s")
        assertNull(vm.s.mismatch)
        assertFalse(vm.row("p2s").selected)
    }

    @Test
    fun `AC12 upload and print sends at once with action print`() {
        val vm = viewModel().opened().picked("voron350")
        vm.onUploadAndPrintClicked()
        val handoff = assertNotNull(vm.s.handoff)
        assertEquals("print", handoff.action)
        assertEquals("voron350", handoff.printerId)
        assertNull(vm.s.mismatch)
    }

    // Handoff contract section 4 `thumb` (gcode-thumbnails.md AC8): the plate picture goes next to the file and the link names it
    @Test
    fun `plate picture is sent along as thumb`() {
        val picture = "$dir/plate.png"
        Files.writeBytes(picture, byteArrayOf(-119, 80, 78, 71))
        val vm = viewModel()
        vm.open(job(dir).copy(platePicturePath = picture)) { sliceAgain++ }
        vm.picked("voron350").onUploadOnlyClicked()
        val handoff = assertNotNull(vm.s.handoff)
        assertEquals("${bridge.dir}/send-0/thumbnail.png", handoff.thumbnailPath)
        assertTrue(Files.exists("${bridge.dir}/send-0/thumbnail.png"))
        assertTrue(handoff.url.contains("&thumb=thumbnail.png&"), handoff.url)
    }

    @Test
    fun `no plate picture sends no thumb`() {
        val vm = viewModel().opened().picked("voron350")
        vm.onUploadOnlyClicked()
        val handoff = assertNotNull(vm.s.handoff)
        assertNull(handoff.thumbnailPath)
        assertFalse(handoff.url.contains("thumb="), handoff.url)
    }

    @Test
    fun `AC13 upload only sends at once with action upload`() {
        val vm = viewModel().opened().picked("voron350")
        vm.onUploadOnlyClicked()
        assertEquals("upload", vm.s.handoff?.action)
    }

    @Test
    fun `AC14 plain gcode is copied and the sheet closes`() {
        val vm = viewModel().opened().picked("voron350")
        vm.onUploadAndPrintClicked()
        val handoff = assertNotNull(vm.s.handoff)
        assertFalse(vm.s.visible)
        assertEquals("Benchy test plate.gcode", handoff.fileName)
        assertEquals("text/x-gcode", handoff.mimeType)
        assertEquals("${bridge.dir}/send-0/Benchy test plate.gcode", handoff.filePath)
        assertEquals("G1 X1\n", Files.readText(handoff.filePath))
        assertEquals(6120L, handoff.timeSeconds)
        assertEquals(18.4, handoff.grams)
        assertTrue(handoff.url.startsWith("octoapp-print://print?v=1&id=send-0&printer=voron350&action=print&name=Benchy%20test%20plate.gcode"))
        vm.onHandoffStarted(handoff.id)
        assertNull(vm.s.handoff)
        assertTrue(exporter.requests.isEmpty())
    }

    @Test
    fun `AC14 a Bambu printer sends the sliced 3mf with the vendor model id`() {
        val vm = viewModel().opened(p2sPrinter()).picked("p2s")
        vm.onUploadOnlyClicked()
        val handoff = assertNotNull(vm.s.handoff)
        assertEquals("Benchy test plate.gcode.3mf", handoff.fileName)
        assertEquals("model/3mf", handoff.mimeType)
        assertEquals("3mf", Files.readText(handoff.filePath))
        val request = exporter.requests.single()
        assertEquals("N7", request.printerModelId)
        assertEquals(6120, request.predictionSeconds)
        assertEquals(18.4, request.weightGrams)
        assertEquals(6000.0, request.filamentMillimetres)
        assertEquals("$dir/slice.gcode", request.gcodePath)
    }

    @Test
    fun `AC14 a failed 3mf export keeps the sheet open with a toast`() {
        exporter.fail = true
        val vm = viewModel().opened(p2sPrinter()).picked("p2s")
        vm.onUploadAndPrintClicked()
        assertNull(vm.s.handoff)
        assertTrue(vm.s.visible)
        assertEquals("Could not prepare the file", vm.s.toast.text)
        assertTrue(vm.printers.actionsEnabled)
        assertTrue(Files.list(bridge.dir).isEmpty())
    }

    @Test
    fun `AC15 a second tap while a send is in flight does nothing`() {
        val vm = viewModel().opened().picked("voron350")
        vm.onUploadAndPrintClicked()
        val first = assertNotNull(vm.s.handoff)
        vm.onUploadOnlyClicked()
        vm.onUploadAndPrintClicked()
        assertEquals(first, vm.s.handoff)
        assertEquals(1, Files.list(bridge.dir).size)
    }

    @Test
    fun `AC16 results become toasts`() {
        val expected = listOf(
            Triple("printing", "Printing on Voron 2.4 350", null),
            Triple("uploaded", "Uploaded to Voron 2.4 350", null),
            Triple("offline", "Voron 2.4 350 is offline", null),
            Triple("busy", "Voron 2.4 350 is busy", null),
            Triple("failed", "Upload failed", "Open OctoApp"),
        )
        for ((kind, message, action) in expected) {
            val vm = viewModel().opened().picked("voron350")
            vm.onUploadAndPrintClicked()
            val handoff = vm.s.handoff!!
            vm.onHandoffStarted(handoff.id)
            vm.onOctoAppResult(result(kind, handoff.handoffId))
            assertEquals(message, vm.s.toast?.message, kind)
            assertEquals(action, vm.s.toast?.actionLabel, kind)
            assertFalse(Files.exists("${bridge.dir}/${handoff.handoffId}"), "$kind: file removed")
        }
    }

    @Test
    fun `AC16 cancelled and unknown ids and a missing result show nothing`() {
        val vm = viewModel().opened().picked("voron350")
        vm.onUploadOnlyClicked()
        val handoff = vm.s.handoff!!
        vm.onHandoffStarted(handoff.id)
        vm.onOctoAppResult(result("uploaded", "someone-else"))
        assertNull(vm.s.toast)
        vm.onOctoAppResult(result("cancelled", handoff.handoffId))
        assertNull(vm.s.toast)
        // Android RESULT_CANCELED without extras.
        val next = viewModel().opened().picked("voron350")
        next.onUploadOnlyClicked()
        next.onOctoAppCancelled()
        assertNull(next.s.toast)
        assertFalse(Files.exists("${bridge.dir}/send-1"))
    }

    @Test
    fun `a result for an id this app did not send deletes nothing`() {
        val vm = viewModel().opened().picked("voron350")
        vm.onUploadOnlyClicked()
        val handoff = vm.s.handoff!!
        vm.onHandoffStarted(handoff.id)
        Files.mkdirs("${bridge.dir}/other")
        Files.writeText("${bridge.dir}/other/keep.txt", "x")
        vm.onOctoAppResult(result("failed", "other"))
        assertTrue(Files.exists("${bridge.dir}/other/keep.txt"))
        assertTrue(Files.exists("${bridge.dir}/${handoff.handoffId}"))
        assertNull(vm.s.toast)
    }

    @Test
    fun `AC16 the printing toast waits for the user to come back`() {
        val vm = viewModel().opened().picked("voron350")
        vm.onUploadAndPrintClicked()
        val handoff = vm.s.handoff!!
        vm.onHandoffStarted(handoff.id)
        vm.onAppBackgrounded()
        vm.onOctoAppResult(result("printing", handoff.handoffId))
        assertNull(vm.s.toast)
        vm.onAppForegrounded()
        assertEquals("Printing on Voron 2.4 350", vm.s.toast?.message)
        vm.onToastExpired()
        assertNull(vm.s.toast)
    }

    @Test
    fun `AC16 iOS reads the stored printing result when the app is foregrounded`() {
        val vm = viewModel().opened().picked("voron350")
        vm.onUploadAndPrintClicked()
        val handoff = vm.s.handoff!!
        vm.onHandoffStarted(handoff.id)
        vm.onAppBackgrounded()
        bridge.stored = """{"v":1,"id":"${handoff.handoffId}","result":"printing","printer":"voron350"}"""
        vm.onAppForegrounded()
        assertEquals("Printing on Voron 2.4 350", vm.s.toast?.message)
        assertNull(bridge.stored)
    }

    @Test
    fun `AC16 the failed toast action opens OctoApp`() {
        val vm = viewModel().opened().picked("voron350")
        vm.onUploadOnlyClicked()
        val handoff = vm.s.handoff!!
        vm.onOctoAppResult(result("failed", handoff.handoffId, message = "Connection%20dropped"))
        vm.onToastActionClicked()
        assertEquals(LaunchTarget.OpenOctoApp, vm.s.launch)
        assertNull(vm.s.toast)
    }

    @Test
    fun `AC16 OctoApp gone before the send shows the not installed toast`() {
        val vm = viewModel().opened().picked("voron350")
        vm.onUploadOnlyClicked()
        val handoff = vm.s.handoff!!
        bridge.raw = RawOctoApp(installed = false, supported = false, document = null)
        vm.onHandoffFailed(handoff.id, "not found")
        assertEquals("OctoApp is not installed", vm.s.toast?.message)
        assertNull(vm.s.handoff)
        assertFalse(Files.exists("${bridge.dir}/${handoff.handoffId}"))
    }

    @Test
    fun `AC17 printing and uploaded remember the printer and other results do not`() {
        for ((kind, remembered) in listOf("printing" to true, "uploaded" to true, "busy" to false, "failed" to false, "offline" to false)) {
            preferences.octoAppPrinterMemory = null
            val vm = viewModel().opened().picked("ratrig500")
            vm.onUploadOnlyClicked()
            vm.onOctoAppResult(result(kind, vm.s.handoff!!.handoffId, printer = "ratrig500"))
            assertEquals(if (remembered) """{"pk-voron":"ratrig500"}""" else null, preferences.octoAppPrinterMemory, kind)
        }
    }

    @Test
    fun `AC18 share closes the sheet and opens the share sheet`() {
        val vm = viewModel().opened()
        vm.onShareClicked()
        assertFalse(vm.s.visible)
        val share = assertNotNull(vm.s.share)
        assertEquals("Benchy test plate.gcode", share.fileName)
        assertEquals("text/x-gcode", share.mimeType)
        assertTrue(Files.exists(share.path))
        vm.onShareDismissed()
        assertNull(vm.s.share)
    }

    @Test
    fun `AC18 share is available in every OctoApp state`() {
        for (raw in listOf(
            RawOctoApp(false, false, null),
            RawOctoApp(true, false, null),
            RawOctoApp(true, true, fixture("printers-empty.json")),
        )) {
            bridge.raw = raw
            val vm = viewModel().opened()
            assertTrue(vm.s.shareEnabled)
            vm.onShareClicked()
            assertNotNull(vm.s.share)
        }
    }

    @Test
    fun `AC19 a result that turns stale disables everything and offers Slice again`() {
        val vm = viewModel().opened().picked("voron350")
        vm.onResultStale()
        assertEquals("Settings changed after slicing; slice again to print this plate.", vm.s.stale?.message)
        assertEquals("Slice again", vm.s.stale?.actionLabel)
        assertFalse(vm.printers.actionsEnabled)
        assertFalse(vm.s.shareEnabled)
        vm.onUploadOnlyClicked()
        vm.onShareClicked()
        vm.onPrinterClicked("ratrig500")
        assertNull(vm.s.handoff)
        assertNull(vm.s.share)
        assertFalse(vm.row("ratrig500").selected)
        vm.onSliceAgainClicked()
        assertFalse(vm.s.visible)
        assertEquals(1, sliceAgain)
    }

    @Test
    fun `AC20 closing sends nothing and remembers nothing`() {
        val vm = viewModel().opened().picked("ratrig500")
        vm.onDismissed()
        assertFalse(vm.s.visible)
        assertNull(vm.s.handoff)
        assertNull(preferences.octoAppPrinterMemory)
        // The mismatch dialog is part of the sheet: dismissing clears it.
        val next = viewModel().opened()
        next.onPrinterClicked("mk4")
        next.onDismissed()
        assertNull(next.s.mismatch)
    }

    @Test
    fun `sent files of an earlier run are cleaned at app start`() {
        viewModel()
        assertEquals(1, bridge.cleanups)
    }
}
