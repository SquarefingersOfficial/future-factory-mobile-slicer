package de.crysxd.pocketknife.feature.arrange

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConvexHull3Test {

    @Test
    fun cubeWithInteriorPointsKeepsEightCorners() {
        val r = Random(1)
        val points = ArrayList<Double>()
        for (i in 0..1) for (j in 0..1) for (k in 0..1) {
            points += i * 10.0
            points += j * 10.0
            points += k * 10.0
        }
        repeat(500) {
            points += r.nextDouble(0.5, 9.5)
            points += r.nextDouble(0.5, 9.5)
            points += r.nextDouble(0.5, 9.5)
        }
        val hull = ConvexHull3.vertices(points.toDoubleArray())
        assertEquals(8, hull.size / 3)
    }

    @Test
    fun sphereHullKeepsTheExtremes() {
        val r = Random(2)
        val points = DoubleArray(3 * 3000)
        for (i in 0 until 3000) {
            var x: Double
            var y: Double
            var z: Double
            do {
                x = r.nextDouble(-1.0, 1.0)
                y = r.nextDouble(-1.0, 1.0)
                z = r.nextDouble(-1.0, 1.0)
            } while (x * x + y * y + z * z > 1.0 || x * x + y * y + z * z < 0.1)
            val len = kotlin.math.sqrt(x * x + y * y + z * z)
            points[i * 3] = 50 * x / len
            points[i * 3 + 1] = 50 * y / len
            points[i * 3 + 2] = 50 * z / len
        }
        val hull = ConvexHull3.vertices(points)
        // Every input point lies inside the hull's bounds and the hull keeps all extremes along many directions.
        for (d in 0 until 40) {
            val ux = r.nextDouble(-1.0, 1.0)
            val uy = r.nextDouble(-1.0, 1.0)
            val uz = r.nextDouble(-1.0, 1.0)
            fun best(p: DoubleArray) = (0 until p.size / 3).maxOf { p[it * 3] * ux + p[it * 3 + 1] * uy + p[it * 3 + 2] * uz }
            assertTrue(abs(best(points) - best(hull)) < 1e-9, "direction $d")
        }
        assertTrue(hull.size / 3 <= 3000)
    }

    @Test
    fun flatPointSetFallsBackWithoutCrashing() {
        val points = DoubleArray(3 * 100) { if (it % 3 == 2) 0.0 else (it % 17).toDouble() }
        val hull = ConvexHull3.vertices(points)
        assertTrue(hull.isNotEmpty())
    }

    @Test
    fun meshHullOfAFileHasTheMeshBounds() {
        val dir = de.crysxd.pocketknife.TestFiles.newDir()
        de.crysxd.pocketknife.TestFiles.write("$dir/a.stl", de.crysxd.pocketknife.TestFiles.boxStl(x = 10f, y = 20f, z = 30f))
        val hull = MeshHull.load("$dir/a.stl")
        assertEquals(8, hull.count)
        assertEquals(12L, hull.triangles)
        assertEquals(listOf(0.0, 0.0, 0.0, 10.0, 20.0, 30.0), hull.bounds.toList())
        // Stored next to the mesh and read back.
        assertTrue(de.crysxd.pocketknife.core.Files.exists("$dir/a.hull"))
        assertEquals(8, MeshHull.load("$dir/a.stl").count)
    }
}
