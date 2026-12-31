package de.crysxd.pocketknife.profiles.library

import de.crysxd.pocketknife.settings.schema.OrcaType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class ValueSerializerTest {
    private fun s(type: OrcaType, vararg v: String, key: String = "") =
        ValueSerializer.serialize(type, JsonArray(v.map { JsonPrimitive(it) }), key)

    private fun scalar(type: OrcaType, v: String, key: String = "") = ValueSerializer.serialize(type, JsonPrimitive(v), key)

    @Test
    fun `Float family drops trailing zeros and keeps nil`() {
        assertEquals("90", scalar(OrcaType.Float, "90.0"))
        assertEquals("0.1", scalar(OrcaType.Float, "0.10"))
        assertEquals("0.123457", scalar(OrcaType.Float, "0.1234567"))
        assertEquals("1e-05", scalar(OrcaType.Float, "0.00001"))
        assertEquals("1e+06", scalar(OrcaType.Float, "1000000"))
        assertEquals("123456", scalar(OrcaType.Float, "123456"))
        assertEquals("0.8,0.8,nil", s(OrcaType.Floats, "0.80", "0.8", "nil"))
        assertEquals("0", ValueSerializer.serialize(OrcaType.Floats, JsonArray(emptyList())))
    }

    @Test
    fun `Numbers round like printf on the exact double not on the shortest digits - full check`() {
        assertEquals("110.585", scalar(OrcaType.Float, "110.5855")) // the double is just below 110.5855
        assertEquals("134.486", scalar(OrcaType.Float, "134.4863"))
        assertEquals("1.00001", scalar(OrcaType.Float, "1.000005")) // the double is just above
        assertEquals("1.23456e+06", scalar(OrcaType.Float, "1234565")) // exact tie of an integer: round half to even
        assertEquals("1.23458e+06", scalar(OrcaType.Float, "1234575"))
    }

    @Test
    fun `String unescapes then escapes like Orca - full check`() {
        assertEquals("a\\nb", scalar(OrcaType.String, "a\\nb")) // JSON text backslash n: unescaped to a newline, escaped again
        assertEquals("a\\\\b", scalar(OrcaType.String, "a\\\\b")) // two backslashes: one backslash, escaped again
        assertEquals("axb", scalar(OrcaType.String, "a\\xb")) // a lone escape drops the backslash
        assertEquals("a\\\\", scalar(OrcaType.String, "a\\")) // trailing backslash: deserialize fails, value kept (escaped)
    }

    @Test
    fun `Points read like Orca - full check`() {
        assertEquals("-20x0,10x0", s(OrcaType.Points, "-20", "10"))
        assertEquals("0x0,16x0,16x13", s(OrcaType.Points, "0x0, 16x0, 16x13"))
        assertEquals("135x0,-0x-135", s(OrcaType.Points, "135.0000x0.0000", "-0.0000x-135.0000"))
        assertEquals("0x0", s(OrcaType.Points, "0X0"))
    }

    @Test
    fun `FloatOrPercent reads the leading number and any percent sign - full check`() {
        assertEquals("2", scalar(OrcaType.FloatOrPercent, "2,5"))
        assertEquals("2%", scalar(OrcaType.FloatOrPercent, "2%,5"))
    }

    @Test
    fun `Int and Bool families`() {
        assertEquals("250", scalar(OrcaType.Int, "250"))
        assertEquals("1,0", s(OrcaType.Bools, "true", "0"))
        assertEquals("1", scalar(OrcaType.Bool, "1"))
        assertEquals("3,3", s(OrcaType.Ints, "3", "3"))
    }

    @Test
    fun `Percent family gets a percent sign`() {
        assertEquals("100%", scalar(OrcaType.Percent, "100"))
        assertEquals("70%,70%", s(OrcaType.Percents, "70%", "70"))
        assertEquals("15%", scalar(OrcaType.FloatOrPercent, "15%"))
        assertEquals("0.4", scalar(OrcaType.FloatOrPercent, "0.40"))
        assertEquals("50%,2", s(OrcaType.FloatsOrPercents, "50%", "2.0"))
    }

    @Test
    fun `Enum family passes the value and applies Orca legacy rewrites`() {
        assertEquals("rectilinear", scalar(OrcaType.Enum, "zig-zag", key = "support_ironing_pattern"))
        assertEquals("disabled", scalar(OrcaType.Enum, "0", key = "enable_arc_fitting"))
        assertEquals("enabled", scalar(OrcaType.Enum, "true", key = "enable_arc_fitting"))
        assertEquals("0", scalar(OrcaType.Int, "-1", key = "tree_support_wall_count"))
        assertEquals("Direct Drive,Bowden", s(OrcaType.Enums, "Direct Drive", "Bowden"))
    }

    @Test
    fun `Point family`() {
        assertEquals("0x0,200x0,200x200,0x200", s(OrcaType.Points, "0x0", "200x0", "200x200", "0x200"))
        assertEquals("0x0", s(OrcaType.Points, "0X0"))
        assertEquals("0.5x0.5", s(OrcaType.Points, "0.5x0.50"))
        assertEquals("0.5,0.5", scalar(OrcaType.Point, "0.5x0.5"))
        assertEquals("", ValueSerializer.serialize(OrcaType.Points, JsonArray(emptyList())))
    }

    @Test
    fun `String is escaped and Strings are quoted only when needed`() {
        assertEquals("a\\nb\\\"c\\\\", scalar(OrcaType.String, "a\nb\"c\\"))
        assertEquals("PLA", s(OrcaType.Strings, "PLA"))
        assertEquals("\"Bambu Lab\"", s(OrcaType.Strings, "Bambu Lab"))
        assertEquals("\"\"", s(OrcaType.Strings, ""))
        assertEquals("a;\"b c\"", s(OrcaType.Strings, "a", "b c"))
        assertEquals("\"; start\\n\"", s(OrcaType.Strings, "; start\n"))
    }

    @Test
    fun `string value for a vector key splits like Orca deserialize`() {
        assertEquals("1,2", scalar(OrcaType.Floats, "1.0, 2"))
        assertEquals("a;\"b c\"", scalar(OrcaType.Strings, "a;\"b c\""))
    }

    @Test
    fun `scalar key given an array is comma joined`() {
        assertEquals("96x96,300x300", ValueSerializer.serialize(OrcaType.String, JsonArray(listOf(JsonPrimitive("96x96"), JsonPrimitive("300x300")))))
    }

    @Test
    fun `legacy value rewrite hits a one-element array but not a longer join`() {
        assertEquals(listOf("rectilinear"), ValueSerializer.elements(OrcaType.Enums, JsonArray(listOf(JsonPrimitive("zig-zag"))), "support_ironing_pattern"))
        assertEquals(
            listOf("zig-zag", "zig-zag"),
            ValueSerializer.elements(OrcaType.Enums, JsonArray(listOf(JsonPrimitive("zig-zag"), JsonPrimitive("zig-zag"))), "support_ironing_pattern"),
        )
    }

    @Test
    fun `Orca reads the leading number only and splits a joined array`() {
        assertEquals("50", s(OrcaType.Floats, "50%"))
        assertEquals("44", scalar(OrcaType.Float, "44%"))
        assertEquals("0.4", scalar(OrcaType.Float, ".4"))
        assertEquals("40", s(OrcaType.Ints, "40%"))
        assertEquals("5000,5000", s(OrcaType.Floats, "5000,5000"))
        assertEquals(listOf("5000", "5000"), ValueSerializer.elements(OrcaType.Floats, JsonArray(listOf(JsonPrimitive("5000,5000")))))
    }
}
