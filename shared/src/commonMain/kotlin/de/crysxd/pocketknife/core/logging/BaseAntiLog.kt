package de.crysxd.pocketknife.core.logging

import io.github.aakira.napier.Antilog
import io.github.aakira.napier.LogLevel
import io.github.aakira.napier.LogLevel.ASSERT
import io.github.aakira.napier.LogLevel.DEBUG
import io.github.aakira.napier.LogLevel.ERROR
import io.github.aakira.napier.LogLevel.INFO
import io.github.aakira.napier.LogLevel.VERBOSE
import io.github.aakira.napier.LogLevel.WARNING
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock

/**
 * Napier antilog that formats lines (`💚 | 14:03:07.123 | Tag | message`), masks sensitive data, filters exceptions
 * and hands finished lines to [writeLine] on its own single thread, so logging never blocks (or does I/O on) the caller.
 */
@OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
abstract class BaseAntiLog(
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : Antilog() {

    abstract val name: String
    abstract val minPriority: LogLevel

    private val context by lazy { newSingleThreadContext(name) }
    private val scope by lazy { CoroutineScope(SupervisorJob() + context) }
    private val tagLength = 38
    private val exceptionFilter = ExceptionFilter()
    private var firstLog = true

    /** Called on the logging thread, in order. Not suspending on purpose: the order of lines must stay the call order. */
    protected abstract fun writeLine(line: String)

    /** Runs on the logging thread after every logged call and on awaitPendingLogs (CachedAntiLog flushes here, so a crash loses nothing). */
    protected open fun onIdle() = Unit

    /** Runs [block] on the logging thread (after all queued lines). */
    protected fun enqueue(block: () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: Throwable) {
                reportInternalFailure(e)
            }
        }
    }

    /** Suspends until every log submitted before this call is written (max. 1 s). Used before exporting logs, e.g. on a crash. */
    suspend fun awaitPendingLogs() {
        withTimeoutOrNull(timeMillis = 1_000) {
            withContext(context) {
                try {
                    onIdle()
                } catch (e: Throwable) {
                    reportInternalFailure(e)
                }
            }
        }
    }

    protected suspend fun <T> onLogThread(block: () -> T): T = withContext(context) { block() }

    /** Releases the logging thread. Tests only. */
    fun close() {
        (context as? kotlinx.coroutines.CloseableCoroutineDispatcher)?.close()
    }

    public override fun performLog(priority: LogLevel, tag: String?, throwable: Throwable?, message: String?) {
        if (priority < minPriority) return
        val timestamp = clock()
        enqueue {
            performLogInner(timestamp, priority, tag, throwable, message)
            onIdle()
        }
    }

    private fun performLogInner(timestamp: Long, priority: LogLevel, tag: String?, throwable: Throwable?, message: String?) {
        if (firstLog) {
            firstLog = false
            writeLine(prefix(timestamp, INFO, "BaseAntiLog") + "Logging in UTC")
        }

        val prefix = prefix(timestamp, priority, tag)
        message?.takeUnless { it.isBlank() }?.let { SensitiveDataMask.mask(it) }?.let { masked ->
            masked.trim(' ', '\n', '\t').split("\n").forEach { writeLine("$prefix${it.trimStackTraceLine()}") }
        }

        throwable ?: return
        if (exceptionFilter.filter(throwable) == ExceptionFilter.Result.Drop) return
        if (priority < ERROR) {
            // Recoverable: type, message and the causes, no stack
            writeLine("$prefix${throwable::class.qualifiedName}: ${SensitiveDataMask.mask(throwable.message ?: "")}".trimStackTraceLine())
            throwable.stackTraceToString().split("\n").filter { it.startsWith("Caused by") }.forEach { s ->
                writeLine("$prefix${SensitiveDataMask.mask(s).trimStackTraceLine()}")
            }
        } else {
            throwable.stackTraceToString().split("\n").forEach { s ->
                writeLine("$prefix${SensitiveDataMask.mask(s).trimStackTraceLine()}")
            }
        }
    }

    private fun prefix(timestamp: Long, priority: LogLevel, tag: String?): String {
        val shortened = (tag ?: "main").take(tagLength)
        val padded = shortened + " ".repeat(tagLength - shortened.length)
        return listOf(priority.char, formatTime(timestamp), padded, "").joinToString(" | ")
    }

    private fun reportInternalFailure(e: Throwable) {
        // Never log through Napier from here (loop); stderr is the only safe place
        println("WARNING! Exception in logging: $e")
    }

    private fun String.trimStackTraceLine() = trim(' ', '\n').replace("\t", "    ")

    private val LogLevel.char
        get() = when (this) {
            VERBOSE -> "🤍"
            DEBUG -> "💙"
            INFO -> "💚"
            WARNING -> "💛"
            ERROR -> "🧡"
            ASSERT -> "❤️"
        }

    internal companion object {
        /** `HH:mm:ss.SSS` in UTC. */
        fun formatTime(epochMs: Long): String {
            val ms = epochMs.mod(86_400_000L)
            val h = ms / 3_600_000
            val m = ms / 60_000 % 60
            val s = ms / 1000 % 60
            return "${two(h)}:${two(m)}:${two(s)}.${(ms % 1000).toString().padStart(3, '0')}"
        }

        private fun two(v: Long) = v.toString().padStart(2, '0')
    }
}
