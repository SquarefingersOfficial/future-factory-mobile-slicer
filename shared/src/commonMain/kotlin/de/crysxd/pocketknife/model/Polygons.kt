package de.crysxd.pocketknife.model

import kotlin.math.abs
import kotlin.math.hypot

/** 2D point in bed coordinates (mm). */
typealias Point2 = Pair<Double, Double>

/** Small 2D polygon helpers for footprints (convex) and beds. */
object Polygons {

    /** Convex hull (monotone chain), counter-clockwise, no repeated first point. */
    fun convexHull(points: List<Point2>): List<Point2> {
        val sorted = points.distinct().sortedWith(compareBy({ it.first }, { it.second }))
        if (sorted.size < 3) return sorted
        fun cross(o: Point2, a: Point2, b: Point2) = (a.first - o.first) * (b.second - o.second) - (a.second - o.second) * (b.first - o.first)
        val lower = ArrayList<Point2>()
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0) lower.removeAt(lower.size - 1)
            lower += p
        }
        val upper = ArrayList<Point2>()
        for (p in sorted.asReversed()) {
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0) upper.removeAt(upper.size - 1)
            upper += p
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        return lower + upper
    }

    /**
     * Two convex polygons overlap by more than [tolerance] mm (separating axis test: the smallest penetration over all edge normals).
     * Touching polygons or a sliver below [tolerance] do not count.
     */
    fun overlap(a: List<Point2>, b: List<Point2>, tolerance: Double = 0.01): Boolean {
        if (a.size < 3 || b.size < 3) return false
        var minDepth = Double.POSITIVE_INFINITY
        for (poly in listOf(a, b)) {
            for (i in poly.indices) {
                val p = poly[i]
                val q = poly[(i + 1) % poly.size]
                val nx = q.second - p.second
                val ny = p.first - q.first
                val len = hypot(nx, ny)
                if (len < 1e-12) continue
                val ux = nx / len
                val uy = ny / len
                val (minA, maxA) = project(a, ux, uy)
                val (minB, maxB) = project(b, ux, uy)
                val depth = minOf(maxA, maxB) - maxOf(minA, minB)
                if (depth <= tolerance) return false
                minDepth = minOf(minDepth, depth)
            }
        }
        return minDepth.isFinite()
    }

    private fun project(poly: List<Point2>, ux: Double, uy: Double): Pair<Double, Double> {
        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY
        for ((x, y) in poly) {
            val v = x * ux + y * uy
            if (v < lo) lo = v
            if (v > hi) hi = v
        }
        return lo to hi
    }

    fun rectangle(x: Double, y: Double, w: Double, d: Double): List<Point2> = listOf(x to y, x + w to y, x + w to y + d, x to y + d)

    /** Even-odd test; points on the outline count as inside (tolerance [eps]). */
    fun contains(polygon: List<Point2>, x: Double, y: Double, eps: Double = 1e-6): Boolean {
        var result = false
        var j = polygon.lastIndex
        for (i in polygon.indices) {
            val (xi, yi) = polygon[i]
            val (xj, yj) = polygon[j]
            if (onSegment(x, y, xi, yi, xj, yj, eps)) return true
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) result = !result
            j = i
        }
        return result
    }

    private fun onSegment(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double, eps: Double): Boolean {
        val cross = (px - ax) * (by - ay) - (py - ay) * (bx - ax)
        if (abs(cross) > eps * (abs(bx - ax) + abs(by - ay) + 1)) return false
        return px >= minOf(ax, bx) - eps && px <= maxOf(ax, bx) + eps && py >= minOf(ay, by) - eps && py <= maxOf(ay, by) + eps
    }
}
