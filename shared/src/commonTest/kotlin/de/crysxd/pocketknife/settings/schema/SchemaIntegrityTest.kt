package de.crysxd.pocketknife.settings.schema

import de.crysxd.pocketknife.settings.demo.DemoSchema
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private fun float(default: Double = 0.0) = Scalar(type = OrcaType.Float, default = Value.Num(default))

private fun problems(block: TabBuilder.() -> Unit): List<String> =
    CompiledSchema.problems(schema(Kind.Print) { tab(id = "t", title = "T", block = block) })

private fun List<String>.has(part: String) = any { part in it }

class SchemaIntegrityTest {
    @Test
    fun `the demo schema is clean and indexes its fields`() {
        assertEquals(emptyList(), CompiledSchema.problems(DemoSchema.schema))
        val c = DemoSchema.compiled
        assertEquals("bed", c.tabOf(c.fieldsById.getValue("bed_w")).id)
        assertEquals("size", c.groupOf(c.fieldsById.getValue("bed_w")).id)
        assertEquals(4, c.fieldsByKey.getValue("printable_area").size)
        assertEquals(setOf("brim_type"), c.conditionKeys(c.fieldsById.getValue("brim_width")))
        assertTrue(c.hasAdvanced)
    }

    @Test
    fun `the filament schema is clean for every plate`() {
        for (plate in listOf(null) + de.crysxd.pocketknife.settings.filament.FilamentSchema.plates.map { it.id }) {
            assertEquals(emptyList(), CompiledSchema.problems(de.crysxd.pocketknife.settings.filament.FilamentSchema.build(plate)), plate.toString())
        }
        val c = de.crysxd.pocketknife.settings.filament.FilamentSchema.default
        assertEquals(Kind.Filament, c.schema.kind)
        assertEquals(Navigation.Pages, c.schema.navigation)
        assertEquals(setOf("enable_pressure_advance"), c.conditionKeys(c.fieldsById.getValue("pa")))
        assertTrue(c.fieldsById.getValue("ironing_fan").let { it is Field.Number && it.autoSentinel == -1.0 })
    }

    @Test
    fun `AC18 duplicate ids and min above max and missing unit and label and options`() {
        val p = problems {
            number(id = "a", key = "layer_height", label = "A", codec = float(), unit = "mm")
            number(id = "a", key = "layer_height", label = "B", codec = float(), unit = "mm")
            number(id = "b", key = "layer_height", label = "B", codec = float(), unit = "mm", min = 2.0, max = 1.0)
            number(id = "c", key = "layer_height", label = "C", codec = float())
            number(id = "d", key = "layer_height", label = " ", codec = float(), unit = "")
            pick(id = "e", key = "gcode_flavor", label = "E", codec = EnumPick(setOf("x"), Value.Choice("x")), options = emptyList())
        }
        assertTrue(p.has("duplicate field id 'a'"), p.toString())
        assertTrue(p.has("min 2.0 > max 1.0"), p.toString())
        assertTrue(p.has("field 'c': Number without unit"), p.toString())
        assertTrue(p.has("field 'd' has no label"), p.toString())
        assertTrue(p.has("Pick without options"), p.toString())
        // unit = "" set explicitly is fine.
        assertEquals(emptyList(), problems { number(id = "ok", key = "layer_height", label = "OK", codec = float(), unit = "") })
    }

    @Test
    fun `AC18 conditions need known keys and may not form cycles`() {
        val unknown = problems {
            number(id = "a", key = "layer_height", label = "A", codec = float(), unit = "mm", visibleWhen = Condition.Eq(key = "not_a_key", raw = "1"))
        }
        assertTrue(unknown.has("unknown key 'not_a_key'"), unknown.toString())
        val cycle = problems {
            number(id = "a", key = "layer_height", label = "A", codec = float(), unit = "mm", visibleWhen = Condition.Gt(key = "brim_width", n = 0.0))
            number(id = "b", key = "brim_width", label = "B", codec = float(), unit = "mm", enabledWhen = Condition.Gt(key = "layer_height", n = 0.0))
        }
        assertTrue(cycle.has("condition cycle: a -> b -> a"), cycle.toString())
        assertFailsWith<SchemaException> {
            CompiledSchema(schema(Kind.Print) { tab(id = "t", title = "T") { number(id = "x", key = "layer_height", label = "X", codec = float()) } })
        }
    }

    @Test
    fun `AC20 every key exists in the engine option set`() {
        val p = problems { number(id = "a", key = "made_up_key", label = "A", codec = float(), unit = "mm") }
        assertTrue(p.has("'made_up_key' is not an engine option"), p.toString())
    }

    @Test
    fun `codec has to match the Orca type`() {
        val p = problems {
            number(id = "a", key = "nozzle_diameter", label = "A", codec = float(), unit = "mm") // Floats needs VectorItem
            number(id = "b", key = "line_width", label = "B", codec = float(), unit = "mm") // FloatOrPercent
            number(id = "c", key = "sparse_infill_density", label = "C", codec = float(), unit = "%") // Percent
            number(id = "d", key = "printable_area", label = "D", codec = float(), unit = "mm") // Points
            pick(id = "e", key = "gcode_flavor", label = "E", codec = Scalar(OrcaType.Enum, Value.Choice("x")), options = listOf(Option("x", "X", null)))
            number(id = "f", key = "layer_height", label = "F", codec = VectorItem(0, float()), unit = "mm") // scalar with VectorItem
        }
        for (id in listOf("a", "b", "c", "d", "e", "f")) assertTrue(p.has("field '$id'"), "$id: $p")
        val good = problems {
            number(id = "a", key = "nozzle_diameter", label = "A", codec = VectorItem(0, float()), unit = "mm")
            number(id = "b", key = "line_width", label = "B", codec = FloatOrPercent(ratioOver = "nozzle_diameter"), unit = "mm")
            number(id = "c", key = "sparse_infill_density", label = "C", codec = Percent(), unit = "%")
            number(id = "d", key = "printable_area", label = "D", codec = RectPart(RectSide.Width), unit = "mm")
            areas(id = "e", key = "bed_exclude_area", label = "E", codec = AreaList())
            number(id = "f", key = "ironing_fan_speed", label = "F", codec = Auto(-1.0, VectorItem(0, Scalar(OrcaType.Int, Value.Num(-1.0)))), unit = "%")
        }
        assertEquals(emptyList(), good)
    }
}
