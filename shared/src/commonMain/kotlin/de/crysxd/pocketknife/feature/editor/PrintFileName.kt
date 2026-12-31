package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.core.Strings

/**
 * Base name (no extension) of the file Print (OctoApp) and Share send (multi-plate AC16): always carries the plate
 * number, so plates of one project never overwrite each other on the printer. "<project> - Plate 2"; a renamed plate keeps its name
 * after the number: "<project> - 2 Supports".
 */
internal object PrintFileName {

    /** [project] and [plateName] are already file-name safe; [number] is 1-based. */
    fun of(project: String, plateName: String, number: Int): String {
        val defaultName = Strings.Plates.defaultName(number)
        val plate = plateName.trim()
        return Strings.Plates.fileName(
            project = project,
            plate = if (plate.isBlank() || plate == defaultName) defaultName else "$number $plate",
        )
    }
}
