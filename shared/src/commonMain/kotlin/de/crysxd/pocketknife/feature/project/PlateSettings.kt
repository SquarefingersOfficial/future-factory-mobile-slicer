package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.settings.filament.FilamentSchema

/**
 * Plate settings (multi-plate AC34 to AC38): the Orca plate options a plate may override. [ProjectPlate.settings] stores them in the
 * form the settings editor edits (the Auto / Customize choice and the filament order are separate keys, [FIRST_CHOICE] / [FIRST_ORDER],
 * [OTHER_CHOICE] / [OTHER_ORDER]); the engine and Orca's 3MF know only the order lists, so [toOrca] / [fromOrca] translate.
 */
internal object PlateSettings {
    const val BED_TYPE = "curr_bed_type"
    const val SKIRT_START_ANGLE = "skirt_start_angle"
    const val PRINT_SEQUENCE = "print_sequence"
    const val SPIRAL_MODE = "spiral_mode"
    const val FIRST_CHOICE = "first_layer_sequence_choice"
    /** The order of the filaments, "2,1,3" (the editor picks a whole order, see `VectorItem.whole`). */
    const val FIRST_ORDER = "first_layer_print_sequence"
    const val OTHER_CHOICE = "other_layers_sequence_choice"
    const val OTHER_ORDER = "other_layers_print_sequence"
    private const val ORCA_FIRST_ORDER = FIRST_ORDER
    private const val ORCA_OTHER_ORDER = OTHER_ORDER

    /** Orca's `other_layers_print_sequence_nums`: how many layer ranges [OTHER_ORDER] holds (Orca keeps [from, to, order...] per range). */
    const val OTHER_NUMS = "other_layers_print_sequence_nums"

    const val CUSTOMIZE = "Customize"
    const val AUTO = "Auto"

    /** Orca's plate dialog ends the range at its maximum layer value (INT_MAX - 1, PlateSettingsDialog). */
    private const val LAST_LAYER = 2147483646

    /** Every key a plate may store. */
    val keys: Set<String> = setOf(BED_TYPE, SKIRT_START_ANGLE, PRINT_SEQUENCE, SPIRAL_MODE, FIRST_CHOICE, FIRST_ORDER, OTHER_CHOICE, OTHER_ORDER)

    private val simpleKeys = listOf(BED_TYPE, SKIRT_START_ANGLE, PRINT_SEQUENCE, SPIRAL_MODE)

    /** [stored] as Orca config values: what the slice overrides and the 3MF plate metadata carry. Customize without an order is dropped. */
    fun toOrca(stored: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (key in simpleKeys) stored[key]?.takeIf { it.isNotBlank() }?.let { out[key] = it }
        if (stored[FIRST_CHOICE] == CUSTOMIZE) stored[FIRST_ORDER]?.takeIf { it.isNotBlank() }?.let { out[ORCA_FIRST_ORDER] = it }
        if (stored[OTHER_CHOICE] == CUSTOMIZE) {
            stored[OTHER_ORDER]?.takeIf { it.isNotBlank() }?.let {
                out[ORCA_OTHER_ORDER] = "2,$LAST_LAYER,$it"
                out[OTHER_NUMS] = "1"
            }
        }
        return out
    }

    /**
     * Orca plate values (3MF import) as stored settings. Unknown bed types and print sequences are dropped; a first layer order makes the
     * choice Customize; other layers only when the file has exactly one layer range (the order of that range).
     */
    fun fromOrca(orca: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        orca[BED_TYPE]?.let { raw ->
            val id = if (raw == "SuperTack Plate") "Supertack Plate" else raw
            if (FilamentSchema.plates.any { it.id == id }) out[BED_TYPE] = id
        }
        orca[PRINT_SEQUENCE]?.takeIf { it == "by layer" || it == "by object" }?.let { out[PRINT_SEQUENCE] = it }
        orca[SPIRAL_MODE]?.let { out[SPIRAL_MODE] = if (it == "1" || it == "true") "1" else "0" }
        orca[SKIRT_START_ANGLE]?.takeIf { it.toDoubleOrNull() != null }?.let { out[SKIRT_START_ANGLE] = it }
        order(orca[ORCA_FIRST_ORDER]).takeIf { it.isNotEmpty() }?.let {
            out[FIRST_CHOICE] = CUSTOMIZE
            out[FIRST_ORDER] = it.joinToString(",")
        }
        val other = order(orca[ORCA_OTHER_ORDER])
        if (orca[OTHER_NUMS]?.trim() == "1" && other.size >= 3) {
            out[OTHER_CHOICE] = CUSTOMIZE
            out[OTHER_ORDER] = other.drop(2).joinToString(",")
        }
        return out
    }

    private fun order(raw: String?): List<Int> = raw.orEmpty().split(',', ' ').mapNotNull { it.trim().toIntOrNull() }
}
