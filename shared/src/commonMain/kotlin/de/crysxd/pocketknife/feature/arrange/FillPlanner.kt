package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.Transform
import de.crysxd.pocketknife.model.Point2
import de.crysxd.pocketknife.model.Polygons
import kotlin.math.ceil
import kotlin.math.max

/** Pure helpers of Fill bed, Clone and Copy (instances.md). */
object FillPlanner {

    /** Upper bound of clones Fill bed asks the engine to place (keeps one run short on a huge bed with a tiny part). */
    const val MAX_FILL = 400

    /**
     * AC6: a note when the model as it is now (rotation, scale) does not fit the bed even alone: footprint wider / deeper than the
     * printable area or taller than the printer. Null = it fits once.
     */
    fun tooBig(hull: MeshHull, transform: Transform, bed: Bed, name: String, printer: String): ToolNote? {
        val b = PlateGeometry.bounds(hull, transform)
        val printerName = printer.ifBlank { Strings.Arrange.PRINTER_FALLBACK }
        val text = when {
            b.sizeX > bed.width + EPS -> Strings.Arrange.tooBig(name, Strings.Arrange.mm(b.sizeX), Strings.Arrange.WIDE, printerName, Strings.Arrange.mm(bed.width))
            b.sizeY > bed.depth + EPS -> Strings.Arrange.tooBig(name, Strings.Arrange.mm(b.sizeY), Strings.Arrange.DEEP, printerName, Strings.Arrange.mm(bed.depth))
            bed.height > 0 && b.sizeZ > bed.height + EPS -> Strings.Arrange.tooTall(name, Strings.Arrange.mm(b.sizeZ), printerName, Strings.Arrange.mm(bed.height))
            else -> return null
        }
        return ToolNote(text = text, error = true)
    }

    /**
     * How many clones Fill bed offers the engine (AC3): bed area / footprint box area (with the arrange spacing), plus a margin, at most
     * [MAX_FILL]. The engine places as many as fit and the rest is dropped, so this only has to be large enough.
     */
    fun fillCandidates(hull: MeshHull, transform: Transform, bed: Bed): Int {
        val b = PlateGeometry.bounds(hull, transform)
        val spacing = PlateArrangement.SPACING
        val cell = max((b.sizeX + spacing) * (b.sizeY + spacing), 1.0)
        val estimate = ceil(bed.width * bed.depth / cell).toInt() + 2
        return estimate.coerceIn(1, MAX_FILL)
    }

    /**
     * The [candidates] (already moved by the engine) that really fit, in order: footprint on the bed and not over an excluded area,
     * at least [spacing] (minus a small tolerance) from every object in [fixed] and every candidate accepted before it. The engine's
     * arrange can report items as placed that overlap fixed items or leave the bed when many items are fixed; nothing it returns is
     * put on the plate without this check.
     */
    fun accepted(
        fixed: List<ProjectObject>,
        candidates: List<ProjectObject>,
        hullOf: (ProjectObject) -> MeshHull?,
        bed: Bed,
        spacing: Double = PlateArrangement.SPACING,
        /** Fixed areas (the prime tower, plate coordinates) a candidate must keep [spacing] clear of. */
        blocked: List<List<Pair<Double, Double>>> = emptyList(),
    ): List<ProjectObject> {
        class Placed(val footprint: List<Point2>, val box: DoubleArray)
        fun placed(o: ProjectObject): Placed? {
            val hull = hullOf(o) ?: return null
            val fp = PlateGeometry.footprint(hull, o.transform)
            return Placed(fp, doubleArrayOf(fp.minOf { it.first }, fp.minOf { it.second }, fp.maxOf { it.first }, fp.maxOf { it.second }))
        }
        val need = (spacing - SPACING_TOLERANCE).coerceAtLeast(0.0)
        val others = fixed.mapNotNull { placed(it) }.toMutableList()
        val out = ArrayList<ProjectObject>()
        for (c in candidates) {
            val hull = hullOf(c) ?: continue
            val me = placed(c) ?: continue
            if (!bed.contains(me.footprint, PlateGeometry.bounds(hull, c.transform).maxZ) || bed.overlapsExcluded(me.footprint)) continue
            val clash = others.any { o ->
                val near = me.box[0] < o.box[2] + need && me.box[2] > o.box[0] - need && me.box[1] < o.box[3] + need && me.box[3] > o.box[1] - need
                near && PlateGeometry.gap(me.footprint, o.footprint) < need
            }
            if (clash || blocked.any { area -> PlateGeometry.gap(me.footprint, area) < need }) continue
            others += me
            out += c
        }
        return out
    }

    /**
     * [objects] (already packed by Arrange all, which packs around the bed centre) slid as one rigid group into a corner of the bed
     * (front left, front right, back left, back right: the first where every object stays on the bed and off excluded areas, a
     * margin of half the arrange spacing from the edge). One free area is left instead of a ring around the group, so more copies
     * fit ("Arrange all afterwards", instances.md AC4). [objects] unchanged when no corner works.
     */
    fun toCorner(objects: List<ProjectObject>, hullOf: (ProjectObject) -> MeshHull?, bed: Bed, blocked: List<List<Pair<Double, Double>>> = emptyList()): List<ProjectObject> {
        val withHull = objects.mapNotNull { o -> hullOf(o)?.let { o to it } }
        if (withHull.isEmpty() || withHull.size != objects.size) return objects
        val boxes = withHull.map { (o, h) -> PlateGeometry.bounds(h, o.transform) }
        val minX = boxes.minOf { it.minX }
        val minY = boxes.minOf { it.minY }
        val maxX = boxes.maxOf { it.maxX }
        val maxY = boxes.maxOf { it.maxY }
        val outline = bed.outline
        val bedMinX = outline.minOf { it.first }
        val bedMinY = outline.minOf { it.second }
        val bedMaxX = outline.maxOf { it.first }
        val bedMaxY = outline.maxOf { it.second }
        val margin = PlateArrangement.SPACING / 2
        val shifts = listOf(
            (bedMinX + margin - minX) to (bedMinY + margin - minY),
            (bedMaxX - margin - maxX) to (bedMinY + margin - minY),
            (bedMinX + margin - minX) to (bedMaxY - margin - maxY),
            (bedMaxX - margin - maxX) to (bedMaxY - margin - maxY),
        )
        for ((dx, dy) in shifts) {
            val moved = withHull.map { (o, h) -> o.copy(transform = PlateOps.shift(o.transform, dx, dy)) to h }
            val fits = moved.all { (o, h) ->
                val fp = PlateGeometry.footprint(h, o.transform)
                bed.contains(fp, PlateGeometry.bounds(h, o.transform).maxZ) && !bed.overlapsExcluded(fp) && blocked.none { area -> Polygons.overlap(fp, area) }
            }
            if (fits) return moved.map { it.first }
        }
        return objects
    }

    /** mm the spacing may fall short of [PlateArrangement.SPACING] (engine rounding, polygon offsets). */
    private const val SPACING_TOLERANCE = 0.5

    private const val EPS = 1e-6
}
