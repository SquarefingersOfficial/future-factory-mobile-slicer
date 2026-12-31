package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.settings.filament.FilamentSchema

/**
 * The project's plate type (nozzle-and-plate spec AC11 to AC16): Orca's project-level `curr_bed_type`, stored in
 * [ProjectFile.plateType]. Pure helpers: resolution order, the open-time migration and the printer-switch rule.
 */
internal object ProjectPlateType {
    const val KEY = "curr_bed_type"

    /** Orca id of [raw] (case and the legacy "SuperTack Plate" spelling folded), null for blank or an unknown plate. */
    fun normalize(raw: String?): String? {
        val text = raw?.trim()?.trim('"').orEmpty()
        if (text.isEmpty()) return null
        return FilamentSchema.plates.firstOrNull { it.id.equals(text, ignoreCase = true) }?.id
    }

    /**
     * AC11: the plate a slice uses. Plate override > project plate type > printer default plate > first plate of the printer. A candidate the
     * printer does not offer is skipped when [offered] is known (empty = the printer has no choice: the first candidate wins).
     */
    fun effective(plateOverride: String?, projectPlate: String?, printerDefault: String?, offered: List<String> = emptyList()): String? {
        val candidates = listOf(plateOverride, projectPlate, printerDefault).mapNotNull { normalize(it) }
        return candidates.firstOrNull { offered.isEmpty() || it in offered } ?: offered.firstOrNull()
    }

    /** AC14: the plate type survives a printer switch only when the new printer offers it ([offered] empty = a printer without a plate choice: cleared). */
    fun keptOnPrinterSwitch(plateType: String?, offered: List<String>): String? = normalize(plateType)?.takeIf { it in offered }

    /**
     * AC15 migration on open (no format bump): a printer project change `curr_bed_type` becomes the plate type (an own plate type wins) and
     * leaves the printer changes, also those a pending transfer holds.
     */
    fun migrated(file: ProjectFile): ProjectFile {
        val moved = file.changes.printer[KEY]
        val pendingHas = file.pendingTransfer?.let { KEY in it.changes.printer || KEY in it.oldSaved.printer } == true
        if (moved == null && !pendingHas) return file
        return file.copy(
            plateType = file.plateType ?: normalize(moved),
            changes = file.changes.copy(printer = file.changes.printer - KEY),
            pendingTransfer = file.pendingTransfer?.let { p ->
                p.copy(changes = p.changes.copy(printer = p.changes.printer - KEY), oldSaved = p.oldSaved.copy(printer = p.oldSaved.printer - KEY))
            },
        )
    }
}
