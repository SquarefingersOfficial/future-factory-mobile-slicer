package de.crysxd.pocketknife.settings.filament

import de.crysxd.pocketknife.settings.plain
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.library.ValueSerializer
import de.crysxd.pocketknife.profiles.library.realLibrary
import de.crysxd.pocketknife.settings.schema.CompiledSchema as CS
import de.crysxd.pocketknife.settings.schema.EnumPick
import de.crysxd.pocketknife.settings.schema.VectorItem
import de.crysxd.pocketknife.settings.demo.InMemoryEditSession
import de.crysxd.pocketknife.settings.editor.EditMode
import de.crysxd.pocketknife.settings.editor.EditNavigation
import de.crysxd.pocketknife.settings.editor.EditorHarness
import de.crysxd.pocketknife.settings.editor.RowKind
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.InfoGroups
import de.crysxd.pocketknife.settings.schema.OrcaKeys
import de.crysxd.pocketknife.settings.schema.ProfileFacts
import de.crysxd.pocketknife.settings.schema.ProfileSource
import de.crysxd.pocketknife.settings.schema.Scalar
import de.crysxd.pocketknife.settings.schema.OrcaType
import de.crysxd.pocketknife.settings.schema.StringsItem
import de.crysxd.pocketknife.settings.schema.Value
import de.crysxd.pocketknife.settings.schema.Field
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun quoted(vararg items: String) = ValueSerializer.escapeStrings(items.toList())

/** Values as the Orca library flattens a Bambu style PLA (single item vectors, `Strings` escaped like Orca writes them). */
internal val filamentBase: Map<String, String> = mapOf(
    "filament_type" to "PLA",
    "filament_vendor" to quoted("Bambu Lab"),
    "default_filament_colour" to quoted(""),
    "filament_diameter" to "1.75",
    "filament_density" to "1.26",
    "filament_cost" to "24.99",
    "nozzle_temperature_initial_layer" to "220",
    "nozzle_temperature" to "220",
    "cool_plate_temp_initial_layer" to "35",
    "cool_plate_temp" to "35",
    "eng_plate_temp_initial_layer" to "0",
    "eng_plate_temp" to "0",
    "hot_plate_temp_initial_layer" to "45",
    "hot_plate_temp" to "45",
    "textured_plate_temp_initial_layer" to "55",
    "textured_plate_temp" to "55",
    "textured_cool_plate_temp_initial_layer" to "40",
    "textured_cool_plate_temp" to "40",
    "supertack_plate_temp_initial_layer" to "35",
    "supertack_plate_temp" to "35",
    "filament_flow_ratio" to "0.98",
    "filament_max_volumetric_speed" to "21",
    "temperature_vitrification" to "60",
    "idle_temperature" to "0",
    "nozzle_temperature_range_low" to "190",
    "nozzle_temperature_range_high" to "250",
    "filament_shrink" to "100%",
    "filament_shrinkage_compensation_z" to "100%",
    "filament_soluble" to "0",
    "filament_is_support" to "0",
    "filament_change_length" to "10",
    "chamber_temperature" to "0",
    "chamber_minimal_temperature" to "0",
    "enable_pressure_advance" to "0",
    "pressure_advance" to "0.02",
    "adaptive_pressure_advance" to "0",
    "fan_min_speed" to "100",
    "fan_cooling_layer_time" to "100",
    "fan_max_speed" to "100",
    "slow_down_layer_time" to "4",
    "close_fan_the_first_x_layers" to "1",
    "full_fan_speed_layer" to "0",
    "reduce_fan_stop_start_freq" to "1",
    "slow_down_for_layer_cooling" to "1",
    "dont_slow_down_outer_wall" to "0",
    "slow_down_min_speed" to "20",
    "enable_overhang_bridge_fan" to "1",
    "overhang_fan_threshold" to "95%",
    "overhang_fan_speed" to "100",
    "internal_bridge_fan_speed" to "-1",
    "support_material_interface_fan_speed" to "-1",
    "ironing_fan_speed" to "-1",
    "filament_start_gcode" to quoted("; filament start\nM104 S[nozzle_temperature]"),
    "filament_change_extrusion_role_gcode" to quoted(""),
    "filament_end_gcode" to quoted("; filament end"),
    "filament_notes" to quoted(""),
)

private const val PLATE = "Textured PEI Plate"

internal fun filamentSession(
    custom: Boolean = false,
    overrides: Map<String, String> = emptyMap(),
    base: Map<String, String> = filamentBase,
    plate: String? = PLATE,
) = InMemoryEditSession(
    title = "Bambu PLA Basic",
    caption = "Library filament",
    name = "Bambu PLA Basic",
    base = if (custom) null else base,
    current = base + overrides,
    facts = ProfileFacts(source = if (custom) ProfileSource.Custom else ProfileSource.Library, nozzleDiameter = null, activePlate = plate, extra = emptyMap()),
)

private fun harness(custom: Boolean = false, overrides: Map<String, String> = emptyMap(), plate: String? = PLATE, base: Map<String, String> = filamentBase) =
    EditorHarness(session = filamentSession(custom, overrides, base, plate), schema = FilamentSchema.compiled(plate))

private fun EditorHarness.advanced(): EditorHarness = act { modeChanged(it, simple = false) }

class FilamentSchemaTest {
    @Test
    fun `schema is clean for every plate and every key and codec matches the engine option set`() {
        for (plate in FilamentSchema.plates) assertEquals(emptyList(), CompiledSchema.problems(FilamentSchema.build(plate.id)), plate.id)
        assertEquals(emptyList(), CompiledSchema.problems(FilamentSchema.build(null)))
        assertEquals(listOf("filament", "cooling", "gcode", "notes"), FilamentSchema.default.tabs.map { it.id })
        assertEquals(listOf("Filament", "Cooling", "G-code", "Notes"), FilamentSchema.default.tabs.map { it.title })
        assertEquals(de.crysxd.pocketknife.settings.schema.Navigation.Pages, FilamentSchema.default.schema.navigation)
        assertTrue(FilamentSchema.default.tabs.last().plain)
    }

    @Test
    fun `every key of the spec table is a row once and the plate keys exist in the engine`() {
        val spec = """
            filament_type filament_vendor default_filament_colour filament_diameter filament_density filament_cost
            nozzle_temperature_initial_layer nozzle_temperature filament_flow_ratio filament_max_volumetric_speed temperature_vitrification
            idle_temperature nozzle_temperature_range_low nozzle_temperature_range_high filament_shrink filament_shrinkage_compensation_z
            filament_soluble filament_is_support filament_change_length chamber_temperature chamber_minimal_temperature
            enable_pressure_advance pressure_advance adaptive_pressure_advance fan_min_speed fan_cooling_layer_time fan_max_speed
            slow_down_layer_time close_fan_the_first_x_layers full_fan_speed_layer reduce_fan_stop_start_freq slow_down_for_layer_cooling
            dont_slow_down_outer_wall slow_down_min_speed enable_overhang_bridge_fan overhang_fan_threshold overhang_fan_speed
            internal_bridge_fan_speed support_material_interface_fan_speed ironing_fan_speed filament_start_gcode
            filament_change_extrusion_role_gcode filament_end_gcode filament_notes
        """.trim().split(Regex("\\s+")).toSet() + FilamentSchema.plates.flatMap { listOf(it.firstKey, it.otherKey) }
        val keys = FilamentSchema.default.fields.mapNotNull { it.key }
        assertTrue(keys.containsAll(spec), "the spec table keys stay: ${spec - keys.toSet()}")
        assertEquals(keys.size, keys.toSet().size, "no key is edited twice")
        assertTrue(keys.all { it in OrcaKeys.types }, "every key is an engine option")
        assertTrue(keys.all { it in OrcaKeys.filamentKeys }, "every key is a filament preset key")
        assertEquals(12, FilamentSchema.plates.flatMap { listOf(it.firstKey, it.otherKey) }.toSet().size)
    }

    @Test
    fun `Orca parity every option of the Orca pages is a row or documented as excluded and the codec matches the Orca type`() {
        val keys = FilamentSchema.default.fields.mapNotNull { it.key }.toSet()
        val pageKeys = FilamentGenerated.rows.map { it.key }
        assertEquals(68, pageKeys.size, "68 options on Orca's Filament, Cooling and Advanced pages (layout.json, minus the excluded)")
        assertEquals(emptyList(), pageKeys.filter { it !in keys }, "every generated page option is in the schema")
        assertEquals(setOf("filament_plugin_config_overrides", "filament_adhesiveness_category"), FilamentGenerated.excluded.keys)
        assertTrue(FilamentGenerated.excluded.keys.none { it in keys })
        assertTrue(FilamentGenerated.excluded.values.all { it.isNotBlank() })
        assertTrue(FilamentSchema.curatedKeys.all { it in pageKeys }, "curated rows sit on an Orca page: ${FilamentSchema.curatedKeys - pageKeys.toSet()}")
        // Counts: the schema holds the 68 page options plus the name row and the notes row.
        assertEquals(70, FilamentSchema.default.fields.size)
        // Rows Orca hides (toggle_line) need their controlling toggles on to be reachable.
        val h = harness(overrides = mapOf("enable_pressure_advance" to "1", "adaptive_pressure_advance" to "1", "close_fan_the_first_x_layers" to "0", "activate_chamber_temp_control" to "1", "activate_air_filtration" to "1", "activate_air_filtration_during_print" to "1")).advanced()
        // Codecs: Strings keys use StringsItem, per-filament vectors VectorItem, the adaptive PA model is a string.
        for (f in FilamentSchema.default.fields) {
            val key = f.key ?: continue
            val codec = f.codec ?: continue
            val type = OrcaKeys.types.getValue(key)
            if (type == OrcaType.Strings) assertTrue(codec is StringsItem, key)
            if (type == OrcaType.Floats || type == OrcaType.Ints || type == OrcaType.Bools) {
                assertTrue(codec is VectorItem || codec is de.crysxd.pocketknife.settings.schema.Auto, key)
            }
        }
        assertEquals(OrcaType.Strings, OrcaKeys.types.getValue("adaptive_pressure_advance_model"))
        assertEquals(RowKind.Gcode, h.row("adaptive_pressure_advance_model").kind)
        // New options are Advanced only.
        val simple = harness()
        for (key in listOf("pellet_flow_coefficient", "adaptive_pressure_advance_overhangs", "adaptive_pressure_advance_bridges", "activate_chamber_temp_control", "initial_layer_fan_speed", "additional_cooling_fan_speed", "activate_air_filtration", "during_print_exhaust_fan_speed", "filament_adaptive_volumetric_speed")) {
            assertNull(simple.allSections().flatMap { it.rows }.firstOrNull { it.id == key }, "$key is Advanced only")
            assertNotNull(h.row(key), key)
        }
    }

    @Test
    fun `sections are Orca's groups in Orca's order`() {
        fun groups(tab: String) = FilamentSchema.default.tabs.first { it.id == tab }.groups.mapNotNull { it.title }
        assertEquals(
            listOf("Basic information", "Flow ratio and Pressure Advance", "Print chamber temperature", "Print temperature", "Bed temperature", "Volumetric speed limitation"),
            groups("filament"),
        )
        assertEquals(listOf("Cooling for specific layer", "Part cooling fan", "Auxiliary part cooling fan", "Exhaust fan"), groups("cooling"))
        assertEquals(listOf("Filament start G-code", "Change extrusion role G-code", "Filament end G-code"), groups("gcode"))
        val filament = FilamentSchema.default.tabs.first { it.id == "filament" }
        assertEquals(listOf("name"), filament.groups.first { it.title == null }.fields.map { it.id }, "the name row sits above the groups")
        val bed = filament.groups.first { it.title == "Bed temperature" }
        assertEquals(12, bed.fields.size, "all six plates in the one group")
        val basic = filament.groups.first { it.title == "Basic information" }.fields.map { it.key }
        assertEquals(
            listOf(
                "filament_type", "filament_vendor", "filament_soluble", "filament_is_support", "filament_change_length", "default_filament_colour", "filament_diameter",
                "filament_density", "filament_shrink", "filament_shrinkage_compensation_z", "filament_cost", "temperature_vitrification", "idle_temperature",
                "nozzle_temperature_range_low", "nozzle_temperature_range_high",
            ),
            basic,
        )
        val exhaust = FilamentSchema.default.tabs.first { it.id == "cooling" }.groups.first { it.title == "Exhaust fan" }.fields.map { it.key }
        assertEquals(
            listOf("activate_air_filtration", "activate_air_filtration_during_print", "during_print_exhaust_fan_speed", "activate_air_filtration_on_completion", "complete_print_exhaust_fan_speed"),
            exhaust,
        )
        // Active plate first inside the group, the other five in Orca's order.
        val order = FilamentSchema.compiled("High Temp Plate").tabs.first { it.id == "filament" }.groups.first { it.title == "Bed temperature" }.fields.mapNotNull { it.key }
        assertEquals(
            listOf("hot_plate_temp_initial_layer", "hot_plate_temp", "supertack_plate_temp_initial_layer", "supertack_plate_temp", "cool_plate_temp_initial_layer", "cool_plate_temp"),
            order.take(6),
        )
        // The Pages menu, jump list and search see the groups; Reset group exists for a titled group.
        val h = harness().advanced()
        val section = h.allSections().first { it.id == "cooling" }
        assertTrue(section.groups.map { it.title }.containsAll(listOf("Part cooling fan", "Exhaust fan")))
    }

    @Test
    fun `conditions grey the dependent rows`() {
        val h = harness().advanced()
        fun shown(id: String) = h.rows().any { it.id == id }
        // chamber temperatures follow the activation toggle (an off toggle hides its rows)
        assertFalse(shown("chamber_target") || shown("chamber_min"))
        h.act { toggled(it, "activate_chamber_temp_control", true) }
        assertTrue(h.row("chamber_target").enabled && h.row("chamber_min").enabled)
        // exhaust fan speeds follow their toggles, which follow the activation
        assertFalse(shown("activate_air_filtration_during_print") || shown("during_print_exhaust_fan_speed"))
        h.act { toggled(it, "activate_air_filtration", true) }
        assertTrue(h.row("activate_air_filtration_during_print").enabled)
        assertTrue(h.row("during_print_exhaust_fan_speed").enabled, "during print defaults to on")
        h.act { toggled(it, "activate_air_filtration_on_completion", false) }
        assertFalse(shown("complete_print_exhaust_fan_speed"))
        h.act { toggled(it, "activate_air_filtration_during_print", false) }
        assertFalse(shown("during_print_exhaust_fan_speed"))
        // adaptive pressure advance needs pressure advance, its sub options also the adaptive toggle
        assertFalse(shown("pa_adaptive"))
        h.act { toggled(it, "pa_enable", true) }
        assertTrue(h.row("pa_adaptive").enabled)
        // Orca hides these lines until both toggles are on.
        assertFalse(h.rows().any { it.id == "adaptive_pressure_advance_bridges" || it.id == "adaptive_pressure_advance_model" })
        h.act { toggled(it, "pa_adaptive", true) }
        assertTrue(h.row("adaptive_pressure_advance_overhangs").enabled)
        assertTrue(h.row("adaptive_pressure_advance_bridges").enabled)
        assertTrue(h.row("adaptive_pressure_advance_model").enabled)
        // first layer fan speed only without a "no cooling for the first N layers" gate
        assertFalse(h.rows().any { it.id == "initial_layer_fan_speed" }, "base has 1 gated layer: Orca hides the row")
        h.type("fan_off_layers", "0")
        assertTrue(h.row("initial_layer_fan_speed").enabled)
        assertTrue(h.row("initial_layer_fan_speed").autoCapable, "-1 is Auto")
        assertTrue(h.row("initial_layer_fan_speed").auto)
    }

    @Test
    fun `the bed temperature pair of the active plate is Simple and the other five are Advanced never twice`() {
        val bedIds = FilamentSchema.plates.flatMap { listOf("${it.prefix}_first", "${it.prefix}_other") }.toSet()
        fun bed(h: EditorHarness) = h.rows().filter { it.id in bedIds }
        assertEquals(
            listOf("Cool Plate (SuperTack)", "Cool Plate", "Textured Cool Plate", "Engineering Plate", "Smooth PEI Plate / High Temp Plate", "Textured PEI Plate"),
            FilamentSchema.plates.map { it.label },
        )
        for (plate in FilamentSchema.plates) {
            val h = harness(plate = plate.id)
            val simple = bed(h)
            assertEquals(listOf("${plate.label}, first layer", "${plate.label}, other layers"), simple.map { it.label }, plate.id)
            val fields = FilamentSchema.compiled(plate.id).fields
            assertEquals(
                listOf(plate.firstKey, plate.otherKey),
                fields.filter { it.id in bedIds && it.view == de.crysxd.pocketknife.settings.schema.View.Simple }.map { it.key },
            )
            h.advanced()
            val all = bed(h)
            assertEquals(12, all.size, plate.id)
            assertEquals(12, all.map { it.label }.toSet().size, "never twice: ${plate.id}")
            assertEquals("${plate.label}, first layer", all.first().label, "the active plate comes first")
            val advancedKeys = FilamentSchema.compiled(plate.id).fields
                .filter { it.id in bedIds && it.view == de.crysxd.pocketknife.settings.schema.View.Advanced }.map { it.key }
            assertEquals(10, advancedKeys.size)
            assertFalse(plate.firstKey in advancedKeys || plate.otherKey in advancedKeys)
        }
        // A plate that is missing or unknown falls back to Orca's default plate.
        assertEquals("Cool Plate, first layer", bed(harness(plate = null)).first().label)
        assertEquals("Textured PEI Plate, first layer", bed(harness(plate = "textured pei plate")).first().label)
        // Typing into the active plate's row writes that plate's key.
        val h = harness(plate = "High Temp Plate")
        h.type("hot_plate_other", "50")
        assertEquals("50", h.raw("hot_plate_temp"))
        // Ids are stable: the same ids whichever plate is active, only the view differs.
        for (plate in FilamentSchema.plates) {
            val ids = FilamentSchema.compiled(plate.id).fields.filter { it.id in bedIds }.map { it.id }.toSet()
            assertEquals(bedIds, ids, plate.id)
        }
    }

    @Test
    fun `Simple and Advanced rows per page and the Pages menu summaries`() {
        val h = harness()
        assertEquals(EditNavigation.Pages, h.state().navigation)
        assertTrue(h.state().onMenu)
        val simple = h.allSections().associate { it.id to it.rows.map { r -> r.id } }
        assertEquals(
            listOf("name", "type", "vendor", "colour", "diameter", "density", "price", "flow", "nozzle_first", "nozzle_other", "textured_plate_first", "textured_plate_other", "max_speed"),
            simple.getValue("filament"),
        )
        assertEquals(listOf("fan_min", "fan_min_time", "fan_max", "fan_max_time"), simple.getValue("cooling"))
        assertNull(simple["gcode"], "G-code is Advanced only, listed in Simple")
        assertEquals(listOf("filament_notes"), simple.getValue("notes"))
        val menu = h.state().menu.associateBy { it.id }
        assertEquals(listOf("filament", "cooling", "gcode", "notes"), h.state().menu.map { it.id })
        assertEquals("PLA · 220 °C · 55 °C", menu.getValue("filament").summary.plain())
        assertEquals("Fan 100 % to 100 %", menu.getValue("cooling").summary.plain())
        assertTrue(menu.getValue("gcode").summary.endsWith("advanced only"), menu.getValue("gcode").summary.plain())
        assertEquals("Empty", menu.getValue("notes").summary.plain())
        h.advanced()
        assertEquals("Start 2 lines · End 1 line", h.state().menu.first { it.id == "gcode" }.summary.plain())
        assertEquals(EditMode.Advanced, h.state().mode)
        assertEquals(listOf("gcode_start", "gcode_role", "gcode_end"), h.allSections().first { it.id == "gcode" }.rows.map { it.id })
        // Notes is a plain page without toolbar.
        h.act { sectionOpened(it, "notes") }
        assertFalse(h.state().showToolbar)
        // The bed pair follows the plate of the session in the summary too.
        assertEquals("PLA · 220 °C · 35 °C", harness(plate = "Cool Plate").state().menu.first { it.id == "filament" }.summary.plain())
    }

    @Test
    fun `AC10 a library filament has read only name type and vendor with a hint a custom one edits them and needs a name`() {
        val library = harness()
        for (id in listOf("name", "type", "vendor")) {
            val row = library.row(id)
            assertTrue(row.readOnly, id)
            assertEquals(if (id == "type") Strings.FilamentEditor.LIBRARY_TYPE_HINT else Strings.FilamentEditor.LIBRARY_HINT, row.hint, id)
            assertFalse(row.fromLibrary, "$id is exempt from the modified marker")
        }
        library.type("vendor", "Mine")
        assertEquals(filamentBase["filament_vendor"], library.raw("filament_vendor"), "a read only row ignores input")
        assertEquals("Bambu Lab", library.row("vendor").value)
        assertEquals("PLA", library.row("type").value)

        val custom = harness(custom = true)
        for (id in listOf("name", "type", "vendor")) assertFalse(custom.row(id).readOnly, id)
        custom.type("vendor", "My Vendor")
        assertEquals(quoted("My Vendor"), custom.raw("filament_vendor"))
        custom.type("name", "  ")
        assertNotNull(custom.row("name").error)
        assertFalse(custom.state().canSave)
        custom.type("name", "My PLA")
        assertNull(custom.row("name").error)
        assertTrue(custom.state().canSave)
        // Custom filaments carry no modified / library markers.
        custom.type("diameter", "2.85")
        assertFalse(custom.row("diameter").fromLibrary)
    }

    @Test
    fun `AC12 stored minus one is Auto a typed value is validated like a number and Use default stores minus one again`() {
        val h = harness().advanced()
        for (id in listOf("bridge_fan", "interface_fan", "ironing_fan")) {
            val row = h.row(id)
            assertTrue(row.auto, id)
            assertTrue(row.autoCapable, id)
            assertEquals(Strings.EDIT_AUTO, row.value, id)
            assertNull(row.error, id)
        }
        h.type("ironing_fan", "40")
        assertEquals("40", h.raw("ironing_fan_speed"))
        assertFalse(h.row("ironing_fan").auto)
        assertTrue(h.row("ironing_fan").unsaved)
        h.type("ironing_fan", "140")
        assertNotNull(h.row("ironing_fan").error)
        assertFalse(h.state().canSave)
        h.type("ironing_fan", "-1")
        assertNull(h.row("ironing_fan").error, "Auto is never an error")
        h.type("ironing_fan", "40")
        h.act { autoCleared(it, "ironing_fan") }
        assertEquals("-1", h.raw("ironing_fan_speed"))
        assertTrue(h.row("ironing_fan").auto)
        assertFalse(h.row("ironing_fan").unsaved, "back at the saved value")
        // A plain fan row is not Auto capable.
        assertFalse(h.row("fan_min").autoCapable)
    }

    @Test
    fun `AC13 warnings never block Save`() {
        val h = harness().advanced()
        // Nozzle temperature (other layers) outside the recommended range.
        h.type("nozzle_other", "300")
        assertEquals("Nozzle temperature 300 °C is outside the recommended 190 to 250 °C for this filament.", h.row("nozzle_other").warning)
        assertTrue(h.state().canSave)
        h.type("nozzle_other", "220")
        assertNull(h.row("nozzle_other").warning)
        h.type("nozzle_other", "150")
        assertEquals("Nozzle temperature 150 °C is outside the recommended 190 to 250 °C for this filament.", h.row("nozzle_other").warning, "below the minimum too")
        h.type("range_low", "0")
        assertNull(h.row("nozzle_other").warning, "a zero range end is not a limit")
        h.type("nozzle_other", "260")
        assertEquals("Nozzle temperature 260 °C is above the recommended maximum of 250 °C for this filament.", h.row("nozzle_other").warning)
        // Bed temperature above a non-zero softening temperature, for any plate.
        val g = harness().advanced()
        g.type("textured_plate_other", "70")
        assertEquals(
            "Bed temperature 70 °C for Textured PEI Plate is above the softening temperature 60 °C; the bottom layers may deform.",
            g.row("textured_plate_other").warning,
        )
        g.type("cool_plate_other", "80")
        assertEquals(Strings.FilamentEditor.warnBedSoftening(bed = "80", plate = "Cool Plate", softening = "60"), g.row("cool_plate_other").warning)
        assertNull(g.row("hot_plate_other").warning)
        g.type("softening", "0")
        assertNull(g.row("textured_plate_other").warning, "softening 0 = unknown")
        assertNull(g.row("cool_plate_other").warning)
        // Max fan speed below min fan speed.
        val f = harness()
        f.type("fan_max", "50")
        assertEquals("Max fan speed (50%) is lower than min fan speed (100%).", f.row("fan_max").warning)
        assertTrue(f.state().canSave)
        f.type("fan_max", "100")
        assertNull(f.row("fan_max").warning)
    }

    @Test
    fun `AC14 ranges block Save and greyed rows are not validated`() {
        for ((id, text) in listOf("diameter" to "0.5", "diameter" to "3.5", "density" to "0.2", "price" to "-1", "nozzle_first" to "501", "flow" to "1.6", "max_speed" to "0", "fan_max" to "101")) {
            val h = harness()
            h.type(id, text)
            assertNotNull(h.row(id).error, "$id $text")
            assertFalse(h.state().canSave, "$id $text")
        }
        for ((id, text) in listOf("shrink_xy" to "49", "shrink_z" to "151", "ramming" to "201", "chamber_target" to "101", "pa" to "2.5")) {
            val h = harness(overrides = mapOf("enable_pressure_advance" to "1", "activate_chamber_temp_control" to "1")).advanced()
            h.type(id, text)
            assertNotNull(h.row(id).error, "$id $text")
        }
        assertEquals(Strings.EDIT_ERR_NUMBER, harness().type("flow", "abc").row("flow").error)
        // Greyed rows (enabledWhen false) are not validated: an out of range stored value does not block Save.
        val h = harness(overrides = mapOf("pressure_advance" to "9", "enable_pressure_advance" to "0")).advanced()
        assertFalse(h.rows().any { it.id == "pa" }, "hidden while pressure advance is off")
        h.type("flow", "1.1")
        assertTrue(h.state().canSave)
        h.act { toggled(it, "pa_enable", true) }
        assertTrue(h.row("pa").enabled)
        // The slow down rows follow the slow down toggle; the overhang rows follow the overhang fan toggle.
        val c = harness().advanced()
        assertTrue(c.row("keep_outer").enabled && c.row("slow_min_speed").enabled)
        c.act { toggled(it, "slow_down", false) }
        assertFalse(c.rows().any { it.id == "keep_outer" || it.id == "slow_min_speed" })
        c.act { toggled(it, "overhang_fan", false) }
        assertFalse(c.rows().any { it.id == "overhang_threshold" })
        assertFalse(c.rows().any { it.id == "overhang_speed" })
        // A missing toggle key counts as the toggle default (on): the dependent rows stay enabled.
        val missing = harness(custom = true, base = filamentBase - "slow_down_for_layer_cooling" - "enable_overhang_bridge_fan").advanced()
        assertTrue(missing.row("keep_outer").enabled && missing.row("slow_min_speed").enabled)
        assertTrue(missing.row("overhang_threshold").enabled && missing.row("overhang_speed").enabled)
        // Decimal comma input.
        val comma = EditorHarness(session = filamentSession(), schema = FilamentSchema.compiled(PLATE), separator = ',')
        comma.type("flow", "0,95")
        assertEquals("0.95", comma.raw("filament_flow_ratio"))
        assertEquals("0,95", comma.row("flow").value)
    }

    @Test
    fun `AC16 colour is a swatch row stored as hex`() {
        val h = harness()
        val row = h.row("colour")
        assertEquals(RowKind.Colour, row.kind)
        assertEquals("#FF9A4D", row.swatchHex, "no colour stored: the row shows the PLA type colour")
        assertEquals("#FF9A4D", row.value)
        assertFalse(row.unsaved)
        assertFalse(row.fromLibrary)
        assertEquals(quoted(""), h.raw("default_filament_colour"), "showing the fallback stores nothing")
        assertEquals("#3D8BFF", harness(overrides = mapOf("filament_type" to "PETG")).row("colour").swatchHex)
        assertEquals("#F2F2F0", harness(overrides = mapOf("filament_type" to quoted("ASA"))).row("colour").swatchHex)
        h.act { colourPicked(it, "colour", "#3d8bff") }
        assertEquals("#3D8BFF", h.raw("default_filament_colour"), "a colour needs no quotes")
        assertEquals("#3D8BFF", h.row("colour").swatchHex)
        assertNull(h.row("colour").error)
        h.act { colourPicked(it, "colour", "3D8BFF") }
        assertNotNull(h.row("colour").error, "6 hex digits with a hash")
        assertEquals("#3D8BFF", h.raw("default_filament_colour"), "the invalid text is not stored")
        assertTrue(harness(overrides = mapOf("default_filament_colour" to "#FF9A4D")).row("colour").swatchHex == "#FF9A4D")
        // Case only is no change.
        val same = harness(overrides = mapOf("default_filament_colour" to "#ff9a4d"))
        same.act { colourPicked(it, "colour", "#FF9A4D") }
        assertEquals("#ff9a4d", same.raw("default_filament_colour"))
    }

    @Test
    fun `AC17 the type picker is searchable with 15 types and one line descriptions an unlisted type is read only`() {
        val h = harness(custom = true)
        val row = h.row("type")
        assertTrue(row.searchable)
        assertEquals(15, row.options.size)
        assertEquals(15, row.options.mapNotNull { it.description }.size)
        assertEquals("PLA", row.selectedOptionId)
        h.act { pickerOpened(it, "type") }
        assertEquals(15, h.state().picker!!.options.size)
        h.act { pickerQueryChanged(it, "carbon") }
        assertEquals(listOf("PC", "PLA-CF", "PETG-CF"), h.state().picker!!.options.map { it.id }, "matches the descriptions too (polycarbonate)")
        h.act { optionPicked(it, "PETG") }
        assertEquals("PETG", h.raw("filament_type"))
        // AC14: a raw value outside the list is shown as it is, not editable.
        val other = harness(base = filamentBase + ("filament_type" to "PLA-AERO"))
        val unlisted = other.row("type")
        assertEquals("PLA-AERO", unlisted.value)
        assertNull(unlisted.selectedOptionId)
        assertTrue(unlisted.readOnly, "library filaments stay read only")
        // A custom filament shows the raw value but lets the user pick a listed type.
        val customOther = harness(custom = true, base = filamentBase + ("filament_type" to "PLA-AERO"))
        assertEquals("PLA-AERO", customOther.row("type").value)
        assertNull(customOther.row("type").selectedOptionId)
        assertFalse(customOther.row("type").readOnly)
        customOther.act { pickerOpened(it, "type") }
        assertNotNull(customOther.state().picker)
        assertEquals("PLA-AERO", customOther.raw("filament_type"))
        assertFalse(customOther.state().canSave, "nothing changed")
        customOther.act { optionPicked(it, "TPU") }
        assertEquals("TPU", customOther.raw("filament_type"))
        assertEquals("TPU", customOther.row("type").selectedOptionId)
        assertTrue(customOther.state().canSave)
        // "Other" stores the literal id.
        val pickOther = harness(custom = true)
        pickOther.act { pickerOpened(it, "type") }
        pickOther.act { optionPicked(it, "Other") }
        assertEquals("Other", pickOther.raw("filament_type"))
        assertEquals("Other", pickOther.row("type").value)
    }

    @Test
    fun `AC18 overhang threshold is a pick of Orca's six options and no 100 percent`() {
        val h = harness().advanced()
        val row = h.row("overhang_threshold")
        assertEquals(RowKind.Pick, row.kind)
        assertEquals(listOf("0%", "10%", "25%", "50%", "75%", "95%"), row.options.map { it.id })
        assertFalse(row.options.any { it.id.startsWith("100") })
        assertEquals("95%", row.selectedOptionId)
        assertEquals("95 %", row.value)
        h.act { optionChosen(it, "overhang_threshold", "50%") }
        assertEquals("50%", h.raw("overhang_fan_threshold"))
        assertTrue(h.row("overhang_threshold").fromLibrary)
        // A multi extruder raw keeps the other items.
        val multi = harness(overrides = mapOf("overhang_fan_threshold" to "95%,95%")).advanced()
        multi.act { optionChosen(it, "overhang_threshold", "25%") }
        assertEquals("25%,95%", multi.raw("overhang_fan_threshold"))
    }

    @Test
    fun `AC19 G-code fields carry placeholder chips and the info groups of real Orca placeholders`() {
        val h = harness().advanced()
        val schema = FilamentSchema.default
        fun gcode(id: String) = schema.fieldsById.getValue(id) as Field.Gcode
        assertEquals(
            listOf("[nozzle_temperature_initial_layer]", "[nozzle_temperature]", "[bed_temperature_initial_layer_single]", "[pressure_advance]", "{filament_type[filament_extruder_id]}", "[filament_extruder_id]"),
            gcode("gcode_start").placeholders.map { it.insert },
        )
        assertEquals(listOf("{extrusion_role}", "{last_extrusion_role}", "[layer_num]", "[layer_z]"), gcode("gcode_role").placeholders.map { it.insert })
        assertEquals(listOf("{filament_type[filament_extruder_id]}", "[layer_num]", "[max_layer_z]"), gcode("gcode_end").placeholders.map { it.insert })
        assertEquals(InfoGroups.FILAMENT_START_END, gcode("gcode_start").infoGroupsId)
        assertEquals(InfoGroups.FILAMENT_ROLE, gcode("gcode_role").infoGroupsId)
        assertEquals(InfoGroups.FILAMENT_START_END, gcode("gcode_end").infoGroupsId)
        assertEquals(listOf("Temperatures", "Layers", "Filament", "Conditionals"), InfoGroups.groups(InfoGroups.FILAMENT_START_END).map { it.title })
        assertEquals(listOf("Layers", "Extrusion roles", "Conditionals"), InfoGroups.groups(InfoGroups.FILAMENT_ROLE).map { it.title })
        for (id in listOf(InfoGroups.FILAMENT_START_END, InfoGroups.FILAMENT_ROLE)) {
            assertEquals(1, InfoGroups.groups(id).last().items.size)
            assertTrue(InfoGroups.groups(id).last().items.single().insert.startsWith("{if "))
        }
        // The editor shows the real text (newlines unescaped), chips and info groups.
        h.act { gcodeEditRequested(it, "gcode_start") }
        val g = h.state().gcode!!
        assertEquals("; filament start\nM104 S[nozzle_temperature]", g.initialText)
        assertEquals(6, g.chips.size)
        h.act { gcodeInfoToggled(it) }
        assertEquals(4, h.state().gcode!!.infoGroups.size)
        val role = harness().advanced()
        role.act { gcodeEditRequested(it, "gcode_role") }
        role.act { gcodeInfoToggled(it) }
        assertEquals(3, role.state().gcode!!.infoGroups.size)
        // Saving stores the Orca `Strings` form: quoted, newline escaped, one line.
        h.act { gcodeChanged(it, "M104 S0\nM117 hi") }.act { gcodeSaved(it) }
        assertEquals("\"M104 S0\\nM117 hi\"", h.raw("filament_start_gcode"))
        assertEquals(listOf("M104 S0\nM117 hi"), ValueSerializer.unescapeStrings(h.raw("filament_start_gcode")!!))
        // Notes use the same editor without chips.
        h.act { gcodeEditRequested(it, "filament_notes") }
        assertEquals(emptyList(), h.state().gcode!!.chips)
        h.act { gcodeChanged(it, "Dry 4 h at 65 °C") }.act { gcodeSaved(it) }
        assertEquals("\"Dry 4 h at 65 °C\"", h.raw("filament_notes"))
        assertEquals("1 line", h.state().menu.first { it.id == "notes" }.summary.plain())
    }

    @Test
    fun `Percent shrink and vector items keep the other extruders`() {
        val h = harness().advanced()
        h.type("shrink_xy", "99.5")
        assertEquals("99.5%", h.raw("filament_shrink"))
        val multi = harness(overrides = mapOf("nozzle_temperature" to "220,230"), plate = PLATE)
        multi.type("nozzle_other", "225")
        assertEquals("225,230", multi.raw("nozzle_temperature"))
        // Strings codec: other items are kept, quoting follows Orca.
        val codec = StringsItem(index = 0, inner = Scalar(type = OrcaType.Strings, default = Value.Text("")))
        assertEquals("\"a b\";c", codec.encode(Value.Text("a b"), "x;c"))
        assertEquals(Value.Text("Bambu Lab"), codec.decode("\"Bambu Lab\";x"))
        assertEquals(Value.Text(""), codec.decode(null))
        assertEquals("\"\"", codec.encode(Value.Text(""), null))
        assertEquals("keep;me", codec.encode(Value.Text("keep"), "keep;me"))
    }

    @Test
    fun `StringsItem keeps separators quotes backslashes tabs and newlines inside elements`() {
        val codec = StringsItem(index = 0, inner = Scalar(type = OrcaType.Strings, default = Value.Text("")))
        for (element in listOf("a;b", "a\"b", "a\\b", "a\tb", "a\nb", "a;\"b\\\tc\nd", "plain", "two words")) {
            val raw = codec.encode(Value.Text(element), null)
            assertEquals(listOf(element), ValueSerializer.unescapeStrings(raw), element)
            assertEquals(Value.Text(element), codec.decode(raw), element)
            assertEquals(raw, codec.encode(codec.decode(raw), raw), "round trip: $element")
        }
        // Multi item lists: only item 0 changes, the other items keep their text.
        val multi = "\"a;b\";c"
        assertEquals(Value.Text("a;b"), codec.decode(multi))
        assertEquals(Value.Text("c"), StringsItem(index = 1, inner = Scalar(type = OrcaType.Strings, default = Value.Text(""))).decode(multi))
        assertEquals(multi, codec.encode(codec.decode(multi), multi))
        assertEquals("\"x;y\";c", codec.encode(Value.Text("x;y"), multi))
        assertEquals("\"x\\\"y\";\"c d\"", codec.encode(Value.Text("x\"y"), "a;\"c d\""))
        // Empty elements of a multi extruder list stay as Orca wrote them.
        assertEquals(";;", codec.encode(codec.decode(";;"), ";;"))
    }

    @Test
    fun `codec problems Strings keys need StringsItem and StringsItem only fits Strings keys`() {
        val scalar = Scalar(type = OrcaType.Strings, default = Value.Text(""))
        val strings = StringsItem(index = 0, inner = scalar)
        fun problems(key: String, codec: de.crysxd.pocketknife.settings.schema.Codec) = CS.problems(
            de.crysxd.pocketknife.settings.schema.schema(de.crysxd.pocketknife.settings.schema.Kind.Filament, de.crysxd.pocketknife.settings.schema.Navigation.Pages) {
                tab(id = "t", title = "T", icon = de.crysxd.pocketknife.settings.schema.SectionIcon.Filament) {
                    text(id = "x", key = key, label = "X", codec = codec)
                }
            },
        )
        assertEquals(emptyList(), problems("filament_vendor", strings))
        assertTrue(problems("filament_vendor", scalar).any { "StringsItem" in it })
        assertTrue(problems("filament_vendor", VectorItem(index = 0, inner = scalar)).isNotEmpty(), "no VectorItem on Strings")
        assertTrue(problems("filament_vendor", VectorItem(index = 0, inner = strings)).isNotEmpty())
        assertTrue(problems("nozzle_temperature", StringsItem(index = 0, inner = Scalar(type = OrcaType.Ints, default = Value.Num(0.0)))).isNotEmpty(), "StringsItem on a non Strings key")
    }

    /**
     * Per-key placeholder sets of Orca 2.5 `PrintConfig.cpp` (`s_CustomGcodeSpecificPlaceholders`, lines ~13619-13637), copied as data.
     * Besides these, any config key of the placeholder parser is valid (listed in [generalKeys], all set by GCode.cpp or plain options).
     */
    private val specificPlaceholders: Map<String, Set<String>> = mapOf(
        "filament_start_gcode" to setOf(
            "layer_num", "layer_z", "max_layer_z", "filament_extruder_id", "current_filament_id", "current_extruder_id", "current_nozzle_id",
            "nozzle_diameter_at_nozzle_id", "nozzle_volume_types", "retraction_distance_when_cut", "long_retraction_when_cut",
            "temperature", "nozzle_temperature", "first_layer_temperature", "nozzle_temperature_initial_layer",
        ),
        "filament_end_gcode" to setOf(
            "layer_num", "layer_z", "max_layer_z", "filament_extruder_id", "current_filament_id", "current_extruder_id", "current_nozzle_id",
            "nozzle_diameter_at_nozzle_id", "nozzle_volume_types", "retraction_distance_when_cut", "long_retraction_when_cut",
            "temperature", "nozzle_temperature", "first_layer_temperature", "nozzle_temperature_initial_layer",
        ),
        "filament_change_extrusion_role_gcode" to setOf("layer_num", "layer_z", "extrusion_role", "last_extrusion_role"),
    )
    private val generalKeys = setOf("bed_temperature_initial_layer_single", "pressure_advance", "filament_type", "first_layer_height")
    private val expressionWords = setOf("if", "elif", "else", "endif")

    private fun names(insert: String): Set<String> =
        Regex("[A-Za-z_][A-Za-z0-9_]*").findAll(insert.replace(Regex("\"[^\"]*\""), "")).map { it.value }.filter { it !in expressionWords }.toSet()

    @Test
    fun `every chip and info item of each G-code field is a real placeholder of that key`() {
        val schema = FilamentSchema.default
        for ((key, allowedSpecific) in specificPlaceholders) {
            val field = schema.fields.first { it.key == key } as Field.Gcode
            val inserts = field.placeholders.map { it.insert } + InfoGroups.groups(field.infoGroupsId).flatMap { g -> g.items.map { it.insert } }
            assertTrue(inserts.isNotEmpty(), key)
            val allowed = allowedSpecific + generalKeys
            for (insert in inserts) assertTrue(names(insert).all { it in allowed }, "$key: $insert uses ${names(insert) - allowed}")
        }
        // The role-only and start/end-only names do not leak into the other fields.
        for (key in listOf("filament_start_gcode", "filament_end_gcode")) {
            val field = schema.fields.first { it.key == key } as Field.Gcode
            val all = (field.placeholders.map { it.insert } + InfoGroups.groups(field.infoGroupsId).flatMap { g -> g.items.map { it.insert } }).flatMap { names(it) }
            assertFalse("extrusion_role" in all || "last_extrusion_role" in all, key)
        }
        val role = schema.fields.first { it.key == "filament_change_extrusion_role_gcode" } as Field.Gcode
        val roleNames = (role.placeholders.map { it.insert } + InfoGroups.groups(role.infoGroupsId).flatMap { g -> g.items.map { it.insert } }).flatMap { names(it) }
        assertFalse("max_layer_z" in roleNames || "filament_extruder_id" in roleNames)
        assertTrue("extrusion_role" in roleNames && "last_extrusion_role" in roleNames)
    }

    @Test
    fun `start role and end G-code save the quoted Strings form`() {
        val h = harness().advanced()
        for ((id, key) in listOf("gcode_start" to "filament_start_gcode", "gcode_role" to "filament_change_extrusion_role_gcode", "gcode_end" to "filament_end_gcode")) {
            h.act { gcodeEditRequested(it, id) }
            h.act { gcodeChanged(it, "; $id\nM117 \"hi\";x") }.act { gcodeSaved(it) }
            assertEquals(listOf("; $id\nM117 \"hi\";x"), ValueSerializer.unescapeStrings(h.raw(key)!!), key)
            assertEquals("\"; $id\\nM117 \\\"hi\\\";x\"", h.raw(key), key)
        }
    }

    @Test
    fun `every filament field round trips real library presets byte for byte`() {
        val library = realLibrary()
        val refs = listOf(
            LibraryRef(LibraryKind.Filament, "BBL", "Bambu PLA Basic @BBL P2S"),
            LibraryRef(LibraryKind.Filament, "BBL", "Bambu ABS-GF @BBL A1"),
            LibraryRef(LibraryKind.Filament, "BBL", "Bambu TPU for AMS @BBL A1"),
            LibraryRef(LibraryKind.Filament, "BBL", "Bambu PLA Aero @BBL A1"),
            LibraryRef(LibraryKind.Filament, "Anker", "Generic PETG @Anker"),
            LibraryRef(LibraryKind.Filament, "Anycubic", "Anycubic TPU 95A @Anycubic Kobra S1 Max 0.4 nozzle"),
            LibraryRef(LibraryKind.Filament, "Artillery", "Artillery PLA Basic"),
        )
        var checked = 0
        for (ref in refs) {
            val values = library.resolve(ref).getOrThrow()
            for (field in FilamentSchema.default.fields) {
                val key = field.key ?: continue
                val codec = field.codec ?: continue
                val raw = values[key] ?: continue
                assertEquals(raw, codec.encode(codec.decode(raw), raw), "${ref.name}: $key")
                checked++
            }
        }
        assertTrue(checked > 200, "checked $checked values")
    }
}
