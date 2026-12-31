package de.crysxd.pocketknife.background

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import io.github.aakira.napier.Napier

/**
 * Foreground service that keeps the process (and CPU, via a partial wake lock) alive while a slice runs.
 * Holds no slicing logic: the slice itself runs in EditorViewModel; this only shows [AndroidBackgroundSlicing.Session].
 */
class SliceService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        Napier.i(tag = TAG, message = "Slice service created")
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketKnife:slice")
            .apply { acquire(WAKE_LOCK_TIMEOUT_MS) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val session = session
        if (intent?.action == ACTION_CANCEL) {
            Napier.i(tag = TAG, message = "Slice cancelled from the notification")
            session?.onCancelled?.invoke()
            return START_NOT_STICKY
        }
        Napier.i(tag = TAG, message = "Slice service started in the foreground (session active=${session != null && !session.finished})")
        // startForeground is mandatory after startForegroundService, even if the slice already ended.
        val notification = (session ?: AndroidBackgroundSlicing.Session("", "", 0f) {}).buildNotification(this)
        ServiceCompat.startForeground(
            this,
            AndroidBackgroundSlicing.ID_PROGRESS,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        if (session == null || session.finished) stop()
        return START_NOT_STICKY
    }

    fun showProgress(session: AndroidBackgroundSlicing.Session) {
        try {
            NotificationManagerCompat.from(this).notify(AndroidBackgroundSlicing.ID_PROGRESS, session.buildNotification(this))
        } catch (e: SecurityException) {
            // No notification permission (AC2): the service still runs, the notification is just hidden.
            Napier.w(tag = TAG, message = "Progress notification not shown: no permission", throwable = e)
        }
    }

    fun stop() {
        Napier.i(tag = TAG, message = "Slice service stopping")
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        Napier.i(tag = TAG, message = "Slice service destroyed")
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Not expected for specialUse; end like a system cancel if it ever happens (spec AC11).
        Napier.w(tag = TAG, message = "Foreground service timeout (type $fgsType), cancelling the slice")
        session?.onCancelled?.invoke()
        stop()
    }

    companion object {
        private const val TAG = "SliceService"
        private const val ACTION_CANCEL = "de.crysxd.pocketknife.CANCEL_SLICE"
        private const val WAKE_LOCK_TIMEOUT_MS = 2 * 60 * 60 * 1000L

        /** Current slice; set by AndroidBackgroundSlicing. Main thread only. */
        var session: AndroidBackgroundSlicing.Session? = null
        var instance: SliceService? = null
            private set

        fun cancelIntent(context: Context): PendingIntent = PendingIntent.getService(
            context,
            1,
            Intent(context, SliceService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
