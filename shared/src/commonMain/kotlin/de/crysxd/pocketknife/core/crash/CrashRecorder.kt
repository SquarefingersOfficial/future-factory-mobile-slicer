package de.crysxd.pocketknife.core.crash

import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.ReportFiles
import de.crysxd.pocketknife.core.logging.SensitiveDataMask
import kotlin.time.Clock

/**
 * Writes `last-crash.txt` / `last-anr.txt` (ReportFiles) so the next bug report carries the crash. Runs whatever
 * the Crash reporting toggle says: the file leaves the device only inside a report the user sends. Text is masked here (container
 * path becomes `~`) and again by CreateBugReport. Never throws: it runs while the process is dying.
 */
class CrashRecorder(
    private val filesDir: String,
    private val appVersion: String,
    private val platformName: String,
    private val engineVersion: () -> String = { "unknown" },
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    /** An uncaught exception (Android) or unhandled Kotlin exception (iOS) on [threadName]. */
    fun recordCrash(throwable: Throwable, threadName: String) {
        write(path = ReportFiles.lastCrash(filesDir), title = "Crash", threadName = threadName, body = throwable.stackTraceToString())
    }

    /** An ANR trace from the previous run (Android). [exitTimestamp] identifies it so it is written once. */
    fun recordAnr(trace: String, exitTimestamp: Long): Boolean {
        val path = ReportFiles.lastAnr(filesDir)
        if (Files.readText(path)?.lineSequence()?.firstOrNull { it.startsWith(EXIT_PREFIX) } == EXIT_PREFIX + exitTimestamp) return false
        return write(path = path, title = "ANR", threadName = null, body = trace.take(MAX_TRACE_CHARS), extra = EXIT_PREFIX + exitTimestamp)
    }

    private fun write(path: String, title: String, threadName: String?, body: String, extra: String? = null): Boolean = runCatching {
        val engine = runCatching { engineVersion() }.getOrDefault("unknown")
        val text = buildString {
            appendLine("Future Factory Mobile Slicer $title")
            appendLine("Time: ${formatUtc(clock())}")
            appendLine("App: $appVersion on $platformName")
            appendLine("Engine: $engine")
            threadName?.let { appendLine("Thread: $it") }
            extra?.let { appendLine(it) }
            appendLine()
            append(body)
        }
        Files.mkdirs(ReportFiles.crashDir(filesDir))
        Files.writeText(path, SensitiveDataMask.mask(text))
        true
    }.getOrDefault(false)

    companion object {
        private const val EXIT_PREFIX = "ExitTimestamp: "
        private const val MAX_TRACE_CHARS = 200_000

        /** `2026-11-20T10:03:07Z` */
        fun formatUtc(epochMs: Long): String = kotlin.time.Instant.fromEpochMilliseconds(epochMs).toString().substringBefore('.').removeSuffix("Z") + "Z"
    }
}
