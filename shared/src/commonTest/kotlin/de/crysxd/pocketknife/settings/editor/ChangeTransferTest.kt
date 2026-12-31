package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.feature.project.ProjectChanges
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** project-changes.md AC9 / Edge cases: changes move onto another profile through the codecs, never as raw copies. */
class ChangeTransferTest {
    @Test
    fun `a change moves onto a Bambu variant vector by filling every element`() {
        // Old profile: one element. New profile (BBL, two variants): "80,80". The user's 150 must reach both elements.
        val moved = ChangeTransfer.print(
            changes = mapOf("sparse_infill_speed" to "150"),
            oldSaved = mapOf("sparse_infill_speed" to "100"),
            newSaved = mapOf("sparse_infill_speed" to "80,80"),
        )
        assertEquals(mapOf("sparse_infill_speed" to "150,150"), moved)
    }

    @Test
    fun `a change from a two element vector onto a one element vector keeps one element`() {
        val moved = ChangeTransfer.print(
            changes = mapOf("sparse_infill_speed" to "150,150"),
            oldSaved = mapOf("sparse_infill_speed" to "100,100"),
            newSaved = mapOf("sparse_infill_speed" to "80"),
        )
        assertEquals(mapOf("sparse_infill_speed" to "150"), moved)
    }

    @Test
    fun `keys equal to the new profile drop out and unknown keys are copied raw`() {
        val moved = ChangeTransfer.print(
            changes = mapOf("sparse_infill_speed" to "150", "wall_loops" to "4", "some_future_key" to "x"),
            oldSaved = mapOf("sparse_infill_speed" to "100", "wall_loops" to "2"),
            newSaved = mapOf("sparse_infill_speed" to "150", "wall_loops" to "2"),
        )
        assertEquals(mapOf("wall_loops" to "4", "some_future_key" to "x"), moved)
    }

    @Test
    fun `transferredTo moves only the named kind`() {
        val changes = ProjectChanges(
            printer = mapOf("z_offset" to "0.2"),
            print = mapOf("wall_loops" to "4"),
            filaments = listOf(mapOf("filament_cost" to "30")),
        )
        val moved = changes.transferredTo(kind = ChangeKind.Print, oldSaved = mapOf("wall_loops" to "2"), newSaved = mapOf("wall_loops" to "3"))
        assertEquals(mapOf("wall_loops" to "4"), moved.print)
        assertEquals(changes.printer, moved.printer)
        assertEquals(changes.filament, moved.filament)
    }

    @Test
    fun `a transferred value equal to item 0 of a different target vector still fills every element`() {
        val moved = ChangeTransfer.print(
            changes = mapOf("sparse_infill_speed" to "100"),
            oldSaved = mapOf("sparse_infill_speed" to "80"),
            newSaved = mapOf("sparse_infill_speed" to "100,60"),
        )
        assertEquals(mapOf("sparse_infill_speed" to "100,100"), moved)
    }

    @Test
    fun `a transferred value pads to the element count of the target vector`() {
        val moved = ChangeTransfer.print(
            changes = mapOf("sparse_infill_speed" to "150"),
            oldSaved = mapOf("sparse_infill_speed" to "100"),
            newSaved = mapOf("sparse_infill_speed" to "80,80,80"),
        )
        assertEquals(mapOf("sparse_infill_speed" to "150,150,150"), moved)
    }

    @Test
    fun `transfer of a filament change always publishes the filament stale reason only when nothing else changed`() {
        assertTrue(filamentOnly(listOf(ChangeKind.Filament)))
        assertFalse(filamentOnly(listOf(ChangeKind.Filament, ChangeKind.Print)))
        assertFalse(filamentOnly(listOf(ChangeKind.Print)))
    }
}
