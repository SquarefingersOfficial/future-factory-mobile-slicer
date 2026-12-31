package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.NativeBridge
import de.crysxd.pocketknife.engine.NativeResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Plates in the engine's 3MF exchange (multi-plate AC23 / AC24) over a fake bridge; the real engine is checked by `pk_threemf_plates_check`. */
class NativeThreeMfPlatesTest {
    private class FakeBridge(val manifest: String = "", val sidecar: String? = null) : NativeBridge {
        override val version = "fake"
        var plateText: String? = null

        override fun slice(workDir: String, modelPath: String?, configPath: String?, overrides: String?, outputPath: String, onProgress: (Int, String) -> Unit) =
            NativeResult(code = 0, error = null, printTimeSeconds = 0.0, filamentGrams = 0.0, filamentMillimetres = 0.0)

        override fun cancel() = Unit

        override fun load3mf(workDir: String, path: String, outDir: String, manifestPath: String): String? {
            Files.writeText(manifestPath, manifest)
            sidecar?.let { Files.writeText("$manifestPath.json", it) }
            return null
        }

        override fun export3mfPlate(workDir: String, platePath: String, configPath: String?, overrides: String?, outPath: String): String? {
            plateText = Files.readText(platePath)
            return null
        }
    }

    private fun line(name: String, x: Double, plate: Int?) =
        listOf(name, "/o/$name.stl", x, 20.0, 0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 1.0).joinToString("\t") + (plate?.let { "\t$it" } ?: "")

    @Test
    fun importReportsPlateOfEachObjectAndThePlateNames() {
        val bridge = FakeBridge(
            manifest = listOf(line("A", 10.0, 0), line("B", 30.0, 1), line("C", 50.0, 1)).joinToString("\n"),
            sidecar = """{"source":"orca","plates":["Front","","Back"],"objects":[],"filaments":[]}""",
        )
        val file = NativeThreeMf(bridge = bridge, workDir = TestFiles.newDir()).load(path = "x.3mf", outDir = TestFiles.newDir())
        assertEquals(listOf(0, 1, 1), file.objects.map { it.plate })
        assertEquals(listOf(30.0, 50.0), file.objects.drop(1).map { it.transform.position[0] })
        assertEquals(listOf("Front", "", "Back"), file.plateNames)
    }

    @Test
    fun aFileWithoutPlateDataIsOnePlate() {
        val bridge = FakeBridge(manifest = line("A", 10.0, 0), sidecar = """{"source":"prusa","plates":[],"objects":[],"filaments":[]}""")
        val file = NativeThreeMf(bridge = bridge, workDir = TestFiles.newDir()).load(path = "x.3mf", outDir = TestFiles.newDir())
        assertEquals(listOf(0), file.objects.map { it.plate })
        assertEquals(emptyList(), file.plateNames)
    }

    @Test
    fun anOlderEngineWithoutThePlateColumnPutsEverythingOnPlateZero() {
        val bridge = FakeBridge(manifest = line("A", 10.0, null))
        val file = NativeThreeMf(bridge = bridge, workDir = TestFiles.newDir()).load(path = "x.3mf", outDir = TestFiles.newDir())
        assertEquals(listOf(0), file.objects.map { it.plate })
        assertEquals(emptyList(), file.plateNames)
    }

    @Test
    fun exportSendsPlateNamesAndPerInstancePlates() {
        val bridge = FakeBridge()
        val dir = TestFiles.newDir()
        val config = "$dir/config.json".also { Files.writeText(it, "{}") }
        NativeThreeMf(bridge = bridge, workDir = dir).export(
            objects = listOf(
                ExportObject(name = "A", meshPath = "/o/a.stl", transform = Transform(position = listOf(1.0, 2.0, 3.0))),
                ExportObject(name = "B", meshPath = "/o/b.stl", transform = Transform(position = listOf(4.0, 5.0, 6.0)), plate = 2),
                ExportObject(name = "B", meshPath = "/o/b.stl", transform = Transform(position = listOf(7.0, 8.0, 9.0)), cloneGroup = "g", plate = 1),
                ExportObject(name = "B", meshPath = "/o/b.stl", transform = Transform(position = listOf(7.0, 8.0, 9.0)), cloneGroup = "g", plate = 2),
            ),
            configPath = config,
            outPath = "$dir/out.3mf",
            plateNames = listOf("One", "Two", "Three"),
        )
        val text = bridge.plateText!!
        assertEquals(true, text.contains(""""plate_names":["One","Two","Three"]"""), text)
        // Plate 0 is the default: the key is left out; the clone group's two instances carry plates 1 and 2.
        assertEquals(2, Regex(""""plate":2""").findAll(text).count(), text)
        assertEquals(1, Regex(""""plate":1""").findAll(text).count(), text)
    }

    @Test
    fun exportWithoutPlateNamesLeavesTheKeysOut() {
        val bridge = FakeBridge()
        val dir = TestFiles.newDir()
        val config = "$dir/config.json".also { Files.writeText(it, "{}") }
        NativeThreeMf(bridge = bridge, workDir = dir).export(
            objects = listOf(ExportObject(name = "A", meshPath = "/o/a.stl", transform = Transform())),
            configPath = config,
            outPath = "$dir/out.3mf",
        )
        assertNull(Regex("plate").find(bridge.plateText!!.replace("\"mesh\"", "")), bridge.plateText)
    }
}
