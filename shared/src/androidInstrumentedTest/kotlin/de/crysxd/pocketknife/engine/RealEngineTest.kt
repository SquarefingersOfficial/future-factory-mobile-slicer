package de.crysxd.pocketknife.engine

import androidx.test.platform.app.InstrumentationRegistry
import de.crysxd.pocketknife.core.AndroidLibraryAssets
import de.crysxd.pocketknife.core.AndroidPlatform
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.profiles.ProjectProfiles
import de.crysxd.pocketknife.profiles.runFilamentEngineScenarios
import de.crysxd.pocketknife.profiles.runPlateEngineScenarios
import de.crysxd.pocketknife.profiles.runPrintEngineScenarios
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.store.FilamentRepository
import de.crysxd.pocketknife.profiles.store.PrintProfileRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import de.crysxd.pocketknife.feature.project.ExportObject
import de.crysxd.pocketknife.feature.project.GcodeThreeMfRequest
import de.crysxd.pocketknife.feature.project.NativeGcodeThreeMf
import de.crysxd.pocketknife.feature.project.NativeThreeMf
import de.crysxd.pocketknife.feature.project.ThreeMfException
import de.crysxd.pocketknife.feature.project.Transform
import org.junit.Test
import java.io.File
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val VORON_350 = LibraryRef(LibraryKind.Machine, "Voron", "Voron 2.4 350 0.4 nozzle")

/** Runs the real libslic3r engine on the device/emulator: ./gradlew :shared:connectedDebugAndroidTest */
class RealEngineTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val platform = AndroidPlatform(context)
    private val engine = NativeSlicingEngine(bridge = platform.nativeBridge, workDir = platform.filesDir + "/orca", dispatcher = Dispatchers.IO)

    @Test
    fun slicesTestCubeWithStats() = runBlocking {
        val out = File(context.cacheDir, "test-cube.gcode")
        val events = withTimeout(2.minutes) {
            engine.slice(
                SliceRequest(
                    configPath = null,
                    overrides = mapOf("filament_density" to "1.24"),
                    outputPath = out.absolutePath,
                ),
            ).toList()
        }
        val done = events.last() as SliceEvent.Completed
        assertTrue(events.any { it is SliceEvent.Progress }, "progress events")
        assertTrue(out.length() > 10_000, "gcode written")
        assertTrue(done.printTime > 1.minutes, "print time ${done.printTime}")
        assertTrue(done.filamentGrams in 1.0..20.0, "filament ${done.filamentGrams} g")
        assertTrue(done.filamentMillimetres > 100, "filament ${done.filamentMillimetres} mm")
    }

    // gcode-thumbnails.md AC1 / AC2: the canvas picture reaches the G-code the right way up (red top half, blue bottom half), PNG and JPG
    @Test
    fun thumbnailsKeepTheirOrientation() = runBlocking {
        val dir = File(context.cacheDir, "thumbs-orientation").apply { deleteRecursively(); mkdirs() }
        for (size in listOf(48, 64)) {
            val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
            for (y in 0 until size) for (x in 0 until size) bitmap.setPixel(x, y, if (y < size / 2) android.graphics.Color.RED else android.graphics.Color.BLUE)
            File(dir, "${size}x$size.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        val out = File(context.cacheDir, "thumbs-orientation.gcode")
        withTimeout(2.minutes) {
            engine.slice(
                SliceRequest(
                    configPath = null,
                    overrides = mapOf("pk_thumbnail_dir" to dir.absolutePath, "thumbnails" to "48x48/PNG,64x64/JPG"),
                    outputPath = out.absolutePath,
                ),
            ).toList()
        }
        val lines = out.bufferedReader().useLines { it.take(5_000).toList() }
        for ((tag, size) in listOf("thumbnail" to 48, "thumbnail_JPG" to 64)) {
            val begin = lines.indexOfFirst { it.startsWith("; $tag begin ${size}x$size ") }
            assertTrue(begin >= 0, "$tag ${size}x$size missing")
            val end = lines.drop(begin).indexOfFirst { it.startsWith("; $tag end") } + begin
            val bytes = android.util.Base64.decode(lines.subList(begin + 1, end).joinToString("") { it.removePrefix(";").trim() }, android.util.Base64.DEFAULT)
            val picture = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            val top = picture.getPixel(size / 2, 2)
            val bottom = picture.getPixel(size / 2, size - 3)
            assertTrue(android.graphics.Color.red(top) > 200 && android.graphics.Color.blue(top) < 60, "$tag: top should be red, is #${Integer.toHexString(top)}")
            assertTrue(android.graphics.Color.blue(bottom) > 200 && android.graphics.Color.red(bottom) < 60, "$tag: bottom should be blue, is #${Integer.toHexString(bottom)}")
        }
    }

    @Test
    fun invalidOverrideIsConfigFailure() = runBlocking {
        val failure = runCatching {
            engine.slice(SliceRequest(configPath = null, overrides = mapOf("no_such_key" to "1"), outputPath = File(context.cacheDir, "x.gcode").absolutePath)).toList()
        }.exceptionOrNull()
        assertTrue(failure is SliceFailure && failure.kind == SliceFailure.Kind.Config, "got $failure")
    }

    @Test
    fun cancelStopsSlice() = runBlocking {
        // Big bed + fine layers so the slice takes long enough to cancel
        val job = launch(Dispatchers.IO) {
            engine.slice(
                SliceRequest(
                    configPath = null,
                    overrides = mapOf("layer_height" to "0.04", "initial_layer_print_height" to "0.04", "sparse_infill_density" to "100%"),
                    outputPath = File(context.cacheDir, "cancel.gcode").absolutePath,
                ),
            ).filterIsInstance<SliceEvent.Completed>().first()
        }
        kotlinx.coroutines.delay(300)
        val start = System.currentTimeMillis()
        job.cancel()
        withTimeout(10.seconds) { job.join() }
        assertTrue(System.currentTimeMillis() - start < 10_000)
        // A new slice must still work after a cancel
        slicesTestCubeWithStats()
    }

    /** Imports a 3MF and slices its objects at their own positions (the engine no longer slices a 3MF path directly). */
    private fun sliceThreeMf(threeMf: NativeThreeMf, path: String, outDir: File, gcode: File) = runBlocking {
        outDir.mkdirs()
        val plate = Plate(
            threeMf.import(path, outDir.absolutePath).map {
                PlateObject(it.name, it.meshPath, emptyMap(), listOf(PlateInstance(listOf(it.transform.position[0], it.transform.position[1], 0.0), it.transform.rotation, it.transform.scale)))
            },
        )
        engine.slice(SliceRequest(configPath = null, overrides = emptyMap(), outputPath = gcode.absolutePath, plate = plate)).toList()
    }

    private fun writeCubeStl(file: File, size: Double) {
        val v = listOf(
            doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(size, 0.0, 0.0), doubleArrayOf(size, size, 0.0), doubleArrayOf(0.0, size, 0.0),
            doubleArrayOf(0.0, 0.0, size), doubleArrayOf(size, 0.0, size), doubleArrayOf(size, size, size), doubleArrayOf(0.0, size, size),
        )
        val tris = listOf(
            intArrayOf(0, 2, 1), intArrayOf(0, 3, 2), intArrayOf(4, 5, 6), intArrayOf(4, 6, 7),
            intArrayOf(0, 1, 5), intArrayOf(0, 5, 4), intArrayOf(1, 2, 6), intArrayOf(1, 6, 5),
            intArrayOf(2, 3, 7), intArrayOf(2, 7, 6), intArrayOf(3, 0, 4), intArrayOf(3, 4, 7),
        )
        file.writeText(
            buildString {
                append("solid cube\n")
                tris.forEach { t ->
                    append("facet normal 0 0 0\nouter loop\n")
                    t.forEach { i -> append("vertex ${v[i][0]} ${v[i][1]} ${v[i][2]}\n") }
                    append("endloop\nendfacet\n")
                }
                append("endsolid cube\n")
            },
        )
    }

    @Test
    fun threeMfRoundTrip() {
        val threeMf = NativeThreeMf(bridge = platform.nativeBridge, workDir = platform.filesDir + "/orca")
        val dir = File(context.cacheDir, "3mf-test").apply { deleteRecursively(); mkdirs() }
        val a = File(dir, "a.stl").also { writeCubeStl(it, 20.0) }
        val b = File(dir, "b.stl").also { writeCubeStl(it, 10.0) }
        val out = File(dir, "out.3mf")
        threeMf.export(
            objects = listOf(
                ExportObject("Alpha", a.absolutePath, Transform(position = listOf(50.0, 60.0, 10.0))),
                ExportObject("Beta", b.absolutePath, Transform(position = listOf(100.0, 90.0, 5.0), rotation = listOf(0.0, 0.0, 90.0), scale = listOf(2.0, 2.0, 2.0))),
            ),
            configPath = File(dir, "config.json").also { it.writeText("""{"layer_height":"0.16"}""") }.absolutePath,
            outPath = out.absolutePath,
        )
        assertTrue(out.length() > 500, "3mf written")
        val imported = threeMf.import(out.absolutePath, File(dir, "in").absolutePath)
        assertTrue(imported.size == 2, "objects ${imported.size}")
        val beta = imported.first { it.name == "Beta" }
        assertTrue(File(beta.meshPath).length() > 100, "stl written")
        assertTrue(beta.transform.scale.all { kotlin.math.abs(it - 2.0) < 1e-6 }, "scale ${beta.transform.scale}")
        assertTrue(kotlin.math.abs(beta.transform.rotation[2] - 90.0) < 1e-3, "rotation ${beta.transform.rotation}")
        // Orca re-centres meshes on their bbox, so the origin moves to the world position of the cube's centre:
        // (100, 90, 5) + rotZ(90) * 2 * (5, 5, 5) = (90, 100, 15). Same geometry on the plate.
        val expected = listOf(90.0, 100.0, 15.0)
        assertTrue(beta.transform.position.zip(expected).all { (a, e) -> kotlin.math.abs(a - e) < 1e-3 }, "position ${beta.transform.position}")
        val gcode = File(dir, "o.gcode")
        sliceThreeMf(threeMf = threeMf, path = out.absolutePath, outDir = File(dir, "again"), gcode = gcode)
        assertTrue(gcode.length() > 1000, "exported 3mf slices")
    }

    @Test
    fun threeMfPlatesRoundTrip() {
        val threeMf = NativeThreeMf(bridge = platform.nativeBridge, workDir = platform.filesDir + "/orca")
        val dir = File(context.cacheDir, "3mf-plates-test").apply { deleteRecursively(); mkdirs() }
        val cube = File(dir, "cube.stl").also { writeCubeStl(it, 20.0) }
        val out = File(dir, "plates.3mf")
        // writeCubeStl: cube from the origin, Orca re-centres it on export: plate-local origin = position + (10, 10, 10).
        threeMf.export(
            objects = listOf(
                ExportObject("A", cube.absolutePath, Transform(position = listOf(100.0, 90.0, 0.0))),
                ExportObject("B", cube.absolutePath, Transform(position = listOf(50.0, 60.0, 0.0)), plate = 1),
            ),
            configPath = File(dir, "config.json").also { it.writeText("""{"layer_height":"0.16"}""") }.absolutePath,
            outPath = out.absolutePath,
            plateNames = listOf("First", "Second", "Third"),
        )
        val file = threeMf.load(out.absolutePath, File(dir, "in").absolutePath)
        assertTrue(file.plateNames == listOf("First", "Second", "Third"), "plate names ${file.plateNames}")
        val a = file.objects.first { it.name == "A" }
        val b = file.objects.first { it.name == "B" }
        assertTrue(a.plate == 0 && b.plate == 1, "plates ${a.plate} ${b.plate}")
        assertTrue(kotlin.math.abs(b.transform.position[0] - 60.0) < 1e-3 && kotlin.math.abs(b.transform.position[1] - 70.0) < 1e-3, "plate-local ${b.transform.position}")
    }

    @Test
    fun badThreeMfIsUnreadable() {
        val threeMf = NativeThreeMf(bridge = platform.nativeBridge, workDir = platform.filesDir + "/orca")
        val bad = File(context.cacheDir, "bad.3mf").apply { writeText("not a zip") }
        val failure = runCatching { threeMf.import(bad.absolutePath, File(context.cacheDir, "bad-out").absolutePath) }.exceptionOrNull()
        assertTrue(failure is ThreeMfException, "got $failure")
    }

    // ---- real library configs through the engine -------------------------------------------

    private class Fixture(root: File, val library: Library) {
        private val preferences = InMemoryPreferences()
        private var now = 1L
        private val clock: () -> Long = { now++ }
        val printers = PrinterRepository(filesDir = root.absolutePath, library = library, preferences = preferences, clock = clock)
        val filaments = FilamentRepository(filesDir = root.absolutePath, library = library, preferences = preferences, clock = clock, printers = printers)
        val prints = PrintProfileRepository(filesDir = root.absolutePath, library = library, preferences = preferences, clock = clock, printers = printers)
        val profiles = ProjectProfiles(
            printers = printers,
            filaments = filaments,
            prints = prints,
            library = library,
            configDir = File(root, "engine").absolutePath,
        )
    }

    private fun fixture(name: String): Fixture {
        val root = File(context.cacheDir, "m3-$name").apply { deleteRecursively(); mkdirs() }
        val library = Library(AndroidLibraryAssets(InstrumentationRegistry.getInstrumentation().context.assets))
        return Fixture(root, library)
    }

    private fun sliceCube(configPath: String, out: File, overrides: Map<String, String> = emptyMap()): SliceEvent.Completed = runBlocking {
        withTimeout(3.minutes) {
            engine.slice(SliceRequest(configPath = configPath, overrides = overrides, outputPath = out.absolutePath)).toList()
        }.last() as SliceEvent.Completed
    }

    @Test
    fun slicesLibraryPrinterConfig() = runBlocking {
        val f = fixture("voron")
        f.printers.createFromLibrary(VORON_350).getOrThrow()
        val set = f.profiles.newProjectProfiles().getOrThrow()
        val assembled = f.profiles.assemble(f.profiles.resolve(set).getOrThrow()).getOrThrow()
        val out = File(context.cacheDir, "m3-voron.gcode")
        val done = sliceCube(assembled.path, out)
        val gcode = out.readText()
        assertTrue(done.filamentGrams > 0.5 && done.filamentMillimetres > 100 && done.printTime > 1.minutes, "stats $done")
        assertTrue(gcode.contains("; layer_height = 0.2"), "layer height from the print profile")
        assertTrue(gcode.contains("; printable_height = 325"), "bed from the printer profile")
        assertTrue(gcode.contains("; filament_type = PLA"), "filament from the filament profile")
        assertTrue(gcode.contains("; printer_model = Voron 2.4 350"), "printer model from the printer profile")
    }

    @Test
    fun exportsThreeMfWithAssembledConfig() = runBlocking {
        val f = fixture("export")
        f.printers.createFromLibrary(VORON_350).getOrThrow()
        val assembled = f.profiles.assemble(f.profiles.resolve(f.profiles.newProjectProfiles().getOrThrow()).getOrThrow()).getOrThrow()
        val dir = File(context.cacheDir, "x3mf-export").apply { deleteRecursively(); mkdirs() }
        val stl = File(dir, "a.stl").also { writeCubeStl(it, 20.0) }
        val out = File(dir, "out.3mf")
        val threeMf = NativeThreeMf(bridge = platform.nativeBridge, workDir = platform.filesDir + "/orca")
        threeMf.export(listOf(ExportObject("Alpha", stl.absolutePath, Transform(position = listOf(100.0, 100.0, 10.0)))), assembled.path, out.absolutePath)
        val settings = java.util.zip.ZipFile(out).use { zip ->
            zip.getInputStream(zip.getEntry("Metadata/project_settings.config")).readBytes().decodeToString()
        }
        assertTrue(settings.contains("\"printable_height\": \"325\""), "printer config in the 3MF: ${settings.take(300)}")
        assertTrue(settings.contains("\"layer_height\": \"0.2\""), "print config in the 3MF")
        // The exported 3MF slices again.
        val gcode = File(dir, "o.gcode")
        sliceThreeMf(threeMf = threeMf, path = out.absolutePath, outDir = File(dir, "again"), gcode = gcode)
        assertTrue(gcode.length() > 1000)
    }

    /** The fixture printers (shared/src/commonTest/resources/orca-flattened): vendor, variant name. */
    private val vendorSamples = listOf(
        "BBL" to "Bambu Lab P2S 0.4 nozzle",
        "Creality" to "Creality Ender-3 V3 SE 0.4 nozzle",
        "Creality" to "Creality K1C 0.4 nozzle",
        "Creality" to "Creality Sermoon D3 Pro 0.4 nozzle",
        "Elegoo" to "Elegoo Neptune 3 Max 0.4 nozzle",
        "Flashforge" to "Flashforge Guider 2s 0.4 nozzle",
        "Goofoo" to "Goofoo Velo+ Tool 0.4",
        "Prusa" to "Prusa MK4 0.4 nozzle",
        "Qidi" to "Qidi X-Max 4 0.4 nozzle",
        "SeeMeCNC" to "SeeMeCNC RostockMAX v3.2 0.4 nozzle",
        "Voron" to "Voron 2.4 350 0.4 nozzle",
        "WonderMaker" to "WonderMaker ZR Ultra S 0.4 nozzle",
    )

    /** AC26: a G-code placeholder error carries the config key. */
    @Test
    fun gcodeErrorCarriesConfigKey() {
        val failure = runCatching {
            runBlocking {
                engine.slice(
                    SliceRequest(
                        configPath = null,
                        overrides = mapOf("machine_start_gcode" to "G28\\n;{layer_nm}\\nG1 Z5"),
                        outputPath = File(context.cacheDir, "gcode-error.gcode").absolutePath,
                    ),
                ).toList()
            }
        }.exceptionOrNull()
        android.util.Log.i("PK_GCODE_ERROR", "got $failure key=${(failure as? SliceFailure)?.configKey} message=${failure?.message}")
        assertTrue(failure is SliceFailure && failure.kind == SliceFailure.Kind.Gcode, "got $failure")
        assertTrue(failure.configKey == "machine_start_gcode", "key ${failure.configKey}")
        assertTrue(failure.message.orEmpty().contains("layer_nm"), "message ${failure.message}")
        // The engine still works afterwards.
        runBlocking { slicesTestCubeWithStats() }
    }

    /** Carry-over (h): the BBL flag replaces the G92 E0 shim; compares the P2S G-code with and without it (log tag PK_BBL). */
    @Test
    fun bblFlagSlicesAndChangesGcodeHeader() = runBlocking {
        val f = fixture("bbl")
        f.printers.createFromLibrary(LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab P2S 0.4 nozzle")).getOrThrow()
        val resolved = f.profiles.resolve(f.profiles.newProjectProfiles().getOrThrow()).getOrThrow()
        val assembled = f.profiles.assemble(resolved).getOrThrow()
        assertTrue(assembled.overrides.isNotEmpty(), "BBL override set")
        val withFlag = File(context.cacheDir, "bbl-with.gcode")
        sliceCube(assembled.path, withFlag, assembled.overrides)
        // Without the flag Orca's validation rejects relative E without G92 E0 (the old shim's reason).
        val failure = runCatching { sliceCube(assembled.path, File(context.cacheDir, "bbl-without.gcode")) }.exceptionOrNull()
        val withLines = withFlag.readLines()
        // The old behaviour: no flag, the missing G92 E0 added to layer_change_gcode by the (deleted) shim.
        val layer = resolved.printer["layer_change_gcode"].orEmpty()
        val shimmed = File(context.cacheDir, "bbl-shim.gcode")
        sliceCube(assembled.path, shimmed, mapOf("layer_change_gcode" to layer + "\\nG92 E0"))
        val shimLines = shimmed.readLines()
        val onlyWith = withLines.filter { it !in shimLines.toSet() && !it.startsWith("; generated by") }
        val onlyShim = shimLines.filter { it !in withLines.toSet() && !it.startsWith("; generated by") }
        android.util.Log.i("PK_BBL", "without flag: $failure")
        android.util.Log.i("PK_BBL", "lines with flag ${withLines.size}, with shim ${shimLines.size}; only with flag ${onlyWith.size}, only with shim ${onlyShim.size}")
        android.util.Log.i("PK_BBL", "only with flag (first 40):\n" + onlyWith.take(40).joinToString("\n"))
        android.util.Log.i("PK_BBL", "only with shim (first 40):\n" + onlyShim.take(40).joinToString("\n"))
        assertTrue(failure is SliceFailure, "without the flag the slice fails validation: $failure")
    }

    /** The sliced plate file (`.gcode.3mf`) for a Bambu printer has Orca's layout (java.util.zip; no common inflate). */
    @Test
    fun gcode3mfHasOrcaLayout() = runBlocking {
        val f = fixture("gcode3mf")
        f.printers.createFromLibrary(LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab P2S 0.4 nozzle")).getOrThrow()
        val resolved = f.profiles.resolve(f.profiles.newProjectProfiles().getOrThrow()).getOrThrow()
        val assembled = f.profiles.assemble(resolved).getOrThrow()
        val dir = File(context.cacheDir, "gcode3mf").apply { deleteRecursively(); mkdirs() }
        val stl = File(dir, "cube.stl").also { writeCubeStl(it, 20.0) }
        val plate = Plate(listOf(PlateObject("Cube", stl.absolutePath, emptyMap(), listOf(PlateInstance(position = listOf(128.0, 128.0, 10.0))))))
        val gcode = File(dir, "slice.gcode")
        val done = withTimeout(5.minutes) {
            engine.slice(SliceRequest(configPath = assembled.path, overrides = assembled.overrides, outputPath = gcode.absolutePath, plate = plate)).toList()
        }.last() as SliceEvent.Completed
        val png = File(dir, "thumb.png").also { it.writeBytes(ByteArray(64) { b -> b.toByte() }) }
        val out = File(dir, "plate.gcode.3mf")
        NativeGcodeThreeMf(bridge = platform.nativeBridge, workDir = platform.filesDir + "/orca").export(
            request = GcodeThreeMfRequest(
                plate = plate,
                configPath = assembled.path,
                overrides = assembled.overrides,
                gcodePath = gcode.absolutePath,
                thumbnailPath = png.absolutePath,
                printerModelId = "N7",
                predictionSeconds = done.printTime.inWholeSeconds.toInt(),
                weightGrams = done.filamentGrams,
                filamentMillimetres = done.filamentMillimetres,
            ),
            outPath = out.absolutePath,
        )
        java.util.zip.ZipFile(out).use { zip ->
            val names = zip.entries().toList().map { it.name }
            android.util.Log.i("PK_C0B", "entries: $names")
            fun bytes(name: String) = zip.getEntry(name)?.let { zip.getInputStream(it).readBytes() } ?: error("$name missing in $names")
            val sliceBytes = gcode.readBytes()
            assertTrue(bytes("Metadata/plate_1.gcode").contentEquals(sliceBytes), "plate_1.gcode byte-identical to the slice")
            val md5 = java.security.MessageDigest.getInstance("MD5").digest(sliceBytes).joinToString("") { "%02X".format(it) }
            assertTrue(bytes("Metadata/plate_1.gcode.md5").decodeToString() == md5, "md5 entry equals $md5")
            val info = bytes("Metadata/slice_info.config").decodeToString()
            android.util.Log.i("PK_C0B", "slice_info.config:\n$info")
            assertTrue(info.contains("""key="printer_model_id" value="N7""""), "printer_model_id")
            assertTrue(info.contains("""key="prediction" value="${done.printTime.inWholeSeconds}""""), "prediction")
            assertTrue(Regex("""key="weight" value="[0-9]+\.[0-9]{2}"""").containsMatchIn(info), "weight")
            assertTrue(info.contains("<filament id=\"1\""), "filament entry")
            assertTrue(info.contains("""key="nozzle_diameters""""), "nozzle_diameters")
            assertTrue(bytes("Metadata/plate_1.png").contentEquals(png.readBytes()), "thumbnail copied")
            assertTrue(bytes("3D/3dmodel.model").isNotEmpty(), "3D/3dmodel.model")
        }
        Unit
    }

    /** Library, edited library, custom filament (Auto fans, colour) reach the engine; G-code temperatures follow them. */
    @Test
    fun slicesFilamentKindsWithTheirTemperatures() = runBlocking {
        val library = Library(AndroidLibraryAssets(InstrumentationRegistry.getInstrumentation().context.assets))
        val report = withTimeout(5.minutes) {
            runFilamentEngineScenarios(engine = engine, library = library, dir = File(context.cacheDir, "m6-filaments").absolutePath)
        }
        android.util.Log.i("PK_M6", report.joinToString("\n"))
        Unit
    }

    /** Plate slicing (positions kept, per-object overrides, outside bed, instances), arrange and the plate 3MF round trip. */
    @Test
    fun plateSlicingArrangeAndThreeMfRoundTrip() = runBlocking {
        val library = Library(AndroidLibraryAssets(InstrumentationRegistry.getInstrumentation().context.assets))
        val arranger = NativePlateArranger(bridge = platform.nativeBridge, workDir = platform.filesDir + "/orca", dispatcher = Dispatchers.IO)
        val report = withTimeout(10.minutes) {
            runPlateEngineScenarios(
                engine = engine,
                arranger = arranger,
                bridge = platform.nativeBridge,
                workDir = platform.filesDir + "/orca",
                library = library,
                dir = File(context.cacheDir, "f6-plates").absolutePath,
            )
        }
        android.util.Log.i("PK_F6_A1", report.joinToString("\n"))
        Unit
    }

    /** The per-object overrides end up in the 3MF's Metadata/model_settings.config (read with java.util.zip; no common unzip). */
    @Test
    fun plateThreeMfCarriesPerObjectSettings() {
        val dir = File(context.cacheDir, "f6-3mf-settings").apply { deleteRecursively(); mkdirs() }
        val stl = File(dir, "a.stl").also { writeCubeStl(it, 20.0) }
        val threeMf = NativeThreeMf(bridge = platform.nativeBridge, workDir = platform.filesDir + "/orca")
        val out = File(dir, "out.3mf")
        threeMf.export(
            objects = listOf(
                ExportObject("Alpha", stl.absolutePath, Transform(position = listOf(100.0, 100.0, 10.0)), overrides = mapOf("wall_loops" to "5", "sparse_infill_density" to "40%")),
                ExportObject("Beta", stl.absolutePath, Transform(position = listOf(50.0, 50.0, 10.0))),
            ),
            configPath = File(dir, "config.json").also { it.writeText("""{"layer_height":"0.16"}""") }.absolutePath,
            outPath = out.absolutePath,
        )
        val settings = java.util.zip.ZipFile(out).use { zip ->
            zip.getInputStream(zip.getEntry("Metadata/model_settings.config")).readBytes().decodeToString()
        }
        android.util.Log.i("PK_F6_A1", "model_settings.config:\n$settings")
        assertTrue(settings.contains("wall_loops") && settings.contains("value=\"5\""), "wall_loops = 5 in model_settings.config: $settings")
        assertTrue(settings.contains("sparse_infill_density") && settings.contains("40%"), "sparse_infill_density in model_settings.config")
    }

    /** An edited print profile (layer height, wall loops, outer wall speed) on a BBL and a non-BBL printer reaches the G-code. */
    @Test
    fun slicesEditedPrintProfileOnBblAndNonBbl() = runBlocking {
        val library = Library(AndroidLibraryAssets(InstrumentationRegistry.getInstrumentation().context.assets))
        val report = withTimeout(5.minutes) {
            runPrintEngineScenarios(engine = engine, library = library, dir = File(context.cacheDir, "m7-prints").absolutePath)
        }
        android.util.Log.i("PK_M7", report.joinToString("\n"))
        Unit
    }

    @Test
    fun slicesEveryVendorSample() = runBlocking {
        val failures = mutableListOf<String>()
        val report = StringBuilder()
        vendorSamples.forEachIndexed { i, (vendor, name) ->
            val f = fixture("vendor$i")
            try {
                f.printers.createFromLibrary(LibraryRef(LibraryKind.Machine, vendor, name)).getOrThrow()
                val resolved = f.profiles.resolve(f.profiles.newProjectProfiles().getOrThrow()).getOrThrow()
                val assembled = f.profiles.assemble(resolved).getOrThrow()
                val done = sliceCube(assembled.path, File(context.cacheDir, "m3-vendor$i.gcode"), assembled.overrides)
                report.append("OK $name print=${resolved.names.print} ${done.printTime} ${"%.1f".format(done.filamentGrams)} g\n")
            } catch (e: Throwable) {
                failures += "$name: ${e::class.simpleName} ${e.message}"
            }
        }
        android.util.Log.i("PK_M3", report.toString() + failures.joinToString("\n") { "FAIL $it" })
        assertTrue(failures.isEmpty(), "slice failures:\n" + failures.joinToString("\n"))
    }

    /**
     * Round trip: Orca loads our config file (`load_from_json`) and writes it back into the 3MF (`project_settings.config`); every
     * scalar key must come back with our value (catches double unescape of string keys and legacy rewrites). Vector keys are compared
     * element-wise against our `;` / `,` separated string.
     */
    @Test
    fun assembledConfigRoundTripsThroughOrca() = runBlocking {
        val f = fixture("roundtrip")
        f.printers.createFromLibrary(LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab P2S 0.4 nozzle")).getOrThrow()
        val resolved = f.profiles.resolve(f.profiles.newProjectProfiles().getOrThrow()).getOrThrow()
        val assembled = f.profiles.assemble(resolved).getOrThrow()
        val ours = org.json.JSONObject(File(assembled.path).readText())
        val dir = File(context.cacheDir, "x3mf-roundtrip").apply { deleteRecursively(); mkdirs() }
        val stl = File(dir, "a.stl").also { writeCubeStl(it, 20.0) }
        val out = File(dir, "out.3mf")
        NativeThreeMf(bridge = platform.nativeBridge, workDir = platform.filesDir + "/orca")
            .export(listOf(ExportObject("A", stl.absolutePath, Transform(position = listOf(100.0, 100.0, 10.0)))), assembled.path, out.absolutePath)
        val back = java.util.zip.ZipFile(out).use { zip ->
            org.json.JSONObject(zip.getInputStream(zip.getEntry("Metadata/project_settings.config")).readBytes().decodeToString())
        }
        val diffs = mutableListOf<String>()
        var compared = 0
        for (key in ours.keys()) {
            if (!back.has(key)) { diffs += "$key: missing in Orca output"; continue }
            val mine = ours.getString(key)
            val theirs = back.get(key)
            val flat = if (theirs is org.json.JSONArray) (0 until theirs.length()).joinToString(",") { theirs.get(it).toString() } else theirs.toString()
            compared++
            // Orca writes unescaped text (real newlines) and re-joins vectors with ", ": compare modulo escapes (`\\n`, `\\"`: Orca unescapes on load), quotes, separators and blanks.
            fun normalize(text: String) = text.replace("\\n", "").replace("\\", "").replace("\n", "").replace(";", ",").replace("\"", "").replace(" ", "")
            val normalizedMine = normalize(mine)
            val normalizedTheirs = normalize(flat)
            if (normalizedMine != normalizedTheirs) {
                val at = normalizedMine.commonPrefixWith(normalizedTheirs).length
                diffs += "$key @$at: ours=...${normalizedMine.drop(at).take(50)} orca=...${normalizedTheirs.drop(at).take(50)}"
            }
        }
        android.util.Log.i("PK_M3", "round trip compared=$compared diffs=${diffs.size}\n" + diffs.joinToString("\n"))
        assertTrue(diffs.isEmpty(), "round trip differences (${diffs.size} of $compared):\n" + diffs.take(40).joinToString("\n"))
    }
}
