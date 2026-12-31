package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.settings.demo.InMemoryEditSession
import de.crysxd.pocketknife.settings.schema.ProfileFacts
import de.crysxd.pocketknife.settings.schema.ProfileSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditorHelpUnitTest {
    private fun help(h: EditorHarness, id: String): HelpState {
        h.act { helpOpened(it, id) }
        return assertNotNull(h.state().help)
    }

    @Test
    fun `AC15 help state holds title path text and a range line for numbers`() {
        val h = EditorHarness()
        val s = help(h, "layer_height")
        assertEquals("Layer height", s.title)
        assertEquals("Extruder", s.path)
        assertEquals("Thickness of each printed layer. Thinner layers look smoother and print slower.", s.text)
        assertEquals("Range 0.05 to 0.6 mm. Default 0.2 mm.", s.rangeLine)
        assertEquals("Bed › Size", help(h, "height").path)
        assertEquals("Range 10 to 2000 mm. Default 250 mm.", help(h, "height").rangeLine)
        h.act { helpDismissed(it) }
        assertNull(h.state().help)
    }

    @Test
    fun `AC15 percent and mm or percent rows say their ranges`() {
        val h = EditorHarness()
        assertEquals("Range 0 to 100%. Default 15%.", help(h, "infill").rangeLine)
        assertEquals("Range 0.1 to 2 mm or 10 to 500%. Default 0.45 mm.", help(h, "line_width").rangeLine)
    }

    @Test
    fun `AC15 picks list their options and toggles show their default`() {
        val h = EditorHarness()
        assertEquals("Options: Grid, Gyroid, Honeycomb. Default Grid.", help(h, "infill_pattern").rangeLine)
        assertEquals("Default Off.", help(h, "prime_tower").rangeLine)
    }

    @Test
    fun `AC15 range line numbers use the locale separator`() {
        val h = EditorHarness(separator = ',')
        assertEquals("Range 0,05 to 0,6 mm. Default 0,2 mm.", help(h, "layer_height").rangeLine)
    }

    @Test
    fun `AC15 gcode help has text and no range line and rows without help do not open`() {
        val h = EditorHarness()
        assertNull(help(h, "start_gcode").rangeLine)
        h.act { helpDismissed(it) }
        h.act { helpOpened(it, "end_gcode") } // no help text
        assertNull(h.state().help)
        h.act { helpOpened(it, "nope") }
        assertNull(h.state().help)
    }

    @Test
    fun `AC15 hasHelp is true exactly for fields that carry help`() {
        val h = EditorHarness().act { modeChanged(it, simple = false) }
        assertTrue(h.row("nozzle").hasHelp)
        assertTrue(h.row("start_gcode").hasHelp)
        assertFalse(h.row("end_gcode").hasHelp)
        assertFalse(h.row("bed_x").hasHelp)
    }

    // ---- AC13 mm / % switch ----

    private fun lineWidth(h: EditorHarness) = h.row("line_width")

    @Test
    fun `AC13 switch converts mm to percent and back with the draft base`() {
        val h = EditorHarness(InMemoryEditSession.library(overrides = mapOf("nozzle_diameter" to "0.6")))
        assertEquals(0, lineWidth(h).unitSwitch!!.index)
        h.act { unitSwitched(it, "line_width") }
        assertEquals("75%", h.raw("line_width"))
        assertEquals("%", lineWidth(h).unit)
        assertEquals("75", lineWidth(h).value)
        assertEquals(1, lineWidth(h).unitSwitch!!.index)
        h.act { unitSwitched(it, "line_width") }
        assertEquals("0.45", h.raw("line_width"))
        assertEquals("mm", lineWidth(h).unit)
        assertEquals(0, lineWidth(h).unitSwitch!!.index)
    }

    @Test
    fun `AC13 switch uses the facts nozzle when the draft has no base`() {
        val h = EditorHarness(InMemoryEditSession.library(base = InMemoryEditSession.libraryBase - "nozzle_diameter"))
        assertTrue(lineWidth(h).unitSwitch!!.enabled)
        h.act { unitSwitched(it, "line_width") }
        assertEquals("112.5%", h.raw("line_width"))
        assertEquals("112.5", lineWidth(h).value)
        h.act { unitSwitched(it, "line_width") }
        assertEquals("0.45", h.raw("line_width"))
    }

    @Test
    fun `AC13 the conversion rounds to the display decimals`() {
        val h = EditorHarness(InMemoryEditSession.library(overrides = mapOf("nozzle_diameter" to "0.7")))
        h.act { unitSwitched(it, "line_width") }
        assertEquals("64.286%", h.raw("line_width")) // 0.45 / 0.7 = 64.2857...
        h.act { unitSwitched(it, "line_width") }
        assertEquals("0.45", h.raw("line_width")) // 0.642860 * 0.7 = 0.449999 rounds to 3 decimals
    }

    @Test
    fun `AC13 the converted value is clamped into the range of the new unit`() {
        val h = EditorHarness(InMemoryEditSession.library(overrides = mapOf("line_width" to "10%")))
        h.act { unitSwitched(it, "line_width") } // 10% of 0.4 = 0.04, minimum is 0.1 mm
        assertEquals("0.1", h.raw("line_width"))
        val big = EditorHarness(InMemoryEditSession.library(overrides = mapOf("line_width" to "0.05", "nozzle_diameter" to "2")))
        big.act { unitSwitched(it, "line_width") } // 2.5% is below 10%
        assertEquals("10%", big.raw("line_width"))
    }

    @Test
    fun `AC13 the switch is disabled without a base and does nothing`() {
        val session = InMemoryEditSession(
            title = "t",
            caption = "c",
            name = "n",
            base = InMemoryEditSession.libraryBase - "nozzle_diameter",
            current = InMemoryEditSession.libraryBase - "nozzle_diameter",
            facts = ProfileFacts(source = ProfileSource.Library, nozzleDiameter = null, activePlate = null, extra = emptyMap()),
        )
        val h = EditorHarness(session)
        assertFalse(lineWidth(h).unitSwitch!!.enabled)
        h.act { unitSwitched(it, "line_width") }
        assertEquals("0.45", h.raw("line_width"))
        val zero = EditorHarness(InMemoryEditSession.library(overrides = mapOf("nozzle_diameter" to "0")))
        assertFalse(lineWidth(zero).unitSwitch!!.enabled)
        zero.act { unitSwitched(it, "line_width") }
        assertEquals("0.45", zero.raw("line_width"))
    }

    @Test
    fun `AC13 the switch is disabled while the row has invalid input`() {
        val h = EditorHarness().type("line_width", "abc")
        assertFalse(lineWidth(h).unitSwitch!!.enabled)
        h.act { unitSwitched(it, "line_width") }
        assertEquals("abc", lineWidth(h).value)
        assertEquals("0.45", h.raw("line_width"))
        h.type("line_width", "0.5")
        assertTrue(lineWidth(h).unitSwitch!!.enabled)
    }

    @Test
    fun `AC13 switching ignores rows without a switch`() {
        val h = EditorHarness()
        h.act { unitSwitched(it, "layer_height") }.act { unitSwitched(it, "nope") }
        assertEquals("0.20", h.raw("layer_height"))
    }
}
