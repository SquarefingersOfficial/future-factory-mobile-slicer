package de.crysxd.pocketknife.canvas

import io.github.aakira.napier.LogLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasLogTest {
    private var now = 10_000L
    private val lines = mutableListOf<Pair<LogLevel, String>>()
    private val log = CanvasLog(maxPerSecond = 3, clock = { now }, sink = { level, message -> lines += level to message })

    @Test
    fun levelCodesMapToNapierLevels() {
        assertEquals(LogLevel.DEBUG, CanvasLog.levelOf("d"))
        assertEquals(LogLevel.INFO, CanvasLog.levelOf("i"))
        assertEquals(LogLevel.WARNING, CanvasLog.levelOf("w"))
        assertEquals(LogLevel.ERROR, CanvasLog.levelOf("e"))
        assertEquals(LogLevel.DEBUG, CanvasLog.levelOf("?"))
    }

    @Test
    fun consoleMessagesAreLoggedAtTheirLevel() {
        assertTrue(log.handle("""log|{"level":"w","text":"texture missing"}"""))
        assertTrue(log.handle("""log|{"level":"e","text":"Uncaught TypeError: x is undefined (main.js:12:3)"}"""))
        assertEquals(
            listOf(LogLevel.WARNING to "texture missing", LogLevel.ERROR to "Uncaught TypeError: x is undefined (main.js:12:3)"),
            lines,
        )
    }

    @Test
    fun otherCanvasMessagesAreNotHandled() {
        assertFalse(log.handle("ready|"))
        assertFalse(log.handle("""error|{"message":"x"}"""))
        assertTrue(lines.isEmpty())
    }

    @Test
    fun brokenConsoleMessageIsReportedNotThrown() {
        assertTrue(log.handle("log|{nope"))
        assertEquals(LogLevel.WARNING, lines.single().first)
    }

    @Test
    fun floodIsLimitedAndTheDroppedCountIsReportedInTheNextSecond() {
        repeat(50) { log.log(LogLevel.ERROR, "render failed $it") }
        assertEquals(3, lines.size)
        now += 1_000
        log.log(LogLevel.INFO, "later")
        assertEquals(listOf("render failed 0", "render failed 1", "render failed 2", "47 console messages dropped", "later"), lines.map { it.second })
        assertEquals(LogLevel.WARNING, lines[3].first)
    }

    @Test
    fun quietSecondsDoNotAddDroppedLines() {
        log.log(LogLevel.INFO, "a")
        now += 5_000
        log.log(LogLevel.INFO, "b")
        assertEquals(listOf("a", "b"), lines.map { it.second })
    }
}
