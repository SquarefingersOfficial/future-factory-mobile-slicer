package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.TestFiles
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.writeFloatLe
import kotlinx.io.writeIntLe
import kotlinx.io.writeShortLe
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.TimeSource

class MeshHullTest {

    /** Binary STL of a lat / long sphere (radius 50, centre 50 / 60 / 70) with `2 * segments * rings` triangles, scaled by [squash] in z. */
    private fun sphereStl(path: String, segments: Int, rings: Int, squash: Double = 1.0) {
        fun point(i: Int, j: Int, out: FloatArray) {
            val theta = PI * j / rings
            val phi = 2 * PI * (i % segments) / segments
            out[0] = (50 + 50 * sin(theta) * cos(phi)).toFloat()
            out[1] = (60 + 50 * sin(theta) * sin(phi)).toFloat()
            out[2] = (70 + 50 * squash * cos(theta)).toFloat()
        }
        SystemFileSystem.sink(Path(path)).buffered().use { sink ->
            sink.write(ByteArray(80))
            sink.writeIntLe(2 * segments * rings)
            val a = FloatArray(3)
            val b = FloatArray(3)
            val c = FloatArray(3)
            val d = FloatArray(3)
            fun tri(p: FloatArray, q: FloatArray, r: FloatArray) {
                repeat(3) { sink.writeFloatLe(0f) }
                for (v in listOf(p, q, r)) for (k in 0..2) sink.writeFloatLe(v[k])
                sink.writeShortLe(0)
            }
            for (j in 0 until rings) for (i in 0 until segments) {
                point(i, j, a); point(i + 1, j, b); point(i, j + 1, c); point(i + 1, j + 1, d)
                tri(a, c, b)
                tri(b, c, d)
            }
        }
    }

    /** The hull reaches every input vertex's extent along 300 random directions (within 1e-6 of the model size), so it contains them. */
    private fun assertContainsSphere(hull: MeshHull, segments: Int, rings: Int, squash: Double) {
        val r = Random(11)
        val dirs = Array(300) { doubleArrayOf(r.nextDouble(-1.0, 1.0), r.nextDouble(-1.0, 1.0), r.nextDouble(-1.0, 1.0)).let { d -> val l = kotlin.math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]); doubleArrayOf(d[0] / l, d[1] / l, d[2] / l) } }
        val best = DoubleArray(dirs.size) { Double.NEGATIVE_INFINITY }
        for (j in 0..rings) for (i in 0 until segments) {
            val theta = PI * j / rings
            val phi = 2 * PI * i / segments
            val x = (50 + 50 * sin(theta) * cos(phi)).toFloat().toDouble()
            val y = (60 + 50 * sin(theta) * sin(phi)).toFloat().toDouble()
            val z = (70 + 50 * squash * cos(theta)).toFloat().toDouble()
            for (k in dirs.indices) best[k] = maxOf(best[k], x * dirs[k][0] + y * dirs[k][1] + z * dirs[k][2])
        }
        for (k in dirs.indices) {
            val reach = (0 until hull.count).maxOf { hull.vertices[it * 3] * dirs[k][0] + hull.vertices[it * 3 + 1] * dirs[k][1] + hull.vertices[it * 3 + 2] * dirs[k][2] }
            assertTrue(best[k] - reach <= 1e-6 * 100, "direction $k: input reaches ${best[k] - reach} beyond the hull")
        }
    }

    @Test
    fun sphereWith500kTrianglesIsCorrectAndFast() {
        val dir = TestFiles.newDir()
        sphereStl("$dir/s.stl", segments = 500, rings = 500)
        val started = TimeSource.Monotonic.markNow()
        val hull = MeshHull.compute("$dir/s.stl")
        println("500k sphere hull: ${started.elapsedNow()}")
        assertEquals(500_000L, hull.triangles)
        assertContainsSphere(hull, 500, 500, 1.0)
        assertTrue(hull.count > 1000)
        assertEquals(listOf(0.0, 10.0, 20.0), hull.bounds.take(3).map { kotlin.math.round(it) })
    }

    @Test
    fun sphereWith2MTrianglesWorks() {
        val dir = TestFiles.newDir()
        sphereStl("$dir/s.stl", segments = 1000, rings = 1000, squash = 0.4)
        val started = TimeSource.Monotonic.markNow()
        val hull = MeshHull.compute("$dir/s.stl")
        println("2M ellipsoid hull: ${started.elapsedNow()}")
        assertEquals(2_000_000L, hull.triangles)
        assertContainsSphere(hull, 1000, 1000, 0.4)
    }

    @Test
    fun flatMeshStillGivesAHull() {
        val dir = TestFiles.newDir()
        sphereStl("$dir/s.stl", segments = 20, rings = 10, squash = 0.0)
        val hull = MeshHull.compute("$dir/s.stl")
        assertTrue(hull.count in 3..60)
        assertTrue(hull.bounds[5] - hull.bounds[2] < 1e-3)
    }

    @Test
    fun duplicateAndCollinearPointsAreFine() {
        val same = DoubleArray(3 * 50) { 5.0 }
        assertEquals(1, ConvexHull3.vertices(same).size / 3)
        val line = DoubleArray(3 * 40) { if (it % 3 == 0) (it / 3).toDouble() else 1.0 }
        val hull = ConvexHull3.vertices(line)
        assertTrue(hull.isNotEmpty())
        assertTrue((0 until hull.size / 3).any { hull[it * 3] == 0.0 })
        assertTrue((0 until hull.size / 3).any { hull[it * 3] == 39.0 })
    }

    @Test
    fun randomCloudHullContainsEveryPoint() {
        val r = Random(7)
        val points = DoubleArray(3 * 20000) { r.nextDouble(-30.0, 30.0) }
        val hull = ConvexHull3.vertices(points)
        val planes = ConvexHull3.planes(points)!!
        for (i in 0 until points.size / 3) {
            var k = 0
            while (k < planes.size) {
                assertTrue(planes[k] * points[i * 3] + planes[k + 1] * points[i * 3 + 1] + planes[k + 2] * points[i * 3 + 2] - planes[k + 3] <= 1e-5)
                k += 4
            }
        }
        assertTrue(hull.size / 3 < 20000)
    }
}
