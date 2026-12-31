package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.core.BlockingLoaderState
import de.crysxd.pocketknife.canvas.CanvasState
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.arrange.ArrangeAllState
import de.crysxd.pocketknife.feature.arrange.ArrangeState
import de.crysxd.pocketknife.feature.arrange.LayOnFaceState
import de.crysxd.pocketknife.feature.arrange.OutsideBedDialogState
import de.crysxd.pocketknife.feature.project.MenuItemState
import de.crysxd.pocketknife.feature.project.RenameDialogState
import de.crysxd.pocketknife.feature.project.ToastState

/** Tabs of the floating tab bar. Slice is the editor itself; the others open a sheet above the tab bar. */
enum class Tab { Slice, Printer, Filaments, Settings }

/**
 * Render-ready state of the editor screen (slice-loop spec). UIs show it 1:1 and forward intents.
 * Colors are 0xAARRGGBB.
 */
data class EditorState(
    /**
     * Top-left back button, always shown (projects AC17): in Preview back to edit (discards the slice),
     * otherwise leaves the editor. System back / swipe-back call the same intent.
     * Split view: null while the sidebar is visible (its own back row does this) and in lay on face / paint (chip-navigation AC18).
     */
    val backButton: BackButtonState?,
    val addButton: AddButtonState,
    /** Cube button in the top area + its view chips (camera presets). */
    val views: ViewsMenuState,
    /** Setup chips (chip-navigation AC1, AC11): in the visible sidebar, else at the bottom; null while laying on face or painting. */
    val navBar: NavBarState?,
    val sheet: SheetState?,
    val canvas: CanvasState,
    /** Empty plate card (empty-plate.md AC1): shown instead of the Slice button while nothing is on the plate; null otherwise. */
    val emptyPlate: EmptyPlateState?,
    /** Explains why Slice is disabled (model too big), null otherwise. */
    val hint: String?,
    /** AC27: non-blocking warning above the Slice button (model overlaps an excluded area), null otherwise. */
    val warning: String?,
    /** Null while slicing or in preview. */
    val sliceButton: ButtonState?,
    val progress: ProgressState?,
    val preview: PreviewState?,
    /** Covers the screen and blocks input (import). */
    val blockingLoader: BlockingLoaderState?,
    val dialog: DialogState?,
    /** AC10: the printer change switched a profile that had changes: Transfer / Discard (the switch happened either way). */
    val changesPrompt: de.crysxd.pocketknife.feature.project.SwitchPromptState?,
    /** AC26: sheet "Printer G-code has an error" with Edit / Close, null otherwise. */
    val gcodeError: GcodeErrorState?,
    /** UI shows the system picker (STL, 3MF, ZIP) while true and answers with onFilePicked / onFilePickCancelled. */
    val filePicker: Boolean,
    /** Add-model AC3: explanation sheet of the picked add source, null = closed. Dismiss → onAddSourceDismissed. */
    val addSourceSheet: AddSourceSheetState? = null,
    /** Add model AC1: the sheet of the "+" button, null = closed. Row -> onAddSourcePicked, tile -> onHandyModelPicked, dismiss -> onAddSheetDismissed. */
    val addSheet: AddSheetState? = null,
    /** Zip-picker AC1: the ZIP picker sheet, null = closed. Import -> onZipImportClicked, dismiss -> onZipPickerDismissed. */
    val zipPicker: de.crysxd.pocketknife.feature.project.ZipPickerState? = null,
    /** Add-model AC4: UI opens this URL in the browser once and answers with onUrlOpened. */
    val openUrl: String? = null,
    /** UI shows the system share sheet while non-null and answers with onShareDismissed. */
    val share: ShareState?,
    /** Incremented on success; UI plays a light haptic on every change (AC11). */
    val successHaptic: Int,
    /** Background slicing AC1: show the system notification prompt → onNotificationPermissionResult(granted). */
    val notificationPermissionRequest: Boolean,
    /** Background slicing AC1: explainer sheet before the system prompt (Allow / Not now / dismiss). */
    val notificationExplainer: NotificationExplainerState?,
    /** "…" project menu (projects AC21); null until the project exists (first import). */
    val projectMenu: ProjectMenuState?,
    val renameDialog: RenameDialogState?,
    val toast: ToastState?,
    /** The Arrange sheet (arrange-objects AC7): non-null while a model is selected. The UI shows it in place of the Slice button card. */
    val arrange: ArrangeState?,
    /** Lay on face mode (AC20), full screen; [arrange] is null meanwhile. */
    val layOnFace: LayOnFaceState?,
    /** Paint workspace, full screen; [arrange] is null meanwhile. Null = closed. */
    val paint: de.crysxd.pocketknife.feature.paint.PaintState? = null,
    /** Painting AC28: the Enable support choice opened from the plate / result warning (the workspace has its own in [paint]). */
    val enableSupportChoice: de.crysxd.pocketknife.feature.paint.EnableSupportChoiceState? = null,
    /** Painting AC28: "Enable support" button of [warning] (onEnableSupportWarningClicked), null = none. */
    val warningActionLabel: String? = null,
    /** "Arrange all" (AC27); [ArrangeAllState.visible] = there is something to arrange in the edit state. */
    val arrangeAll: ArrangeAllState,
    /** Top bar Undo (arrange-objects AC26): in the edit state, enabled while the undo stack is not empty, also with nothing selected. */
    val undo: UndoButtonState,
    /** AC6: "Some models are outside the bed" with Arrange all / Cancel (onOutsideBedArrangeAll / onOutsideBedCancelled). */
    val outsideBedDialog: OutsideBedDialogState?,
    /** Model settings of the selected model (AC24): the settings editor over the per-object subset of the print schema, null = closed. */
    val modelSettings: de.crysxd.pocketknife.settings.editor.SettingsEditor? = null,
    /**
     * False until the project and its first model are ready (or a short timeout passed). Hosts keep the editor
     * mounted but hidden and navigate to it only once this is true, so it never shows a half-loaded plate.
     */
    val loaded: Boolean,
    /** Last layout the UI reported (onWindowLayoutChanged); the UI renders by it, never by its own width checks. */
    val layout: de.crysxd.pocketknife.core.WindowLayout = de.crysxd.pocketknife.core.WindowLayout.Compact,
    /** Split view sidebar (tablet-layout AC6); non-null in Expanded only. */
    val sidebar: SidebarState? = null,
    /** Multi-color AC10: "Objects · N parts" + Slice bar on phones (replaces the Slice button card); null with an empty plate, while an object is selected, slicing or in preview. */
    val objectsBar: ObjectsBarState? = null,
    /** Multi-color AC11: the Objects sheet (phone) while open, null otherwise. Dismiss -> onObjectsDismissed. */
    val objects: ObjectListState? = null,
    /** Multi-color AC17: the prime tower panel while the tower is selected, null otherwise. */
    val tower: PrimeTowerState? = null,
    /** Multi-color AC19: the "Can't slice this plate" sheet while open, null otherwise. Dismiss -> onCantSliceDismissed. */
    val cantSlice: CantSliceState? = null,
    /** Multi-color AC44: the "Slice in one color?" sheet for a free user, null otherwise. Dismiss -> onSliceGateDismissed. */
    val sliceGate: SliceGateState? = null,
    /** Multi-color AC38: the "Match filaments" sheet of a multi-filament 3MF, null otherwise. Intents onMatch*. */
    val matchFilaments: de.crysxd.pocketknife.feature.project.MatchFilamentsState? = null,
    /** Multi-plate AC1: the plate dropdown (phone: next to Back, split view: first in the canvas' top row); null only in a new project's first moments. */
    val plateSwitcher: PlateSwitcherState? = null,
    /** Multi-plate AC2: the plate menu while open (scrim tap -> onPlateMenuDismissed). */
    val plateMenu: PlateMenuState? = null,
    /** Multi-plate AC34: Plate settings (the settings editor over the plate's name and options), null = closed. */
    val plateSettings: de.crysxd.pocketknife.settings.editor.SettingsEditor? = null,
    /** Multi-plate AC7: the delete confirmation while open. */
    val plateDelete: PlateDeleteConfirmState? = null,
    /** Multi-plate AC28: the overview sheet while open. */
    val platesOverview: PlatesOverviewState? = null,
    /** Store review AC7: one-shot, the UI calls the store's review API once and answers onReviewRequestHandled. */
    val requestReview: Boolean = false,
    /** Mac spec AC14: the keyboard shortcuts; the UI handles a key while its entry is enabled and calls onShortcut. */
    val shortcuts: List<ShortcutState> = emptyList(),
    /** Mac spec AC19 to AC24: the right-click menu, null while closed. Pick -> onContextMenuItemPicked, else onContextMenuDismissed. */
    val contextMenu: ContextMenuState? = null,
) {
    /**
     * Chip navigation AC14: the split view shows [sheet] in a card around the chips while the sidebar is hidden (else the sidebar shows it;
     * without a split view it covers the screen, AC5).
     */
    val sheetFloats: Boolean get() = sheet != null && sidebar?.visible == false

    /**
     * tablet-layout AC22, AC24: the split view shows hint, warning, Slice button and progress card in the canvas' lower right corner, with the
     * sidebar shown or hidden. Print / Export of the preview are not part of it.
     */
    val actionInCorner: Boolean
        get() = sidebar != null && preview == null && layOnFace == null && paint == null &&
            (sliceButton != null || hint != null || warning != null || progress != null)
}

/** Colour of a status line (multi-plate AC3). */
enum class Tone { Neutral, Success, Accent, Error }

/**
 * A plate's picture: the file [imagePath] (null = none yet: the UI draws a bed tile in [color], the plate's first object colour);
 * [imageVersion] goes up whenever the file is rewritten (same path). [empty] = no objects: the UI draws a light tile with a dashed
 * outline instead (the dark tile looked odd for an empty plate).
 */
data class PlateThumbState(val imagePath: String?, val imageVersion: Int, val color: Long, val empty: Boolean)

/** Multi-plate AC1: dropdown pill. Tap = onPlateMenuClicked. */
data class PlateSwitcherState(
    val name: String,
    /** "Plate 2 of 3". */
    val subtitle: String,
    val thumbnail: PlateThumbState,
    /** False while slicing or importing. */
    val enabled: Boolean,
    val accessibilityLabel: String,
    /** The current plate is locked: a padlock badge on the thumbnail. */
    val locked: Boolean = false,
)

/** The plate sheet (was a dropdown menu). [title] "Plates", [doneLabel] closes it (= onPlateMenuDismissed). */
data class PlateMenuState(
    val title: String,
    val doneLabel: String,
    /** "3 plates in Dragon project" or "3 plates · all sliced". */
    val header: String,
    /** Totals of the plates with a current result: "Total 4h 05m · 55.6 g", partial "2 of 3 plates sliced · 3h 17m · 45.8 g"; null = none sliced or one plate. */
    val summary: String?,
    val rows: List<PlateRowState>,
    val addLabel: String,
    /** AC27: "Overview of all plates" item above Add plate = onPlatesOverviewClicked; null = hidden. */
    val overviewLabel: String? = null,
    /** Action row "Arrange all plates" = onArrangeAllPlates (closes the sheet). */
    val arrangeLabel: String = "",
    val arrangeEnabled: Boolean = false,
    /** Action row "Delete empty plates" = onDeleteEmptyPlatesClicked (enabled with an empty plate and more than one plate). */
    val deleteEmptyLabel: String = "",
    val deleteEmptyEnabled: Boolean = false,
    /** Small secondary text under the action card: "Locked plates are skipped for arranging all plates." */
    val footnote: String? = null,
    /** AC2a: split view = a popover pointing at the dropdown pill, without Done; else the sheet. */
    val popover: Boolean = false,
)

/** Row of the plate menu: tap = onPlatePicked(id), settings = onPlateSettingsClicked(id), trash = onPlateDeleteClicked(id). */
data class PlateRowState(
    val id: String,
    val name: String,
    val status: String,
    val statusTone: Tone,
    val current: Boolean,
    val thumbnail: PlateThumbState,
    val settingsLabel: String,
    val deleteLabel: String,
    val deleteEnabled: Boolean,
    /** AC29: the toggle left of the pen = onPlateLockToggled(id); a closed padlock after the name while locked. */
    val locked: Boolean = false,
    /** A11y "Lock <name>" / "Unlock <name>". */
    val lockLabel: String = "",
)

/** AC28: a tile of the overview ("55.6 g" over "18.66 m"). */
data class StatTileState(val value: String, val caption: String)

/** AC28: slot row of the FILAMENT table; the pairs are grams over metres, "\u2013" when there is no breakdown. */
data class OverviewFilamentRowState(
    val color: Long,
    val name: String,
    val modelGrams: String,
    val modelLength: String,
    val supportGrams: String,
    val supportLength: String,
    val totalGrams: String,
    val totalLength: String,
)

/** AC28: PLATES row; tap = onPlatePicked(id). [sliced] draws the check badge as in the plate menu. */
data class OverviewPlateRowState(
    val id: String,
    val name: String,
    val sub: String,
    val time: String,
    val thumbnail: PlateThumbState,
    val sliced: Boolean,
)

/** AC28: the "All plates" sheet; Done = onPlatesOverviewDismissed. */
data class PlatesOverviewState(
    val title: String,
    val subtitle: String,
    val doneLabel: String,
    val stats: List<StatTileState>,
    val filamentHeader: String,
    val modelLabel: String,
    val supportLabel: String,
    val totalLabel: String,
    val filamentRows: List<OverviewFilamentRowState>,
    val platesHeader: String,
    val plateRows: List<OverviewPlateRowState>,
)

data class PlateDeleteConfirmState(
    val title: String,
    val message: String,
    val deleteLabel: String,
    val cancelLabel: String,
)

/**
 * The prime tower panel (multi-color AC17, AC18), render-ready. [error] = the tower touches an object or leaves the bed: [errorText] +
 * [placeLabel] ("Place automatically", `onTowerPlaceAutomatically`) show, the icon turns red.
 */
data class PrimeTowerState(
    val title: String,
    /** "Back right · 45 × 45 mm", "Off" or "Touches Keychain.stl". */
    val subtitle: String,
    val error: Boolean,
    val errorText: String?,
    val placeLabel: String,
    val on: Boolean,
    val switchHint: String,
    /** "Wall type" row between the switch and the width (Rib / Rectangle / Cone, like Orca); tap on an option = onTowerWallTypeSelected(id). */
    val wallTitle: String,
    /** Label of the current wall type. */
    val wallValue: String,
    val wallOptions: List<TowerWallOption>,
    val wallA11y: String,
    val widthTitle: String,
    val widthValue: String,
    /** False with Rib walls: the engine sizes a square tower from the flush volume and ignores the width, so the row is hidden. */
    val widthShown: Boolean,
    val canNarrower: Boolean,
    val canWider: Boolean,
    val brimTitle: String,
    val brimValue: String,
    val canSmaller: Boolean,
    val canBigger: Boolean,
    val narrowerA11y: String,
    val widerA11y: String,
    val smallerA11y: String,
    val biggerA11y: String,
    val allSettingsLabel: String,
    val doneLabel: String,
    val accessibilityLabel: String,
)

/** One choice of the prime tower's wall type menu. [id] = Orca's `wipe_tower_wall_type` value (rib, rectangle, cone). */
data class TowerWallOption(val id: String, val label: String, val selected: Boolean)

/** Sidebar of the Expanded editor. The chip content ([EditorState.sheet]) and the setup chips ([EditorState.navBar]) are rendered inside it by the UI. */
data class SidebarState(
    /** False while the user hid it (AC16) and during lay on face; the UI then shows the floating "Show sidebar" button. */
    val visible: Boolean,
    /** "Projects" / "Back to editing"; "Objects" / "Preview" while chip content is open. Tap = onBackClicked. */
    val backLabel: String,
    /** "Hide sidebar" / "Show sidebar"; tap = onSidebarToggleClicked. */
    val toggleAccessibilityLabel: String,
    /** The object card (multi-color AC10: replaces the Models list) in the edit state without chip content, null otherwise. */
    val objects: ObjectListState?,
    /** "Preview": title above the print time / filament tiles in preview (same style as the sheet titles), null otherwise. */
    val previewTitle: String? = null,
)

/** "…" bottom sheet: Project section ([items], projects AC21) and Tools section ([tools], empty outside the edit state). */
data class ProjectMenuState(
    /** The split view shows it as a popover at its button (tablet-layout AC27), phones as a sheet. */
    val popover: Boolean = false,
    val accessibilityLabel: String,
    val projectTitle: String,
    val items: List<MenuItemState>,
    val toolsTitle: String,
    val tools: List<MoreToolState>,
)

/** Tools of the "…" sheet; room for Fill bed later. */
enum class MoreTool { ArrangeAll, SelectAll, DeleteAll }

data class MoreToolState(
    val tool: MoreTool,
    val label: String,
    val enabled: Boolean,
    val destructive: Boolean = false,
)

data class UndoButtonState(
    val visible: Boolean,
    val enabled: Boolean,
    val accessibilityLabel: String,
)

data class NotificationExplainerState(
    val title: String,
    val message: String,
    val bullets: List<ExplainerBullet>,
    val allowLabel: String,
    val notNowLabel: String,
    val footnote: String,
    /** Illustration: a lock-screen notification as it will look. */
    val previewApp: String,
    val previewTime: String,
    val previewTitle: String,
    val previewText: String,
)

data class ExplainerBullet(
    val icon: ExplainerIcon,
    val title: String,
    val text: String,
)

enum class ExplainerIcon { Phone, Bell, Shield }

data class BackButtonState(
    val accessibilityLabel: String,
)

/**
 * The "Add model" buttons (multi-plate AC32: bottom of the Objects sheet / card and the empty-plate card; the toolbar "+" is gone): each
 * opens the add sheet ([EditorViewModel.onAddClicked]).
 */
data class AddButtonState(
    val enabled: Boolean,
    /** "Add model", the visible button text. */
    val label: String,
    val accessibilityLabel: String,
)

/** The add sheet: the sources a model comes from, then the built-in models (built-in models spec AC1). */
data class AddSheetState(
    val title: String,
    val cancelLabel: String,
    val sources: List<AddMenuItemState>,
    val sections: List<AddModelSectionState>,
)

data class AddModelSectionState(val title: String, val items: List<AddModelItemState>)

/** A tile of a built-in model. */
data class AddModelItemState(
    val model: de.crysxd.pocketknife.feature.models.HandyModel,
    val label: String,
    /** Dimensions of a shape; null = a test model, the tile shows only the name. */
    val size: String?,
    val accessibilityLabel: String,
)

/** Where a model comes from (add-model AC2). */
enum class AddSource {
    File, Printables, MakerWorld, Thingiverse,

    /** Row "Paste k models" (multi-plate AC19); picking it pastes, there is no explanation sheet. */
    Paste,
}

data class AddMenuItemState(
    val source: AddSource,
    val label: String,
)

/** Explanation sheet of an add source (add-model AC3). Continue → [EditorViewModel.onAddSourceContinueClicked]. */
data class AddSourceSheetState(
    val source: AddSource,
    val title: String,
    val message: String,
    val steps: List<AddSourceStepState>,
    val dontShowLabel: String,
    val dontShowChecked: Boolean,
    val continueLabel: String,
    val notNowLabel: String,
)

data class AddSourceStepState(
    val number: String,
    val title: String,
    val detail: String,
)

data class ViewsMenuState(
    val open: Boolean,
    val accessibilityLabel: String,
    /** Empty while closed. */
    val options: List<ViewOption>,
)

data class ViewOption(
    val view: de.crysxd.pocketknife.canvas.CameraView,
    val label: String,
    /** Cube face highlighted in the icon. */
    val face: CubeFace,
    /** Face is on the far side of the icon's cube (drawn dashed). */
    val hiddenFace: Boolean,
)

enum class CubeFace { Top, Left, Right }

/**
 * Chip-navigation AC1, AC11, AC14: the row of the three setup chips; [open] = a sheet (split view: chip content in the sidebar) is shown
 * (AC4, AC5). The UI places the row in the sidebar when that is visible, else at the bottom of the editor.
 */
data class NavBarState(val open: Boolean, val chips: List<NavChipState>)

/** One setup chip: [value] (bold) over [kicker]; tap = onTabClicked([tab]). */
data class NavChipState(
    val tab: Tab,
    val value: String,
    val kicker: String,
    /** Its sheet is the open one. */
    val selected: Boolean,
    /** False = drawn dimmed (AC8, no printer); the tap is still forwarded, onTabClicked answers with a toast. */
    val enabled: Boolean,
    /** AC8: the no-printer call to action (accent fill, "+" circle). */
    val accent: Boolean,
    /** The project has changes of this kind that are not saved into the profile (project-changes AC12). */
    val dot: Boolean,
    /** Colour dot before the value, null = none (unused by the setup chips). */
    val color: Long?,
    /** Filament chip (AC2): every slot's colour (up to 4), drawn before the kicker. */
    val slotDots: List<Long>,
    /** Filament chip (AC2): "+N" for the slots beyond the dots, after them. */
    val more: String?,
    /** AC10: spoken label "value, kicker". */
    val a11y: String,
)

data class SheetState(
    val tab: Tab,
    val title: String,
    val expanded: Boolean,
    /** Optional caption above the rows (null for printer / filament lists). */
    val sectionTitle: String?,
    val rows: List<SheetRow>,
)

data class SheetRow(
    val id: String,
    val title: String,
    val subtitle: String?,
    /** Trailing value (settings rows). */
    val value: String?,
    val icon: RowIcon,
    /** Swatch color for RowIcon.Color. */
    val color: Long?,
    val selected: Boolean,
)

enum class RowIcon { None, Printer, Color }

data class ButtonState(
    val label: String,
    val enabled: Boolean,
    /** Multi-plate AC9: two or more plates: the Slice button gets an arrow part ([moreLabel] = its accessibility label, tap = onSliceMenuClicked). */
    val split: Boolean = false,
    val moreLabel: String = "",
    /** The slice menu while open (scrim = onSliceMenuDismissed). */
    val menu: SliceMenuState? = null,
)

/** Multi-plate AC9: "Slice this plate" (onSliceClicked) and "Slice all n plates" (onSliceAllClicked). */
data class SliceMenuState(val thisLabel: String, val thisSubtitle: String, val allLabel: String, val allSubtitle: String)

/** Multi-plate AC11: a plate's row on the Slice all card. */
data class SliceAllRowState(val name: String, val status: String, val tone: Tone, val thumbnail: PlateThumbState)

data class ProgressState(
    val title: String,
    val stage: String,
    /** 0..1, null = indeterminate. */
    val fraction: Float?,
    val cancelLabel: String,
    /** Multi-plate AC11: Slice all card: one row per plate; empty for a single slice. */
    val rows: List<SliceAllRowState> = emptyList(),
)

data class PreviewState(
    /** True while the canvas parses the G-code; sliders hidden. */
    val loading: Boolean,
    val loadingLabel: String,
    /** 1-based, 1..layerCount. */
    val layer: Int,
    val layerCount: Int,
    val layerLabel: String,
    val layerCountLabel: String,
    /** Step buttons around the layer slider. */
    val layerUp: StepButtonState,
    val layerDown: StepButtonState,
    /** 0..moveCount within [layer]. */
    val move: Int,
    val moveCount: Int,
    val moveLabel: String,
    /** Step buttons beside the moves slider. */
    val movePrevious: StepButtonState,
    val moveNext: StepButtonState,
    val time: String,
    val material: String,
    val printLabel: String,
    /** AC24: export / share is off while the result is stale. */
    val printEnabled: Boolean,
    /** AC24: amber banner after the printer changed, null for a current result. */
    val stale: StaleState?,
    val legend: List<LegendItem>,
    /** Captions of the two stats tiles in the sidebar (tablet-layout AC14): [time] / [material] are their values. */
    val timeCaption: String = Strings.STATS_TIME,
    val materialCaption: String = Strings.STATS_MATERIAL,
    /** Multi-color AC25: rows per slot, waste and changes; null on single filament results. Phone: tap the stats -> [detailsOpen] sheet. */
    val details: ResultDetailsState? = null,
    val detailsOpen: Boolean = false,
    /** AC23a, AC26: amber warnings above the result; the button runs onResultWarningClicked(id). */
    val warnings: List<ResultWarningState> = emptyList(),
    /** Multi-color AC29 to AC36: colour switch, slider markers, "+" menu and item sheet; null while the toolpaths load. */
    val layerItems: LayerItemsState? = null,
    /** Multi-plate AC27: "All plates · 4h 05m" link under the subtitle = onPlatesOverviewClicked; null = hidden. */
    val allPlatesLink: String? = null,
)

data class StaleState(val message: String, val actionLabel: String)

data class StepButtonState(
    val enabled: Boolean,
    val accessibilityLabel: String,
)

data class LegendItem(
    val label: String,
    val color: Long,
)

data class DialogState(
    val title: String,
    val message: String,
    val button: String,
)

data class GcodeErrorState(
    val title: String,
    /** Engine message of the failing template (e.g. "Line 5: unknown variable layer_nm"). */
    val message: String,
    /** "Edit Machine start G-code". */
    val editLabel: String,
    val closeLabel: String,
)

data class ShareState(
    val path: String,
    val fileName: String,
    val mimeType: String,
)

/** Card at the bottom of the editor while the plate is empty; its button starts the Open file path ([EditorViewModel.onAddModelClicked], add-model AC7). */
data class EmptyPlateState(
    val title: String,
    val message: String,
    val importLabel: String,
)
