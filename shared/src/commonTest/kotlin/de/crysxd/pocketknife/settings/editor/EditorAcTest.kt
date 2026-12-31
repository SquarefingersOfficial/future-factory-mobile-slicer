package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.feature.project.SwitchAction
import de.crysxd.pocketknife.settings.demo.DemoSchema
import de.crysxd.pocketknife.settings.demo.InMemoryEditSession
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditorAcTest {
    private fun h(session: InMemoryEditSession = InMemoryEditSession.library()) = EditorHarness(session)

    @Test
    fun `AC1 sections hold only tabs with visible rows and advancedOnlyListed tabs stay in the menu`() {
        val h = h()
        val s = h.state()
        assertEquals(listOf("general", "bed", "motion", "extruder"), s.sections.map { it.id })
        assertEquals(listOf("general", "bed", "motion", "extruder", "gcode"), s.menu.map { it.id })
        // Rows follow schema order, Advanced rows are hidden in Simple.
        assertEquals(listOf("bed_w", "bed_d", "height", "exclude"), s.sections.first { it.id == "bed" }.rows.map { it.id })
        // brim_width hidden until a brim type is picked, same emission.
        assertNull(h.rows().firstOrNull { it.id == "brim_width" })
        h.act { pickerOpened(it, "brim_type") }.act { optionPicked(it, "outer_only") }
        assertNotNull(h.rows().firstOrNull { it.id == "brim_width" })
        // Picking the G-code section in Simple switches to Advanced, then scrolls there.
        h.act { jump(it, "gcode") }
        assertEquals(EditMode.Advanced, h.state().mode)
        assertEquals("gcode", h.state().scrollToRowId)
        assertTrue(h.state().sections.any { it.id == "gcode" })
        h.act { scrolled(it) }
        assertNull(h.state().scrollToRowId)
    }

    @Test
    fun `jump menu is hidden with fewer than two targets`() {
        val h = EditorHarness(schema = EditorHarness.pagesSchema)
        h.act { sectionOpened(it, "bed") }
        assertTrue(h.state().showJumpMenu)
        h.act { backToMenu(it) }
        h.act { sectionOpened(it, "general") }
        assertEquals(1, h.state().jumpItems.size)
        assertFalse(h.state().showJumpMenu)
    }

    @Test
    fun `AC1 Pages navigation shows the menu and then one section`() {
        val h = EditorHarness(schema = EditorHarness.pagesSchema)
        var s = h.state()
        assertTrue(s.onMenu)
        assertEquals(EditNavigation.Pages, s.navigation)
        assertTrue(s.sections.isEmpty())
        assertEquals(5, s.menu.size)
        h.act { sectionOpened(it, "bed") }
        s = h.state()
        assertFalse(s.onMenu)
        assertEquals(listOf("bed"), s.sections.map { it.id })
        assertEquals(listOf("size", "areas"), s.jumpItems.map { it.id })
        assertEquals("Size", s.jumpLabel)
        // The label follows the group in view (AC10).
        val second = s.jumpItems[1]
        h.act { groupInView(it, "areas") }
        assertEquals(second.title, h.state().jumpLabel)
        h.act { groupInView(it, "unknown") }
        assertEquals(s.jumpItems[0].title, h.state().jumpLabel)
        h.act { backToMenu(it) }
        assertTrue(h.state().onMenu)
        // Advanced-only section: opens in Simple with the explanation, no mode switch.
        h.act { sectionOpened(it, "gcode") }
        assertEquals(EditMode.Simple, h.state().mode)
        assertEquals("All G-code settings are advanced. Switch to Advanced to see them.", h.state().sections.single().advancedOnlyNote)
        assertTrue(h.state().sections.single().groups.isEmpty())
    }

    @Test
    fun `AC2 mode toggle defaults to Simple and switching never changes values`() {
        val h = h()
        assertTrue(h.state().showModeToggle)
        assertEquals(EditMode.Simple, h.state().mode)
        assertNull(h.rows().firstOrNull { it.id == "bed_x" })
        val before = h.m.draft
        h.act { modeChanged(it, simple = false) }
        assertNotNull(h.rows().firstOrNull { it.id == "bed_x" })
        h.act { modeChanged(it, simple = true) }
        assertEquals(before, h.m.draft)
        assertFalse(h.state().dirty)
    }

    @Test
    fun `AC3 number rows accept comma and dot and store a dot and display the locale separator with unit`() {
        val h = h()
        h.type("layer_height", "0,3")
        assertEquals("0.3", h.raw("layer_height"))
        h.type("layer_height", "0.25")
        assertEquals("0.25", h.raw("layer_height"))
        assertEquals("0.25", h.row("layer_height").value)
        assertEquals("mm", h.row("layer_height").unit)
        val de = EditorHarness(session = InMemoryEditSession.library(), separator = ',')
        assertEquals("0,2", de.row("layer_height").value)
        de.type("layer_height", "0,35")
        assertEquals("0.35", de.raw("layer_height"))
        assertEquals("0,35", de.row("layer_height").value)
        // Trailing zeros are trimmed, library "0.20" shows "0.2".
        assertEquals("0.2", h().row("layer_height").value)
        assertEquals("%", h().row("infill").unit)
    }

    @Test
    fun `AC4 rows carry enabled and readOnly and hint and warning and modified`() {
        val h = h().act { modeChanged(it, simple = false) }
        assertTrue(h.row("speed_x_silent").enabled)
        assertNull(h.row("speed_x_silent").hint)
        h.act { pickerOpened(it, "flavor") }.act { optionPicked(it, "klipper") }
        assertFalse(h.row("speed_x_silent").enabled)
        assertEquals("Silent mode needs Marlin 2", h.row("speed_x_silent").hint)
        assertTrue(h.row("fw_retraction").readOnly)
        assertFalse(h.row("layer_height").readOnly)
        // A read-only row ignores intents.
        h.act { toggled(it, "fw_retraction", on = true) }
        assertEquals("0", h.raw("use_firmware_retraction"))
        assertTrue(h.row("flavor").fromLibrary)
        assertEquals("0.4 mm", h.row("nozzle_info").value)
        assertTrue(h.row("nozzle_info").readOnly)
    }

    @Test
    fun `AC5 errors block save and never touch the draft`() {
        val h = h()
        for ((text, error) in listOf(
            "" to "Enter a number",
            "abc" to "Enter a number",
            "0.4 mm" to "Enter a number",
            "1e2" to "Enter a number",
            "0.01" to "Minimum 0.05 mm",
            "0.9" to "Maximum 0.6 mm",
        )) {
            h.type("layer_height", text)
            assertEquals(error, h.row("layer_height").error, text)
            assertEquals(text, h.row("layer_height").value)
            assertEquals("0.20", h.raw("layer_height"))
            assertFalse(h.state().canSave)
        }
        h.type("layer_height", "0.3")
        assertNull(h.row("layer_height").error)
        assertTrue(h.state().canSave)
        // Bad area rectangle: width must be above 0.
        h.act { areaAdded(it, "exclude") }
        h.act { areaCellChanged(it, "exclude", 0, "w", "0") }
        assertEquals("Must be greater than 0", h.row("exclude").areas.single().error)
        assertEquals("0", h.row("exclude").areas.single().w)
        // Only the invalid cell is flagged, even when another cell of the area was typed first.
        h.act { areaCellChanged(it, "exclude", 0, "x", "5") }
        assertEquals("w", h.row("exclude").areas.single().errorCell)
        assertFalse(h.state().canSave)
        h.act { areaCellChanged(it, "exclude", 0, "w", "30") }
        assertNull(h.row("exclude").areas.single().error)
        assertTrue(h.state().canSave)
    }

    @Test
    fun `AC6 warnings never block and field rule and tab rule`() {
        val h = h()
        h.type("nozzle", "1.2")
        assertEquals("Large nozzles lose fine detail", h.row("nozzle").warning)
        assertTrue(h.state().canSave)
        assertNull(h.state().sections.first { it.id == "bed" }.warning)
        h.type("height", "450")
        assertEquals("Very tall prints may wobble", h.state().sections.first { it.id == "bed" }.warning)
        assertTrue(h.state().canSave)
        h.type("nozzle", "0.4")
        assertNull(h.row("nozzle").warning)
    }

    @Test
    fun `AC7 leaving with invalid input asks Fix or Discard`() {
        val h = h().type("layer_height", "abc")
        h.act { cancel(it) }
        val prompt = assertNotNull(h.state().prompt)
        assertEquals(PromptKind.FixInvalid, prompt.kind)
        // Fix: stay, scroll to the invalid row.
        h.act { promptConfirmed(it) }
        assertNull(h.state().prompt)
        assertEquals("layer_height", h.state().scrollToRowId)
        assertFalse(h.state().closed)
        // Discard changes: close.
        h.act { cancel(it) }.act { promptDismissed(it) }
        assertTrue(h.state().closed)
    }

    @Test
    fun `AC7 leaving a section with invalid input asks Fix or Discard`() {
        val h = EditorHarness(schema = EditorHarness.pagesSchema)
        h.act { sectionOpened(it, "extruder") }.type("layer_height", "x")
        h.act { backToMenu(it) }
        assertEquals(PromptKind.FixInvalid, h.state().prompt?.kind)
        assertFalse(h.state().onMenu)
        h.act { sectionOpened(it, "bed") }
        assertEquals(listOf("extruder"), h.state().sections.map { it.id })
    }

    @Test
    fun `AC8 modified compares decoded values per field and custom and exempt fields never`() {
        val h = h()
        assertFalse(h.row("layer_height").fromLibrary)
        h.type("layer_height", "0.2") // same number as "0.20"
        assertFalse(h.row("layer_height").fromLibrary)
        assertFalse(h.state().dirty)
        assertEquals("0.20", h.raw("layer_height"))
        h.type("layer_height", "0.3")
        assertTrue(h.row("layer_height").fromLibrary)
        // Bed width modified, depth is not (same key).
        h.type("bed_w", "300")
        assertTrue(h.row("bed_w").fromLibrary)
        assertFalse(h.row("bed_d").fromLibrary)
        assertEquals("0x0,300x0,300x220,0x220", h.raw("printable_area"))
        // Colour hex differing only in case is no change.
        val c = h().act { modeChanged(it, simple = false) }
        c.act { colourPicked(it, "colour", "#F2754E") }
        assertFalse(c.row("colour").fromLibrary)
        assertFalse(c.state().dirty)
        assertEquals("#f2754e", c.raw("filament_colour"))
        c.act { colourPicked(it, "colour", "#00ff00") }
        assertTrue(c.row("colour").fromLibrary)
        assertEquals("#00FF00", c.raw("filament_colour"))
        // Name is exempt (no key).
        h.type("name", "Renamed")
        assertFalse(h.row("name").fromLibrary)
    }

    @Test
    fun `AC9 reset prompt names library and your value and confirm restores the library value`() {
        val h = h(InMemoryEditSession.library(overrides = mapOf("layer_height" to "0.5", "use_firmware_retraction" to "1")))
        h.act { resetFieldRequested(it, "layer_height") }
        val p = assertNotNull(h.state().prompt)
        assertEquals(PromptKind.ResetField, p.kind)
        assertEquals("Reset Layer height?", p.title)
        assertEquals("Default: 0.2 mm · Yours: 0.5 mm", p.message)
        h.act { promptDismissed(it) }
        assertEquals("0.5", h.raw("layer_height"))
        h.act { resetFieldRequested(it, "fw_retraction") }
        assertEquals("Default: Off · Yours: On", h.state().prompt?.message)
        h.act { promptConfirmed(it) }
        assertEquals("0", h.raw("use_firmware_retraction"))
        assertFalse(h.row("fw_retraction").fromLibrary)
        // Areas "none / N areas", G-code "N lines".
        h.act { areaAdded(it, "exclude") }.act { areaAdded(it, "exclude") }
        h.act { resetFieldRequested(it, "exclude") }
        assertEquals("Default: none · Yours: 2 areas", h.state().prompt?.message)
        h.act { promptDismissed(it) }
        h.act { modeChanged(it, simple = false) }
        val g = h(InMemoryEditSession.library(overrides = mapOf("machine_start_gcode" to "G28")))
        g.act { resetFieldRequested(it, "start_gcode") }
        assertEquals("Default: 2 lines · Yours: 1 line", g.state().prompt?.message)
        // Resetting re-evaluates conditions: brim width disappears again.
        val b = h(InMemoryEditSession.library(overrides = mapOf("brim_type" to "outer_only")))
        assertNotNull(b.rows().firstOrNull { it.id == "brim_width" })
        b.act { resetFieldRequested(it, "brim_type") }.act { promptConfirmed(it) }
        assertNull(b.rows().firstOrNull { it.id == "brim_width" })
    }

    @Test
    fun `AC10 section reset covers fields hidden by mode and asks first`() {
        val h = h().act { modeChanged(it, simple = false) }
        h.type("bed_x", "10") // Advanced field
        h.type("bed_w", "300")
        h.act { modeChanged(it, simple = true) }
        assertTrue(h.state().sections.first { it.id == "bed" }.canReset)
        assertFalse(h.state().sections.first { it.id == "motion" }.canReset)
        assertEquals(2, h.state().menu.first { it.id == "bed" }.libraryCount) // counts the field hidden by mode too
        h.act { resetSectionRequested(it, "motion") } // nothing modified: no prompt
        assertNull(h.state().prompt)
        h.act { resetSectionRequested(it, "bed") }
        val p = assertNotNull(h.state().prompt)
        assertEquals(PromptKind.ResetSection, p.kind)
        assertEquals("Reset 2 values in Bed?", p.title)
        val sheet = assertNotNull(p.sheet)
        assertEquals(p.title, sheet.title)
        assertEquals(listOf(SwitchAction.Discard, SwitchAction.Cancel), sheet.actions.map { it.action })
        assertEquals(listOf("Reset", "Cancel"), sheet.actions.map { it.label })
        assertEquals(listOf(true, false), sheet.actions.map { it.destructive })
        assertEquals(listOf("Bed"), sheet.groups.map { it.title })
        assertEquals(2, sheet.groups.single().rows.size)
        assertTrue(sheet.groups.single().rows.all { " → " in it.value }, sheet.groups.single().rows.toString())
        h.act { promptDismissed(it) } // Cancel keeps the values
        assertNull(h.state().prompt)
        assertTrue(h.state().sections.first { it.id == "bed" }.canReset)
        h.act { resetSectionRequested(it, "bed") }
        h.act { promptConfirmed(it) }
        assertEquals("0x0,220x0,220x220,0x220", h.raw("printable_area"))
        assertFalse(h.state().canResetAll)
        // Whole profile.
        h.type("layer_height", "0.3")
        assertTrue(h.state().canResetAll)
        h.act { resetAllRequested(it) }
        assertEquals(PromptKind.ResetAll, h.state().prompt?.kind)
        // The whole-profile reset shows the same changes sheet as section resets.
        val allSheet = assertNotNull(h.state().prompt?.sheet)
        assertEquals(listOf("Reset", "Cancel"), allSheet.actions.map { it.label })
        assertTrue(allSheet.groups.isNotEmpty())
        h.act { promptConfirmed(it) }
        assertEquals("0.20", h.raw("layer_height"))
    }

    @Test
    fun `AC11 custom profiles have no modified markers and no reset`() {
        val h = h(InMemoryEditSession.custom())
        h.type("layer_height", "0.5")
        assertFalse(h.row("layer_height").fromLibrary)
        assertFalse(h.state().canResetAll)
        assertFalse(h.state().sections.any { it.canReset })
        h.act { resetFieldRequested(it, "layer_height") }.act { resetSectionRequested(it, "extruder") }.act { resetAllRequested(it) }
        assertNull(h.state().prompt)
        assertEquals("0.5", h.raw("layer_height"))
        assertTrue(h.state().dirty)
    }

    @Test
    fun `AC12 dirty and canSave follow decoded values and changes hold only differing keys`() {
        val h = h(InMemoryEditSession.library(overrides = mapOf("layer_height" to "0.25")))
        assertFalse(h.state().dirty)
        assertFalse(h.state().canSave)
        h.type("layer_height", "0.25")
        assertFalse(h.state().dirty)
        h.type("layer_height", "0.3")
        assertTrue(h.state().dirty)
        assertTrue(h.state().canSave)
        h.type("nozzle", "0.6")
        assertEquals(mapOf("layer_height" to "0.3", "nozzle_diameter" to "0.6"), h.ctx.changes(h.m))
        // Back to the saved value: not dirty any more.
        h.type("layer_height", "0.25").type("nozzle", "0.4")
        assertFalse(h.state().dirty)
        // Reset to library is a change relative to the saved override.
        h.act { resetFieldRequested(it, "layer_height") }.act { promptConfirmed(it) }
        assertEquals(setOf("layer_height"), h.ctx.changes(h.m).keys)
        assertTrue(h.state().canSave)
        // Renaming alone is dirty.
        val n = h().type("name", "Other")
        assertTrue(n.state().dirty)
        assertTrue(n.state().canSave)
        assertEquals("Enter a name", n.type("name", " ").row("name").error)
        assertFalse(n.state().canSave)
    }

    @Test
    fun `AC13 cancel closes at once when clean and asks to discard when dirty`() {
        val clean = h().act { cancel(it) }
        assertTrue(clean.state().closed)
        assertNull(clean.state().prompt)
        val dirty = h().type("layer_height", "0.3").act { cancel(it) }
        assertEquals(PromptKind.Discard, dirty.state().prompt?.kind)
        assertFalse(dirty.state().closed)
        dirty.act { promptDismissed(it) }
        assertNull(dirty.state().prompt)
        assertEquals("0.3", dirty.raw("layer_height"))
        dirty.act { cancel(it) }.act { promptConfirmed(it) }
        assertTrue(dirty.state().closed)
    }

    @Test
    fun `AC14 pick with an unknown library value shows the raw value read-only and library value still resets it`() {
        val h = h(InMemoryEditSession.library(overrides = mapOf("gcode_flavor" to "weird_firmware")))
        val row = h.row("flavor")
        assertEquals("weird_firmware", row.value)
        assertTrue(row.readOnly)
        assertTrue(row.fromLibrary)
        h.act { pickerOpened(it, "flavor") }
        assertNull(h.state().picker)
        h.act { resetFieldRequested(it, "flavor") }.act { promptConfirmed(it) }
        assertEquals("marlin2", h.raw("gcode_flavor"))
        assertFalse(h.row("flavor").readOnly)
        // A wrong enum is never offered.
        h.act { pickerOpened(it, "flavor") }
        assertEquals("marlin2", h.state().picker?.selectedId)
        assertEquals("marlin2", h.state().picker?.libraryId)
        h.act { optionPicked(it, "bogus") }
        assertEquals("marlin2", h.raw("gcode_flavor"))
    }

    @Test
    fun `AC21 editor works with a schema subset and a base that is not a library profile`() {
        val subset = CompiledSchema(DemoSchema.schema.subset { it.id in setOf("layer_height", "line_width", "infill") })
        val project = mapOf("layer_height" to "0.28", "line_width" to "0.5", "sparse_infill_density" to "10%", "nozzle_diameter" to "0.4")
        val session = InMemoryEditSession.library(base = project, overrides = emptyMap())
        val h = EditorHarness(session = session, schema = subset)
        assertEquals(listOf("extruder"), h.state().sections.map { it.id })
        assertEquals(listOf("line_width", "layer_height", "infill"), h.rows().map { it.id })
        assertFalse(h.state().showModeToggle)
        h.type("layer_height", "0.16")
        assertTrue(h.row("layer_height").fromLibrary)
        h.act { resetFieldRequested(it, "layer_height") }
        assertEquals("Default: 0.28 mm · Yours: 0.16 mm", h.state().prompt?.message)
        h.act { promptConfirmed(it) }
        assertEquals("0.28", h.raw("layer_height"))
        assertFalse(h.state().dirty)
    }
}
