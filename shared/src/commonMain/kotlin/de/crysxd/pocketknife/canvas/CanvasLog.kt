package de.crysxd.pocketknife.canvas

import de.crysxd.pocketknife.engine.EngineLog
import io.github.aakira.napier.LogLevel
import io.github.aakira.napier.Napier
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock

/**
 * The web app's `console.*`, `window.onerror` and unhandled rejections arrive as `log|{"level":"d|i|w|e","text":"..."}` messages
 * (web/src/main.js) and are logged under the tag `Canvas`: log -> d, info -> i, warn -> w, errors -> e.
 * At most [maxPerSecond] lines per second are written; the rest is counted and reported as one "<n> console messages dropped"
 * warning when the next second starts (the web side limits too, so a render-loop error cannot flood the bridge either).
 * One instance per WebView, called on the main thread.
 */
class CanvasLog(
    private val maxPerSecond: Int = 20,
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val sink: (level: LogLevel, message: String) -> Unit = { level, message -> Napier.log(priority = level, tag = TAG, throwable = null, message = message) },
) {
    private var windowStart = 0L
    private var written = 0
    private var dropped = 0

    /** Returns true when [message] was a console message (handled here), false for any other canvas message. */
    fun handle(message: String): Boolean {
        if (!message.startsWith(PREFIX)) return false
        val entry = try {
            json.decodeFromString(JsLog.serializer(), message.removePrefix(PREFIX))
        } catch (e: Exception) {
            sink(LogLevel.WARNING, "Bad console message: ${e.message}")
            return true
        }
        log(level = levelOf(entry.level), text = entry.text)
        return true
    }

    fun log(level: LogLevel, text: String) {
        val now = clock()
        if (now - windowStart >= WINDOW_MS) {
            windowStart = now
            written = 0
            if (dropped > 0) {
                sink(LogLevel.WARNING, "$dropped console messages dropped")
                dropped = 0
            }
        }
        if (written >= maxPerSecond) {
            dropped++
            return
        }
        written++
        val clean = EngineLog.sanitize(text)
        if (clean.isNotEmpty()) sink(level, clean)
    }

    @Serializable
    private data class JsLog(val level: String = "d", val text: String = "")

    companion object {
        const val TAG = "Canvas"
        private const val PREFIX = "log|"
        private const val WINDOW_MS = 1_000L
        private val json = Json { ignoreUnknownKeys = true }

        fun levelOf(code: String): LogLevel = when (code) {
            "i" -> LogLevel.INFO
            "w" -> LogLevel.WARNING
            "e" -> LogLevel.ERROR
            else -> LogLevel.DEBUG
        }
    }
}
