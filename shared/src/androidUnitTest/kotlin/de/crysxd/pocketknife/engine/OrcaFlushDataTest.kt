package de.crysxd.pocketknife.engine

import de.crysxd.pocketknife.TestPaths
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The flush data the app writes for the engine are byte-identical to Orca's resources at the pinned tag (multi-color spec AC24). */
class OrcaFlushDataTest {
    private val dir = File("${TestPaths.REPO_ROOT}/native/OrcaSlicer/resources/flush")

    @Test
    fun `flush data equal Orca resources`() {
        // native/OrcaSlicer is a gitignored local clone (setup-orca.sh); CI has no Orca checkout, so the test is skipped there.
        assumeTrue("native/OrcaSlicer not checked out", dir.isDirectory)
        for ((name, content) in mapOf(
            "flush_data_standard.txt" to OrcaFlushData.STANDARD,
            "flush_data_dual_standard.txt" to OrcaFlushData.DUAL_STANDARD,
            "flush_data_dual_highflow.txt" to OrcaFlushData.DUAL_HIGHFLOW,
        )) {
            assertEquals(File(dir, name).readText(), content, name)
            assertEquals(content, OrcaResources.files.getValue("flush/$name"), name)
        }
    }
}
