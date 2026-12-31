package de.crysxd.pocketknife.feature.paint

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The engine paint session and its stroke undo (painting spec AC5, AC11, AC16, AC17), over a fake engine. */
class PaintSessionTest {
    private val bridge = FakePaintBridge()

    private fun session(n: Int = 1): PaintSession {
        val spec = PaintMeshSpec(meshPath = "mesh.stl", part = false, supportPath = null, seamPath = null)
        return PaintSession.open(bridge = bridge, objectId = "o", meshes = List(n) { spec }).first
    }

    private fun PaintSession.stroke(mode: PaintMode = PaintMode.Supports, state: Int = 1, vararg triangles: Int): Boolean {
        triangles.forEachIndexed { i, t ->
            step("""{"mode":${mode.engineMode},"state":$state,"radius":2.0,"first":${i == 0},"origin":[0,0,0],"dir":[$t,0,0],"camera":[0,0,0]}""")
        }
        return endStroke(mode)
    }

    @Test
    fun `AC5 open reports the meshes and starts without paint`() {
        val (s, info) = PaintSession.open(bridge = bridge, objectId = "o", meshes = List(2) { PaintMeshSpec("m.stl", part = true, supportPath = null, seamPath = null) })
        assertEquals(listOf(12, 12), info.map { it.triangles })
        assertEquals(2, s.meshCount)
        assertFalse(s.hasAnyPaint)
        assertFalse(s.canUndo)
        assertFalse(s.changed)
    }

    @Test
    fun `AC11 a stroke is read back from the engine and tracks the used states`() {
        val s = session()
        assertTrue(s.stroke(state = 1, triangles = intArrayOf(0, 1, 2)))
        assertTrue(s.hasState(PaintMode.Supports, 1))
        assertFalse(s.hasState(PaintMode.Supports, 2))
        assertTrue(s.hasPaint(PaintMode.Supports))
        assertFalse(s.hasPaint(PaintMode.Seam))
        assertTrue(s.stroke(state = 2, triangles = intArrayOf(5)))
        assertTrue(s.hasState(PaintMode.Supports, 1) && s.hasState(PaintMode.Supports, 2))
        // A stroke that changes nothing is no step.
        assertFalse(s.stroke(state = 1, triangles = intArrayOf(0)))
        assertTrue(s.stroke(state = 0, triangles = intArrayOf(0, 1, 2, 5)))
        assertFalse(s.hasPaint(PaintMode.Supports), "erase")
    }

    @Test
    fun `AC16 undo restores the snapshot before each stroke and nothing is left at the end`() {
        val s = session()
        s.stroke(state = 1, triangles = intArrayOf(0, 1))
        s.stroke(state = 2, triangles = intArrayOf(1, 2))
        assertTrue(s.canUndo)
        assertNotNull(s.undo())
        assertTrue(s.hasState(PaintMode.Supports, 1))
        assertFalse(s.hasState(PaintMode.Supports, 2), "the blocker stroke is gone")
        assertContentEquals(bridge.pkp2(mapOf(0 to 1, 1 to 1)), s.snapshot().bytes[0][0])
        assertNotNull(s.undo())
        assertFalse(s.hasAnyPaint)
        assertFalse(s.canUndo)
        assertNull(s.undo())
        assertFalse(s.changed, "back at the entry state")
    }

    @Test
    fun `AC17 clear removes a mode and is a step of undo`() {
        val s = session()
        assertNull(s.clear(PaintMode.Supports), "nothing to clear")
        s.stroke(state = 1, triangles = intArrayOf(0))
        s.stroke(mode = PaintMode.Seam, state = 1, triangles = intArrayOf(3))
        assertNotNull(s.clear(PaintMode.Supports))
        assertFalse(s.hasPaint(PaintMode.Supports))
        assertTrue(s.hasPaint(PaintMode.Seam), "the other mode keeps its paint")
        assertEquals(PaintMode.Supports, s.lastStepClearedMode())
        s.undo()
        assertTrue(s.hasState(PaintMode.Supports, 1))
        assertNull(s.lastStepClearedMode())
    }

    @Test
    fun `AC12 a taken back stroke returns the engine to the paint before it`() {
        val s = session()
        s.stroke(state = 1, triangles = intArrayOf(0))
        s.step("""{"mode":0,"state":2,"radius":2.0,"first":true,"origin":[0,0,0],"dir":[4,0,0],"camera":[0,0,0]}""")
        assertEquals(1, s.revertStroke(PaintMode.Supports).size)
        assertContentEquals(bridge.pkp2(mapOf(0 to 1)), bridge.paintGet(1L, 0, 0).bytes)
        assertFalse(s.canUndo.not(), "the first stroke stays")
    }

    @Test
    fun `AC15 a stroke over several meshes is one undo step and finish closes the engine session`() {
        val s = session(n = 2)
        s.stroke(state = 1, triangles = intArrayOf(0))
        assertEquals(1, s.snapshot().bytes.count { it[0].isNotEmpty() })
        val snapshot = s.finish()
        assertTrue(snapshot.changed)
        assertEquals(1, bridge.closed)
        s.close()
        assertEquals(1, bridge.closed, "closing twice is harmless")
    }
}
