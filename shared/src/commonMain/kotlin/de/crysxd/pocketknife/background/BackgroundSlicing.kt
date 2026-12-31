package de.crysxd.pocketknife.background

/**
 * Keeps a slice running while the app is in the background (background-slicing spec):
 * iOS `BGContinuedProcessingTask`, Android foreground service + wake lock. Driven only by EditorViewModel.
 *
 * Calls come from the main thread. [start] must be called while the app is in the foreground (both platforms
 * refuse to start background work from the background), [finish] exactly once per [start].
 */
interface BackgroundSlicing {
    /**
     * True if result notifications are fully allowed (Android < 13: always; iOS: authorized, not provisional).
     * The explainer sheet only shows while this is false.
     */
    val notificationsEnabled: Boolean

    /** "Not now" on the explainer: iOS asks for provisional (quiet, no prompt) authorization; Android: nothing. */
    fun requestQuietNotifications()

    /** [onCancelled]: the user cancelled in the system UI or the system ended the work. Any thread. */
    fun start(title: String, subtitle: String, onCancelled: () -> Unit)

    /** [fraction] 0..1. Implementations throttle. */
    fun update(fraction: Float, subtitle: String)

    /**
     * Ends the background work with the result (null = cancelled / nothing to say; only passed when the app is in the background).
     * Android posts it as a notification; iOS shows it in the system task banner only, no own notification.
     */
    fun finish(notification: BackgroundNotification?)
}

data class BackgroundNotification(
    val title: String,
    val text: String,
    /** The slice failed (iOS ends the system task as failed and shows [title] / [text] in its banner). */
    val failed: Boolean,
)

/** Tests and platforms without background support. */
object NoBackgroundSlicing : BackgroundSlicing {
    override val notificationsEnabled = true
    override fun requestQuietNotifications() = Unit
    override fun start(title: String, subtitle: String, onCancelled: () -> Unit) = Unit
    override fun update(fraction: Float, subtitle: String) = Unit
    override fun finish(notification: BackgroundNotification?) = Unit
}
