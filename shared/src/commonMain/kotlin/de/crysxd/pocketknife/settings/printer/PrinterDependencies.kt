package de.crysxd.pocketknife.settings.printer

import de.crysxd.pocketknife.settings.schema.Condition

/**
 * Orca's `TabPrinter::toggle_options` `toggle_line` calls (a row is hidden while the condition fails), for the rows of the printer
 * schema. Bambu Lab printers are not supported: their branches are off (`is_BBL_printer` false). Rules that need the extruder count,
 * Orca's Expert mode or the printer type are not ported.
 */
internal object PrinterDependencies {
    private fun on(key: String) = Condition.Gt(key = key, n = 0.0)

    private val never = Condition.Or(emptyList())
    private val belt = on("belt_printer")
    private val marlin2 = Condition.Eq(key = "gcode_flavor", raw = "marlin2")
    private val inputShapingFlavor = Condition.OneOf(key = "gcode_flavor", raws = setOf("marlin2", "reprapfirmware"))

    /** Row key to the condition under which Orca shows it. */
    val hide: Map<String, Condition> = buildMap {
        for (key in listOf("scan_first_layer", "wrapping_detection_gcode")) put(key, never)
        put("enable_power_loss_recovery", marlin2)
        for (key in listOf(
            "belt_printer_infinite_y", "belt_slice_rotation_angle", "belt_support_floor_offset", "belt_frame_tilt_decouple",
        )) put(key, belt)
        put("belt_frame_tilt_angle", Condition.And(listOf(belt, on("belt_frame_tilt_decouple"))))
        put("input_shaping_emit", inputShapingFlavor)
        // An off toggle hides its rows (Orca greys them).
        for (key in listOf("input_shaping_type", "input_shaping_freq_x", "input_shaping_freq_y", "input_shaping_damp_x", "input_shaping_damp_y")) {
            put(key, Condition.And(listOf(inputShapingFlavor, on("input_shaping_emit"))))
        }
        for (key in listOf("min_resonance_avoidance_speed", "max_resonance_avoidance_speed")) put(key, on("resonance_avoidance"))
        put("wipe_distance", on("wipe"))
    }
}
