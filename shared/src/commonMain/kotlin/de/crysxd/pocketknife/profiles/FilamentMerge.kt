package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.profiles.library.Flattener
import de.crysxd.pocketknife.profiles.library.ValueSerializer

/**
 * N-filament part of the engine config, mirroring Orca's `PresetBundle::full_fff_config(apply_extruder = false)` (PresetBundle.cpp ~5534), the
 * config desktop Orca hands to `Print::apply` (Plater.cpp ~11435). Ground truth: `pk_dump_presets --full-config`.
 *
 * - 1 filament: the filament config as is, `filament_self_index` = 1 per variant column.
 * - N filaments: scalar keys from filament 1, vector keys = the filaments' vectors appended in slot order (variant columns included), and
 *   `filament_self_index` names the slot (1-based) of every variant column. `Print::apply` resolves the variants later.
 */
internal object FilamentMerge {
    const val SELF_INDEX = "filament_self_index"
    private const val VARIANT = "filament_extruder_variant"

    fun filaments(filaments: List<Map<String, String>>): Map<String, String> {
        if (filaments.size <= 1) {
            val only = filaments.firstOrNull().orEmpty()
            return only + (SELF_INDEX to List(variantCount(only)) { "1" }.joinToString(","))
        }
        val keys = filaments.flatMap { it.keys }.distinct().sorted()
        val merged = LinkedHashMap<String, String>()
        for (key in keys) {
            val type = Flattener.typeOf(key)
            if (type == null || !ValueSerializer.isVector(type)) {
                filaments.first()[key]?.let { merged[key] = it }
            } else {
                merged[key] = ValueSerializer.join(type, filaments.flatMap { f -> f[key]?.let { ValueSerializer.splitSerialized(type, it) }.orEmpty() })
            }
        }
        merged[SELF_INDEX] = filaments.flatMapIndexed { i, f -> List(variantCount(f)) { (i + 1).toString() } }.joinToString(",")
        return merged
    }

    /**
     * Project keys sized per filament, as Orca's project_config holds them after `PresetBundle::set_num_filaments(n)` (PresetBundle.cpp ~4328)
     * and `full_fff_config` writes the names / ids. [colours] `#RRGGBB` per slot; [filamentIds] Orca `filament_id` per slot ("" if unknown);
     * [nozzles] = printer extruder count (`nozzle_diameter` size). The flush matrix is Orca's preset-side default (`flush_volumes_vector`
     * 140 + 140, 0 on the diagonal); the GUI recomputes it from the colours (not covered here).
     */
    fun projectKeys(
        colours: List<String>,
        filamentNames: List<String>,
        filamentIds: List<String>,
        nozzles: Int,
    ): Map<String, String> {
        val n = colours.size
        fun ints(value: (Int) -> Int) = List(n) { value(it).toString() }.joinToString(",")
        fun strings(value: (Int) -> String) = ValueSerializer.escapeStrings(List(n) { value(it) })
        val matrix = List(nozzles) { List(n) { i -> List(n) { j -> if (i == j) "0" else "280" } }.flatten() }.flatten()
        return mapOf(
            "filament_colour" to strings { colours[it] },
            "filament_multi_colour" to strings { colours[it] },
            "filament_colour_type" to strings { "1" },
            "filament_settings_id" to strings { filamentNames[it] },
            "filament_ids" to strings { filamentIds[it] },
            "filament_map" to ints { 1 },
            "filament_volume_map" to ints { 0 },
            "filament_nozzle_map" to ints { if (it == 0) 1 else 0 },
            "filament_is_mixed" to ints { 0 },
            "filament_mixed_gradient" to ints { 0 },
            "filament_mixed_gradient_per_part" to ints { 0 },
            "filament_mixed_components" to strings { "" },
            "filament_mixed_gradient_curve" to strings { "" },
            "filament_mixed_gradient_range" to strings { "" },
            "filament_mixed_sublayer_ratios" to strings { "" },
            "flush_volumes_vector" to List(2 * n) { "140" }.joinToString(","),
            "flush_volumes_matrix" to matrix.joinToString(","),
            "flush_multiplier" to List(nozzles) { if (it == 0) "0.3" else "1" }.joinToString(","),
        )
    }

    private fun variantCount(filament: Map<String, String>): Int =
        filament[VARIANT]?.let { ValueSerializer.unescapeStrings(it).size }?.coerceAtLeast(1) ?: 1
}
