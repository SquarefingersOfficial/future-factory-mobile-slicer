package de.crysxd.pocketknife.settings.schema

import de.crysxd.pocketknife.core.Strings

/** One group of the G-code placeholder reference ("Info" sheet of the G-code editor, AC16). */
internal class InfoGroupDef(val title: String, val items: List<Placeholder>)

/**
 * Placeholder reference groups shared between G-code fields by id (`gcode(infoGroupsId = InfoGroups.ORCA)`).
 * Names are real Orca placeholders: set in GCode.cpp (`layer_num`, `layer_z`, `max_layer_z`, `total_layer_count`,
 * `first_layer_print_min` / `max`, `print_bed_max`, `initial_tool`, ...) or config keys (`nozzle_temperature`, ...) and used
 * by the bundled library profiles. `[name]` substitutes a value, `{expression}` evaluates (vector items, `if`).
 */
internal object InfoGroups {
    const val ORCA = "orca"

    /** Filament start / end G-code (these two share one placeholder set). */
    const val FILAMENT_START_END = "filament_start_end"

    /** Filament change-extrusion-role G-code (its own, smaller set). */
    const val FILAMENT_ROLE = "filament_role"

    private fun p(label: String, insert: String) = Placeholder(label = label, insert = insert)

    private val orca: List<InfoGroupDef> = listOf(
        InfoGroupDef(
            title = Strings.GCODE_INFO_TEMPERATURES,
            items = listOf(
                p(Strings.GCODE_INFO_NOZZLE_TEMP_FIRST, "[nozzle_temperature_initial_layer]"),
                p(Strings.GCODE_INFO_NOZZLE_TEMP, "[nozzle_temperature]"),
                p(Strings.GCODE_INFO_BED_TEMP_FIRST, "[bed_temperature_initial_layer_single]"),
            ),
        ),
        InfoGroupDef(
            title = Strings.GCODE_INFO_LAYERS,
            items = listOf(
                p(Strings.GCODE_INFO_LAYER_NUM, "[layer_num]"),
                p(Strings.GCODE_INFO_LAYER_Z, "[layer_z]"),
                p(Strings.GCODE_INFO_MAX_LAYER_Z, "[max_layer_z]"),
                p(Strings.GCODE_INFO_LAYER_COUNT, "[total_layer_count]"),
                p(Strings.GCODE_INFO_FIRST_LAYER_HEIGHT, "[first_layer_height]"),
            ),
        ),
        InfoGroupDef(
            title = Strings.GCODE_INFO_POSITIONS,
            items = listOf(
                p(Strings.GCODE_INFO_PRINT_MIN_X, "{first_layer_print_min[0]}"),
                p(Strings.GCODE_INFO_PRINT_MIN_Y, "{first_layer_print_min[1]}"),
                p(Strings.GCODE_INFO_PRINT_MAX_X, "{first_layer_print_max[0]}"),
                p(Strings.GCODE_INFO_PRINT_MAX_Y, "{first_layer_print_max[1]}"),
                p(Strings.GCODE_INFO_BED_MAX_X, "{print_bed_max[0]}"),
                p(Strings.GCODE_INFO_BED_MAX_Y, "{print_bed_max[1]}"),
            ),
        ),
        InfoGroupDef(
            title = Strings.GCODE_INFO_FILAMENT,
            items = listOf(
                p(Strings.GCODE_INFO_FILAMENT_TYPE, "{filament_type[initial_tool]}"),
                p(Strings.GCODE_INFO_INITIAL_TOOL, "[initial_tool]"),
                p(Strings.GCODE_INFO_CURRENT_EXTRUDER, "[current_extruder]"),
                p(Strings.GCODE_INFO_NEXT_EXTRUDER, "[next_extruder]"),
                p(Strings.GCODE_INFO_PREVIOUS_EXTRUDER, "[previous_extruder]"),
            ),
        ),
        InfoGroupDef(
            title = Strings.GCODE_INFO_CONDITIONALS,
            items = listOf(
                p(Strings.GCODE_INFO_IF_LAYER, "{if layer_z > first_layer_height}\n\n{endif}"),
                p(Strings.GCODE_INFO_IF_FILAMENT, "{if filament_type[initial_tool]==\"PLA\"}\n\n{endif}"),
                p(Strings.GCODE_INFO_IF_NOZZLE, "{if nozzle_diameter[0]==0.4}\n\n{endif}"),
                p(Strings.GCODE_INFO_ELSE, "{else}"),
            ),
        ),
    )

    /** `filament_start_gcode` / `filament_end_gcode`: PrintConfig.cpp ~13628-13637 per-key placeholders, plus general config keys. */
    private val filamentStartEnd: List<InfoGroupDef> = listOf(
        InfoGroupDef(
            title = Strings.GCODE_INFO_TEMPERATURES,
            items = listOf(
                p(Strings.GCODE_INFO_NOZZLE_TEMP_FIRST, "[nozzle_temperature_initial_layer]"),
                p(Strings.GCODE_INFO_NOZZLE_TEMP, "[nozzle_temperature]"),
                p(Strings.GCODE_INFO_BED_TEMP_FIRST, "[bed_temperature_initial_layer_single]"),
                p(Strings.FilamentEditor.INFO_PRESSURE_ADVANCE, "[pressure_advance]"),
            ),
        ),
        InfoGroupDef(
            title = Strings.GCODE_INFO_LAYERS,
            items = listOf(
                p(Strings.GCODE_INFO_LAYER_NUM, "[layer_num]"),
                p(Strings.GCODE_INFO_LAYER_Z, "[layer_z]"),
                p(Strings.GCODE_INFO_MAX_LAYER_Z, "[max_layer_z]"),
            ),
        ),
        InfoGroupDef(
            title = Strings.GCODE_INFO_FILAMENT,
            items = listOf(
                p(Strings.GCODE_INFO_FILAMENT_TYPE, "{filament_type[filament_extruder_id]}"),
                p(Strings.FilamentEditor.INFO_FILAMENT_EXTRUDER, "[filament_extruder_id]"),
            ),
        ),
        InfoGroupDef(
            title = Strings.GCODE_INFO_CONDITIONALS,
            items = listOf(p(Strings.GCODE_INFO_IF_LAYER, "{if layer_z > first_layer_height}\n\n{endif}")),
        ),
    )

    /** `filament_change_extrusion_role_gcode`: only layer_num, layer_z, extrusion_role, last_extrusion_role (PrintConfig.cpp ~13619). */
    private val filamentRole: List<InfoGroupDef> = listOf(
        InfoGroupDef(
            title = Strings.GCODE_INFO_LAYERS,
            items = listOf(
                p(Strings.GCODE_INFO_LAYER_NUM, "[layer_num]"),
                p(Strings.GCODE_INFO_LAYER_Z, "[layer_z]"),
            ),
        ),
        InfoGroupDef(
            title = Strings.FilamentEditor.INFO_ROLES,
            items = listOf(
                p(Strings.FilamentEditor.INFO_ROLE, "{extrusion_role}"),
                p(Strings.FilamentEditor.INFO_LAST_ROLE, "{last_extrusion_role}"),
            ),
        ),
        InfoGroupDef(
            title = Strings.GCODE_INFO_CONDITIONALS,
            items = listOf(p(Strings.GCODE_INFO_IF_LAYER, "{if layer_z > first_layer_height}\n\n{endif}")),
        ),
    )

    private val byId: Map<String, List<InfoGroupDef>> = mapOf(ORCA to orca, FILAMENT_START_END to filamentStartEnd, FILAMENT_ROLE to filamentRole)

    fun contains(id: String): Boolean = id in byId

    fun groups(id: String?): List<InfoGroupDef> = id?.let { byId[it] }.orEmpty()
}
