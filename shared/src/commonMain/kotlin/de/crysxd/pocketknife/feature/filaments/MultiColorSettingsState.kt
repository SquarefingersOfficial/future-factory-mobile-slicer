package de.crysxd.pocketknife.feature.filaments

import de.crysxd.pocketknife.feature.editor.PrimeTowerState

/**
 * What the editor tells the Filaments tab about the multi-color settings tab (multi-color spec AC46 to AC52,
 * [FilamentsViewModel.setMultiColor]): the prime tower as the canvas panel shows it, and the flushing volumes.
 */
data class MultiColorData(
    val tower: PrimeTowerState?,
    val flush: FlushData?,
)

/**
 * Flushing volumes as Orca's dialog has them. [matrix] = what the engine uses (the project's edited matrix, else [auto]), raw mm3, nozzle-major,
 * row = from; the dialog shows value * multiplier. [auto] null = the engine has not answered yet.
 */
data class FlushData(
    val isAuto: Boolean,
    val n: Int,
    val nozzles: Int,
    val matrix: List<Double>,
    val autoMatrix: List<Double>?,
    val multiplier: List<Double>,
    val maxVolume: Double,
)

/** The tab after the slot tabs ([SlotTrayState.settingsTab]). The tab keeps the slot tabs' geometry: icon only while inactive, icon and [label] while active. */
data class SettingsTabState(
    val label: String,
    val a11y: String,
    val active: Boolean,
    /** Background of the active tab (0xAARRGGBB, the panel's neutral tint); null = transparent. */
    val tint: Long?,
)

/** Content of the selected settings tab (the tinted panel replaces the slot's filament list). */
data class MultiColorSettingsState(
    /** "Prime tower": null = the section is not offered (no estimate and no print values yet). */
    val tower: TowerSection?,
    val flush: FlushSection?,
)

data class TowerSection(
    val sectionTitle: String,
    /** The canvas panel's state: switch, width and brim steppers, "All prime tower settings". */
    val panel: PrimeTowerState,
)

/** "Flushing" on the tab: Auto, Multiplier and, with Auto off, the row that opens the matrix sheet ([sheet]). */
data class FlushSection(
    val sectionTitle: String,
    val autoLabel: String,
    val autoHint: String,
    /** Auto from colors is on (named `isAuto`: `auto` is a C++ keyword the ObjC export would rename). */
    val isAuto: Boolean,
    val multiplierTitle: String,
    /** "0.3" */
    val multiplierValue: String,
    val canLower: Boolean,
    val canHigher: Boolean,
    val lowerA11y: String,
    val higherA11y: String,
    /** The engine's matrix is not there yet. */
    val loading: Boolean,
    /** "Flushing volumes" row with its value and a chevron; null with Auto on (the values have no effect then). */
    val tableRow: FlushTableRow?,
    /** The open matrix sheet; null = closed (and always with Auto on). */
    val sheet: FlushSheetState?,
)

data class FlushTableRow(
    val title: String,
    /** "3 x 3" (multiplication sign), or "Edited" once a value differs from the colour based one. */
    val value: String,
    val a11y: String,
)

/** The "Flushing volumes" sheet: nozzle selector, note, the matrix and its edit field. Done closes it, Reset to auto turns Auto on and closes it. */
data class FlushSheetState(
    val title: String,
    val doneLabel: String,
    val resetLabel: String,
    /** "Left nozzle" / "Right nozzle" with several nozzles (H2D), empty otherwise. */
    val nozzles: List<FlushNozzle>,
    /** "From \ To" corner of the matrix. */
    val corner: String,
    val unitNote: String,
    /** Column headers (slot number + colour); the row headers are the same slots. */
    val slots: List<FlushHeader>,
    /** One row per from-slot; empty while the engine's matrix is not there yet. */
    val rows: List<FlushRow>,
    val loading: Boolean,
    val loadingText: String,
    val edit: FlushEditState?,
)

data class FlushNozzle(val index: Int, val label: String, val selected: Boolean)

data class FlushHeader(val number: String, val color: Long, val a11y: String)

data class FlushRow(val cells: List<FlushCell>)

data class FlushCell(
    /** "-" on the diagonal, else the volume in mm3. */
    val text: String,
    val diagonal: Boolean,
    /** Differs from what the colours give (drawn in the accent colour, like Orca's orange). */
    val edited: Boolean,
    val a11y: String,
)

/** The number field of one cell. [text] is what the user typed; [valid] false = outside [range], Save is off. */
data class FlushEditState(
    val title: String,
    val text: String,
    val range: String,
    val valid: Boolean,
    val saveLabel: String,
    val cancelLabel: String,
)
