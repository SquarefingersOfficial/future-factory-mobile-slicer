package de.crysxd.pocketknife.core.crash

import de.crysxd.pocketknife.engine.EngineLog
import io.github.aakira.napier.Antilog
import io.github.aakira.napier.LogLevel

/** Where breadcrumbs go: the Sentry SDK of the platform. [level] is one of `debug`, `info`, `warning`, `error`. */
interface BreadcrumbSink {
    fun add(level: String, category: String, message: String)
}

/**
 * Napier lines become Sentry breadcrumbs (info and above). The app container path is masked and any other absolute path is cut to
 * its last segment ([EngineLog.sanitize]); lines of the `project` and `import` areas (their messages hold project and file names)
 * keep only the tag. Never sees user text: the logging rules keep that out of the log already.
 */
class BreadcrumbAntiLog(
    private val sink: BreadcrumbSink,
) : Antilog() {

    override fun isEnable(priority: LogLevel, tag: String?): Boolean = priority.ordinal >= LogLevel.INFO.ordinal

    public override fun performLog(priority: LogLevel, tag: String?, throwable: Throwable?, message: String?) {
        // Napier asks every antilog's isEnable first and then hands the line to ALL of them (rawLog), so filter here as well.
        if (!isEnable(priority, tag)) return
        val category = tag ?: "App"
        val text = if (isPrivateArea(category)) "" else EngineLog.sanitize(buildString {
            message?.let { append(it) }
            throwable?.let { append(if (isEmpty()) "" else " | ").append(it::class.simpleName ?: "Throwable") }
        })
        runCatching { sink.add(level = levelName(priority), category = category, message = text) }
    }

    companion object {
        fun isPrivateArea(tag: String): Boolean = tag.contains("project", ignoreCase = true) || tag.contains("import", ignoreCase = true)

        fun levelName(priority: LogLevel): String = when (priority) {
            LogLevel.VERBOSE, LogLevel.DEBUG -> "debug"
            LogLevel.INFO -> "info"
            LogLevel.WARNING -> "warning"
            LogLevel.ERROR, LogLevel.ASSERT -> "error"
        }
    }
}
