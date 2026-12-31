package de.crysxd.pocketknife.engine

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.concurrent.Volatile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class NativeSlicingEngineTest {

    private val request = SliceRequest(
        configPath = null,
        overrides = mapOf("layer_height" to "0.2", "wall_loops" to "3"),
        outputPath = "/out.gcode",
    )

    @Test
    fun progressAndResultAreEmitted() = runBlocking {
        val bridge = FakeBridge { onProgress ->
            onProgress(10, "Slicing")
            onProgress(-1, "Exporting")
            NativeResult(code = 0, error = null, printTimeSeconds = 90.0, filamentGrams = 3.5, filamentMillimetres = 1200.0)
        }
        val events = engine(bridge).slice(request).toList()

        assertEquals(
            listOf(
                SliceEvent.Progress(percent = 10, stage = "Slicing"),
                SliceEvent.Progress(percent = null, stage = "Exporting"),
                SliceEvent.Completed(gcodePath = "/out.gcode", printTime = 90.seconds, filamentGrams = 3.5, filamentMillimetres = 1200.0),
            ),
            events,
        )
        assertEquals("layer_height = 0.2\nwall_loops = 3\npk_stats_path = /out.gcode.stats.json", bridge.lastOverrides)
    }

    @Test
    fun validationErrorIsTyped() = runBlocking {
        val bridge = FakeBridge { NativeResult(code = 4, error = "Outside bed", printTimeSeconds = 0.0, filamentGrams = 0.0, filamentMillimetres = 0.0) }
        val failure = assertFailsWith<SliceFailure> { engine(bridge).slice(request).toList() }
        assertEquals(SliceFailure.Kind.Validation, failure.kind)
        assertEquals("Outside bed", failure.message)
    }

    @Test
    fun gcodeErrorCarriesTheConfigKey() = runBlocking {
        val bridge = FakeBridge {
            NativeResult(code = 6, error = "machine_start_gcode\nFailed.\n\nmachine_start_gcode Line 5: unknown variable", printTimeSeconds = 0.0, filamentGrams = 0.0, filamentMillimetres = 0.0)
        }
        val failure = assertFailsWith<SliceFailure> { engine(bridge).slice(request).toList() }
        assertEquals(SliceFailure.Kind.Gcode, failure.kind)
        assertEquals("machine_start_gcode", failure.configKey)
        assertEquals("Failed.\n\nmachine_start_gcode Line 5: unknown variable", failure.message)
    }

    @Test
    fun cancellingTheCollectorCancelsTheNativeSlice() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val bridge = FakeBridge { onProgress ->
            onProgress(1, "Slicing")
            started.complete(Unit)
            // Simulates a long native slice that only stops when pk_cancel is called
            while (!cancelled) runBlocking { delay(5) }
            NativeResult(code = 5, error = "cancelled", printTimeSeconds = 0.0, filamentGrams = 0.0, filamentMillimetres = 0.0)
        }
        val job = launch(Dispatchers.Default) { engine(bridge).slice(request).toList() }
        withTimeout(5.seconds) { started.await() }
        job.cancel()
        withTimeout(5.seconds) { job.join() }
        assertTrue(bridge.cancelled)
    }

    @Test
    fun emptyOverridesSendOnlyTheStatsFile() = runBlocking {
        // Multi-color AC25: every slice asks the engine for its per-filament statistics next to the G-code.
        val bridge = FakeBridge { NativeResult(code = 0, error = null, printTimeSeconds = 0.0, filamentGrams = 0.0, filamentMillimetres = 0.0) }
        engine(bridge).slice(request.copy(overrides = emptyMap())).first { it is SliceEvent.Completed }
        assertEquals("pk_stats_path = /out.gcode.stats.json", bridge.lastOverrides)
    }

    private val plate = Plate(
        objects = listOf(
            PlateObject(
                name = "Benchy",
                meshPath = "/objects/a.stl",
                overrides = mapOf("wall_loops" to "5"),
                instances = listOf(PlateInstance(position = listOf(120.0, 95.0, 0.0), rotation = listOf(0.0, 0.0, 45.0))),
            ),
        ),
    )

    @Test
    fun plateFileFormatMatchesTheInterfaceDoc() {
        val root = Json.parseToJsonElement(PlateJson.encode(plate)).jsonObject
        val obj = root.getValue("objects").jsonArray.single().jsonObject
        assertEquals("Benchy", obj.getValue("name").jsonPrimitive.content)
        assertEquals("/objects/a.stl", obj.getValue("mesh").jsonPrimitive.content)
        assertEquals("5", obj.getValue("overrides").jsonObject.getValue("wall_loops").jsonPrimitive.content)
        val instance = obj.getValue("instances").jsonArray.single().jsonObject
        assertEquals(listOf(120.0, 95.0, 0.0), instance.getValue("position").jsonArray.map { it.jsonPrimitive.double })
        assertEquals(listOf(0.0, 0.0, 45.0), instance.getValue("rotation").jsonArray.map { it.jsonPrimitive.double })
        // Defaults are written too, the engine requires all three
        assertEquals(listOf(1.0, 1.0, 1.0), instance.getValue("scale").jsonArray.map { it.jsonPrimitive.double })
    }

    @Test
    fun aPlateRequestIsSlicedThroughSlicePlateAndTheFileIsRemoved() = runBlocking {
        val work = TestFiles.newDir()
        val bridge = FakeBridge { NativeResult(code = 0, error = null, printTimeSeconds = 5.0, filamentGrams = 1.0, filamentMillimetres = 2.0) }
        val engine = NativeSlicingEngine(bridge = bridge, workDir = work, dispatcher = Dispatchers.Default)
        val events = engine.slice(request.copy(plate = plate)).toList()
        assertTrue(events.last() is SliceEvent.Completed)
        assertEquals(0, bridge.sliceCalls, "the built-in cube path is not used when a plate is set")
        assertEquals(1, bridge.platePaths.size)
        assertTrue(bridge.plateText.single().contains("\"mesh\":\"/objects/a.stl\""), bridge.plateText.single())
        assertEquals("layer_height = 0.2\nwall_loops = 3\npk_stats_path = /out.gcode.stats.json", bridge.lastOverrides)
        assertTrue(!Files.exists(bridge.platePaths.single()), "plate file deleted")
    }

    @Test
    fun sliceInstallsOrcaResourcesIntoTheWorkDir() = runBlocking {
        val work = TestFiles.newDir()
        val path = "$work/resources/info/nozzle_info.json"
        Files.mkdirs("$work/resources/info")
        Files.writeText(path, "{}") // outdated copy gets replaced
        val bridge = FakeBridge { NativeResult(code = 0, error = null, printTimeSeconds = 5.0, filamentGrams = 1.0, filamentMillimetres = 2.0) }
        NativeSlicingEngine(bridge = bridge, workDir = work, dispatcher = Dispatchers.Default).slice(request).toList()

        val hrc = Json.parseToJsonElement(Files.readText(path)!!).jsonObject.getValue("nozzle_hrc").jsonObject
        assertEquals("55", hrc.getValue("hardened_steel").jsonPrimitive.content)
        assertEquals("55", hrc.getValue("E3D").jsonPrimitive.content)
        assertEquals("2", hrc.getValue("brass").jsonPrimitive.content)
    }

    @Test
    fun anUnwritableWorkDirDoesNotFailTheSlice() = runBlocking {
        // engine() uses "/work", which cannot be created on the test machine
        val bridge = FakeBridge { NativeResult(code = 0, error = null, printTimeSeconds = 5.0, filamentGrams = 1.0, filamentMillimetres = 2.0) }
        assertTrue(engine(bridge).slice(request).toList().last() is SliceEvent.Completed)
    }

    @Test
    fun outsideBedListsObjectAndInstance() = runBlocking {
        val bridge = FakeBridge { NativeResult(code = 7, error = "1:0,2:1", printTimeSeconds = 0.0, filamentGrams = 0.0, filamentMillimetres = 0.0) }
        val engine = NativeSlicingEngine(bridge = bridge, workDir = TestFiles.newDir(), dispatcher = Dispatchers.Default)
        val failure = assertFailsWith<SliceFailure> { engine.slice(request.copy(plate = plate)).toList() }
        assertEquals(SliceFailure.Kind.OutsideBed, failure.kind)
        assertEquals(listOf(1 to 0, 2 to 1), failure.outside)
    }

    @Test
    fun outsideListParsingSkipsGarbage() {
        assertEquals(listOf(0 to 0, 3 to 2), parseOutside("0:0, 3:2,x,1:"))
        assertEquals(emptyList(), parseOutside(""))
    }

    @Test
    fun perObjectConfigErrorIsConfigFailureNamingTheKey() = runBlocking {
        val bridge = FakeBridge { NativeResult(code = 3, error = "not a per-object option: printable_height", printTimeSeconds = 0.0, filamentGrams = 0.0, filamentMillimetres = 0.0) }
        val engine = NativeSlicingEngine(bridge = bridge, workDir = TestFiles.newDir(), dispatcher = Dispatchers.Default)
        val failure = assertFailsWith<SliceFailure> { engine.slice(request.copy(plate = plate)).toList() }
        assertEquals(SliceFailure.Kind.Config, failure.kind)
        assertTrue(failure.message!!.contains("printable_height"))
    }

    @Test
    fun arrangeRequestJsonUsesTheDocumentedKeys() {
        val request = ArrangeRequest(
            bed = listOf(listOf(0.0, 0.0), listOf(256.0, 0.0), listOf(256.0, 256.0), listOf(0.0, 256.0)),
            excluded = listOf(listOf(listOf(0.0, 0.0), listOf(20.0, 0.0), listOf(20.0, 20.0))),
            spacing = 6.0,
            allowRotation = true,
            items = listOf(ArrangeItem(id = "a", hull = listOf(listOf(10.0, 10.0), listOf(30.0, 10.0), listOf(30.0, 30.0)), fixed = true)),
        )
        val root = Json.parseToJsonElement(ArrangeJson.encode(request)).jsonObject
        assertEquals(setOf("bed", "excluded", "spacing", "allow_rotation", "items", "tower"), root.keys)
        assertEquals(JsonNull, root.getValue("tower"))
        assertEquals(6.0, root.getValue("spacing").jsonPrimitive.double)
        assertEquals(true, root.getValue("allow_rotation").jsonPrimitive.boolean)
        val item = root.getValue("items").jsonArray.single().jsonObject
        assertEquals(setOf("id", "hull", "fixed", "height"), item.keys)
        assertEquals(true, item.getValue("fixed").jsonPrimitive.boolean)
    }

    @Test
    fun arrangeRequestJsonCarriesTheCompactedTower() {
        val tower = ArrangeTower(hull = listOf(listOf(0.0, 0.0), listOf(10.0, 0.0), listOf(10.0, 10.0)), bodyRadius = 65.0, nozzleHeight = 4.0, rodHeight = 36.0, rodDistance = 34.0)
        val request = ArrangeRequest(bed = emptyList(), spacing = 6.0, items = listOf(ArrangeItem(id = "a", hull = emptyList(), height = 12.5)), tower = tower)
        val root = Json.parseToJsonElement(ArrangeJson.encode(request)).jsonObject
        val json = root.getValue("tower").jsonObject
        assertEquals(setOf("hull", "body_radius", "nozzle_height", "rod_height", "rod_distance"), json.keys)
        assertEquals(36.0, json.getValue("rod_height").jsonPrimitive.double)
        assertEquals(12.5, root.getValue("items").jsonArray.single().jsonObject.getValue("height").jsonPrimitive.double)
    }

    @Test
    fun arrangeResultJsonIsParsed() {
        val items = ArrangeJson.decode("""{"items":[{"id":"b","placed":true,"dx":42.0,"dy":-13.5,"rotation":0.0},{"id":"c","placed":false,"dx":0.0,"dy":0.0,"rotation":0.0}]}""")
        assertEquals(
            listOf(ArrangedItem("b", true, 42.0, -13.5, 0.0), ArrangedItem("c", false, 0.0, 0.0, 0.0)),
            items,
        )
    }

    @Test
    fun theArrangerWritesTheRequestAndReadsTheResult() = runBlocking {
        val work = TestFiles.newDir()
        val bridge = FakeBridge { error("not used") }
        bridge.arrangeResult = """{"items":[{"id":"a","placed":true,"dx":1.5,"dy":2.5,"rotation":90.0}]}"""
        val arranger = NativePlateArranger(bridge = bridge, workDir = work, dispatcher = Dispatchers.Default)
        val result = arranger.arrange(ArrangeRequest(bed = listOf(listOf(0.0, 0.0), listOf(1.0, 0.0), listOf(1.0, 1.0)), spacing = 6.0, items = emptyList()))
        assertEquals(listOf(ArrangedItem("a", true, 1.5, 2.5, 90.0)), result)
        assertTrue(bridge.arrangeRequestText.single().contains("\"spacing\":6.0"))
        assertEquals(emptyList(), Files.list("$work/tmp"), "temp files removed")
    }

    @Test
    fun anArrangeErrorIsThrown() = runBlocking {
        val bridge = FakeBridge { error("not used") }
        bridge.arrangeError = "arrange: bed needs at least 3 points"
        val arranger = NativePlateArranger(bridge = bridge, workDir = TestFiles.newDir(), dispatcher = Dispatchers.Default)
        val failure = assertFailsWith<ArrangeFailure> { arranger.arrange(ArrangeRequest(bed = emptyList(), spacing = 6.0, items = emptyList())) }
        assertTrue(failure.message!!.contains("at least 3 points"))
    }

    @Test
    fun `AC47 flushMatrix reads the engines JSON and passes the overrides`() = runBlocking {
        val bridge = FakeBridge { NativeResult(NativeResult.CODE_OK, null, 1.0, 1.0, 1.0) }
        val matrix = NativeSlicingEngine(bridge = bridge, workDir = TestFiles.newDir(), dispatcher = Dispatchers.Default).flushMatrix(SliceRequest(configPath = "/c.json", overrides = mapOf("pk_is_bbl_printer" to "1"), outputPath = "/out/a.gcode"))!!
        assertEquals(2, matrix.n)
        assertEquals(1, matrix.nozzles)
        assertEquals(listOf(0.0, 362.0, 211.0, 0.0), matrix.matrix)
        assertEquals(listOf(0.3), matrix.multiplier)
        assertEquals(20000.0, matrix.maxVolume)
        assertTrue(bridge.flushOverrides!!.contains("pk_is_bbl_printer = 1"))
    }

    @Test
    fun `AC47 flushMatrix turns an engine error into a failure`() = runBlocking {
        val bridge = FakeBridge { NativeResult(NativeResult.CODE_OK, null, 1.0, 1.0, 1.0) }.also { it.flushError = "config load failed" }
        val failure = assertFailsWith<SliceFailure> { NativeSlicingEngine(bridge = bridge, workDir = TestFiles.newDir(), dispatcher = Dispatchers.Default).flushMatrix(SliceRequest(configPath = "/c.json", overrides = emptyMap(), outputPath = "/out/a.gcode")) }
        assertEquals(SliceFailure.Kind.Engine, failure.kind)
    }

    private fun engine(bridge: NativeBridge) = NativeSlicingEngine(bridge = bridge, workDir = "/work", dispatcher = Dispatchers.Default)

    private class FakeBridge(
        private val block: FakeBridge.(onProgress: (Int, String) -> Unit) -> NativeResult,
    ) : NativeBridge {
        @Volatile
        var cancelled = false
        var lastOverrides: String? = null
        var sliceCalls = 0
        val platePaths = mutableListOf<String>()
        val plateText = mutableListOf<String>()
        val arrangeRequestText = mutableListOf<String>()
        var arrangeResult: String = """{"items":[]}"""
        var arrangeError: String? = null

        override val version = "fake"

        override fun slice(
            workDir: String,
            modelPath: String?,
            configPath: String?,
            overrides: String?,
            outputPath: String,
            onProgress: (percent: Int, message: String) -> Unit,
        ): NativeResult {
            lastOverrides = overrides
            sliceCalls++
            return block(onProgress)
        }

        override fun slicePlate(
            workDir: String,
            platePath: String,
            configPath: String?,
            overrides: String?,
            outputPath: String,
            onProgress: (percent: Int, message: String) -> Unit,
        ): NativeResult {
            lastOverrides = overrides
            platePaths += platePath
            plateText += Files.readText(platePath).orEmpty()
            return block(onProgress)
        }

        var flushResult: String = """{"n":2,"nozzles":1,"matrix":[0.0,362.0,211.0,0.0],"multiplier":[0.3],"max_volume":20000}"""
        var flushError: String? = null
        var flushOverrides: String? = null

        override fun flushMatrix(workDir: String, configPath: String?, overrides: String?, resultPath: String): String? {
            flushOverrides = overrides
            flushError?.let { return it }
            Files.writeText(resultPath, flushResult)
            return null
        }

        override fun arrange(requestPath: String, resultPath: String): String? {
            arrangeRequestText += Files.readText(requestPath).orEmpty()
            arrangeError?.let { return it }
            Files.writeText(resultPath, arrangeResult)
            return null
        }

        override fun cancel() {
            cancelled = true
        }
    }
}

