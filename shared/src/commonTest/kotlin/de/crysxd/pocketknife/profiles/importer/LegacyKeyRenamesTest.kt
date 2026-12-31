package de.crysxd.pocketknife.profiles.importer

import de.crysxd.pocketknife.TestPaths
import de.crysxd.pocketknife.profiles.library.FileLibraryAssets
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.readTestFile
import de.crysxd.pocketknife.profiles.library.realLibraryDir
import de.crysxd.pocketknife.profiles.sharedTestLibrary
import de.crysxd.pocketknife.settings.schema.OrcaKeys
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LegacyKeyRenamesTest {
    private fun obj(vararg entries: Pair<String, Any>) = JsonObject(
        entries.associate { (k, v) ->
            k to when (v) {
                is List<*> -> JsonArray(v.map { JsonPrimitive(it as String) })
                else -> JsonPrimitive(v as String)
            }
        },
    )

    private fun JsonObject.keptText(key: String) = (LegacyKeyRenames.apply(this).kept[key]?.value as? JsonPrimitive)?.content

    @Test
    fun `the Kotlin table agrees with legacy_py`() {
        val source = readTestFile("${TestPaths.REPO_ROOT}/tools/profiles/library/legacy.py")
        val rules = source.substringAfter("RULES = {").substringBefore("\n}\n")
        // keys whose rule is a function: the new key it returns
        val special = mapOf(
            "wall_infill_order" to "wall_sequence",
            "rotate_solid_infill_direction" to "solid_infill_rotate_template",
            "prime_tower_rib_wall" to "wipe_tower_wall_type",
        )
        val parsed = Regex("""^\s*"(\w+)": (?:_rename|_one_to_zero)\("(\w+)"\)""", RegexOption.MULTILINE).findAll(rules).associate { it.groupValues[1] to it.groupValues[2] }
        val keys = Regex("""^\s*"(\w+)":""", RegexOption.MULTILINE).findAll(rules).map { it.groupValues[1] }.toList()
        assertTrue(keys.size >= 15, "found the rules of legacy.py: $keys")
        for (key in keys) {
            val expected = parsed[key] ?: special[key] ?: error("legacy.py rule $key has no known target, update this test")
            assertEquals(expected, LegacyKeyRenames.targetOf(key), "rename of $key")
        }
        val erase = source.substringAfter("ERASE_IF_PERCENT = {").substringBefore("}")
        assertEquals(Regex(""""(\w+)"""").findAll(erase).map { it.groupValues[1] }.toSet(), LegacyKeyRenames.eraseIfPercent)
    }

    @Test
    fun `every rename target is a key of Orca 2_5 or dropped on purpose`() {
        val old = listOf("enable_wipe_tower", "wipe_tower_width", "wiping_volume", "tool_change_gcode", "cooling", "support_material_angle", "wall_filament", "solid_infill_filament")
        for (key in old) {
            val target = assertNotNull(LegacyKeyRenames.targetOf(key), key)
            // targets are 2.5 keys, except those that 2.5 itself no longer knows (renamed again later): they land in the skipped list, never as a made up key
            if (target !in OrcaKeys.types) println("note: $key -> $target is not a 2.5 key")
        }
        for (key in listOf("wall_filament", "sparse_infill_filament", "solid_infill_filament", "rotate_solid_infill_direction", "thumbnail_size", "chamber_temperatures")) {
            assertTrue(LegacyKeyRenames.targetOf(key)!! in OrcaKeys.types, "$key -> ${LegacyKeyRenames.targetOf(key)}")
        }
    }

    @Test
    fun `value conditioned rules`() {
        assertEquals("0", obj("wall_filament" to "1").keptText("outer_wall_filament_id"))
        assertEquals("2", obj("wall_filament" to "2").keptText("outer_wall_filament_id"))
        assertEquals("inner wall/outer wall", obj("wall_infill_order" to "infill/inner wall/outer wall").keptText("wall_sequence"))
        assertEquals("1", obj("wall_infill_order" to "infill/inner wall/outer wall").keptText("is_infill_first"))
        assertEquals("0,90", obj("rotate_solid_infill_direction" to "1").keptText("solid_infill_rotate_template"))
        assertEquals("rib", obj("prime_tower_rib_wall" to "1").keptText("wipe_tower_wall_type"))
        val dropped = LegacyKeyRenames.apply(obj("prime_tower_rib_wall" to "0"))
        assertTrue(dropped.kept.isEmpty())
        assertEquals(listOf("prime_tower_rib_wall"), dropped.dropped)
        assertEquals("1", obj("top_one_wall_type" to "all").keptText("only_one_wall_top"))
    }

    @Test
    fun `a percent in a key Orca now wants absolute is erased also in an array`() {
        val applied = LegacyKeyRenames.apply(obj("initial_layer_speed" to "50%", "outer_wall_speed" to listOf("60%"), "travel_speed" to "300"))
        assertEquals(listOf("travel_speed"), applied.kept.keys.toList())
        assertEquals(listOf("initial_layer_speed", "outer_wall_speed"), applied.dropped.sorted())
    }

    @Test
    fun `a later sorting key wins over an earlier one with the same new key`() {
        // sorted order: chamber_temperature < chamber_temperatures, so the legacy plural key (renamed to the singular) overwrites it
        val applied = LegacyKeyRenames.apply(obj("chamber_temperature" to listOf("0"), "chamber_temperatures" to listOf("55")))
        assertEquals(listOf("chamber_temperature"), applied.kept.keys.toList())
        assertEquals("chamber_temperatures", applied.kept.getValue("chamber_temperature").oldKey)
        // wall_sequence < wall_infill_order? no: "wall_infill_order" sorts first, so wall_sequence overwrites it
        val walls = LegacyKeyRenames.apply(obj("wall_infill_order" to "inner wall/outer wall/infill", "wall_sequence" to "outer wall/inner wall"))
        assertEquals("outer wall/inner wall", (walls.kept.getValue("wall_sequence").value as JsonPrimitive).content)
        assertEquals(listOf("wall_infill_order"), walls.dropped)
    }

    @Test
    fun `ignored obsolete keys and unknown renames`() {
        val applied = LegacyKeyRenames.apply(obj("silent_mode" to "1", "filament_load_time" to listOf("1"), "layer_height" to "0.2"))
        assertEquals(listOf("layer_height"), applied.kept.keys.toList())
        assertEquals(listOf("filament_load_time", "silent_mode"), applied.dropped.sorted())
        assertEquals("imex_nozzle_clearance_x", LegacyKeyRenames.targetOf("ixex_carriage_width_x"))
        assertNull(LegacyKeyRenames.targetOf("layer_height"))
    }

    @Test
    fun `the 2_3 keys of the real exports end up on keys the library knows`() {
        val defaults = sharedTestLibrary.defaults().getOrThrow()
        val process = defaults.forKind(LibraryKind.Process)
        for (old in listOf("wall_filament", "sparse_infill_filament", "solid_infill_filament", "rotate_solid_infill_direction")) {
            assertTrue(LegacyKeyRenames.targetOf(old)!! in process, old)
        }
        assertEquals(FileLibraryAssets(realLibraryDir).readText("manifest.json").isNotEmpty(), true)
    }
}
