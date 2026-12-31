package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.settings.demo.InMemoryEditSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Field kinds and codecs through the editor (beyond one AC each). */
class EditorKindsTest {
    private fun h(session: InMemoryEditSession = InMemoryEditSession.library()) = EditorHarness(session).act { modeChanged(it, simple = false) }

    @Test
    fun `toggle and pick write the draft`() {
        val h = h()
        h.act { toggled(it, "prime_tower", on = true) }
        assertEquals("1", h.raw("enable_prime_tower"))
        assertTrue(h.row("prime_tower").checked)
        assertEquals("On", h.row("prime_tower").value)
        h.act { pickerOpened(it, "infill_pattern") }
        val picker = assertNotNull(h.state().picker)
        assertEquals(listOf("grid", "gyroid", "honeycomb"), picker.options.map { it.id })
        assertEquals("grid", picker.selectedId)
        h.act { optionPicked(it, "gyroid") }
        assertEquals("gyroid", h.raw("sparse_infill_pattern"))
        assertNull(h.state().picker)
        assertEquals("Gyroid", h.row("infill_pattern").value)
        h.act { pickerOpened(it, "brim_type") }.act { pickerDismissed(it) }
        assertNull(h.state().picker)
    }

    @Test
    fun `enabledWhen greys the row and blocks intents`() {
        val h = h()
        h.type("infill", "0")
        val row = h.row("infill_pattern")
        assertFalse(row.enabled)
        assertEquals("Needs infill above 0%", row.hint)
        h.act { pickerOpened(it, "infill_pattern") }
        assertNull(h.state().picker)
    }

    @Test
    fun `vector items edit one entry and keep the other`() {
        val h = h()
        h.type("speed_x", "600").type("speed_x_silent", "250")
        assertEquals("600,250", h.raw("machine_max_speed_x"))
        assertTrue(h.row("speed_x").fromLibrary)
    }

    @Test
    fun `auto codec shows Auto and Use default stores the sentinel`() {
        val h = h()
        var row = h.row("ironing_fan")
        assertTrue(row.auto)
        assertEquals("Auto", row.value)
        h.type("ironing_fan", "30")
        row = h.row("ironing_fan")
        assertFalse(row.auto)
        assertEquals("30", row.value)
        assertEquals("30", h.raw("ironing_fan_speed"))
        h.type("ironing_fan", "150") // above max
        assertEquals("Maximum 100%", h.row("ironing_fan").error)
        h.type("ironing_fan", "-1") // the sentinel is never an error
        assertNull(h.row("ironing_fan").error)
        h.type("ironing_fan", "30").act { autoCleared(it, "ironing_fan") }
        assertEquals("-1", h.raw("ironing_fan_speed"))
        assertTrue(h.row("ironing_fan").auto)
    }

    @Test
    fun `float or percent keeps its unit and exposes a switch with a ratio base`() {
        val h = h(InMemoryEditSession.library(overrides = mapOf("line_width" to "110%")))
        val row = h.row("line_width")
        assertEquals("%", row.unit)
        assertEquals("110", row.value)
        val sw = assertNotNull(row.unitSwitch)
        assertEquals(listOf("mm", "%"), sw.options)
        assertEquals(1, sw.index)
        assertTrue(sw.enabled)
        h.type("line_width", "120")
        assertEquals("120%", h.raw("line_width"))
        h.type("line_width", "5") // below the 10% minimum
        assertEquals("Minimum 10%", h.row("line_width").error)
        val mm = h()
        assertEquals("mm", mm.row("line_width").unit)
        assertEquals("0.45", mm.row("line_width").value)
    }

    @Test
    fun `areas add edit and remove and buffers follow the removed index`() {
        val h = h()
        h.act { areaAdded(it, "exclude") }.act { areaAdded(it, "exclude") }
        h.act { areaCellChanged(it, "exclude", 1, "x", "50") }
        h.act { areaCellChanged(it, "exclude", 1, "w", "abc") }
        assertEquals(listOf("0", "50"), h.row("exclude").areas.map { it.x })
        assertEquals("abc", h.row("exclude").areas[1].w)
        assertFalse(h.state().canSave)
        h.act { areaRemoved(it, "exclude", 0) }
        assertEquals(1, h.row("exclude").areas.size)
        assertEquals("abc", h.row("exclude").areas[0].w) // buffer moved with its area
        h.act { areaRemoved(it, "exclude", 0) }
        assertTrue(h.row("exclude").areas.isEmpty())
        assertEquals("0x0", h.raw("bed_exclude_area"))
        assertFalse(h.state().canSave)
        assertFalse(h.state().dirty)
    }

    @Test
    fun `colour validates hex and shows a swatch`() {
        val h = h()
        assertEquals("#F2754E", h.row("colour").swatchHex)
        h.act { colourPicked(it, "colour", "red") }
        assertEquals("Enter a colour like #FF8800", h.row("colour").error)
        assertEquals("#F2754E", h.row("colour").swatchHex)
        assertFalse(h.state().canSave)
        h.act { colourPicked(it, "colour", "#123456") }
        assertEquals("#123456", h.row("colour").swatchHex)
        assertNull(h.row("colour").error)
    }

    @Test
    fun `custom bed shape is read only and passes through`() {
        val h = h(InMemoryEditSession.library(overrides = mapOf("printable_area" to "0x0,100x0,100x100,0x100,50x120")))
        assertEquals("Custom shape", h.row("bed_w").value)
        assertTrue(h.row("bed_w").readOnly)
        h.type("bed_w", "300")
        assertEquals("0x0,100x0,100x100,0x100,50x120", h.raw("printable_area"))
    }

    @Test
    fun `gcode row previews three lines`() {
        val h = h(InMemoryEditSession.library(overrides = mapOf("machine_start_gcode" to "a\nb\nc\nd\ne")))
        val row = h.row("start_gcode")
        assertEquals(listOf("a", "b", "c"), row.gcodePreview)
        assertEquals("… 2 more lines", row.gcodeMoreLines)
        assertEquals("5 lines", row.value)
    }

    @Test
    fun `menu counts settings and changes and warnings`() {
        val h = h().type("nozzle", "1.5").type("height", "500")
        val extruder = h.state().menu.first { it.id == "extruder" }
        assertEquals(1, extruder.libraryCount)
        assertEquals(1, extruder.warningCount)
        assertEquals("11 settings".replace("11", extruder.settingCount.toString()), extruder.summary)
        assertEquals(1, h.state().menu.first { it.id == "bed" }.warningCount)
        assertTrue(h.state().jumpItems.map { it.id }.containsAll(listOf("bed", "extruder")))
    }
}
