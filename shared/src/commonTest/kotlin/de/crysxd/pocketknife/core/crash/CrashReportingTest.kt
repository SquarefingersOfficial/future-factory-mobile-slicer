package de.crysxd.pocketknife.core.crash

import de.crysxd.pocketknife.TestPaths
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.ReportFiles
import de.crysxd.pocketknife.core.logging.SensitiveDataMask
import io.github.aakira.napier.LogLevel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** App-settings AC10 (toggle and build type decide whether Sentry starts), bug-reports crash files, breadcrumbs. */
class CrashReportingTest {
    private val filesDir = "${TestPaths.REPO_ROOT}/shared/build/test-crash/${kotlin.random.Random.nextLong(0, Long.MAX_VALUE).toString(36)}/files"

    @AfterTest
    fun tearDown() {
        SensitiveDataMask.clear()
        Files.deleteRecursively(filesDir.substringBeforeLast('/'))
    }

    private fun plan(releaseBuild: Boolean = true, enabled: Boolean = true, dsn: String = FAKE_DSN) =
        CrashReporting.plan(releaseBuild = releaseBuild, enabled = enabled, dsn = dsn, appVersion = "0.1", engineVersion = { "OrcaSlicer 2.5.0" })

    @Test
    fun `AC10 release build with the toggle on starts Sentry`() {
        val plan = assertNotNull(plan())
        assertEquals(FAKE_DSN, plan.dsn)
        assertEquals("production", plan.environment)
    }

    @Test
    fun `AC10 toggle off keeps Sentry off`() = assertNull(plan(enabled = false))

    @Test
    fun `AC10 debug builds never start Sentry even with the toggle on`() = assertNull(plan(releaseBuild = false))

    @Test
    fun `a blank DSN keeps Sentry off`() = assertNull(plan(dsn = " "))

    @Test
    fun `the engine version is not read when Sentry stays off`() {
        var read = false
        CrashReporting.plan(releaseBuild = false, enabled = true, dsn = FAKE_DSN, appVersion = "0.1", engineVersion = { read = true; "x" })
        assertFalse(read)
    }

    @Test
    fun `release name is app version plus engine version`() {
        assertEquals("de.crysxd.pocketknife@0.1+orca.2.5.0", plan()!!.releaseName)
        assertEquals("de.crysxd.pocketknife@1.2.3+orca.unknown", CrashReporting.releaseName(appVersion = "1.2.3", engineVersion = ""))
        assertEquals("de.crysxd.pocketknife@1.0+orca.2.5.0-beta-1", CrashReporting.releaseName(appVersion = "1.0", engineVersion = "OrcaSlicer 2.5.0 beta 1"))
    }

    private fun recorder(clock: () -> Long = { 1_795_097_000_000L }) =
        CrashRecorder(filesDir = filesDir, appVersion = "0.1", platformName = "Android 16", engineVersion = { "OrcaSlicer 2.5.0" }, clock = clock)

    @Test
    fun `a crash writes last-crash txt with header and stack and the container path masked`() {
        SensitiveDataMask.registerPath(path = "/data/user/0/de.crysxd.pocketknife")
        recorder().recordCrash(IllegalStateException("cannot open /data/user/0/de.crysxd.pocketknife/files/x.stl"), threadName = "main")
        val text = assertNotNull(Files.readText(ReportFiles.lastCrash(filesDir)))
        assertTrue(text.startsWith("Future Factory Mobile Slicer Crash\nTime: 2026-11-"), text)
        assertTrue(text.contains("Z\nApp: 0.1 on Android 16\nEngine: OrcaSlicer 2.5.0\nThread: main\n"), text)
        assertTrue(text.contains("IllegalStateException: cannot open ~/files/x.stl"), text)
        assertFalse(text.contains("/data/user/0"), text)
    }

    @Test
    fun `a second crash replaces the file`() {
        recorder().recordCrash(IllegalStateException("first"), threadName = "main")
        recorder().recordCrash(IllegalStateException("second"), threadName = "main")
        val text = Files.readText(ReportFiles.lastCrash(filesDir))!!
        assertTrue(text.contains("second") && !text.contains("first"))
    }

    @Test
    fun `an ANR trace is written once per exit and masked`() {
        SensitiveDataMask.registerPath(path = "/data/user/0/de.crysxd.pocketknife")
        val recorder = recorder()
        assertTrue(recorder.recordAnr(trace = "\"main\" at /data/user/0/de.crysxd.pocketknife/x", exitTimestamp = 77))
        assertFalse(recorder.recordAnr(trace = "again", exitTimestamp = 77))
        val text = Files.readText(ReportFiles.lastAnr(filesDir))!!
        assertTrue(text.startsWith("Future Factory Mobile Slicer ANR\n"), text)
        assertTrue(text.contains("ExitTimestamp: 77") && text.contains("\"main\" at ~/x"), text)
        assertTrue(recorder.recordAnr(trace = "newer", exitTimestamp = 78))
    }

    @Test
    fun `writing the crash file never throws`() {
        // filesDir below an existing regular file: mkdirs fails
        val blocker = "$filesDir-blocker"
        Files.mkdirs(blocker.substringBeforeLast('/'))
        Files.writeText(blocker, "x")
        CrashRecorder(filesDir = blocker, appVersion = "0.1", platformName = "p").recordCrash(IllegalStateException("x"), threadName = "t")
    }

    private class Recording : BreadcrumbSink {
        val items = mutableListOf<Triple<String, String, String>>()
        override fun add(level: String, category: String, message: String) {
            items += Triple(level, category, message)
        }
    }

    @Test
    fun `breadcrumbs carry info and above and with paths masked`() {
        SensitiveDataMask.registerPath(path = "/data/user/0/de.crysxd.pocketknife")
        val sink = Recording()
        val log = BreadcrumbAntiLog(sink)
        assertFalse(log.isEnable(LogLevel.DEBUG, "EditorViewModel"))
        log.performLog(LogLevel.DEBUG, "EditorViewModel", null, "noisy")
        assertTrue(sink.items.isEmpty(), "Napier hands debug lines to every antilog; this one must drop them itself")
        assertTrue(log.isEnable(LogLevel.INFO, "EditorViewModel"))
        log.performLog(LogLevel.WARNING, "EditorViewModel", null, "Export failed at /data/user/0/de.crysxd.pocketknife/cache/a.gcode and /sdcard/Download/b.gcode")
        assertEquals(Triple("warning", "EditorViewModel", "Export failed at ~/cache/a.gcode and …/b.gcode"), sink.items.single())
    }

    @Test
    fun `breadcrumbs of the project and import areas drop the message`() {
        val sink = Recording()
        val log = BreadcrumbAntiLog(sink)
        log.performLog(LogLevel.INFO, "ProjectRepository", null, "Saved project Benchy for Ender")
        log.performLog(LogLevel.INFO, "ProfileImportViewModel", null, "Imported Voron.json")
        log.performLog(LogLevel.INFO, "EditorViewModel", null, "Slice started")
        assertEquals(listOf("", "", "Slice started"), sink.items.map { it.third })
        assertEquals("ProjectRepository", sink.items.first().second)
    }

    @Test
    fun `breadcrumbs name an exception type but never its message`() {
        val sink = Recording()
        BreadcrumbAntiLog(sink).performLog(LogLevel.ERROR, "Engine", IllegalStateException("secret user text"), "Slice failed")
        assertEquals(Triple("error", "Engine", "Slice failed | IllegalStateException"), sink.items.single())
    }

    private companion object {
        const val FAKE_DSN = "https://key@o0.ingest.de.sentry.io/0"
    }
}
