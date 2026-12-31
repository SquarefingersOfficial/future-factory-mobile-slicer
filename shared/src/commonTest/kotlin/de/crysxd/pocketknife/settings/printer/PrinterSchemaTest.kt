package de.crysxd.pocketknife.settings.printer

import de.crysxd.pocketknife.settings.plain
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.settings.demo.InMemoryEditSession
import de.crysxd.pocketknife.settings.editor.EditMode
import de.crysxd.pocketknife.settings.editor.EditNavigation
import de.crysxd.pocketknife.settings.schema.View
import de.crysxd.pocketknife.settings.editor.EditorHarness
import de.crysxd.pocketknife.settings.editor.PromptKind
import de.crysxd.pocketknife.settings.editor.RowKind
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.ProfileFacts
import de.crysxd.pocketknife.settings.schema.ProfileSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Values as the Orca library flattens a Marlin printer (arrays comma joined, machine limits [normal, silent]). */
internal val printerBase: Map<String, String> = mapOf(
    "printable_area" to "0x0,220x0,220x220,0x220",
    "bed_exclude_area" to "0x0",
    "printable_height" to "250",
    "nozzle_diameter" to "0.4",
    "gcode_flavor" to "marlin2",
    "z_offset" to "0",
    "retraction_length" to "0.8",
    "retraction_speed" to "30",
    "deretraction_speed" to "0",
    "z_hop" to "0.4",
    "retract_when_changing_layer" to "1",
    "retract_restart_extra" to "0",
    "retraction_minimum_travel" to "1",
    "wipe" to "0",
    "wipe_distance" to "1",
    "retract_before_wipe" to "100%",
    "z_hop_types" to "Slope Lift",
    "retract_lift_enforce" to "All Surfaces",
    "retract_lift_above" to "0",
    "retract_lift_below" to "0",
    "travel_slope" to "3",
    "min_layer_height" to "0.07",
    "max_layer_height" to "0.32",
    "machine_max_speed_x" to "500,200",
    "machine_max_speed_y" to "500,200",
    "machine_max_speed_z" to "12,12",
    "machine_max_speed_e" to "120,120",
    "machine_max_acceleration_x" to "5000,5000",
    "machine_max_acceleration_y" to "5000,5000",
    "machine_max_acceleration_z" to "500,200",
    "machine_max_acceleration_e" to "5000,5000",
    "machine_max_acceleration_extruding" to "5000,5000",
    "machine_max_acceleration_retracting" to "5000,5000",
    "machine_max_acceleration_travel" to "5000,5000",
    "machine_max_jerk_x" to "8,8",
    "machine_max_jerk_y" to "8,8",
    "machine_max_jerk_z" to "0.4,0.4",
    "machine_max_jerk_e" to "2.5,2.5",
    "machine_max_junction_deviation" to "0,0",
    "emit_machine_limits_to_gcode" to "1",
    "machine_start_gcode" to "G28\nM104 S[nozzle_temperature_initial_layer]",
    "machine_end_gcode" to "M104 S0",
    "before_layer_change_gcode" to "",
    "layer_change_gcode" to ";LAYER:[layer_num]",
    "machine_pause_gcode" to "M601",
    "change_filament_gcode" to "M600",
    "curr_bed_type" to "Textured PEI Plate",
)

private fun session(
    custom: Boolean = false,
    overrides: Map<String, String> = emptyMap(),
    base: Map<String, String> = printerBase,
) = InMemoryEditSession(
    title = "Printer",
    caption = "Library printer",
    name = "My printer",
    base = if (custom) null else base,
    current = base + overrides,
    facts = ProfileFacts(
        source = if (custom) ProfileSource.Custom else ProfileSource.Library,
        nozzleDiameter = 0.4,
        activePlate = "Textured PEI Plate",
        extra = emptyMap(),
    ),
)

private fun harness(
    custom: Boolean = false,
    overrides: Map<String, String> = emptyMap(),
    base: Map<String, String> = printerBase,
) = EditorHarness(
    session = session(custom = custom, overrides = overrides, base = base),
    schema = PrinterSchema.compiled(),
    separator = '.',
)

class PrinterSchemaTest {
    @Test
    fun `schema is clean and every key and codec matches the engine option set`() {
        assertEquals(emptyList(), CompiledSchema.problems(PrinterSchema.build()))
        assertEquals(listOf("basic", "extruder", "motion", "gcode", "notes"), PrinterSchema.default.tabs.map { it.id })
    }

    @Test
    fun `an Advanced-only section opens in Simple without switching and carries the explanation`() {
        val h = harness()
        h.act { sectionOpened(it, "motion") }
        val s = h.state()
        assertEquals(EditMode.Simple, s.mode, "no switch to Advanced any more")
        assertEquals("motion", s.openSectionId)
        val section = s.sections.single()
        assertTrue(section.groups.isEmpty())
        assertEquals("All Motion settings are advanced. Switch to Advanced to see them.", section.advancedOnlyNote)
        assertEquals("Motion", section.title)
        // The menu still lists it, marked as advanced only.
        assertTrue(s.menu.first { it.id == "motion" }.summary.endsWith("advanced only"))
        // Advanced shows the rows and no note.
        h.act { modeChanged(it, simple = false) }
        assertNull(h.state().sections.single().advancedOnlyNote)
        assertTrue(h.state().sections.single().rows.isNotEmpty())
        // Back in Simple a section with Simple rows never has the note.
        h.act { modeChanged(it, simple = true) }.act { sectionOpened(it, "basic") }
        assertNull(h.state().sections.single().advancedOnlyNote)
    }

    @Test
    fun `item 9 the Notes page has no toolbar and is not mode dependent`() {
        val h = harness()
        assertTrue(h.state().showToolbar, "menu page and ordinary sections keep the toolbar")
        h.act { sectionOpened(it, "basic") }
        assertTrue(h.state().showToolbar)
        h.act { sectionOpened(it, "notes") }
        val s = h.state()
        assertFalse(s.showToolbar)
        assertEquals(EditMode.Simple, s.mode)
        assertNull(s.sections.single().advancedOnlyNote)
        assertEquals(listOf("printer_notes"), s.sections.single().rows.map { it.id })
        assertFalse(s.menu.first { it.id == "notes" }.summary.contains("advanced only"))
        h.act { sectionOpened(it, "extruder") }
        assertTrue(h.state().showToolbar)
    }

    @Test
    fun `AC12 Simple shows the Simple rows and Advanced adds the rest`() {
        val h = harness()
        val simple = h.allSections().associate { it.id to it.rows.map { r -> r.id } }
        assertEquals(listOf("name", "bed_w", "bed_d", "height", "flavor", "z_offset"), simple.getValue("basic"), "AC10: no nozzle and no plate for a library printer")
        assertEquals(listOf("retract_len", "retract_speed", "deretract_speed", "z_hop", "retract_layer"), simple.getValue("extruder"))
        assertNull(simple["motion"], "the Motion tab is Advanced only")
        assertEquals(listOf("gcode_start", "gcode_end"), simple.getValue("gcode"))
        assertEquals(listOf("printer_notes"), simple.getValue("notes"), "Notes is a plain page, Simple too (item 9)")
        assertTrue(h.state().showModeToggle)

        h.act { modeChanged(it, simple = false) }
        val advanced = h.allSections().associate { it.id to it.rows.map { r -> r.id } }
        val basic = advanced.getValue("basic")
        assertEquals(
            listOf("name", "bed_w", "bed_d", "bed_x", "bed_y", "height", "flavor", "z_offset", "exclude"),
            basic.take(9),
            "curated rows keep their order, generated rows follow",
        )
        assertTrue("disable_m73" in basic && "use_relative_e_distances" in basic && "fan_kickstart" in basic)
        assertTrue(advanced.getValue("motion").size > 17, "curated limits plus Orca's resonance and input shaping rows")
        assertEquals(listOf("gcode_start", "gcode_end", "gcode_before_layer", "gcode_layer", "gcode_pause", "gcode_change_filament"), advanced.getValue("gcode").take(6))
        assertTrue("file_start_gcode" in advanced.getValue("gcode") && "printer_notes" in advanced.getValue("notes"))
        assertEquals(EditMode.Advanced, h.state().mode)
    }

    @Test
    fun `printers use Pages navigation and the menu shows one summary line per section`() {
        val h = harness(overrides = mapOf("retraction_length" to "0.5", "retraction_speed" to "35", "z_hop" to "0.4"))
        val state = h.state()
        assertTrue(state.onMenu)
        assertEquals(EditNavigation.Pages, state.navigation)
        val menu = state.menu.associateBy { it.id }
        assertEquals(listOf("basic", "extruder", "motion", "gcode", "notes"), state.menu.map { it.id })
        assertEquals("220 × 220 × 250 mm · Marlin 2", menu.getValue("basic").summary.plain())
        assertEquals("Retract 0.5 mm at 35 mm/s · Z-hop 0.4 mm", menu.getValue("extruder").summary.plain())
        assertEquals("500 mm/s · 5000 mm/s² · advanced only", menu.getValue("motion").summary.plain())
        assertEquals("Start 2 lines · End 1 line", menu.getValue("gcode").summary.plain())
        assertNull(menu.getValue("extruder").changedBadge, "saved library differences are not unsaved changes")
        assertEquals(2, menu.getValue("extruder").libraryCount)
        assertEquals(Strings.EDIT_RESET_ALL_PRINTER, state.labels.resetAll)
        h.act { modeChanged(it, simple = false) }
        assertEquals("500 mm/s · 5000 mm/s²", h.state().menu.first { it.id == "motion" }.summary.plain())
        assertEquals("Empty", h.state().menu.first { it.id == "notes" }.summary.plain())
        // Locale decimals and a custom bed / Z-hop off.
        val comma = EditorHarness(
            session = session(overrides = mapOf("retraction_length" to "0.55", "z_hop" to "0", "printable_area" to "0x0,100x0,150x50,100x100,0x100")),
            schema = PrinterSchema.compiled(),
            separator = ',',
        )
        assertEquals("Retract 0,55 mm at 30 mm/s · Z-hop off", comma.state().menu.first { it.id == "extruder" }.summary.plain())
        assertEquals("Custom bed shape × 250 mm · Marlin 2", comma.state().menu.first { it.id == "basic" }.summary.plain())
    }

    // gcode-thumbnails.md AC6: "G-code thumbnails" is an Advanced text row where Orca shows it; thumbnails_format stays hidden
    @Test
    fun `G-code thumbnails is an advanced text row`() {
        val fields = PrinterSchema.default.fields
        val row = fields.single { it.key == "thumbnails" }
        assertTrue(row is de.crysxd.pocketknife.settings.schema.Field.Text, "text row")
        assertEquals("G-code thumbnails", row.label)
        assertEquals(de.crysxd.pocketknife.settings.schema.View.Advanced, row.view)
        assertEquals("48x48/PNG,300x300/PNG", PrinterGenerated.rows.single { it.key == "thumbnails" }.default)
        assertFalse(fields.any { it.key == "thumbnails_format" })
    }

    @Test
    fun `generated rows cover Orca printer pages with a type and codec per key and curated rows win`() {
        val fields = PrinterSchema.default.fields
        val keys = fields.mapNotNull { it.key }
        for (row in PrinterGenerated.rows) {
            assertTrue(row.key in de.crysxd.pocketknife.settings.schema.OrcaKeys.types, row.key)
            assertTrue(fields.any { it.key == row.key }, "${row.key} is a row (generated or curated)")
        }
        // A key is edited by one row only (Point options have an X and a Y row).
        val single = keys.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
        assertEquals(setOf("printable_area", "bed_mesh_min", "bed_mesh_max", "bed_mesh_probe_distance"), single)
        for (excluded in listOf("print_host", "extruder_offset", "single_extruder_multi_material", "bed_exclude_volumes", "printer_agent")) {
            assertFalse(excluded in keys, excluded)
        }
        // Orca's own developer-mode options are not offered.
        assertFalse("printer_structure" in keys || "nozzle_hrc" in keys)
        assertTrue(PrinterGenerated.rows.none { "\u2014" in it.label } && PrinterGenerated.help.values.none { "\u2014" in it.text })
        assertTrue(fields.all { it.help != null || it.key == null || it.key !in PrinterGenerated.help })
        val m73 = fields.first { it.id == "disable_m73" }
        assertEquals("Disable set remaining print time", m73.label)
        assertEquals(View.Advanced, m73.view)
        assertTrue(m73.help!!.text.startsWith("Disable generating of the M73"))
    }

    @Test
    fun `generated rows read and write like curated ones`() {
        val h = harness(overrides = mapOf("disable_m73" to "0", "input_shaping_emit" to "0", "bed_mesh_min" to "-99999,-99999")).act { modeChanged(it, simple = false) }
        assertEquals("0", h.raw("disable_m73"))
        h.act { toggled(it, "disable_m73", true) }
        assertEquals("1", h.raw("disable_m73"))
        assertTrue(h.row("disable_m73").fromLibrary)
        assertFalse(h.rows().any { it.id == "input_shaping_freq_x" }, "shown only while input shaping is emitted (off hides)")
        h.act { toggled(it, "input_shaping_emit", true) }
        assertTrue(h.row("input_shaping_freq_x").enabled)
        h.type("bed_mesh_min_x", "10")
        assertEquals("10,-99999", h.raw("bed_mesh_min"))
        h.act { gcodeEditRequested(it, "printer_notes") }.act { gcodeChanged(it, "line 1\nline 2") }.act { gcodeSaved(it) }
        assertEquals("line 1\\nline 2", h.raw("printer_notes"), "notes are stored escaped like every Orca string")
        assertEquals("2 lines", h.state().menu.first { it.id == "notes" }.summary.plain())
    }

    @Test
    fun `G-code newlines show as real newlines and the engine config carries Orca's escaped form`() {
        val h = harness(overrides = mapOf("machine_start_gcode" to "G28\\nM17")).act { modeChanged(it, simple = false) }
        // Stored escaped (what Orca's deserialize unescapes), shown with a real newline.
        h.act { gcodeEditRequested(it, "gcode_start") }
        assertEquals("G28\nM17", h.state().gcode!!.initialText)
        h.act { gcodeChanged(it, "G28\n{layer_nm}\nM17") }.act { gcodeSaved(it) }
        val stored = h.raw("machine_start_gcode")!!
        assertEquals("G28\\n{layer_nm}\\nM17", stored)
        // The engine reads the config file value with ConfigOptionString::deserialize = unescape: real newlines again.
        assertEquals("G28\n{layer_nm}\nM17", de.crysxd.pocketknife.profiles.library.ValueSerializer.unescapeString(stored))
        assertFalse('\n' in stored, "one line in the config file")
        // A backslash and an n typed by the user stay literal text (Orca would see `\n` in the template).
        h.act { gcodeEditRequested(it, "gcode_start") }.act { gcodeChanged(it, "A\\nB") }.act { gcodeSaved(it) }
        assertEquals("A\\\\nB", h.raw("machine_start_gcode"))
        assertEquals("A\\nB", de.crysxd.pocketknife.profiles.library.ValueSerializer.unescapeString(h.raw("machine_start_gcode")!!))
    }

    @Test
    fun `AC13 library printers show modified and reset prompts the G-code prompt names the library G-code`() {
        val h = harness(overrides = mapOf("retraction_length" to "1.2", "machine_end_gcode" to "M104 S0\nM84"))
        assertTrue(h.row("retract_len").fromLibrary)
        assertFalse(h.row("retract_speed").fromLibrary)
        h.act { resetFieldRequested(it, "retract_len") }
        assertEquals(PromptKind.ResetField, h.state().prompt?.kind)
        assertEquals("Reset Retraction length?", h.state().prompt?.title)
        h.act { promptDismissed(it) }
        h.act { resetFieldRequested(it, "gcode_end") }
        assertEquals(Strings.editResetGcodeTitle("Machine end G-code"), h.state().prompt?.title)
        assertEquals("Default: 1 line · Yours: 2 lines", h.state().prompt?.message)
        h.act { promptConfirmed(it) }
        assertEquals("M104 S0", h.raw("machine_end_gcode"))
        h.act { resetSectionRequested(it, "extruder") }
        assertEquals(PromptKind.ResetSection, h.state().prompt?.kind)
        h.act { promptConfirmed(it) }
        assertEquals("0.8", h.raw("retraction_length"))
        assertTrue(h.state().canResetAll.not())
    }

    @Test
    fun `AC10 the editor has no nozzle or plate for a library printer a custom printer keeps Nozzle diameter name is never modified`() {
        val library = harness()
        assertNull(library.rows().firstOrNull { it.id == "nozzle" }, "the nozzle lives on the Printer tab's card")
        assertNull(library.rows().firstOrNull { it.id == "plate" }, "the plate lives on the Printer tab's card")

        val custom = harness(custom = true)
        assertFalse(custom.row("nozzle").readOnly)
        assertEquals("Nozzle diameter", custom.row("nozzle").label)
        assertNull(custom.row("nozzle").hint)
        assertNull(custom.rows().firstOrNull { it.id == "plate" }, "custom printers have no plate row")
        assertEquals(listOf("name", "bed_w", "bed_d", "height", "nozzle", "flavor", "z_offset"), custom.allSections().first { it.id == "basic" }.rows.map { it.id })
        custom.type("nozzle", "0.6")
        assertEquals("0.6", custom.raw("nozzle_diameter"))
        assertTrue(custom.state().canSave)
        assertFalse(custom.row("name").fromLibrary)
    }

    @Test
    fun `AC15 minimums block Save`() {
        for ((id, text) in listOf("bed_w" to "0", "height" to "0.5", "retract_len" to "-1", "speed_x" to "-5")) {
            val h = harness().act { modeChanged(it, simple = false) }
            h.type(id, text)
            assertNotNull(h.row(id).error, "$id $text")
            assertFalse(h.state().canSave, "$id $text")
        }
        val custom = harness(custom = true).act { modeChanged(it, simple = false) }
        custom.type("nozzle", "0")
        assertNotNull(custom.row("nozzle").error)
        assertFalse(custom.state().canSave)
        custom.type("nozzle", "0.25")
        assertNull(custom.row("nozzle").error)
        assertTrue(custom.state().canSave)
    }

    @Test
    fun `AC16 warnings never block Save`() {
        // Bed size 0 straight from the profile data (a degenerate area is not a rectangle: read only "Custom shape").
        assertNull(harness().allSections().first { it.id == "basic" }.warning)
        val zero = harness(base = printerBase + ("printable_area" to "0x0,0x0,0x0,0x0"))
        assertEquals(Strings.PrinterEditor.WARN_BED_ZERO, zero.allSections().first { it.id == "basic" }.warning)
        assertTrue(zero.row("bed_w").readOnly)

        val h = harness().act { modeChanged(it, simple = false) }
        // Layer height range vs nozzle (0.4).
        h.type("layer_min", "0.35")
        assertEquals(Strings.PrinterEditor.WARN_LAYER_MIN, h.row("layer_min").warning)
        h.type("layer_min", "0.07")
        h.type("layer_max", "0.5")
        assertEquals(Strings.PrinterEditor.WARN_LAYER_MAX, h.row("layer_max").warning)
        h.type("layer_max", "0.05")
        assertEquals(Strings.PrinterEditor.WARN_LAYER_ORDER, h.row("layer_min").warning)
        h.type("layer_max", "0.3")
        assertNull(h.row("layer_min").warning)
        assertNull(h.row("layer_max").warning)
        // Empty start G-code.
        val empty = harness(overrides = mapOf("machine_start_gcode" to ""))
        assertEquals(Strings.PrinterEditor.WARN_START_EMPTY, empty.row("gcode_start").warning)
        assertNull(harness().row("gcode_start").warning)
        // Excluded areas outside the bed / overlapping.
        val outside = harness(overrides = mapOf("bed_exclude_area" to "200x200,260x200,260x240,200x240")).act { modeChanged(it, simple = false) }
        assertEquals(Strings.PrinterEditor.WARN_EXCLUDED_OUTSIDE, outside.row("exclude").warning)
        val overlap = harness(overrides = mapOf("bed_exclude_area" to "0x0,50x0,50x50,0x50,40x40,90x40,90x90,40x90")).act { modeChanged(it, simple = false) }
        assertEquals(Strings.PrinterEditor.WARN_EXCLUDED_OVERLAP, overlap.row("exclude").warning)
        val fine = harness(overrides = mapOf("bed_exclude_area" to "0x0,50x0,50x50,0x50,60x60,90x60,90x90,60x90")).act { modeChanged(it, simple = false) }
        assertNull(fine.row("exclude").warning)
        // Warnings never block Save: a changed value with a warning can still be saved.
        h.type("layer_min", "0.35")
        assertNotNull(h.row("layer_min").warning)
        assertTrue(h.state().canSave)
    }

    @Test
    fun `AC17 pickers offer the listed options and an unlisted flavor stays read only with its raw name`() {
        val h = harness().act { modeChanged(it, simple = false) }
        assertEquals(listOf("marlin2", "marlin", "klipper", "reprapfirmware"), h.row("flavor").options.map { it.id })
        assertEquals(listOf("Marlin 2", "Marlin (legacy)", "Klipper", "RepRapFirmware"), h.row("flavor").options.map { it.label })
        assertEquals(listOf("Auto Lift", "Normal Lift", "Slope Lift", "Spiral Lift"), h.row("z_hop_type").options.map { it.id })
        assertEquals(4, h.row("z_hop_surfaces").options.size)
        val raw = harness(base = printerBase + ("gcode_flavor" to "repetier"))
        assertTrue(raw.row("flavor").readOnly)
        assertEquals("repetier", raw.row("flavor").value)
        // z-hop pickers wait for a z-hop height.
        h.type("z_hop", "0")
        assertFalse(h.row("z_hop_type").enabled)
        assertFalse(h.row("travel_slope").enabled)
    }

    @Test
    fun `non rectangular beds show Custom shape read only and the origin rows too`() {
        val h = harness(base = printerBase + ("printable_area" to "0x0,100x0,150x50,100x100,0x100")).act { modeChanged(it, simple = false) }
        for (id in listOf("bed_w", "bed_d", "bed_x", "bed_y")) {
            assertTrue(h.row(id).readOnly, id)
            assertEquals(Strings.EDIT_CUSTOM_SHAPE, h.row(id).value, id)
        }
        assertEquals(Strings.EDIT_CUSTOM_SHAPE, h.row("bed_w").value)
    }

    @Test
    fun `AC23 G-code fields carry their own chips and the info groups`() {
        val h = harness().act { modeChanged(it, simple = false) }
        fun chips(rowId: String): List<String> {
            h.act { gcodeEditRequested(it, rowId) }
            val chips = h.state().gcode!!.chips.map { it.insert }
            h.act { cancel(it) }
            return chips
        }
        val start = chips("gcode_start")
        assertTrue("[nozzle_temperature_initial_layer]" in start && "[bed_temperature_initial_layer_single]" in start)
        assertTrue("{print_bed_max[0]}" in start && "{first_layer_print_min[1]}" in start && "{first_layer_print_max[0]}" in start)
        assertEquals(listOf("[layer_num]", "[layer_z]", "[max_layer_z]", "[total_layer_count]"), chips("gcode_layer"))
        assertEquals(chips("gcode_layer"), chips("gcode_before_layer"))
        val end = chips("gcode_end")
        assertTrue("[max_layer_z]" in end && "[nozzle_temperature_initial_layer]" in end)
        h.act { gcodeEditRequested(it, "gcode_start") }.act { gcodeInfoToggled(it) }
        val groups = h.state().gcode!!.infoGroups.map { it.title }
        assertEquals(
            listOf(
                Strings.GCODE_INFO_TEMPERATURES,
                Strings.GCODE_INFO_LAYERS,
                Strings.GCODE_INFO_POSITIONS,
                Strings.GCODE_INFO_FILAMENT,
                Strings.GCODE_INFO_CONDITIONALS,
            ),
            groups,
        )
        assertTrue(h.state().gcode!!.infoGroups.last().items.any { it.insert.startsWith("{if ") })
        assertEquals(RowKind.Gcode, h.row("gcode_start").kind)
    }
}
