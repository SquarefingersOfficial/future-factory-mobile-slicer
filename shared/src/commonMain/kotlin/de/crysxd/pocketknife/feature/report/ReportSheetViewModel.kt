package de.crysxd.pocketknife.feature.report

import de.crysxd.pocketknife.core.DeviceInfo
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.HttpUpload
import de.crysxd.pocketknife.core.MailCapability
import de.crysxd.pocketknife.core.Platform
import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.core.ReportFiles
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.ViewModel
import de.crysxd.pocketknife.feature.editor.ShareState
import de.crysxd.pocketknife.feature.print.randomUuid
import de.crysxd.pocketknife.feature.project.ProjectRepository
import de.crysxd.pocketknife.feature.project.ProjectStatus
import de.crysxd.pocketknife.feature.project.ToastState
import de.crysxd.pocketknife.profiles.export.ProfileExporter
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The bug report / feedback sheet, owned by the App settings view model (state embedded as
 * `AppSettingsState.reportSheet`). Builds the report, decides the send path and every string and URL; the platforms only
 * answer [MailCapability], launch what [ReportSheetState.send] asks for and report back. [onClose] closes the sheet.
 */
class ReportSheetViewModel(
    private val kind: ReportKind,
    private val platform: Platform,
    private val mail: MailCapability,
    private val upload: HttpUpload,
    private val deviceInfo: DeviceInfo,
    private val preferences: Preferences,
    private val projects: ProjectRepository,
    private val exporter: ProfileExporter,
    private val createReport: CreateBugReport,
    private val onClose: () -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val newId: () -> String = { randomUuid() },
    /** Store review AC4: told when the report or feedback went out; null = nobody listens (tests). */
    private val review: de.crysxd.pocketknife.feature.review.ReviewPrompter? = null,
) : ViewModel() {

    private data class Internal(
        val text: String = "",
        val logs: Boolean,
        val profiles: Boolean,
        val project: Boolean,
        /** Custom profiles exist (row visible). */
        val hasProfiles: Boolean = false,
        /** Name of the last opened project when it still exists (row visible). */
        val projectName: String? = null,
        val building: Boolean = false,
        val alert: ReportAlert? = null,
        val toast: ToastState? = null,
        val send: SendRequest? = null,
        val share: ShareState? = null,
    )

    private val feedback = kind == ReportKind.Feedback

    /** Known when the sheet opens (AC12). */
    private val canSendMail = mail.canSendMail()
    private val uploadPath = !canSendMail && mail.uploadWhenNoMail

    private var internal = Internal(logs = !feedback, profiles = !feedback, project = !feedback)
    private val mutableState = MutableStateFlow(render(internal))
    val state: StateFlow<ReportSheetState> = mutableState

    private var counter = 0L
    private var toastCounter = 0

    /** What the open "No email app" alert shares afterwards (AC13). */
    private var pendingShare: ShareState? = null

    init {
        Napier.i(tag = TAG, message = "Report sheet opened (${kind.name}), mail ${if (canSendMail) "available" else if (uploadPath) "unavailable, upload path" else "unavailable, chooser"}")
        scope.launch {
            val (profiles, project) = withContext(ioDispatcher) {
                val custom = exporter.counts().getOrNull()?.let { it.printers + it.filaments + it.prints > 0 } ?: false
                val name = preferences.lastOpenedProjectId?.let { id -> projects.list().firstOrNull { it.id == id && it.status == ProjectStatus.Ok }?.name }
                custom to name
            }
            update { it.copy(hasProfiles = profiles, projectName = project) }
        }
    }

    fun onTextChanged(text: String) {
        // Never the text itself (AC16), not even per keystroke: only its length, at debug level.
        Napier.d(tag = TAG, message = "onTextChanged (${text.length} chars)")
        if (internal.building) return
        update { it.copy(text = text) }
    }

    fun onAttachToggled(kind: AttachKind, on: Boolean) {
        Napier.i(tag = TAG, message = "onAttachToggled($kind, $on)")
        if (internal.building) return
        when (kind) {
            AttachKind.Logs -> if (feedback) update { it.copy(logs = on) }
            AttachKind.Profiles -> if (internal.hasProfiles) update { it.copy(profiles = on) }
            AttachKind.Project -> if (internal.projectName != null) update { it.copy(project = on) }
        }
    }

    /** Cancel, Android back, tablet scrim (AC5): discards the text. */
    fun onCancelClicked() {
        Napier.i(tag = TAG, message = "onCancelClicked")
        if (internal.building) return
        onClose()
    }

    /** Swipe-down on a phone: closes (and returns true) only while the text is empty (AC5). */
    fun onDismissRequested(): Boolean {
        val allowed = !internal.building && internal.text.isBlank()
        Napier.i(tag = TAG, message = "onDismissRequested allowed=$allowed")
        if (allowed) onClose()
        return allowed
    }

    fun onSendClicked() {
        if (!canSend()) return
        Napier.i(tag = TAG, message = "onSendClicked (${kind.name}, ${attachSummary()})")
        update { it.copy(building = true) }
        scope.launch {
            val report = createReport.create(contents()).getOrElse {
                fail(Strings.Report.CREATE_FAILED)
                return@launch
            }
            val subject = Strings.Report.subject(feedback = feedback, platform = deviceInfo.platformName, version = platform.appVersion)
            val body = body(report)
            if (uploadPath) {
                sendViaUpload(report = report, subject = subject, body = body)
            } else {
                Napier.i(tag = TAG, message = "Mail request (${if (canSendMail) "mail app" else "chooser"}, ${if (report.zipPath != null) "with zip" else "text only"})")
                update { it.copy(building = false, send = SendRequest.Mail(id = ++counter, to = Strings.Report.RECIPIENT, subject = subject, body = body, zipPath = report.zipPath)) }
            }
        }
    }

    /** Support escape hatch (AC14): the zip straight into the share sheet, no mail, no upload. */
    fun onSendLongPressed() {
        if (!canSend()) return
        Napier.i(tag = TAG, message = "onSendLongPressed (${attachSummary()})")
        update { it.copy(building = true) }
        scope.launch {
            val report = createReport.create(contents()).getOrElse {
                fail(Strings.Report.CREATE_FAILED)
                return@launch
            }
            val share = shareOf(report = report, body = body(report))
            if (share == null) {
                fail(Strings.Report.CREATE_FAILED)
            } else {
                update { it.copy(building = false, share = share) }
            }
        }
    }

    /** Android: the mail / chooser intent was launched. iOS: the `mailto:` URL opened (AC9, AC10, AC12). The sheet closes. */
    fun onMailLaunched() {
        Napier.i(tag = TAG, message = "onMailLaunched")
        if (internal.send == null) return
        review?.onReportSent()
        update { it.copy(send = null) }
        onClose()
    }

    /** iOS composer outcome (AC11). */
    fun onMailResult(result: MailResult) {
        Napier.i(tag = TAG, message = "onMailResult($result)")
        if (internal.send == null) return
        when (result) {
            MailResult.Sent, MailResult.Saved -> {
                if (result == MailResult.Sent) review?.onReportSent()
                update { it.copy(send = null) }
                onClose()
            }
            MailResult.Cancelled -> update { it.copy(send = null) }
            MailResult.Failed -> update { it.copy(send = null, toast = toast(Strings.Report.MAIL_FAILED)) }
        }
    }

    /** iOS: nothing opened the `mailto:` URL (AC13): "No email app" alert, then the share sheet. */
    fun onMailtoFailed() {
        Napier.i(tag = TAG, message = "onMailtoFailed")
        val request = internal.send as? SendRequest.MailTo ?: return
        scope.launch {
            val share = pendingShare ?: lastReport?.let { shareOf(report = it, body = lastBody) }
            pendingShare = share
            Napier.i(tag = TAG, message = "No mail app opened the mailto: URL (request ${request.id}), showing the alert")
            update {
                it.copy(
                    send = null,
                    alert = ReportAlert(title = Strings.Report.ALERT_TITLE, message = Strings.Report.ALERT_MESSAGE, okLabel = Strings.Report.ALERT_OK),
                )
            }
        }
    }

    fun onAlertDismissed() {
        Napier.i(tag = TAG, message = "onAlertDismissed")
        if (internal.alert == null) return
        val share = pendingShare
        pendingShare = null
        if (share == null) {
            update { it.copy(alert = null) }
            onClose()
        } else {
            update { it.copy(alert = null, share = share) }
        }
    }

    fun onShareDismissed() {
        Napier.i(tag = TAG, message = "onShareDismissed")
        if (internal.share == null) return
        update { it.copy(share = null) }
        onClose()
    }

    fun onToastDismissed() {
        Napier.i(tag = TAG, message = "onToastDismissed")
        update { it.copy(toast = null) }
    }

    // ---- Send paths ----------------------------------------------------------------------------

    private var lastReport: BugReport? = null
    private var lastBody: String = ""

    /** AC12: upload `<uuid>.zip` (when there is a zip), then `mailto:` with the id. */
    private suspend fun sendViaUpload(report: BugReport, subject: String, body: String) {
        lastReport = report
        lastBody = body
        var mailBody = body
        val zip = report.zipPath
        if (zip != null) {
            val id = newId()
            val url = "$UPLOAD_BASE?uploadType=media&name=$id.zip"
            Napier.i(tag = TAG, message = "Uploading the report to the dropbox")
            val result = withContext(ioDispatcher) { upload.post(url = url, file = zip) }
            if (result.isFailure) {
                Napier.w(tag = TAG, message = "Report upload failed", throwable = result.exceptionOrNull())
                fail(Strings.Report.UPLOAD_FAILED)
                return
            }
            Napier.i(tag = TAG, message = "Report uploaded")
            mailBody = "$body\n\n${Strings.Report.DEBUG_ID}: $id"
        }
        pendingShare = null
        val url = "mailto:${Strings.Report.RECIPIENT}?subject=${percentEncode(subject)}&body=${percentEncode(mailBody)}"
        update { it.copy(building = false, send = SendRequest.MailTo(id = ++counter, url = url)) }
    }

    private suspend fun shareOf(report: BugReport, body: String): ShareState? {
        report.zipPath?.let { return ShareState(path = it, fileName = ReportFiles.ZIP_NAME, mimeType = "application/zip") }
        val path = "${ReportFiles.reportsDir(platform.cacheDir)}/${Strings.Report.SHARE_TEXT_NAME}"
        return runCatching {
            withContext(ioDispatcher) {
                Files.mkdirs(ReportFiles.reportsDir(platform.cacheDir))
                Files.writeText(path, body)
            }
            ShareState(path = path, fileName = Strings.Report.SHARE_TEXT_NAME, mimeType = "text/plain")
        }.getOrNull()
    }

    private fun fail(message: String) {
        update { it.copy(building = false, toast = toast(message)) }
    }

    // ---- Contents ------------------------------------------------------------------------------

    private fun canSend() = internal.text.isNotBlank() && !internal.building && internal.send == null && internal.alert == null && internal.share == null

    private fun contents() = ReportContents(
        logs = internal.logs,
        profiles = internal.profiles && internal.hasProfiles,
        projectId = if (internal.project && internal.projectName != null) preferences.lastOpenedProjectId else null,
    )

    private fun attachSummary() = contents().let { "logs=${it.logs}, profiles=${it.profiles}, project=${it.projectId != null}" }

    /** The user's text, a blank line, the notes about the project, then the footer line (AC8, AC7). */
    private fun body(report: BugReport): String = buildString {
        append(internal.text.trim())
        append("\n\n")
        when (report.project) {
            ProjectOutcome.TooLarge -> append(Strings.Report.PROJECT_TOO_LARGE).append('\n')
            ProjectOutcome.Failed -> append(Strings.Report.PROJECT_FAILED).append('\n')
            else -> Unit
        }
        append(Strings.Report.footer(version = platform.appVersion, build = deviceInfo.appBuild, os = platform.name, model = deviceInfo.model))
    }

    // ---- Rendering -----------------------------------------------------------------------------

    private fun toast(message: String) = ToastState(message = message, actionLabel = null, id = ++toastCounter)

    private fun update(block: (Internal) -> Internal) {
        internal = block(internal)
        mutableState.value = render(internal)
    }

    private fun render(s: Internal): ReportSheetState {
        val rows = buildList {
            add(
                AttachRow(
                    kind = AttachKind.Logs,
                    label = Strings.Report.LOGS,
                    subtitle = if (feedback) null else Strings.Report.LOGS_REQUIRED,
                    checked = s.logs,
                    locked = !feedback,
                ),
            )
            if (s.hasProfiles) add(AttachRow(kind = AttachKind.Profiles, label = Strings.Report.PROFILES, subtitle = Strings.Report.PROFILES_SUB, checked = s.profiles, locked = false))
            if (s.projectName != null) add(AttachRow(kind = AttachKind.Project, label = Strings.Report.PROJECT, subtitle = s.projectName, checked = s.project, locked = false))
        }
        val zipWillBeSent = rows.any { it.checked }
        return ReportSheetState(
            kind = kind,
            title = if (feedback) Strings.Report.FEEDBACK_TITLE else Strings.Report.BUG_TITLE,
            cancelLabel = Strings.CANCEL,
            sendLabel = Strings.Report.SEND,
            sendEnabled = s.text.isNotBlank() && !s.building,
            building = s.building,
            text = s.text,
            placeholder = if (feedback) Strings.Report.FEEDBACK_PLACEHOLDER else Strings.Report.BUG_PLACEHOLDER,
            attachLabel = Strings.Report.ATTACH,
            rows = rows,
            note = if (feedback) Strings.Report.FEEDBACK_NOTE else Strings.Report.BUG_NOTE,
            uploadExplainer = if (uploadPath && zipWillBeSent) Strings.Report.UPLOAD_EXPLAINER else null,
            swipeDismissAllowed = s.text.isBlank() && !s.building,
            alert = s.alert,
            toast = s.toast,
            send = s.send,
            share = s.share,
        )
    }

    private companion object {
        const val TAG = "BugReport"
        const val UPLOAD_BASE = "https://firebasestorage.googleapis.com/v0/b/octoapp-dropbox/o"
    }
}

/** Percent-encodes [text] as UTF-8 for a URL query component (RFC 3986 unreserved characters stay). */
internal fun percentEncode(text: String): String = buildString {
    for (byte in text.encodeToByteArray()) {
        val c = byte.toInt() and 0xff
        val plain = c in 'A'.code..'Z'.code || c in 'a'.code..'z'.code || c in '0'.code..'9'.code || c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
        if (plain) {
            append(c.toChar())
        } else {
            append('%')
            append("0123456789ABCDEF"[c shr 4])
            append("0123456789ABCDEF"[c and 15])
        }
    }
}
