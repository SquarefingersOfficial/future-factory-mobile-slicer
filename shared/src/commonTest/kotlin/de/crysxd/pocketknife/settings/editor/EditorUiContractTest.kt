package de.crysxd.pocketknife.settings.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** State additions of the editor UI contract. */
class EditorUiContractTest {
    private fun h() = EditorHarness().act { modeChanged(it, simple = false) }

    @Test
    fun `pick rows carry options and native choice writes without a picker`() {
        val h = h()
        val row = h.row("infill_pattern")
        assertEquals(listOf("grid", "gyroid", "honeycomb"), row.options.map { it.id })
        assertEquals("grid", row.selectedOptionId)
        assertFalse(row.searchable)
        h.act { optionChosen(it, "infill_pattern", "gyroid") }
        assertEquals("gyroid", h.raw("sparse_infill_pattern"))
        assertEquals("gyroid", h.row("infill_pattern").selectedOptionId)
        assertNull(h.state().picker)
        // unknown option and disabled row are ignored
        h.act { optionChosen(it, "infill_pattern", "nope") }
        assertEquals("gyroid", h.raw("sparse_infill_pattern"))
        h.type("infill", "0")
        h.act { optionChosen(it, "infill_pattern", "grid") }
        assertEquals("gyroid", h.raw("sparse_infill_pattern"))
    }

    @Test
    fun `option lists are shared between emissions`() {
        val h = h()
        assertSame(h.row("infill_pattern").options, h.row("infill_pattern").options)
    }

    @Test
    fun `searchable pick row and auto capable flag`() {
        val h = h()
        assertTrue(h.rows().any { it.kind == RowKind.Pick && it.searchable })
        assertTrue(h.row("ironing_fan").autoCapable)
        assertTrue(h.row("ironing_fan").auto)
        assertFalse(h.row("layer_height").autoCapable)
    }

    @Test
    fun `wide layout opens a section instead of the menu page and ignores back`() {
        val h = EditorHarness(schema = EditorHarness.pagesSchema)
        assertTrue(h.state().onMenu)
        h.act { layoutChanged(it, wide = true) }
        val s = h.state()
        assertFalse(s.onMenu)
        assertTrue(s.wide)
        assertEquals(h.ctx.schema.tabs.first().id, s.openSectionId)
        assertEquals(1, s.sections.size)
        h.act { backToMenu(it) }
        assertFalse(h.state().onMenu)
        h.act { sectionOpened(it, "bed") }
        assertEquals("bed", h.state().openSectionId)
        h.act { layoutChanged(it, wide = false) }
        assertFalse(h.state().wide)
        h.act { backToMenu(it) }
        assertTrue(h.state().onMenu)
        assertNull(h.state().openSectionId)
    }
}

class EditorPickerSearchTest {
    @Test
    fun `searchable picker filters options and resets on open and pick`() {
        val h = EditorHarness().act { modeChanged(it, simple = false) }
        val id = h.rows().first { it.kind == RowKind.Pick && it.searchable }.id
        h.act { pickerOpened(it, id) }
        val all = h.state().picker!!.options
        assertTrue(all.size > 1)
        h.act { pickerQueryChanged(it, all[1].label.take(3).lowercase()) }
        val filtered = h.state().picker!!
        assertTrue(filtered.options.size in 1 until all.size || filtered.options.size == all.size)
        assertTrue(filtered.options.any { it.id == all[1].id })
        assertEquals(all[1].label.take(3).lowercase(), filtered.query)
        h.act { pickerQueryChanged(it, "zzzzqq") }
        assertTrue(h.state().picker!!.options.isEmpty())
        h.act { pickerDismissed(it) }.act { pickerOpened(it, id) }
        assertEquals("", h.state().picker!!.query)
        assertEquals(all, h.state().picker!!.options)
    }
}
