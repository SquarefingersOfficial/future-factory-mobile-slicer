package de.crysxd.pocketknife.core.logging

import io.github.aakira.napier.Antilog
import io.github.aakira.napier.LogLevel
import io.github.aakira.napier.LogLevel.ASSERT
import io.github.aakira.napier.LogLevel.DEBUG
import io.github.aakira.napier.LogLevel.ERROR
import io.github.aakira.napier.LogLevel.INFO
import io.github.aakira.napier.LogLevel.VERBOSE
import io.github.aakira.napier.LogLevel.WARNING
import platform.Foundation.NSLock

/**
 * Console output on iOS (debug builds). Kotlin/Native can't call the os_log macro, so every line goes to a Swift
 * callback `(level, tag, message)` that writes it with `os.Logger` (visible in Console.app / `log stream`).
 */
class DarwinAntilog(private val logger: (String, String, String) -> Unit) : Antilog() {
    private val lock = NSLock()

    override fun performLog(priority: LogLevel, tag: String?, throwable: Throwable?, message: String?) {
        val level = when (priority) {
            VERBOSE -> "V"
            DEBUG -> "D"
            INFO -> "I"
            WARNING -> "W"
            ERROR -> "E"
            ASSERT -> "A"
        }
        val text = listOfNotNull(message?.takeUnless { it.isBlank() }, throwable?.stackTraceToString()).joinToString(":\n")
        if (text.isEmpty()) return
        lock.lock()
        try {
            logger(level, tag ?: "main", SensitiveDataMask.mask(text))
        } finally {
            lock.unlock()
        }
    }
}
