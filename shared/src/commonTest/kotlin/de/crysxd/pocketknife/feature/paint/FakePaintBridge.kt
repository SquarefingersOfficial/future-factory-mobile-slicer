package de.crysxd.pocketknife.feature.paint

import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.NativeBridge
import de.crysxd.pocketknife.engine.NativeResult
import de.crysxd.pocketknife.engine.PaintCall
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * An engine paint session that is not an engine: every mesh has [TRIANGLES] triangles, a step paints triangle `dir[0]` (a negative `dir[0]`
 * misses the model) and a PKP2 file is the real header followed by "triangle:state;" text. Enough to test what the view model and
 * [PaintSession] do with an engine, in order.
 */
class FakePaintBridge : NativeBridge {
    override val version = "fake"

    var failOpen = false
    var opens = 0
    var closed = 0
    var steps = 0
    val log = ArrayList<String>()

    private class Mesh(val states: Array<MutableMap<Int, Int>> = arrayOf(HashMap(), HashMap(), HashMap()))

    private val sessions = HashMap<Long, List<Mesh>>()
    private var nextHandle = 1L

    override fun slice(workDir: String, modelPath: String?, configPath: String?, overrides: String?, outputPath: String, onProgress: (Int, String) -> Unit) =
        NativeResult(code = 0, error = null, printTimeSeconds = 0.0, filamentGrams = 0.0, filamentMillimetres = 0.0)

    override fun cancel() = Unit

    /** PKP2 bytes of [states] (empty = no paint), the format the real engine writes (only the payload differs). */
    fun pkp2(states: Map<Int, Int>, triangles: Int = TRIANGLES): ByteArray {
        if (states.isEmpty()) return ByteArray(0)
        var mask = 1
        for (v in states.values) mask = mask or (1 shl v)
        val head = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 'P'.code.toByte(), '2'.code.toByte(), triangles.toByte(), (triangles shr 8).toByte(), 0, 0, mask.toByte())
        return head + states.entries.sortedBy { it.key }.joinToString(";") { "${it.key}:${it.value}" }.encodeToByteArray()
    }

    /** PKP3 bytes of [states] (triangle -> slot 1..24; empty = no paint): "PKP3", uint32 triangles, uint32 mask (bit n = slot n), payload text. */
    fun pkp3(states: Map<Int, Int>, triangles: Int = TRIANGLES): ByteArray {
        if (states.isEmpty()) return ByteArray(0)
        var mask = 0L
        for (v in states.values) mask = mask or (1L shl v)
        fun u32(v: Long) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
        val head = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 'P'.code.toByte(), '3'.code.toByte()) + u32(triangles.toLong()) + u32(mask)
        return head + states.entries.sortedBy { it.key }.joinToString(";") { "${it.key}:${it.value}" }.encodeToByteArray()
    }

    private fun bytesOf(mode: Int, states: Map<Int, Int>): ByteArray = if (mode == 2) pkp3(states) else pkp2(states)

    private fun parse(bytes: ByteArray): Map<Int, Int> {
        val size = if (bytes[3] == '3'.code.toByte()) PaintFile.HEADER_SIZE_PKP3 else PaintFile.HEADER_SIZE
        val text = bytes.copyOfRange(size, bytes.size).decodeToString()
        if (text.isEmpty()) return emptyMap()
        return text.split(';').associate { it.substringBefore(':').toInt() to it.substringAfter(':').toInt() }
    }

    private fun render(mesh: Int, mode: Int, states: Map<Int, Int>): ByteArray = byteArrayOf(mesh.toByte(), mode.toByte(), states.size.toByte())

    override fun paintOpen(specJson: String): PaintCall {
        opens++
        if (failOpen) return PaintCall(code = 1, error = "mesh is empty", bytes = null, hit = false, handle = 0)
        val meshes = Json.parseToJsonElement(specJson).jsonObject.getValue("meshes").jsonArray.map { it.jsonObject }
        val loaded = ArrayList<Mesh>()
        val info = ArrayList<String>()
        for (spec in meshes) {
            val mesh = Mesh()
            val dropped = booleanArrayOf(false, false, false)
            for ((mode, key) in listOf(0 to "support", 1 to "seam", 2 to "color")) {
                val path = spec[key]?.jsonPrimitive?.content ?: continue
                val head = PaintFile.header(path)
                if (head == null || head.triangles != TRIANGLES || head.color != (mode == 2)) {
                    dropped[mode] = true
                    continue
                }
                mesh.states[mode].putAll(parse(Files.readBytes(path)))
            }
            loaded += mesh
            info += """{"triangles":$TRIANGLES,"supportDropped":${dropped[0]},"seamDropped":${dropped[1]},"colorDropped":${dropped[2]}}"""
        }
        val handle = nextHandle++
        sessions[handle] = loaded
        return PaintCall(code = 0, error = null, bytes = """{"meshes":[${info.joinToString(",")}]}""".encodeToByteArray(), hit = false, handle = handle)
    }

    override fun paintStep(handle: Long, stepJson: String): PaintCall {
        steps++
        val step = Json.parseToJsonElement(stepJson).jsonObject
        val tri = step.getValue("dir").jsonArray[0].jsonPrimitive.double.toInt()
        log += "step tri=$tri state=${step.getValue("state").jsonPrimitive.int} first=${step.getValue("first").jsonPrimitive.boolean}"
        if (step["fill"]?.jsonPrimitive?.boolean == true) log += "fill angle=${step.getValue("angle").jsonPrimitive.int}"
        if (tri < 0) return PaintCall(code = 0, error = null, bytes = null, hit = false, handle = 0)
        val mode = step.getValue("mode").jsonPrimitive.int
        val state = step.getValue("state").jsonPrimitive.int
        val mesh = step.getValue("dir").jsonArray[1].jsonPrimitive.double.toInt()
        val states = sessions.getValue(handle)[mesh].states[mode]
        if (state == 0) states.remove(tri) else states[tri] = state
        return PaintCall(code = 0, error = null, bytes = render(mesh, mode, states), hit = true, handle = 0)
    }

    override fun paintGet(handle: Long, mesh: Int, mode: Int): PaintCall =
        PaintCall(code = 0, error = null, bytes = bytesOf(mode, sessions.getValue(handle)[mesh].states[mode]), hit = false, handle = 0)

    override fun paintSet(handle: Long, mesh: Int, mode: Int, paint: ByteArray): PaintCall {
        val states = sessions.getValue(handle)[mesh].states[mode]
        states.clear()
        if (paint.isNotEmpty()) states.putAll(parse(paint))
        log += "set mesh=$mesh mode=$mode ${states.size}"
        return PaintCall(code = 0, error = null, bytes = render(mesh, mode, states), hit = false, handle = 0)
    }

    override fun paintClear(handle: Long, mode: Int): PaintCall {
        sessions.getValue(handle).forEach { it.states[mode].clear() }
        log += "clear mode=$mode"
        return PaintCall(code = 0, error = null, bytes = byteArrayOf(0, mode.toByte(), 0), hit = false, handle = 0)
    }

    override fun paintRender(handle: Long): PaintCall {
        val meshes = sessions.getValue(handle)
        val bytes = meshes.indices.flatMap { m -> (0..2).flatMap { mode -> render(m, mode, meshes[m].states[mode]).toList() } }.toByteArray()
        return PaintCall(code = 0, error = null, bytes = bytes, hit = false, handle = 0)
    }

    override fun paintClose(handle: Long) {
        closed++
        sessions.remove(handle)
    }

    override fun paintPreview(meshPath: String, part: Boolean, supportPath: String?, seamPath: String?, colorPath: String?): PaintCall =
        PaintCall(code = 0, error = null, bytes = byteArrayOf(0, if (supportPath != null) 1 else 0, if (seamPath != null) 1 else 0, if (colorPath != null) 1 else 0), hit = false, handle = 0)

    /** [remaps] records the requests (spec JSON); [remapMaps] the state maps. */
    val remaps = ArrayList<String>()
    val remapMaps = ArrayList<List<Int>>()

    /** Like the engine: old state i becomes map[i], a file with nothing painted afterwards writes nothing. */
    override fun paintRemapRaw(specJson: String): PaintCall {
        remaps += specJson
        val spec = Json.parseToJsonElement(specJson).jsonObject
        val map = spec.getValue("map").jsonArray.map { it.jsonPrimitive.int }
        remapMaps += map
        val files = spec.getValue("files").jsonArray.map { it.jsonObject }
        val results = files.map { f ->
            val input = f.getValue("in").jsonPrimitive.content
            val bytes = Files.readBytes(input)
            val triangles = PaintFile.header(bytes)?.triangles ?: TRIANGLES
            val states = parse(bytes).mapValues { map[it.value] }.filterValues { it != 0 }
            if (states.isEmpty()) {
                """{"empty":true,"mask":0}"""
            } else {
                val out = pkp3(states, triangles)
                Files.writeBytes(f.getValue("out").jsonPrimitive.content, out)
                """{"empty":false,"mask":${PaintFile.header(out)!!.usedMask}}"""
            }
        }
        return PaintCall(code = 0, error = null, bytes = """{"files":[${results.joinToString(",")}]}""".encodeToByteArray(), hit = false, handle = 0)
    }

    companion object {
        const val TRIANGLES = 12
    }
}
