package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.feature.project.Transform
import de.crysxd.pocketknife.model.Point2
import de.crysxd.pocketknife.model.StlReader
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Exact "do these two models overlap on the bed" for models whose convex footprints overlap (AC5). Convex footprints call nested
 * models (hooks, clamps, C shapes turned into each other) overlapping when they are not. Both meshes' triangles are
 * projected onto the bed and rasterised into a grid over the region where the two footprints meet; they overlap when a cell centre lies
 * inside triangles of both. Reads both STL files; blocking, call off the main thread.
 */
object ExactOverlap {

    /** Grid resolution: at most this many cells along the longer side of the shared region, cells never smaller than [MIN_CELL] mm. */
    private const val MAX_CELLS = 256
    private const val MIN_CELL = 0.25

    /** Vertices per read chunk; a multiple of 3 so a chunk always holds whole triangles. */
    private const val CHUNK = 30_000

    fun overlap(
        pathA: String,
        transformA: Transform,
        footprintA: List<Point2>,
        pathB: String,
        transformB: Transform,
        footprintB: List<Point2>,
    ): Boolean {
        val minX = max(footprintA.minOf { it.first }, footprintB.minOf { it.first })
        val minY = max(footprintA.minOf { it.second }, footprintB.minOf { it.second })
        val maxX = min(footprintA.maxOf { it.first }, footprintB.maxOf { it.first })
        val maxY = min(footprintA.maxOf { it.second }, footprintB.maxOf { it.second })
        if (maxX <= minX || maxY <= minY) return false
        val cell = max(MIN_CELL, max(maxX - minX, maxY - minY) / MAX_CELLS)
        val nx = max(1, ceil((maxX - minX) / cell).toInt())
        val ny = max(1, ceil((maxY - minY) / cell).toInt())
        val grid = Grid(minX = minX, minY = minY, cell = cell, nx = nx, ny = ny)
        val a = grid.rasterise(pathA, transformA)
        if (a.none { it }) return false
        val b = grid.rasterise(pathB, transformB)
        return a.indices.any { a[it] && b[it] }
    }

    private class Grid(val minX: Double, val minY: Double, val cell: Double, val nx: Int, val ny: Int) {

        /** Cells whose centre lies inside the projection of a triangle of the mesh at [path] placed with [transform]. */
        fun rasterise(path: String, transform: Transform): BooleanArray {
            val out = BooleanArray(nx * ny)
            val m = PlateGeometry.matrix(transform).m
            val p = transform.position
            StlReader.readVertices(path = path, chunkVertices = CHUNK) { v, count ->
                var i = 0
                while (i + 2 < count) {
                    val x0 = m[0] * v[i * 3] + m[1] * v[i * 3 + 1] + m[2] * v[i * 3 + 2] + p[0]
                    val y0 = m[3] * v[i * 3] + m[4] * v[i * 3 + 1] + m[5] * v[i * 3 + 2] + p[1]
                    val j = i + 1
                    val x1 = m[0] * v[j * 3] + m[1] * v[j * 3 + 1] + m[2] * v[j * 3 + 2] + p[0]
                    val y1 = m[3] * v[j * 3] + m[4] * v[j * 3 + 1] + m[5] * v[j * 3 + 2] + p[1]
                    val k = i + 2
                    val x2 = m[0] * v[k * 3] + m[1] * v[k * 3 + 1] + m[2] * v[k * 3 + 2] + p[0]
                    val y2 = m[3] * v[k * 3] + m[4] * v[k * 3 + 1] + m[5] * v[k * 3 + 2] + p[1]
                    fill(out, x0, y0, x1, y1, x2, y2)
                    i += 3
                }
            }
            return out
        }

        private fun fill(out: BooleanArray, x0: Double, y0: Double, x1: Double, y1: Double, x2: Double, y2: Double) {
            val area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0)
            if (kotlin.math.abs(area) < 1e-12) return // seen edge-on (vertical wall): the mesh's other triangles cover it
            // Cells whose centre (minX + (c + 0.5) * cell) can lie in the triangle's bounds.
            val c0 = max(0, ceil((min(x0, min(x1, x2)) - minX) / cell - 0.5).toInt())
            val c1 = min(nx - 1, floor((max(x0, max(x1, x2)) - minX) / cell - 0.5).toInt())
            val r0 = max(0, ceil((min(y0, min(y1, y2)) - minY) / cell - 0.5).toInt())
            val r1 = min(ny - 1, floor((max(y0, max(y1, y2)) - minY) / cell - 0.5).toInt())
            if (c0 > c1 || r0 > r1) return
            val sign = if (area > 0) 1.0 else -1.0
            for (r in r0..r1) {
                val y = minY + (r + 0.5) * cell
                for (c in c0..c1) {
                    val idx = r * nx + c
                    if (out[idx]) continue
                    val x = minX + (c + 0.5) * cell
                    val e0 = ((x1 - x0) * (y - y0) - (y1 - y0) * (x - x0)) * sign
                    val e1 = ((x2 - x1) * (y - y1) - (y2 - y1) * (x - x1)) * sign
                    val e2 = ((x0 - x2) * (y - y2) - (y0 - y2) * (x - x2)) * sign
                    if (e0 >= 0 && e1 >= 0 && e2 >= 0) out[idx] = true
                }
            }
        }
    }
}
