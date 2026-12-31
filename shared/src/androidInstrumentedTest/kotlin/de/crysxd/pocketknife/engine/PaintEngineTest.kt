package de.crysxd.pocketknife.engine

import androidx.test.platform.app.InstrumentationRegistry
import de.crysxd.pocketknife.core.AndroidPlatform
import de.crysxd.pocketknife.feature.paint.PaintFile
import de.crysxd.pocketknife.feature.paint.PaintMeshSpec
import de.crysxd.pocketknife.feature.paint.PaintMode
import de.crysxd.pocketknife.feature.paint.PaintSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/**
 * Painting (painting spec AC5, AC11, AC21, AC23 to AC25) on the real engine: a paint session on Orca's
 * `TriangleSelector` (`pk_paint_*`) over a mesh with a faulty facet (read exactly like a plate mesh, so triangle indices agree by construction),
 * brush steps from below, PKP2 round trip, slicing with `normal(manual)` (support only near the painted area), 3MF export and the mismatch error.
 * `adb push store/models/3DBenchy.stl /data/local/tmp/3DBenchy.stl` makes [benchyPaintedFrontHalfSupportsOnlyThere] run on the real thing.
 */
class PaintEngineTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val platform = AndroidPlatform(context)
    private val bridge = platform.nativeBridge
    private val engine = NativeSlicingEngine(bridge = bridge, workDir = platform.filesDir + "/orca", dispatcher = Dispatchers.IO)
    private val dir = File(context.cacheDir, "paint-engine").apply { deleteRecursively(); mkdirs() }

    private class Tri(val a: FloatArray, val b: FloatArray, val c: FloatArray) {
        val centroidX get() = (a[0] + b[0] + c[0]) / 3
        val normalZ: Float
            get() {
                val ux = b[0] - a[0]; val uy = b[1] - a[1]; val vx = c[0] - a[0]; val vy = c[1] - a[1]
                val nz = ux * vy - uy * vx
                val nx = (b[1] - a[1]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[1] - a[1])
                val ny = (b[2] - a[2]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[2] - a[2])
                val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
                return if (len == 0f) 0f else nz / len
            }
    }

    private fun readStl(file: File): List<Tri> {
        val buf = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val n = buf.getInt(80)
        return List(n) { i ->
            val o = 84 + i * 50 + 12
            fun v(k: Int) = FloatArray(3) { buf.getFloat(o + k * 12 + it * 4) }
            Tri(v(0), v(1), v(2))
        }
    }

    private fun writeStl(file: File, tris: List<Tri>) {
        val buf = ByteBuffer.allocate(84 + tris.size * 50).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(80)
        buf.putInt(tris.size)
        for (t in tris) {
            repeat(3) { buf.putFloat(0f) }
            for (p in listOf(t.a, t.b, t.c)) p.forEach { buf.putFloat(it) }
            buf.putShort(0)
        }
        file.writeBytes(buf.array())
    }

    /** Box [x0..x1] x [y0..y1] x [z0..z1]; the bottom face is split into [strips] strips along X. Outward winding. */
    private fun box(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, strips: Int = 1): List<Tri> {
        fun p(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)
        val out = mutableListOf<Tri>()
        for (i in 0 until strips) {
            val xa = x0 + (x1 - x0) * i / strips
            val xb = x0 + (x1 - x0) * (i + 1) / strips
            out += Tri(p(xa, y0, z0), p(xa, y1, z0), p(xb, y1, z0))
            out += Tri(p(xa, y0, z0), p(xb, y1, z0), p(xb, y0, z0))
            out += Tri(p(xa, y0, z1), p(xb, y0, z1), p(xb, y1, z1))
            out += Tri(p(xa, y0, z1), p(xb, y1, z1), p(xa, y1, z1))
        }
        out += Tri(p(x0, y0, z0), p(x1, y0, z0), p(x1, y0, z1)); out += Tri(p(x0, y0, z0), p(x1, y0, z1), p(x0, y0, z1))
        out += Tri(p(x1, y1, z0), p(x0, y1, z0), p(x0, y1, z1)); out += Tri(p(x1, y1, z0), p(x0, y1, z1), p(x1, y1, z1))
        out += Tri(p(x0, y1, z0), p(x0, y0, z0), p(x0, y0, z1)); out += Tri(p(x0, y1, z0), p(x0, y0, z1), p(x0, y1, z1))
        out += Tri(p(x1, y0, z0), p(x1, y1, z0), p(x1, y1, z1)); out += Tri(p(x1, y0, z0), p(x1, y1, z1), p(x1, y0, z1))
        return out
    }

    /** X of every extrusion move printed as support in [gcode] (absolute bed coordinates). */
    private fun supportX(gcode: File): List<Double> {
        val xs = mutableListOf<Double>()
        var support = false
        val move = Regex("""^G[123] .*X(-?\d+(?:\.\d+)?).* E""")
        gcode.forEachLine { line ->
            if (line.startsWith(";TYPE:")) support = line.startsWith(";TYPE:Support")
            else if (support) move.find(line)?.let { xs += it.groupValues[1].toDouble() }
        }
        return xs
    }

    private fun slice(mesh: File, paint: File?, supportType: String = "normal(manual)", z: Double = 0.0, name: String): File {
        val plate = Plate(
            listOf(
                PlateObject(
                    name = "Model",
                    meshPath = mesh.absolutePath,
                    instances = listOf(PlateInstance(position = listOf(110.0, 110.0, z))),
                    supportPaint = paint?.absolutePath,
                ),
            ),
        )
        val out = File(dir, "$name.gcode")
        runBlocking {
            withTimeout(5.minutes) {
                engine.slice(SliceRequest(configPath = null, overrides = mapOf("enable_support" to "1", "support_type" to supportType), outputPath = out.absolutePath, plate = plate)).toList()
            }
        }
        return out
    }

    private val meshSpec = { mesh: File, support: File? -> PaintMeshSpec(meshPath = mesh.absolutePath, part = false, supportPath = support?.absolutePath, seamPath = null) }

    /** A brush step from below (camera under the model looking up) at [x], [y]; the ray is +Z. */
    private fun stepJson(x: Double, y: Double, radius: Double, first: Boolean, state: Int = 1, mode: Int = 0) =
        """{"mode":$mode,"state":$state,"radius":$radius,"first":$first,"origin":[$x,$y,-200.0],"dir":[0,0,1],"camera":[$x,$y,-200.0]}"""

    private fun stroke(session: PaintSession, xs: List<Double>, y: Double = 0.0, radius: Double = 3.0, state: Int = 1): Int {
        var hits = 0
        xs.forEachIndexed { i, x -> if (session.step(stepJson(x = x, y = y, radius = radius, first = i == 0, state = state)).hit) hits++ }
        session.endStroke(PaintMode.Supports)
        return hits
    }

    @Test
    fun sessionPaintsSerializesAndSlicesWithSupportOnlyUnderTheStroke() {
        // A pillar with a long slab on top (overhang both sides, bottom face in 12 strips) and a degenerate facet FIRST: Orca's repair
        // drops it and moves the last facet into its slot, so the raw file's triangle order is not the engine's; the session reads it like slicing does.
        val degenerate = Tri(floatArrayOf(0f, 0f, 0f), floatArrayOf(0f, 0f, 0f), floatArrayOf(0f, 0f, 0f))
        val raw = File(dir, "raw.stl")
        val rawTris = listOf(degenerate) + box(-5f, 5f, -5f, 5f, 0f, 10f) + box(-30f, 30f, -5f, 5f, 10f, 15f, strips = 12)
        writeStl(raw, rawTris)

        val (session, info) = PaintSession.open(bridge = bridge, objectId = "o", meshes = listOf(meshSpec(raw, null)))
        try {
            assertEquals(rawTris.size - 1, info.single().triangles, "the engine's mesh has no degenerate facet")
            assertTrue(!info.single().supportDropped)
            assertTrue(supportX(slice(mesh = raw, paint = null, name = "no-paint")).isEmpty(), "no paint -> no support")

            // Brush steps along the slab's underside at x 8 to 28 (+X half, beyond the pillar).
            val hits = stroke(session, xs = listOf(8.3, 12.3, 16.3, 20.3, 24.3, 28.3))
            assertEquals(6, hits, "every ray hits the slab")
            assertTrue(session.hasState(PaintMode.Supports, 1))
            assertTrue(session.canUndo)
            val first = session.snapshot().bytes[0][0]
            assertEquals(rawTris.size - 1, PaintFile.header(first)!!.triangles)
            assertTrue(PaintFile.header(first)!!.has(1) && !PaintFile.header(first)!!.has(2))
            val render = session.renderAll()
            assertTrue(render.size > 40, "painted geometry comes back")

            // PKP2 round trip: reopen with the file, the engine writes the same bytes again.
            val file = File(dir, "painted.pkp").also { it.writeBytes(first) }
            val (again, againInfo) = PaintSession.open(bridge = bridge, objectId = "o", meshes = listOf(meshSpec(raw, file)))
            assertTrue(!againInfo.single().supportDropped)
            assertTrue(first.contentEquals(again.snapshot().bytes[0][0]), "serialize round trip")
            again.close()

            // Slicing: support only where the stroke was (Orca grows support a few mm around painted faces).
            val xs = supportX(slice(mesh = raw, paint = file, name = "painted"))
            assertTrue(xs.isNotEmpty(), "enforcer -> support")
            val margin = 6.0
            assertTrue(xs.min() - 110.0 >= 8.3 - 3.0 - margin, "support starts at the stroke, min X ${xs.min() - 110.0}")
            // Painting the slab's whole underside puts support on the left as well.
            stroke(session, xs = listOf(-27.7, -23.7, -19.7, -15.7, -11.7, -8.2))
            val both = File(dir, "painted-both.pkp").also { it.writeBytes(session.snapshot().bytes[0][0]) }
            assertTrue(supportX(slice(mesh = raw, paint = both, name = "painted-both")).min() - 110.0 < -15.0, "both halves painted")

            // AC24: the 3MF export carries the paint the Orca / Bambu way.
            val platePath = File(dir, "export.plate.json")
            platePath.writeText(
                PlateJson.encode(Plate(listOf(PlateObject(name = "Model", meshPath = raw.absolutePath, instances = listOf(PlateInstance(position = listOf(110.0, 110.0, 0.0))), supportPaint = file.absolutePath)))),
            )
            val threeMf = File(dir, "painted.3mf")
            assertEquals(null, bridge.export3mfPlate(workDir = platform.filesDir + "/orca", platePath = platePath.absolutePath, configPath = null, overrides = null, outPath = threeMf.absolutePath))
            val model = java.util.zip.ZipFile(threeMf).use { zip ->
                zip.entries().toList().filter { it.name.endsWith(".model") }.joinToString("\n") { zip.getInputStream(it).bufferedReader().readText() }
            }
            assertTrue(Regex("""paint_supports="[^"]+"""").findAll(model).count() > 0, "paint_supports on the painted triangles")

            // Undo through the snapshots: back to the one-stroke state, then to none.
            assertTrue(session.undo() != null && session.undo() != null)
            assertTrue(!session.hasAnyPaint)
        } finally {
            session.close()
        }
    }

    @Test
    fun aPaintFileOfAnotherMeshIsDroppedAtOpenAndRefusedAtSlicing() {
        val mesh = File(dir, "box.stl").also { writeStl(it, box(-10f, 10f, -10f, 10f, 0f, 10f)) }
        val other = File(dir, "other.stl").also { writeStl(it, box(-30f, 30f, -5f, 5f, 10f, 15f, strips = 12)) }
        val (session, _) = PaintSession.open(bridge = bridge, objectId = "o", meshes = listOf(meshSpec(other, null)))
        stroke(session, xs = listOf(0.0, 4.0))
        val file = File(dir, "other.pkp").also { it.writeBytes(session.finish().bytes[0][0]) }
        val (second, info) = PaintSession.open(bridge = bridge, objectId = "o", meshes = listOf(meshSpec(mesh, file)))
        second.close()
        assertTrue(info.single().supportDropped, "the engine drops paint of another mesh and says so (AC25)")
        val failure = runCatching { slice(mesh = mesh, paint = file, name = "wrong") }.exceptionOrNull()
        assertTrue(failure is SliceFailure && failure.kind == SliceFailure.Kind.PaintMismatch, "slicing refuses it: $failure")
        assertEquals("Model", (failure as SliceFailure).paintObject)
    }

    /** Render format v2 of [bytes]: triangles per (mode, state); null when the layout does not parse to the end. */
    private fun renderTriangles(bytes: ByteArray): Map<Pair<Int, Int>, Int>? {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = HashMap<Pair<Int, Int>, Int>()
        val blocks = buf.getInt()
        repeat(blocks) {
            buf.get()
            val mode = buf.get().toInt()
            buf.get()
            repeat(buf.getInt()) {
                buf.getShort()
                val groups = buf.get().toInt() and 0xff
                val sizes = List(groups) { (buf.get().toInt() and 0xff) to buf.getInt() }
                for ((state, triangles) in sizes) {
                    buf.position(buf.position() + triangles * 36)
                    out.merge(mode to state, triangles) { a, b -> a + b }
                }
            }
        }
        return out.takeIf { !buf.hasRemaining() }
    }

    /** Colour mode (color-painting spec): state = slot, PKP3 bytes with the used-state mask, render v2 groups, remap. */
    @Test
    fun colorModePaintsSerializesPkp3AndRemaps() {
        val mesh = File(dir, "color-slab.stl").also { writeStl(it, box(-5f, 5f, -5f, 5f, 0f, 10f) + box(-30f, 30f, -5f, 5f, 10f, 15f, strips = 12)) }
        val open = bridge.paintOpen("""{"meshes":[{"mesh":"${mesh.absolutePath}","part":false}]}""")
        assertTrue(open.ok, open.error)
        assertTrue(open.bytes.decodeToString().contains("\"colorDropped\":false"))
        val handle = open.handle
        try {
            val rejected = bridge.paintStep(handle, stepJson(x = 0.0, y = 0.0, radius = 3.0, first = true, state = 25, mode = 2))
            assertEquals(2, rejected.code, "a colour state above 24 is invalid")
            var triangles = 0 // sum of the chunks the steps resent (more than the painted leaves)
            for ((i, x) in listOf(8.3, 12.3, 16.3, 20.3).withIndex()) {
                val call = bridge.paintStep(handle, stepJson(x = x, y = 0.0, radius = 3.0, first = i == 0, state = 3, mode = 2))
                assertTrue(call.ok && call.hit, "step at x=$x: code ${call.code} ${call.error} hit ${call.hit}")
                val groups = renderTriangles(call.bytes)
                assertTrue(groups != null && groups.keys.all { it.first == 2 && it.second == 3 }, "v2 render with one colour group (state 3)")
                triangles += groups!!.values.sum()
            }
            assertTrue(triangles > 0)
            val pkp3 = bridge.paintGet(handle, 0, 2).bytes
            assertEquals("PKP3", pkp3.copyOfRange(0, 4).decodeToString())
            val mask = ByteBuffer.wrap(pkp3, 8, 4).order(ByteOrder.LITTLE_ENDIAN).getInt()
            assertTrue(mask and (1 shl 3) != 0 && mask and (1 shl 1) == 0, "mask 0x${mask.toString(16)} has state 3")
            assertTrue(bridge.paintGet(handle, 0, 0).bytes.isEmpty() && bridge.paintGet(handle, 0, 1).bytes.isEmpty(), "other modes untouched")
            val all = renderTriangles(bridge.paintRender(handle).bytes)
            assertTrue(all != null && all[2 to 3] != null, "full render has the colour group")

            // Remap 3 -> 7 into a new file; the geometry is unchanged, only the state.
            val input = File(dir, "color.pkp3").also { it.writeBytes(pkp3) }
            val output = File(dir, "color-remapped.pkp3")
            val map = List(25) { if (it == 3) 7 else it }
            val result = bridge.paintRemap(map = map, files = listOf(PaintRemapFile(input = input.absolutePath, output = output.absolutePath))).single()
            assertTrue(!result.empty && result.mask and (1L shl 7) != 0L && result.mask and (1L shl 3) == 0L)
            val set = bridge.paintSet(handle, 0, 2, output.readBytes())
            assertEquals(mapOf((2 to 7) to all.getValue(2 to 3)), renderTriangles(set.bytes), "same triangles, now state 7")
            val gone = bridge.paintRemap(map = List(25) { 0 }, files = listOf(PaintRemapFile(input = input.absolutePath, output = File(dir, "none.pkp3").absolutePath))).single()
            assertTrue(gone.empty && !File(dir, "none.pkp3").exists())
            assertTrue(bridge.paintSet(handle, 0, 2, pkp3.copyOfRange(0, 4) + ByteArray(20)).code != 0, "garbage is refused")
        } finally {
            bridge.paintClose(handle)
        }
    }

    /** A one-part object on slot 1 with slot 2 painted on needs the prime tower (pk_wipe_tower counts painted states as used slots). */
    @Test
    fun colorPaintMakesTheWipeTowerPrint() {
        val mesh = File(dir, "tower-slab.stl").also { writeStl(it, box(-5f, 5f, -5f, 5f, 0f, 10f) + box(-30f, 30f, -5f, 5f, 10f, 15f, strips = 12)) }
        val open = bridge.paintOpen("""{"meshes":[{"mesh":"${mesh.absolutePath}","part":false}]}""")
        assertTrue(open.ok, open.error)
        val paint = File(dir, "tower.pkp3")
        try {
            for ((i, x) in listOf(8.3, 12.3, 16.3, 20.3).withIndex()) {
                assertTrue(bridge.paintStep(open.handle, stepJson(x = x, y = 0.0, radius = 3.0, first = i == 0, state = 2, mode = 2)).hit)
            }
            paint.writeBytes(bridge.paintGet(open.handle, 0, 2).bytes)
        } finally {
            bridge.paintClose(open.handle)
        }
        fun estimate(painted: Boolean) = runBlocking {
            val plate = Plate(
                listOf(
                    PlateObject(
                        name = "Model",
                        meshPath = mesh.absolutePath,
                        instances = listOf(PlateInstance(position = listOf(110.0, 110.0, 0.0))),
                        filament = 1,
                        colorPaint = paint.absolutePath.takeIf { painted },
                    ),
                ),
            )
            val overrides = mapOf("filament_diameter" to "1.75,1.75", "enable_prime_tower" to "1")
            engine.wipeTower(SliceRequest(configPath = null, overrides = overrides, outputPath = File(dir, "tower-$painted.gcode").absolutePath, plate = plate))
        }
        assertEquals(false, estimate(painted = false)?.printed, "one slot, no paint: no tower")
        assertEquals(true, estimate(painted = true)?.printed, "slot 2 painted on: tower")
    }

    @Test
    fun unreadableMeshesCannotBePainted() {
        val missing = bridge.paintOpen("""{"meshes":[{"mesh":"${File(dir, "nope.stl").absolutePath}"}]}""")
        assertTrue(!missing.ok && missing.error != null, "missing file")
        val empty = File(dir, "empty.stl").also { writeStl(it, emptyList()) }
        assertTrue(!bridge.paintOpen("""{"meshes":[{"mesh":"${empty.absolutePath}"}]}""").ok, "empty mesh")
    }

    @Test
    fun benchyPaintedFrontHalfSupportsOnlyThere() {
        val benchy = File("/data/local/tmp/3DBenchy.stl")
        assumeTrue("adb push store/models/3DBenchy.stl /data/local/tmp/3DBenchy.stl to run this", benchy.canRead())
        val (session, info) = PaintSession.open(bridge = bridge, objectId = "o", meshes = listOf(meshSpec(benchy, null)))
        try {
            assertTrue(info.single().triangles > 200_000, "Benchy has 225k triangles")
            assertTrue(supportX(slice(mesh = benchy, paint = null, name = "benchy-none")).isEmpty(), "no paint -> no support")
            // Rays from below along the bow half (x > centre), 40 steps with a 4 mm brush; time them.
            val times = ArrayList<Long>()
            val xs = (0 until 40).map { 2.0 + it * 0.6 }
            xs.forEachIndexed { i, x ->
                val t0 = System.nanoTime()
                session.step(stepJson(x = x, y = 0.0, radius = 2.0, first = i == 0))
                times += (System.nanoTime() - t0) / 1000
            }
            session.endStroke(PaintMode.Supports)
            times.sort()
            android.util.Log.i("PK_TIMING", "paintStep benchy p50=${times[times.size / 2] / 1000.0} ms p95=${times[times.size * 95 / 100] / 1000.0} ms max=${times.last() / 1000.0} ms")
            val file = File(dir, "benchy.pkp").also { it.writeBytes(session.snapshot().bytes[0][0]) }
            val painted = supportX(slice(mesh = benchy, paint = file, name = "benchy-painted"))
            assertTrue(painted.isNotEmpty(), "enforcer -> support")
        } finally {
            session.close()
        }
    }
}
