package de.crysxd.pocketknife.feature.arrange

import io.github.aakira.napier.Napier
import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.engine.ArrangeFailure
import de.crysxd.pocketknife.engine.ArrangeItem
import de.crysxd.pocketknife.engine.ArrangeRequest
import de.crysxd.pocketknife.engine.ArrangeTower
import de.crysxd.pocketknife.engine.PlateArranger
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.model.Polygons
import kotlinx.coroutines.CancellationException

/** [unplaced] = ids that did not fit (parked beside the bed, red); [failed] = the engine could not be asked (objects unchanged). */
class ArrangeOutcome(
    val objects: List<ProjectObject>,
    val unplaced: List<String>,
    val failed: Boolean,
)

/**
 * Placement through the engine's arrange (AC2, AC23, AC27): the movable objects are packed into the free space of the bed while every
 * other object and the printer's excluded areas stay where they are.
 */
class PlateArrangement(private val arranger: PlateArranger) {

    suspend fun arrange(
        objects: List<ProjectObject>,
        hullOf: (ProjectObject) -> MeshHull?,
        movableIds: Set<String>,
        bed: Bed,
        /** Extra obstacles that stay where they are (the prime tower, multi-color AC16), polygons in bed coordinates. */
        fixedAreas: List<List<Pair<Double, Double>>> = emptyList(),
        /** A prime tower compacted by "No sparse layers": the engine keeps its clearances (on top of [fixedAreas]). */
        tower: ArrangeTower? = null,
    ): ArrangeOutcome {
        val withHull = objects.filter { hullOf(it) != null }
        val items = withHull.map { o ->
            val hull = hullOf(o)!!
            ArrangeItem(
                id = o.id,
                hull = PlateGeometry.footprint(hull, o.transform).map { (x, y) -> listOf(x, y) },
                fixed = o.id !in movableIds,
                // Height only matters next to a compacted tower; objects stand on the bed, so the height is the Z size.
                height = if (tower != null) PlateGeometry.bounds(hull, o.transform).sizeZ else 0.0,
            )
        } + fixedAreas.mapIndexed { i, area -> ArrangeItem(id = "$FIXED_PREFIX$i", hull = area.map { (x, y) -> listOf(x, y) }, fixed = true) }
        if (items.none { !it.fixed }) return ArrangeOutcome(objects = objects, unplaced = emptyList(), failed = false)
        val request = ArrangeRequest(
            bed = (if (bed.polygon.size < 3) bed.outline else insetPolygon(bed.outline)).map { (x, y) -> listOf(x, y) },
            excluded = bed.excluded.map { a -> Polygons.rectangle(a.x, a.y, a.w, a.d).map { (x, y) -> listOf(x, y) } },
            spacing = SPACING,
            allowRotation = false,
            items = items,
            tower = tower,
        )
        val result = try {
            arranger.arrange(request).associateBy { it.id }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ArrangeFailure) {
            Napier.w(tag = TAG, message = "Arrange failed", throwable = e)
            return ArrangeOutcome(objects = objects, unplaced = emptyList(), failed = true)
        } catch (e: Exception) {
            Napier.w(tag = TAG, message = "Arrange failed unexpectedly", throwable = e)
            return ArrangeOutcome(objects = objects, unplaced = emptyList(), failed = true)
        }
        val unplaced = ArrayList<String>()
        Napier.i(tag = TAG, message = "Arrange: ${items.count { !it.fixed }} movable of ${items.size} objects, ${result.values.count { !it.placed }} not placed by the engine")
        val moved = objects.map { o ->
            val r = result[o.id]
            when {
                o.id !in movableIds -> o
                r == null || !r.placed -> {
                    unplaced += o.id
                    o
                }
                else -> o.copy(transform = PlateOps.shift(o.transform, r.dx, r.dy))
            }
        }
        return ArrangeOutcome(objects = park(objects = moved, ids = unplaced, hullOf = hullOf, bed = bed), unplaced = unplaced, failed = false)
    }

    /** Puts the objects [ids] in a row beside the bed (right of it), outside the printable area. */
    fun park(objects: List<ProjectObject>, ids: List<String>, hullOf: (ProjectObject) -> MeshHull?, bed: Bed): List<ProjectObject> {
        // Beside the bed and beside anything already parked there (an earlier run), so parked models never lie on top of each other.
        val kept = objects.filter { it.id !in ids }.mapNotNull { o -> hullOf(o)?.let { PlateGeometry.bounds(it, o.transform).maxX } }
        var cursor = maxOf(bed.width, kept.maxOrNull() ?: 0.0) + PARK_GAP
        return objects.map { o ->
            if (o.id !in ids) return@map o
            val hull = hullOf(o) ?: return@map o
            val width = PlateGeometry.bounds(hull, o.transform).sizeX
            val x = cursor + width / 2
            cursor += width + PARK_GAP
            o.copy(transform = PlateOps.moveTo(hull = hull, transform = o.transform, x = x, y = bed.depth / 2))
        }
    }

    companion object {
        /** mm the arrange outline of a polygon bed is pulled in. */
        const val POLYGON_INSET = 0.2

        /**
         * The outline arrange packs into. The engine turns a near-circular polygon into a circle of the average radius, which is up to
         * 0.12 mm outside the edges of a 64-gon: a polygon bed is shrunk about its centre by [POLYGON_INSET] so items stay inside the polygon.
         */
        fun insetPolygon(outline: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
            val cx = outline.sumOf { it.first } / outline.size
            val cy = outline.sumOf { it.second } / outline.size
            val nearest = outline.indices.minOf { i ->
                val (ax, ay) = outline[i]
                val (bx, by) = outline[(i + 1) % outline.size]
                val dx = bx - ax
                val dy = by - ay
                val len = kotlin.math.hypot(dx, dy)
                if (len < 1e-9) Double.MAX_VALUE else kotlin.math.abs(dx * (ay - cy) - dy * (ax - cx)) / len
            }
            if (nearest <= POLYGON_INSET * 5) return outline
            val k = 1 - POLYGON_INSET / nearest
            return outline.map { (x, y) -> (cx + (x - cx) * k) to (cy + (y - cy) * k) }
        }

        /** Gap between objects, mm (AC27). */
        const val SPACING = 6.0
        private const val FIXED_PREFIX = "fixed-area-"
        private const val PARK_GAP = 20.0
    }
}

private const val TAG = "PlateArrangement"
