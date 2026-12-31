package de.crysxd.pocketknife.feature.arrange

/** Panels of the Arrange sheet (AC11). */
enum class ArrangePanel { Tools, Move, Rotate, Scale, Copy }

/** Tiles of the tools grid, 4 columns: Move, Rotate, Scale, Lay on face / Paint, Copy, Cut, Delete (painting AC1, multi-plate AC17). */
enum class ArrangeTool { Move, Rotate, Scale, LayOnFace, Paint, Copy, Cut, Delete }

/** Nudge pad (AC14): up = Y+, down = Y-, left = X-, right = X+. */
enum class NudgeDirection { Up, Down, Left, Right }

data class ArrangeToolState(
    val tool: ArrangeTool,
    val label: String,
    val enabled: Boolean,
    /** Delete: drawn in the destructive colour. */
    val destructive: Boolean = false,
    /** Pro badge text on the tile (pro.md AC5: Copy for Free and Trial), null = none. */
    val badge: String? = null,
    /** Painting AC3: small green dot on the Paint tile while the object has paint; accessibility label [dotLabel] ("Painted"). */
    val dot: Boolean = false,
    val dotLabel: String? = null,
)

/** Note under the tools grid (instances.md AC5 / AC6). [error] = drawn in the destructive colour. */
data class ToolNote(val text: String, val error: Boolean)

/** The "…" menu of a selected clone (instances.md AC10). */
data class CloneMenuState(
    val accessibilityLabel: String,
    /** "3DBenchy.stl · clone 3 of 12". */
    val header: String,
    val makeIndependentLabel: String,
    val makeIndependentSub: String,
    /** "Delete all 12 clones". */
    val deleteAllLabel: String,
    /** "Delete other 10 clones": keeps the selected one. */
    val deleteOthersLabel: String,
    val deleteThisLabel: String,
)

/**
 * The Arrange sheet (spec arrange-objects.md, State contract), render-ready: present while an object is selected (AC7), null otherwise.
 * Which of [move] / [rotate] / [scale] / [duplicate] is non-null follows [panel].
 */
data class ArrangeState(
    /** Selected object name (the UI truncates in the middle). */
    val title: String,
    /** "5 parts" (the header opens the Objects sheet, multi-color AC10) or "Clone 3 of 12" for a clone (instances.md AC8). */
    val countLabel: String,
    /** [countLabel] in the accent colour (a clone). */
    val countAccent: Boolean,
    /** "Plate defaults" / "2 overrides" / "Shared by 12 clones". */
    val settingsSummary: String,
    /** The Filament tile next to Settings (multi-plate AC33). */
    val filament: ArrangeFilamentState,
    val panel: ArrangePanel,
    val tools: List<ArrangeToolState>,
    /** [tools] as grid rows (4 tiles, then Scale + Delete); the UI draws the rows as given. */
    val toolRows: List<List<ArrangeToolState>>,
    /** Filament colour of the selected model (ARGB), the dot in the header. */
    val dotColor: Long,
    val move: MovePanelState?,
    val rotate: RotatePanelState?,
    val scale: ScalePanelState?,
    val copyPanel: CopyPanelState?,
    /** No room / too big (instances.md AC5, AC6), shown under the tools grid; null = none. */
    val toolNote: ToolNote?,
    /** Non-null only for a clone: the "…" button next to the title opens it. */
    val cloneMenu: CloneMenuState?,
    val doneLabel: String,
    val backToToolsLabel: String,
    /** Panel heading ("Move"); the tools menu has none. */
    val panelTitle: String,
    val labels: ArrangeLabels,
    /** Numeric field being edited (a tap on a position / angle / % / size field), null = none. */
    val fieldDialog: FieldDialogState?,
)

/** Filament tile of the Arrange sheet (multi-plate AC33): tap = [de.crysxd.pocketknife.feature.editor.EditorViewModel.onArrangeFilamentClicked]. */
data class ArrangeFilamentState(
    /** "Filament". */
    val label: String,
    /** The filament name of the slot, or "2 filaments" when the parts use different slots. */
    val value: String,
    /** One colour (ARGB), or one per distinct slot (split dot). */
    val colors: List<Long>,
    val accessibilityLabel: String,
    val enabled: Boolean,
    /** The slot picker while it is anchored to this tile (null = closed); the UI shows it as a popup on the tile. */
    val picker: de.crysxd.pocketknife.feature.editor.SlotPickerState?,
)

/** Static texts and accessibility labels of the sheet. */
data class ArrangeLabels(
    val menuA11y: String,
    val settingsLabel: String,
    val nudgeUpA11y: String,
    val nudgeDownA11y: String,
    val nudgeLeftA11y: String,
    val nudgeRightA11y: String,
    val rotateLeftA11y: String,
    val rotateRightA11y: String,
    val scaleDownA11y: String,
    val scaleUpA11y: String,
    val copiesLabel: String,
    val fewerCopiesA11y: String,
    val moreCopiesA11y: String,
)

/** Numeric fields of the panels (tap to type, AC14 / AC15 / AC17 / AC18). */
enum class ArrangeField { PositionX, PositionY, Angle, Scale, ScaleX, ScaleY, ScaleZ, SizeX, SizeY, SizeZ }

/** A tappable value. [label] is the caption ("X"), [value] what is shown ("120 mm"). */
data class ArrangeFieldState(
    val field: ArrangeField,
    val label: String,
    val value: String,
    val a11y: String,
)

/** Alert with a numeric text field; commit with onFieldConfirmed, dismiss with onFieldDismissed. */
data class FieldDialogState(
    val title: String,
    val text: String,
    val confirmLabel: String,
    val cancelLabel: String,
)

data class MovePanelState(
    /** Footprint centre in bed coordinates, "120" / "12.5". */
    val xLabel: String,
    val yLabel: String,
    /** "10 mm". */
    val stepLabel: String,
    val centerLabel: String,
    val xField: ArrangeFieldState,
    val yField: ArrangeFieldState,
)

data class RotateAxisState(
    val axis: PlateAxis,
    /** "Z". */
    val label: String,
    /** "Spin". */
    val hint: String,
    /** "45°". */
    val angleLabel: String,
    /** Angle is not 0: drawn in the accent colour. */
    val accent: Boolean,
    val active: Boolean,
)

data class RotatePanelState(
    /** In the order Z, X, Y. */
    val axes: List<RotateAxisState>,
    /** Angle of the active axis, tappable to type. */
    val valueLabel: String,
    /** "15°". */
    val stepLabel: String,
    val resetEnabled: Boolean,
    val resetLabel: String,
    val valueField: ArrangeFieldState,
)

data class ScalePanelState(
    /** "Keep proportions" is on. */
    val locked: Boolean,
    val lockLabel: String,
    /** "100 %" (shown while locked). */
    val uniformLabel: String,
    /** X, Y, Z "100 %" (shown while unlocked). */
    val axisLabels: List<String>,
    /** Resulting size X, Y, Z "20 mm". */
    val sizeLabels: List<String>,
    /** "5 %". */
    val stepLabel: String,
    val resetEnabled: Boolean,
    val fitLabel: String,
    val resetLabel: String,
    val uniformField: ArrangeFieldState,
    /** X, Y, Z percent fields (shown while unlocked). */
    val axisFields: List<ArrangeFieldState>,
    /** Size X, Y, Z in mm. */
    val sizeFields: List<ArrangeFieldState>,
)

/** The Copy panel (instances.md AC2, AC4); "Link copies" on adds clones, off adds independent copies. */
data class CopyPanelState(
    val copies: Int,
    val copiesLabel: String,
    /** "4 more fit on the bed" / "Only 4 fit on the bed" / "No room on the bed"; "Calculating copies…" while the fit is still being worked out. */
    val hint: String,
    val hintError: Boolean,
    /** The fit is being worked out: a small spinner in front of [hint]. */
    val hintBusy: Boolean,
    /** "Link copies" switch. */
    val linkLabel: String,
    /** "Clones share settings and filament with the original" / "Each copy is its own model with its own settings". */
    val linkSub: String,
    val linked: Boolean,
    /** "Arrange all afterwards" switch: Arrange all after Add. */
    val arrangeLabel: String,
    val arrangeSub: String,
    val arrangeAfter: Boolean,
    val minusEnabled: Boolean,
    val plusEnabled: Boolean,
    /** "Add 1 clone" / "Add 3 copies": the stepper count, also above what fits. */
    val addLabel: String,
    /** False while a previous add / arrange still runs. */
    val addEnabled: Boolean,
    /** "Fill bed · 24" / "Fill bed" (count not worked out yet) / "Bed is full" (AC3). */
    val fillLabel: String,
    val fillEnabled: Boolean,
    /** Fill bed runs: the button shows a spinner instead of its icon and reads "Filling…". */
    val fillBusy: Boolean,
)

/** Lay on face mode (AC20): full screen, the selected object alone. */
data class LayOnFaceState(
    val title: String,
    /** "Drag to turn · tap the face that goes down". */
    val hint: String,
    val cardTitle: String,
    val cardText: String,
    val applyLabel: String,
    val applyEnabled: Boolean,
    val cancelLabel: String,
    val resetViewLabel: String,
)

/** "Arrange all" (AC27): its own button in the top bar on tablets, in the "…" menu's Tools section on phones. */
data class ArrangeAllState(
    val visible: Boolean,
    val enabled: Boolean,
    val label: String,
    val accessibilityLabel: String,
    /** The top bar shows the button (tablet-layout AC30), also while there is nothing to arrange. */
    val inTopBar: Boolean = false,
) {
    val canArrange: Boolean get() = visible && enabled
}

/** AC6 dialog "Some models are outside the bed". */
data class OutsideBedDialogState(
    val title: String,
    val message: String,
    val arrangeLabel: String,
    val cancelLabel: String,
)
