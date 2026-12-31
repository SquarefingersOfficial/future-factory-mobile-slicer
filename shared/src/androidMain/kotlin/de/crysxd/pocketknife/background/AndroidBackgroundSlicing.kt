package de.crysxd.pocketknife.background

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.shared.R
import io.github.aakira.napier.Napier
import kotlin.math.roundToInt

/**
 * Android side of [BackgroundSlicing]: [SliceService] (foreground service, type specialUse) shows an ongoing
 * progress notification with Cancel and holds a partial wake lock. The service and this class live in the same
 * process and talk through this singleton-scoped object ([SliceService.session]).
 */
class AndroidBackgroundSlicing(context: Context) : BackgroundSlicing {
    private val context = context.applicationContext
    private val notifications = NotificationManagerCompat.from(this.context)
    private var lastUpdate = 0L

    init {
        val manager = this.context.getSystemService(NotificationManager::class.java)
        // Default importance without sound and vibration: Android hides low importance ("silent") channels from the lock screen (AC12).
        // The importance of an existing channel cannot be raised, hence the new id.
        manager.deleteNotificationChannel(CHANNEL_PROGRESS_LEGACY)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, Strings.NOTIFICATION_CHANNEL_SLICING, NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RESULT, Strings.NOTIFICATION_CHANNEL_SLICE_RESULT, NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    /** Below Android 13 there is no runtime permission (and nothing to explain). */
    override val notificationsEnabled: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Android has no quiet mode; the app's notification toggle is always in system settings. */
    override fun requestQuietNotifications() = Unit

    override fun start(title: String, subtitle: String, onCancelled: () -> Unit) {
        Napier.i(tag = TAG, message = "Background slicing started (notifications enabled=$notificationsEnabled, live updates=${notifications.canPostPromotedNotifications()})")
        notifications.cancel(ID_RESULT) // AC10: previous result goes away with the next slice
        val session = Session(title = title, subtitle = subtitle, fraction = 0f, onCancelled = onCancelled)
        SliceService.session = session
        lastUpdate = 0L
        ContextCompat.startForegroundService(context, Intent(context, SliceService::class.java))
    }

    override fun update(fraction: Float, subtitle: String) {
        val session = SliceService.session ?: return
        session.fraction = fraction
        session.subtitle = subtitle
        // Android drops notification updates beyond ~5/s; once per second is plenty.
        val now = SystemClock.elapsedRealtime()
        if (now - lastUpdate < 1000) return
        lastUpdate = now
        SliceService.instance?.showProgress(session)
    }

    override fun finish(notification: BackgroundNotification?) {
        val session = SliceService.session ?: return
        Napier.i(tag = TAG, message = "Background slicing finished (result notification: ${notification?.let { if (it.failed) "failed" else "done" } ?: "none"})")
        session.finished = true
        SliceService.session = null
        SliceService.instance?.stop()
        if (notification != null && notifications.areNotificationsEnabled()) {
            try {
                notifications.notify(
                    ID_RESULT,
                    NotificationCompat.Builder(context, CHANNEL_RESULT)
                        .setSmallIcon(R.drawable.ic_stat_slice)
                        .setContentTitle(notification.title)
                        .setContentText(notification.text)
                        .setContentIntent(openAppIntent(context))
                        .setAutoCancel(true)
                        .build(),
                )
            } catch (e: SecurityException) {
                // Permission revoked between the check and the post (AC2).
                Napier.w(tag = TAG, message = "Result notification not posted: permission revoked", throwable = e)
            }
        }
    }

    /** Shared between this class, the service and the Cancel action. Main thread only. */
    class Session(
        val title: String,
        var subtitle: String,
        var fraction: Float,
        val onCancelled: () -> Unit,
    ) {
        var finished = false
        private val progress get() = (fraction * PROGRESS_MAX).roundToInt().coerceIn(0, PROGRESS_MAX)

        fun buildNotification(context: Context) = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_slice)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setProgress(PROGRESS_MAX, progress, false)
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) setStyle(progressStyle()) }
            .setRequestPromotedOngoing(true) // AC12: Live Update; ignored by older Android versions
            .setShortCriticalText(Strings.backgroundChip(percent = progress * 100 / PROGRESS_MAX))
            // AC12: the default (private) is hidden on the lock screen when the user turned off sensitive content there.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppIntent(context))
            .addAction(0, Strings.CANCEL, SliceService.cancelIntent(context))
            .build()

        /** The segment length is the maximum of the bar. */
        private fun progressStyle() = NotificationCompat.ProgressStyle()
            .addProgressSegment(NotificationCompat.ProgressStyle.Segment(PROGRESS_MAX))
            .setProgress(progress)
    }

    companion object {
        private const val TAG = "AndroidBackgroundSlicing"
        const val CHANNEL_PROGRESS = "slicing-progress"
        private const val CHANNEL_PROGRESS_LEGACY = "slicing"
        const val CHANNEL_RESULT = "slice-result"
        const val ID_PROGRESS = 1
        const val ID_RESULT = 2
        private const val PROGRESS_MAX = 1000

        fun openAppIntent(context: Context): PendingIntent {
            // CLEAR_TOP + SINGLE_TOP: reuse the running activity (and its view model holding the result) instead of
            // stacking a second one when the task's base intent differs from the launcher intent.
            val launch = (context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent().setPackage(context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            return PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }
}
