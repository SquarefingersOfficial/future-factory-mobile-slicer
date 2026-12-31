package de.crysxd.pocketknife.feature.print

import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.ViewModel
import de.crysxd.pocketknife.core.formatGrams
import de.crysxd.pocketknife.core.formatPrintTime
import de.crysxd.pocketknife.engine.Plate
import de.crysxd.pocketknife.feature.editor.ShareState
import de.crysxd.pocketknife.feature.project.GcodeThreeMfExporter
import de.crysxd.pocketknife.feature.project.GcodeThreeMfRequest
import de.crysxd.pocketknife.feature.project.ToastState
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlin.math.roundToLong
import kotlin.time.Duration.Companion.seconds

/** What the editor hands over when Print is tapped on a current slice result. */
data class PrintJob(
    /** The slice's G-code in the editor cache. */
    val gcodePath: String,
    /** File name without extension ("Benchy test plate"), already sanitized. */
    val fileBaseName: String,
    val timeSeconds: Long,
    val grams: Double,
    val filamentMillimetres: Double,
    val printer: PkPrinter,
    /** The slice's inputs, needed for the Bambu `.gcode.3mf` (null for others). */
    val plate: Plate? = null,
    val configPath: String? = null,
    val overrides: Map<String, String> = emptyMap(),
    /** The project thumbnail (PNG) when one exists. */
    val thumbnailPath: String? = null,
    /** Picture of the plate's models only (PNG, transparent; gcode-thumbnails.md AC8), sent to OctoApp as `thumb`; null = none. */
    val platePicturePath: String? = null,
)

/** What the editor needs of the Print sheet. */
interface PrintEntry {
    /** Opens the sheet for [job]; [onSliceAgain] runs when the user taps Slice again on a stale result (AC19). */
    fun open(job: PrintJob, onSliceAgain: () -> Unit)

    /** The slice result no longer matches the settings (AC19). */
    fun onResultStale()

    /** The editor is leaving: the sheet closes. */
    fun onEditorClosed()
}

/**
 * The Print sheet and the hand-off to OctoApp. A process singleton owned by
 * AppGraph like the profile import: the hosts render [state] above the editor.
 */
class PrintSheetViewModel(
    private val bridge: OctoAppBridge,
    private val preferences: Preferences,
    private val ioDispatcher: CoroutineDispatcher,
    /** Where the G-code copy for the system share sheet goes (`<cache>/editor/share`, covered by the FileProvider paths). */
    private val shareDir: String,
    /** Bambu `.gcode.3mf` export (`pk_export_gcode_3mf`). */
    private val exporter: GcodeThreeMfExporter?,
    /** Vendor `model_id` of a library printer model by its `printer_model` ("Bambu Lab P2S" -> "N7"). */
    private val modelIdOf: (printerModel: String) -> String?,
    private val newId: () -> String = { randomUuid() },
    /** AC2: the progress row shows when the read takes longer than this. */
    private val loadingDelayMs: Long = 300,
    /** A `printing` result stays in OctoApp's way: the toast waits this long, and for the user's return when PocketKnife went to the background meanwhile. */
    private val printingToastDelayMs: Long = 1500,
) : ViewModel(), PrintEntry {

    private class Pending(val printerId: String, val printerName: String, val pocketKnifePrinterId: String?)

    private data class Internal(
        val job: PrintJob? = null,
        val visible: Boolean = false,
        val loading: Boolean = false,
        val availability: OctoAppAvailability? = null,
        val rows: List<Pair<OctoAppPrinter, RowMatch>> = emptyList(),
        val remembered: String? = null,
        val selectedId: String? = null,
        val mismatchId: String? = null,
        val promoReopened: Boolean = false,
        val stale: Boolean = false,
        val sending: Boolean = false,
        val share: ShareState? = null,
        val handoff: HandoffRequest? = null,
        val launch: LaunchTarget? = null,
        val toast: ToastState? = null,
    )

    private val mutableState = MutableStateFlow(PrintSheetState())
    val state: StateFlow<PrintSheetState> = mutableState

    private var internal = Internal()
    private var onSliceAgain: () -> Unit = {}
    private var readJob: Job? = null
    private var toastCounter = 0
    private var handoffCounter = 0L
    private val pending = mutableMapOf<String, Pending>()
    private var foreground = true
    private var queuedToast: Pair<String, String?>? = null
    private var toastJob: Job? = null

    init {
        scope.launch { withContext(ioDispatcher) { runCatching { bridge.cleanupHandoffDir() } } }
    }

    // ---- Opening ---------------------------------------------------------------------------------

    override fun open(job: PrintJob, onSliceAgain: () -> Unit) {
        Napier.i(tag = TAG, message = "Print sheet opened (printer ${job.printer.id}, ${job.timeSeconds}s, ${formatGrams(job.grams)}, bambu=${job.printer.isBambu})")
        this.onSliceAgain = onSliceAgain
        readJob?.cancel()
        update { Internal(job = job, toast = it.toast, loading = false, visible = false, remembered = remembered(job.printer.id)) }
        val loadingJob = scope.launch {
            delay(loadingDelayMs)
            // AC2: still reading after the delay: show the sheet with a progress row.
            update { if (it.availability == null && it.job === job) it.copy(visible = true, loading = true) else it }
        }
        readJob = scope.launch {
            val raw = withContext(ioDispatcher) {
                runCatching { bridge.read() }.getOrElse {
                    Napier.w(tag = TAG, message = "Reading OctoApp printers failed", throwable = it)
                    RawOctoApp(installed = true, supported = false, document = null)
                }
            }
            loadingJob.cancel()
            if (internal.job !== job) return@launch
            val availability = OctoAppReading.interpret(raw)
            val rows = (availability as? OctoAppAvailability.Ready)?.printers.orEmpty().map { it to PrinterMatcher.match(job.printer, it) }
            Napier.i(tag = TAG, message = "OctoApp read: ${availability::class.simpleName}, ${rows.size} printers")
            val remembered = internal.remembered?.takeIf { id -> rows.any { it.first.id == id } }
            if (remembered == null && internal.remembered != null) forgetMemory(job.printer.id)
            update {
                it.copy(
                    visible = true,
                    loading = false,
                    availability = availability,
                    rows = rows,
                    remembered = remembered,
                    selectedId = PrinterMatcher.preselect(rows, remembered),
                )
            }
        }
    }

    override fun onResultStale() {
        Napier.i(tag = TAG, message = "onResultStale")
        if (!internal.visible) return
        update { it.copy(stale = true, mismatchId = null) }
    }

    override fun onEditorClosed() {
        Napier.i(tag = TAG, message = "onEditorClosed")
        if (internal.visible) update { it.copy(visible = false, mismatchId = null) }
    }

    // ---- Intents ---------------------------------------------------------------------------------

    /** AC20: close, swipe down, scrim, back. Nothing is sent and the selection is not remembered. */
    fun onDismissed() {
        Napier.i(tag = TAG, message = "onDismissed")
        readJob?.cancel()
        update { it.copy(visible = false, mismatchId = null) }
    }

    fun onPrinterClicked(id: String) {
        Napier.i(tag = TAG, message = "onPrinterClicked(id=$id)")
        val current = internal
        if (current.stale || !current.visible) return
        val (printer, match) = current.rows.firstOrNull { it.first.id == id } ?: return
        when (match.match) {
            Match.Blocked -> Unit
            Match.Mismatch -> update { it.copy(mismatchId = printer.id) }
            else -> update { it.copy(selectedId = printer.id) }
        }
    }

    fun onMismatchConfirmed() {
        Napier.i(tag = TAG, message = "onMismatchConfirmed")
        val id = internal.mismatchId ?: return
        update { it.copy(selectedId = id, mismatchId = null) }
    }

    fun onMismatchCancelled() {
        Napier.i(tag = TAG, message = "onMismatchCancelled")
        update { it.copy(mismatchId = null) }
    }

    fun onUploadAndPrintClicked() {
        Napier.i(tag = TAG, message = "onUploadAndPrintClicked")
        send(action = "print")
    }

    fun onUploadOnlyClicked() {
        Napier.i(tag = TAG, message = "onUploadOnlyClicked")
        send(action = "upload")
    }

    /** AC18: closes the sheet and opens the system share sheet with the `.gcode`. */
    fun onShareClicked() {
        Napier.i(tag = TAG, message = "onShareClicked")
        val job = internal.job ?: return
        if (internal.stale || !internal.visible) return
        update { it.copy(visible = false, mismatchId = null) }
        scope.launch {
            val copied = withContext(ioDispatcher) {
                runCatching {
                    Files.mkdirs(shareDir)
                    Files.list(shareDir).forEach(Files::delete)
                    val path = "$shareDir/${job.fileBaseName}.gcode"
                    Files.copy(from = job.gcodePath, to = path)
                    path
                }
            }
            copied.fold(
                onSuccess = { path ->
                    Napier.i(tag = TAG, message = "G-code copied for the share sheet")
                    update { it.copy(share = ShareState(path = path, fileName = "${job.fileBaseName}.gcode", mimeType = "text/x-gcode")) }
                },
                onFailure = {
                    Napier.w(tag = TAG, message = "Copying G-code for the share sheet failed", throwable = it)
                    showToast(message = Strings.SHARE_FAILED_TITLE, actionLabel = null)
                },
            )
        }
    }

    fun onShareDismissed() {
        Napier.i(tag = TAG, message = "onShareDismissed")
        update { it.copy(share = null) }
    }

    fun onOpenOctoAppClicked() {
        Napier.i(tag = TAG, message = "onOpenOctoAppClicked")
        update { it.copy(launch = LaunchTarget.OpenOctoApp) }
    }

    fun onUpdateOctoAppClicked() {
        Napier.i(tag = TAG, message = "onUpdateOctoAppClicked")
        update { it.copy(launch = LaunchTarget.Store(bridge.storeUrl)) }
    }

    fun onGetOctoAppClicked() {
        Napier.i(tag = TAG, message = "onGetOctoAppClicked")
        update { it.copy(launch = LaunchTarget.Store(bridge.storeUrl)) }
    }

    fun onLaunched() {
        Napier.i(tag = TAG, message = "onLaunched")
        update { it.copy(launch = null) }
    }

    /** AC7. */
    fun onPromoDismissed() {
        Napier.i(tag = TAG, message = "onPromoDismissed")
        preferences.octoAppPromoDismissed = true
        update { it.copy(promoReopened = false) }
    }

    /** The quiet link: the promo is back for this sheet only. */
    fun onPromoReopened() {
        Napier.i(tag = TAG, message = "onPromoReopened")
        update { it.copy(promoReopened = true) }
    }

    /** AC19: closes the sheet and slices again. */
    fun onSliceAgainClicked() {
        Napier.i(tag = TAG, message = "onSliceAgainClicked")
        if (!internal.stale) return
        update { it.copy(visible = false, mismatchId = null) }
        onSliceAgain()
    }

    // ---- Hand-off --------------------------------------------------------------------------------

    private fun send(action: String) {
        val current = internal
        val job = current.job ?: return
        val selected = current.selectedId ?: return
        if (current.stale || current.sending || !current.visible) return
        val octo = current.rows.firstOrNull { it.first.id == selected }?.first ?: return
        Napier.i(tag = TAG, message = "Handoff to OctoApp: $action to printer ${octo.id}")
        update { it.copy(sending = true) }
        scope.launch {
            val handoffId = newId()
            val fileName = fileNameOf(job)
            val dir = "${bridge.handoffDir()}/$handoffId"
            val prepared = withContext(ioDispatcher) { runCatching { prepareFile(job = job, dir = dir, fileName = fileName) } }
            prepared.fold(
                onSuccess = { path ->
                    Napier.i(tag = TAG, message = "Handoff $handoffId prepared ($fileName), handing over to the platform")
                    lastHandoffId = handoffId
                    pending[handoffId] = Pending(printerId = octo.id, printerName = octo.name, pocketKnifePrinterId = job.printer.id)
                    // Optional picture for OctoApp's sheet (handoff contract section 4, `thumb`); a failed copy just sends none.
                    val thumbnail = withContext(ioDispatcher) {
                        job.platePicturePath?.takeIf { Files.exists(it) }?.let { source ->
                            runCatching { "$dir/${HandoffLinks.THUMBNAIL_NAME}".also { Files.copy(from = source, to = it) } }.getOrNull()
                        }
                    }
                    val request = HandoffRequest(
                        id = ++handoffCounter,
                        handoffId = handoffId,
                        filePath = path,
                        fileName = fileName,
                        mimeType = HandoffLinks.mimeTypeOf(fileName),
                        printerId = octo.id,
                        action = action,
                        timeSeconds = job.timeSeconds,
                        grams = job.grams,
                        thumbnailPath = thumbnail,
                        url = HandoffLinks.printUrl(
                            handoffId = handoffId,
                            printerId = octo.id,
                            action = action,
                            fileName = fileName,
                            timeSeconds = job.timeSeconds,
                            grams = job.grams,
                            thumbnail = thumbnail != null,
                        ),
                    )
                    // AC14: the sheet closes, the platform sender takes over.
                    update { it.copy(handoff = request, visible = false, mismatchId = null) }
                },
                onFailure = {
                    Napier.w(tag = TAG, message = "Preparing handoff $handoffId failed", throwable = it)
                    withContext(ioDispatcher) { Files.deleteRecursively(dir) }
                    update { it.copy(sending = false) }
                    showToast(message = Strings.Print.PREPARE_FAILED, actionLabel = null)
                },
            )
        }
    }

    private fun fileNameOf(job: PrintJob) = job.fileBaseName + if (job.printer.isBambu) ".gcode.3mf" else ".gcode"

    /** Blocking. Streams the G-code (or the exported 3MF) into `<handoff dir>/<id>/<name>`. */
    private fun prepareFile(job: PrintJob, dir: String, fileName: String): String {
        Files.mkdirs(dir)
        val path = "$dir/$fileName"
        if (job.printer.isBambu) {
            val modelId = modelIdOf(job.printer.printerModel)?.takeIf { it.isNotEmpty() } ?: error("No vendor model id for ${job.printer.printerModel}")
            val plate = job.plate ?: error("No plate for the 3MF export")
            val export = exporter ?: error("No 3MF exporter")
            export.export(
                request = GcodeThreeMfRequest(
                    plate = plate,
                    configPath = job.configPath,
                    overrides = job.overrides,
                    gcodePath = job.gcodePath,
                    thumbnailPath = job.thumbnailPath?.takeIf { Files.exists(it) },
                    printerModelId = modelId,
                    predictionSeconds = job.timeSeconds.toInt(),
                    weightGrams = job.grams,
                    filamentMillimetres = job.filamentMillimetres,
                ),
                outPath = path,
            )
        } else {
            Files.copy(from = job.gcodePath, to = path)
        }
        return path
    }

    /** The platform sender started OctoApp (the result follows). */
    fun onHandoffStarted(id: Long) {
        Napier.i(tag = TAG, message = "onHandoffStarted(id=$id)")
        if (internal.handoff?.id != id) return
        update { it.copy(handoff = null, sending = false) }
    }

    /** The platform could not start OctoApp (not installed, no activity, URL refused). */
    fun onHandoffFailed(id: Long, message: String) {
        Napier.w(tag = TAG, message = "onHandoffFailed(id=$id): $message")
        val request = internal.handoff?.takeIf { it.id == id } ?: return
        pending.remove(request.handoffId)
        update { it.copy(handoff = null, sending = false) }
        scope.launch {
            val installed = withContext(ioDispatcher) {
                Files.deleteRecursively("${bridge.handoffDir()}/${request.handoffId}")
                runCatching { bridge.read().installed }.getOrDefault(false)
            }
            showToast(message = if (installed) Strings.Print.HANDOFF_FAILED else Strings.Print.NOT_INSTALLED, actionLabel = null)
        }
    }

    /**
     * The result of OctoApp: the iOS return URL, the stored `pocketknife.result.v1` JSON or (Android) the same fields as a return URL
     * ([HandoffLinks.parseResult]). Results of sends this session did not make are ignored (their file is cleaned up).
     */
    fun onOctoAppResult(raw: String) {
        Napier.i(tag = TAG, message = "onOctoAppResult")
        onResult(HandoffLinks.parseResult(raw), immediate = false)
    }

    /** The handoff id of the last send (debug automation answers it with a fake OctoApp result). */
    private var lastHandoffId: String? = null

    /** Debug automation: OctoApp's [kind] result for the last send, as the iOS return URL. */
    internal fun debugResult(kind: String) {
        val id = lastHandoffId ?: return
        val printer = pending[id]?.printerId.orEmpty()
        onOctoAppResult("pocketknife://print-result?v=1&id=$id&result=$kind&printer=$printer")
    }

    /** Android: `RESULT_CANCELED` without extras (the user closed OctoApp's sheet, or OctoApp died): no toast, the file goes. */
    fun onOctoAppCancelled() {
        Napier.i(tag = TAG, message = "onOctoAppCancelled")
        val ids = pending.keys.toList()
        ids.forEach { discard(it) }
    }

    private fun onResult(result: OctoAppResult?, immediate: Boolean) {
        if (result == null) {
            Napier.w(tag = TAG, message = "OctoApp result ignored: not parseable")
            return
        }
        // Only ids this app sent: the result URL can come from anywhere, its id must never pick a folder to delete
        val sent = pending[result.id]
        if (sent == null) {
            Napier.w(tag = TAG, message = "OctoApp result ${result.kind} ignored: unknown handoff ${result.id}")
            return
        }
        Napier.i(tag = TAG, message = "OctoApp result for handoff ${result.id}: ${result.kind}")
        discard(result.id)
        val name = sent.printerName.ifEmpty { result.printer }
        when (result.kind) {
            OctoAppResultKind.Printing, OctoAppResultKind.Uploaded -> {
                remember(pocketKnifePrinterId = sent.pocketKnifePrinterId, octoAppPrinterId = sent.printerId)
                val message = if (result.kind == OctoAppResultKind.Printing) Strings.Print.printing(name) else Strings.Print.uploaded(name)
                showResultToast(message = message, actionLabel = null, immediate = immediate || result.kind != OctoAppResultKind.Printing)
            }
            OctoAppResultKind.Offline -> showResultToast(message = Strings.Print.offline(name), actionLabel = null, immediate = true)
            OctoAppResultKind.Busy -> showResultToast(message = Strings.Print.busy(name), actionLabel = null, immediate = true)
            OctoAppResultKind.Failed -> showResultToast(message = Strings.Print.UPLOAD_FAILED, actionLabel = Strings.Print.OPEN_OCTOAPP, immediate = true)
            OctoAppResultKind.Cancelled -> Unit
        }
    }

    private fun discard(handoffId: String) {
        pending.remove(handoffId)
        scope.launch {
            withContext(ioDispatcher) {
                runCatching { Files.deleteRecursively("${bridge.handoffDir()}/$handoffId") }
                    .onFailure { Napier.w(tag = TAG, message = "Cleaning up handoff $handoffId failed", throwable = it) }
            }
        }
    }

    // ---- Foreground (iOS result key, queued toast) -------------------------------------------------

    fun onAppBackgrounded() {
        Napier.i(tag = TAG, message = "onAppBackgrounded")
        foreground = false
    }

    /** The app came back: iOS reads `pocketknife.result.v1` (handoff section 5); a toast that waited is shown. */
    fun onAppForegrounded() {
        Napier.i(tag = TAG, message = "onAppForegrounded")
        foreground = true
        scope.launch {
            val stored = withContext(ioDispatcher) { runCatching { bridge.takeStoredResult() }.getOrNull() }
            if (stored != null) onResult(HandoffLinks.parseResult(stored), immediate = true)
            queuedToast?.let { (message, action) ->
                queuedToast = null
                showToast(message = message, actionLabel = action)
            }
        }
    }

    // ---- Toast -----------------------------------------------------------------------------------

    fun onToastExpired() {
        Napier.i(tag = TAG, message = "onToastExpired")
        update { it.copy(toast = null) }
    }

    /** The failed toast's Open OctoApp. */
    fun onToastActionClicked() {
        Napier.i(tag = TAG, message = "onToastActionClicked")
        update { it.copy(toast = null, launch = LaunchTarget.OpenOctoApp) }
    }

    private fun showResultToast(message: String, actionLabel: String?, immediate: Boolean) {
        toastJob?.cancel()
        if (immediate) {
            if (foreground) showToast(message, actionLabel) else queuedToast = message to actionLabel
            return
        }
        // After `printing` OctoApp comes to the front: show once the user is back (or at once when nothing took the app away).
        queuedToast = message to actionLabel
        toastJob = scope.launch {
            delay(printingToastDelayMs)
            if (foreground) {
                queuedToast = null
                showToast(message, actionLabel)
            }
        }
    }

    private fun showToast(message: String, actionLabel: String?) =
        update { it.copy(toast = ToastState(message = message, actionLabel = actionLabel, id = ++toastCounter)) }

    // ---- Memory (AC17) ---------------------------------------------------------------------------

    private val memorySerializer = MapSerializer(String.serializer(), String.serializer())

    private fun memory(): Map<String, String> =
        preferences.octoAppPrinterMemory?.let { runCatching { Json.decodeFromString(memorySerializer, it) }.getOrNull() }.orEmpty()

    private fun remembered(pocketKnifePrinterId: String?): String? = pocketKnifePrinterId?.let { memory()[it] }

    private fun remember(pocketKnifePrinterId: String?, octoAppPrinterId: String) {
        pocketKnifePrinterId ?: return
        preferences.octoAppPrinterMemory = Json.encodeToString(memorySerializer, memory() + (pocketKnifePrinterId to octoAppPrinterId))
    }

    private fun forgetMemory(pocketKnifePrinterId: String?) {
        pocketKnifePrinterId ?: return
        val next = memory() - pocketKnifePrinterId
        preferences.octoAppPrinterMemory = if (next.isEmpty()) null else Json.encodeToString(memorySerializer, next)
    }

    /** The process singleton outlives its screens. */
    override fun close() = Unit

    // ---- Rendering -------------------------------------------------------------------------------

    private fun update(block: (Internal) -> Internal) {
        internal = block(internal)
        mutableState.value = render(internal)
    }

    private fun render(s: Internal): PrintSheetState {
        val job = s.job
        val staleOn = s.stale
        val content: PrintSheetContent = when (val availability = s.availability) {
            null -> PrintSheetContent.Loading(message = Strings.Print.LOADING)
            OctoAppAvailability.NotInstalled -> {
                val promoShown = !preferences.octoAppPromoDismissed || s.promoReopened
                PrintSheetContent.NotInstalled(
                    promo = if (promoShown) {
                        Promo(
                            title = Strings.Print.PROMO_TITLE,
                            message = Strings.Print.PROMO_MESSAGE,
                            buttonLabel = Strings.Print.GET_OCTOAPP,
                            dismissLabel = Strings.Print.PROMO_DISMISS_A11Y,
                        )
                    } else {
                        null
                    },
                    reopenLabel = if (promoShown) null else Strings.Print.PROMO_REOPEN,
                )
            }
            OctoAppAvailability.UpdateNeeded -> PrintSheetContent.UpdateNeeded(
                title = Strings.Print.UPDATE_TITLE,
                message = Strings.Print.updateMessage(OctoAppReading.MIN_VERSION),
            )
            OctoAppAvailability.NoPrinters -> PrintSheetContent.NoPrinters(
                title = Strings.Print.NO_PRINTERS_TITLE,
                message = Strings.Print.NO_PRINTERS_MESSAGE,
                openLabel = Strings.Print.OPEN_OCTOAPP,
            )
            is OctoAppAvailability.Ready -> PrintSheetContent.Printers(
                header = Strings.Print.PRINTERS_HEADER,
                rows = s.rows.map { (printer, match) -> row(s, printer, match) },
                uploadAndPrintLabel = Strings.Print.UPLOAD_AND_PRINT,
                uploadOnlyLabel = Strings.Print.UPLOAD_ONLY,
                actionsEnabled = s.selectedId != null && !staleOn && !s.sending,
            )
        }
        val mismatch = s.mismatchId?.let { id ->
            val (printer, match) = s.rows.firstOrNull { it.first.id == id } ?: return@let null
            MismatchDialog(
                message = Strings.Print.mismatchMessage(tag = match.tag.orEmpty(), printer = printer.name),
                confirmLabel = Strings.Print.MISMATCH_USE,
                cancelLabel = Strings.CANCEL,
            )
        }
        return PrintSheetState(
            visible = s.visible,
            title = job?.let(::fileNameOf).orEmpty(),
            subtitle = job?.let { Strings.Print.subtitle(time = durationLabel(it.timeSeconds), grams = gramsLabel(it.grams), printer = it.printer.name) }.orEmpty(),
            loading = s.loading,
            content = content,
            stale = if (staleOn) StaleWarning(message = Strings.Print.STALE_MESSAGE, actionLabel = Strings.Print.SLICE_AGAIN) else null,
            shareEnabled = !staleOn && job != null,
            shareLabel = Strings.Print.SHARE,
            shareHint = Strings.Print.SHARE_HINT,
            closeLabel = Strings.Print.CLOSE_A11Y,
            mismatch = mismatch,
            share = s.share,
            handoff = s.handoff,
            launch = s.launch,
            toast = s.toast,
        )
    }

    private fun row(s: Internal, printer: OctoAppPrinter, match: RowMatch): PrinterRow {
        val rememberedHere = printer.id == s.remembered && match.match != Match.Mismatch && match.match != Match.Blocked
        val dimmed = match.match == Match.Mismatch || match.match == Match.Blocked
        val tag = if (rememberedHere) Strings.Print.tagLastUsed(s.job?.printer?.name.orEmpty()) else match.tag
        val kind = when {
            rememberedHere -> TagKind.Accent
            dimmed -> TagKind.Warning
            else -> TagKind.Neutral
        }
        return PrinterRow(
            id = printer.id,
            name = printer.name,
            detail = PrinterMatcher.detail(printer),
            selected = printer.id == s.selectedId,
            dimmed = dimmed,
            tag = tag,
            tagKind = kind,
        )
    }

    private fun durationLabel(seconds: Long): String = seconds.seconds.formatPrintTime()

    private fun gramsLabel(grams: Double): String {
        val tenths = (grams * 10).roundToLong()
        return "${tenths / 10}.${tenths % 10} g"
    }

    private companion object {
        const val TAG = "PrintSheetViewModel"
    }
}

/** RFC 4122 version 4 UUID text from the common random source (the contract wants a UUID per send). */
internal fun randomUuid(): String {
    val bytes = kotlin.random.Random.nextBytes(16)
    bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x40).toByte()
    bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte()
    val hex = bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
}
