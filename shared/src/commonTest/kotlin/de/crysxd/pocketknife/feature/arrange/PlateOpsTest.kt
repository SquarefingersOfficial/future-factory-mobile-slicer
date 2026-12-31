package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.canvas.ExcludedArea
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.Transform
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal fun boxHull(x: Double, y: Double, z: Double): MeshHull {
    val v = ArrayList<Double>()
    for (i in 0..1) for (j in 0..1) for (k in 0..1) {
        v += i * x
        v += j * y
        v += k * z
    }
    return MeshHull(vertices = v.toDoubleArray(), triangles = 12)
}

private fun assertNear(expected: Double, actual: Double, eps: Double = 1e-6, message: String = "") =
    assertTrue(abs(expected - actual) <= eps, "$message expected $expected but was $actual")

class PlateOpsTest {
    private val bed = Bed(width = 256.0, depth = 256.0, height = 256.0)
    private val cube = boxHull(20.0, 20.0, 20.0)
    private val tall = boxHull(10.0, 20.0, 40.0)

    @Test
    fun initialPlacementCentresTheMeshOnTheBedAndDropsIt() {
        val t = PlateOps.initial(cube, bed)
        val b = PlateGeometry.bounds(cube, t)
        assertNear(128.0, b.centreX)
        assertNear(128.0, b.centreY)
        assertNear(0.0, b.minZ)
        // The STL's own coordinates (0..20) are kept: position is the offset, not the centre.
        assertNear(118.0, t.position[0])
    }

    @Test
    fun AC14NudgeMovesByStep() {
        val t = PlateOps.nudge(cube, PlateOps.initial(cube, bed), dx = 10.0, dy = 0.0)
        assertEquals(138.0 to 128.0, PlateOps.centre(cube, t).let { it.first.round() to it.second.round() })
        val up = PlateOps.nudge(cube, t, dx = 0.0, dy = 5.0)
        assertEquals(133.0, PlateOps.centre(cube, up).second.round())
    }

    @Test
    fun AC14CentreAndTypedPosition() {
        val moved = PlateOps.moveTo(cube, PlateOps.initial(cube, bed), x = 40.0, y = 50.0)
        assertEquals(40.0 to 50.0, PlateOps.centre(cube, moved).let { it.first.round() to it.second.round() })
        val centred = PlateOps.centreOnBed(cube, moved, bed)
        assertEquals(128.0 to 128.0, PlateOps.centre(cube, centred).let { it.first.round() to it.second.round() })
    }

    @Test
    fun AC13DragIsNotClampedToTheBed() {
        val t = PlateOps.moveTo(cube, PlateOps.initial(cube, bed), x = 400.0, y = -30.0)
        assertEquals(400.0, PlateOps.centre(cube, t).first.round())
        assertEquals(-30.0, PlateOps.centre(cube, t).second.round())
    }

    @Test
    fun AC15RotateStepsAboutWorldAxisAndShowsEulerAngles() {
        var t = PlateOps.initial(tall, bed)
        t = PlateOps.rotateBy(tall, t, PlateAxis.Z, 45.0)
        assertEquals(listOf(0.0, 0.0, 45.0), t.rotation)
        t = PlateOps.rotateBy(tall, t, PlateAxis.Z, 45.0)
        assertEquals(90.0, t.rotation[2])
        t = PlateOps.resetRotation(tall, t)
        assertEquals(listOf(0.0, 0.0, 0.0), t.rotation)
    }

    @Test
    fun AC15TypedAngleSetsThatAxisAndWraps() {
        val t = PlateOps.setAngle(tall, PlateOps.initial(tall, bed), PlateAxis.X, 270.0)
        assertEquals(-90.0, t.rotation[0])
    }

    @Test
    fun AC16RotationKeepsFootprintCentreAndDropsOntoBed() {
        val start = PlateOps.moveTo(tall, PlateOps.initial(tall, bed), x = 60.0, y = 70.0)
        val tilted = PlateOps.rotateBy(tall, start, PlateAxis.X, 90.0)
        val b = PlateGeometry.bounds(tall, tilted)
        assertNear(60.0, b.centreX, 1e-4)
        assertNear(70.0, b.centreY, 1e-4)
        assertNear(0.0, b.minZ, 1e-4)
        // 10 x 20 x 40 turned 90 degrees about X stands 20 high and 40 deep.
        assertNear(20.0, b.sizeZ, 1e-4)
        assertNear(40.0, b.sizeY, 1e-4)
    }

    @Test
    fun AC16EulerAnglesRoundTripThroughTheMatrix() {
        val r = Random(7)
        repeat(50) {
            val angles = listOf(r.nextDouble(-179.0, 179.0), r.nextDouble(-89.0, 89.0), r.nextDouble(-179.0, 179.0))
            val back = Orientation.toEuler(Orientation.fromEuler(angles))
            angles.zip(back).forEach { (a, b) -> assertNear(a, b, 1e-4) }
        }
    }

    @Test
    fun AC17ScaleUniformKeepsCentreDropsAndReportsSize() {
        val start = PlateOps.moveTo(cube, PlateOps.initial(cube, bed), x = 50.0, y = 60.0)
        val scaled = PlateOps.scaleUniform(cube, start, 1.5)
        val b = PlateGeometry.bounds(cube, scaled)
        assertNear(30.0, b.sizeX)
        assertNear(50.0, b.centreX, 1e-6)
        assertNear(0.0, b.minZ, 1e-6)
        assertEquals(Triple(30.0, 30.0, 30.0), PlateOps.size(cube, scaled).let { Triple(it.first.round(), it.second.round(), it.third.round()) })
    }

    @Test
    fun AC17ScaleIsClampedToTheRange() {
        assertEquals(PlateOps.MAX_SCALE, PlateOps.scaleUniform(cube, PlateOps.initial(cube, bed), 1000.0).scale[0])
        assertEquals(PlateOps.MIN_SCALE, PlateOps.scaleUniform(cube, PlateOps.initial(cube, bed), 0.0).scale[0])
    }

    @Test
    fun AC18PerAxisScaleChangesOnlyThatAxis() {
        val t = PlateOps.scaleAxis(cube, PlateOps.initial(cube, bed), PlateAxis.Y, 2.0)
        assertEquals(listOf(1.0, 2.0, 1.0), t.scale)
        assertNear(40.0, PlateGeometry.bounds(cube, t).sizeY)
    }

    @Test
    fun AC19ScaleToFitFitsWithMarginAndCentres() {
        val big = PlateOps.scaleUniform(cube, PlateOps.initial(cube, bed), 20.0)
        val fitted = PlateOps.scaleToFit(cube, big, bed)
        val b = PlateGeometry.bounds(cube, fitted)
        assertNear(246.0, b.sizeX, 1e-3)
        assertNear(128.0, b.centreX, 1e-3)
        assertTrue(bed.contains(PlateGeometry.footprint(cube, fitted), b.maxZ))
        val small = PlateOps.scaleToFit(cube, PlateOps.initial(cube, bed), bed)
        assertNear(246.0, PlateGeometry.bounds(cube, small).sizeX, 1e-3)
    }

    @Test
    fun AC19ScaleToFitRespectsPrinterHeight() {
        val low = Bed(width = 256.0, depth = 256.0, height = 100.0)
        val fitted = PlateOps.scaleToFit(boxHull(20.0, 20.0, 50.0), PlateOps.initial(boxHull(20.0, 20.0, 50.0), low), low)
        assertNear(100.0, PlateGeometry.bounds(boxHull(20.0, 20.0, 50.0), fitted).sizeZ, 1e-3)
    }

    @Test
    fun AC19ResetScaleSetsOneHundredPercent() {
        val t = PlateOps.resetScale(cube, PlateOps.scaleUniform(cube, PlateOps.initial(cube, bed), 3.0))
        assertEquals(listOf(1.0, 1.0, 1.0), t.scale)
    }

    @Test
    fun AC21LayOnFaceTurnsTheFaceDownKeepingXY() {
        val start = PlateOps.moveTo(tall, PlateOps.initial(tall, bed), x = 80.0, y = 90.0)
        // The +X face (normal +X) should end up on the bed.
        val laid = PlateOps.layOnFace(tall, start, listOf(1.0, 0.0, 0.0))
        val b = PlateGeometry.bounds(tall, laid)
        assertNear(0.0, b.minZ, 1e-4)
        assertNear(10.0, b.sizeZ, 1e-4)
        assertNear(80.0, b.centreX, 1e-4)
        assertNear(90.0, b.centreY, 1e-4)
    }

    @Test
    fun AC21LayOnFaceHandlesFacesUpAndDown() {
        val start = PlateOps.initial(tall, bed)
        assertNear(40.0, PlateGeometry.bounds(tall, PlateOps.layOnFace(tall, start, listOf(0.0, 0.0, -1.0))).sizeZ, 1e-4)
        assertNear(10.0, PlateGeometry.bounds(tall, PlateOps.layOnFace(tall, PlateOps.layOnFace(tall, start, listOf(1.0, 0.0, 0.0)), listOf(0.0, 0.0, 1.0))).sizeZ, 1e-4)
        // A tilted normal.
        val s = sqrt(0.5)
        val tilted = PlateOps.layOnFace(tall, start, listOf(s, 0.0, s))
        assertNear(0.0, PlateGeometry.bounds(tall, tilted).minZ, 1e-4)
    }

    @Test
    fun AC5FitStatesOutsideOverlapAndExcluded() {
        val withZone = bed.copy(excluded = listOf(ExcludedArea(x = 0.0, y = 0.0, w = 30.0, d = 30.0)))
        fun obj(id: String, x: Double, y: Double) = ProjectObject(id = id, name = id, meshFile = "$id.stl", transform = PlateOps.moveTo(cube, PlateOps.initial(cube, bed), x, y))
        val objects = listOf(obj("a", 100.0, 100.0), obj("b", 110.0, 100.0), obj("c", 300.0, 100.0), obj("d", 20.0, 20.0), obj("e", 200.0, 200.0))
        val fits = PlateGeometry.fits(objects, hullOf = { cube }, bed = withZone)
        assertTrue(fits.getValue("a").overlaps && fits.getValue("b").overlaps)
        assertFalse(fits.getValue("a").outside)
        assertTrue(fits.getValue("c").outside)
        assertTrue(fits.getValue("d").excluded)
        assertFalse(fits.getValue("e").error)
    }

    @Test
    fun AC5HotExcludedAreasAreTheOnesAnObjectOverlaps() {
        val withZones = bed.copy(excluded = listOf(ExcludedArea(0.0, 0.0, 30.0, 30.0), ExcludedArea(200.0, 200.0, 20.0, 20.0)))
        fun obj(id: String, x: Double, y: Double) = ProjectObject(id = id, name = id, meshFile = "$id.stl", transform = PlateOps.moveTo(cube, PlateOps.initial(cube, bed), x, y))
        assertEquals(listOf(1), PlateGeometry.hotExcluded(listOf(obj("a", 100.0, 100.0), obj("b", 210.0, 210.0)), { cube }, withZones))
        assertEquals(listOf(0, 1), PlateGeometry.hotExcluded(listOf(obj("a", 20.0, 20.0), obj("b", 210.0, 210.0)), { cube }, withZones))
        assertEquals(emptyList(), PlateGeometry.hotExcluded(listOf(obj("a", 100.0, 100.0)), { cube }, withZones))
        assertEquals(emptyList(), PlateGeometry.hotExcluded(listOf(obj("a", 20.0, 20.0)), { cube }, bed))
    }

    @Test
    fun AC5TooTallAndPolygonBedAreOutside() {
        val low = Bed(width = 100.0, depth = 100.0, height = 15.0)
        val t = PlateOps.initial(cube, low)
        assertTrue(PlateGeometry.fits(listOf(ProjectObject("a", "a", "a.stl", t)), { cube }, low).getValue("a").outside)
        val round = Bed(width = 100.0, depth = 100.0, height = 100.0, polygon = listOf(50.0 to 0.0, 100.0 to 50.0, 50.0 to 100.0, 0.0 to 50.0))
        val corner = PlateOps.moveTo(cube, PlateOps.initial(cube, round), 12.0, 12.0)
        assertTrue(PlateGeometry.fits(listOf(ProjectObject("a", "a", "a.stl", corner)), { cube }, round).getValue("a").outside)
        val middle = PlateOps.initial(cube, round)
        assertFalse(PlateGeometry.fits(listOf(ProjectObject("a", "a", "a.stl", middle)), { cube }, round).getValue("a").outside)
    }

    @Test
    fun AC5TouchingObjectsDoNotOverlap() {
        fun obj(id: String, x: Double) = ProjectObject(id, id, "$id.stl", PlateOps.moveTo(cube, PlateOps.initial(cube, bed), x, 100.0))
        val fits = PlateGeometry.fits(listOf(obj("a", 100.0), obj("b", 120.0)), { cube }, bed)
        assertFalse(fits.getValue("a").overlaps)
    }

    private fun Double.round() = kotlin.math.round(this * 1000) / 1000
}
