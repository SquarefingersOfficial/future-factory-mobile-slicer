package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.Transform

/** [objects] = the whole plate after placement, [unplaced] = how many added objects did not fit (parked beside the bed), [failed] = arrange could not run. */
class Placement(val objects: List<ProjectObject>, val unplaced: Int, val failed: Boolean)

/** Places objects that were just added to a plate (arrange-objects AC2, AC3). */
class PlateImport(private val arrangement: PlateArrangement) {

    /**
     * Gives the [added] objects their place: an STL starts centred on the bed, a 3MF object ([fileTransforms], Orca coordinates) at its
     * file position shifted to bed coordinates. A 3MF whose objects all fit keeps its positions; otherwise (and for every STL) the engine
     * packs the added objects into the free space while [existing] stay. Objects that do not fit are parked beside the bed.
     */
    suspend fun place(
        existing: List<ProjectObject>,
        added: List<ProjectObject>,
        fileTransforms: List<Transform>?,
        bed: Bed,
        hulls: Map<String, MeshHull>,
    ): Placement {
        val hullOf = { o: ProjectObject -> hulls[o.meshFile] }
        val start = added.mapIndexed { i, o ->
            val hull = hulls.getValue(o.meshFile)
            val file = fileTransforms?.get(i)
            if (file == null) {
                o.copy(transform = PlateOps.initial(hull, bed))
            } else {
                val shifted = file.copy(position = listOf(file.position[0] - bed.originX, file.position[1] - bed.originY, file.position[2]))
                val (cx, cy) = PlateOps.centre(hull, shifted)
                o.copy(transform = PlateOps.moveTo(hull, shifted, cx, cy))
            }
        }
        val all = existing + start
        if (fileTransforms != null) {
            val fits = PlateGeometry.fits(all, hullOf, bed)
            // AC3: a bed + object overlap forces arranging, an excluded area does not.
            if (start.none { fits.getValue(it.id).let { f -> f.outside || f.overlaps } }) return Placement(all, unplaced = 0, failed = false)
        }
        val outcome = arrangement.arrange(objects = all, hullOf = hullOf, movableIds = added.map { it.id }.toSet(), bed = bed)
        return Placement(outcome.objects, unplaced = outcome.unplaced.size, failed = outcome.failed)
    }
}
