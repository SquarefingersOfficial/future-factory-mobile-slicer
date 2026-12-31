package de.crysxd.pocketknife.settings.schema

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun facts(
    source: ProfileSource = ProfileSource.Library,
    nozzle: Double? = null,
    extra: Map<String, String> = emptyMap(),
) = ProfileFacts(source = source, nozzleDiameter = nozzle, activePlate = null, extra = extra)

private fun reader(draft: Map<String, String>, facts: ProfileFacts = facts()) = DraftReader(draft = draft, facts = facts)

class ConditionTest {
    private val draft = mapOf(
        "sparse_infill_density" to "15%",
        "brim_type" to "no_brim",
        "enable_support" to "1",
        "machine_max_speed_x" to "500,200",
    )

    @Test
    fun `AC18 Eq compares raw text and missing key is false`() {
        val r = reader(draft)
        assertTrue(Condition.Eq(key = "brim_type", raw = "no_brim").eval(r))
        assertFalse(Condition.Eq(key = "brim_type", raw = "outer_only").eval(r))
        assertFalse(Condition.Eq(key = "nope", raw = "x").eval(r))
    }

    @Test
    fun `AC18 Gt uses typed numbers`() {
        val r = reader(draft)
        assertTrue(Condition.Gt(key = "sparse_infill_density", n = 0.0).eval(r))
        assertFalse(Condition.Gt(key = "sparse_infill_density", n = 15.0).eval(r))
        assertTrue(Condition.Gt(key = "machine_max_speed_x", n = 499.0).eval(r))
        assertFalse(Condition.Gt(key = "missing", n = -1.0).eval(r))
    }

    @Test
    fun `AC18 Not And Or compose`() {
        val r = reader(draft)
        val yes = Condition.Eq(key = "enable_support", raw = "1")
        val no = Condition.Eq(key = "enable_support", raw = "0")
        assertTrue(Condition.Not(no).eval(r))
        assertTrue(Condition.And(listOf(yes, Condition.Not(no))).eval(r))
        assertFalse(Condition.And(listOf(yes, no)).eval(r))
        assertTrue(Condition.Or(listOf(no, yes)).eval(r))
        assertFalse(Condition.Or(listOf(no, no)).eval(r))
        assertTrue(Condition.And(emptyList()).eval(r))
        assertFalse(Condition.Or(emptyList()).eval(r))
    }

    @Test
    fun `AC18 Fact reads profile source`() {
        val library = reader(draft, facts(ProfileSource.Library))
        val custom = reader(draft, facts(ProfileSource.Custom))
        assertTrue(Condition.Fact(FactId.LibraryProfile).eval(library))
        assertFalse(Condition.Fact(FactId.LibraryProfile).eval(custom))
        assertTrue(Condition.Fact(FactId.CustomProfile).eval(custom))
    }

    @Test
    fun `Rule returns warning text or null`() {
        val rule = Rule { r -> if (r.bool("enable_support") == true) "Support on" else null }
        assertEquals("Support on", rule.check(reader(draft)))
        assertNull(rule.check(reader(mapOf("enable_support" to "0"))))
    }
}

class DraftReaderTest {
    @Test
    fun `typed reads per Orca type family`() {
        val r = reader(
            mapOf(
                "layer_height" to "0.2", // float
                "machine_max_speed_x" to "500,200", // floats
                "bottom_shell_layers" to "3", // int
                "fan_max_speed" to "100,80", // floats / ints family
                "accel_to_decel_factor" to "50%", // percent
                "retract_before_wipe" to "70%,80%", // percents
                "bridge_line_width" to "105%", // floatOrPercent
                "outer_wall_line_width" to "0.42", // floatOrPercent mm
                "bridge_acceleration" to "50%,1000", // floatsOrPercents
                "enable_support" to "1", // bool
                "activate_air_filtration" to "0,1", // bools
                "gcode_flavor" to "klipper", // enum
                "extruder_type" to "Direct Drive,Bowden", // enums
                "printer_model" to "My, Printer", // string (no split)
                "filament_ironing_flow" to "nil", // percents nil
            ),
        )
        assertEquals(0.2, r.number("layer_height"))
        assertEquals(500.0, r.number("machine_max_speed_x"))
        assertEquals(3.0, r.number("bottom_shell_layers"))
        assertEquals(50.0, r.number("accel_to_decel_factor"))
        assertEquals(70.0, r.number("retract_before_wipe"))
        assertEquals(105.0, r.number("bridge_line_width"))
        assertEquals(0.42, r.number("outer_wall_line_width"))
        assertEquals(50.0, r.number("bridge_acceleration"))
        assertTrue(r.isPercent("bridge_line_width"))
        assertTrue(r.isPercent("bridge_acceleration"))
        assertFalse(r.isPercent("outer_wall_line_width"))
        assertEquals(true, r.bool("enable_support"))
        assertEquals(false, r.bool("activate_air_filtration"))
        assertNull(r.bool("gcode_flavor"))
        assertEquals("klipper", r.text("gcode_flavor"))
        assertEquals("Direct Drive", r.text("extruder_type"))
        assertEquals("My, Printer", r.text("printer_model"))
        assertNull(r.number("filament_ironing_flow"))
        assertNull(r.number("missing_key"))
        assertNull(r.bool("missing_key"))
        assertNull(r.text("missing_key"))
    }

    @Test
    fun `ratioBase for every distinct ratio_over key`() {
        val overs = OrcaKeys.ratioOver.values.toSet()
        assertTrue(overs.size >= 14, "expected the 14 ratio_over bases of Orca 2.5, got ${overs.size}")
        OrcaKeys.ratioOver.forEach { (key, over) ->
            // draft hit (plural bases read item 0)
            assertEquals(2.0, reader(mapOf(over to "2")).ratioBase(key), "draft hit $key over $over")
            if (OrcaKeys.types[over] == OrcaType.Floats) {
                assertEquals(2.0, reader(mapOf(over to "2,9")).ratioBase(key), "plural draft $key over $over")
            }
            // draft wins over facts
            assertEquals(2.0, reader(mapOf(over to "2"), facts(extra = mapOf(over to "7"))).ratioBase(key))
            // facts hit
            assertEquals(3.0, reader(emptyMap(), facts(extra = mapOf(over to "3"))).ratioBase(key), "facts hit $key over $over")
            // missing and zero
            assertNull(reader(emptyMap()).ratioBase(key), "missing $key over $over")
            assertNull(reader(mapOf(over to "0")).ratioBase(key), "zero $key over $over")
        }
        assertNull(reader(mapOf("layer_height" to "0.2")).ratioBase("layer_height"), "key without ratio_over")
    }

    @Test
    fun `ratioBase resolves percent of percent`() {
        // bridge_acceleration over outer_wall_acceleration, which itself is relative to default_acceleration
        val chainKey = OrcaKeys.ratioOver.entries.first { (_, over) -> OrcaKeys.ratioOver.containsKey(over) }
        val mid = chainKey.value
        val top = OrcaKeys.ratioOver.getValue(mid)
        assertEquals(2.0, reader(mapOf(mid to "50%", top to "4")).ratioBase(chainKey.key))
        assertEquals(1.0, reader(mapOf(mid to "50%"), facts(extra = mapOf(top to "2"))).ratioBase(chainKey.key))
        assertNull(reader(mapOf(mid to "50%")).ratioBase(chainKey.key), "percent base without its own base")
        assertNull(reader(mapOf(mid to "50%", top to "0")).ratioBase(chainKey.key))
    }

    @Test
    fun `ratioBase falls back to nozzle diameter fact and caps depth`() {
        assertEquals(0.4, reader(emptyMap(), facts(nozzle = 0.4)).ratioBase("bridge_line_width"))
        assertEquals(0.6, reader(mapOf("nozzle_diameter" to "0.6"), facts(nozzle = 0.4)).ratioBase("bridge_line_width"))
        assertNull(reader(emptyMap(), facts(nozzle = 0.0)).ratioBase("bridge_line_width"))
        // line widths relative to a percent base chain: 100% of 100% of ... stays finite and terminates
        val r = reader(mapOf("outer_wall_acceleration" to "100%", "default_acceleration" to "100%", "nozzle_diameter" to "100%"))
        assertNull(r.ratioBase("bridge_acceleration"))
    }
}

class OrcaKeysTest {
    @Test
    fun `OrcaKeys knows common types`() {
        assertEquals(OrcaType.Float, OrcaKeys.types["layer_height"])
        assertEquals(OrcaType.Points, OrcaKeys.types["printable_area"])
        assertEquals(OrcaType.Points, OrcaKeys.types["bed_exclude_area"])
        assertEquals(OrcaType.Floats, OrcaKeys.types["machine_max_speed_x"])
        assertEquals(OrcaType.FloatOrPercent, OrcaKeys.types["outer_wall_line_width"])
        assertEquals(OrcaType.Enum, OrcaKeys.types["gcode_flavor"])
    }

    @Test
    fun `OrcaKeys key sets match options json lists`() {
        assertEquals(882, OrcaKeys.types.size)
        assertEquals(394, OrcaKeys.printKeys.size)
        assertEquals(208, OrcaKeys.printerKeys.size) // options.json lists 219 with 11 duplicates
        assertEquals(152, OrcaKeys.filamentKeys.size)
        val all = OrcaKeys.printKeys + OrcaKeys.printerKeys + OrcaKeys.filamentKeys
        assertTrue(all.all { it in OrcaKeys.types }, "every preset key has a type")
        assertEquals(36, OrcaKeys.ratioOver.size)
        assertTrue(OrcaKeys.ratioOver.keys.all { it in OrcaKeys.types })
    }
}
