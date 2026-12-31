package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.Transform
import de.crysxd.pocketknife.model.Point2
import de.crysxd.pocketknife.model.Polygons

/** World bounds of an object (bed coordinates, mm). */
data class Bounds(
    val minX: Double,
    val minY: Double,
    val minZ: Double,
    val maxX: Double,
    val maxY: Double,
    val maxZ: Double,
) {
    val sizeX: Double get() = maxX - minX
    val sizeY: Double get() = maxY - minY
    val sizeZ: Double get() = maxZ - minZ
    val centreX: Double get() = (minX + maxX) / 2
    val centreY: Double get() = (minY + maxY) / 2
}

/** Why an object is drawn red (AC5). */
data class Fit(
    /** Any part outside the printable area or higher than the printer: blocks Slice. */
    val outside: Boolean = false,
    /** Overlaps another object: non-blocking warning. */
    val overlaps: Boolean = false,
    /** Overlaps an excluded area: non-blocking warning. */
    val excluded: Boolean = false,
) {
    val error: Boolean get() = outside || overlaps || excluded
}

/** Geometry of objects on the plate, computed from the mesh hulls (`world = position + R * S * mesh`). */
object PlateGeometry {

    fun matrix(transform: Transform): Mat3 =
        Orientation.fromEuler(transform.rotation).scaledColumns(transform.scale[0], transform.scale[1], transform.scale[2])

    /** Bounds with the object's origin at 0 (add [Transform.position] for world bounds). */
    fun boundsAtOrigin(hull: MeshHull, rotation: List<Double>, scale: List<Double>): Bounds {
        val m = Orientation.fromEuler(rotation).scaledColumns(scale[0], scale[1], scale[2])
        return boundsOf(hull, m)
    }

    fun bounds(hull: MeshHull, transform: Transform): Bounds {
        val b = boundsOf(hull, matrix(transform))
        val p = transform.position
        return Bounds(b.minX + p[0], b.minY + p[1], b.minZ + p[2], b.maxX + p[0], b.maxY + p[1], b.maxZ + p[2])
    }

    private fun boundsOf(hull: MeshHull, m: Mat3): Bounds {
        var minX = Double.POSITIVE_INFINITY
        var minY = minX
        var minZ = minX
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = maxX
        var maxZ = maxX
        val v = hull.vertices
        val a = m.m
        for (i in 0 until hull.count) {
            val x = v[i * 3]
            val y = v[i * 3 + 1]
            val z = v[i * 3 + 2]
            val wx = a[0] * x + a[1] * y + a[2] * z
            val wy = a[3] * x + a[4] * y + a[5] * z
            val wz = a[6] * x + a[7] * y + a[8] * z
            if (wx < minX) minX = wx
            if (wx > maxX) maxX = wx
            if (wy < minY) minY = wy
            if (wy > maxY) maxY = wy
            if (wz < minZ) minZ = wz
            if (wz > maxZ) maxZ = wz
        }
        return Bounds(minX, minY, minZ, maxX, maxY, maxZ)
    }

    /** Convex 2D footprint on the bed (bed coordinates). */
    fun footprint(hull: MeshHull, transform: Transform): List<Point2> {
        val m = matrix(transform).m
        val p = transform.position
        val v = hull.vertices
        val points = ArrayList<Point2>(hull.count)
        for (i in 0 until hull.count) {
            val x = v[i * 3]
            val y = v[i * 3 + 1]
            val z = v[i * 3 + 2]
            points += (m[0] * x + m[1] * y + m[2] * z + p[0]) to (m[3] * x + m[4] * y + m[5] * z + p[1])
        }
        return Polygons.convexHull(points)
    }

    /**
     * Fit states of every object (AC5), by object id. [hullOf] returns the hull of an object's mesh. [exact] confirms an overlap of two
     * convex footprints with the real meshes ([ExactOverlap]); without it a convex overlap counts.
     */
    fun fits(
        objects: List<ProjectObject>,
        hullOf: (ProjectObject) -> MeshHull?,
        bed: Bed,
        exact: ((a: ProjectObject, footprintA: List<Point2>, b: ProjectObject, footprintB: List<Point2>) -> Boolean)? = null,
    ): Map<String, Fit> {
        val footprints = HashMap<String, List<Point2>>()
        val boxes = HashMap<String, DoubleArray>()
        val heights = HashMap<String, Double>()
        for (o in objects) {
            val hull = hullOf(o) ?: continue
            val fp = footprint(hull, o.transform)
            footprints[o.id] = fp
            boxes[o.id] = doubleArrayOf(fp.minOf { it.first }, fp.minOf { it.second }, fp.maxOf { it.first }, fp.maxOf { it.second })
            heights[o.id] = bounds(hull, o.transform).maxZ
        }
        return objects.associate { o ->
            val mine = footprints[o.id]
            if (mine == null) {
                o.id to Fit()
            } else {
                o.id to Fit(
                    outside = !bed.contains(mine, heights.getValue(o.id)),
                    overlaps = objects.any { other ->
                        val theirs = footprints[other.id]
                        other.id != o.id && theirs != null && boxesTouch(boxes[o.id], boxes[other.id]) && Polygons.overlap(mine, theirs) &&
                            (exact == null || exact(o, mine, other, theirs))
                    },
                    excluded = bed.overlapsExcluded(mine),
                )
            }
        }
    }

    /** Distance between two disjoint convex footprints (mm; 0 when they touch or overlap). */
    fun gap(a: List<Point2>, b: List<Point2>): Double {
        if (Polygons.overlap(a, b)) return 0.0
        fun pointToPolygon(p: Point2, poly: List<Point2>): Double = poly.indices.minOf { i ->
            val (ax, ay) = poly[i]
            val (bx, by) = poly[(i + 1) % poly.size]
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 < 1e-12) 0.0 else (((p.first - ax) * dx + (p.second - ay) * dy) / len2).coerceIn(0.0, 1.0)
            kotlin.math.hypot(p.first - (ax + t * dx), p.second - (ay + t * dy))
        }
        return minOf(a.minOf { pointToPolygon(it, b) }, b.minOf { pointToPolygon(it, a) })
    }

    /** Indices of [Bed.excluded] that any object's footprint overlaps (the canvas tints those areas stronger, AC5). */
    fun hotExcluded(objects: List<ProjectObject>, hullOf: (ProjectObject) -> MeshHull?, bed: Bed): List<Int> {
        if (bed.excluded.isEmpty()) return emptyList()
        val footprints = objects.mapNotNull { o -> hullOf(o)?.let { footprint(it, o.transform) } }
        return bed.excluded.indices.filter { i ->
            val area = bed.excluded[i].let { Polygons.rectangle(it.x, it.y, it.w, it.d) }
            footprints.any { Polygons.overlap(it, area) }
        }
    }

    private fun boxesTouch(a: DoubleArray?, b: DoubleArray?): Boolean =
        a != null && b != null && a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3]
}
