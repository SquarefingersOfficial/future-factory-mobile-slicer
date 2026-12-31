package de.crysxd.pocketknife.settings.filament

import de.crysxd.pocketknife.settings.schema.Condition

/**
 * Orca's `TabFilament::toggle_options` `toggle_line` calls (a row is hidden while the condition fails) that only read filament keys.
 * Printer dependent ones (auxiliary fan, air filtration, chamber control, pellet printer, bed types) and Bambu Lab only ones (`long_retractions_when_ec`, no row) are not
 * ported: the editor does not know the printer.
 */
internal object FilamentDependencies {
    private fun on(key: String) = Condition.Gt(key = key, n = 0.0)

    /** A toggle whose default is on: a missing or nil key counts as on. */
    private fun onByDefault(key: String) = Condition.Or(listOf(on(key), Condition.Not(Condition.Gt(key = key, n = -1.0))))

    private val adaptivePressureAdvance = Condition.And(listOf(on("enable_pressure_advance"), on("adaptive_pressure_advance")))

    /** Row key to the condition under which Orca shows it. */
    val hide: Map<String, Condition> = buildMap {
        // An off toggle hides its rows (Orca greys them).
        for (key in listOf("pressure_advance", "adaptive_pressure_advance")) put(key, on("enable_pressure_advance"))
        for (key in listOf("dont_slow_down_outer_wall", "slow_down_min_speed")) put(key, onByDefault("slow_down_for_layer_cooling"))
        for (key in listOf("overhang_fan_speed", "overhang_fan_threshold", "internal_bridge_fan_speed")) put(key, onByDefault("enable_overhang_bridge_fan"))
        for (key in listOf("chamber_temperature", "chamber_minimal_temperature")) put(key, on("activate_chamber_temp_control"))
        for (key in listOf("activate_air_filtration_during_print", "activate_air_filtration_on_completion")) put(key, on("activate_air_filtration"))
        put("during_print_exhaust_fan_speed", Condition.And(listOf(on("activate_air_filtration"), onByDefault("activate_air_filtration_during_print"))))
        put("complete_print_exhaust_fan_speed", Condition.And(listOf(on("activate_air_filtration"), onByDefault("activate_air_filtration_on_completion"))))
        put("initial_layer_fan_speed", Condition.Not(on("close_fan_the_first_x_layers")))
        for (key in listOf("adaptive_pressure_advance_overhangs", "adaptive_pressure_advance_model", "adaptive_pressure_advance_bridges")) {
            put(key, adaptivePressureAdvance)
        }
    }
}
