package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.canvas.ExcludedArea
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.Transform
import kotlin.test.Test
import kotlin.test.assertEquals

class FillPlannerTest {

    private val hull = boxHull(20.0, 20.0, 10.0)
    private val bed = Bed(width = 256.0, depth = 256.0, height = 256.0)
    private val margin = PlateArrangement.SPACING / 2

    private fun obj(id: String, x: Double, y: Double) =
        ProjectObject(id = id, name = "$id.stl", meshFile = "m.stl", transform = Transform(position = listOf(x, y, 0.0)))

    private fun box(o: ProjectObject) = PlateGeometry.bounds(hull, o.transform)

    @Test
    fun `toCorner slides the packed group into the front left corner and keeps its shape`() {
        val packed = listOf(obj("a", 118.0, 118.0), obj("b", 145.0, 118.0))
        val moved = FillPlanner.toCorner(packed, { hull }, bed)
        assertEquals(margin, box(moved[0]).minX, 1e-6)
        assertEquals(margin, box(moved[0]).minY, 1e-6)
        assertEquals(box(packed[1]).minX - box(packed[0]).minX, box(moved[1]).minX - box(moved[0]).minX, 1e-6, "rigid move")
    }

    @Test
    fun `toCorner takes the next corner when one is excluded and keeps the layout when none works`() {
        val packed = listOf(obj("a", 118.0, 118.0))
        val blocked = bed.copy(excluded = listOf(ExcludedArea(x = 0.0, y = 0.0, w = 40.0, d = 40.0)))
        val moved = FillPlanner.toCorner(packed, { hull }, blocked)
        assertEquals(256.0 - margin, box(moved[0]).maxX, 1e-6, "front right")
        assertEquals(margin, box(moved[0]).minY, 1e-6)
        val tiny = Bed(width = 21.0, depth = 21.0, height = 256.0)
        val centred = listOf(obj("a", 0.5, 0.5))
        assertEquals(centred, FillPlanner.toCorner(centred, { hull }, tiny), "no corner keeps a margin: unchanged")
    }

    @Test
    fun `toCorner and accepted keep clear of the prime tower area`() {
        val tower = listOf(0.0 to 0.0, 60.0 to 0.0, 60.0 to 60.0, 0.0 to 60.0)
        val packed = listOf(obj("a", 118.0, 118.0))
        val moved = FillPlanner.toCorner(packed, { hull }, bed, blocked = listOf(tower))
        assertEquals(256.0 - margin, box(moved[0]).maxX, 1e-6, "the front left corner is the tower's: next corner")
        val near = obj("near", 30.0, 30.0)
        val far = obj("far", 150.0, 150.0)
        assertEquals(listOf("far"), FillPlanner.accepted(fixed = emptyList(), candidates = listOf(near, far), hullOf = { hull }, bed = bed, blocked = listOf(tower)).map { it.id })
    }
}
