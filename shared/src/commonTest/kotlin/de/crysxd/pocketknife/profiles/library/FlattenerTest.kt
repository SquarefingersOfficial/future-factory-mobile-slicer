package de.crysxd.pocketknife.profiles.library

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class FlattenerTest {
    private val library = realLibrary()

    private class Fixture(val file: String, val ref: LibraryRef, val config: Map<String, String>)

    private fun fixture(file: String): Fixture {
        val root = Json.parseToJsonElement(readTestFile("$fixtureDir/$file.json")).jsonObject
        val kind = LibraryKind.valueOf(root.getValue("kind").jsonPrimitive.content.replaceFirstChar { it.uppercase() })
        val config = (root.getValue("config") as JsonObject).mapValues { it.value.jsonPrimitive.content }
        return Fixture(
            file = file,
            ref = LibraryRef(kind, root.getValue("vendor").jsonPrimitive.content, root.getValue("name").jsonPrimitive.content),
            config = config,
        )
    }

    /**
     * Intended differences to Orca's own flattened result: `fixture file:key` to the reason. Keep this small; a stale entry fails the test.
     */
    private val allowlist: Map<String, String> = emptyMap()

    private fun assertEqualsOrca(file: String) {
        val fx = fixture(file)
        val actual = library.resolve(fx.ref).getOrElse { fail("resolve failed: ${it.message}") }
        val problems = mutableListOf<String>()
        val used = mutableSetOf<String>()
        for (key in (fx.config.keys + actual.keys).distinct().sorted()) {
            val id = "$file:$key"
            val expected = fx.config[key]
            val got = actual[key]
            if (expected == got) continue
            if (id in allowlist) {
                used += id
                continue
            }
            problems += when {
                expected == null -> "extra key $key = ${got?.take(80)}"
                got == null -> "missing key $key (Orca: ${expected.take(80)})"
                else -> "$key: Orca '${expected.take(120)}' but got '${got.take(120)}'"
            }
        }
        val stale = allowlist.keys.filter { it.startsWith("$file:") && it !in used }
        assertTrue(problems.isEmpty(), "${problems.size} differences in $file:\n" + problems.joinToString("\n"))
        assertTrue(stale.isEmpty(), "allowlist entries no longer differ: $stale")
    }

    @Test
    fun `AC3 P2S machine equals Orca`() = assertEqualsOrca("machine__BBL__Bambu_Lab_P2S_0.4_nozzle")

    @Test
    fun `AC3 Prusa MK4 machine equals Orca`() = assertEqualsOrca("machine__Prusa__Prusa_MK4_0.4_nozzle")

    @Test
    fun `AC3 Voron machine equals Orca`() = assertEqualsOrca("machine__Voron__Voron_2.4_350_0.4_nozzle")

    @Test
    fun `AC3 Creality K1C machine equals Orca`() = assertEqualsOrca("machine__Creality__Creality_K1C_0.4_nozzle")

    @Test
    fun `AC3 Bambu PLA Basic filament equals Orca`() = assertEqualsOrca("filament__BBL__Bambu_PLA_Basic__BBL_P2S")

    @Test
    fun `AC3 Bambu ABS filament with include equals Orca`() = assertEqualsOrca("filament__BBL__Bambu_ABS__BBL_P2S_0.6_nozzle")

    @Test
    fun `AC3 process equals Orca`() = assertEqualsOrca("process__BBL__0.20mm_Standard__BBL_P2S")

    @Test
    fun `AC3 process with percent speeds erased by handle_legacy equals Orca`() {
        assertEqualsOrca("process__Anycubic__0.08mm_HighDetail__Anycubic_Kobra_3_0.4_nozzle")
        assertEqualsOrca("process__Anycubic__0.15mm_Optimal__Anycubic_Kobra2")
        assertEqualsOrca("process__Ratrig__0.20mm_Quality__RatRig_V-Core_4_0.4")
    }

    @Test
    fun `AC3 filament with all-nil non-override vector equals Orca`() =
        assertEqualsOrca("filament__Anycubic__Anycubic_TPU_for_ACE__Anycubic_Kobra_S1_Max_0.8_nozzle")

    @Test
    fun `AC3 machine with partially nil variant vectors equals Orca`() = assertEqualsOrca("machine__Goofoo__Goofoo_Velo__Tool_0.4")

    // Full-library check classes
    @Test
    fun `AC3 multi extruder machine with single_extruder_multi_material 0 equals Orca - full check`() =
        assertEqualsOrca("machine__Creality__Creality_Sermoon_D3_Pro_0.4_nozzle")

    @Test
    fun `AC3 machine inheriting from a multi extruder parent pads variant keys to the parent count - full check`() =
        assertEqualsOrca("machine__WonderMaker__WonderMaker_ZR_Ultra_S_0.4_nozzle")

    @Test
    fun `AC3 float or percent with a joined number list reads the leading number - full check`() =
        assertEqualsOrca("process__Prusa__0.05mm_Detail__MINIIS")

    @Test
    fun `AC3 wall_infill_order starting with infill sets is_infill_first - full check`() =
        assertEqualsOrca("process__Creality__0.16mm_Optimal__Creality_Sermoon_V1")

    @Test
    fun `AC3 thumbnails with a colour suffix keep only the extension - full check`() =
        assertEqualsOrca("machine__Elegoo__Elegoo_Neptune_3_Max_0.4_nozzle")

    @Test
    fun `AC3 points without a y coordinate and with spaces equal Orca - full check`() {
        assertEqualsOrca("machine__Flashforge__Flashforge_Guider_2s_0.4_nozzle")
        assertEqualsOrca("machine__Qidi__Qidi_X-Max_4_0.4_nozzle")
    }

    @Test
    fun `AC3 string with a backslash n equals Orca - full check`() = assertEqualsOrca("machine__Creality__Creality_Ender-3_V3_SE_0.4_nozzle")

    @Test
    fun `AC3 numbers round like printf on the exact double - full check`() = assertEqualsOrca("machine__SeeMeCNC__SeeMeCNC_RostockMAX_v3.2_0.4_nozzle")

    @Test
    fun `AC16 all three kinds resolve and a filament with include picks up the include`() {
        val machine = library.resolve(LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab P2S 0.4 nozzle")).getOrThrow()
        val filament = library.resolve(LibraryRef(LibraryKind.Filament, "BBL", "Bambu ABS @BBL P2S 0.6 nozzle")).getOrThrow()
        val process = library.resolve(LibraryRef(LibraryKind.Process, "BBL", "0.20mm Standard @BBL P2S")).getOrThrow()
        assertEquals("0.4", machine["nozzle_diameter"])
        assertEquals("ABS", filament["filament_type"])
        assertEquals("0.2", process["layer_height"])
        // `include` template of this filament sets values the own keys do not, and the parent chain (3 levels) contributes filament_vendor
        val defaults = library.defaults().getOrThrow().forKind(LibraryKind.Filament)
        assertTrue(filament.keys.containsAll(defaults.keys), "filament has every default key")
        assertEquals("\"Bambu Lab\"", filament["filament_vendor"])
    }

    @Test
    fun `resolve of an unknown preset fails without crashing`() {
        val result = library.resolve(LibraryRef(LibraryKind.Filament, "BBL", "Does not exist"))
        assertTrue(result.isFailure)
    }
}
