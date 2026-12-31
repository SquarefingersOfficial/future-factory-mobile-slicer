package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.feature.project.Transform
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Rotation axis of the Rotate panel (AC15); the order of the panel is Z, X, Y. */
enum class PlateAxis(val index: Int) { X(0), Y(1), Z(2) }

/**
 * Transform operations of the arrange tools (spec arrange-objects.md). Pure: every function takes the mesh hull and the object's
 * transform and returns the new transform. All of them keep the footprint centre where the spec says and drop the object onto the bed
 * (lowest point at Z 0). Nothing is clamped to the bed.
 */
object PlateOps {
    const val MIN_SCALE = 0.01
    const val MAX_SCALE = 100.0

    /** Margin of "Scale to fit bed" (AC19), mm. */
    const val FIT_MARGIN = 5.0

    /**
     * The object with [rotation] / [scale] whose footprint centre (centre of the footprint's bounding box) is at ([centreX], [centreY])
     * and whose lowest point rests on Z 0.
     */
    fun place(hull: MeshHull, rotation: List<Double>, scale: List<Double>, centreX: Double, centreY: Double): Transform {
        val b = PlateGeometry.boundsAtOrigin(hull, rotation, scale)
        return Transform(
            position = listOf(centreX - b.centreX, centreY - b.centreY, -b.minZ),
            rotation = rotation,
            scale = scale,
        )
    }

    /** A fresh object (STL import): original orientation, 100 %, centred on the bed. */
    fun initial(hull: MeshHull, bed: Bed): Transform =
        place(hull = hull, rotation = listOf(0.0, 0.0, 0.0), scale = listOf(1.0, 1.0, 1.0), centreX = bed.width / 2, centreY = bed.depth / 2)

    /** Footprint centre in bed coordinates (the X / Y shown in the Move panel). */
    fun centre(hull: MeshHull, transform: Transform): Pair<Double, Double> =
        PlateGeometry.bounds(hull, transform).let { it.centreX to it.centreY }

    /** Same orientation and scale, footprint centre moved to ([x], [y]). */
    fun moveTo(hull: MeshHull, transform: Transform, x: Double, y: Double): Transform =
        place(hull = hull, rotation = transform.rotation, scale = transform.scale, centreX = x, centreY = y)

    fun nudge(hull: MeshHull, transform: Transform, dx: Double, dy: Double): Transform =
        centre(hull, transform).let { (x, y) -> moveTo(hull = hull, transform = transform, x = x + dx, y = y + dy) }

    fun centreOnBed(hull: MeshHull, transform: Transform, bed: Bed): Transform =
        moveTo(hull = hull, transform = transform, x = bed.width / 2, y = bed.depth / 2)

    /** Shifts the position by ([dx], [dy]) without recomputing anything else (arrange results). */
    fun shift(transform: Transform, dx: Double, dy: Double): Transform =
        transform.copy(position = listOf(transform.position[0] + dx, transform.position[1] + dy, transform.position[2]))

    private fun keepCentre(hull: MeshHull, transform: Transform, rotation: List<Double>, scale: List<Double>): Transform {
        val (cx, cy) = centre(hull, transform)
        return place(hull = hull, rotation = rotation, scale = scale, centreX = cx, centreY = cy)
    }

    // ---- Rotate (AC15, AC16) ----

    /** Turns the object by [degrees] about the world [axis] (⟲ / ⟳). The stored Euler angles are recomputed. */
    fun rotateBy(hull: MeshHull, transform: Transform, axis: PlateAxis, degrees: Double): Transform {
        val rotated = Orientation.rotation(axis.index, degrees) * Orientation.fromEuler(transform.rotation)
        return keepCentre(hull, transform, Orientation.toEuler(rotated), transform.scale)
    }

    /** Sets one of the shown angles to [degrees] (typed value; wrapped to -179..180). */
    fun setAngle(hull: MeshHull, transform: Transform, axis: PlateAxis, degrees: Double): Transform {
        val angles = transform.rotation.toMutableList()
        angles[axis.index] = Orientation.wrap(degrees)
        return keepCentre(hull, transform, angles, transform.scale)
    }

    fun resetRotation(hull: MeshHull, transform: Transform): Transform = keepCentre(hull, transform, listOf(0.0, 0.0, 0.0), transform.scale)

    /** Lay on face (AC21): the world-space face [normal] ends up pointing down; X / Y kept, dropped. */
    fun layOnFace(hull: MeshHull, transform: Transform, normal: List<Double>): Transform {
        val turn = Orientation.between(doubleArrayOf(normal[0], normal[1], normal[2]), doubleArrayOf(0.0, 0.0, -1.0))
        val rotated = turn * Orientation.fromEuler(transform.rotation)
        return keepCentre(hull, transform, Orientation.toEuler(rotated), transform.scale)
    }

    // ---- Scale (AC17 to AC19) ----

    fun scaleUniform(hull: MeshHull, transform: Transform, factor: Double): Transform {
        val f = factor.coerceIn(MIN_SCALE, MAX_SCALE)
        return keepCentre(hull, transform, transform.rotation, listOf(f, f, f))
    }

    /** Sets the scale of one object axis (unlocked mode). */
    fun scaleAxis(hull: MeshHull, transform: Transform, axis: PlateAxis, factor: Double): Transform {
        val s = transform.scale.toMutableList()
        s[axis.index] = factor.coerceIn(MIN_SCALE, MAX_SCALE)
        return keepCentre(hull, transform, transform.rotation, s)
    }

    /** Multiplies all axes by [factor] (a size typed while the proportions are locked). */
    fun scaleBy(hull: MeshHull, transform: Transform, factor: Double): Transform =
        keepCentre(hull, transform, transform.rotation, transform.scale.map { (it * factor).coerceIn(MIN_SCALE, MAX_SCALE) })

    fun resetScale(hull: MeshHull, transform: Transform): Transform = keepCentre(hull, transform, transform.rotation, listOf(1.0, 1.0, 1.0))

    /**
     * Scale to fit bed (AC19): the largest uniform multiple of the current scale whose footprint, centred on the bed, keeps
     * [FIT_MARGIN] mm to the edge and is not taller than the printer; then centred.
     */
    fun scaleToFit(hull: MeshHull, transform: Transform, bed: Bed): Transform {
        val base = PlateGeometry.boundsAtOrigin(hull, transform.rotation, transform.scale)
        fun fitsAt(k: Double): Boolean {
            val t = place(hull, transform.rotation, transform.scale.map { it * k }, bed.width / 2, bed.depth / 2)
            val b = PlateGeometry.bounds(hull, t)
            if (b.sizeX > bed.width - 2 * FIT_MARGIN + 1e-9 || b.sizeY > bed.depth - 2 * FIT_MARGIN + 1e-9 || b.sizeZ > bed.height + 1e-9) return false
            return bed.polygon.size < 3 || bed.contains(PlateGeometry.footprint(hull, t), b.maxZ)
        }
        // Upper bound from the rectangle, then bisect for polygon beds.
        val limit = min(
            (bed.width - 2 * FIT_MARGIN) / max(base.sizeX, 1e-9),
            min((bed.depth - 2 * FIT_MARGIN) / max(base.sizeY, 1e-9), bed.height / max(base.sizeZ, 1e-9)),
        )
        var k = max(limit, 0.0)
        if (!fitsAt(k)) {
            var lo = 0.0
            var hi = k
            repeat(30) {
                val mid = (lo + hi) / 2
                if (fitsAt(mid)) lo = mid else hi = mid
            }
            k = lo
        }
        val scale = transform.scale.map { (it * k).coerceIn(MIN_SCALE, MAX_SCALE) }
        return place(hull, transform.rotation, scale, bed.width / 2, bed.depth / 2)
    }

    /** Size X / Y / Z in mm of the object as it sits on the bed (bounding box). */
    fun size(hull: MeshHull, transform: Transform): Triple<Double, Double, Double> =
        PlateGeometry.bounds(hull, transform).let { Triple(it.sizeX, it.sizeY, it.sizeZ) }

    /** True when [a] and [b] describe the same placement (ignores float noise below 1e-6). */
    fun same(a: Transform, b: Transform): Boolean =
        a.position.zip(b.position).all { (x, y) -> abs(x - y) < 1e-6 } &&
            a.rotation.zip(b.rotation).all { (x, y) -> abs(x - y) < 1e-6 } &&
            a.scale.zip(b.scale).all { (x, y) -> abs(x - y) < 1e-9 }
}
