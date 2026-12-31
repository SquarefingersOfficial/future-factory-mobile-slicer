package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.feature.project.ProjectObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UndoStackTest {
    private fun plate(n: Int) = listOf(ProjectObject(id = "o$n", name = "o$n", meshFile = "m$n.stl"))

    @Test
    fun AC26UndoPopsInReverseOrder() {
        val stack = UndoStack()
        stack.push(plate(1), "o1", null, 0)
        stack.push(plate(2), "o2", null, 10)
        assertEquals("o2", stack.pop()?.affectedId)
        assertEquals("o1", stack.pop()?.affectedId)
        assertNull(stack.pop())
        assertTrue(stack.isEmpty)
    }

    @Test
    fun AC26HoldsFiftySteps() {
        val stack = UndoStack()
        repeat(60) { stack.push(plate(it), "o$it", null, it * 10L) }
        assertEquals(50, stack.size)
        assertEquals("o59", stack.pop()?.affectedId)
    }

    @Test
    fun AC26NudgesWithPausesUnderOneSecondMerge() {
        val stack = UndoStack()
        stack.push(plate(1), "o1", "nudge:o1", 0)
        stack.push(plate(2), "o1", "nudge:o1", 400)
        stack.push(plate(3), "o1", "nudge:o1", 1100)
        assertEquals(1, stack.size)
        stack.push(plate(4), "o1", "nudge:o1", 2500)
        assertEquals(2, stack.size)
        // The merged entry keeps the state before the first nudge of the run.
        stack.pop()
        assertEquals("o1", stack.pop()?.before?.single()?.id)
    }

    @Test
    fun AC26OtherChangesNeverMerge() {
        val stack = UndoStack()
        stack.push(plate(1), "o1", null, 0)
        stack.push(plate(2), "o1", null, 100)
        assertEquals(2, stack.size)
    }

    @Test
    fun AC26SnapshotsKeepMeshesReferenced() {
        val stack = UndoStack()
        stack.push(plate(1) + plate(2), null, null, 0)
        assertEquals(setOf("m1.stl", "m2.stl"), stack.referencedMeshes())
        stack.clear()
        assertTrue(stack.referencedMeshes().isEmpty())
    }
}
