package de.crysxd.pocketknife.settings.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The shared list structure both UIs render (anchors, group in view). */
class EditListTest {
    private fun scroll() = EditorHarness().act { modeChanged(it, simple = false) }

    private fun pages() = EditorHarness(schema = EditorHarness.pagesSchema).act { modeChanged(it, simple = false) }

    @Test
    fun `scroll list reports the section for every item`() {
        val h = scroll()
        val list = EditList.from(h.state())
        val sections = h.state().sections
        assertTrue(sections.size > 1)
        for (block in list.blocks) {
            assertTrue(block.groupId in sections.map { it.id })
            for (item in block.items) assertEquals(block.groupId, list.groupOfKey(item.key))
        }
        // index 0 is the first section header; the item after the last section's header belongs to that section
        assertEquals(sections.first().id, list.groupAt(0))
        assertEquals(sections.last().id, list.groupAt(Int.MAX_VALUE))
    }

    @Test
    fun `pages list reports the group and anchors a row`() {
        val h = pages().act { sectionOpened(it, "bed") }
        val state = h.state()
        val list = EditList.from(state)
        val group = state.sections.single().groups.first { it.rows.isNotEmpty() }
        val row = group.rows.first()
        assertEquals(group.id, list.groupOfKey(row.id))
        assertEquals(row.id, list.anchorOf(row.id))
        assertEquals("group:${group.id}", list.anchorOf(group.id))
        assertNull(list.anchorOf("nope"))
        assertNull(list.indexOf("nope"))
    }

    @Test
    fun `scroll index of a row is one before it and a header is exact`() {
        val list = EditList.from(scroll().state())
        val section = list.blocks.last().header!!
        assertEquals(list.indexOf(section.id), list.scrollIndexOf(section.id))
        val row = list.blocks.last().items.first { it.row != null }
        assertEquals(list.indexOf(row.key)!! - 1, list.scrollIndexOf(row.key))
        assertNotNull(list.anchorOf(section.id))
    }

    @Test
    fun `reset button sits on the changed group only and resets only it`() {
        val h = scroll().type("height", "300")
        val headers = EditList.from(h.state()).blocks.mapNotNull { it.header }
        assertEquals("size", headers.first { it.resetGroupId != null && it.id == "bed" }.resetGroupId)
        assertNull(headers.first { it.key == "group:areas" }.resetGroupId)
        assertEquals("Bed › Excluded", headers.first { it.key == "group:areas" }.title)
        h.act { resetGroupRequested(it, "areas") }
        assertNull(h.state().prompt)
        h.act { resetGroupRequested(it, "size") }.act { promptConfirmed(it) }
        assertEquals("250", h.row("height").value)
    }
}
