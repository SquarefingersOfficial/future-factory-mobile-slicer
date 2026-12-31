package de.crysxd.pocketknife.settings.print

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.settings.plain
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.library.realLibrary
import de.crysxd.pocketknife.settings.demo.InMemoryEditSession
import de.crysxd.pocketknife.settings.editor.EditNavigation
import de.crysxd.pocketknife.settings.editor.EditorHarness
import de.crysxd.pocketknife.settings.editor.RowKind
import de.crysxd.pocketknife.settings.editor.assertKeystrokeUnderBudget
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.Field
import de.crysxd.pocketknife.settings.schema.Kind
import de.crysxd.pocketknife.settings.schema.Navigation
import de.crysxd.pocketknife.settings.schema.OrcaKeys
import de.crysxd.pocketknife.settings.schema.OrcaType
import de.crysxd.pocketknife.settings.schema.ProfileFacts
import de.crysxd.pocketknife.settings.schema.ProfileSource
import de.crysxd.pocketknife.settings.schema.VectorItem
import de.crysxd.pocketknife.settings.schema.View
import de.crysxd.pocketknife.settings.schema.chain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun process(vendor: String, name: String): Map<String, String> =
    realLibrary().resolve(LibraryRef(LibraryKind.Process, vendor, name)).getOrThrow()

/** Orca's own flattened `0.20mm Standard @BBL P2S`: variant vectors are padded to 3 items. */
private val bbl: Map<String, String> by lazy { process("BBL", "0.20mm Standard @BBL P2S") }

private fun session(
    base: Map<String, String> = bbl,
    overrides: Map<String, String> = emptyMap(),
    source: ProfileSource = ProfileSource.Library,
    nozzle: Double? = 0.4,
) = InMemoryEditSession(
    title = "0.20mm Standard",
    caption = if (source == ProfileSource.Library) "Library profile" else "Custom profile",
    name = "0.20mm Standard",
    base = if (source == ProfileSource.Library) base else null,
    current = base + overrides,
    facts = ProfileFacts(source = source, nozzleDiameter = nozzle, activePlate = null, extra = emptyMap()),
    failure = null,
)

private fun harness(
    overrides: Map<String, String> = emptyMap(),
    source: ProfileSource = ProfileSource.Library,
    nozzle: Double? = 0.4,
    advanced: Boolean = true,
): EditorHarness =
    EditorHarness(session = session(overrides = overrides, source = source, nozzle = nozzle), schema = PrintSchema.compiled)
        .also { if (advanced) it.act { modeChanged(it, simple = false) } }

private val schema get() = PrintSchema.compiled
private val sectionIds = listOf("quality", "strength", "speed", "support", "others")

/** The five Orca pages plus the hand written Multi-color page (multi-color spec AC46). */
private val allSectionIds = sectionIds + "multicolor"

private fun Field.isSimpleKeyed() = key != null && view == View.Simple

class PrintSchemaTest {
    // ---- schema integrity (settings-editor AC18 / AC20) ----

    @Test
    fun `AC18 the print schema is clean and has five sections in Orca page order`() {
        assertEquals(emptyList(), CompiledSchema.problems(PrintSchema.build()))
        assertEquals(Kind.Print, schema.schema.kind)
        assertEquals(Navigation.Pages, schema.schema.navigation)
        assertTrue(schema.schema.jumpMenu)
        assertEquals(allSectionIds, schema.tabs.map { it.id })
        assertEquals(listOf("Quality", "Strength", "Speed", "Support", "Others", "Multi-color"), schema.tabs.map { it.title })
        assertTrue(schema.tabs.all { it.icon != null && it.summary != null })
        for (f in schema.fields) {
            assertTrue(f.label.isNotBlank(), f.id)
            f.key?.let { assertTrue(it in OrcaKeys.types, "key $it is not an engine option") }
        }
        assertEquals(schema.fields.size, schema.fields.map { it.id }.toSet().size)
    }

    @Test
    fun `AC20 every codec matches the Orca type and vectors use the fill codec`() {
        // CompiledSchema.problems already checks codec against OrcaType; here the variant rule.
        var vectors = 0
        for (f in schema.fields) {
            val type = OrcaKeys.types[f.key ?: continue] ?: continue
            val vector = type == OrcaType.Floats || type == OrcaType.Bools || type == OrcaType.FloatsOrPercents
            val item = f.codec!!.chain().filterIsInstance<VectorItem>().singleOrNull()
            if (vector) {
                vectors++
                assertNotNull(item, f.id)
                assertTrue(item.fill && item.index == 0, "${f.id} must read item 0 and write every item")
            } else {
                assertNull(item, f.id)
            }
        }
        // Speed page: 28 floats + 13 floatsOrPercents + 2 bools, plus the Quality `floats` (print flow ratio).
        assertEquals(44, vectors)
    }

    @Test
    fun `AC20 curated keys exist and hidden keys are not in the schema`() {
        val inSchema = schema.fieldsByKey.keys
        val pageKeys = PrintGenerated.pageKeys.values.flatten().toSet()
        for (key in PrintGenerated.curatedKeys) {
            assertTrue(key in OrcaKeys.types, "curated key $key is not an engine option")
            assertTrue(key in pageKeys, "curated key $key is not on a print page")
        }
        for ((key, reason) in PrintGenerated.hidden) {
            assertTrue(key in pageKeys, key)
            assertTrue(reason.isNotBlank(), "hidden $key has no reason")
            assertFalse(key in inSchema, "hidden key $key is in the schema")
        }
        // The Orca develop option.
        val expected = setOf(
            "post_process", "slicing_pipeline_plugin", "print_plugin_config_overrides", "gcode_add_line_number", "filename_format",
            "support_filament", "support_interface_filament", "support_interface_not_for_body",
            "small_area_infill_flow_compensation_model",
        )
        assertEquals(expected, PrintGenerated.hidden.keys)
        assertEquals(9, PrintGenerated.hidden.size)
        for (key in PrintCuration.dependencyKeys) assertTrue(key in inSchema, "dependency key $key is not a row of the schema")
    }

    @Test
    fun `every shown option of the five pages is in the schema and Multimaterial is not`() {
        for ((tab, keys) in PrintGenerated.pageKeys) {
            val expected = keys.filter { it !in PrintGenerated.hidden }
            val actual = schema.tabsById.getValue(tab).fields.mapNotNull { it.key }
            assertEquals(expected, actual, "section $tab")
        }
        assertEquals(sectionIds, PrintGenerated.pageKeys.keys.toList())
        assertEquals(329, PrintGenerated.pageKeys.values.sumOf { it.size })
        assertEquals(49, PrintGenerated.multimaterialKeys.size)
        // Only the hand written Multi-color page offers keys of Orca's Multimaterial page (prime tower and flush options).
        val offered = schema.tabsById.getValue("multicolor").fields.mapNotNull { it.key }
        assertEquals(12, offered.size)
        for (key in offered) assertTrue(key in PrintGenerated.multimaterialKeys, "$key is a Multimaterial key")
        for (key in PrintGenerated.multimaterialKeys.filter { it !in offered }) assertFalse(key in schema.fieldsByKey, "Multimaterial key $key is in the schema")
    }

    @Test
    fun `simple and total counts per section are the generated numbers`() {
        // Orca-Simple by page is Quality 7, Strength 16, Speed 0, Support 10, Others 14. Support loses the 3 hidden "Filament for
        // Supports" rows (all Simple in Orca) and Speed gains the three curated entries.
        val simple = schema.tabs.associate { t -> t.id to t.fields.count { it.isSimpleKeyed() } }
        assertEquals(mapOf("quality" to 7, "strength" to 16, "speed" to 3, "support" to 7, "others" to 14, "multicolor" to 6), simple)
        val keyed = schema.tabs.associate { t -> t.id to t.fields.count { it.key != null } }
        assertEquals(mapOf("quality" to 108, "strength" to 66, "speed" to 50, "support" to 46, "others" to 50, "multicolor" to 12), keyed)
        assertEquals(332, schema.fields.count { it.key != null })
        for (key in listOf("slow_down_layers", "enable_overhang_speed", "slowdown_for_curled_perimeters")) {
            assertEquals(View.Simple, schema.fieldsByKey.getValue(key).single().view, key)
        }
        assertEquals(View.Advanced, schema.fieldsByKey.getValue("initial_layer_speed").single().view)
        // No section is empty in Simple (settings-editor AC1 / print AC11).
        val h = harness(advanced = false)
        assertEquals(allSectionIds, h.state().menu.map { it.id })
    }

    @Test
    fun `generated types follow the spec rules`() {
        fun field(key: String) = schema.fieldsByKey.getValue(key).single()
        assertTrue(field("layer_height").let { it is Field.Number && it.unit == "mm" && it.min == 0.05 && it.max == 1.0 })
        assertTrue(field("enable_support") is Field.Toggle)
        assertTrue(field("sparse_infill_pattern").let { it is Field.Pick && it.options.first().label == "Rectilinear" })
        assertTrue(field("sparse_infill_density").let { it is Field.Number && it.unit == "%" })
        assertTrue(field("outer_wall_line_width").let { it is Field.Number && it.unit == "mm" })
        assertTrue(field("outer_wall_speed").let { it is Field.Number && it.unit == "mm/s" })
        assertTrue(field("travel_acceleration").let { it is Field.Number && it.unit == "mm/s²" })
        assertTrue(field("process_change_extrusion_role_gcode") is Field.Gcode)
        assertTrue(field("notes") is Field.Gcode)
        assertTrue(field("sparse_infill_rotate_template") is Field.Text)
        assertEquals("Default line width", field("line_width").label)
        // Orca labels come through, no em dash anywhere in user facing text.
        assertTrue(schema.fields.none { "—" in it.label || "—" in (it.help?.text ?: "") })
    }

    @Test
    fun `the name row is read only for library profiles`() {
        val lib = harness()
        assertTrue(lib.row("name").readOnly)
        val custom = harness(source = ProfileSource.Custom)
        assertFalse(custom.row("name").readOnly)
        assertEquals(RowKind.Text, custom.row("name").kind)
    }

    @Test
    fun `real library presets round trip every print field byte for byte`() {
        val refs = listOf(
            "BBL" to "0.20mm Standard @BBL P2S",
            "Voron" to "0.20mm Standard @Voron",
            "Prusa" to "0.05mm Detail @MINIIS",
            "Anycubic" to "0.15mm Optimal @Anycubic Kobra2",
            "Creality" to "0.16mm Optimal @Creality Sermoon V1",
        )
        var checked = 0
        for ((vendor, name) in refs) {
            val values = process(vendor, name)
            for (field in schema.fields) {
                val key = field.key ?: continue
                val codec = field.codec ?: continue
                val raw = values[key] ?: continue
                assertEquals(raw, codec.encode(codec.decode(raw), raw), "$name: $key")
                checked++
            }
        }
        assertTrue(checked > 1000, "checked $checked values")
    }

    // ---- AC13 mm | % switch ----

    @Test
    fun `AC13 line width unit switch converts over the nozzle diameter`() {
        val h = harness()
        val row = h.row("outer_wall_line_width")
        assertEquals("0.42", row.value)
        val sw = assertNotNull(row.unitSwitch)
        assertEquals(listOf("mm", "%"), sw.options)
        assertTrue(sw.enabled)
        h.act { unitSwitched(it, "outer_wall_line_width") }
        assertEquals("105%", h.raw("outer_wall_line_width"))
        assertEquals(1, h.row("outer_wall_line_width").unitSwitch!!.index)
        h.act { unitSwitched(it, "outer_wall_line_width") }
        assertEquals("0.42", h.raw("outer_wall_line_width"))
    }

    @Test
    fun `AC13 unit switch is disabled without a nozzle base`() {
        val base = bbl - "nozzle_diameter"
        val h = EditorHarness(session = session(base = base, nozzle = null), schema = PrintSchema.compiled)
            .also { it.act { modeChanged(it, simple = false) } }
        val sw = assertNotNull(h.row("outer_wall_line_width").unitSwitch)
        assertFalse(sw.enabled)
        h.act { unitSwitched(it, "outer_wall_line_width") }
        assertEquals("0.42", h.raw("outer_wall_line_width"))
        // A printer with a 0.2 mm nozzle gives the base 0.2.
        val fine = harness(nozzle = 0.2)
        fine.act { unitSwitched(it, "outer_wall_line_width") }
        assertEquals("210%", fine.raw("outer_wall_line_width"))
    }

    // ---- AC14 dependency rules (Orca toggle_line hides, toggle_field greys) ----

    private val scarfKeys = listOf(
        "seam_slope_conditional", "seam_slope_start_height", "seam_slope_entire_loop", "seam_slope_min_length", "seam_slope_steps",
        "seam_slope_inner_walls", "scarf_joint_speed", "scarf_joint_flow_ratio",
    )

    private fun shown(h: EditorHarness, key: String) = h.rows().any { it.id == key }

    @Test
    fun `AC14 scarf joint rows are hidden when the scarf seam is none and shown otherwise`() {
        val off = harness(overrides = mapOf("seam_slope_type" to "none"))
        assertTrue(shown(off, "seam_slope_type"))
        for (key in scarfKeys) assertFalse(shown(off, key), "$key hidden")
        for (type in listOf("external", "all")) {
            val on = harness(overrides = mapOf("seam_slope_type" to type, "seam_slope_conditional" to "0"))
            for (key in scarfKeys) assertTrue(shown(on, key), "$key shown ($type)")
            // Orca: the conditional thresholds need the conditional toggle on top.
            assertFalse(shown(on, "scarf_angle_threshold"))
        }
        assertTrue(shown(harness(overrides = mapOf("seam_slope_type" to "all", "seam_slope_conditional" to "1")), "scarf_angle_threshold"))
    }

    @Test
    fun `AC14 flipping the controlling row shows and hides dependent rows at once`() {
        val h = harness(overrides = mapOf("ironing_type" to "no ironing"))
        assertFalse(shown(h, "ironing_flow"))
        h.act { pickerOpened(it, "ironing_type") }.act { optionPicked(it, "top") }
        assertTrue(shown(h, "ironing_flow"))
        h.act { pickerOpened(it, "ironing_type") }.act { optionPicked(it, "no ironing") }
        assertFalse(shown(h, "ironing_flow"))
    }

    @Test
    fun `AC14 a grey rule still greys its rows with the hint and enables them again`() {
        val off = harness(overrides = mapOf("wall_loops" to "0"))
        for (key in listOf("outer_wall_speed", "inner_wall_speed", "seam_position")) {
            assertFalse(off.row(key).enabled, key)
            assertEquals(Strings.PrintEditor.HINT_WALLS, off.row(key).hint, key)
        }
        val on = harness(overrides = mapOf("wall_loops" to "2"))
        assertTrue(on.row("outer_wall_speed").enabled)
        assertNull(on.row("outer_wall_speed").hint)
    }

    @Test
    fun ac14AnOffToggleHidesItsRowsWhereOrcaGreysThemOwner20261114() {
        val off = harness(overrides = mapOf("enable_support" to "0", "raft_layers" to "0", "skirt_loops" to "0", "brim_type" to "no_brim"))
        for (key in listOf("support_type", "support_style", "support_threshold_angle", "support_top_z_distance", "skirt_distance", "skirt_height", "brim_width", "brim_object_gap")) {
            assertFalse(shown(off, key), key)
        }
        for (key in listOf("enable_support", "skirt_loops", "brim_type")) assertTrue(shown(off, key), key)
        val on = harness(overrides = mapOf("enable_support" to "1", "skirt_loops" to "2", "brim_type" to "outer_only"))
        for (key in listOf("support_type", "support_top_z_distance", "skirt_distance", "brim_width", "brim_object_gap")) assertTrue(shown(on, key), key)
        // Orca's own grey rule on top: the Line pattern hides nothing here, a full height draft shield greys the skirt height.
        val shield = harness(overrides = mapOf("skirt_loops" to "2", "draft_shield" to "enabled"))
        assertFalse(shield.row("skirt_height").enabled)
        assertEquals(Strings.PrintEditor.HINT_SKIRT_HEIGHT, shield.row("skirt_height").hint)
    }

    @Test
    fun `AC14 spiral vase greys the top shell thickness but not the bottom shell thickness`() {
        val vase = harness(overrides = mapOf("spiral_mode" to "1", "top_shell_layers" to "3", "bottom_shell_layers" to "3"))
        assertFalse(vase.row("top_shell_thickness").enabled)
        assertTrue(vase.row("bottom_shell_thickness").enabled)
        val noBottom = harness(overrides = mapOf("spiral_mode" to "0", "bottom_shell_layers" to "0"))
        assertFalse(noBottom.row("bottom_shell_thickness").enabled)
        assertEquals(Strings.PrintEditor.HINT_BOTTOM_SHELL, noBottom.row("bottom_shell_thickness").hint)
    }

    @Test
    fun `AC53 the prime tower width is hidden with Rib walls and shown with Rectangle or Cone`() {
        for (overrides in listOf(emptyMap(), mapOf("wipe_tower_wall_type" to "rib"))) {
            val rib = harness(overrides = overrides + ("enable_prime_tower" to "1"))
            assertFalse(shown(rib, "prime_tower_width"))
        }
        for (wall in listOf("rectangle", "cone")) {
            val on = harness(overrides = mapOf("enable_prime_tower" to "1", "wipe_tower_wall_type" to wall))
            assertTrue(shown(on, "prime_tower_width"), wall)
            assertTrue(on.row("prime_tower_width").enabled, wall)
        }
    }

    @Test
    fun `AC14 every rule key is a row of the schema and every hide rule has no hint`() {
        val inSchema = schema.fieldsByKey.keys
        for (dep in PrintCuration.dependencies) {
            for (key in dep.keys) assertTrue(key in inSchema, "${dep.name}: $key is not a row of the schema")
            assertEquals(dep.mode == PrintCuration.Mode.Grey, dep.hint != null, dep.name)
        }
        assertEquals(PrintCuration.dependencies.flatMap { it.keys }.toSet(), PrintCuration.dependencyKeys)
    }

    @Test
    fun `AC14 Orca hide rules for the other toggles`() {
        val ov = mapOf(
            "enable_overhang_speed" to "0,0,0", "fuzzy_skin" to "disabled_fuzzy", "raft_layers" to "0", "support_ironing" to "0",
            "sparse_infill_density" to "0%", "spiral_mode" to "0",
        )
        val h = harness(overrides = ov)
        for (key in listOf("overhang_1_4_speed", "slowdown_for_curled_perimeters", "fuzzy_skin_thickness", "raft_contact_distance", "support_ironing_flow", "sparse_infill_pattern")) {
            assertFalse(shown(h, key), key)
        }
        assertTrue(shown(h, "fuzzy_skin"))
        assertTrue(shown(h, "enable_overhang_speed"))
        // A missing overhang toggle counts as on; "none" is not disabled for Orca (fuzzy options stay).
        val missing = EditorHarness(session = session(base = bbl - "enable_overhang_speed"), schema = PrintSchema.compiled)
            .also { it.act { modeChanged(it, simple = false) } }
        assertTrue(shown(missing, "slowdown_for_curled_perimeters"))
        assertTrue(shown(harness(overrides = mapOf("fuzzy_skin" to "none")), "fuzzy_skin_thickness"))
    }

    @Test
    fun `AC14 G-code flavor rules read the printer facts`() {
        fun withFlavor(flavor: String?, jd: String? = null): EditorHarness {
            val extra = listOfNotNull(flavor?.let { "gcode_flavor" to it }, jd?.let { "machine_max_junction_deviation" to it }).toMap()
            val s = session()
            return EditorHarness(session = InMemoryEditSession(s.title, s.caption, s.name, s.base, s.current, s.facts.copy(extra = extra)), schema = PrintSchema.compiled)
                .also { it.act { modeChanged(it, simple = false) } }
        }
        assertFalse(shown(withFlavor("marlin"), "accel_to_decel_enable"))
        assertTrue(shown(withFlavor("klipper"), "accel_to_decel_enable"))
        assertFalse(shown(withFlavor("klipper"), "default_junction_deviation"))
        val marlin = withFlavor("marlin2", jd = "0.013")
        assertTrue(shown(marlin, "default_junction_deviation"))
        assertTrue(marlin.row("default_junction_deviation").enabled)
        assertFalse(shown(marlin, "outer_wall_jerk"))
        assertFalse(marlin.row("default_jerk").enabled)
        assertTrue(shown(withFlavor("klipper"), "outer_wall_jerk"))
    }

    @Test
    fun `AC14 greyed rows are not validated and do not block Done`() {
        // Out of range stored values on rows that are greyed: no error, Done stays possible after another valid edit.
        val h = harness(overrides = mapOf("wall_loops" to "0", "outer_wall_speed" to "-4", "inner_wall_speed" to "9999"))
        for (key in listOf("outer_wall_speed", "inner_wall_speed")) {
            assertFalse(h.row(key).enabled, key)
            assertNull(h.row(key).error, key)
        }
        h.type("layer_height", "0.24")
        assertTrue(h.state().canSave)
        // Typing into a greyed row is ignored.
        h.type("outer_wall_speed", "5")
        assertEquals("-4", h.raw("outer_wall_speed").orEmpty().substringBefore(','))
        // Enabled again, the same row validates typed input.
        h.type("wall_loops", "2")
        h.type("outer_wall_speed", "-1")
        assertNotNull(h.row("outer_wall_speed").error)
        assertFalse(h.state().canSave)
    }

    @Test
    fun `AC29 manual support types are enabled with the subtitle Support only where you painted it`() {
        val h = harness(overrides = mapOf("enable_support" to "1", "support_type" to "normal(auto)"))
        h.act { pickerOpened(it, "support_type") }
        val options = h.state().picker!!.options.associateBy { it.id }
        assertEquals(listOf("normal(auto)", "tree(auto)", "normal(manual)", "tree(manual)"), options.keys.toList())
        for (id in listOf("normal(manual)", "tree(manual)")) {
            assertTrue(options.getValue(id).enabled, id)
            assertEquals("Support only where you painted it", options.getValue(id).description, id)
        }
        for (id in listOf("normal(auto)", "tree(auto)")) {
            assertTrue(options.getValue(id).enabled, id)
            assertNull(options.getValue(id).description, id)
        }
        h.act { optionPicked(it, "tree(manual)") }
        assertEquals("tree(manual)", h.raw("support_type"))
    }

    @Test
    fun `painted-only option values are disabled with Coming soon in the print and the model schema`() {
        assertEquals(
            setOf("brim_type=painted", "fuzzy_skin=none"),
            PrintCuration.comingSoon.flatMap { (key, ids) -> ids.map { "$key=$it" } }.toSet(),
        )
        for (compiled in listOf(PrintSchema.compiled, ObjectSettingsSchema.compiled)) {
            for ((key, ids) in PrintCuration.comingSoon) {
                val pick = compiled.fields.filterIsInstance<Field.Pick>().first { it.key == key }
                for (option in pick.options) {
                    if (option.id in ids) {
                        assertFalse(option.enabled, "$key=${option.id}")
                        assertEquals("Coming soon", option.description, "$key=${option.id}")
                    } else {
                        assertTrue(option.enabled, "$key=${option.id}")
                        assertNull(option.description, "$key=${option.id}")
                    }
                }
            }
            val brim = compiled.fields.filterIsInstance<Field.Pick>().first { it.key == "brim_type" }.options.associateBy { it.id }
            assertTrue(brim.getValue("auto_brim").enabled, "Auto brim")
            assertTrue(brim.getValue("brim_ears").enabled, "Mouse ear")
            assertEquals("Mouse ear", brim.getValue("brim_ears").label)
        }
    }

    @Test
    fun `a profile with brim type Painted keeps it and the picker cannot choose it`() {
        val h = harness(overrides = mapOf("brim_type" to "painted"))
        assertEquals("painted", h.raw("brim_type"))
        h.act { optionChosen(it, "brim_type", "painted") }
        h.act { optionChosen(it, "brim_type", "brim_ears") }
        assertEquals("brim_ears", h.raw("brim_type"))
        h.act { optionChosen(it, "brim_type", "painted") }
        assertEquals("brim_ears", h.raw("brim_type"))
    }

    @Test
    fun `a profile with a manual support type keeps and shows it`() {
        val h = harness(overrides = mapOf("enable_support" to "1", "support_type" to "tree(manual)"))
        assertEquals("tree(manual)", h.raw("support_type"))
        assertEquals("Tree (manual)", h.row("support_type").value)
        h.act { pickerOpened(it, "support_type") }
        assertEquals("tree(manual)", h.state().picker!!.selectedId)
    }

    @Test
    fun `AC14 a raft counts as support so support rows stay shown with support off`() {
        val raft = harness(overrides = mapOf("enable_support" to "0", "raft_layers" to "2"))
        assertTrue(shown(raft, "support_top_z_distance"))
        assertTrue(raft.row("support_top_z_distance").enabled)
        val none = harness(overrides = mapOf("enable_support" to "0", "raft_layers" to "0"))
        assertFalse(shown(none, "support_top_z_distance"))
    }

    // ---- warnings ----

    private fun warning(h: EditorHarness, section: String): String? = h.allSections().first { it.id == section }.warning

    @Test
    fun `layer height above 75 percent of the nozzle warns and never blocks Done`() {
        val h = harness()
        assertNull(warning(h, "quality"))
        h.type("layer_height", "0.32")
        assertEquals("Layer height 0.32 mm is above 75% of the 0.4 mm nozzle; layers may not bond well.", warning(h, "quality"))
        assertTrue(h.state().canSave)
        h.type("layer_height", "0.3") // exactly 75 %: no warning
        assertNull(warning(h, "quality"))
        val fine = harness(nozzle = 0.2)
        fine.type("layer_height", "0.2")
        assertNotNull(warning(fine, "quality"))
        assertEquals("1 warning", fine.state().menu.first { it.id == "quality" }.warningBadge)
    }

    @Test
    fun `fewer than three top shell layers warn`() {
        val h = harness(overrides = mapOf("top_shell_layers" to "5"))
        assertNull(warning(h, "strength"))
        h.type("top_shell_layers", "2")
        assertEquals("Only 2 top shell layers; top surfaces may look rough or show gaps.", warning(h, "strength"))
        h.type("top_shell_layers", "3")
        assertNull(warning(h, "strength"))
        assertTrue(h.state().canSave)
    }

    @Test
    fun `travel speed below the outer wall speed warns`() {
        val h = harness(overrides = mapOf("travel_speed" to "150,150,150", "outer_wall_speed" to "100,100,100"))
        assertNull(warning(h, "speed"))
        h.type("outer_wall_speed", "200")
        assertEquals(
            "Travel speed (150 mm/s) is lower than the outer wall speed (200 mm/s); travel moves would be slower than printing.",
            warning(h, "speed"),
        )
        h.type("travel_speed", "250")
        assertNull(warning(h, "speed"))
    }

    // ---- variant vectors ----

    @Test
    fun `variant vector edit writes every element of a BBL padded speed vector`() {
        assertEquals(3, bbl.getValue("outer_wall_speed").split(',').size, "BBL pads variant vectors to 3")
        val h = harness()
        h.type("outer_wall_speed", "123")
        assertEquals("123,123,123", h.raw("outer_wall_speed"))
        assertEquals("123", h.row("outer_wall_speed").value)
        // Toggle vector and mm/s-or-% vector.
        h.act { toggled(it, "enable_overhang_speed", false) }
        assertEquals("0,0,0", h.raw("enable_overhang_speed"))
        h.type("small_perimeter_speed", "60")
        // The row keeps its unit: "50%,50%,50%" edited to 60 stays a percentage, in every item.
        assertEquals("60%,60%,60%", h.raw("small_perimeter_speed"))
        // Reset to the library value restores the original text; an untouched vector stays byte for byte.
        assertEquals(bbl.getValue("travel_speed"), h.raw("travel_speed"))
    }

    // ---- AC15 help ----

    private fun helpOf(h: EditorHarness, id: String) = assertNotNull(h.also { it.act { helpOpened(it, id) } }.state().help, id)

    @Test
    fun `AC15 help line per kind number range pick options and toggle default`() {
        val h = harness()
        assertEquals("Range 0.05 to 1 mm. Default 0.2 mm.", helpOf(h, "layer_height").rangeLine)
        h.act { helpDismissed(it) }
        val pick = helpOf(h, "sparse_infill_pattern").rangeLine!!
        assertTrue(pick.startsWith("Options: Rectilinear, Aligned Rectilinear"), pick)
        assertTrue(pick.endsWith("Default Cross Hatch."), pick)
        h.act { helpDismissed(it) }
        assertEquals("Default Off.", helpOf(h, "gcode_comments").rangeLine)
        assertEquals("Strength › Infill", helpOf(h, "sparse_infill_pattern").path)
        // Percent rows: "mm or %".
        h.act { helpDismissed(it) }
        assertTrue(helpOf(h, "outer_wall_line_width").rangeLine!!.startsWith("Range 0 to 1000 mm or 10 to 500%."))
    }

    @Test
    fun `AC15 a curated help override wins over the Orca tooltip and no help mentions desktop UI`() {
        val h = harness()
        val text = helpOf(h, "symmetric_infill_y_axis").text
        assertTrue(text.startsWith("Makes the infill texture mirror-symmetric"), text)
        assertTrue("click" !in text)
        val bad = Regex("(click|button|wiki|dialog|bambu studio|prusa slicer|prusa slicer|http)", RegexOption.IGNORE_CASE)
        for (f in schema.fields) {
            val t = f.help?.text ?: continue
            assertNull(bad.find(t), "${f.id}: $t")
            assertTrue("—" !in t, f.id)
        }
        // Every keyed row has help text except the few Orca options without a tooltip.
        val without = schema.fields.filter { it.key != null && it.help == null }.map { it.id }
        assertTrue(without.size < 40, "rows without help: $without")
    }

    // ---- search on the real schema (AC17 / AC18) ----

    private fun search(h: EditorHarness, query: String) = assertNotNull(
        h.also {
            if (it.m.search == null) it.act { searchOpened(it) }
            it.act { searchQueryChanged(it, query) }
        }.state().search,
    )

    @Test
    fun `AC17 search finds a field by label group and help text across sections and levels`() {
        val h = harness(advanced = false)
        val hint = search(h, "").hint
        assertEquals("Search all ${schema.fields.count { it.key != null }} settings by name, help text or group.", hint)
        // Label: first hit, current value shown.
        val byLabel = search(h, "layer height")
        assertEquals("layer_height", byLabel.results.first().rowId)
        assertEquals("0.2 mm", byLabel.results.first().value)
        assertEquals("Quality › Layer height", byLabel.results.first().path)
        // Group name: the Ironing group of Quality, rows that exist only in Advanced are tagged.
        val byGroup = search(h, "ironing")
        assertTrue("ironing_type" in byGroup.results.map { it.rowId })
        assertTrue(byGroup.results.first { it.rowId == "ironing_type" }.advancedOnly)
        // Help text only: "Arachne" is in a tooltip, not in a label or group name.
        val byHelp = search(h, "arachne")
        assertTrue(byHelp.results.isNotEmpty())
        assertTrue(byHelp.results.all { it.snippet != null })
        // Diacritics and case are ignored; no match message.
        assertEquals("No setting matches “zzzzqq”", search(h, "zzzzqq").emptyText)
        // Tap: opens the section and switches to Advanced for an Advanced-only row.
        h.act { searchResultPicked(it, "ironing_type") }
        assertEquals("quality", h.state().openSectionId)
        assertEquals("ironing_type", h.state().scrollToRowId)
    }

    @Test
    fun `Quality jump label starts at the first titled group and the name row group is no jump target`() {
        val h = harness()
        h.act { sectionOpened(it, "quality") }
        val state = h.state()
        assertEquals("Layer height", state.jumpLabel)
        assertEquals("quality.layer_height", state.jumpItems.first().id)
        assertTrue(state.jumpItems.all { it.title != "Quality" })
        // The UI reports the name row's group when scrolled to the very top: the label stays the first group.
        val nameGroup = schema.tabs.first { it.id == "quality" }.groups.first { it.title == null }.id
        h.act { groupInView(it, nameGroup) }
        assertEquals("Layer height", h.state().jumpLabel)
    }

    @Test
    fun `AC18 search orders label matches before group and help matches`() {
        val h = harness()
        val s = search(h, "support")
        val ids = s.results.map { it.rowId }
        val firstHelpOnly = s.results.indexOfFirst { it.snippet != null }
        val lastLabel = s.results.indexOfLast { it.matches.isNotEmpty() }
        assertTrue(ids.isNotEmpty() && (firstHelpOnly == -1 || lastLabel < firstHelpOnly), "label matches come first")
    }

    // ---- summaries (Pages menu) ----

    @Test
    fun `section summaries read the current values`() {
        val h = harness()
        val s = h.state().menu.associate { it.id to it.summary.plain() }
        assertEquals("0.2 mm layers · 0.42 mm lines", s["quality"])
        assertTrue(s.getValue("strength").startsWith("2 walls · 15 % "), s["strength"])
        assertTrue(s.getValue("speed").contains("mm/s walls · ") && s.getValue("speed").endsWith("mm/s travel"), s["speed"])
        assertEquals("Off", s["support"])
        assertEquals("No skirt · auto brim", s["others"])
        val on = harness(overrides = mapOf("enable_support" to "1", "support_type" to "tree(auto)", "brim_type" to "auto_brim", "skirt_loops" to "3"))
        val t = on.state().menu.associate { it.id to it.summary.plain() }
        assertEquals("Tree (auto)", t["support"])
        assertEquals("Skirt 3 loops · auto brim", t["others"])
        val plain = harness(overrides = mapOf("skirt_loops" to "1", "brim_type" to "no_brim")).state().menu.first { it.id == "others" }
        assertEquals("Skirt 1 loop · no brim", plain.summary.plain())
        val width = harness(overrides = mapOf("brim_type" to "outer_only", "brim_width" to "5")).state().menu.first { it.id == "others" }
        assertEquals("No skirt · brim 5 mm", width.summary.plain())
        assertEquals(EditNavigation.Pages, h.state().navigation)
    }

    // ---- performance (AC20 regression guard) ----

    @Test
    fun `perf one keystroke reduce plus project on the real print schema stays under budget`() {
        val h = harness()
        h.act { sectionOpened(it, "quality") } // the largest section: 108 rows, Advanced
        var guard = 0
        fun keystroke(i: Int) {
            h.act { textChanged(it, "layer_height", if (i % 2 == 0) "0.21" else "0.22") }
            guard += h.state().sections.sumOf { it.rows.size }
        }
        assertKeystrokeUnderBudget(
            label = "print schema, Quality, 108 rows, Advanced (reduce + project)",
            warmup = 30,
            iterations = 50,
            keystroke = ::keystroke,
        )
        assertTrue(guard > 0, "no rows projected")
    }
}
