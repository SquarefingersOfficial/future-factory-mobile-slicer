package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.Transform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExactOverlapTest {

    private val dir = TestFiles.newDir()

    /** ASCII STL of axis-aligned boxes (x0, y0, x1, y1), all 0..10 mm tall: several boxes = one concave part. */
    private fun boxesStl(name: String, vararg boxes: DoubleArray): String {
        val text = buildString {
            append("solid t\n")
            for (b in boxes) {
                val (x0, y0, x1, y1) = b.toList()
                val v = listOf(
                    listOf(x0, y0, 0.0), listOf(x1, y0, 0.0), listOf(x1, y1, 0.0), listOf(x0, y1, 0.0),
                    listOf(x0, y0, 10.0), listOf(x1, y0, 10.0), listOf(x1, y1, 10.0), listOf(x0, y1, 10.0),
                )
                val faces = listOf(
                    intArrayOf(0, 2, 1), intArrayOf(0, 3, 2), intArrayOf(4, 5, 6), intArrayOf(4, 6, 7),
                    intArrayOf(0, 1, 5), intArrayOf(0, 5, 4), intArrayOf(1, 2, 6), intArrayOf(1, 6, 5),
                    intArrayOf(2, 3, 7), intArrayOf(2, 7, 6), intArrayOf(3, 0, 4), intArrayOf(3, 4, 7),
                )
                for (f in faces) {
                    append("facet normal 0 0 0\nouter loop\n")
                    for (i in f) append("vertex ${v[i][0]} ${v[i][1]} ${v[i][2]}\n")
                    append("endloop\nendfacet\n")
                }
            }
            append("endsolid t\n")
        }
        val path = "$dir/$name"
        TestFiles.write(path, text.encodeToByteArray())
        return path
    }

    private val cPath by lazy {
        // A "C" open to the right: bottom bar, left bar, top bar.
        boxesStl("c.stl", doubleArrayOf(0.0, 0.0, 30.0, 5.0), doubleArrayOf(0.0, 0.0, 5.0, 30.0), doubleArrayOf(0.0, 25.0, 30.0, 30.0))
    }
    private val blockPath by lazy { boxesStl("block.stl", doubleArrayOf(0.0, 0.0, 10.0, 10.0)) }

    private fun at(x: Double, y: Double) = Transform(position = listOf(x, y, 0.0))

    private fun overlap(blockX: Double, blockY: Double): Boolean {
        val cHull = MeshHull.compute(cPath)
        val blockHull = MeshHull.compute(blockPath)
        val c = at(0.0, 0.0)
        val block = at(blockX, blockY)
        return ExactOverlap.overlap(
            pathA = cPath, transformA = c, footprintA = PlateGeometry.footprint(cHull, c),
            pathB = blockPath, transformB = block, footprintB = PlateGeometry.footprint(blockHull, block),
        )
    }

    @Test
    fun `a block in the mouth of a C does not overlap it although the convex footprints do`() {
        assertFalse(overlap(12.0, 10.0))
    }

    @Test
    fun `a block on a bar of the C overlaps it`() {
        assertTrue(overlap(2.0, 10.0), "on the left bar")
        assertTrue(overlap(12.0, 22.0), "on the top bar")
    }

    @Test
    fun `fits only reports an overlap the exact check confirms`() {
        val cHull = MeshHull.compute(cPath)
        val blockHull = MeshHull.compute(blockPath)
        val objects = listOf(
            ProjectObject(id = "c", name = "c", meshFile = "c.stl", transform = at(50.0, 50.0)),
            ProjectObject(id = "b", name = "b", meshFile = "block.stl", transform = at(62.0, 60.0)),
        )
        val hullOf = { o: ProjectObject -> if (o.id == "c") cHull else blockHull }
        val pathOf = { o: ProjectObject -> if (o.id == "c") cPath else blockPath }
        val bed = Bed(width = 256.0, depth = 256.0, height = 256.0)
        assertTrue(PlateGeometry.fits(objects, hullOf, bed).getValue("b").overlaps, "convex footprints alone overlap")
        val fits = PlateGeometry.fits(objects, hullOf, bed) { a, fa, b, fb ->
            ExactOverlap.overlap(pathOf(a), a.transform, fa, pathOf(b), b.transform, fb)
        }
        assertEquals(false, fits.getValue("b").overlaps)
        assertEquals(false, fits.getValue("c").overlaps)
    }
}
