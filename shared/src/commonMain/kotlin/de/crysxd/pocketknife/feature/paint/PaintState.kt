package de.crysxd.pocketknife.feature.paint

/** Brushes of the paint workspace (painting spec AC8): Supports has [AddSupport] / [BlockSupport], Seam has [SeamHere] / [NoSeam], both [Erase]. */
enum class PaintBrush(val mode: PaintMode?, val state: Int) {
    AddSupport(PaintMode.Supports, 1),
    BlockSupport(PaintMode.Supports, 2),
    SeamHere(PaintMode.Seam, 1),
    NoSeam(PaintMode.Seam, 2),

    /** Valid in both modes: state none. */
    Erase(null, 0),
}

/** The paint tool (AC35): the brush, or Orca's smart fill (a tap fills the connected area). Both paint with the selected brush's state. */
enum class PaintTool { Brush, Fill }

/** Swatch of a brush / legend row; colours and hatching are UI constants per swatch (Add #16A34A, Block #7C3AED hatched, Seam #0891B2, NoSeam #DB2777 hatched). */
enum class PaintSwatch { Add, Block, Seam, NoSeam, Erase }

data class PaintModeOption(val id: PaintMode, val label: String, val selected: Boolean)

data class PaintToolOption(val id: PaintTool, val label: String, val selected: Boolean)

data class PaintBrushOption(val id: PaintBrush, val label: String, val swatch: PaintSwatch, val selected: Boolean)

/** AC26: amber banner above the bottom panel while support paint exists and support is off. */
data class PaintWarningState(val text: String, val actionLabel: String)

/** AC32: "Paint with finger" toggle, shown only in pen mode. */
data class PaintFingerToggleState(val label: String, val on: Boolean)

/**
 * AC10: a row of the tablet sidebar's "ON THIS MODEL" list. [value] is "Painted" or "None" (colour: "Part color", "Part color, painted", "Painted").
 * Color mode (color-painting AC15): a slot row has [color] (0xAARRGGBB, [swatch] is [PaintSwatch.Erase] and unused then); null for the other rows.
 */
data class PaintLegendRow(val label: String, val swatch: PaintSwatch, val value: String, val dimmed: Boolean, val color: Long? = null)

/** Color painting AC3: one swatch of the slot row. */
data class PaintSlotSwatch(
    /** 1-based. */
    val slot: Int,
    /** "2". */
    val number: String,
    /** 0xAARRGGBB slot colour. */
    val color: Long,
    /** The number is drawn in black (light colour), else white. */
    val darkNumber: Boolean,
    /** "Part" (AC4), null = none. */
    val partTag: String?,
    val selected: Boolean,
    /** AC11: 55 % + Pro badge; a tap opens the paywall and selects the slot once granted. */
    val locked: Boolean,
    /** "Slot 2, Polymaker PolyTerra PLA[, part color]". */
    val accessibilityLabel: String,
)

/** Color painting AC3: the Erase circle (checkerboard). */
data class PaintEraseOption(val selected: Boolean, val accessibilityLabel: String)

/** Color painting AC8 / AC9 / AC11: "+" ([wide] false) or "Add a color" (one slot). */
data class PaintAddSlotButton(
    val wide: Boolean,
    /** "Add a color" / accessibility label "Add a filament slot" for "+". */
    val label: String,
    /** AC11: Pro badge / pill (free users). */
    val pro: Boolean,
    /** The text of the Pro pill / the badge's accessibility label ("Pro"). */
    val proLabel: String = "Pro",
)

/** Color painting AC5 / AC8 / AC11: the 12 pt line under the row. [dotColor] null = dashed empty dot (Erase) or no dot (one slot, free part slot line shows the dot). */
data class PaintSlotLine(val text: String, val dotColor: Long?)

/**
 * Color painting AC3: the slot row that replaces the three brush tiles in Color mode.
 */
data class PaintSlotRowState(
    /** "Filament slot to paint with". */
    val accessibilityLabel: String,
    val swatches: List<PaintSlotSwatch>,
    val erase: PaintEraseOption,
    /** Null at 24 slots / on a tool changer. */
    val add: PaintAddSlotButton?,
    /** More than 12 slots: one scrolling line with a fade at the right edge, else the swatches wrap. */
    val scrolls: Boolean,
    val line: PaintSlotLine,
)

/**
 * Color painting AC9: the Add slot sheet (phone: sheet from the bottom, tablet: centred card). The list pieces are the Filaments tab's
 * ([de.crysxd.pocketknife.feature.filaments.FilamentsViewModel.listPieces]): same rows, search and chips; a row's `slotBadges` give "In slot N".
 * Intents: `onPaintAddSlotSearchChanged`, `onPaintAddSlotTypeChipPicked`, `onPaintAddSlotPicked`, `onPaintAddSlotDismissed`.
 */
data class PaintAddSlotSheetState(
    /** "Add slot 5". */
    val title: String,
    /** "It becomes your brush". */
    val subtitle: String,
    val cancelLabel: String,
    val search: de.crysxd.pocketknife.feature.sheet.SheetSearchState?,
    val typeChips: List<de.crysxd.pocketknife.feature.filaments.FilamentTypeChip>,
    val sections: List<de.crysxd.pocketknife.feature.filaments.FilamentSection>,
    val empty: de.crysxd.pocketknife.feature.sheet.SheetEmptyState?,
)

/** AC27: the choice behind "Enable support" (iOS: confirmation dialog / popover, Android: dropdown menu). */
data class EnableSupportChoiceState(val title: String, val objectLabel: String, val projectLabel: String, val cancelLabel: String)

/**
 * Render-ready state of the paint workspace (State contract), [EditorState.paint]; null = closed.
 * The UI draws it 1:1 and calls the `onPaint*` intents of the editor view model.
 */
data class PaintState(
    /** "Paint". */
    val title: String,
    /** The object's name. */
    val subtitle: String,
    val cancelLabel: String,
    val doneLabel: String,
    /** False while preparing or while the paint is being written. */
    val doneEnabled: Boolean,
    /** AC5: show [preparingText] instead of the tools. */
    val preparing: Boolean,
    val preparingText: String,
    /** AC9: hint chip text, null = hidden. */
    val hint: String?,
    val warning: PaintWarningState?,
    val modes: List<PaintModeOption>,
    /** Accessibility label of the trash button under Undo ("Clear support paint" / "Clear seam paint"). */
    val clearAccessibilityLabel: String,
    val clearEnabled: Boolean,
    /** The three brushes of the current mode (selected one has the accent ring); empty in Color (see [slotRow]). */
    val brushes: List<PaintBrushOption>,
    /** Color painting AC3: the slot row, non-null only in Color mode (replaces [brushes]). */
    val slotRow: PaintSlotRowState? = null,
    /** Color painting AC9: the Add slot sheet, null = closed. */
    val addSlotSheet: PaintAddSlotSheetState? = null,
    /** AC35: icon-only Brush | Fill segmented control left of the slider; [PaintToolOption.label] is its accessibility label. */
    val tools: List<PaintToolOption>,
    /** AC35: the Fill tool is selected: the UI shows the angle slider instead of the size slider. */
    val fillSelected: Boolean,
    /** AC36: smart fill angle, 0 to 90 degrees. */
    val fillAngleDeg: Int,
    val fillAngleMinDeg: Int,
    val fillAngleMaxDeg: Int,
    /** "30°". */
    val fillAngleLabel: String,
    /** Small label above the slider of the row: "Brush size" or "Stop at edges sharper than". */
    val sliderLabel: String,
    val sizeMm: Int,
    val sizeMinMm: Int,
    val sizeMaxMm: Int,
    /** "4 mm". */
    val sizeLabel: String,
    val undoEnabled: Boolean,
    val undoAccessibilityLabel: String,
    val fingerToggle: PaintFingerToggleState?,
    /** AC10: four rows (tablet layouts render them, phones ignore them). */
    val legend: List<PaintLegendRow>,
    val legendTitle: String,
    val enableSupportChoice: EnableSupportChoiceState?,
)
