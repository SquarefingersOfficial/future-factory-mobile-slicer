package de.crysxd.pocketknife.core.logging

import de.crysxd.pocketknife.TestPaths
import de.crysxd.pocketknife.core.Files
import io.github.aakira.napier.LogLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LoggingTest {
    private val opened = mutableListOf<CachedAntiLog>()
    private val dir = "${TestPaths.REPO_ROOT}/shared/build/test-logs/${kotlin.random.Random.nextLong(0, Long.MAX_VALUE).toString(36)}"

    // 2026-11-19 14:03:20.123 UTC
    private val clock = { 1_795_097_000_000L + 123 }

    @AfterTest
    fun tearDown() {
        opened.forEach { it.close() }
        SensitiveDataMask.clear()
        Files.deleteRecursively(dir)
    }

    private fun antilog(maxLength: Long = CachedAntiLog.DEFAULT_MAX_LENGTH) = CachedAntiLog(maxLength = maxLength, now = clock).also { opened += it }

    private fun CachedAntiLog.log(message: String, level: LogLevel = LogLevel.INFO, tag: String = "Tag", t: Throwable? = null) =
        performLog(priority = level, tag = tag, throwable = t, message = message)

    @Test
    fun `lines have level emoji UTC time and padded tag`() = runBlocking {
        val log = antilog()
        log.setUpDiskCache(dir)
        log.log("hello", level = LogLevel.WARNING, tag = "EditorViewModel")
        log.awaitPendingLogs()
        val line = Files.readText("$dir/logs/app.log")!!.lines().first { it.contains("hello") }
        assertEquals("💛 | ${BaseAntiLog.formatTime(clock())} | ${"EditorViewModel".padEnd(38)} | hello", line)
        assertTrue(line.startsWith("💛 | 14:"), line)
        assertTrue(line.contains(":20.123"), line)
    }

    @Test
    fun `lines logged before setUpDiskCache are written once the file exists`() = runBlocking {
        val log = antilog()
        log.log("early")
        log.awaitPendingLogs()
        assertFalse(Files.exists("$dir/logs/app.log"))
        log.setUpDiskCache(dir)
        log.log("late")
        log.awaitPendingLogs()
        val text = Files.readText("$dir/logs/app.log")!!
        assertTrue(text.indexOf("early") in 0 until text.indexOf("late"))
        assertTrue(text.contains("App started"))
    }

    @Test
    fun `awaitPendingLogs waits for everything queued before`() = runBlocking {
        val log = antilog()
        log.setUpDiskCache(dir)
        repeat(500) { log.log("line $it") }
        log.awaitPendingLogs()
        val text = Files.readText("$dir/logs/app.log")!!
        assertTrue(text.contains("line 499"))
        assertEquals(500, text.lines().count { it.contains("| line ") })
    }

    @Test
    fun `file stays under the cap first 20 percent are dropped with a header`() = runBlocking {
        val log = antilog(maxLength = 20_000)
        log.setUpDiskCache(dir)
        repeat(1000) { log.log("message number $it") }
        log.awaitPendingLogs()
        val bytes = Files.readBytes("$dir/logs/app.log")
        assertTrue(bytes.size <= 20_000, "size ${bytes.size}")
        val text = bytes.decodeToString()
        assertTrue(text.contains("Dropped first"))
        assertFalse(text.contains("message number 0 "), "oldest line must be gone")
        assertTrue(text.contains("message number 999"))
        // Every line is whole (the partial line at the cut was dropped)
        assertTrue(text.lines().filter { it.contains("message number") }.all { it.endsWith(Regex("\\d+$").find(it)!!.value) })
        // Dropped ~20 %: well over half of the cap remains
        assertTrue(bytes.size > 12_000, "size ${bytes.size}")
    }

    @Test
    fun `getCache ends with an export marker and includes earlier sessions`() = runBlocking {
        val first = antilog()
        first.setUpDiskCache(dir)
        first.log("session one")
        first.awaitPendingLogs()
        val second = antilog()
        second.setUpDiskCache(dir)
        second.log("session two")
        val text = second.getCache().decodeToString()
        assertTrue(text.contains("session one") && text.contains("session two"))
        assertTrue(text.trimEnd().endsWith("------"), text.takeLast(80))
        assertTrue(text.contains("Exporting"))
    }

    @Test
    fun `container path is masked as tilde`() = runBlocking {
        SensitiveDataMask.registerContainer("/data/user/0/de.example/files", "/data/user/0/de.example/cache")
        assertEquals("opened ~/files/x.3mf and ~/cache/y", SensitiveDataMask.mask("opened /data/user/0/de.example/files/x.3mf and /data/user/0/de.example/cache/y"))
        assertEquals("~/files", SensitiveDataMask.mask("/data/data/de.example/files"))
        SensitiveDataMask.clear()
        SensitiveDataMask.registerContainer(
            "/var/mobile/Containers/Data/Application/ABC/Library/Application Support",
            "/var/mobile/Containers/Data/Application/ABC/Library/Caches",
        )
        assertEquals("~/Library/Caches/logs", SensitiveDataMask.mask("/private/var/mobile/Containers/Data/Application/ABC/Library/Caches/logs"))
        assertEquals("nothing here", SensitiveDataMask.mask("nothing here"))
    }

    @Test
    fun `masks are applied to messages and stack traces in the file`() = runBlocking {
        SensitiveDataMask.registerPath("/secret/place")
        val log = antilog()
        log.setUpDiskCache(dir)
        log.log("reading /secret/place/a.txt")
        log.log("boom", level = LogLevel.ERROR, t = IllegalStateException("bad /secret/place/b"))
        log.awaitPendingLogs()
        val text = Files.readText("$dir/logs/app.log")!!
        assertFalse(text.contains("/secret/place"))
        assertTrue(text.contains("~/a.txt"))
        assertTrue(text.contains("IllegalStateException: bad ~/b"))
    }

    @Test
    fun `exception filter drops cancellation nulls and repeats`() {
        val filter = ExceptionFilter()
        assertEquals(ExceptionFilter.Result.Drop, filter.filter(null))
        assertEquals(ExceptionFilter.Result.Drop, filter.filter(CancellationException("x")))
        assertEquals(ExceptionFilter.Result.Drop, filter.filter(IllegalStateException("wrapped", CancellationException("x"))))
        val real = IllegalArgumentException("real")
        assertEquals(ExceptionFilter.Result.Log, filter.filter(real))
        assertEquals(ExceptionFilter.Result.Drop, filter.filter(real))
    }

    @Test
    fun `warnings log the throwable without a stack errors with it cancellation never`() = runBlocking {
        val log = antilog()
        log.setUpDiskCache(dir)
        log.log("recovered", level = LogLevel.WARNING, t = IllegalStateException("w-problem", RuntimeException("root")))
        log.log("failed", level = LogLevel.ERROR, t = IllegalArgumentException("e-problem"))
        log.log("cancelled", level = LogLevel.WARNING, t = CancellationException("c-problem"))
        log.awaitPendingLogs()
        val text = Files.readText("$dir/logs/app.log")!!
        assertTrue(text.contains("IllegalStateException: w-problem"))
        assertTrue(text.contains("Caused by:") && text.contains("RuntimeException: root"))
        assertTrue(text.contains("IllegalArgumentException: e-problem"))
        assertFalse(text.contains("c-problem"))
        assertEquals(1, text.lines().count { it.contains("IllegalStateException: w-problem") })
    }
}
