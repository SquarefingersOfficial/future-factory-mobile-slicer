package de.crysxd.pocketknife.core.crash

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import io.github.aakira.napier.Napier

/**
 * Uncaught exception handler that writes `last-crash.txt` and then hands over to the previous handler (OctoApp pattern). Install it
 * AFTER Sentry started: Sentry's handler becomes the previous one, so it still gets the crash and the system default still kills the process.
 */
class CrashDetector private constructor(
    private val recorder: CrashRecorder,
    private val previous: Thread.UncaughtExceptionHandler?,
) : Thread.UncaughtExceptionHandler {

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        recorder.recordCrash(throwable = throwable, threadName = thread.name)
        previous?.uncaughtException(thread, throwable)
    }

    companion object {
        fun install(recorder: CrashRecorder) {
            Thread.setDefaultUncaughtExceptionHandler(CrashDetector(recorder = recorder, previous = Thread.getDefaultUncaughtExceptionHandler()))
        }
    }
}

/**
 * ANRs of the previous run: Android 11+ keeps the trace of the last process exits (`ApplicationExitInfo`); the newest ANR becomes
 * `last-anr.txt` (once per ANR). On Android 10 (minSdk 29) there is no such API; Sentry's own ANR watchdog is not used either.
 */
object AnrDetector {
    private const val TAG = "AnrDetector"

    fun checkLastExit(context: Context, recorder: CrashRecorder) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val anr = manager.getHistoricalProcessExitReasons(context.packageName, 0, 10).firstOrNull { it.reason == ApplicationExitInfo.REASON_ANR } ?: return
            val trace = anr.traceInputStream?.bufferedReader()?.use { it.readText() }.orEmpty().ifEmpty { "No trace available: ${anr.description.orEmpty()}" }
            if (recorder.recordAnr(trace = trace, exitTimestamp = anr.timestamp)) Napier.i(tag = TAG, message = "ANR of the previous run saved")
        }.onFailure { Napier.w(tag = TAG, message = "ANR check failed", throwable = it) }
    }
}
