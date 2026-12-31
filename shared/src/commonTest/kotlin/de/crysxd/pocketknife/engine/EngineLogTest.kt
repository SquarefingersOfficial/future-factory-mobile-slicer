package de.crysxd.pocketknife.engine

import de.crysxd.pocketknife.core.logging.SensitiveDataMask
import io.github.aakira.napier.LogLevel
import kotlinx.coroutines.Dispatchers
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class EngineLogTest {

    @AfterTest
    fun reset() = SensitiveDataMask.clear()

    @Test
    fun nativeLevelsMapToNapierLevels() {
        assertEquals(LogLevel.DEBUG, EngineLog.levelOf(0))
        assertEquals(LogLevel.INFO, EngineLog.levelOf(1))
        assertEquals(LogLevel.WARNING, EngineLog.levelOf(2))
        assertEquals(LogLevel.ERROR, EngineLog.levelOf(3))
        assertEquals(LogLevel.ERROR, EngineLog.levelOf(9))
    }

    @Test
    fun containerPathIsMaskedAndForeignPathsReducedToTheFileName() {
        SensitiveDataMask.registerContainer("/data/user/0/de.crysxd.pocketknife/files", "/data/user/0/de.crysxd.pocketknife/cache")
        assertEquals(
            "Failed to open ~/files/orca/model.stl and …/other.3mf (disk full)",
            EngineLog.sanitize("Failed to open /data/user/0/de.crysxd.pocketknife/files/orca/model.stl and /Users/someone/Documents/other.3mf (disk full)"),
        )
    }

    @Test
    fun urlsAndSingleSegmentsStayAndMultilineTextBecomesOneLine() {
        assertEquals("GET https://host.test/assets/web/main.js failed", EngineLog.sanitize("GET https://host.test/assets/web/main.js failed"))
        assertEquals("a | b | see /tmp", EngineLog.sanitize("a\n b\n\nsee /tmp"))
    }

    @Test
    fun engineInstallsItsLogListenerOnTheBridge() {
        val bridge = object : NativeBridge {
            var listener: ((Int, String) -> Unit)? = null
            override val version = "fake"
            override fun slice(workDir: String, modelPath: String?, configPath: String?, overrides: String?, outputPath: String, onProgress: (Int, String) -> Unit) =
                NativeResult(0, null, 0.0, 0.0, 0.0)
            override fun cancel() = Unit
            override fun setLogListener(listener: ((level: Int, message: String) -> Unit)?) {
                this.listener = listener
            }
        }
        NativeSlicingEngine(bridge = bridge, workDir = "/work", dispatcher = Dispatchers.Default)
        assertNotNull(bridge.listener)
        bridge.listener!!.invoke(2, "warning from the engine")
    }
}
