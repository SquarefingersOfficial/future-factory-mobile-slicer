package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.core.Strings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** zip-picker spec: tree + selection logic. */
class ZipPickerTest {

    private fun entries(vararg paths: String) = paths.map { ZipEntryInfo(path = it, size = 2_500_000L) }

    private fun picker(vararg paths: String) = ZipPicker.open(zipName = "x.zip", entries = entries(*paths))

    private fun ZipPicker.names() = render().rows.map { it.name }

    @Test
    fun `AC2 a single common root folder is left out`() {
        val p = picker("Benchy/a.stl", "Benchy/parts/b.stl")
        assertEquals(listOf("parts", "b.stl", "a.stl"), p.names())
        assertEquals(0, p.render().rows.first().depth)
    }

    @Test
    fun `AC2 two top level folders are kept`() {
        val p = picker("one/a.stl", "two/b.stl")
        assertEquals(listOf("one", "a.stl", "two", "b.stl"), p.names())
    }

    @Test
    fun `AC2 folders first then files each case insensitive`() {
        val p = picker("b.stl", "A.stl", "zeta/x.stl", "Alpha/y.stl", "c.3mf")
        assertEquals(listOf("Alpha", "y.stl", "zeta", "x.stl", "A.stl", "b.stl", "c.3mf"), p.names())
    }

    @Test
    fun `AC2 folders are only made from model paths so empty folders never show`() {
        val p = picker("a/b/c.stl", "d.stl")
        assertEquals(listOf("a", "b", "c.stl", "d.stl"), p.names())
    }

    @Test
    fun `AC3 rows show size and model count with depth`() {
        val rows = picker("a/b/c.stl", "a/d.stl", "e.stl").render().rows
        val a = rows[0]
        assertTrue(a.isFolder)
        assertEquals("2 models", a.detail)
        assertEquals("1 model", rows[1].detail)
        val c = rows[2]
        assertEquals("2.3 MB", c.detail)
        assertEquals(2, c.depth)
        assertFalse(c.isFolder)
    }

    @Test
    fun `AC4 everything starts checked and expanded`() {
        val state = picker("a/b.stl", "a/c.stl", "d.stl").render()
        assertEquals(CheckState.Checked, state.selectAll)
        assertTrue(state.rows.all { it.check == CheckState.Checked })
        assertTrue(state.rows.filter { it.isFolder }.all { it.expanded })
        assertEquals("Import 3 models", state.importLabel)
        assertTrue(state.importEnabled)
        assertNull(state.hint)
    }

    @Test
    fun `AC5 a file toggles and the folder turns partial then unchecked`() {
        var p = picker("a/b.stl", "a/c.stl", "d.stl")
        p = p.toggled("a/b.stl")
        assertEquals(CheckState.Partial, p.render().rows.first().check)
        assertEquals(CheckState.Partial, p.render().selectAll)
        p = p.toggled("a/c.stl")
        assertEquals(CheckState.Unchecked, p.render().rows.first().check)
        assertEquals(CheckState.Partial, p.render().selectAll)
    }

    @Test
    fun `AC5 a folder checkbox checks all below when partial or none and unchecks when all were checked`() {
        var p = picker("a/b.stl", "a/c.stl", "d.stl").toggled("a/b.stl")
        p = p.toggled("a/")
        assertEquals(listOf("a/b.stl", "a/c.stl", "d.stl"), p.selectedPaths())
        p = p.toggled("a/")
        assertEquals(listOf("d.stl"), p.selectedPaths())
        p = p.toggled("a/")
        assertEquals(CheckState.Checked, p.render().rows.first().check)
    }

    @Test
    fun `AC6 collapsing hides the children and keeps the selection`() {
        var p = picker("a/b.stl", "a/c.stl", "d.stl").toggled("a/b.stl")
        p = p.expandToggled("a/")
        val rows = p.render().rows
        assertEquals(listOf("a", "d.stl"), rows.map { it.name })
        assertFalse(rows[0].expanded)
        assertEquals(CheckState.Partial, rows[0].check)
        assertEquals(listOf("a/c.stl", "d.stl"), p.selectedPaths())
        p = p.expandToggled("a/")
        assertEquals(4, p.render().rows.size)
    }

    @Test
    fun `AC7 select all checks all or unchecks when all were checked`() {
        var p = picker("a/b.stl", "c.stl").toggled("c.stl")
        assertEquals(CheckState.Partial, p.render().selectAll)
        p = p.selectAllToggled()
        assertEquals(2, p.selectedCount())
        p = p.selectAllToggled()
        assertEquals(0, p.selectedCount())
        assertEquals(CheckState.Unchecked, p.render().selectAll)
    }

    @Test
    fun `AC8 label singular plural and disabled with nothing checked`() {
        var p = picker("a.stl", "b.stl").toggled("a.stl")
        assertEquals("Import 1 model", p.render().importLabel)
        p = p.toggled("b.stl")
        assertFalse(p.render().importEnabled)
        assertNull(p.render().hint)
    }

    @Test
    fun `AC8 more than 100 files disables import with the hint`() {
        val p = ZipPicker.open(zipName = "x.zip", entries = (0..100).map { ZipEntryInfo(path = "p$it.stl", size = 10) })
        val state = p.render()
        assertFalse(state.importEnabled)
        assertEquals(Strings.ZipPicker.TOO_MANY, state.hint)
        assertTrue(p.toggled("p0.stl").render().importEnabled)
    }

    @Test
    fun `AC8 more than 2 GB disables import and 100 wins when both apply`() {
        val big = ZipEntryInfo(path = "big.stl", size = ModelZip.MAX_UNPACKED_BYTES)
        val p = ZipPicker.open(zipName = "x.zip", entries = listOf(big, ZipEntryInfo(path = "s.stl", size = 1)))
        assertFalse(p.render().importEnabled)
        assertEquals(Strings.ZipPicker.TOO_LARGE, p.render().hint)
        assertTrue(p.toggled("s.stl").render().importEnabled)
        val both = ZipPicker.open(zipName = "x.zip", entries = (0..100).map { ZipEntryInfo(path = "p$it.stl", size = ModelZip.MAX_UNPACKED_BYTES) })
        assertEquals(Strings.ZipPicker.TOO_MANY, both.render().hint)
    }

    @Test
    fun `AC9 selection is returned in list order not click order`() {
        val p = picker("z/a.stl", "b.stl", "A.stl", "z/B.stl").toggled("b.stl").toggled("z/a.stl").toggled("b.stl").toggled("z/a.stl")
        assertEquals(listOf("z/a.stl", "z/B.stl", "A.stl", "b.stl"), p.selectedPaths())
    }

    @Test
    fun `AC12 accessibility labels name the item and state`() {
        val p = picker("a/b.stl", "a/c.stl", "d.stl").toggled("a/b.stl")
        val folder = p.render().rows.first()
        assertEquals("a, Partly checked", folder.checkAccessibilityLabel)
        assertEquals("Collapse a", folder.expandAccessibilityLabel)
        assertEquals("Expand a", p.expandToggled("a/").render().rows.first().expandAccessibilityLabel)
        assertEquals("b.stl, Not checked", p.render().rows[1].checkAccessibilityLabel)
        assertEquals("c.stl, Checked", p.render().rows[2].checkAccessibilityLabel)
        assertNull(p.render().rows[1].expandAccessibilityLabel)
    }

    @Test
    fun `size labels`() {
        assertEquals("812 B", Strings.ZipPicker.sizeLabel(812))
        assertEquals("3.4 kB", Strings.ZipPicker.sizeLabel(3500))
        assertEquals("1.5 GB", Strings.ZipPicker.sizeLabel(1_610_612_736))
    }
}
