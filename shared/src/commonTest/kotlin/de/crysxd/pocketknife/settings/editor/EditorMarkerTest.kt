package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.settings.demo.InMemoryEditSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Markers (settings-editor spec AC8 to AC10): accent = unsaved change, subtle = differs from the library. */
class EditorMarkerTest {
    /** Library printer whose saved state already overrides the layer height (0.28 vs library 0.20). */
    private fun harness() = EditorHarness(InMemoryEditSession.library(overrides = mapOf("layer_height" to "0.28")))

    @Test
    fun `a saved library difference shows the subtle marker and an edit shows the accent marker`() {
        val h = harness()
        assertEquals(RowMarker.Library, h.row("layer_height").marker)
        assertEquals(RowMarker.Off, h.row("height").marker)
        h.type("height", "300")
        val edited = h.row("height")
        assertEquals(RowMarker.Unsaved, edited.marker)
        assertNotNull(edited.markerA11y)
        assertTrue(edited.fromLibrary && edited.unsaved)
    }

    @Test
    fun `accent wins when both apply and the library marker is back after undo`() {
        val h = harness()
        h.type("layer_height", "0.3")
        assertEquals(RowMarker.Unsaved, h.row("layer_height").marker)
        h.act { markerTapped(it, "layer_height") }
        val p = h.state().prompt
        assertEquals(PromptKind.UndoField, p?.kind, "the accent dot confirms the undo")
        assertEquals("Undo your change to Layer height?", p?.title)
        assertEquals("0.3", h.raw("layer_height"), "nothing changes before the confirm")
        h.act { promptConfirmed(it) }
        assertEquals("0.28", h.raw("layer_height"))
        assertEquals(RowMarker.Library, h.row("layer_height").marker)
        assertFalse(h.state().dirty)
    }

    @Test
    fun `undo works on an untouched library field and on typed invalid text`() {
        val h = harness()
        h.type("height", "300").act { undoRequested(it, "height") }
        assertEquals("250", h.raw("printable_height"))
        assertEquals(RowMarker.Off, h.row("height").marker)
        h.type("height", "abc")
        assertEquals(RowMarker.Unsaved, h.row("height").marker, "refused input still counts as unsaved")
        h.act { undoRequested(it, "height") }
        assertFalse(h.m.hasInvalidInput)
    }

    @Test
    fun `undo of one bed field leaves its sibling of the same key alone`() {
        val h = harness()
        h.type("bed_w", "300").type("bed_d", "310")
        h.act { undoRequested(it, "bed_w") }
        assertEquals("0x0,220x0,220x310,0x310", h.raw("printable_area"))
    }

    @Test
    fun `library reset still asks and a reset field is then unsaved`() {
        val h = harness()
        h.act { markerTapped(it, "layer_height") }
        assertEquals(PromptKind.ResetField, h.state().prompt?.kind)
        h.act { promptConfirmed(it) }
        assertEquals("0.20", h.raw("layer_height"))
        val row = h.row("layer_height")
        assertEquals(RowMarker.Unsaved, row.marker)
        assertFalse(row.fromLibrary)
        // Undo (confirmed) brings the saved library difference back.
        h.act { markerTapped(it, "layer_height") }.act { promptConfirmed(it) }
        assertEquals("0.28", h.raw("layer_height"))
        assertEquals(RowMarker.Library, h.row("layer_height").marker)
    }

    @Test
    fun `after save the unsaved marker is gone and the library marker stays`() {
        val h = harness()
        h.type("height", "300")
        val saved = EditorHarness(InMemoryEditSession.library(overrides = mapOf("layer_height" to "0.28", "printable_height" to "300")))
        val row = saved.row("height")
        assertEquals(RowMarker.Library, row.marker)
        assertFalse(row.unsaved)
        assertFalse(saved.state().dirty)
    }

    @Test
    fun `menu badges count unsaved changes and library differences separately`() {
        val h = harness()
        h.type("height", "300")
        val menu = h.state().menu.associateBy { it.id }
        val bed = menu.getValue("bed")
        assertEquals(1, bed.unsavedCount)
        assertEquals("1 changed", bed.changedBadge)
        assertEquals(1, bed.libraryCount)
        assertEquals(1, bed.libraryCount)
        val extruder = menu.getValue("extruder")
        assertEquals(0, extruder.unsavedCount)
        assertNull(extruder.changedBadge)
        assertEquals(1, extruder.libraryCount)
        assertTrue(h.state().menu.first { it.id == "extruder" }.libraryCount == 1)
        assertTrue(h.state().canResetAll)
    }

    @Test
    fun `custom profiles have no library marker but still show unsaved changes`() {
        val h = EditorHarness(InMemoryEditSession.custom())
        assertEquals(RowMarker.Off, h.row("layer_height").marker)
        h.type("layer_height", "0.3")
        val row = h.row("layer_height")
        assertEquals(RowMarker.Unsaved, row.marker)
        assertFalse(row.fromLibrary)
        h.act { markerTapped(it, "layer_height") }.act { promptConfirmed(it) }
        assertEquals(RowMarker.Off, h.row("layer_height").marker)
        assertFalse(h.state().canResetAll)
    }
}
