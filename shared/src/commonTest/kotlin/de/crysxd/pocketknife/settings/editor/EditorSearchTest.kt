package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.Kind
import de.crysxd.pocketknife.settings.schema.OrcaType
import de.crysxd.pocketknife.settings.schema.Scalar
import de.crysxd.pocketknife.settings.schema.Value
import de.crysxd.pocketknife.settings.schema.schema
import de.crysxd.pocketknife.settings.schema.Help
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditorSearchTest {
    private fun pages() = EditorHarness(schema = EditorHarness.pagesSchema)

    private fun EditorHarness.search(query: String): SearchState {
        if (m.search == null) act { searchOpened(it) }
        act { searchQueryChanged(it, query) }
        return assertNotNull(state().search)
    }

    private fun ids(s: SearchState) = s.results.map { it.rowId }

    @Test
    fun `search is closed by default and opens with a hint that counts all settings`() {
        val h = EditorHarness()
        assertNull(h.state().search)
        h.act { searchOpened(it) }
        val s = assertNotNull(h.state().search)
        val n = h.schema.fields.count { it.key != null }
        assertEquals("Search all $n settings by name, help text or group.", s.hint)
        assertEquals("", s.query)
        assertTrue(s.results.isEmpty())
        assertEquals("", s.emptyText)
        assertEquals("", s.count)
        h.act { searchClosed(it) }
        assertNull(h.state().search)
    }

    @Test
    fun `opening a section while search is open closes the search and opens the section`() {
        val h = EditorHarness()
        h.search("speed")
        h.act { sectionOpened(it, "bed") }
        assertNull(h.state().search)
        assertEquals("bed", h.state().openSectionId)
    }

    @Test
    fun `wide layout starts search with the first letter and leaves it when the query is cleared`() {
        val h = EditorHarness()
        h.act { layoutChanged(it, wide = true) }
        h.act { searchOpened(it) }
        assertNull(h.state().search)
        h.act { searchQueryChanged(it, "sp") }
        assertEquals("sp", assertNotNull(h.state().search).query)
        h.act { searchQueryChanged(it, "") }
        assertNull(h.state().search)
    }

    @Test
    fun `search finds no result and shows the empty text with curly quotes`() {
        val s = EditorHarness().search("xyz")
        assertTrue(s.results.isEmpty())
        assertEquals("No setting matches “xyz”", s.emptyText)
        assertEquals("", s.count)
    }

    @Test
    fun `search ranks label then group or section then help and keeps schema order within a tier`() {
        val s = EditorHarness().search("bed")
        assertEquals(listOf("bed_w", "bed_d", "bed_x", "bed_y", "height", "exclude", "brim_type"), ids(s))
        assertEquals("7 results", s.count)
        val r = s.results.associateBy { it.rowId }
        assertNull(r.getValue("bed_w").snippet) // label match: no snippet
        assertNull(r.getValue("height").snippet) // section match
        assertNotNull(r.getValue("brim_type").snippet) // help only
    }

    @Test
    fun `search highlights the matches in the label and the help snippet`() {
        val h = EditorHarness()
        val infill = h.search("infill").results.first()
        assertEquals("Infill density", infill.label)
        assertEquals(listOf(0, 6), infill.matches)
        val gyroid = h.search("infill gyroid").results.single()
        assertEquals("infill_pattern", gyroid.rowId)
        assertEquals(listOf(0, 6), gyroid.matches)
        val snippet = assertNotNull(gyroid.snippet)
        assertEquals(1, gyroid.snippetMatches.size / 2)
        assertTrue(gyroid.snippetMatches.chunked(2).any { (a, b) -> snippet.substring(a, b) == "Gyroid" })
        assertEquals("1 result", h.state().search!!.count)
    }

    @Test
    fun `search folds case and diacritics in query and in the schema texts`() {
        val schema = CompiledSchema(
            schema(Kind.Print) {
                tab(id = "t", title = "Überblick") {
                    group(id = "g", title = "Düse") {
                        number(
                            id = "a",
                            key = "layer_height",
                            label = "Schichthöhe",
                            codec = Scalar(type = OrcaType.Float, default = Value.Num(0.2)),
                            unit = "mm",
                            help = Help(text = "Dicke einer Schicht, natürlich in Millimetern.", defaultRaw = "0.2"),
                        )
                    }
                }
            },
        )
        val h = EditorHarness(schema = schema)
        assertEquals(listOf("a"), ids(h.search("SCHICHTHOHE")))
        assertEquals(listOf("a"), ids(h.search("Schichthöhe")))
        assertEquals(listOf("a"), ids(h.search("uberblick")))
        assertEquals(listOf("a"), ids(h.search("duse")))
        val help = h.search("naturlich").results.single()
        assertTrue(help.snippet!!.contains("natürlich")) // the original text is shown
        assertEquals("Überblick › Düse", help.path)
        // the match range of a label with a diacritic is valid in the original label
        val label = h.search("hohe").results.single()
        assertEquals("Schichthöhe".substring(label.matches[0], label.matches[1]), "höhe")
    }

    @Test
    fun `search results carry path and the current display value`() {
        val h = EditorHarness()
        val bedW = h.search("bed width").results.single()
        assertEquals("Bed › Size", bedW.path)
        assertEquals("220 mm", bedW.value)
        h.type("infill", "40")
        val infill = h.search("infill density").results.single()
        assertEquals("Extruder", infill.path) // no group title: section only
        assertEquals("40%", infill.value)
    }

    @Test
    fun `search covers both levels and tags results that exist only in Advanced while Simple`() {
        val h = EditorHarness()
        val simple = h.search("origin").results.first()
        assertEquals("bed_x", simple.rowId)
        assertTrue(simple.advancedOnly)
        assertFalse(h.search("bed width").results.first().advancedOnly)
        h.act { modeChanged(it, simple = false) }
        assertFalse(h.search("origin").results.first().advancedOnly)
    }

    @Test
    fun `search excludes rows hidden by a condition and finds them once shown`() {
        val h = EditorHarness()
        assertNull(h.rows().firstOrNull { it.id == "brim_width" })
        assertFalse("brim_width" in ids(h.search("brim width")))
        h.act { searchClosed(it) }
        h.act { pickerOpened(it, "brim_type") }.act { optionPicked(it, "outer_only") }
        assertTrue("brim_width" in ids(h.search("brim width")))
    }

    @Test
    fun `search ignores the profile name field and extra spaces`() {
        val h = EditorHarness()
        assertTrue(h.search("name").results.none { it.rowId == "name" })
        assertEquals(ids(h.search("infill")), ids(h.search("  infill  ")))
    }

    @Test
    fun `picking a result closes search opens the section switches to Advanced and asks for scroll and flash`() {
        val h = pages()
        h.search("origin")
        h.act { searchResultPicked(it, "bed_x") }
        val s = h.state()
        assertNull(s.search)
        assertFalse(s.onMenu)
        assertEquals(EditMode.Advanced, s.mode)
        assertEquals(listOf("bed"), s.sections.map { it.id })
        assertEquals("bed_x", s.scrollToRowId)
        assertEquals("bed_x", s.flashRowId)
        assertTrue(h.rows().any { it.id == "bed_x" })
        h.act { scrolled(it) }
        assertNull(h.state().scrollToRowId)
        assertNull(h.state().flashRowId)
    }

    @Test
    fun `picking a Simple result keeps the level`() {
        val h = pages()
        h.search("infill")
        h.act { searchResultPicked(it, "infill") }
        assertEquals(EditMode.Simple, h.state().mode)
        assertEquals(listOf("extruder"), h.state().sections.map { it.id })
        assertEquals("infill", h.state().flashRowId)
    }

    @Test
    fun `picking a result in a Scroll editor scrolls without changing the section list`() {
        val h = EditorHarness()
        h.search("prime")
        h.act { searchResultPicked(it, "prime_tower") }
        assertEquals("prime_tower", h.state().scrollToRowId)
        assertEquals(EditMode.Advanced, h.state().mode)
        assertTrue(h.rows().any { it.id == "prime_tower" })
    }

    @Test
    fun `picking by id a row hidden by a condition scrolls to its group and does not flash`() {
        val h = pages()
        h.search("brim width")
        h.act { searchResultPicked(it, "brim_width") }
        val s = h.state()
        assertEquals(listOf("extruder"), s.sections.map { it.id })
        assertEquals("extruder.main", s.scrollToRowId)
        assertNull(s.flashRowId)
        assertTrue(s.sections.single().groups.any { it.id == "extruder.main" })
    }

    @Test
    fun `picking into another section while input is invalid asks to fix first and keeps search`() {
        val h = pages()
        h.act { sectionOpened(it, "bed") }.type("height", "abc")
        h.search("infill")
        h.act { searchResultPicked(it, "infill") }
        assertEquals(PromptKind.FixInvalid, h.state().prompt!!.kind)
        assertNotNull(h.state().search)
    }

    @Test
    fun `picking an unknown row does nothing`() {
        val h = pages()
        h.search("infill")
        h.act { searchResultPicked(it, "nope") }.act { searchResultPicked(it, "name") }
        assertNotNull(h.state().search)
        assertNull(h.state().scrollToRowId)
    }

    @Test
    fun `query changes and close are ignored when search is not open`() {
        val h = EditorHarness()
        h.act { searchQueryChanged(it, "x") }
        assertNull(h.state().search)
    }

    @Test
    fun `group jump in Pages sets the scroll target`() {
        val h = EditorHarness(schema = EditorHarness.pagesSchema)
        h.act { sectionOpened(it, "bed") }.act { jump(it, "areas") }
        assertEquals("areas", h.state().scrollToRowId)
        h.act { jump(it, "unknown") }
        assertEquals("areas", h.state().scrollToRowId)
        assertEquals(listOf("size", "areas"), h.state().jumpItems.map { it.id })
        assertEquals("3 settings", h.state().jumpItems.first().detail)
        h.type("bed_w", "300")
        assertEquals("areas", h.state().scrollToRowId)
    }
}
