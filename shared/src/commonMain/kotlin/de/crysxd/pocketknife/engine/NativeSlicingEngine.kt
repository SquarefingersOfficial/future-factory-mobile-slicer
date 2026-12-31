package de.crysxd.pocketknife.engine

import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withContext
import de.crysxd.pocketknife.core.Files
import kotlin.time.Duration.Companion.seconds
import de.crysxd.pocketknife.feature.paint.PaintEngineException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.boolean

/** Low-level binding to the pocketknife C API (JNI on Android, cinterop on iOS). Blocking. */
interface NativeBridge {
    val version: String

    /**
     * pk_set_log_callback: engine log lines (level = `PK_LOG_*`: 0 debug, 1 info, 2 warning, 3 error), delivered on an engine
     * thread. null removes the listener. Default: ignored (fake bridges).
     */
    fun setLogListener(listener: ((level: Int, message: String) -> Unit)?) = Unit

    fun slice(
        workDir: String,
        modelPath: String?,
        configPath: String?,
        overrides: String?,
        outputPath: String,
        onProgress: (percent: Int, message: String) -> Unit,
    ): NativeResult

    /** Thread-safe; makes a running [slice] return [NativeResult.CODE_CANCELLED]. */
    fun cancel()

    /** pk_debug_crash: a null dereference inside the engine (crash reporting check, only the gated debug entries call it). Default: nothing (fake bridges). */
    fun debugCrash() = Unit

    /** pk_load_3mf. Returns null on success, else the error message. */
    fun load3mf(workDir: String, path: String, outDir: String, manifestPath: String): String? =
        throw UnsupportedOperationException()

    /**
     * Paint session API (pk_paint_*). Every call returns a [PaintCall]. A session is not thread safe: the caller
     * serialises calls on one session (the view model runs them on one single threaded dispatcher).
     * [paintOpen]: [specJson] as in pocketknife.h; [PaintCall.handle] is the session, [PaintCall.bytes] the info JSON.
     */
    fun paintOpen(specJson: String): PaintCall = throw UnsupportedOperationException()

    /** One brush step; [PaintCall.hit] says whether the ray hit the model, [PaintCall.bytes] is the render (empty on a miss). */
    fun paintStep(handle: Long, stepJson: String): PaintCall = throw UnsupportedOperationException()

    /** The paint bytes of [mesh] / [mode] (0 supports, 1 seam: PKP2; 2 colour: PKP3); empty = no paint. */
    fun paintGet(handle: Long, mesh: Int, mode: Int): PaintCall = throw UnsupportedOperationException()

    /** Replaces the paint of [mesh] / [mode] by PKP2 / PKP3 (mode 2) [paint] (empty = clear); [PaintCall.bytes] is the full render of it. */
    fun paintSet(handle: Long, mesh: Int, mode: Int, paint: ByteArray): PaintCall = throw UnsupportedOperationException()

    /** Clears [mode] on every mesh; [PaintCall.bytes] is the full render of the mode. */
    fun paintClear(handle: Long, mode: Int): PaintCall = throw UnsupportedOperationException()

    /** All painted geometry of the session (render format in pocketknife.h). */
    fun paintRender(handle: Long): PaintCall = throw UnsupportedOperationException()

    fun paintClose(handle: Long): Unit = throw UnsupportedOperationException()

    /** Painted geometry of one mesh without a session (plate preview). [colorPath] = PKP3 colour paint. */
    fun paintPreview(meshPath: String, part: Boolean, supportPath: String?, seamPath: String?, colorPath: String? = null): PaintCall =
        throw UnsupportedOperationException()

    /** pk_paint_remap, raw: [specJson] as in pocketknife.h, [PaintCall.bytes] the result JSON. Prefer [paintRemap]. */
    fun paintRemapRaw(specJson: String): PaintCall = throw UnsupportedOperationException()

    /**
     * Colour paint remap (color-painting spec AC22): rewrites the PKP3 files of [files] ([PaintRemapFile.input] -> new file [PaintRemapFile.output])
     * so that old state `i` becomes `map[i]` (25 entries, state 0..24), geometry untouched. Returns one result per file, in order; an `empty`
     * result has no output file. Throws [PaintEngineException] when the engine rejects the request.
     */
    fun paintRemap(map: List<Int>, files: List<PaintRemapFile>): List<PaintRemapResult> {
        val spec = JsonObject(
            mapOf(
                "map" to JsonArray(map.map { JsonPrimitive(it) }),
                "files" to JsonArray(files.map { JsonObject(mapOf("in" to JsonPrimitive(it.input), "out" to JsonPrimitive(it.output))) }),
            ),
        )
        val call = paintRemapRaw(spec.toString())
        if (!call.ok) throw PaintEngineException(code = call.code, message = call.error ?: "paint remap failed")
        return call.bytes.decodeToString().let { Json.parseToJsonElement(it) }.jsonObject.getValue("files").jsonArray.map {
            val file = it.jsonObject
            PaintRemapResult(empty = file.getValue("empty").jsonPrimitive.boolean, mask = file.getValue("mask").jsonPrimitive.long)
        }
    }

    /** pk_slice_plate (plate file). Like [slice], but the model is a plate file. */
    fun slicePlate(
        workDir: String,
        platePath: String,
        configPath: String?,
        overrides: String?,
        outputPath: String,
        onProgress: (percent: Int, message: String) -> Unit,
    ): NativeResult = throw UnsupportedOperationException()

    /** pk_export_3mf_plate. Returns null on success, else the error message. */
    fun export3mfPlate(workDir: String, platePath: String, configPath: String?, overrides: String?, outPath: String): String? =
        throw UnsupportedOperationException()

    /**
     * pk_export_gcode_3mf: writes the sliced plate file (`.gcode.3mf`, what Bambu printers print) from a finished slice.
     * [platePath] / [configPath] / [overrides] are the ones the slice used, [gcodePath] its output. Returns null on success,
     * else the error message.
     */
    fun exportGcode3mf(
        workDir: String,
        platePath: String,
        configPath: String?,
        overrides: String?,
        gcodePath: String,
        thumbnailPath: String?,
        printerModelId: String,
        predictionSeconds: Int,
        weightGrams: Double,
        filamentMillimetres: Double,
        outPath: String,
    ): String? = throw UnsupportedOperationException()

    /** pk_arrange (JSON files). Returns null on success, else the error message. */
    fun arrange(requestPath: String, resultPath: String): String? = throw UnsupportedOperationException()

    /**
     * pk_wipe_tower: the plate's prime tower before slicing (footprint, Orca's automatic position, collisions; JSON at [resultPath],
     * format in native/pocketknife/pocketknife.h). Same plate / config / overrides as [slicePlate]. Returns null on success, else
     * the error message (multi-color spec AC15-AC18).
     */
    fun wipeTower(workDir: String, platePath: String, configPath: String?, overrides: String?, resultPath: String): String? =
        throw UnsupportedOperationException()

    /** pk_flush_matrix: the colour-based flush matrix of an assembled config (JSON at [resultPath], format in pocketknife.h). Null = success, else the error message. */
    fun flushMatrix(workDir: String, configPath: String?, overrides: String?, resultPath: String): String? =
        throw UnsupportedOperationException()
}

/** One file of [NativeBridge.paintRemap]: absolute paths of the PKP3 input and the new output file. */
data class PaintRemapFile(val input: String, val output: String)

/** Result for one [PaintRemapFile]: [empty] = nothing painted afterwards (no file written), [mask] = used states of the result (PKP3 header mask). */
data class PaintRemapResult(val empty: Boolean, val mask: Long)

/**
 * Result of a paint call. [code] is a PK_* code (0 ok, [CODE_PAINT_MISMATCH]), [error] its message, [bytes] the payload (empty = none),
 * [handle] the session of [NativeBridge.paintOpen]. Constructed from native code (JNI): keep the constructor in sync with pocketknife_jni.cpp.
 */
class PaintCall(
    val code: Int,
    val error: String?,
    bytes: ByteArray?,
    val hit: Boolean,
    val handle: Long,
    /** [NativeBridge.paintStep]: how far along the ray the hit was (mesh file units). */
    val distance: Double = 0.0,
) {
    val bytes: ByteArray = bytes ?: ByteArray(0)
    val ok: Boolean get() = code == 0

    companion object {
        const val CODE_PAINT_MISMATCH = 8
    }
}

data class NativeResult(
    val code: Int,
    val error: String?,
    val printTimeSeconds: Double,
    val filamentGrams: Double,
    val filamentMillimetres: Double,
) {
    companion object {
        const val CODE_OK = 0
        const val CODE_INVALID_ARGUMENT = 2
        const val CODE_CONFIG = 3
        const val CODE_VALIDATION = 4
        const val CODE_CANCELLED = 5

        /** Custom G-code failed to expand; the error text is `<config_key>\n<Orca message>`. */
        const val CODE_GCODE = 6

        /** An instance lies outside the bed; the error text is a `<object>:<instance>,...` list. */
        const val CODE_OUTSIDE_BED = 7
    }
}

class NativeSlicingEngine(
    private val bridge: NativeBridge,
    private val workDir: String,
    private val dispatcher: CoroutineDispatcher,
) : SlicingEngine {

    init {
        bridge.setLogListener(EngineLog::onNativeLog)
    }

    override val version: String get() = bridge.version

    override fun slice(request: SliceRequest): Flow<SliceEvent> = channelFlow {
        Napier.i(tag = TAG, message = "Engine slice requested (${request.plate?.objects?.size ?: 0} objects, ${request.overrides.size} overrides)")
        val result = withContext(dispatcher) {
            coroutineScope {
                OrcaResources.install(workDir = workDir)
                // Per-filament statistics next to the G-code (read below, and by the .gcode.3mf export: NativeGcodeThreeMf).
                val overrides = overrideLines(request.overrides + (STATS_PATH_KEY to statsPathOf(request.outputPath)))
                val platePath = request.plate?.let { writePlateFile(it, request.outputPath) }
                val call = async {
                    val onProgress = { percent: Int, message: String ->
                        // Called on native worker threads; never block them on a slow collector.
                        trySend(SliceEvent.Progress(percent = percent.takeIf { it >= 0 }, stage = message))
                        Unit
                    }
                    try {
                        if (platePath != null) {
                            bridge.slicePlate(
                                workDir = workDir,
                                platePath = platePath,
                                configPath = request.configPath,
                                overrides = overrides,
                                outputPath = request.outputPath,
                                onProgress = onProgress,
                            )
                        } else {
                            bridge.slice(
                                workDir = workDir,
                                modelPath = null,
                                configPath = request.configPath,
                                overrides = overrides,
                                outputPath = request.outputPath,
                                onProgress = onProgress,
                            )
                        }
                    } finally {
                        if (platePath != null) Files.delete(platePath)
                    }
                }
                try {
                    call.await()
                } catch (e: CancellationException) {
                    Napier.i(tag = TAG, message = "Engine slice cancelled, asking the engine to stop")
                    bridge.cancel()
                    throw e
                }
            }
        }
        Napier.i(tag = TAG, message = "Engine slice returned code ${result.code}")
        val event = result.toEvent(outputPath = request.outputPath)
        send(withContext(dispatcher) { event.withStats(statsPathOf(request.outputPath)) })
    }

    /** Adds the engine's per-filament statistics; a missing or unreadable file leaves the totals alone (never fails a slice). */
    private fun SliceEvent.Completed.withStats(path: String): SliceEvent.Completed = try {
        val text = Files.readText(path)
        if (text == null) this else parseFilamentStats(text).let { (changes, filaments) -> copy(filamentChanges = changes, filaments = filaments) }
    } catch (e: Exception) {
        Napier.w(tag = TAG, message = "No per-filament statistics", throwable = e)
        this
    }

    override suspend fun wipeTower(request: SliceRequest): WipeTowerEstimate? = withContext(dispatcher) {
        val plate = request.plate ?: return@withContext null
        val platePath = writePlateFile(plate, request.outputPath + ".tower")
        val resultPath = "$platePath.result.json"
        try {
            val error = bridge.wipeTower(
                workDir = workDir,
                platePath = platePath,
                configPath = request.configPath,
                overrides = overrideLines(request.overrides),
                resultPath = resultPath,
            )
            if (error != null) throw SliceFailure(kind = SliceFailure.Kind.Engine, message = error)
            val root = statsJson.parseToJsonElement(Files.readText(resultPath).orEmpty()).jsonObject
            fun d(key: String) = root[key]?.jsonPrimitive?.doubleOrNull ?: 0.0
            fun points(element: JsonElement?) = (element as? JsonArray).orEmpty().map { p ->
                val xy = p.jsonArray
                (xy[0].jsonPrimitive.doubleOrNull ?: 0.0) to (xy[1].jsonPrimitive.doubleOrNull ?: 0.0)
            }
            val compacted = root["compacted"] as? JsonObject
            fun c(key: String) = compacted?.get(key)?.jsonPrimitive?.doubleOrNull ?: 0.0
            WipeTowerEstimate(
                printed = root["printed"]?.jsonPrimitive?.booleanOrNull ?: false,
                width = d("width"),
                depth = d("depth"),
                brimWidth = d("brim_width"),
                autoX = d("auto_x"),
                autoY = d("auto_y"),
                x = d("x"),
                y = d("y"),
                rotation = d("rotation"),
                outline = points(root["outline"]),
                usedSlots = root["used_filaments"]?.jsonArray.orEmpty().mapNotNull { it.jsonPrimitive.intOrNull },
                collides = root["collides"]?.jsonArray.orEmpty().mapNotNull { it.jsonPrimitive.intOrNull },
                outside = root["outside"]?.jsonPrimitive?.booleanOrNull ?: false,
                compacted = compacted?.let {
                    CompactedTower(
                        zone = points(it["zone"]),
                        bodyRadius = c("body_radius"),
                        nozzleHeight = c("nozzle_height"),
                        rodHeight = c("rod_height"),
                        rodDistance = c("rod_distance"),
                    )
                }?.takeIf { it.zone.size >= 3 },
            )
        } finally {
            Files.delete(platePath)
            Files.delete(resultPath)
        }
    }

    override suspend fun flushMatrix(request: SliceRequest): FlushMatrix? = withContext(dispatcher) {
        Files.mkdirs("$workDir/tmp")
        val resultPath = "$workDir/tmp/${request.outputPath.substringAfterLast('/')}.flush.json"
        try {
            val error = bridge.flushMatrix(
                workDir = workDir,
                configPath = request.configPath,
                overrides = overrideLines(request.overrides),
                resultPath = resultPath,
            )
            if (error != null) throw SliceFailure(kind = SliceFailure.Kind.Engine, message = error)
            val root = statsJson.parseToJsonElement(Files.readText(resultPath).orEmpty()).jsonObject
            fun doubles(key: String) = root[key]?.jsonArray.orEmpty().map { it.jsonPrimitive.doubleOrNull ?: 0.0 }
            FlushMatrix(
                n = root["n"]?.jsonPrimitive?.intOrNull ?: 1,
                nozzles = root["nozzles"]?.jsonPrimitive?.intOrNull ?: 1,
                matrix = doubles("matrix"),
                multiplier = doubles("multiplier"),
                maxVolume = root["max_volume"]?.jsonPrimitive?.doubleOrNull ?: FlushMatrix.MAX_VOLUME,
            )
        } finally {
            Files.delete(resultPath)
        }
    }

    private fun writePlateFile(plate: Plate, outputPath: String): String {
        Files.mkdirs("$workDir/tmp")
        val path = "$workDir/tmp/${outputPath.substringAfterLast('/')}.plate.json"
        Files.writeText(path, PlateJson.encode(plate))
        return path
    }

    private fun NativeResult.toEvent(outputPath: String): SliceEvent.Completed {
        val kind = when (code) {
            NativeResult.CODE_OK -> return SliceEvent.Completed(
                gcodePath = outputPath,
                printTime = printTimeSeconds.seconds,
                filamentGrams = filamentGrams,
                filamentMillimetres = filamentMillimetres,
            )
            NativeResult.CODE_CANCELLED -> throw CancellationException("Slice cancelled")
            NativeResult.CODE_INVALID_ARGUMENT -> SliceFailure.Kind.InvalidArgument
            NativeResult.CODE_CONFIG -> SliceFailure.Kind.Config
            NativeResult.CODE_VALIDATION -> SliceFailure.Kind.Validation
            NativeResult.CODE_GCODE -> {
                val text = error.orEmpty()
                val hasKey = '\n' in text
                throw SliceFailure(
                    kind = SliceFailure.Kind.Gcode,
                    message = if (hasKey) text.substringAfter('\n') else text,
                    configKey = if (hasKey) text.substringBefore('\n').ifEmpty { null } else null,
                )
            }
            NativeResult.CODE_OUTSIDE_BED -> throw SliceFailure(
                kind = SliceFailure.Kind.OutsideBed,
                message = "Outside the bed: ${error.orEmpty()}",
                outside = parseOutside(error.orEmpty()),
            )
            PaintCall.CODE_PAINT_MISMATCH -> {
                val text = error.orEmpty()
                throw SliceFailure(kind = SliceFailure.Kind.PaintMismatch, message = text.substringAfter('\n'), paintObject = text.substringBefore('\n').ifEmpty { null })
            }
            else -> SliceFailure.Kind.Engine
        }
        throw SliceFailure(kind = kind, message = error ?: "Slicing failed ($code)")
    }
}

/** Parses the engine's `<object>:<instance>,<object>:<instance>` list. */
internal fun parseOutside(text: String): List<Pair<Int, Int>> = text.split(',').mapNotNull { part ->
    val cells = part.trim().split(':')
    val objectIndex = cells.getOrNull(0)?.toIntOrNull()
    val instanceIndex = cells.getOrNull(1)?.toIntOrNull()
    if (cells.size == 2 && objectIndex != null && instanceIndex != null) objectIndex to instanceIndex else null
}

/** The engine's statistics file (pk_stats_path): filament changes + one [FilamentUsage] per used slot. Throws on malformed JSON. */
internal fun parseFilamentStats(text: String): Pair<Int, List<FilamentUsage>> {
    val root = statsJson.parseToJsonElement(text).jsonObject
    val filaments = root["filaments"]?.jsonArray.orEmpty().map { item ->
        val f = item.jsonObject
        fun d(key: String) = f[key]?.jsonPrimitive?.doubleOrNull ?: 0.0
        FilamentUsage(
            slot = f["slot"]?.jsonPrimitive?.intOrNull ?: 1,
            grams = d("used_g"),
            millimetres = d("used_mm"),
            modelGrams = d("model_g"),
            supportGrams = d("support_g"),
            towerGrams = d("tower_g"),
            flushGrams = d("flush_g"),
        )
    }
    return (root["filament_changes"]?.jsonPrimitive?.intOrNull ?: 0) to filaments
}

/** Reserved engine override: per-filament statistics file (native/pocketknife/pocketknife.h). */
internal const val STATS_PATH_KEY = "pk_stats_path"

/** Where a slice's per-filament statistics live: next to its G-code. */
fun statsPathOf(gcodePath: String): String = "$gcodePath.stats.json"

private val statsJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

/** The engine's override argument (`key = value` per line), null when empty. */
internal fun overrideLines(overrides: Map<String, String>): String? =
    overrides.entries.joinToString(separator = "\n") { "${it.key} = ${it.value}" }.ifEmpty { null }

private const val TAG = "NativeSlicingEngine"
