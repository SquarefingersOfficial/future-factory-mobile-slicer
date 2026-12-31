package de.crysxd.pocketknife.feature.report

import de.crysxd.pocketknife.feature.editor.ShareState
import de.crysxd.pocketknife.feature.project.ToastState

/** Render-ready bug report / feedback sheet (bug-reports spec). */
data class ReportSheetState(
    val kind: ReportKind,
    val title: String,
    val cancelLabel: String,
    val sendLabel: String,
    /** AC3, false while building. */
    val sendEnabled: Boolean,
    /** AC7 / AC12: the UI blocks the sheet with a loader (Send becomes a spinner). */
    val building: Boolean,
    val text: String,
    val placeholder: String,
    val attachLabel: String,
    val rows: List<AttachRow>,
    val note: String,
    /** AC12: shown above the Attach group; null when the upload is not needed. */
    val uploadExplainer: String?,
    /** AC5: swipe-down may close the sheet (text empty). */
    val swipeDismissAllowed: Boolean,
    /** AC13 "No email app". */
    val alert: ReportAlert?,
    /** AC11 failed, AC12 upload failed, create failed. */
    val toast: ToastState?,
    /** One-shot: launch the mail composer / intent, answered with `onMailLaunched` / `onMailResult`. */
    val send: SendRequest?,
    /** One-shot: the system share sheet (AC13, AC14), answered with `onShareDismissed`. */
    val share: ShareState?,
)

enum class ReportKind { Bug, Feedback }

enum class AttachKind { Logs, Profiles, Project }

data class AttachRow(val kind: AttachKind, val label: String, val subtitle: String?, val checked: Boolean, val locked: Boolean)

data class ReportAlert(val title: String, val message: String, val okLabel: String)

sealed interface SendRequest {
    val id: Long

    /** Android `ACTION_SEND` or the iOS composer. [zipPath] null = text only. */
    data class Mail(override val id: Long, val to: String, val subject: String, val body: String, val zipPath: String?) : SendRequest

    /** iOS AC12: open this URL (mailto with the upload id). */
    data class MailTo(override val id: Long, val url: String) : SendRequest
}

enum class MailResult { Sent, Saved, Cancelled, Failed }
