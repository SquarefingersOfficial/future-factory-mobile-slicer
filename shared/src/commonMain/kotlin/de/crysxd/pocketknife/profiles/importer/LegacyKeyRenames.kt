package de.crysxd.pocketknife.profiles.importer

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Runtime port of the key renames of Orca's `PrintConfigDef::handle_legacy` (PrintConfig.cpp 9748-10044, Orca 2.5.0; the line numbers after each rule are that file), applied to
 * the keys of an imported preset before unknown keys are dropped. `tools/profiles/library/legacy.py` has the same rules for the keys that system presets hit; the
 * complete table lives here because user exports are often older (Orca 2.3 exports carry `wall_filament`, `sparse_infill_filament`, ...). `LegacyKeyRenamesTest`
 * checks that this table agrees with legacy.py.
 *
 * Orca semantics (see legacy.py header, Config.cpp `load_from_json` ~940-1060): keys are visited in sorted order and a later key overwrites an earlier one that was
 * renamed to the same new key; a string value goes through the rule with its value, an array value with an empty value (only the key rename applies, value
 * conditioned branches take their "else" arm). Value-only rewrites that keep the key ([de.crysxd.pocketknife.profiles.library.LegacyValues]) happen later, in
 * the value serializer.
 */
internal object LegacyKeyRenames {
    /** Result of [apply]: the surviving entries keyed by their new key, and the old keys whose value did not make it into the preset. */
    class Applied(
        val kept: LinkedHashMap<String, Entry>,
        val dropped: List<String>,
    )

    /** [oldKey] is the key as it stood in the file (what the user knows); [value] the (possibly rewritten) JSON value. */
    class Entry(val oldKey: String, val value: JsonElement)

    /** A rule maps the value text ("" for arrays) to the new key ("" = drop the key) and the new value text. */
    private fun interface Rule {
        fun map(value: String): Pair<String, String>
    }

    private fun rename(new: String) = Rule { value -> new to value }

    /** The legacy default "1" meant "inherit"; the `*_filament_id` keys use 0 for that. */
    private fun oneToZero(new: String) = Rule { value -> new to if (value == "1") "0" else value }

    /** Old keys that were renamed to a new key, without value rewrites (value rewrites are in [rules]). */
    private val rules: Map<String, Rule> = buildMap {
        put("enable_wipe_tower", rename("enable_prime_tower")) // 9753
        put("wipe_tower_width", rename("prime_tower_width")) // 9755
        put("wiping_volume", rename("prime_volume")) // 9757
        put("wipe_tower_brim_width", rename("prime_tower_brim_width")) // 9759
        put("tool_change_gcode", rename("change_filament_gcode")) // 9761
        put("bridge_fan_speed", rename("overhang_fan_speed")) // 9763
        put("tpms_adaptive", rename("adaptive_infill_mode")) // 9765
        put("tpms_interior_density", rename("adaptive_infill_interior_density")) // 9767
        put("tpms_adaptive_gradient", rename("adaptive_infill_gradient")) // 9769
        put("infill_extruder", oneToZero("sparse_infill_filament_id")) // 9771
        put("sparse_infill_filament", oneToZero("sparse_infill_filament_id")) // 9771
        put("solid_infill_extruder", oneToZero("internal_solid_filament_id")) // 9781
        put("solid_infill_filament", oneToZero("internal_solid_filament_id")) // 9781
        put("top_solid_infill_filament", oneToZero("top_surface_filament_id")) // 9784
        put("bottom_solid_infill_filament", oneToZero("bottom_surface_filament_id")) // 9787
        put("perimeter_extruder", oneToZero("outer_wall_filament_id")) // 9790
        put("wall_filament", oneToZero("outer_wall_filament_id")) // 9790
        put("wall_filament_id", oneToZero("outer_wall_filament_id")) // 9790
        put("inner_wall_filament", oneToZero("inner_wall_filament_id")) // 9793
        put("outer_wall_filament", oneToZero("outer_wall_filament_id")) // 9796
        put("wipe_tower_extruder", rename("wipe_tower_filament")) // 9799
        put("support_material_extruder", rename("support_filament")) // 9801
        put("support_material_interface_extruder", rename("support_interface_filament")) // 9803
        put("support_material_angle", rename("support_angle")) // 9805
        put("support_material_enforce_layers", rename("enforce_support_layers")) // 9807
        put("inherits_cummulative", rename("inherits_group")) // 9820
        put("compatible_printers_condition_cummulative", rename("compatible_machine_expression_group")) // 9822
        put("compatible_prints_condition_cummulative", rename("compatible_process_expression_group")) // 9824
        put("cooling", rename("slow_down_for_layer_cooling")) // 9826
        put("timelapse_no_toolhead", rename("timelapse_type")) // 9828
        put("wall_infill_order", Rule(::wallInfillOrder)) // 9857
        put("rotate_solid_infill_direction", Rule(::rotateSolidInfill)) // 9903
        put("sparse_infill_anchor", rename("infill_anchor")) // 9910
        put("sparse_infill_anchor_max", rename("infill_anchor_max")) // 9912
        put("chamber_temperatures", rename("chamber_temperature")) // 9914
        put("thumbnail_size", rename("thumbnails")) // 9916
        put("top_one_wall_type", Rule(::topOneWallType)) // 9918
        put("initial_layer_flow_ratio", rename("bottom_solid_infill_flow_ratio")) // 9921
        put("ironing_direction", rename("ironing_angle")) // 9923
        put("counterbole_hole_bridging", rename("counterbore_hole_bridging")) // 9927
        put("prime_tower_rib_wall", Rule(::primeTowerRibWall)) // 9965
        put("prime_tower_extra_rib_length", rename("wipe_tower_extra_rib_length")) // 9972
        put("prime_tower_rib_width", rename("wipe_tower_rib_width")) // 9974
        put("prime_tower_fillet_wall", rename("wipe_tower_fillet_wall")) // 9976
        put("extruder_clearance_max_radius", rename("extruder_clearance_radius")) // 9978
        put("machine_switch_extruder_time", rename("machine_tool_change_time")) // 9980
        put("is_ixex", rename("is_imex")) // 9995
    }

    /** `ixex_*` keys became `imex_*`; two clearance keys were renamed again (PrintConfig.cpp 9997-10003). */
    private fun ixexRule(key: String): Rule? {
        if (!key.startsWith("ixex_")) return null
        val new = when (val moved = "imex_" + key.removePrefix("ixex_")) {
            "imex_carriage_width_x" -> "imex_nozzle_clearance_x"
            "imex_carriage_width_y" -> "imex_nozzle_clearance_y"
            else -> moved
        }
        return rename(new)
    }

    private fun ruleOf(key: String): Rule? = rules[key] ?: ixexRule(key)

    private fun wallInfillOrder(value: String): Pair<String, String> = when (value) {
        "inner wall/outer wall/infill", "infill/inner wall/outer wall" -> "wall_sequence" to "inner wall/outer wall"
        "outer wall/inner wall/infill", "infill/outer wall/inner wall" -> "wall_sequence" to "outer wall/inner wall"
        "inner-outer-inner wall/infill" -> "wall_sequence" to "inner-outer-inner wall"
        else -> "wall_sequence" to value
    }

    private fun rotateSolidInfill(value: String): Pair<String, String> =
        "solid_infill_rotate_template" to when (value) {
            "1" -> "0,90"
            "0" -> "0"
            else -> value
        }

    /** `value != "none"` renames and sets "1"; "none" keeps the key, which is then unknown and dropped. */
    private fun topOneWallType(value: String): Pair<String, String> =
        if (value != "none") "only_one_wall_top" to "1" else "top_one_wall_type" to value

    /** "1" becomes the rib wall type, anything else is dropped. */
    private fun primeTowerRibWall(value: String): Pair<String, String> =
        if (value == "1") "wipe_tower_wall_type" to "rib" else "" to value

    /**
     * PrintConfig.cpp ~9788: old profiles wrote these as a percentage; Orca erases the key (the value then comes from the parent / kind default). It tests the value text, so it
     * also hits JSON arrays (`set_deserialize` runs `handle_legacy` again on the `,`-joined array, Config.cpp 606).
     */
    internal val eraseIfPercent = setOf(
        "initial_layer_print_height", "initial_layer_speed", "internal_solid_infill_speed", "top_surface_speed",
        "support_interface_speed", "outer_wall_speed", "support_object_xy_distance",
    )

    /** `PrintConfigDef::handle_legacy` "ignore the following obsolete configuration keys" (PrintConfig.cpp 10006-10037). */
    internal val ignored = setOf(
        "acceleration", "scale", "rotate", "duplicate", "duplicate_grid", "bed_size", "print_center", "g0", "wipe_tower_per_color_wipe",
        "support_sharp_tails", "support_remove_small_overhangs", "support_with_sheath", "tree_support_collision_resolution", "tree_support_with_infill",
        "max_volumetric_speed", "max_print_speed", "support_closing_radius", "remove_freq_sweep", "remove_bed_leveling", "remove_extrusion_calibration",
        "support_transition_line_width", "support_transition_speed", "bed_temperature", "bed_temperature_initial_layer",
        "can_switch_nozzle_type", "can_add_auxiliary_fan", "extra_flush_volume", "spaghetti_detector", "adaptive_layer_height",
        "z_hop_type", "z_lift_type", "bed_temperature_difference", "long_retraction_when_cut", "retraction_distance_when_cut",
        "internal_bridge_support_thickness", "top_area_threshold", "reduce_wall_solid_infill", "filament_load_time", "filament_unload_time",
        "smooth_coefficient", "overhang_totally_speed", "silent_mode", "overhang_speed_classic", "anisotropic_surfaces",
        "belt_slice_rotation_global", "preslice_remap_x", "preslice_remap_y", "preslice_remap_z", "preslice_remap_global",
        "belt_support_z_offset_mode", "first_layer_plane", "first_layer_plane_offset", "belt_preslice_global", "gcode_back_transform",
        "belt_support_floor_mode", "first_layer_plane_thickness",
    )

    /** Old key to new key of every key rename, for tests (for the value "1", so the conditional rules rename). */
    internal fun targetOf(key: String): String? = ruleOf(key)?.map("1")?.first

    private fun textOf(value: JsonElement): String = when (value) {
        is JsonPrimitive -> value.content
        is JsonArray -> value.joinToString(",") { (it as? JsonPrimitive)?.content ?: it.toString() }
        else -> value.toString()
    }

    /** Renames the keys of [data] (a preset file) like Orca does; the original key order is kept, a renamed key sits where its old key was. */
    fun apply(data: JsonObject): Applied {
        val dropped = ArrayList<String>()
        val mapped = HashMap<String, Pair<String, JsonElement>>()
        val winner = HashMap<String, String>() // new key -> source key; later in sorted order wins
        for (key in data.keys.sorted()) {
            val value = data.getValue(key)
            if (key in ignored) {
                dropped += key
                continue
            }
            if (key in eraseIfPercent && '%' in textOf(value)) {
                dropped += key
                continue
            }
            val rule = ruleOf(key)
            if (rule != null) {
                val (new, newText) = rule.map((value as? JsonPrimitive)?.content ?: "")
                if (new.isEmpty()) {
                    dropped += key
                    continue
                }
                mapped[key] = new to (if (value is JsonPrimitive) JsonPrimitive(newText) else value)
            } else {
                mapped[key] = key to value
            }
            val newKey = mapped.getValue(key).first
            val previous = winner[newKey]
            if (previous != null && ruleOf(previous) != null) dropped += previous
            winner[newKey] = key
        }
        val kept = LinkedHashMap<String, Entry>()
        for (key in data.keys) {
            val (new, value) = mapped[key] ?: continue
            if (winner[new] != key) continue
            kept[new] = Entry(oldKey = key, value = value)
        }
        // Config.cpp 1000-1004 + 1072-1075: a STRING wall_infill_order that starts with "infill/" also sets is_infill_first (after all keys were read).
        val order = (data["wall_infill_order"] as? JsonPrimitive)?.content
        if (order == "infill/outer wall/inner wall" || order == "infill/inner wall/outer wall") {
            kept["is_infill_first"] = Entry(oldKey = "wall_infill_order", value = JsonPrimitive("1"))
        }
        return Applied(kept = kept, dropped = dropped)
    }
}
