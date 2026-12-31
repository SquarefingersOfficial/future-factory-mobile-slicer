package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.Transform
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/** Cost of the whole-plate fit check (runs in the background, but must stay bounded); generous bound so CI noise does not trip it. */
class PlateGeometryFitsBenchmarkTest {
    @Test
    fun fitCheckOfSixtyObjectsWithBigHullsStaysUnderABudget() {
        val count = 3000
        val vertices = DoubleArray(count * 3)
        for (i in 0 until count) {
            val a = i * 0.0209
            vertices[i * 3] = 10 * cos(a) * (1 + 0.01 * (i % 7))
            vertices[i * 3 + 1] = 10 * sin(a) * (1 + 0.01 * (i % 5))
            vertices[i * 3 + 2] = (i % 40) * 0.5
        }
        val hull = MeshHull(vertices = vertices, triangles = 578_000)
        val objects = (0 until 60).map { n ->
            ProjectObject(
                id = "o$n",
                name = "o$n",
                meshFile = "m",
                transform = Transform(position = listOf(15.0 + (n % 10) * 22, 15.0 + (n / 10) * 22, 0.0), rotation = listOf(0.0, 0.0, 0.0), scale = listOf(1.0, 1.0, 1.0)),
            )
        }
        val start = TimeSource.Monotonic.markNow()
        val fits = PlateGeometry.fits(objects = objects, hullOf = { hull }, bed = Bed(width = 256.0, depth = 256.0, height = 256.0))
        val ms = start.elapsedNow().inWholeMilliseconds
        println("PK_TIMING fitsBenchmark 60 objects x $count hull vertices $ms ms")
        assertEquals(60, fits.size)
        assertTrue(ms < 5000, "fit check took $ms ms")
    }
}
