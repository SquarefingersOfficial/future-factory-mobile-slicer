package de.crysxd.pocketknife.engine

import de.crysxd.pocketknife.core.logging.SensitiveDataMask
import io.github.aakira.napier.LogLevel
import io.github.aakira.napier.Napier

/**
 * Forwards libslic3r's log (pk_set_log_callback: Orca warnings / errors and one line per slice stage) to Napier under the tag
 * `Engine`. The native side already bounds and drops (a "<n> messages dropped" warning); this maps levels and strips paths.
 */
object EngineLog {
    const val TAG = "Engine"

    // pocketknife.h PK_LOG_*
    private const val LEVEL_DEBUG = 0
    private const val LEVEL_INFO = 1
    private const val LEVEL_WARNING = 2

    private val absolutePath = Regex("""(^|[\s"'(=:])((?:/[^/\s"'<>|)]+){2,})""")

    fun levelOf(nativeLevel: Int): LogLevel = when {
        nativeLevel <= LEVEL_DEBUG -> LogLevel.DEBUG
        nativeLevel == LEVEL_INFO -> LogLevel.INFO
        nativeLevel == LEVEL_WARNING -> LogLevel.WARNING
        else -> LogLevel.ERROR
    }

    /**
     * Masks the app container (`~`) and reduces any other absolute path to `…/<last segment>`, so a message never carries the
     * location of a file outside the app either. Also collapses the multi-line text Orca likes to emit into one line.
     */
    fun sanitize(message: String): String {
        val masked = SensitiveDataMask.mask(message.trim())
        return absolutePath.replace(masked) { match -> match.groupValues[1] + "…/" + match.groupValues[2].substringAfterLast('/') }
            .replace(Regex("""\s*\n\s*"""), " | ")
    }

    /** Called from the native log worker thread. */
    fun onNativeLog(level: Int, message: String) {
        val text = sanitize(message)
        if (text.isEmpty()) return
        Napier.log(priority = levelOf(level), tag = TAG, throwable = null, message = text)
    }
}
