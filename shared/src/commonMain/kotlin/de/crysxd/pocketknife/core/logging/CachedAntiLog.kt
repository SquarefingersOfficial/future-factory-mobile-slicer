package de.crysxd.pocketknife.core.logging

import de.crysxd.pocketknife.core.Files
import io.github.aakira.napier.LogLevel
import kotlinx.io.Sink
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.time.Clock

/**
 * The app's log file: `<cacheDir>/logs/app.log`, UTC, capped at [maxLength] (default 10 MB). Lines are buffered in memory
 * until [setUpDiskCache] is called; all file I/O happens on the logging thread. When the cap is exceeded the first 20 % of
 * the file is dropped and a header says so.
 */
class CachedAntiLog(
    private val maxLength: Long = DEFAULT_MAX_LENGTH,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : BaseAntiLog(clock = now) {

    override val name = "CachedAntiLog"
    override val minPriority = LogLevel.DEBUG

    // Only touched on the logging thread
    private var pending = StringBuilder().append(header("App started"))
    private var path: String? = null
    private var sink: Sink? = null
    private var unflushed = 0
    private var fileSize = 0L

    /** Starts writing to `<[cacheDir]>/logs/app.log` (appending), including everything logged so far. Returns immediately. */
    fun setUpDiskCache(cacheDir: String) = enqueue {
        if (path != null) return@enqueue
        val file = "$cacheDir/logs/$FILE_NAME"
        Files.mkdirs("$cacheDir/logs")
        fileSize = Files.size(file).coerceAtLeast(0)
        path = file
        openSink()
        append(pending.toString())
        pending = StringBuilder()
        flush()
    }

    override fun writeLine(line: String) = append(line + "\n")

    override fun onIdle() = flush()

    /** All logs of this and earlier sessions (up to the cap), ending with an export marker. Suspends until pending lines are written. */
    suspend fun getCache(): ByteArray = onLogThread {
        append(marker())
        flush()
        path?.let { Files.readBytes(it) } ?: pending.toString().encodeToByteArray()
    }

    /** Empties the log (memory and file). */
    suspend fun clear() = onLogThread {
        pending = StringBuilder()
        path?.let {
            sink?.close()
            Files.writeBytes(it, ByteArray(0))
            fileSize = 0
            openSink()
        }
    }

    private fun append(text: String) {
        val file = path
        if (file == null) {
            pending.append(text)
            if (pending.length > maxLength) {
                val drop = (pending.length * DROP_FRACTION).toInt()
                pending = StringBuilder().append(header("Dropped first $drop characters")).append(pending.substring(drop))
            }
            return
        }
        val bytes = text.encodeToByteArray()
        sink?.write(bytes)
        fileSize += bytes.size
        unflushed += bytes.size
        if (unflushed > FLUSH_THRESHOLD) flush()
        if (fileSize > maxLength) trim(file)
    }

    private fun flush() {
        sink?.flush()
        unflushed = 0
    }

    private fun openSink() {
        sink = path?.let { SystemFileSystem.sink(Path(it), append = true).buffered() }
    }

    /** Drops the first 20 % (and the partial line it ends in), puts a header on top. */
    private fun trim(file: String) {
        sink?.flush()
        sink?.close()
        val bytes = Files.readBytes(file)
        val dropLength = (bytes.size * DROP_FRACTION).toInt()
        val lineStart = bytes.indexOf('\n'.code.toByte(), from = dropLength) + 1
        val head = header("Dropped first ${formatSize(lineStart.toLong())}").encodeToByteArray()
        val tail = "------- Repositioning file -------\n".encodeToByteArray()
        val tmp = "$file.tmp"
        Files.writeBytes(tmp, head + bytes.copyOfRange(lineStart, bytes.size) + tail)
        Files.replace(from = tmp, to = file)
        fileSize = Files.size(file)
        unflushed = 0
        openSink()
    }

    private fun ByteArray.indexOf(value: Byte, from: Int): Int {
        for (i in from until size) if (this[i] == value) return i
        return size - 1
    }

    private fun marker() = "------\nExporting ${formatSize(fileSize)} of logs\nLogging in UTC\n------\n"

    private fun header(text: String): String {
        val bar = "=".repeat(text.length + 2 + 30)
        return "\n\n$bar\n=============== $text ===============\n$bar\n\nCurrent date: ${Clock.System.now()}\n\n\n"
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> "${bytes * 10 / (1024 * 1024) / 10.0} MB"
        bytes >= 1024 -> "${bytes * 10 / 1024 / 10.0} kB"
        else -> "$bytes B"
    }

    companion object {
        const val DEFAULT_MAX_LENGTH = 10L * 1024 * 1024
        const val FILE_NAME = "app.log"
        private const val DROP_FRACTION = 0.2
        private const val FLUSH_THRESHOLD = 8192
    }
}
