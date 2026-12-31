package de.crysxd.pocketknife.background

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.BackgroundTasks.BGContinuedProcessingTask
import platform.BackgroundTasks.BGContinuedProcessingTaskRequest
import platform.BackgroundTasks.BGContinuedProcessingTaskRequestSubmissionStrategy
import platform.BackgroundTasks.BGTaskScheduler
import platform.Foundation.NSError
import io.github.aakira.napier.Napier
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionProvisional
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * iOS side of [BackgroundSlicing]: one `BGContinuedProcessingTask` per slice (system progress UI, user can cancel
 * there). The system's task banner is the result; the own result notification and its explainer / permission prompt are kept but switched
 * off ([OWN_NOTIFICATIONS], background-slicing AC7). Identifiers must match `BGTaskSchedulerPermittedIdentifiers`
 * (`de.crysxd.pocketknife.slice.*`) in Info.plist; each slice registers a fresh identifier because a launch
 * handler can only be registered once per identifier.
 */
class IosBackgroundSlicing : BackgroundSlicing {
    private class Slice(val id: String, val onCancelled: () -> Unit) {
        var task: BGContinuedProcessingTask? = null
        var title = ""
        var subtitle = ""
        var fraction = 0f
        var finished = false
        var submitted = false
    }

    private var current: Slice? = null

    /** Cached: UNUserNotificationCenter only answers asynchronously. Refreshed at start and when the app becomes active. */
    private var authorized = false

    /** True while own notifications are off: nothing to ask for, so the explainer never shows. */
    override val notificationsEnabled: Boolean get() = !OWN_NOTIFICATIONS || authorized

    init {
        refreshNotificationStatus()
        NSNotificationCenter.defaultCenter.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ -> refreshNotificationStatus() }
        // The continued-processing task is submitted only when the app is about to leave the screen (still foreground, so iOS accepts it):
        // a slice that finishes on screen never shows the system progress UI or its done sound.
        NSNotificationCenter.defaultCenter.addObserverForName(
            name = UIApplicationWillResignActiveNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ -> current?.takeIf { !it.finished && !it.submitted }?.let(::submit) }
    }

    /** "Not now": provisional = no prompt, quiet delivery to Notification Center, app listed in Settings. */
    override fun requestQuietNotifications() {
        if (!OWN_NOTIFICATIONS) return
        UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(
            UNAuthorizationOptionProvisional or UNAuthorizationOptionAlert or UNAuthorizationOptionSound,
        ) { _, _ -> refreshNotificationStatus() }
    }

    private fun refreshNotificationStatus() {
        UNUserNotificationCenter.currentNotificationCenter().getNotificationSettingsWithCompletionHandler { settings ->
            val enabled = settings?.authorizationStatus == UNAuthorizationStatusAuthorized
            onMain { authorized = enabled }
        }
    }

    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    override fun start(title: String, subtitle: String, onCancelled: () -> Unit) {
        Napier.i(tag = "BackgroundSlicing", message = "Background slicing started (own notifications=$OWN_NOTIFICATIONS)")
        removeDeliveredResult()
        val slice = Slice(id = "$ID_PREFIX${Random.nextLong(0, Long.MAX_VALUE).toString(36)}", onCancelled = onCancelled)
        slice.title = title
        slice.subtitle = subtitle
        current = slice
        // Already off screen (should not happen, Slice is a tap): submit now.
        if (UIApplication.sharedApplication.applicationState != UIApplicationState.UIApplicationStateActive) submit(slice)
    }

    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    private fun submit(slice: Slice) {
        slice.submitted = true
        log("submit ${slice.id}")
        val title = slice.title
        val subtitle = slice.subtitle
        val scheduler = BGTaskScheduler.sharedScheduler
        scheduler.registerForTaskWithIdentifier(slice.id, usingQueue = null) { task ->
            val continued = task as? BGContinuedProcessingTask ?: return@registerForTaskWithIdentifier
            log("task launched ${slice.id}")
            onMain {
                if (slice.finished) {
                    continued.setTaskCompletedWithSuccess(true)
                    return@onMain
                }
                slice.task = continued
                continued.progress.totalUnitCount = TOTAL_UNITS
                apply(slice)
                // Called for a user cancel in the system UI and for expiry; both end the slice (AC6 / AC11).
                continued.expirationHandler = {
                    log("task expired/cancelled ${slice.id}")
                    onMain { if (!slice.finished) slice.onCancelled() }
                }
            }
        }
        val request = BGContinuedProcessingTaskRequest(identifier = slice.id, title = title, subtitle = subtitle)
        // Default is Queue (would start later); a slice must start now or just run in the app.
        request.strategy = BGContinuedProcessingTaskRequestSubmissionStrategy.BGContinuedProcessingTaskRequestSubmissionStrategyFail
        memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            if (!scheduler.submitTaskRequest(request, error = error.ptr)) {
                Napier.w(tag = "BackgroundSlicing", message = "submit failed: ${error.value?.localizedDescription}")
            }
        }
    }

    override fun update(fraction: Float, subtitle: String) {
        val slice = current ?: return
        slice.fraction = fraction
        slice.subtitle = subtitle
        apply(slice)
    }

    override fun finish(notification: BackgroundNotification?) {
        val slice = current ?: return
        current = null
        slice.finished = true
        val failure = notification?.takeIf { it.failed }
        log("finish ${slice.id} task=${slice.task != null} failed=${failure != null}")
        // AC7: the system banner is the result; a failure shows its text there and ends the task as failed.
        slice.task?.let { task ->
            if (failure != null) {
                task.updateTitle(failure.title, subtitle = failure.text)
            } else {
                task.progress.completedUnitCount = TOTAL_UNITS
            }
            task.setTaskCompletedWithSuccess(failure == null)
        }
        // Own notification (off, see OWN_NOTIFICATIONS): never while the app is on screen.
        val active = UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive
        if (OWN_NOTIFICATIONS && !active) notification?.let(::post)
    }

    private fun post(notification: BackgroundNotification) {
        val content = UNMutableNotificationContent().apply {
            setTitle(notification.title)
            setBody(notification.text)
        }
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(
            UNNotificationRequest.requestWithIdentifier(RESULT_ID, content = content, trigger = null),
            withCompletionHandler = null,
        )
    }

    private fun removeDeliveredResult() {
        UNUserNotificationCenter.currentNotificationCenter().removeDeliveredNotificationsWithIdentifiers(listOf(RESULT_ID))
    }

    private var appliedSubtitle: String? = null

    private fun apply(slice: Slice) {
        val task = slice.task ?: return
        task.progress.completedUnitCount = (slice.fraction.coerceIn(0f, 1f) * TOTAL_UNITS).roundToLong()
        if (appliedSubtitle != slice.subtitle) {
            appliedSubtitle = slice.subtitle
            task.updateTitle(slice.title, subtitle = slice.subtitle)
        }
    }

    private fun log(message: String) = Napier.i(tag = "BackgroundSlicing", message = message)

    private fun onMain(block: () -> Unit) = dispatch_async(dispatch_get_main_queue(), block)

    private companion object {
        const val ID_PREFIX = "de.crysxd.pocketknife.slice."
        const val TOTAL_UNITS = 1000L
        const val RESULT_ID = "slice-result"

        /** Own result notification + explainer / permission prompt. Off: the system task banner is enough. */
        const val OWN_NOTIFICATIONS = false
    }
}
