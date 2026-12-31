package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.core.BlockingLoaderState
import io.github.aakira.napier.Napier
import de.crysxd.pocketknife.background.BackgroundNotification
import de.crysxd.pocketknife.background.BackgroundSlicing
import de.crysxd.pocketknife.background.NoBackgroundSlicing
import de.crysxd.pocketknife.canvas.CameraRequest
import de.crysxd.pocketknife.canvas.FocusRequest
import de.crysxd.pocketknife.canvas.TransformAnimation
import de.crysxd.pocketknife.canvas.CameraView
import de.crysxd.pocketknife.canvas.CanvasEvent
import de.crysxd.pocketknife.canvas.SelectionColor
import de.crysxd.pocketknife.canvas.SpawnAnimation
import de.crysxd.pocketknife.canvas.ViewportInsets
import de.crysxd.pocketknife.canvas.CanvasState
import de.crysxd.pocketknife.canvas.PreviewWindow
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.ViewModel
import de.crysxd.pocketknife.core.formatCurrency
import de.crysxd.pocketknife.core.formatGrams
import de.crysxd.pocketknife.core.formatPrintTime
import de.crysxd.pocketknife.engine.ArrangeTower
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.profiles.FilamentColors
import de.crysxd.pocketknife.profiles.ToolSlots
import de.crysxd.pocketknife.profiles.shortProfileName
import de.crysxd.pocketknife.feature.project.FilamentLabel
import de.crysxd.pocketknife.feature.project.FlushSettings
import de.crysxd.pocketknife.feature.filaments.FlushData
import de.crysxd.pocketknife.feature.filaments.MultiColorData
import de.crysxd.pocketknife.settings.print.PrintSchema
import de.crysxd.pocketknife.feature.filaments.FilamentSlots
import de.crysxd.pocketknife.feature.filaments.FilamentSlot
import de.crysxd.pocketknife.feature.filaments.SlotColorEdit
import de.crysxd.pocketknife.engine.SliceFailure
import de.crysxd.pocketknife.engine.Plate
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.statsPathOf
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.model.InvalidStlException
import de.crysxd.pocketknife.feature.models.HandyModel
import de.crysxd.pocketknife.feature.models.HandyModelCatalog
import de.crysxd.pocketknife.feature.models.HandyModelWriter
import de.crysxd.pocketknife.model.StlReader
import de.crysxd.pocketknife.canvas.CanvasObject
import de.crysxd.pocketknife.canvas.CanvasTower
import de.crysxd.pocketknife.feature.project.PrimeTowerPlacement
import de.crysxd.pocketknife.canvas.CanvasPart
import de.crysxd.pocketknife.canvas.CanvasPaint
import de.crysxd.pocketknife.canvas.CanvasPaintPreview
import de.crysxd.pocketknife.canvas.PaintBlobs
import de.crysxd.pocketknife.canvas.PaintFastPath
import de.crysxd.pocketknife.canvas.PlateScript
import de.crysxd.pocketknife.canvas.CanvasPaintRender
import de.crysxd.pocketknife.core.platformPrefersPen
import de.crysxd.pocketknife.core.copyForIos
import de.crysxd.pocketknife.feature.paint.EnableSupportChoiceState
import de.crysxd.pocketknife.engine.PaintRemapFile
import de.crysxd.pocketknife.feature.paint.PaintAddSlotButton
import de.crysxd.pocketknife.feature.paint.PaintFile
import de.crysxd.pocketknife.feature.paint.PaintAddSlotSheetState
import de.crysxd.pocketknife.feature.paint.PaintBrush
import de.crysxd.pocketknife.feature.paint.PaintEraseOption
import de.crysxd.pocketknife.feature.paint.PaintSlotLine
import de.crysxd.pocketknife.feature.paint.PaintSlotRowState
import de.crysxd.pocketknife.feature.paint.PaintSlotSwatch
import de.crysxd.pocketknife.feature.filaments.isLightArgb
import de.crysxd.pocketknife.feature.paint.PaintBrushOption
import de.crysxd.pocketknife.feature.paint.PaintFingerToggleState
import de.crysxd.pocketknife.feature.paint.PaintLegendRow
import de.crysxd.pocketknife.feature.paint.PaintMeshInfo
import de.crysxd.pocketknife.feature.paint.PaintMeshSpec
import de.crysxd.pocketknife.feature.paint.PaintSnapshot
import de.crysxd.pocketknife.feature.paint.PaintMode
import de.crysxd.pocketknife.feature.paint.PaintModeOption
import de.crysxd.pocketknife.feature.paint.PaintSession
import de.crysxd.pocketknife.feature.paint.PaintState
import de.crysxd.pocketknife.feature.paint.PaintTool
import de.crysxd.pocketknife.feature.paint.PaintToolOption
import de.crysxd.pocketknife.feature.paint.PaintStorage
import de.crysxd.pocketknife.feature.paint.PaintSwatch
import de.crysxd.pocketknife.feature.paint.PaintWarningState
import de.crysxd.pocketknife.core.PAINT_BRUSH_MAX_MM
import de.crysxd.pocketknife.core.PAINT_FILL_ANGLE_MAX_DEG
import de.crysxd.pocketknife.core.PAINT_FILL_ANGLE_MIN_DEG
import de.crysxd.pocketknife.core.PAINT_BRUSH_MIN_MM
import de.crysxd.pocketknife.engine.PlateArranger
import de.crysxd.pocketknife.feature.arrange.ArrangeAllState
import de.crysxd.pocketknife.feature.arrange.ArrangeField
import de.crysxd.pocketknife.feature.arrange.ArrangeFilamentState
import de.crysxd.pocketknife.feature.arrange.ArrangePanel
import de.crysxd.pocketknife.feature.arrange.ArrangeRenderer
import de.crysxd.pocketknife.feature.arrange.CloneGroups
import de.crysxd.pocketknife.feature.arrange.FillPlanner
import de.crysxd.pocketknife.feature.arrange.ArrangeSession
import de.crysxd.pocketknife.feature.arrange.ArrangeTool
import de.crysxd.pocketknife.feature.arrange.Fit
import de.crysxd.pocketknife.feature.arrange.MeshHull
import de.crysxd.pocketknife.model.Point2
import de.crysxd.pocketknife.feature.arrange.ExactOverlap
import de.crysxd.pocketknife.feature.arrange.NudgeDirection
import de.crysxd.pocketknife.feature.arrange.OutsideBedDialogState
import de.crysxd.pocketknife.feature.arrange.PlateArrangement
import de.crysxd.pocketknife.feature.arrange.PlateAxis
import de.crysxd.pocketknife.feature.arrange.PlateBuilder
import de.crysxd.pocketknife.feature.arrange.PlateGeometry
import de.crysxd.pocketknife.feature.arrange.PlateImport
import de.crysxd.pocketknife.feature.arrange.Placement
import de.crysxd.pocketknife.feature.arrange.PlateOps
import de.crysxd.pocketknife.feature.arrange.UndoEntry
import de.crysxd.pocketknife.feature.arrange.UndoStack
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.ProjectPart
import de.crysxd.pocketknife.feature.project.ProjectPlate
import kotlinx.io.buffered
import kotlinx.io.readByteArray
import de.crysxd.pocketknife.feature.project.Transform
import de.crysxd.pocketknife.engine.UnavailablePlateArranger
import de.crysxd.pocketknife.feature.filaments.FilamentEvent
import de.crysxd.pocketknife.feature.filaments.FilamentsViewModel
import de.crysxd.pocketknife.feature.filaments.SLOT_PALETTE
import de.crysxd.pocketknife.feature.prints.PrintEvent
import de.crysxd.pocketknife.feature.prints.PrintsViewModel
import de.crysxd.pocketknife.feature.printers.PrinterEvent
import de.crysxd.pocketknife.feature.printers.PrintersViewModel
import de.crysxd.pocketknife.feature.project.Carry
import de.crysxd.pocketknife.feature.project.ChangesUpdate
import de.crysxd.pocketknife.feature.project.ExportObject
import de.crysxd.pocketknife.feature.project.PendingTransfer
import de.crysxd.pocketknife.feature.project.ProjectChanges
import de.crysxd.pocketknife.feature.project.SwitchAction
import de.crysxd.pocketknife.feature.project.SwitchPromptAction
import de.crysxd.pocketknife.feature.project.SwitchPromptState
import de.crysxd.pocketknife.settings.editor.ApplyChanges
import de.crysxd.pocketknife.settings.editor.ChangeKind
import de.crysxd.pocketknife.settings.editor.ChangeTransfer
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import de.crysxd.pocketknife.settings.print.ModelSettingsSession
import de.crysxd.pocketknife.settings.print.PlateSettingsSession
import de.crysxd.pocketknife.settings.filament.FilamentSchema
import de.crysxd.pocketknife.feature.project.PlateSettings
import de.crysxd.pocketknife.settings.print.ModelSettingsTarget
import de.crysxd.pocketknife.settings.print.ObjectOverrides
import de.crysxd.pocketknife.settings.schema.ProfileFacts
import de.crysxd.pocketknife.settings.schema.ProfileSource
import de.crysxd.pocketknife.settings.editor.ChangeList
import de.crysxd.pocketknife.settings.editor.filamentOnly
import de.crysxd.pocketknife.settings.editor.nameOf
import de.crysxd.pocketknife.settings.editor.of
import de.crysxd.pocketknife.settings.editor.projectOnlyOf
import de.crysxd.pocketknife.settings.editor.savedOf
import de.crysxd.pocketknife.settings.editor.transferredTo
import de.crysxd.pocketknife.settings.editor.with
import de.crysxd.pocketknife.feature.project.MAX_PROJECT_NAME
import de.crysxd.pocketknife.feature.project.MenuItemState
import de.crysxd.pocketknife.feature.project.NewObject
import de.crysxd.pocketknife.feature.project.ModelFileLoader
import de.crysxd.pocketknife.feature.project.LoadedModels
import de.crysxd.pocketknife.feature.project.ImportMatch
import de.crysxd.pocketknife.feature.project.SlotOption
import de.crysxd.pocketknife.feature.project.ThreeMfInfo
import de.crysxd.pocketknife.feature.project.ModelZip
import de.crysxd.pocketknife.feature.project.PendingZip
import de.crysxd.pocketknife.feature.project.ZipPicker
import de.crysxd.pocketknife.feature.project.importFailureMessage
import de.crysxd.pocketknife.feature.project.ProjectAction
import de.crysxd.pocketknife.feature.project.LayerItem
import de.crysxd.pocketknife.feature.project.LayerItemType
import de.crysxd.pocketknife.feature.project.ProjectFile
import de.crysxd.pocketknife.feature.project.ProjectPlateType
import de.crysxd.pocketknife.feature.project.ProjectRepository
import de.crysxd.pocketknife.feature.project.RenameDialogState
import de.crysxd.pocketknife.feature.project.ThreeMf
import de.crysxd.pocketknife.feature.project.ThreeMfException
import de.crysxd.pocketknife.feature.project.ToastState
import de.crysxd.pocketknife.feature.project.UnavailableThreeMf
import de.crysxd.pocketknife.feature.project.export3mf
import de.crysxd.pocketknife.profiles.PrinterGeometry
import de.crysxd.pocketknife.profiles.firstValue
import de.crysxd.pocketknife.profiles.ProfileRef
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.settings.printer.PrinterSchema
import de.crysxd.pocketknife.profiles.SheetEntries
import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.profiles.ProjectProfiles
import de.crysxd.pocketknife.profiles.ResolvedProfiles
import de.crysxd.pocketknife.feature.project.ProjectProfileSet
import kotlinx.coroutines.CancellationException
import de.crysxd.pocketknife.engine.GcodeThumbnails
import de.crysxd.pocketknife.profiles.ConfigAssembler
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.TimeSource
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map

/** The selected object's footprint as of its last render: the convex hull over the whole mesh hull costs 70 to 120 ms on a phone, and most state changes do not move the object. */
private class FootprintMemo(val hull: MeshHull, val transform: Transform, val footprint: List<Point2>)

private var footprintMemo: FootprintMemo? = null

private fun selectionFootprint(hull: MeshHull, transform: Transform): List<Point2> {
    val memo = footprintMemo
    if (memo != null && memo.hull === hull && memo.transform == transform) return memo.footprint
    return PlateGeometry.footprint(hull = hull, transform = transform).also { footprintMemo = FootprintMemo(hull, transform, it) }
}


/**
 * The editor of one project (N objects stored, the last one shown and sliced). Specs:
 * Specs: slice-loop, projects. All logic lives here; UIs render [state] and call the `on…` intents.
 */
class EditorViewModel(
    private val engine: SlicingEngine,
    /** Null = new, unsaved project: created on the first model import (projects AC15). */
    projectId: String?,
    private val repository: ProjectRepository,
    /** Resolves the project's printer / filament / print profiles (AC9) and assembles the engine config (AC12). */
    private val profiles: ProjectProfiles,
    private val threeMf: ThreeMf = UnavailableThreeMf,
    /** Leaves the editor (AppViewModel.onEditorClosed). */
    private val onClose: () -> Unit = {},
    /** Called once when the editor is ready to be shown (EditorState.loaded became true). */
    private val onLoaded: () -> Unit = {},
    /** Platform copy of a picked file (content:// URI / file URL) to a local path. Blocking. */
    private val importFile: (source: String, destination: String) -> Unit,
    /** Platform copy of a model bundled with the app (built-in models). Blocking. */
    private val copyBundledModel: (name: String, destination: String) -> Unit = { name, _ -> error("No bundled model $name") },
    /** Directory for temp imports, slice outputs and shared files (cache). */
    private val workDir: String,
    private val ioDispatcher: CoroutineDispatcher,
    /** Runs the fit checks (AC5) off the main thread; null = [ioDispatcher]. Tests inject a deterministic one. */
    fitsDispatcher: CoroutineDispatcher? = null,
    /** Packs models on the bed (arrange-objects AC2, AC23, AC27). */
    private val arranger: PlateArranger = UnavailablePlateArranger,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    /** Layer-by-layer build-up of the preview after slicing; zero disables it (tests). */
    private val revealDuration: Duration = 1350.milliseconds,
    /** Keeps slices running in the background. */
    private val background: BackgroundSlicing = NoBackgroundSlicing,
    private val preferences: Preferences = InMemoryPreferences(),
    /** Wall clock (epoch ms) for the 14-day explainer rule. */
    private val now: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    /** Printer list, add flow and printer editor of the Printer sheet; owned and closed by this view model. */
    val printers: PrintersViewModel = PrintersViewModel(repository = profiles.printers),
    /** Filament list, row menu and filament editor of the Filaments sheet; owned and closed by this view model. */
    val filaments: FilamentsViewModel = FilamentsViewModel(repository = profiles.filaments, printers = profiles.printers, startVisible = false),
    /** Print profile list, add flow and print profile editor of the Settings sheet; owned and closed by this view model. */
    val prints: PrintsViewModel = PrintsViewModel(repository = profiles.prints, printers = profiles.printers),
    /** The profile import flow the three lists open from their "+" menus (AC10); null in tests. */
    profileImport: de.crysxd.pocketknife.feature.profileimport.ProfileImportEntry? = null,
    /** The Print sheet Print opens; null in tests (Print then does nothing). */
    private val printSheet: de.crysxd.pocketknife.feature.print.PrintEntry? = null,
    /** Pro gates and badges (Duplicate tool, printer limit, Advanced print settings, profile import); null in tests = nothing is gated. */
    private val pro: de.crysxd.pocketknife.feature.pro.ProAccess? = null,
    /** Multi-color AC20: "Open App settings" of the can't slice sheet; called after the editor closed (AppViewModel.onOpenSettingsFromEditor). */
    private val onOpenSettings: () -> Unit = {},
    /** A multi-filament 3MF the Projects screen handed over: the editor opens its "Match filaments" sheet (multi-color AC38). */
    private val pendingImports: de.crysxd.pocketknife.feature.project.PendingImportStore = de.crysxd.pocketknife.feature.project.PendingImportStore(),
    /** Painting: the native paint session API (painting spec AC5); null (tests without an engine) = painting can not start. */
    private val paintBridge: de.crysxd.pocketknife.engine.NativeBridge? = null,
    /** Where paint steps run (one thread, off Main); null = [ioDispatcher]. */
    paintStepDispatcher: CoroutineDispatcher? = null,
    /** Paint files of the project (painting AC21, AC25). */
    private val paintStorage: PaintStorage = PaintStorage(repository),
    /** Painting AC31: the platform already says a pen is in use (iPadOS "Only Draw with Apple Pencil", Android stylus device). */
    private val penSignal: () -> Boolean = { false },
    /** Store review prompt (store-review spec AC1, AC4, AC6): counts slices, hears about failures, asked when the user returns to the plate; null = never (tests). */
    private val review: de.crysxd.pocketknife.feature.review.ReviewPrompter? = null,
    /** Resolved appearance (`AppearanceSetting.dark`), for the canvas floor grid. */
    private val darkAppearance: StateFlow<Boolean> = MutableStateFlow(false),
    /** A screen of the app lies over the editor (paywall, Print sheet, profile import, incoming file): shortcuts do nothing then. */
    private val appOverlayShowing: () -> Boolean = { false },
) : ViewModel() {
    /** The split view's sidebar width and its drag handle (tablet-layout AC25). */
    val sidebarSize = SidebarResizeViewModel(preferences = preferences, onSettled = ::onSidebarWidthSettled)

    /** Painting AC28: paint file ref to "has an enforcer" (declared first: the first render runs from init). */
    private val enforcerCache = HashMap<String, Boolean>()

    /** Color painting AC12 / AC16: colour paint file ref to its used slots mask (bits 1..24; files are immutable, so cached). */
    private val colorMaskCache = HashMap<String, Int>()


    /** What the toast's action does (arrange-objects AC22, AC27). */
    private sealed interface ToastUndo {
        /**
         * Delete: restores [objs] at their [indices] (ascending, plate order before the delete; one object from the Arrange sheet, several
         * from select mode, AC13a); [entry] is the undo step it is (popped when it is still the last one).
         */
        data class Delete(val objs: List<ProjectObject>, val indices: List<Int>, val entry: UndoEntry?, val plateId: String? = null) : ToastUndo

        /** Plate deleted (multi-plate AC7): Undo brings back [plate] at [index] with its objects (its result stays in the session results). */
        data class PlateDeleted(val plate: ProjectPlate, val index: Int, val entry: UndoEntry?) : ToastUndo

        data class Arranged(val entry: UndoEntry?) : ToastUndo

        /** Layer item added / deleted (AC31, AC34): Undo puts the project's items back as they were [before] and slices again. */
        data class Items(val before: List<LayerItem>) : ToastUndo

        /** Painting AC17: Clear of [mode] in the open workspace; Undo takes the Clear step back while it is the last step. */
        data class PaintCleared(val mode: PaintMode) : ToastUndo

        /** Painting AC19: the discarded session; Undo applies it after all (as if Done). */
        data class PaintDiscarded(val snapshot: PaintSnapshot) : ToastUndo

        /** Color painting AC9: a slot added in the workspace ([index] 0-based); Undo removes it again while it is still the last slot. */
        data class SlotAdded(val index: Int) : ToastUndo
    }

    /** What the view model knows of the engine session (read on the main thread; the session itself lives behind [paintLock]). */
    private data class PaintSummary(
        val enforcers: Set<PaintMode> = emptySet(),
        val blockers: Set<PaintMode> = emptySet(),
        val canUndo: Boolean = false,
        val lastCleared: PaintMode? = null,
        val changed: Boolean = false,
        /** Colour paint: painted slots as a mask, bit n = slot n (1..24). */
        val colorMask: Int = 0,
    ) {
        fun has(mode: PaintMode, state: Int): Boolean =
            if (mode == PaintMode.Color) (colorMask shr state) and 1 == 1 else mode in (if (state == 1) enforcers else blockers)

        fun hasPaint(mode: PaintMode): Boolean = if (mode == PaintMode.Color) colorMask != 0 else has(mode, 1) || has(mode, 2)
        val hasAnyPaint: Boolean get() = PaintMode.entries.any(::hasPaint)
    }

    /** The Add slot sheet of the workspace (color-painting AC9): the search text and the material chip (null = All). */
    private data class PaintAddSheetUi(val query: String = "", val typeChip: String? = null)

    /** The open paint workspace (painting AC4 to AC20) apart from the engine session, which lives in [paintSession]. */
    private data class PaintUi(
        val objectId: String,
        /** AC5: the engine session is loading. */
        val preparing: Boolean = true,
        /** Done is writing the paint files. */
        val saving: Boolean = false,
        val mode: PaintMode = PaintMode.Supports,
        /** Each mode remembers its brush while the workspace is open (AC8). */
        val brushes: Map<PaintMode, PaintBrush> = mapOf(PaintMode.Supports to PaintBrush.AddSupport, PaintMode.Seam to PaintBrush.SeamHere),
        /** Color painting AC6 / AC7: the Color brush, 1..24 = slot, 0 = Erase, null = not chosen yet (the default is worked out when Color is first picked). */
        val colorBrush: Int? = null,
        /** Color painting AC9: the Add slot sheet, null = closed. */
        val addSheet: PaintAddSheetUi? = null,
        val sizeMm: Int,
        /** AC35: the selected tool (Brush or smart Fill), for both modes. */
        val tool: PaintTool = PaintTool.Brush,
        /** AC36: smart fill angle in degrees. */
        val fillAngleDeg: Int,
        val penMode: Boolean,
        /** AC32: fingers paint again this session. */
        val fingerPaints: Boolean = false,
        /** AC27: the Enable support choice is open. */
        val choiceOpen: Boolean = false,
        /** Renders of this workspace carry this epoch. */
        val epoch: Int = 0,
        val summary: PaintSummary = PaintSummary(),
    )

    /**
     * The plate preview of an object's paint: which paint it was made for and its render epoch. The selected object shows all its paint
     * (painting AC30), every other object only its colour paint (color-painting AC14).
     */
    private data class PaintPreviewUi(val objectId: String, val key: String, val epoch: Int)

    /** One item of the open sheet: a draft until Done ([isNew] = not in the project yet). */
    private data class ItemDraft(
        val id: String,
        val isNew: Boolean,
        val layer: Int,
        val printZ: Double,
        val type: LayerItemType,
        val slot: Int,
        val gcode: String,
    )

    /** The open layer item sheet (AC34): a draft per item of the file, [currentId] is shown; [before] = the project's items when it opened (Undo). */
    private data class LayerSheetDraft(
        val currentId: String,
        val items: List<ItemDraft>,
        val before: List<LayerItem>,
    ) {
        val current: ItemDraft get() = items.first { it.id == currentId }
    }

    /** What the open slot picker sets: [objectId] (all its parts) or one [partId] of it, or the ticked rows ([many]). [anchor] = where the menu opens. */
    private data class SlotPickerTarget(val anchor: String, val objectId: String?, val partId: String?, val many: Boolean)

    private sealed interface Phase {
        data object Edit : Phase

        /** [fraction] 0..1 = smoothed estimate (SliceProgressEstimator). */
        data class Slicing(val fraction: Float, val stage: String) : Phase

        data class Preview(
            val gcodePath: String,
            val printTime: Duration,
            val grams: Double,
            /** Filament length of the slice (the Bambu `.gcode.3mf` records it). */
            val filamentMillimetres: Double = 0.0,
            /** Folder with this slice's thumbnails (`<W>x<H>.png`), null when the canvas rendered none (gcode-thumbnails.md). */
            val thumbnailDir: String? = null,
            /** Null until the canvas parsed the G-code. */
            val layerEnds: List<Int>?,
            /** Top layers drawn as toolpaths, the rest as the model (preview-performance AC3); null = all. Decided when the G-code loaded. */
            val windowLayers: Int? = null,
            /** Moves drawn below a layer window too (supports, brim, ...); for the window after a GPU loss (preview-performance AC13). */
            val alwaysMoves: Int = 0,
            val features: List<CanvasEvent.Feature>,
            /** 1-based. */
            val layer: Int,
            val move: Int,
            /** User scrubs moves of the layer: other layers fade, nozzle shown. Ends with a layer change. */
            val scrubbing: Boolean = false,
            /** The printer changed after this result was sliced (AC21, AC24). */
            val stale: Boolean = false,
            /** Stale because only the filament changed (the banner says so, filaments AC9). */
            val staleFilament: Boolean = false,
            /** Multi-color AC25: per used slot, from the engine's statistics; empty on single filament results. */
            val filaments: List<de.crysxd.pocketknife.engine.FilamentUsage> = emptyList(),
            val filamentChanges: Int = 0,
            /** AC44: sliced in one color (free user); the Print sheet then builds the same one-color plate. */
            val oneColor: Boolean = false,
            /** The phone's filaments sheet of the result is open. */
            val detailsOpen: Boolean = false,
            /** Print Z (mm) per layer, from the canvas (layer items sit at these heights); empty until loaded. */
            val layerZ: List<Double> = emptyList(),
            /** Tools (0-based) the toolpaths print with; more than one = colour by filament is offered. */
            val tools: List<Int> = emptyList(),
        ) : Phase
    }

    /** One plate of a Slice all run. */
    private enum class RunStatus { Waiting, Running, Done, Failed }

    /**
     * A Slice all run (multi-plate AC10 to AC12). [queue] = ids of the plates to slice, in plate order; [status] per queued plate; [results]
     * the finished ones (put into the plate slots when the run ends, also on Cancel); [fraction] / [stage] of the plate that runs now.
     */
    private data class SliceAllRun(
        val queue: List<String>,
        val status: Map<String, RunStatus>,
        val results: Map<String, Phase.Preview> = emptyMap(),
        val fraction: Float = 0f,
        val stage: String = "",
        val oneColor: Boolean = false,
        val startedAt: kotlin.time.TimeMark,
    ) {
        val running: String? get() = queue.firstOrNull { status[it] == RunStatus.Running }
        val finished: Int get() = queue.count { status[it] == RunStatus.Done || status[it] == RunStatus.Failed }

        /** 0..1 over the whole run. */
        val overall: Float get() = ((finished + if (running != null) fraction.coerceIn(0f, 1f) else 0f) / queue.size).coerceIn(0f, 1f)
    }

    private data class Internal(
        /** Last window layout the UI reported (tablet-layout AC1). */
        val layout: de.crysxd.pocketknife.core.WindowLayout = de.crysxd.pocketknife.core.WindowLayout.Compact,
        /** Window width in dp / pt the UI reported (0 = not yet); the canvas insets for the sidebar are fractions of it. */
        val widthDp: Int = 0,
        /** Expanded: the user hid the sidebar (tablet-layout AC16); editor session only, not persisted. */
        val sidebarHidden: Boolean = false,
        /** tablet-layout AC25: the width shown, as of the last finished gesture (a running drag only moves [sidebarSize]). */
        val sidebarWidthDp: Int = de.crysxd.pocketknife.core.WindowLayout.SIDEBAR_WIDTH,
        val project: ProjectFile? = null,
        /** Multi-color: the filament slot the Filaments tab works on (index into the project's filamentIds); editor session only. */
        val activeSlot: Int = 0,
        /** Multi-color AC10 to AC13: the Objects sheet is open (phone); the tablet card is always there. */
        val objectsOpen: Boolean = false,
        /** Keys ([ObjectRowState.key] ids) of the multi-part objects whose parts are listed. */
        val objectsExpanded: Set<String> = emptySet(),
        /** Select mode (AC13) and the ticked row keys. */
        /** The selection is only marked on the canvas: no Arrange sheet, camera and insets as without one (mac spec AC20). */
        val selectionQuiet: Boolean = false,
        val objectsSelecting: Boolean = false,
        val objectsChecked: Set<String> = emptySet(),
        /** The part selected from the list (AC11, AC14): (object id, part id); only valid while that object is selected. */
        val selectedPart: Pair<String, String>? = null,
        /** The open slot picker (AC12), null = closed. */
        val slotPicker: SlotPickerTarget? = null,
        /** Multi-color AC29: colour by feature is the default; the user's choice is kept across slices of the session. */
        val colorByFeature: Boolean = true,
        /** AC30: the "+" menu of the layer slider is open. */
        val layerMenuOpen: Boolean = false,
        /** AC32 to AC34: the item sheet, null = closed. */
        val layerSheet: LayerSheetDraft? = null,
        /** Multi-color AC17: the prime tower is selected (panel open); excludes an object selection. */
        val towerSelected: Boolean = false,
        /** The engine's last estimate of the prime tower for this plate (AC15); null = none yet, one slot or not asked. */
        val towerEstimate: de.crysxd.pocketknife.engine.WipeTowerEstimate? = null,
        /** The rib look of the settings [towerEstimate] was made with, so shape and size change in one step: rib width (null = plain walls) and extra length. */
        val towerRibs: Pair<Double?, Double> = null to 0.0,
        /** Multi-plate AC15: the slice results of the plates that are not shown (by plate id), kept for the editor session. */
        val plateResults: Map<String, Phase.Preview> = emptyMap(),
        /** Multi-plate AC2: the plate menu is open. */
        val plateMenuOpen: Boolean = false,
        /** Multi-plate AC28: the overview sheet is open. */
        val platesOverviewOpen: Boolean = false,
        /** Multi-plate AC34: Plate settings editor, null = closed. */
        val plateSettings: SettingsEditor? = null,
        /** Multi-plate AC7: the plate (id) whose delete waits for the confirmation. */
        val plateDelete: String? = null,
        /** Multi-plate AC8: version of each plate's thumbnail file; a plate without an entry has none yet. */
        val plateThumbs: Map<String, Int> = emptyMap(),
        /** Multi-plate AC9: the split Slice button's menu is open. */
        val sliceMenuOpen: Boolean = false,
        /** Multi-plate AC10: the running Slice all (the phase stays [Phase.Slicing]); null = no run. */
        val sliceAll: SliceAllRun? = null,
        /** Multi-plate AC14: plates (ids) whose last Slice all run failed; kept for the session, cleared by a new result or an edit. */
        val plateFailed: Set<String> = emptySet(),
        /** The engine's colour based flush matrix for the project's slots (multi-color AC47); null = none yet or the engine cannot tell. */
        val autoFlush: de.crysxd.pocketknife.engine.FlushMatrix? = null,
        /** The project's profiles as resolved on open; null until then or when they cannot be resolved. */
        val resolved: ResolvedProfiles? = null,
        /** New project: the profile choice written into it on the first import (AC11, AC18). */
        val draft: ProjectProfileSet? = null,
        /** Rows of the printer / filament sheets. */
        val entries: SheetEntries? = null,
        /** Convex hulls of the plate's meshes by `ProjectObject.meshFile`; ready for every object once the project is open. */
        val hulls: Map<String, MeshHull> = emptyMap(),
        /** Selection, open panel and tool settings of the Arrange sheet (arrange-objects AC7 to AC21). */
        val session: ArrangeSession = ArrangeSession(),
        /** "Link copies" in the Copy panel (instances.md AC2); kept while the editor is open. */
        val linkCopies: Boolean = true,
        /** "Arrange all afterwards" in the Copy panel (instances.md AC4); kept while the editor is open. */
        val arrangeAfterCopy: Boolean = false,
        val undoAvailable: Boolean = false,
        /** Duplicate / Arrange all waits for the engine: Add copies, Arrange all and Slice are disabled meanwhile. */
        val arranging: Boolean = false,
        /** Arrange all takes noticeably long: its blocking loader (arrange-objects AC27). */
        val arrangeLoader: BlockingLoaderState? = null,
        /** Fill bed runs (instances.md AC3): its button shows a spinner. */
        val filling: Boolean = false,
        /** AC6: "Some models are outside the bed" with Arrange all / Cancel. */
        val outsideBedDialog: Boolean = false,
        /** Model settings editor of the selected model (AC24), null = closed. */
        val modelSettings: SettingsEditor? = null,
        val toastUndo: ToastUndo? = null,
        val thumbnailStale: Boolean = false,
        /** Opening the project failed; dismissing the error leaves the editor. */
        val openFailed: Boolean = false,
        val projectLoaded: Boolean = false,
        val canvasReady: Boolean = false,
        val modelShown: Boolean = false,
        val timedOut: Boolean = false,
        val loaded: Boolean = false,
        val snapshotRequest: Int = 0,
        /** G-code thumbnails the canvas renders at slice start (gcode-thumbnails.md AC4). */
        val thumbnailRequest: de.crysxd.pocketknife.canvas.ThumbnailRequest? = null,
        val leaving: Boolean = false,
        val renameText: String? = null,
        val toast: ToastState? = null,
        val sheet: Tab? = null,
        val sheetExpanded: Boolean = false,
        val phase: Phase = Phase.Edit,
        val importing: Boolean = false,
        /** What the blocking loader says while [importing]. */
        val loader: BlockingLoaderState? = null,
        val dialog: DialogState? = null,
        /** AC26: the slice failed in the custom G-code of [GcodeError.configKey] of the printer. */
        val gcodeError: GcodeError? = null,
        /** AC8: "Switched to X; Y is not compatible with Z." until tapped, dismissed or the next slice starts. */
        /** AC10: what Transfer would bring back (the prompt is derived from it); stored in the project while it waits. */
        val pendingTransfer: PendingTransfer? = null,
        val filePicker: Boolean = false,
        /** Zip-picker: the open ZIP picker sheet (its ZIP waits in [pendingZip]). */
        val zipPicker: ZipPicker? = null,
        /** Add-model AC3: the add source whose explanation sheet is open; [dontShowChecked] = its checkbox. */
        val addSource: AddSource? = null,
        /** The add sheet of the "+" button is open. */
        val addSheet: Boolean = false,
        val dontShowChecked: Boolean = false,
        /** Add-model AC4: a site to open in the browser (one-shot). */
        val openUrl: String? = null,
        val share: ShareState? = null,
        val successHaptic: Int = 0,
        val viewsOpen: Boolean = false,
        val cameraRequest: CameraRequest? = null,
        /** Lay on face "Reset view" presses (the canvas resets when this changes). */
        val resetViewRequest: Int = 0,
        /** Fraction of the viewport the Arrange sheet covers from the bottom (measured by the UI, debounced); the camera focus uses the rest. */
        val arrangeCovered: Double = DEFAULT_ARRANGE_COVERED,
        /** One-shot camera focus on a selected object (canvas animates when [focusRequestId] changes); [focusedId] = the object it last focused. */
        val focusRequestId: Int = 0,
        val focusObjectId: String? = null,
        /** The focus request re-checks the framing only (sheet height change): the canvas moves only if the object is hidden or off centre. */
        val focusIfNeeded: Boolean = false,
        /** The focus request reframes a scaled object (recentre + zoom only as far as needed). */
        val focusReframe: Boolean = false,
        val focusedId: String? = null,
        /** An object waiting for the settled sheet coverage before its focus is requested (one camera move per selection). */
        val focusPending: String? = null,
        /** The sheet's coverage was measured while it is open, so a newly selected object can be focused at once. */
        val coverageForOpen: Boolean = false,
        /** The UI reported the sheet's coverage since it opened (the free area then only shrinks until it closes). */
        val coverageMeasuredOpen: Boolean = false,
        /** The UI measured the sheet at least once (so [arrangeCovered] is the real value, not the default). */
        val coverageMeasured: Boolean = false,
        /** One-shot: the canvas turns the object from its old to its new transform (lay on face result). */
        val layAnimation: TransformAnimation? = null,
        /** One-shot: the models Add / Fill bed just placed spawn in on the canvas (grow + drop, staggered). */
        val spawnAnimation: SpawnAnimation? = null,
        /** One-shot: the models a delete just took off the plate lift and shrink away on the canvas. */
        val removeAnimation: SpawnAnimation? = null,
        /** One-shot counter: the tower came or went on the same plate (switch, second colour, last model deleted); the canvas animates its next appearance / disappearance. */
        val towerToggle: Int = 0,
        /** Background slicing AC1: UI shows the system notification prompt. */
        val notificationPermissionRequest: Boolean = false,
        /** Background slicing AC1: explainer sheet shown before the system prompt. */
        val notificationExplainer: Boolean = false,
        /** The host shows the editor ([onEditorShown]); the canvas fades in then (not while it preloads hidden). */
        val shown: Boolean = false,
        /** Multi-color AC19: the problems of the open "Can't slice this plate" sheet; null = closed. Empty = all fixed. */
        val cantSlice: List<SliceProblem>? = null,
        /** Multi-color AC44: the "Slice in one color?" sheet is open. */
        val sliceGate: Boolean = false,
        /** AC20: leaving the editor ends in App settings. */
        val settingsAfterLeave: Boolean = false,
        /** Multi-color AC38: a multi-filament 3MF waits for "Match filaments"; null = no such sheet. */
        val pendingMatch: PendingMatch? = null,
        /** Painting: the open paint workspace, null = closed. */
        val paint: PaintUi? = null,
        /** Painting AC28: the Enable support choice opened from the plate / result warning (the object it is for); null = closed. */
        val supportChoiceFor: String? = null,
        /** Painting: engine renders the canvas has not confirmed yet (workspace and plate preview). */
        val paintRenders: List<CanvasPaintRender> = emptyList(),
        /** Mac spec AC11: a mouse was used on the canvas; the paint hint speaks of clicks from then on. */
        val mouseUsed: Boolean = false,
        /** Painting AC30 / color-painting AC14: the plate previews that are shown (or being made), by object id. */
        val paintPreviews: Map<String, PaintPreviewUi> = emptyMap(),
        /** Store review AC7: the UI is asked to call the store's review API once. */
        val requestReview: Boolean = false,
        /** Mac spec AC18: what Copy remembered, as it was then; until the editor closes. */
        val copied: ProjectObject? = null,
        /** Paste puts [copied] on the plate (Copy came after the last Cut), else the cut clipboard. */
        val copyIsLatest: Boolean = false,
        /** Mac spec AC19: the open right-click menu. */
        val contextMenu: MenuAnchor? = null,
    )

    /** The loaded multi-filament file while its "Match filaments" sheet is open (meshes still in the scratch folders). */
    private class PendingMatch(
        val loaded: LoadedModels,
        val fileName: String,
        /** Scratch of the read file and the local copy of it; both go once the import ended. */
        val cleanup: List<String>,
        val match: ImportMatch,
        val onFinished: () -> Unit,
    )

    /** One problem of the can't slice sheet; [fix] = what its action does. */
    private data class SliceProblem(val id: String, val text: String, val hint: String?, val actionLabel: String?, val fix: ProblemFix?)

    private sealed interface ProblemFix {
        data object OpenSettings : ProblemFix

        /** AC22: removes [keys] from the object's overrides; [what] names them in the toast. */
        data class UsePlate(val objectId: String, val keys: Set<String>, val what: String) : ProblemFix
    }

    /** Printer changes run one after the other (two quick picks must not finish out of order). */
    private val applyLock = kotlinx.coroutines.sync.Mutex()

    /**
     * Every write of the project (debounced save, save on leaving / background, import, mesh clean-up) runs under this lock, one after
     * the other: no two writes of `project.json` at once, and a clean-up never runs half way through an import.
     */
    private val projectLock = kotlinx.coroutines.sync.Mutex()

    /** Where the right-click menu was opened; [onObject] = on a model. */
    private data class MenuAnchor(val id: Int, val x: Double, val y: Double, val onObject: Boolean)

    /** The last menu that was opened: iOS reports the dismissal before the picked row. */
    private var lastMenu: MenuAnchor? = null

    private data class GcodeError(val configKey: String, val message: String)

    private var projectId: String? = projectId
    private var toastCounter = 0

    /** Toasts waiting for the one on screen (painting AC25: one per object that lost paint). */
    private val toastQueue = ArrayDeque<String>()
    private var animationCounter = 0
    private var coverageJob: Job? = null
    private var focusFallbackJob: Job? = null

    /** Debounced camera reframe after scale changes (a hold-to-repeat run gives one camera move at its end). */
    private var reframeJob: Job? = null
    private val arrangement = PlateArrangement(arranger)
    private val plateImport = PlateImport(arrangement)
    private val undoStack = UndoStack()
    private val clockStart = timeSource.markNow()
    private var plateDirty = false
    private var saveJob: Job? = null
    private var internal = Internal(projectLoaded = projectId == null)
    private val fitsRunner: CoroutineDispatcher = fitsDispatcher ?: ioDispatcher
    private var fitsKey: FitsKey? = null
    private var fitsResult: Map<String, Fit> = emptyMap()
    private var hotResult: List<Int> = emptyList()
    private var fitsJob: Job? = null
    /** Exact overlap answers ([ExactOverlap]) by the two models' mesh + transform, so a move of a third model reads no STL again. */
    private var overlapCache: Map<OverlapKey, Boolean> = emptyMap()

    private val mutableState = MutableStateFlow(render(internal))
    private val paintPreviewRequested = mutableSetOf<String>() // previews being made (object id | key)
    val state: StateFlow<EditorState> = mutableState

    private var sliceJob: Job? = null
    private var revealJob: Job? = null
    private var appInBackground = false
    private var backgroundActive = false

    /** App settings AC4: the "Animate preview" switch as it was when the running / last slice started. */
    private var animateThisSlice = true

    /** AC35: the layer the slider shows again once the re-slice after an item change has loaded (no build-up animation then). */
    private var keepLayerAfterSlice: Int? = null

    /** App settings AC5: the "Background slicing" switch as it was when the running slice started. */
    private var backgroundThisSlice = true

    /** App settings AC5: the app left the foreground with background slicing off, the slice was cancelled; the dialog shows on return. */
    private var cancelledInBackground = false

    /** Toolpaths loaded while the app was hidden: the build-up plays when it is visible again (bg AC9). */
    private var pendingReveal: List<Int>? = null

    init {
        printers.onEvent = { onPrinterEvent(it) }
        prints.showCardsOf(printers)
        printers.nozzleSwitch = profiles.nozzleSwitch
        printers.importEntry = profileImport
        filaments.importEntry = profileImport
        prints.importEntry = profileImport
        printers.pro = pro
        filaments.pro = pro
        prints.pro = pro
        // Dark mode AC13: the canvas floor grid follows a change of the appearance.
        scope.launch { darkAppearance.drop(1).collect { mutableState.value = render(internal) } }
        // The Duplicate tile's badge follows the tier (a trial ending, a purchase).
        pro?.let { access -> scope.launch { access.state.map { it.showBadges to it.tier }.distinctUntilChanged().drop(1).collect { update { it } } } }
        // Shortcuts are off while a list's own page or dialog is open (mac spec AC14).
        scope.launch { filaments.state.map { childPageOpen(it) }.distinctUntilChanged().drop(1).collect { update { it } } }
        scope.launch { prints.state.map { childPageOpen(it) }.distinctUntilChanged().drop(1).collect { update { it } } }
        prints.onAddPrinter = {
            update { it.copy(sheet = Tab.Printer, sheetExpanded = true, session = ArrangeSession()) }
            printers.onAddClicked()
        }
        printers.onPrinterCreated = { id ->
            profiles.prints.addLibraryPresetsFor(id).onFailure { Napier.w(tag = TAG, message = "Adding print presets failed", throwable = it) }
        }
        filaments.onEvent = { onFilamentEvent(it) }
        prints.onEvent = { onPrintEvent(it) }
        printers.savedOf = { savedOf(ChangeKind.Printer, it) }
        filaments.savedOf = { savedOf(ChangeKind.Filament, it) }
        prints.savedOf = { savedOf(ChangeKind.Print, it) }
        // The Printer chip ("Add a printer") and the Slice button follow the printer list.
        scope.launch { printers.state.collect { update { it } } }
        // The paint workspace's Add slot sheet shows the Filaments tab's list: it follows that list while it is open (color-painting AC9).
        scope.launch { filaments.state.collect { if (internal.paint?.addSheet != null) update { it } } }
        // Never keep the host waiting for the canvas forever.
        scope.launch {
            delay(LOAD_TIMEOUT)
            update { it.copy(timedOut = true) }
        }
        val id = projectId
        if (id == null) {
            scope.launch {
                val draft = withContext(ioDispatcher) { profiles.newProjectProfiles().getOrNull() }
                val resolved = draft?.let { withContext(ioDispatcher) { profiles.resolve(it).getOrNull() } }
                val entries = resolved?.let { withContext(ioDispatcher) { profiles.sheetEntries(it).getOrNull() } }
                update { it.copy(draft = draft, resolved = it.resolved ?: resolved, entries = it.entries ?: entries) }
                applyLock.withLock { padToolSlotsLocked() }
                // The Projects screen found a multi-filament 3MF: import it here, with the match sheet (AC38).
                pendingImports.take()?.let { pending ->
                    onFilePicked(source = pending.path, fileName = pending.fileName, onFinished = { Files.delete(pending.path) })
                }
            }
        }
        if (id != null) {
            scope.launch {
                val restored = withContext(ioDispatcher) {
                    val interrupted = repository.isSlicingInterrupted(id)
                    repository.setSlicingInterrupted(id = id, value = false)
                    // Painting AC21: paint files that are missing or not PKP2 (a development build's PKP1) are dropped, silently; a paint file that
                    // does not fit its mesh is found by the engine (session open, slicing, AC25).
                    val loaded = repository.load(id)
                    val cleaned = loaded?.let { paintStorage.dropUnreadable(it) }
                    val project = if (cleaned != null && cleaned != loaded) repository.save(cleaned) else loaded
                    val paintToasts = emptyList<String>()
                    val resolved = project?.let { profiles.resolve(project = it, snapshots = repository.loadSnapshots(id)).getOrNull() }
                    val entries = resolved?.let { profiles.sheetEntries(it).getOrNull() }
                    val plate = project?.let { loadPlate(project = it, resolved = resolved) }
                    // AC20: a project without thumbnail (imported from the Projects screen) gets one once the canvas shows it.
                    val thumbs = project?.plates.orEmpty().filter { repository.hasPlateThumbnail(id, it.id) }.associate { it.id to 1 }
                    val needsThumbnail = project != null && project.objects.isNotEmpty() && plate != null &&
                        (!repository.hasThumbnail(id) || project.plate.id !in thumbs)
                    Restored(interrupted, plate?.first ?: project, resolved, entries, plate?.second, needsThumbnail, thumbs, paintToasts)
                }
                // AC8 (review): unreadable project or missing mesh → error, leave on dismiss.
                val failed = restored.project == null || (restored.project.allObjects.isNotEmpty() && restored.hulls == null)
                if (failed) Napier.e(tag = TAG, message = "Project $id could not be opened (project ${if (restored.project == null) "unreadable" else "readable, mesh missing"})")
                else preferences.lastOpenedProjectId = id
                if (!failed) Napier.i(tag = TAG, message = "Project $id opened: ${restored.project?.allObjects?.size} objects on ${restored.project?.plates?.size} plates, interrupted=${restored.interrupted}, profile fallback=${restored.resolved?.fallback}")
                // The project's filament (a deleted custom filament) fell back to Generic PLA: say so once, then store the fallback.
                val filamentGone = restored.project != null && restored.resolved != null && restored.project.filamentIds.isNotEmpty() &&
                    restored.project.filamentIds.firstOrNull() != restored.resolved.filamentIds.firstOrNull() &&
                    restored.project.printerId == restored.resolved.printerId && restored.project.printProfileId == restored.resolved.printProfileId
                update {
                    it.copy(
                        project = it.project ?: restored.project,
                        pendingTransfer = it.pendingTransfer ?: restored.project?.pendingTransfer,
                        resolved = it.resolved ?: restored.resolved,
                        entries = it.entries ?: restored.entries,
                        toast = when {
                            filamentGone -> ToastState(message = Strings.Filaments.MISSING, actionLabel = null, id = ++toastCounter)
                            restored.resolved?.fallback == true -> ToastState(message = Strings.PROFILE_FALLBACK, actionLabel = null, id = ++toastCounter)
                            restored.paintToasts.isNotEmpty() -> ToastState(message = restored.paintToasts.first(), actionLabel = null, id = ++toastCounter)
                            else -> it.toast
                        },
                        hulls = if (it.hulls.isEmpty()) restored.hulls.orEmpty() else it.hulls,
                        thumbnailStale = it.thumbnailStale || restored.needsThumbnail,
                        plateThumbs = it.plateThumbs + restored.plateThumbs,
                        openFailed = failed,
                        projectLoaded = true,
                        dialog = when {
                            failed -> dialog(Strings.OPEN_FAILED_TITLE, Strings.OPEN_FAILED_MESSAGE)
                            restored.interrupted -> dialog(Strings.INTERRUPTED_TITLE, Strings.INTERRUPTED_MESSAGE)
                            else -> it.dialog
                        },
                    )
                }
                // Further objects that lost paint: one toast after the other.
                restored.paintToasts.drop(1).let { toastQueue.addAll(it) }
                // AC14: keys that became equal to the profile (saved from another project) drop out of the stored changes.
                val changesDropped = restored.project != null && restored.resolved != null && restored.project.changes != restored.resolved.changes
                if ((filamentGone || changesDropped) && restored.project != null && restored.resolved != null) {
                    val saved = withContext(ioDispatcher) { persistProfiles(project = restored.project, resolved = restored.resolved, pending = restored.project.pendingTransfer) }
                    update { it.copy(project = saved.withPlateOf(it.project), resolved = it.resolved?.copy(snapshotChanged = false, fallback = false)) }
                }
                // AC55: a project saved with fewer slots than its printer has tools gets the missing ones now.
                if (!failed) applyLock.withLock {
                    padToolSlotsLocked()
                    adoptToolSlotColorsLocked()
                }
            }
        }
    }

    private class Restored(
        val interrupted: Boolean,
        val project: ProjectFile?,
        val resolved: ResolvedProfiles?,
        val entries: SheetEntries?,
        val hulls: Map<String, MeshHull>?,
        val needsThumbnail: Boolean,
        val plateThumbs: Map<String, Int>,
        /** Painting AC25: one toast per object that lost paint. */
        val paintToasts: List<String> = emptyList(),
    )

    /**
     * Reads (or computes once) the convex hull of every mesh of [project]; null when a mesh is missing or unreadable. Objects that were
     * never placed (transform all default: STLs imported from the Projects screen and projects from before arrange-objects, which the
     * engine used to centre) are placed now like a "+" and the project is stored. Blocking IO.
     */
    private suspend fun loadPlate(project: ProjectFile, resolved: ResolvedProfiles?): Pair<ProjectFile, Map<String, MeshHull>>? {
        val hulls = HashMap<String, MeshHull>()
        for (o in project.allObjects) {
            if (o.meshFile in hulls) continue
            hulls[o.meshFile] = runCatching { MeshHull.load(repository.meshPath(id = project.id, obj = o)) }.getOrNull() ?: return null
        }
        val bed = resolved?.let { PrinterGeometry.bed(it.printer) } ?: PrinterGeometry.fallbackBed()
        // Clipboard (AC18): objects whose meshes are gone (damaged project) are dropped; the others keep their hull for Paste.
        var placedAny = false
        val clipboard = project.clipboard.filter { o ->
            val files = listOf(o.meshFile) + o.parts.map { it.meshFile }
            val ok = files.all { Files.exists("${repository.meshesDir(project.id).substringBeforeLast("/objects")}/$it") } &&
                (o.meshFile in hulls || runCatching { MeshHull.load(repository.meshPath(id = project.id, obj = o)) }.getOrNull()?.also { hulls[o.meshFile] = it } != null)
            if (!ok) Napier.w(tag = TAG, message = "Clipboard object dropped: its mesh is missing")
            ok
        }
        if (clipboard.size != project.clipboard.size) placedAny = true
        val plates = project.plates.map { plate ->
            val unplaced = plate.objects.filter { it.transform == Transform() }
            if (unplaced.isEmpty()) return@map plate
            placedAny = true
            val placement = plateImport.place(
                existing = plate.objects.filter { it.transform != Transform() },
                added = unplaced,
                fileTransforms = null,
                bed = bed,
                hulls = hulls,
            )
            // Keep the stored order; every object is either kept or placed.
            val byId = placement.objects.associateBy { it.id }
            plate.copy(objects = plate.objects.map { byId.getValue(it.id) })
        }
        if (!placedAny) return project to hulls
        return repository.save(project.copy(plates = plates, clipboard = clipboard)) to hulls
    }

    // ---- Intents -------------------------------------------------------------------------------

    /** Empty-plate card "Add model" (add-model AC7): the Open file path, same as the menu's Open file. */
    fun onAddModelClicked() {
        Napier.i(tag = TAG, message = "onAddModelClicked")
        onAddSourcePicked(AddSource.File)
    }

    /** Add model AC1, AC3: the "+" button opens the add sheet; the Objects sheet it may sit in closes first. */
    fun onAddClicked() {
        Napier.i(tag = TAG, message = "onAddClicked")
        if (!addEnabled(internal)) return
        closeObjectsSheet()
        update { it.copy(addSheet = true, selectionQuiet = false) }
    }

    /** Add model AC3: Cancel, swipe down, back, tap outside. */
    fun onAddSheetDismissed() {
        Napier.i(tag = TAG, message = "onAddSheetDismissed")
        update { it.copy(addSheet = false) }
    }

    /** Add-model AC2 / AC3 / AC5: a source row of the add sheet; the explanation sheet unless it was hidden for this source. */
    fun onAddSourcePicked(source: AddSource) {
        Napier.i(tag = TAG, message = "onAddSourcePicked(source=$source)")
        if (internal.addSheet) update { it.copy(addSheet = false) }
        if (source == AddSource.Paste) {
            onPasteClicked()
            return
        }
        if (!addEnabled(internal)) return
        // The flow (explanation sheet, file picker, match sheet, ZIP picker, error dialog) runs on the editor itself: the Objects sheet the
        // button sits in closes first, iOS cannot present any of them on top of it (the picker never opened, "Opening file" stayed up).
        closeObjectsSheet()
        if (source.name in preferences.hiddenAddSourceSheets) {
            Napier.i(tag = TAG, message = "Add source $source: sheet hidden, going straight on")
            continueWith(source)
        } else {
            update { it.copy(addSource = source, dontShowChecked = false) }
        }
    }

    /**
     * Built-in models AC2, AC3, AC6: a tile of the add sheet. Closes the sheet and adds [model] like an opened file: its STL is written to
     * the work folder, then the normal import runs.
     */
    fun onHandyModelPicked(model: HandyModel) {
        Napier.i(tag = TAG, message = "onHandyModelPicked(model=$model)")
        if (!internal.addSheet || !addEnabled(internal)) return
        val fileName = "${HandyModelCatalog.name(model)}.stl"
        update { it.copy(addSheet = false, importing = true, loader = BlockingLoaderState.opening(fileName)) }
        scope.launch { projectLock.withLock {
            val temp = "$workDir/import.stl"
            val written = withContext(ioDispatcher) {
                try {
                    Files.mkdirs(workDir)
                    HandyModelWriter(copyBundledModel).write(model = model, path = temp)
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Files.deleteRecursively(temp)
                    Result.failure(e)
                }
            }
            written.exceptionOrNull()?.let { e ->
                importFailed(fileName = fileName, e = e)
                return@withLock
            }
            loadAndImport(temp = temp, fileName = fileName, selectedEntries = null, onFinished = {})
        } }
    }

    fun onAddSourceDontShowToggled() {
        Napier.i(tag = TAG, message = "onAddSourceDontShowToggled")
        if (internal.addSource == null) return
        update { it.copy(dontShowChecked = !it.dontShowChecked) }
    }

    /** Add-model AC4 / AC5: the sheet's main button; a ticked "Don't show this again" is stored for this source only. */
    fun onAddSourceContinueClicked() {
        Napier.i(tag = TAG, message = "onAddSourceContinueClicked")
        val source = internal.addSource ?: return
        if (internal.dontShowChecked) {
            Napier.i(tag = TAG, message = "Add source $source: sheet hidden from now on")
            preferences.hiddenAddSourceSheets = preferences.hiddenAddSourceSheets + source.name
        }
        update { it.copy(addSource = null, dontShowChecked = false) }
        continueWith(source)
    }

    /** Add-model AC6: Not now, swipe down, back, tap outside. The checkbox is not stored. */
    fun onAddSourceDismissed() {
        Napier.i(tag = TAG, message = "onAddSourceDismissed")
        update { it.copy(addSource = null, dontShowChecked = false) }
    }

    /** The host put the editor on screen (iOS: page pushed, Android: slide-in started). The canvas fades in from now. */
    fun onEditorShown() {
        Napier.i(tag = TAG, message = "onEditorShown")
        if (!internal.shown) update { it.copy(shown = true) }
    }

    fun onUrlOpened() {
        Napier.i(tag = TAG, message = "onUrlOpened")
        update { it.copy(openUrl = null) }
    }

    private fun continueWith(source: AddSource) {
        val url = when (source) {
            AddSource.File -> null
            AddSource.Printables -> Strings.AddModel.PRINTABLES_URL
            AddSource.MakerWorld -> Strings.AddModel.MAKERWORLD_URL
            AddSource.Thingiverse -> Strings.AddModel.THINGIVERSE_URL
            AddSource.Paste -> return
        }
        if (url == null) {
            if (!addEnabled(internal)) return
            update { it.copy(filePicker = true) }
        } else {
            Napier.i(tag = TAG, message = "Opening $source in the browser")
            update { it.copy(openUrl = url) }
        }
    }

    private fun addEnabled(s: Internal) = s.phase !is Phase.Slicing && !s.importing

    private fun closeObjectsSheet() {
        if (internal.objectsOpen) update { it.copy(objectsOpen = false, slotPicker = null, objectsSelecting = false, objectsChecked = emptySet()) }
    }

    fun onFilePickCancelled() {
        Napier.i(tag = TAG, message = "onFilePickCancelled")
        update { it.copy(filePicker = false) }
    }

    /**
     * [source]: content:// URI (Android), file URL (iOS) or path; [fileName]: display name incl. extension. STL or 3MF. The models are
     * added to the plate (arrange-objects AC2, AC3): placed in free space, the last one selected.
     */
    fun onFilePicked(source: String, fileName: String) = onFilePicked(source = source, fileName = fileName, onFinished = {})

    /** Debug automation (`import:cache:NAME`): [name] inside the platform cache directory (the parent of [workDir]). */
    internal fun debugCachePath(name: String): String = "${workDir.substringBeforeLast('/')}/$name"

    /**
     * Same, [onFinished] runs when the import ended (success, failure, cancelled match sheet or cancelled ZIP picker): the source is no
     * longer needed (feature/incoming). A ZIP with 2+ models opens the ZIP picker first (zip-picker AC1).
     */
    fun onFilePicked(source: String, fileName: String, onFinished: () -> Unit) {
        Napier.i(tag = TAG, message = "Import started: $fileName")
        // A file arriving while the ZIP picker is open replaces it (the copy would overwrite its temp file).
        releasePendingZip()
        update { it.copy(filePicker = false, importing = true, zipPicker = null, loader = BlockingLoaderState.opening(fileName)) }
        scope.launch { projectLock.withLock {
            val temp = "$workDir/import.${fileName.substringAfterLast('.', "stl").lowercase()}"
            val isZip = fileName.substringAfterLast('.', "").lowercase() == "zip"
            val copied = withContext(ioDispatcher) {
                try {
                    Files.mkdirs(workDir)
                    importFile(source, temp)
                    Result.success(if (isZip) ModelZip.list(temp) else null)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Files.deleteRecursively(temp)
                    Result.failure(e)
                }
            }
            copied.exceptionOrNull()?.let { e ->
                importFailed(fileName = fileName, e = e)
                onFinished()
                return@withLock
            }
            val listing = copied.getOrNull()
            if (listing != null && listing.size >= 2) {
                Napier.i(tag = TAG, message = "ZIP picker opened: ${listing.size} models")
                pendingZip = PendingZip(fileName = fileName, temp = temp, onFinished = onFinished)
                update { it.copy(zipPicker = ZipPicker.open(zipName = fileName, entries = listing)) }
                return@withLock
            }
            loadAndImport(temp = temp, fileName = fileName, selectedEntries = null, onFinished = onFinished)
        } }
    }

    /** Reads the copied [temp] ([selectedEntries]: ZIP entries, null = all), then the match sheet or the import. Caller holds [projectLock]. */
    private suspend fun loadAndImport(temp: String, fileName: String, selectedEntries: List<String>?, onFinished: () -> Unit) {
        val outDir = "$workDir/import-models"
        // A plain STL is moved into the project from its local copy ([temp]), so both stay until the import ended.
        val cleanup = listOf(temp, outDir)
        val read = withContext(ioDispatcher) {
            try {
                Result.success(ModelFileLoader(threeMf).load(path = temp, fileName = fileName, scratch = outDir, selectedEntries = selectedEntries))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                cleanup.forEach { Files.deleteRecursively(it) }
                Result.failure(e)
            }
        }
        val loaded = read.getOrNull()
        if (loaded == null) {
            importFailed(fileName = fileName, e = read.exceptionOrNull() ?: IllegalStateException())
            onFinished()
            return
        }
        val info = loaded.fileInfo
        if (info != null && loaded.usedFilaments.size > 1) {
            // AC38: a file with several filaments asks where they go before anything is imported.
            awaitResolved()
            val match = withContext(ioDispatcher) { buildMatch(loaded = loaded, info = info, fileName = fileName) }
            Napier.i(tag = TAG, message = "Match filaments: ${match.used.size} file filaments, ${match.slots.size - match.baseCount} new slots, ${match.overflowRows.size} over the limit")
            update { it.copy(importing = false, pendingMatch = PendingMatch(loaded = loaded, fileName = fileName, cleanup = cleanup, match = match, onFinished = onFinished)) }
            return
        }
        commitImport(loaded = loaded, fileName = fileName, match = null, cleanup = cleanup)
        onFinished()
    }

    /** Zip-picker AC5. */
    fun onZipEntryToggled(id: String) {
        Napier.i(tag = TAG, message = "onZipEntryToggled")
        update { s -> s.copy(zipPicker = s.zipPicker?.toggled(id)) }
    }

    /** Zip-picker AC6. */
    fun onZipFolderExpandToggled(id: String) {
        Napier.i(tag = TAG, message = "onZipFolderExpandToggled")
        update { s -> s.copy(zipPicker = s.zipPicker?.expandToggled(id)) }
    }

    /** Zip-picker AC7. */
    fun onZipSelectAllToggled() {
        Napier.i(tag = TAG, message = "onZipSelectAllToggled")
        update { s -> s.copy(zipPicker = s.zipPicker?.selectAllToggled()) }
    }

    /** Zip-picker AC9: imports the checked models; the sheet closes, the importing indicator stays until the import ended. */
    fun onZipImportClicked() {
        val picker = internal.zipPicker ?: return
        val pending = pendingZip ?: return
        Napier.i(tag = TAG, message = "onZipImportClicked(selected=${picker.selectedCount()})")
        if (!picker.render().importEnabled) return
        pendingZip = null
        update { it.copy(zipPicker = null) }
        scope.launch { projectLock.withLock {
            loadAndImport(temp = pending.temp, fileName = pending.fileName, selectedEntries = picker.selectedPaths(), onFinished = pending.onFinished)
        } }
    }

    /** Zip-picker AC10: Cancel, swipe down, back, tap outside. Nothing is imported, the copy is deleted. */
    fun onZipPickerDismissed() {
        Napier.i(tag = TAG, message = "onZipPickerDismissed")
        if (internal.zipPicker == null) return
        releasePendingZip()
        update { it.copy(zipPicker = null, importing = false) }
    }

    private var pendingZip: PendingZip? = null

    /** Deletes the copy of a ZIP that waits in the picker and releases its source (feature/incoming). */
    private fun releasePendingZip() {
        val pending = pendingZip ?: return
        pendingZip = null
        Files.delete(pending.temp)
        pending.onFinished()
    }

    private fun importFailed(fileName: String, e: Throwable) {
        Napier.w(tag = TAG, message = "Import of $fileName failed (${e::class.simpleName}: ${e.message})", throwable = e)
        update { it.copy(importing = false, dialog = dialog(Strings.importFailedTitle(fileName), importFailureMessage(e))) }
    }

    /** The project's slots as [SlotOption]s (on the empty plate the scratch slots, multi-color AC54); empty for an empty plate on its first slot (the file's slots replace the seed). */
    private fun matchBase(s: Internal): List<SlotOption> {
        val resolved = s.resolved ?: return emptyList()
        val count = slotCount(s)
        if (plateObjects(s).isEmpty() && count <= 1) return emptyList()
        return (0 until count).map { SlotOption(ref = resolved.filamentIds.getOrElse(it) { "" }, name = slotName(s, it), color = slotColor(s, it)) }
    }

    /** The import can start before the profiles are resolved (Projects hand-over, debug import): the fallback needs the project's real first filament. */
    private suspend fun awaitResolved() {
        withTimeoutOrNull(RESOLVE_WAIT) { while (internal.resolved == null) delay(20) }
    }

    /** AC39: profile per file filament (user filaments by preset name, Orca id, type; else the project's first slot), slots, merging. IO. */
    private suspend fun buildMatch(loaded: LoadedModels, info: ThreeMfInfo, fileName: String): ImportMatch {
        val s = internal
        val resolved = s.resolved
        val fallback = SlotOption(
            ref = resolved?.filamentIds?.firstOrNull() ?: ProfileRef.formatPreset(Library.SEED_FILAMENT),
            name = slotName(s, 0).ifBlank { shortProfileName(Library.SEED_FILAMENT.name) },
            color = slotColor(s, 0),
        )
        val profileFor = loaded.usedFilaments.associateWith { index ->
            val f = info.filaments.getOrNull(index)
            val found = f?.let { profiles.matchUserFilament(name = it.name, orcaId = it.orcaId, type = it.type) }
            found?.let { SlotOption(ref = it.ref, name = shortProfileName(it.name), color = it.color, matchKind = it.kind) } ?: fallback
        }
        return ImportMatch.build(
            fileName = fileName,
            info = info,
            used = loaded.usedFilaments,
            objects = loaded.objects,
            profileOf = { profileFor.getValue(it) },
            base = matchBase(s),
            maxSlots = maxSlots(resolved),
        ).copy(choices = profiles.filamentChoices(printerId = resolved?.printerId))
    }

    /** AC38, AC39: tapping a file filament's slot control opens the filament picker for it. */
    fun onMatchSlotTapped(row: Int) {
        Napier.i(tag = TAG, message = "onMatchSlotTapped")
        val pending = internal.pendingMatch ?: return
        if (row !in pending.match.used.indices) return
        update { it.copy(pendingMatch = pending.withMatch(pending.match.copy(pickerRow = row, pickerQuery = ""))) }
    }

    fun onMatchPickerDismissed() {
        Napier.i(tag = TAG, message = "onMatchPickerDismissed")
        val pending = internal.pendingMatch ?: return
        update { it.copy(pendingMatch = pending.withMatch(pending.match.copy(pickerRow = null, pickerQuery = ""))) }
    }

    /** AC39: the picker's search field (the text is not logged). */
    fun onMatchSearchChanged(query: String) {
        Napier.i(tag = TAG, message = "onMatchSearchChanged")
        val pending = internal.pendingMatch ?: return
        if (pending.match.pickerRow == null) return
        update { it.copy(pendingMatch = pending.withMatch(pending.match.copy(pickerQuery = query))) }
    }

    /** AC39: a filament ([ref] = user profile id or `lib:` ref of the picker's lists) for the open row; free for everyone. */
    fun onMatchFilamentPicked(ref: String) {
        Napier.i(tag = TAG, message = "onMatchFilamentPicked")
        val pending = internal.pendingMatch ?: return
        val row = pending.match.pickerRow ?: return
        val choice = (pending.match.choices.yours + pending.match.choices.library).firstOrNull { it.ref == ref } ?: return
        update { it.copy(pendingMatch = pending.withMatch(pending.match.withFilament(row = row, choice = choice))) }
    }

    /** AC38, AC42: [slot] (0-based, of the sheet's picker) for the open row; free users: slots other than 1 open the paywall, the pick follows a grant. */
    fun onMatchSlotPicked(slot: Int) {
        Napier.i(tag = TAG, message = "onMatchSlotPicked")
        val pending = internal.pendingMatch ?: return
        val row = pending.match.pickerRow ?: return
        if (slot !in pending.match.slots.indices) return
        val apply = { internal.pendingMatch?.let { p -> update { it.copy(pendingMatch = p.withMatch(p.match.withPick(row = row, slot = slot))) } } }
        if (slot == 0) {
            apply()
        } else {
            update { it.copy(pendingMatch = pending.withMatch(pending.match.copy(pickerRow = null, pickerQuery = ""))) }
            gate()?.request(feature = de.crysxd.pocketknife.feature.pro.ProFeature.MultiColor, onGranted = { apply() }) ?: apply()
        }
    }

    /** AC38: imports the file with the matched slots. */
    fun onMatchImportClicked() {
        Napier.i(tag = TAG, message = "onMatchImportClicked")
        val pending = internal.pendingMatch ?: return
        update { it.copy(pendingMatch = null, importing = true, loader = BlockingLoaderState.addingModels(pending.fileName)) }
        scope.launch { projectLock.withLock {
            commitImport(loaded = pending.loaded, fileName = pending.fileName, match = pending.match, cleanup = pending.cleanup)
            pending.onFinished()
        } }
    }

    /** AC38: Cancel (or swiping the sheet away): nothing is imported. */
    fun onMatchCancelled() {
        Napier.i(tag = TAG, message = "onMatchCancelled")
        val pending = internal.pendingMatch ?: return
        update { it.copy(pendingMatch = null) }
        scope.launch(ioDispatcher) { pending.cleanup.forEach { Files.deleteRecursively(it) } }
        pending.onFinished()
    }

    private fun PendingMatch.withMatch(next: ImportMatch) = PendingMatch(loaded = loaded, fileName = fileName, cleanup = cleanup, match = next, onFinished = onFinished)

    /**
     * Color painting AC25: the file's filament numbers in the colour paint become slots like the parts' filaments do: [match] says where each file
     * filament goes (no match = the file uses one filament: everything is slot 1). The engine rewrites the PKP3 files in the scratch folder; a file
     * that ends up unpainted is dropped. Blocking, call from IO.
     */
    private fun remapImportedPaint(objects: List<NewObject>, match: ImportMatch?): List<NewObject> {
        val files = objects.flatMap { o -> listOfNotNull(o.paint.color) + o.parts.mapNotNull { it.paint.color } }.distinct()
        if (files.isEmpty()) return objects
        val map = match?.paintStateMap() ?: List(PaintSession.COLOR_STATES + 1) { if (it == 0) 0 else 1 }
        val needed = files.filter { path ->
            val mask = PaintFile.header(path)?.usedMask ?: 0
            (1..PaintSession.COLOR_STATES).any { (mask shr it) and 1 == 1 && map[it] != it }
        }
        if (needed.isEmpty()) return objects
        val bridge = paintBridge
        val replaced: Map<String, String?> = if (bridge == null) {
            Napier.w(tag = TAG, message = "Import: no engine to remap the colour paint, it is left out")
            needed.associateWith { null }
        } else {
            runCatching { bridge.paintRemap(map = map, files = needed.map { PaintRemapFile(input = it, output = "$it.remap") }) }.fold(
                onSuccess = { results -> needed.indices.associate { i -> needed[i] to "${needed[i]}.remap".takeIf { !results[i].empty } } },
                onFailure = { e ->
                    Napier.w(tag = TAG, message = "Import: remapping the colour paint failed, it is left out", throwable = e)
                    needed.associateWith { null }
                },
            )
        }
        fun swap(path: String?): String? = if (path != null && replaced.containsKey(path)) replaced[path] else path
        return objects.map { o ->
            o.copy(
                paint = o.paint.copy(color = swap(o.paint.color)),
                parts = o.parts.map { it.copy(paint = it.paint.copy(color = swap(it.paint.color))) },
            )
        }
    }

    /** The part of an import after the file is read (and, for several filaments, matched): store, place, show. Holds [projectLock]. */
    private suspend fun commitImport(loaded: LoadedModels, fileName: String, match: ImportMatch?, cleanup: List<String>) {
        val finished = match?.finish(loaded.objects)
        // Slots of a plate that has objects: the new ones are appended first (as "Add color" would), the objects then use them.
        if (finished != null && finished.newSlots.isNotEmpty() && match.baseCount > 0) {
            val ids = internal.resolved?.filamentIds.orEmpty()
            applySlots(
                filamentIds = ids + finished.newSlots.map { it.ref },
                slotColors = explicitColors(ids.size) + finished.newSlots.map { it.color },
                order = ids.indices.toList() + finished.newSlots.map { null },
                oldToNew = { it },
                active = internal.activeSlot,
            )
        }
        val knownProfiles = internal.resolved
        val current = internal.project
        val knownHulls = internal.hulls
        val replaceSeed = finished != null && match.baseCount == 0
        // Multi-plate AC23: a file with plate data (Orca / Bambu) brings its plates. A new project takes all of them; an open project gets a
        // multi-plate file's plates appended (a single-plate file goes onto the current plate as before).
        val plateNames = loaded.plateNames
        val createPlates = projectId == null && plateNames.isNotEmpty()
        val appendPlates = projectId != null && plateNames.size > 1
        val result = withContext(ioDispatcher) {
            try {
                val name = fileName.substringBeforeLast('.').ifBlank { fileName }
                val objects = remapImportedPaint(objects = finished?.objects ?: loaded.objects, match = match)
                val existing = projectId
                val project = if (existing == null) {
                    var set = internal.draft ?: profiles.newProjectProfiles().getOrNull() ?: ProjectProfileSet()
                    if (replaceSeed) {
                        // The file's filaments become the project's slots (AC39); names and snapshots come from resolving them.
                        val slots = finished.newSlots
                        val seeded = set.copy(filamentIds = slots.map { it.ref }, slotColors = slots.map { it.color }, names = set.names.copy(filaments = emptyList()), snapshots = set.snapshots?.copy(filaments = emptyList()))
                        val resolvedSet = profiles.resolve(seeded).getOrNull()
                        set = if (resolvedSet != null) seeded.copy(filamentIds = resolvedSet.filamentIds, names = resolvedSet.names, snapshots = resolvedSet.snapshots) else seeded
                    }
                    repository.create(name = name, objects = objects, profiles = set, plateNames = if (createPlates) plateNames else emptyList(), plateSettings = if (createPlates) loaded.plateSettings else emptyList())
                } else {
                    // The plate may have edits that are not on disk yet.
                    if (current != null) repository.save(current)
                    val saved = if (appendPlates) {
                        repository.addPlates(id = existing, objects = objects, plateNames = plateNames, plateSettings = loaded.plateSettings)
                    } else {
                        repository.addObjects(id = existing, objects = objects, plateId = current?.plate?.id)
                    }
                    if (replaceSeed) {
                        // An empty plate on its first slot: the file's filaments replace that slot.
                        val slots = finished.newSlots
                        val next = saved.copy(filamentIds = slots.map { it.ref }, slotColors = slots.map { it.color }, profileNames = saved.profileNames.copy(filaments = emptyList()), changes = saved.changes.copy(filaments = emptyList()))
                        val resolvedNext = profiles.resolve(next, snapshots = repository.loadSnapshots(next.id)?.copy(filaments = emptyList())).getOrNull()
                        if (resolvedNext != null) {
                            repository.saveSnapshots(id = next.id, snapshots = resolvedNext.snapshots)
                            repository.save(next.copy(profileNames = resolvedNext.names))
                        } else {
                            saved
                        }
                    } else {
                        saved
                    }
                }
                val resolved = if (replaceSeed || knownProfiles == null) profiles.resolve(project = project, snapshots = repository.loadSnapshots(project.id)).getOrNull() else knownProfiles
                val entries = if (knownProfiles == null) resolved?.let { profiles.sheetEntries(it).getOrNull() } else null
                val bed = resolved?.let { PrinterGeometry.bed(it.printer) } ?: PrinterGeometry.fallbackBed()
                val hulls = HashMap(knownHulls)
                if (createPlates || appendPlates) {
                    // Every new plate is placed on its own; the project shows the first one.
                    val fresh = if (appendPlates) project.plates.takeLast(plateNames.size) else project.plates
                    for (o in fresh.flatMap { it.objects }) hulls.getOrPut(o.meshFile) { MeshHull.load(repository.meshPath(id = project.id, obj = o)) }
                    var placed = project
                    var unplaced = 0
                    var failed = false
                    fresh.forEachIndexed { i, plate ->
                        if (plate.objects.isEmpty()) return@forEachIndexed
                        val transforms = objects.filter { it.plate.coerceIn(0, plateNames.size - 1) == i }.map { it.transform }
                        val placement = plateImport.place(
                            existing = emptyList(),
                            added = plate.objects,
                            fileTransforms = if (loaded.keepFileTransforms) transforms else null,
                            bed = bed,
                            hulls = hulls,
                        )
                        unplaced += placement.unplaced
                        failed = failed || placement.failed
                        placed = placed.withPlate(plate.id) { it.copy(objects = placement.objects) }
                    }
                    val saved = repository.save(placed)
                    val shown = saved.plate
                    Result.success(Imported(saved, hulls, resolved, entries, Placement(shown.objects, unplaced = unplaced, failed = failed), shown.objects.map { it.id }, hadPlate = existing != null, appended = appendPlates))
                } else {
                    val added = project.objects.takeLast(objects.size)
                    for (o in added) hulls.getOrPut(o.meshFile) { MeshHull.load(repository.meshPath(id = project.id, obj = o)) }
                    val placement = plateImport.place(
                        existing = project.objects.dropLast(objects.size),
                        added = added,
                        fileTransforms = if (loaded.keepFileTransforms) objects.map { it.transform } else null,
                        bed = bed,
                        hulls = hulls,
                    )
                    val saved = repository.save(project.withObjects(placement.objects))
                    Result.success(Imported(saved, hulls, resolved, entries, placement, added.map { it.id }, hadPlate = existing != null))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                cleanup.forEach { Files.deleteRecursively(it) }
            }
        }
        result.fold(
            onSuccess = { imported ->
                Napier.i(tag = TAG, message = "Import done: $fileName -> project ${imported.project.id}, ${imported.addedIds.size} objects added (${imported.project.objects.size} on plate), ${imported.placement.unplaced} unplaced")
                projectId = imported.project.id
                // AC16: a plate change leaves Preview and discards the result.
                if (!imported.appended) {
                    revealJob?.cancel()
                    discardPreviewFiles()
                }
                if (imported.appended && current != null) pushPlatesUndo(current) else if (imported.hadPlate && current != null) pushUndo(before = current.objects, affectedId = null, mergeKey = null)
                val shown = { it: Internal ->
                    it.copy(
                        project = imported.project,
                        hulls = imported.hulls,
                        resolved = if (replaceSeed) imported.resolved ?: it.resolved else it.resolved ?: imported.resolved,
                        entries = it.entries ?: imported.entries,
                        thumbnailStale = true,
                        importing = false,
                        // New models spawn in like copies do.
                        spawnAnimation = SpawnAnimation(objectIds = imported.addedIds, id = (it.spawnAnimation?.id ?: 0) + 1),
                        outsideBedDialog = false,
                    )
                }
                if (imported.appended) {
                    // The open plate keeps its result; the first new plate is shown (AC23).
                    showPlate(imported.project, shown)
                } else {
                    update { shown(it).copy(phase = Phase.Edit, session = ArrangeSession(selectedId = imported.addedIds.lastOrNull().takeIf { _ -> plateNames.size < 2 })) }
                }
                // AC55: a file with fewer filaments than the printer has tools.
                applyLock.withLock { padToolSlotsLocked() }
                when {
                    imported.placement.failed -> Unit
                    imported.placement.unplaced > 0 -> showToast(Strings.Arrange.DOESNT_FIT)
                }
            },
            onFailure = { e -> importFailed(fileName = fileName, e = e) },
        )
    }

    private fun renderAddSourceSheet(source: AddSource, dontShowChecked: Boolean): AddSourceSheetState {
        val site = when (source) {
            AddSource.File -> null
            AddSource.Printables -> Strings.AddModel.PRINTABLES
            AddSource.MakerWorld -> Strings.AddModel.MAKERWORLD
            AddSource.Thingiverse -> Strings.AddModel.THINGIVERSE
            AddSource.Paste -> null
        }
        val steps = if (site == null) {
            listOf(
                Strings.AddModel.FILE_STEP_1_TITLE to Strings.AddModel.FILE_STEP_1_DETAIL,
                Strings.AddModel.FILE_STEP_2_TITLE to Strings.AddModel.FILE_STEP_2_DETAIL,
                Strings.AddModel.FILE_STEP_3_TITLE to Strings.AddModel.FILE_STEP_3_DETAIL,
            )
        } else {
            listOf(
                Strings.AddModel.siteStep1Title(site) to Strings.AddModel.SITE_STEP_1_DETAIL,
                Strings.AddModel.SITE_STEP_2_TITLE to Strings.AddModel.SITE_STEP_2_DETAIL,
                Strings.AddModel.siteStep3Title to Strings.AddModel.siteStep3Detail,
            )
        }
        return AddSourceSheetState(
            source = source,
            title = site?.let { Strings.AddModel.siteTitle(it) } ?: Strings.AddModel.FILE_TITLE,
            message = site?.let { Strings.AddModel.siteLead(it) } ?: Strings.AddModel.fileLead,
            steps = steps.mapIndexed { i, (title, detail) -> AddSourceStepState(number = "${i + 1}", title = title, detail = detail) },
            dontShowLabel = Strings.AddModel.DONT_SHOW_AGAIN,
            dontShowChecked = dontShowChecked,
            continueLabel = site?.let { Strings.AddModel.siteCta(it) } ?: Strings.AddModel.FILE_CTA,
            notNowLabel = Strings.AddModel.NOT_NOW,
        )
    }

    private class Imported(
        val project: ProjectFile,
        val hulls: Map<String, MeshHull>,
        val resolved: ResolvedProfiles?,
        val entries: SheetEntries?,
        val placement: Placement,
        val addedIds: List<String>,
        val hadPlate: Boolean,
        /** A multi-plate file's plates were appended to the open project (it shows the first new one, multi-plate AC23). */
        val appended: Boolean = false,
    )

    /** A project the repository returned (profiles, name) keeps the plate the editor has now: edits may be newer than what was saved. */
    private fun ProjectFile.withPlateOf(current: ProjectFile?): ProjectFile = if (current == null) this else copy(plates = current.plates, currentPlate = current.currentPlate, clipboard = current.clipboard, flush = current.flush)

    fun onSliceClicked() {
        Napier.i(tag = TAG, message = "onSliceClicked (${plateObjects().size} objects, phase ${internal.phase::class.simpleName})")
        keepLayerAfterSlice = null
        sliceAllIntent = false
        if (internal.sliceMenuOpen) update { it.copy(sliceMenuOpen = false) }
        if (internal.arranging || plateObjects().isEmpty() || internal.phase != Phase.Edit || internal.importing || internal.resolved == null) return
        // Multi-color AC18: a tower that touches an object or leaves the bed blocks Slice until it is free.
        if (towerBlock(internal) != null) return
        // AC6: a model outside the bed is never sliced; the dialog offers Arrange all.
        if (fitsOf(internal).values.any { it.outside }) {
            update { it.copy(outsideBedDialog = true, session = ArrangeSession()) }
            return
        }
        if (internal.notificationPermissionRequest || internal.notificationExplainer) return
        // Multi-color AC44: a free user slices a multi-color plate in one color; the sheet explains and offers the trial.
        if (isFree() && usedSlots(internal).size > 1) {
            update { it.copy(sliceGate = true, sheet = null, session = ArrangeSession(), towerSelected = false) }
            return
        }
        // Background slicing AC1: explain before the system prompt; the slice waits for the answer. App settings AC5: not with the switch off.
        if (preferences.backgroundSlicing && explainerDue()) {
            preferences.notificationExplainerShownAt = now()
            update { it.copy(notificationExplainer = true, sheet = null) }
            return
        }
        startSlice()
    }

    /** Explainer "Allow notifications": system prompt next, the slice starts after its answer. */
    fun onNotificationExplainerAllowClicked() {
        Napier.i(tag = TAG, message = "onNotificationExplainerAllowClicked")
        if (!internal.notificationExplainer) return
        update { it.copy(notificationExplainer = false, notificationPermissionRequest = true) }
    }

    /** Explainer "Not now", swipe down, back or tap outside: quiet notifications (iOS), slice starts. AC1b. */
    fun onNotificationExplainerDismissed() {
        Napier.i(tag = TAG, message = "onNotificationExplainerDismissed")
        if (!internal.notificationExplainer) return
        update { it.copy(notificationExplainer = false) }
        background.requestQuietNotifications()
        startSliceIfPossible()
    }

    /** Answer to [EditorState.notificationPermissionRequest] (granted, denied or dismissed). */
    fun onNotificationPermissionResult(granted: Boolean) {
        Napier.i(tag = TAG, message = "onNotificationPermissionResult(granted=$granted)")
        if (!internal.notificationPermissionRequest) return
        preferences.notificationPromptAnswered = true
        update { it.copy(notificationPermissionRequest = false) }
        startSliceIfPossible()
    }

    /** Never after the system prompt was answered; after "Not now" again 14 days later. */
    private fun explainerDue(): Boolean {
        if (background.notificationsEnabled || preferences.notificationPromptAnswered) return false
        val shownAt = preferences.notificationExplainerShownAt ?: return true
        return now() - shownAt >= EXPLAINER_INTERVAL_MS
    }

    private fun startSliceIfPossible() {
        if (sliceAllIntent) {
            sliceAllIntent = false
            onSliceAllClicked()
            return
        }
        if (plateObjects().isNotEmpty() && internal.phase == Phase.Edit && fitsOf(internal).values.none { it.outside } && !internal.importing) startSlice()
    }

    private fun newEstimator(plate: ProjectPlate) = SliceProgressEstimator(
        layerCount = ceil(plateHeight(plate) / layerHeight()).toInt().coerceAtLeast(1),
        timeSource = timeSource,
    )

    /**
     * One engine run for [plate] (the same pipeline for Slice and Slice all, multi-plate AC10): profiles, plate, prime tower, thumbnails,
     * engine. Returns the result as a preview phase; throws [SliceFailure]. Reports Orca's stage through [estimator] and [onProgress];
     * deletes its files when cancelled. The canvas only shows the current plate, so only that plate gets G-code thumbnails.
     */
    private suspend fun slicePlate(
        plate: ProjectPlate,
        oneColor: Boolean,
        estimator: SliceProgressEstimator,
        sliceMark: kotlin.time.TimeMark,
        onProgress: (stage: String) -> Unit,
    ): Phase.Preview {
        var lastStage: String? = null
        // Stopped-while-slicing spec AC1: on disk while the engine runs, so the next launch knows about a killed process.
        val markedProject = projectId
        val output = "$workDir/slices/slice-${kotlin.random.Random.nextLong(0, Long.MAX_VALUE).toString(36)}.gcode"
        try {
            if (markedProject != null) {
                withContext(ioDispatcher) {
                    runCatching { repository.markSliceRunning(id = markedProject, startedAt = now()) }
                        .onFailure { Napier.w(tag = TAG, message = "Writing the slice marker failed: $markedProject", throwable = it) }
                }
            }
            withContext(ioDispatcher) { Files.mkdirs("$workDir/slices") }
            val full = internal.resolved ?: throw SliceFailure(SliceFailure.Kind.Config, Strings.PROFILES_UNAVAILABLE)
            // AC44: one color = the config of slot 1 alone; the project keeps its slots.
            val resolved = if (oneColor) full.oneColor() else full
            val assembled = profiles.assemble(
                resolved,
                slotColors = if (oneColor) emptyList() else internal.project?.slotColors.orEmpty(),
                flush = if (oneColor) null else internal.project?.flush,
                plateType = internal.project?.plateType,
            ).getOrElse {
                throw SliceFailure(SliceFailure.Kind.Config, it.message ?: Strings.PROFILES_UNAVAILABLE)
            }
            val project = internal.project
            if (project != null && (full.snapshotChanged || full.fallback)) {
                val saved = withContext(ioDispatcher) { persistProfiles(project = project, resolved = full, pending = internal.pendingTransfer) }
                update { it.copy(project = saved.withPlateOf(it.project), resolved = full.copy(snapshotChanged = false, fallback = false)) }
            }
            val slots = resolved.filaments.size
            val enginePlate = PlateBuilder.plate(
                objects = plate.objects,
                meshPath = { repository.meshPath(id = internal.project!!.id, obj = it) },
                bed = display(internal).bed,
                slots = slots,
                partPath = { repository.partPath(id = internal.project!!.id, part = it) },
                layerItems = plate.layerItems,
                paintPath = { repository.filePath(id = internal.project!!.id, relative = it) },
                // Color painting AC12: "Slice in one color" slices without colour paint (each part in its slot); the project keeps it.
                colorPaint = !oneColor,
            )
            // Multi-plate AC36: the plate's settings go on top of the project's (plate wins).
            val plateOverrides = assembled.overrides + PlateSettings.toOrca(plate.settings)
            val towerOverrides = if (slots > 1) primeTowerOverrides(assembled.path, plateOverrides, output, enginePlate, plate.primeTower) else emptyMap()
            // G-code thumbnails (gcode-thumbnails.md): rendered by the canvas now, read by the engine while it writes the G-code.
            val thumbnailDir = "$output.thumbs"
            val thumbnails = plate.id == internal.project?.plate?.id && renderThumbnails(
                sizes = GcodeThumbnails.sizes(value = resolved.printer["thumbnails"], bambu = ConfigAssembler.isBblPrinter(resolved.printer)),
                dir = thumbnailDir,
            )
            var completed: SliceEvent.Completed? = null
            engine.slice(
                SliceRequest(
                    configPath = assembled.path,
                    overrides = towerOverrides + mixedTemperatureOverrides(slots) + if (thumbnails) plateOverrides + (GcodeThumbnails.DIR_KEY to thumbnailDir) else plateOverrides,
                    outputPath = output,
                    plate = enginePlate,
                ),
            ).collect { event ->
                when (event) {
                    is SliceEvent.Progress -> {
                        // "Generating G-code: layer 12" counts up per layer: one line per stage, not per layer.
                        val stageName = event.stage.substringBefore(':')
                        if (stageName != lastStage) {
                            lastStage = stageName
                            Napier.i(tag = TAG, message = "Slice stage: $stageName (${sliceMark.elapsedNow().inWholeMilliseconds} ms)")
                        }
                        estimator.report(percent = event.percent, stage = event.stage)
                        onProgress(Strings.stage(event.stage))
                    }
                    is SliceEvent.Completed -> completed = event
                }
            }
            val event = completed ?: throw SliceFailure(SliceFailure.Kind.Config, Strings.SLICE_FAILED_TITLE)
            Napier.i(tag = TAG, message = "Slice done in ${sliceMark.elapsedNow().inWholeMilliseconds} ms: print time ${event.printTime.formatPrintTime()}, ${formatGrams(event.filamentGrams)}")
            return Phase.Preview(
                gcodePath = event.gcodePath,
                printTime = event.printTime,
                grams = event.filamentGrams,
                filamentMillimetres = event.filamentMillimetres,
                thumbnailDir = thumbnailDir.takeIf { thumbnails },
                layerEnds = null,
                features = emptyList(),
                layer = 1,
                move = 0,
                filaments = event.filaments,
                filamentChanges = event.filamentChanges,
                oneColor = oneColor,
            )
        } catch (e: CancellationException) {
            Napier.i(tag = TAG, message = "Slice cancelled")
            withContext(kotlinx.coroutines.NonCancellable + ioDispatcher) {
                Files.delete(output)
                Files.delete(statsPathOf(output))
                Files.deleteRecursively("$output.thumbs")
            }
            throw e
        } finally {
            if (markedProject != null) {
                withContext(kotlinx.coroutines.NonCancellable + ioDispatcher) {
                    runCatching { repository.clearSliceRunning(markedProject) }
                        .onFailure { Napier.w(tag = TAG, message = "Deleting the slice marker failed: $markedProject", throwable = it) }
                }
            }
        }
    }

    private fun startSlice(oneColor: Boolean = false) {
        Napier.i(tag = TAG, message = "Slice started (${plateObjects().size} objects, oneColor=$oneColor, background=${preferences.backgroundSlicing}, animate=${preferences.animatePreview})")
        val sliceMark = timeSource.markNow()
        val plate = internal.project?.plate ?: return
        update { it.copy(phase = Phase.Slicing(fraction = 0f, stage = Strings.stage("Preparing")), sheet = null, session = ArrangeSession(), cantSlice = null, sliceGate = false, sliceMenuOpen = false) }
        val estimator = newEstimator(plate)
        animateThisSlice = preferences.animatePreview
        backgroundThisSlice = preferences.backgroundSlicing
        cancelledInBackground = false
        if (backgroundThisSlice) {
            backgroundActive = true
            background.start(
                title = Strings.backgroundTitle(internal.project?.name?.ifBlank { null } ?: Strings.APP_NAME),
                subtitle = Strings.stage("Preparing"),
                onCancelled = { scope.launch { if (internal.phase is Phase.Slicing) cancelSlice() } },
            )
        }
        sliceJob = scope.launch {
            // Keep the bar moving between Orca's milestones.
            val ticker = launch {
                while (true) {
                    delay(250)
                    update { s -> (s.phase as? Phase.Slicing)?.let { s.copy(phase = it.copy(fraction = estimator.fraction())) } ?: s }
                    reportBackgroundProgress()
                }
            }
            try {
                val result = slicePlate(
                    plate = plate,
                    oneColor = oneColor,
                    estimator = estimator,
                    sliceMark = sliceMark,
                    onProgress = { stage ->
                        update {
                            if (it.phase !is Phase.Slicing) return@update it
                            it.copy(phase = Phase.Slicing(fraction = estimator.fraction(), stage = stage))
                        }
                        reportBackgroundProgress()
                    },
                )
                finishBackground(
                    BackgroundNotification(
                        title = Strings.SLICE_FINISHED,
                        text = Strings.readyToPrint(internal.project?.name?.ifBlank { null } ?: Strings.APP_NAME),
                        failed = false,
                    ),
                )
                update { it.copy(phase = result, successHaptic = it.successHaptic + 1, plateFailed = it.plateFailed - plate.id) }
                review?.onSliceSucceeded()
                if (oneColor) showToast(Strings.MultiColor.slicedOneColor(slotName(internal, 0)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: SliceFailure) {
                Napier.w(tag = TAG, message = "Slice failed (${e.kind}): ${e.message}", throwable = e)
                reviewSliceFailed(e)
                if (e.kind == SliceFailure.Kind.OutsideBed) {
                    finishBackground(BackgroundNotification(title = Strings.SLICE_FAILED_TITLE, text = Strings.Arrange.OUTSIDE_TITLE, failed = true))
                    update { it.copy(phase = Phase.Edit, outsideBedDialog = true) }
                    return@launch
                }
                // Painting AC25: a paint file that does not belong to its mesh is dropped, the user slices again.
                if (e.kind == SliceFailure.Kind.PaintMismatch) {
                    finishBackground(BackgroundNotification(title = Strings.SLICE_FAILED_TITLE, text = Strings.SLICE_FAILED_TITLE, failed = true))
                    update { it.copy(phase = Phase.Edit) }
                    dropPaintOfObjectsNamed(e.paintObject)
                    return@launch
                }
                // Multi-color AC19: Orca's validation of a multi-color plate lists as cards in a sheet, not a dialog.
                if (e.kind == SliceFailure.Kind.Validation && !oneColor && slotCount(internal) > 1) {
                    val problems = problemsOf(e.message.orEmpty())
                    finishBackground(BackgroundNotification(title = Strings.SLICE_FAILED_TITLE, text = Strings.MultiColor.CANT_SLICE_TITLE, failed = true))
                    update { it.copy(phase = Phase.Edit, cantSlice = problems) }
                    return@launch
                }
                val gcodeKey = e.configKey?.takeIf { e.kind == SliceFailure.Kind.Gcode && printers.isPrinterGcodeKey(it) }
                if (gcodeKey != null) {
                    finishBackground(BackgroundNotification(title = Strings.GCODE_ERROR_TITLE, text = Strings.SLICE_FAILED_TITLE, failed = true))
                    update { it.copy(phase = Phase.Edit, gcodeError = GcodeError(configKey = gcodeKey, message = gcodeErrorMessage(e.message.orEmpty(), gcodeKey))) }
                    return@launch
                }
                val message = failureMessage(e)
                finishBackground(BackgroundNotification(title = Strings.SLICE_FAILED_TITLE, text = message, failed = true))
                update { it.copy(phase = Phase.Edit, dialog = dialog(Strings.SLICE_FAILED_TITLE, message)) }
            } finally {
                ticker.cancel()
                finishBackground(notification = null)
                if (!cancelledInBackground) withContext(kotlinx.coroutines.NonCancellable + ioDispatcher) { setInterrupted(false) }
            }
        }
    }

    private fun failureMessage(e: SliceFailure): String = when {
        e.message.orEmpty().contains("outside", ignoreCase = true) -> Strings.SLICE_FAILED_OUTSIDE
        e.message.orEmpty().contains("empty", ignoreCase = true) ||
            e.message.orEmpty().contains("nothing to", ignoreCase = true) -> Strings.SLICE_FAILED_EMPTY
        else -> e.message ?: Strings.SLICE_FAILED_TITLE
    }

    // ---- Slice all (multi-plate spec AC9 to AC14) -----------------------------------------

    /** True while a blocking check of Slice all (notification explainer, one-color gate) waits for the user; the run starts after it. */
    private var sliceAllIntent = false

    /** AC9: the arrow of the split Slice button. */
    fun onSliceMenuClicked() {
        Napier.i(tag = TAG, message = "onSliceMenuClicked")
        val project = internal.project ?: return
        if (project.plates.size < 2 || internal.phase != Phase.Edit || internal.importing || internal.arranging || internal.resolved == null) return
        update { it.copy(sliceMenuOpen = !it.sliceMenuOpen, plateMenuOpen = false, viewsOpen = false, layerMenuOpen = false) }
    }

    fun onSliceMenuDismissed() {
        Napier.i(tag = TAG, message = "onSliceMenuDismissed")
        if (internal.sliceMenuOpen) update { it.copy(sliceMenuOpen = false) }
    }

    /** The plates Slice all would slice: not empty, no current result. */
    private fun sliceAllQueue(s: Internal): List<ProjectPlate> =
        s.project?.plates.orEmpty().filter { it.objects.isNotEmpty() && resultOf(s, it) == null }

    /** AC10: "Slice all n plates". The checks that need the user run up front; a plate with a blocking problem is marked Failed later. */
    fun onSliceAllClicked() {
        Napier.i(tag = TAG, message = "onSliceAllClicked (${internal.project?.plates?.size} plates, phase ${internal.phase::class.simpleName})")
        keepLayerAfterSlice = null
        sliceAllIntent = false
        if (internal.sliceMenuOpen) update { it.copy(sliceMenuOpen = false) }
        val project = internal.project ?: return
        if (internal.arranging || internal.phase != Phase.Edit || internal.importing || internal.resolved == null) return
        val queue = sliceAllQueue(internal)
        if (queue.isEmpty()) return
        if (towerBlock(internal) != null) return
        // AC6: the plate on screen with a model outside the bed gets the dialog (Arrange all); other plates fail below.
        if (fitsOf(internal).values.any { it.outside }) {
            update { it.copy(outsideBedDialog = true, session = ArrangeSession()) }
            return
        }
        if (internal.notificationPermissionRequest || internal.notificationExplainer) {
            sliceAllIntent = true
            return
        }
        // Multi-color AC44: a free user slices multi-color plates in one color; the sheet explains and offers the trial.
        if (isFree() && queue.any { p -> usedSlots(internal, p.objects).size > 1 }) {
            sliceAllIntent = true
            update { it.copy(sliceGate = true, sheet = null, session = ArrangeSession(), towerSelected = false) }
            return
        }
        if (preferences.backgroundSlicing && explainerDue()) {
            sliceAllIntent = true
            preferences.notificationExplainerShownAt = now()
            update { it.copy(notificationExplainer = true, sheet = null) }
            return
        }
        startSliceAll()
    }

    private fun outsideBed(s: Internal, plate: ProjectPlate): Boolean =
        PlateGeometry.fits(objects = plate.objects, hullOf = { s.hulls[it.meshFile] }, bed = display(s).bed, exact = exactOverlap(s).check).values.any { it.outside }

    private fun startSliceAll(oneColor: Boolean = false) {
        val project = internal.project ?: return
        val queue = sliceAllQueue(internal)
        if (queue.isEmpty() || internal.phase != Phase.Edit) return
        Napier.i(tag = TAG, message = "Slice all started (${queue.size} of ${project.plates.size} plates, oneColor=$oneColor, background=${preferences.backgroundSlicing})")
        val runMark = timeSource.markNow()
        val ids = queue.map { it.id }
        update {
            it.copy(
                phase = Phase.Slicing(fraction = 0f, stage = Strings.stage("Preparing")),
                sheet = null,
                session = ArrangeSession(),
                cantSlice = null,
                sliceGate = false,
                sliceMenuOpen = false,
                plateMenuOpen = false,
                sliceAll = SliceAllRun(queue = ids, status = ids.associateWith { RunStatus.Waiting }, oneColor = oneColor, startedAt = runMark),
            )
        }
        animateThisSlice = preferences.animatePreview
        backgroundThisSlice = preferences.backgroundSlicing
        cancelledInBackground = false
        if (backgroundThisSlice) {
            backgroundActive = true
            background.start(
                title = Strings.backgroundTitle(project.name.ifBlank { null } ?: Strings.APP_NAME),
                subtitle = Strings.Plates.slicingPlate(index = 1, count = ids.size),
                onCancelled = { scope.launch { if (internal.phase is Phase.Slicing) cancelSlice() } },
            )
        }
        sliceJob = scope.launch {
            var estimator: SliceProgressEstimator? = null
            val ticker = launch {
                while (true) {
                    delay(250)
                    estimator?.let { e -> updateRun { it.copy(fraction = e.fraction()) } }
                    reportBackgroundProgress()
                }
            }
            try {
                for (id in ids) {
                    val plate = internal.project?.plates?.firstOrNull { it.id == id }
                    if (plate == null) {
                        updateRun { it.copy(status = it.status + (id to RunStatus.Failed)) }
                        continue
                    }
                    val sliceMark = timeSource.markNow()
                    val e = newEstimator(plate)
                    estimator = e
                    updateRun { it.copy(status = it.status + (id to RunStatus.Running), fraction = 0f, stage = Strings.stage("Preparing")) }
                    reportBackgroundProgress()
                    try {
                        if (outsideBed(internal, plate)) throw SliceFailure(SliceFailure.Kind.OutsideBed, Strings.SLICE_FAILED_OUTSIDE)
                        val result = slicePlate(
                            plate = plate,
                            oneColor = oneColor,
                            estimator = e,
                            sliceMark = sliceMark,
                            onProgress = { stage ->
                                updateRun { it.copy(fraction = e.fraction(), stage = stage) }
                                reportBackgroundProgress()
                            },
                        )
                        updateRun { it.copy(status = it.status + (id to RunStatus.Done), results = it.results + (id to result), fraction = 1f) }
                    } catch (f: SliceFailure) {
                        Napier.w(tag = TAG, message = "Slice all: a plate failed (${f.kind}): ${f.message}", throwable = f)
                        reviewSliceFailed(f)
                        updateRun { it.copy(status = it.status + (id to RunStatus.Failed)) }
                    }
                }
                finishSliceAll(cancelled = false)
            } catch (e: CancellationException) {
                throw e
            } finally {
                ticker.cancel()
                finishBackground(notification = null)
                if (!cancelledInBackground) withContext(kotlinx.coroutines.NonCancellable + ioDispatcher) { setInterrupted(false) }
            }
        }
    }

    private fun updateRun(block: (SliceAllRun) -> SliceAllRun) = update { s -> s.sliceAll?.let { s.copy(sliceAll = block(it)) } ?: s }

    /**
     * AC12 / AC13: puts the finished results into the plate slots (the shown plate's becomes the preview), marks failed plates, closes the
     * card. Runs at the end of the run and on Cancel (finished plates are kept).
     */
    private fun finishSliceAll(cancelled: Boolean) {
        val run = internal.sliceAll ?: return
        val project = internal.project
        val currentId = project?.plate?.id
        val done = run.queue.count { run.status[it] == RunStatus.Done }
        Napier.i(tag = TAG, message = "Slice all ${if (cancelled) "cancelled" else "finished"}: $done of ${run.queue.size} plates sliced")
        val failed = run.queue.filter { run.status[it] == RunStatus.Failed }.toSet()
        repeat(done) { review?.onSliceSucceeded() }
        val shown = run.results[currentId]
        update {
            it.copy(
                sliceAll = null,
                phase = if (it.phase is Phase.Slicing) (shown ?: Phase.Edit) else it.phase,
                plateResults = it.plateResults + run.results.filterKeys { id -> id != currentId },
                plateFailed = (it.plateFailed - run.results.keys) + failed,
                successHaptic = if (!cancelled && done > 0) it.successHaptic + 1 else it.successHaptic,
            )
        }
        if (cancelled) return
        val summary = Strings.Plates.sliceAllSummary(done = done, total = run.queue.size)
        finishBackground(BackgroundNotification(title = Strings.SLICE_FINISHED, text = summary, failed = done == 0))
        showToast(summary)
    }

    /**
     * Back button / system back / swipe-back. Preview: discard the sliced result, back to the edit state.
     * Otherwise leave the editor: cancels a running slice (AC18) and saves a stale thumbnail first (AC20).
     */
    fun onBackClicked() {
        Napier.i(tag = TAG, message = "onBackClicked")
        if (internal.paint != null) {
            onPaintCancel() // painting AC19: back leaves the workspace, not the editor
            return
        }
        // Chip navigation AC6, AC13, AC14: with a sheet (split view: chip content) open Back closes it first.
        if (internal.sheet != null) {
            Napier.i(tag = TAG, message = "onBackClicked: sheet closed")
            update { it.copy(sheet = null) }
            return
        }
        if (internal.phase is Phase.Preview) {
            revealJob?.cancel()
            discardPreviewFiles()
            update { it.copy(phase = Phase.Edit) }
            checkReviewMoment()
            return
        }
        if (internal.leaving || internal.importing) return
        cancelSlice()
        update { it.copy(leaving = true) }
        scope.launch {
            // The plate is on disk before the editor closes (the project list reads it); the write runs off the main thread.
            flushPlate()
            if (internal.thumbnailStale && plateObjects().isNotEmpty()) {
                // The canvas answers with CanvasEvent.Snapshot; don't wait for it forever.
                snapshotForEdit = plateEdits
                snapshotPlateId = internal.project?.plate?.id
                update { it.copy(snapshotRequest = it.snapshotRequest + 1) }
                delay(SNAPSHOT_TIMEOUT)
            }
            finishLeaving()
        }
    }

    private fun reviewSliceFailed(e: SliceFailure) {
        review?.onSliceFailed()
        if (e.kind == SliceFailure.Kind.Engine) review?.onEngineError()
    }

    /** Store review AC6b: the user went from the preview back to the plate: asks the prompter unless something is open on the plate. */
    private fun checkReviewMoment() {
        val prompter = review ?: return
        val s = internal
        val busy = (s.sheet != null && s.layout != de.crysxd.pocketknife.core.WindowLayout.Expanded) || s.dialog != null || s.toast != null ||
            s.outsideBedDialog || s.importing || s.cantSlice != null || s.sliceGate || s.gcodeError != null || s.share != null || s.filePicker ||
            s.zipPicker != null || s.addSource != null || s.addSheet || s.plateDelete != null || s.platesOverviewOpen || s.plateMenuOpen || s.sliceMenuOpen ||
            s.viewsOpen || s.layerMenuOpen || s.layerSheet != null || s.plateSettings != null || s.modelSettings != null || s.objectsOpen ||
            s.slotPicker != null || s.pendingMatch != null || s.notificationExplainer || s.notificationPermissionRequest || s.leaving ||
            s.paint != null || s.requestReview || s.phase is Phase.Slicing
        if (prompter.tryFire(moment = de.crysxd.pocketknife.feature.review.ReviewMoment.EditorPlate, busy = busy)) update { it.copy(requestReview = true) }
    }

    /** Store review AC7: the UI called the store's review API (or could not): the flag clears. */
    fun onReviewRequestHandled() {
        Napier.i(tag = TAG, message = "onReviewRequestHandled")
        update { it.copy(requestReview = false) }
    }

    private fun finishLeaving() {
        if (internal.leaving) {
            val settings = internal.settingsAfterLeave
            update { it.copy(leaving = false, settingsAfterLeave = false) }
            if (settings) onOpenSettings() else onClose()
        }
    }

    // ---- Arrange objects ---------------------------------------

    private fun editing(): Boolean = internal.phase == Phase.Edit && !internal.importing && internal.paint == null

    /** Lay on face or the paint workspace is open: full screen, one object, no plate editing. */
    private val Internal.inWorkspace: Boolean get() = session.layOnFace || paint != null

    private fun nowMs(): Long = clockStart.elapsedNow().inWholeMilliseconds

    private fun selectedObject(): ProjectObject? = plateObjects().firstOrNull { it.id == internal.session.selectedId }

    private fun newObjectId(): String = kotlin.random.Random.nextLong(0, Long.MAX_VALUE).toString(36) + kotlin.random.Random.nextInt(0, 1296).toString(36)

    /** Records the plate as it was before a change (AC26); [mergeKey] merges a nudge run into one step. */
    private fun pushUndo(before: List<ProjectObject>, affectedId: String?, mergeKey: String?, clipboard: List<ProjectObject>? = null) {
        undoStack.push(before = before, affectedId = affectedId, mergeKey = mergeKey, nowMs = nowMs(), plateId = internal.project?.plate?.id, clipboard = clipboard)
        update { it.copy(undoAvailable = true) }
    }

    /** Puts [objects] on the plate: stale result / thumbnail (AC4, AC20), debounced autosave (500 ms). */
    private fun setPlate(objects: List<ProjectObject>, block: (Internal) -> Internal = { it }) {
        if (internal.phase is Phase.Preview) {
            revealJob?.cancel()
            discardPreviewFiles()
        }
        update { block(it.copy(project = it.project?.withObjects(objects), thumbnailStale = true, phase = if (it.phase is Phase.Preview) Phase.Edit else it.phase, plateFailed = it.plateFailed - it.project?.plate?.id.orEmpty())) }
        plateChanged()
        scheduleThumbnail()
    }

    /** Plate changes so far; a snapshot clears [Internal.thumbnailStale] only when no change came after its request. */
    private var plateEdits = 0
    private var snapshotForEdit = -1
    private var snapshotPlateId: String? = null
    private var thumbnailJob: Job? = null

    /**
     * AC20: the thumbnail is taken while the editor is on screen, [THUMBNAIL_DEBOUNCE] after the last plate change (the list often showed an old one: on swipe-back the page is already off screen and the canvas could not answer in time). Leaving
     * then only snapshots when something is still stale. The canvas renders it with its own camera; the user's view does not change.
     */
    private fun scheduleThumbnail() {
        plateEdits++
        thumbnailJob?.cancel()
        thumbnailJob = scope.launch {
            delay(THUMBNAIL_DEBOUNCE)
            requestSnapshot()
        }
    }

    private fun requestSnapshot() {
        if (!internal.thumbnailStale || internal.phase != Phase.Edit || internal.leaving || internal.importing || plateObjects().isEmpty()) return
        snapshotForEdit = plateEdits
        snapshotPlateId = internal.project?.plate?.id
        update { it.copy(snapshotRequest = it.snapshotRequest + 1) }
    }

    private fun plateChanged() {
        plateDirty = true
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(SAVE_DEBOUNCE)
            projectLock.withLock { writeIfDirty() }
        }
    }

    /** Must hold [projectLock]. Saves the latest plate (read now, not when the save was scheduled); the write is not cancelled half way. */
    private suspend fun writeIfDirty() {
        if (!plateDirty) return
        val project = internal.project ?: return
        plateDirty = false
        withContext(NonCancellable + ioDispatcher) {
            runCatching { repository.save(project) }
                .onSuccess { Napier.d(tag = TAG, message = "Plate saved (project ${project.id}, ${project.objects.size} objects)") }
                .onFailure { Napier.w(tag = TAG, message = "Saving plate of project ${project.id} failed", throwable = it) }
        }
    }

    /** Writes pending plate edits now (leaving, background, duplicate / export); waits for a save that is already running. */
    private suspend fun flushPlate() {
        saveJob?.cancel()
        projectLock.withLock { writeIfDirty() }
    }

    /** File names (without extension) of the meshes the plate, an undo step or a pending undo toast still refers to. Main thread. */
    private fun meshesInUse(): Set<String> {
        val project = internal.project ?: return emptySet()
        val toastObjects = when (val toast = internal.toastUndo) {
            is ToastUndo.Delete -> toast.objs
            is ToastUndo.PlateDeleted -> toast.plate.objects
            else -> emptyList()
        }
        return ((project.referencedObjects + toastObjects + listOfNotNull(internal.copied)).flatMap { o -> listOf(o.meshFile) + o.parts.map { it.meshFile } } + undoStack.referencedMeshes())
            .map { it.substringAfterLast('/').removeSuffix(".stl") }
            .toSet() + paintFilesInUse(toastObjects)
    }

    /** Names of the paint files (`objects/<name>.pkp`) the plate, an undo step or a pending undo toast still points at (painting AC21). */
    private fun paintFilesInUse(toastObjects: List<ProjectObject>): Set<String> {
        val project = internal.project ?: return emptySet()
        return ((project.referencedObjects + toastObjects + listOfNotNull(internal.copied) + removedSlot?.project?.referencedObjects.orEmpty()).flatMap { it.paintFiles } + undoStack.referencedPaintFiles())
            .map { it.substringAfterLast('/') }
            .toSet()
    }

    /** Deletes mesh files (and hulls) of [projectId] that are not in [keep]. Blocking. */
    private fun deleteUnusedMeshes(projectId: String, keep: Set<String>) {
        for (file in Files.list(repository.meshesDir(projectId))) {
            val name = file.substringAfterLast('/')
            // Mesh and hull files are kept by base name, paint files (`.pkp`, painting AC21) by full name (their base name holds dots).
            val unused = when {
                name.endsWith(".stl") || name.endsWith(".hull") -> name.substringBeforeLast('.') !in keep
                name.endsWith(".pkp") -> name !in keep
                else -> false
            }
            if (unused) Files.delete(file)
        }
    }

    /** The set to keep is worked out on the main thread under [projectLock], so it sees an import that just finished and waits for one that is running. */
    private fun collectMeshes() {
        scope.launch {
            projectLock.withLock {
                val project = internal.project ?: return@withLock
                if (internal.importing) return@withLock
                val keep = meshesInUse()
                withContext(ioDispatcher) { runCatching { deleteUnusedMeshes(project.id, keep) } }
            }
        }
    }

    private fun showUndoToast(message: String, undo: ToastUndo) =
        update { it.copy(toast = ToastState(message = message, actionLabel = Strings.Arrange.UNDO, id = ++toastCounter, durationMs = UNDO_TOAST_MS), toastUndo = undo) }

    /** Applies [change] to the selected object (a no-op change is dropped); one undo step unless [mergeKey] merges it into a run. */
    private fun editSelected(mergeKey: String? = null, change: (MeshHull, Transform) -> Transform?) {
        if (!editing()) return
        val obj = selectedObject() ?: return
        val hull = internal.hulls[obj.meshFile] ?: return
        val next = change(hull, obj.transform) ?: return
        if (PlateOps.same(next, obj.transform)) return
        val before = plateObjects()
        pushUndo(before = before, affectedId = obj.id, mergeKey = mergeKey?.let { "$it:${obj.id}" })
        setPlate(before.map { if (it.id == obj.id) it.copy(transform = next) else it })
    }

    private fun updateSession(change: (ArrangeSession) -> ArrangeSession) {
        if (internal.session.selectedId == null) return
        update { it.copy(session = change(it.session)) }
    }

    /** AC7: a tap on a model (edit state) selects it and opens the Arrange sheet; another model switches the selection, the open panel stays. */
    fun onObjectTapped(id: String) {
        Napier.i(tag = TAG, message = "onObjectTapped(id=$id)")
        if (!editing() || internal.inWorkspace || plateObjects().none { it.id == id }) return
        update {
            it.copy(
                session = it.session.copy(selectedId = id), selectionQuiet = false, selectedPart = null, sheet = null, viewsOpen = false,
                objectsSelecting = false, objectsChecked = emptySet(),
            )
        }
    }

    /** AC8: a tap on empty canvas closes the Arrange sheet (and any open sheet / menu). */
    fun onEmptyCanvasTapped() {
        Napier.i(tag = TAG, message = "onEmptyCanvasTapped")
        if (internal.inWorkspace) return
        if (internal.session.selectedId != null || internal.sheet != null || internal.viewsOpen || internal.towerSelected || internal.objectsSelecting) {
            update {
                it.copy(session = ArrangeSession(), selectionQuiet = false, sheet = null, viewsOpen = false, towerSelected = false, objectsSelecting = false, objectsChecked = emptySet())
            }
        }
    }

    /** AC13: a drag of the selected model ended; [x] / [y] = its new footprint centre in bed coordinates (mm). Not clamped. */
    fun onObjectDragged(id: String, x: Double, y: Double) {
        if (id != internal.session.selectedId) return
        editSelected { hull, t -> PlateOps.moveTo(hull, t, x, y) }
        // The camera follows a move; after a drag only when the model ended up hidden or far off centre.
        if (internal.selectionQuiet) return
        update { it.copy(focusObjectId = id, focusIfNeeded = true, focusReframe = false, focusRequestId = it.focusRequestId + 1) }
    }

    /**
     * The UI reports how much of the viewport (fraction from the bottom, 0..1) the Arrange sheet covers, e.g. after a panel change.
     * Debounced (the sheet animates its height); a settled change moves the camera focus so the selected model stays centred above the sheet.
     */
    fun onArrangeSheetCoverage(fraction: Double) {
        val value = fraction.coerceIn(MIN_ARRANGE_COVERED, MAX_ARRANGE_COVERED)
        coverageJob?.cancel()
        coverageJob = scope.launch {
            delay(COVERAGE_DEBOUNCE)
            update { it.withCoverage(value) }
        }
    }

    /**
     * A settled coverage (only growing while the sheet is open): it releases a waiting focus (the single move of this selection) or, when the sheet was already open and its
     * height really changed, asks the canvas to re-check the framing (it moves only if the object is hidden or off centre).
     */
    private fun Internal.withCoverage(measured: Double): Internal {
        // While the sheet stays open the free area only shrinks (the plate moved around a lot when the sheet
        // switched between the tools grid and a taller panel): a taller panel pushes the view up once, going back to a shorter one
        // keeps it there. A fresh open measures again.
        val value = if (coverageMeasuredOpen && focusPending == null) maxOf(measured, arrangeCovered) else measured
        val changed = kotlin.math.abs(value - arrangeCovered) >= COVERAGE_EPS
        val stored = copy(arrangeCovered = if (changed || focusPending != null) value else arrangeCovered, coverageMeasured = true, coverageMeasuredOpen = true)
        if (!stored.focusEligible()) return stored
        val pending = stored.focusPending
        return when {
            pending != null -> {
                focusFallbackJob?.cancel()
                stored.focusing(pending)
            }
            !stored.coverageForOpen -> stored.copy(coverageForOpen = true)
            changed -> stored.copy(focusObjectId = stored.session.selectedId, focusIfNeeded = true, focusReframe = false, focusRequestId = stored.focusRequestId + 1)
            else -> stored
        }
    }

    private fun Internal.focusing(id: String) =
        copy(focusObjectId = id, focusIfNeeded = false, focusReframe = false, focusPending = null, coverageForOpen = true, focusRequestId = focusRequestId + 1)

    /** "…" sheet, Tools section. */
    fun onMoreToolPicked(tool: MoreTool) {
        Napier.i(tag = TAG, message = "onMoreToolPicked(tool=$tool)")
        when (tool) {
            MoreTool.ArrangeAll -> onArrangeAll()
            MoreTool.SelectAll -> onSelectAllClicked()
            MoreTool.DeleteAll -> onDeleteAllClicked()
        }
    }

    /** AC8: Done. */
    fun onArrangeDone() {
        Napier.i(tag = TAG, message = "onArrangeDone")
        if (internal.session.selectedId != null) update { it.copy(session = ArrangeSession(), selectionQuiet = false) }
    }

    /** Android back while the sheet or lay on face is open: lay on face -> Arrange sheet, a panel -> tools menu, tools menu -> closed (AC8). */
    fun onArrangeBack() {
        Napier.i(tag = TAG, message = "onArrangeBack")
        val session = internal.session
        when {
            session.selectedId == null -> Unit
            internal.paint != null -> onPaintCancel()
            session.layOnFace -> onLayOnFaceCancel()
            session.panel != ArrangePanel.Tools -> onBackToTools()
            else -> onArrangeDone()
        }
    }

    /** AC22: trash. No confirm; a 5 s toast offers Undo. */
    fun onDeleteSelected() {
        Napier.i(tag = TAG, message = "onDeleteSelected")
        if (!editing()) return
        val obj = selectedObject() ?: return
        val before = plateObjects()
        val members = CloneGroups.members(before, obj)
        val message = if (members.size > 1) Strings.Arrange.deletedClone(members.indexOfFirst { it.id == obj.id } + 1) else Strings.Arrange.deleted(obj.name)
        pushUndo(before = before, affectedId = obj.id, mergeKey = null)
        setPlate(before.filter { it.id != obj.id }) { it.copy(session = ArrangeSession(), removeAnimation = removed(it, listOf(obj.id))) }
        showUndoToast(message, ToastUndo.Delete(objs = listOf(obj), indices = listOf(before.indexOfFirst { it.id == obj.id }), entry = undoStack.peek(), plateId = internal.project?.plate?.id))
    }

    /** The next remove animation (canvas: [ids] lift off and shrink away). */
    private fun removed(s: Internal, ids: List<String>) = SpawnAnimation(objectIds = ids, id = (s.removeAnimation?.id ?: 0) + 1)

    /** The toast's Undo (delete, arrange all). */
    fun onToastActionClicked() {
        Napier.i(tag = TAG, message = "onToastActionClicked")
        val undo = internal.toastUndo
        update { it.copy(toast = null, toastUndo = null) }
        when (undo) {
            // Painting AC17 / AC19: these work inside the workspace too.
            is ToastUndo.PaintCleared -> {
                if (internal.paint?.summary?.lastCleared == undo.mode) onPaintUndo()
                return
            }
            is ToastUndo.PaintDiscarded -> {
                scope.launch { commitPaint(undo.snapshot) }
                return
            }
            is ToastUndo.SlotAdded -> {
                scope.launch { undoAddedSlot(undo.index) }
                return
            }
            else -> Unit
        }
        if (undo is ToastUndo.Items) {
            if (internal.phase is Phase.Preview) commitLayerItems(undo.before)
            return
        }
        if (!editing()) return
        when (undo) {
            is ToastUndo.PlateDeleted -> restoreDeletedPlate(undo)
            is ToastUndo.Delete -> {
                if (undo.plateId != null && undo.plateId != internal.project?.plate?.id) return
                val objects = plateObjects()
                if (objects.any { o -> undo.objs.any { it.id == o.id } }) return
                if (undoStack.peek() === undo.entry) {
                    undoStack.pop()
                    update { it.copy(undoAvailable = !undoStack.isEmpty) }
                } else {
                    // Later steps (a nudge of another model) were taken without these models: they join their snapshots, so the Undo tool keeps them.
                    undo.objs.forEachIndexed { i, obj -> undoStack.reinsert(deleteEntry = undo.entry, obj = obj, index = undo.indices[i], plateId = undo.plateId) }
                }
                val restored = objects.toMutableList()
                undo.objs.forEachIndexed { i, obj -> restored.add(undo.indices[i].coerceIn(0, restored.size), obj) }
                val selected = undo.objs.singleOrNull()?.id
                setPlate(restored) { it.copy(session = if (selected != null) ArrangeSession(selectedId = selected) else ArrangeSession()) }
            }
            is ToastUndo.Arranged -> if (undoStack.peek() === undo.entry) onUndo()
            is ToastUndo.Items, is ToastUndo.PaintCleared, is ToastUndo.PaintDiscarded, is ToastUndo.SlotAdded, null -> Unit
        }
    }

    /** AC22: the delete toast's Undo. */
    fun onUndoDelete() {
        Napier.i(tag = TAG, message = "onUndoDelete")
        if (internal.toastUndo is ToastUndo.Delete) onToastActionClicked()
    }

    /** AC26: reverts the last plate change; the model it affected is selected. */
    fun onUndo() {
        Napier.i(tag = TAG, message = "onUndo")
        if (!editing()) return
        val entry = undoStack.pop() ?: return
        val project = internal.project ?: return
        val snapshot = entry.plates
        if (snapshot != null) {
            // Plate added / deleted: all plates come back as they were (multi-plate AC26).
            val index = snapshot.indexOfFirst { it.id == entry.currentPlateId }.coerceAtLeast(0)
            // A plate whose settings come back differently has a result that no longer matches (AC36).
            snapshot.filter { p -> project.plates.firstOrNull { it.id == p.id }?.settings?.let { it != p.settings } == true }.forEach { discardResultOf(it.id) }
            showPlate(project.copy(plates = snapshot, currentPlate = index)) { it.copy(undoAvailable = !undoStack.isEmpty, thumbnailStale = true) }
            plateChanged()
            scheduleThumbnail()
            return
        }
        // An edit of another plate: switch there first, the result of that plate goes away with the edit.
        val target = project.plates.indexOfFirst { it.id == entry.plateId }
        if (target >= 0 && target != project.currentIndex) showPlate(project.copy(currentPlate = target))
        val restored = entry.before
        setPlate(restored) {
            it.copy(
                project = if (entry.clipboard != null) it.project?.copy(clipboard = entry.clipboard) else it.project,
                undoAvailable = !undoStack.isEmpty,
                session = if (restored.any { o -> o.id == entry.affectedId }) it.session.copy(selectedId = entry.affectedId, layOnFace = false, faceNormal = null) else ArrangeSession(),
            )
        }
    }

    /**
     * AC24: the Settings row opens Model settings, the settings editor on the selected model. It starts at the plate's effective print
     * config (profile + project changes, what the slice uses) plus the model's overrides; Done stores the overrides as one undo step (AC26).
     */
    fun onModelSettingsOpened() {
        Napier.i(tag = TAG, message = "onModelSettingsOpened")
        if (!editing() || internal.modelSettings != null) return
        val obj = selectedObject() ?: return
        openModelSettings(listOf(obj))
    }

    /** Model settings on [targets] (one selected model, or the whole objects ticked in select mode, AC13b). */
    private fun openModelSettings(targets: List<ProjectObject>) {
        if (targets.isEmpty() || internal.modelSettings != null) return
        val resolved = internal.resolved ?: return
        val printer = resolved.printer
        val facts = listOf("gcode_flavor", "machine_max_junction_deviation").mapNotNull { key -> printer[key]?.firstValue()?.let { key to it } }.toMap()
        val session = ModelSettingsSession(
            label = targets.singleOrNull()?.name.orEmpty(),
            plate = resolved.print,
            targets = targets.map { ModelSettingsTarget(id = it.id, overrides = ObjectOverrides.pruned(it.overrides)) },
            facts = ProfileFacts(
                source = ProfileSource.Custom,
                nozzleDiameter = printer["nozzle_diameter"]?.firstValue()?.toDoubleOrNull(),
                activePlate = null,
                extra = facts,
            ),
            apply = { overrides -> applyOverrides(overrides) },
        )
        val editor = SettingsEditor(scope = scope, schema = session.schema, session = session)
        update { it.copy(modelSettings = editor) }
        scope.launch {
            editor.state.first { it.closed }
            update { it.copy(modelSettings = null) }
        }
    }

    /**
     * Done of Model settings: [overrides] (by object id) become the objects' overrides; one undo step for all, the result goes stale
     * (AC4, AC26). False = an object is gone.
     */
    private fun applyOverrides(overrides: Map<String, Map<String, String>>): Boolean {
        val objects = plateObjects()
        if (overrides.keys.any { id -> objects.none { it.id == id } }) return false
        val changed = overrides.filter { (id, next) -> objects.first { it.id == id }.overrides != next }
        if (changed.isEmpty()) return true
        Napier.i(tag = TAG, message = "Model settings applied to ${changed.size} objects (${changed.values.flatMap { it.keys }.toSet().joinToString()})")
        pushUndo(before = objects, affectedId = changed.keys.first(), mergeKey = null)
        // instances.md AC14: settings are shared by every clone of the group.
        var next = objects
        for ((id, value) in changed) {
            val updated = next.first { it.id == id }.copy(overrides = value)
            next = CloneGroups.syncShared(next.map { if (it.id == id) updated else it }, updated)
        }
        setPlate(next)
        return true
    }

    fun onToolPicked(tool: ArrangeTool) {
        Napier.i(tag = TAG, message = "onToolPicked(tool=$tool)")
        when (tool) {
            ArrangeTool.Move -> updateSession { it.copy(panel = ArrangePanel.Move) }
            ArrangeTool.Rotate -> updateSession { it.copy(panel = ArrangePanel.Rotate) }
            // instances.md AC7: Copy (with Fill bed inside) is Pro; Free sees the paywall first, Done runs the tool. Project and printer Duplicate stay free.
            ArrangeTool.Copy -> copyGated { updateSession { it.copy(panel = ArrangePanel.Copy, copies = 1) } }
            ArrangeTool.Scale -> updateSession { it.copy(panel = ArrangePanel.Scale) }
            ArrangeTool.LayOnFace -> onLayOnFaceOpened()
            ArrangeTool.Paint -> onPaintOpened()
            ArrangeTool.Cut -> onCutSelected()
            ArrangeTool.Delete -> onDeleteSelected()
        }
    }

    fun onBackToTools() {
        Napier.i(tag = TAG, message = "onBackToTools")
        updateSession { it.copy(panel = ArrangePanel.Tools) }
    }

    // Numeric field dialog (a tap on a position / angle / % / size value)

    fun onFieldEditStarted(field: ArrangeField) {
        Napier.i(tag = TAG, message = "onFieldEditStarted(field=$field)")
        val selected = selectedObject() ?: return
        val text = ArrangeRenderer.rawValue(field = field, session = internal.session, selected = selected, hull = internal.hulls[selected.meshFile])
        updateSession { it.copy(editField = field, editText = text) }
    }

    fun onFieldTextChanged(text: String) {
        if (internal.session.editField != null) updateSession { it.copy(editText = text.take(12)) }
    }

    /** Commits the typed number through the same intent a keyboard commit of that field uses. Unparsable text is ignored. */
    fun onFieldConfirmed() {
        Napier.i(tag = TAG, message = "onFieldConfirmed")
        val field = internal.session.editField ?: return
        val text = internal.session.editText
        updateSession { it.copy(editField = null, editText = "") }
        when (field) {
            ArrangeField.PositionX -> onPositionTyped(PlateAxis.X, text)
            ArrangeField.PositionY -> onPositionTyped(PlateAxis.Y, text)
            ArrangeField.Angle -> onAngleTyped(text)
            ArrangeField.Scale -> onScaleTyped(null, text)
            ArrangeField.ScaleX -> onScaleTyped(PlateAxis.X, text)
            ArrangeField.ScaleY -> onScaleTyped(PlateAxis.Y, text)
            ArrangeField.ScaleZ -> onScaleTyped(PlateAxis.Z, text)
            ArrangeField.SizeX -> onSizeTyped(PlateAxis.X, text)
            ArrangeField.SizeY -> onSizeTyped(PlateAxis.Y, text)
            ArrangeField.SizeZ -> onSizeTyped(PlateAxis.Z, text)
        }
    }

    fun onFieldDismissed() {
        Napier.i(tag = TAG, message = "onFieldDismissed")
        updateSession { it.copy(editField = null, editText = "") }
    }

    // Move (AC14)

    /** Nudge pad: one [ArrangeSession.moveStepMm]; a run with pauses under 1 s is one undo step. */
    fun onNudge(direction: NudgeDirection) {
        Napier.i(tag = TAG, message = "onNudge(direction=$direction)")
        val step = internal.session.moveStepMm
        val dx = when (direction) {
            NudgeDirection.Left -> -step
            NudgeDirection.Right -> step
            else -> 0.0
        }
        val dy = when (direction) {
            NudgeDirection.Down -> -step
            NudgeDirection.Up -> step
            else -> 0.0
        }
        editSelectedAnimated(durationMs = TransformAnimation.MOVE_MS, mergeKey = "nudge", follow = CameraFollow.IfNeeded) { hull, t -> PlateOps.nudge(hull, t, dx = dx, dy = dy) }
    }

    fun onCenter() {
        Napier.i(tag = TAG, message = "onCenter")
        centre(follow = CameraFollow.IfNeeded)
    }

    private fun centre(follow: CameraFollow) {
        val bed = display(internal).bed
        editSelectedAnimated(durationMs = TransformAnimation.MOVE_MS, follow = follow) { hull, t -> PlateOps.centreOnBed(hull, t, bed) }
    }

    /** Step chip 10 -> 1 -> 5 mm. */
    fun onStepCycle() {
        Napier.i(tag = TAG, message = "onStepCycle")
        updateSession { it.copy(moveStep = it.moveStep + 1) }
    }

    /** X / Y field commit ([axis] X or Y; the footprint centre in bed coordinates, mm). Unparsable text is ignored. */
    fun onPositionTyped(axis: PlateAxis, text: String) {
        val value = parseNumber(text) ?: return
        editSelectedAnimated(durationMs = TransformAnimation.MOVE_MS, follow = CameraFollow.IfNeeded) { hull, t ->
            val (x, y) = PlateOps.centre(hull, t)
            when (axis) {
                PlateAxis.X -> PlateOps.moveTo(hull, t, x = value, y = y)
                PlateAxis.Y -> PlateOps.moveTo(hull, t, x = x, y = value)
                PlateAxis.Z -> null
            }
        }
    }

    // Rotate (AC15, AC16)

    fun onAxisPicked(axis: PlateAxis) {
        Napier.i(tag = TAG, message = "onAxisPicked(axis=$axis)")
        updateSession { it.copy(axis = axis) }
    }

    /** [sign] +1 = counterclockwise (the left arrow), -1 = clockwise; about the active world axis by the step. */
    fun onRotate(sign: Int) {
        Napier.i(tag = TAG, message = "onRotate(sign=$sign)")
        val session = internal.session
        editSelectedAnimated(durationMs = TransformAnimation.ROTATE_MS, mergeKey = "rotate:${session.axis}") { hull, t ->
            PlateOps.rotateBy(hull, t, session.axis, if (sign >= 0) session.rotateStepDegrees else -session.rotateStepDegrees)
        }
    }

    fun onAngleTyped(text: String) {
        val value = parseNumber(text) ?: return
        val axis = internal.session.axis
        editSelectedAnimated(durationMs = TransformAnimation.ROTATE_MS) { hull, t -> PlateOps.setAngle(hull, t, axis, value) }
    }

    /** Step chip 15 -> 45 -> 90 -> 5 degrees. */
    fun onRotateStepCycle() {
        Napier.i(tag = TAG, message = "onRotateStepCycle")
        updateSession { it.copy(rotateStep = it.rotateStep + 1) }
    }

    fun onResetRotation() {
        Napier.i(tag = TAG, message = "onResetRotation")
        editSelectedAnimated(durationMs = TransformAnimation.ROTATE_MS) { hull, t -> PlateOps.resetRotation(hull, t) }
    }

    // Scale (AC17 to AC19)

    /** What the camera does after an animated edit. */
    private enum class CameraFollow {
        None,
        /** Scale: recentre, zoom out if it no longer fits, in a bit if small. */
        Reframe,
        /** Move: follow at the same distance, only when the model is hidden or far off centre. */
        IfNeeded,
    }

    /** [editSelected] with the canvas animating the selected object from its old to its new transform (animate scale). */
    private fun editSelectedAnimated(durationMs: Int, mergeKey: String? = null, follow: CameraFollow = CameraFollow.None, change: (MeshHull, Transform) -> Transform?) {
        val before = selectedObject()
        editSelected(mergeKey = mergeKey, change = change)
        val after = selectedObject() ?: return
        if (before == null || before.id != after.id || PlateOps.same(before.transform, after.transform)) return
        val animation = TransformAnimation(objectId = after.id, from = before.transform, to = after.transform, id = ++animationCounter, durationMs = durationMs)
        update { it.copy(layAnimation = animation) }
        // Scale: the camera reframes (zoom as needed) once the run settled. Move (nudge, centre, typed X / Y): the camera only follows when
        // the model is hidden or far off centre, at the same distance (reframing zoomed in a bit more on every arrow tap).
        when (follow) {
            CameraFollow.Reframe -> scheduleReframe(after.id, delayMs = REFRAME_DELAY_MS, reframe = true)
            CameraFollow.IfNeeded -> scheduleReframe(after.id, delayMs = REFRAME_AFTER_MOVE_MS, reframe = false)
            CameraFollow.None -> Unit
        }
    }

    /** After scaling, the camera recentres the object and zooms only as far as needed (once the scale animation settled). */
    private fun scheduleReframe(id: String, delayMs: Long, reframe: Boolean) {
        reframeJob?.cancel()
        reframeJob = scope.launch {
            delay(delayMs)
            val s = internal
            if (s.session.selectedId != id || s.selectionQuiet || s.inWorkspace) return@launch
            update { it.copy(focusObjectId = id, focusIfNeeded = !reframe, focusReframe = reframe, focusRequestId = it.focusRequestId + 1) }
        }
    }

    /** - / + by the step chip (percent points); unlocked: every axis steps. [sign] +1 / -1. */
    fun onScaleStep(sign: Int) {
        Napier.i(tag = TAG, message = "onScaleStep(sign=$sign)")
        val session = internal.session
        val delta = (if (sign >= 0) 1 else -1) * session.scaleStepPercent / 100.0
        editSelectedAnimated(durationMs = TransformAnimation.SCALE_MS, mergeKey = "scale", follow = CameraFollow.Reframe) { hull, t ->
            if (session.keepProportions) {
                uniformScale(hull, t, t.scale[0] + delta)
            } else {
                var next = t
                for (axis in PlateAxis.entries) next = PlateOps.scaleAxis(hull, next, axis, next.scale[axis.index] + delta)
                next
            }
        }
    }

    /** Percent field: [axis] null = the uniform field; while "Keep proportions" is on every field is uniform. */
    fun onScaleTyped(axis: PlateAxis?, text: String) {
        val percent = parseNumber(text) ?: return
        val locked = internal.session.keepProportions
        editSelectedAnimated(durationMs = TransformAnimation.SCALE_MS, follow = CameraFollow.Reframe) { hull, t -> if (axis == null || locked) uniformScale(hull, t, percent / 100.0) else PlateOps.scaleAxis(hull, t, axis, percent / 100.0) }
    }

    /** AC18: the uniform value is the X scale; every axis gets the same factor, so per-axis ratios from the unlocked mode stay. */
    private fun uniformScale(hull: MeshHull, t: Transform, x: Double): Transform {
        val factor = x.coerceIn(PlateOps.MIN_SCALE, PlateOps.MAX_SCALE) / t.scale[0]
        return PlateOps.scaleBy(hull, t, factor)
    }

    /** Size field in mm of the model as it sits on the bed; scales uniformly while locked, else only [axis] (object axis of the same letter). */
    fun onSizeTyped(axis: PlateAxis, text: String) {
        val size = parseNumber(text)?.takeIf { it > 0 } ?: return
        val locked = internal.session.keepProportions
        editSelectedAnimated(durationMs = TransformAnimation.SCALE_MS, follow = CameraFollow.Reframe) { hull, t ->
            val (sx, sy, sz) = PlateOps.size(hull, t)
            val current = when (axis) {
                PlateAxis.X -> sx
                PlateAxis.Y -> sy
                PlateAxis.Z -> sz
            }
            if (current < 1e-9) return@editSelectedAnimated null
            val factor = size / current
            if (locked) PlateOps.scaleBy(hull, t, factor) else PlateOps.scaleAxis(hull, t, axis, t.scale[axis.index] * factor)
        }
    }

    fun onLockToggled() {
        Napier.i(tag = TAG, message = "onLockToggled")
        updateSession { it.copy(keepProportions = !it.keepProportions) }
    }

    /** Step chip 5 -> 10 -> 25 percent. */
    fun onScaleStepCycle() {
        Napier.i(tag = TAG, message = "onScaleStepCycle")
        updateSession { it.copy(scaleStep = it.scaleStep + 1) }
    }

    fun onScaleToFit() {
        Napier.i(tag = TAG, message = "onScaleToFit")
        val bed = display(internal).bed
        editSelectedAnimated(durationMs = TransformAnimation.SCALE_MS, follow = CameraFollow.Reframe) { hull, t -> PlateOps.scaleToFit(hull, t, bed) }
    }

    fun onResetScale() {
        Napier.i(tag = TAG, message = "onResetScale")
        editSelectedAnimated(durationMs = TransformAnimation.SCALE_MS, follow = CameraFollow.Reframe) { hull, t -> PlateOps.resetScale(hull, t) }
    }

    // Copy (Link copies on = clones), Fill bed (instances.md AC2 to AC4)

    fun onCopiesStep(sign: Int) {
        Napier.i(tag = TAG, message = "onCopiesStep(sign=$sign)")
        updateSession { it.copy(copies = (it.copies + if (sign >= 0) 1 else -1).coerceIn(1, ArrangeSession.MAX_COPIES)) }
    }

    /** AC2: the "Link copies" switch of the Copy panel. */
    fun onLinkCopiesChanged(linked: Boolean) {
        Napier.i(tag = TAG, message = "onLinkCopiesChanged(linked=$linked)")
        update { it.copy(linkCopies = linked) }
    }

    /** AC4: the "Arrange all afterwards" switch of the Copy panel. */
    fun onArrangeAfterCopyChanged(on: Boolean) {
        Napier.i(tag = TAG, message = "onArrangeAfterCopyChanged(on=$on)")
        update { it.copy(arrangeAfterCopy = on) }
    }

    /** AC2 / AC4: Add of the Copy panel: clones while "Link copies" is on, independent copies while it is off. */
    fun onAddCopies() {
        Napier.i(tag = TAG, message = "onAddCopies")
        multiplySelected(fill = false)
    }

    /** AC3: "Fill bed" of the Copy panel: as many clones (or copies, Link copies off) as fit. */
    fun onFillBed() {
        Napier.i(tag = TAG, message = "onFillBed")
        multiplySelected(fill = true)
    }

    private fun multiplySelected(fill: Boolean) {
        val source = selectedObject() ?: return
        multiply(source = source, fill = fill, count = internal.session.copies, linked = internal.linkCopies, arrangeAfter = internal.arrangeAfterCopy)
    }

    /**
     * Adds clones ([linked]) or independent copies of [source] in free space: [fill] = as many as fit, else [count]. [source] does not have
     * to be on the plate (Paste of a copied object). Every other model stays put. One run at a time; the result is dropped when the plate
     * changed meanwhile.
     */
    private fun multiply(source: ProjectObject, fill: Boolean, count: Int, linked: Boolean, arrangeAfter: Boolean) {
        if (!editing() || internal.arranging) return
        val hull = internal.hulls[source.meshFile] ?: return
        val bed = display(internal).bed
        if (FillPlanner.tooBig(hull = hull, transform = source.transform, bed = bed, name = source.name, printer = "") != null) return
        // The prime tower is fixed: copies and Fill bed keep clear of it (multi-color AC16, as Arrange all does).
        val tower = towerObstacle(internal)
        val compacted = towerKeepOut(internal)
        val meshHulls = internal.hulls
        val hulls = { o: ProjectObject -> meshHulls[o.meshFile] }
        update { it.copy(arranging = true, filling = fill) }
        scope.launch {
            try {
                val before = plateObjects()
                val group = if (linked) source.cloneGroup ?: newObjectId() else null
                val tagged = if (group != null) before.map { if (it.id == source.id) it.copy(cloneGroup = group) else it } else before
                // "Arrange all afterwards" (AC4): the models already there are arranged first (Arrange all), then the new ones go into the
                // space that frees up. Arranging afterwards instead would repack the new ones with the engine's single pass, which fits
                // fewer than placement does. Kept only when nothing that fitted before ends up beside the bed.
                val grouped = if (arrangeAfter) preArranged(objects = tagged, hullOf = hulls, bed = bed, blocked = tower, compacted = compacted) else tagged
                if (!editing() || plateObjects() != before) return@launch
                val target = if (fill) FillPlanner.MAX_FILL else count
                val firstBatch = if (fill) FillPlanner.fillCandidates(hull = hull, transform = source.transform, bed = bed) else target
                val placedRaw = place(
                    fixed = grouped,
                    make = { n -> (1..n).map { source.copy(id = newObjectId(), cloneGroup = group) } },
                    target = target,
                    firstBatch = firstBatch,
                    bed = bed,
                    hullOf = hulls,
                    blocked = tower,
                    compacted = compacted,
                )
                if (!editing() || plateObjects() != before) return@launch
                if (placedRaw == null) {
                    Napier.w(tag = TAG, message = "Arranging new models (fill=$fill) failed")
                    update { it.copy(dialog = dialog(Strings.Arrange.FAILED_TITLE, Strings.Arrange.FAILED_MESSAGE)) }
                    return@launch
                }
                // Add (AC4): the count follows the stepper 1:1; what does not fit goes beside the bed (red, like Arrange all leaves it).
                val rest = if (fill) emptyList() else List(target - placedRaw.size) { source.copy(id = newObjectId(), cloneGroup = group) }
                val parked = if (rest.isEmpty()) {
                    emptyList()
                } else {
                    withContext(fitsRunner) {
                        val ids = rest.map { it.id }.toSet()
                        arrangement.park(objects = grouped + placedRaw + rest, ids = rest.map { it.id }, hullOf = hulls, bed = bed).filter { it.id in ids }
                    }
                }
                // Copies get "<base> (N)" names in placing order (AC4); clones keep the group's name.
                val taken = before.map { it.name }.toMutableSet()
                val added = (placedRaw + parked).let { list ->
                    if (group != null) list else list.map { it.copy(name = CloneGroups.nextName(source.name, taken).also { n -> taken += n }) }
                }
                Napier.i(tag = TAG, message = "fill=$fill linked=$linked: ${placedRaw.size} of $target placed, ${parked.size} beside the bed")
                if (added.isEmpty()) {
                    showToast(Strings.Arrange.NO_ROOM)
                    return@launch
                }
                var plate = grouped + added
                var offBed = parked.size
                if (arrangeAfter) {
                    // Final Arrange all: moves the packed result to the engine's preferred spot (usually the centre).
                    // Its single pass can fit fewer than placement did: kept only when no more models end up beside the bed.
                    val post = withContext(fitsRunner) {
                        arrangement.arrange(objects = plate, hullOf = hulls, movableIds = plate.map { it.id }.toSet(), bed = bed, fixedAreas = tower, tower = compacted)
                    }
                    if (!editing() || plateObjects() != before) return@launch
                    if (!post.failed && post.unplaced.size <= offBed) {
                        plate = post.objects
                        offBed = post.unplaced.size
                    } else {
                        Napier.i(tag = TAG, message = "Final arrange skipped (failed=${post.failed}, unplaced=${post.unplaced.size} > $offBed)")
                    }
                }
                pushUndo(before = before, affectedId = source.id, mergeKey = null)
                val entry = undoStack.peek()
                val spawnIds = added.map { it.id }.toSet()
                setPlate(plate) {
                    it.copy(
                        // Spawn in plate order (the arrange order), so they appear row by row.
                        spawnAnimation = SpawnAnimation(objectIds = plate.map { o -> o.id }.filter { id -> id in spawnIds }, id = (it.spawnAnimation?.id ?: 0) + 1),
                        session = if (fill) {
                            it.session.copy(panel = ArrangePanel.Tools)
                        } else {
                            it.session.copy(selectedId = added.last().id, panel = ArrangePanel.Tools)
                        },
                    )
                }
                val message = when {
                    fill -> Strings.Arrange.filled(count = added.size, clones = linked)
                    else -> Strings.Arrange.addedCopies(count = added.size, clones = linked, offBed = offBed)
                }
                showUndoToast(message, ToastUndo.Arranged(entry))
            } finally {
                update { it.copy(arranging = false, filling = false) }
            }
        }
    }

    /**
     * [objects] after Arrange all (every one movable) slid into a bed corner ([FillPlanner.toCorner]), for "Arrange all afterwards" (AC4): Add, Fill bed and the room check place
     * the new models next to this layout, so the count matches the result. [objects] unchanged when the engine fails or would
     * leave a model beside the bed. Runs on [fitsRunner].
     */
    private suspend fun preArranged(
        objects: List<ProjectObject>,
        hullOf: (ProjectObject) -> MeshHull?,
        bed: Bed,
        blocked: List<List<Pair<Double, Double>>>,
        compacted: ArrangeTower?,
    ): List<ProjectObject> =
        withContext(fitsRunner) {
            val pre = arrangement.arrange(objects = objects, hullOf = hullOf, movableIds = objects.map { it.id }.toSet(), bed = bed, fixedAreas = blocked, tower = compacted)
            if (!pre.failed && pre.unplaced.isEmpty()) {
                // The engine packs around the centre and leaves a ring of free space; one corner leaves one free area.
                FillPlanner.toCorner(objects = pre.objects, hullOf = hullOf, bed = bed, blocked = blocked)
            } else {
                Napier.w(tag = TAG, message = "Arrange before copy skipped (failed=${pre.failed}, unplaced=${pre.unplaced.size})")
                objects
            }
        }

    /**
     * Places up to [target] new objects from [make] next to [fixed] (engine arrange, candidates movable) and returns the ones that
     * really fit ([FillPlanner.accepted]), in placing order; null when the engine failed on the first pass. One engine pass packs many
     * items at once and can leave gaps a later pass still fills, so passes repeat (asking for what was not placed) until [target] is
     * reached or a pass adds nothing. Shared by Add, Fill bed and the room check so the "Fill bed · N" count matches the result.
     * Runs on [fitsRunner]: footprints and the spacing check of hundreds of candidates are too slow for the main thread (the Copy
     * panel's sheet animation stalled while the room check ran). Cancellation stops it between passes.
     */
    private suspend fun place(
        fixed: List<ProjectObject>,
        make: (Int) -> List<ProjectObject>,
        target: Int,
        firstBatch: Int,
        bed: Bed,
        hullOf: (ProjectObject) -> MeshHull?,
        /** Fixed areas the new objects keep clear of (the prime tower), plate coordinates. */
        blocked: List<List<Pair<Double, Double>>> = emptyList(),
        /** The prime tower's clearances when "No sparse layers" compacts it ([towerKeepOut]). */
        compacted: ArrangeTower? = null,
    ): List<ProjectObject>? = withContext(fitsRunner) {
        var plate = fixed
        val placed = ArrayList<ProjectObject>()
        var batch = firstBatch.coerceAtLeast(1)
        for (pass in 0..FILL_PASSES) {
            val candidates = make(minOf(batch, target - placed.size))
            val outcome = arrangement.arrange(objects = plate + candidates, hullOf = hullOf, movableIds = candidates.map { it.id }.toSet(), bed = bed, fixedAreas = blocked, tower = compacted)
            if (outcome.failed) return@withContext if (pass == 0) null else placed
            ensureActive()
            val moved = outcome.objects.associateBy { it.id }
            val unplaced = outcome.unplaced.toSet()
            val tried = candidates.filter { it.id !in unplaced }.mapNotNull { moved[it.id] }
            val added = FillPlanner.accepted(fixed = plate, candidates = tried, hullOf = hullOf, bed = bed, blocked = blocked)
            if (added.isEmpty()) break
            plate = plate + added
            placed += added
            if (placed.size >= target) break
            batch = (candidates.size - added.size).coerceAtLeast(1)
        }
        placed
    }

    /** AC11: the selected clone leaves its group, keeps its place and settings, gets the next free name. */
    fun onMakeIndependent() {
        Napier.i(tag = TAG, message = "onMakeIndependent")
        if (!editing()) return
        val obj = selectedObject() ?: return
        val before = plateObjects()
        val members = CloneGroups.members(before, obj)
        if (members.size < 2) return
        val index = members.indexOfFirst { it.id == obj.id } + 1
        val name = CloneGroups.nextName(obj.name, before.map { it.name }.toSet())
        pushUndo(before = before, affectedId = obj.id, mergeKey = null)
        val entry = undoStack.peek()
        setPlate(before.map { if (it.id == obj.id) it.copy(cloneGroup = null, name = name) else it })
        showUndoToast(Strings.Arrange.madeIndependent(index, name), ToastUndo.Arranged(entry))
    }

    /** AC12: "Delete this clone" in the clone menu = the Delete tile. */
    fun onDeleteThisClone() {
        Napier.i(tag = TAG, message = "onDeleteThisClone")
        onDeleteSelected()
    }

    /** AC12: removes every clone of the selected model's group; one undo step. */
    fun onDeleteAllClones() {
        Napier.i(tag = TAG, message = "onDeleteAllClones")
        if (!editing()) return
        val obj = selectedObject() ?: return
        val before = plateObjects()
        val members = CloneGroups.members(before, obj)
        if (members.size < 2) return
        val ids = members.map { it.id }.toSet()
        pushUndo(before = before, affectedId = obj.id, mergeKey = null)
        val entry = undoStack.peek()
        setPlate(before.filter { it.id !in ids }) { it.copy(session = ArrangeSession(), removeAnimation = removed(it, ids.toList())) }
        showUndoToast(Strings.Arrange.deletedClones(members.size), ToastUndo.Arranged(entry))
    }

    /** AC12: deletes every other clone of the group; the selected one stays (now a model of its own) and stays selected. */
    fun onDeleteOtherClones() {
        Napier.i(tag = TAG, message = "onDeleteOtherClones")
        if (!editing()) return
        val obj = selectedObject() ?: return
        val before = plateObjects()
        val others = CloneGroups.members(before, obj).filter { it.id != obj.id }
        if (others.isEmpty()) return
        val ids = others.map { it.id }.toSet()
        pushUndo(before = before, affectedId = obj.id, mergeKey = null)
        val entry = undoStack.peek()
        setPlate(before.filter { it.id !in ids }) { it.copy(removeAnimation = removed(it, ids.toList())) }
        showUndoToast(Strings.Arrange.deletedClones(others.size), ToastUndo.Arranged(entry))
    }

    // Arrange all (AC27, AC6)

    /** The blocking loader of a running arrange, only when it takes noticeably long; [hideArrangeLoader] ends it. */
    private fun showArrangeLoader(loader: BlockingLoaderState): Job = scope.launch {
        delay(LOADER_DELAY)
        update { it.copy(arrangeLoader = loader) }
    }

    private fun hideArrangeLoader(job: Job) {
        job.cancel()
        update { it.copy(arranging = false, arrangeLoader = null) }
    }

    fun onArrangeAll() {
        Napier.i(tag = TAG, message = "onArrangeAll")
        if (!editing() || internal.arranging || plateObjects().isEmpty()) return
        update { it.copy(arranging = true) }
        val loader = showArrangeLoader(BlockingLoaderState.arrangingPlate)
        scope.launch {
            try {
                val before = plateObjects()
                val hulls = internal.hulls
                val bed = display(internal).bed
                val fixedAreas = towerObstacle(internal)
                val tower = towerKeepOut(internal)
                // Footprints of many models take a while: off the main thread, else the loader stands still.
                val outcome = withContext(fitsRunner) {
                    arrangement.arrange(
                        objects = before,
                        hullOf = { hulls[it.meshFile] },
                        movableIds = before.map { it.id }.toSet(),
                        bed = bed,
                        fixedAreas = fixedAreas,
                        tower = tower,
                    )
                }
                if (!editing() || plateObjects() != before) return@launch
                if (outcome.failed) {
                    Napier.w(tag = TAG, message = "Arrange all failed (${before.size} objects)")
                    update { it.copy(dialog = dialog(Strings.Arrange.FAILED_TITLE, Strings.Arrange.FAILED_MESSAGE), outsideBedDialog = false) }
                    return@launch
                }
                if (outcome.objects == before) {
                    // Nothing moved: no undo step, no stale result.
                    update { it.copy(outsideBedDialog = false) }
                    showToast(if (outcome.unplaced.isEmpty()) Strings.Arrange.ALREADY_ARRANGED else Strings.Arrange.dontFit(outcome.unplaced.size))
                    return@launch
                }
                Napier.i(tag = TAG, message = "Arrange all done: ${before.size} objects, ${outcome.unplaced.size} unplaced")
                pushUndo(before = before, affectedId = null, mergeKey = null)
                val entry = undoStack.peek()
                setPlate(outcome.objects) { it.copy(outsideBedDialog = false) }
                showUndoToast(if (outcome.unplaced.isEmpty()) Strings.Arrange.ARRANGED else Strings.Arrange.dontFit(outcome.unplaced.size), ToastUndo.Arranged(entry))
            } finally {
                hideArrangeLoader(loader)
            }
        }
    }

    /**
     * AC21: packs the objects of all plates in plate order, filling plate 1, then 2, ...; objects that fit on no existing plate go to new
     * "Plate N" plates. Plates that end up empty stay; an object larger than the bed stays on its plate outside the bed. All results go;
     * one undo step restores all plates.
     */
    fun onArrangeAllPlates() {
        Napier.i(tag = TAG, message = "onArrangeAllPlates")
        val project = internal.project ?: return
        if (!editing() || internal.arranging || project.allObjects.isEmpty()) return
        // Started from the plate sheet: it closes so the toast / result is visible.
        if (internal.plateMenuOpen) update { it.copy(plateMenuOpen = false) }
        // AC30: objects of locked plates stay where they are; the rest packs onto the unlocked plates in order, then new plates.
        val free = project.plates.withIndex().filter { !it.value.locked }
        val movable = free.flatMap { it.value.objects }
        if (movable.isEmpty()) {
            showToast(Strings.Plates.ALL_LOCKED)
            return
        }
        val freeIndexes = free.map { it.index }
        update { it.copy(arranging = true) }
        val loader = showArrangeLoader(BlockingLoaderState.arrangingPlates)
        scope.launch {
            try {
                val bed = display(internal).bed
                val hulls = internal.hulls
                val hullOf = { o: ProjectObject -> hulls[o.meshFile] }
                val originals = movable.associateBy { it.id }
                val packed = ArrayList<List<ProjectObject>>()
                // AC21a: objects with different filament slots never share a plate; each slot set packs onto its own
                // plates, in plate order of its first object. Oversize objects of every group collect in [remaining].
                val groups = movable.groupBy { usedSlots(internal, listOf(it)) }.values
                var remaining = emptyList<ProjectObject>()
                for (group in groups) {
                    var rest = group
                    while (rest.isNotEmpty()) {
                        val index = packed.size
                        val batch = rest
                        val fixedAreas = if (freeIndexes.getOrNull(index) == project.currentIndex) towerObstacle(internal) else emptyList()
                        val outcome = withContext(fitsRunner) {
                            arrangement.arrange(
                                objects = batch,
                                hullOf = hullOf,
                                movableIds = batch.map { it.id }.toSet(),
                                bed = bed,
                                fixedAreas = fixedAreas,
                            )
                        }
                        if (outcome.failed) {
                            Napier.w(tag = TAG, message = "Arrange all plates failed (${rest.size} objects left)")
                            update { it.copy(dialog = dialog(Strings.Arrange.FAILED_TITLE, Strings.Arrange.FAILED_MESSAGE)) }
                            return@launch
                        }
                        val left = outcome.unplaced.toSet()
                        val placed = outcome.objects.filter { it.id !in left }
                        // Nothing fits even on an empty plate: the rest is larger than the bed.
                        if (placed.isEmpty()) break
                        packed += placed
                        rest = rest.filter { it.id in left }
                    }
                    remaining = remaining + rest
                }
                if (internal.project?.plates != project.plates || !editing()) return@launch
                val taken = project.plates.map { it.name }.toMutableSet()
                val newNames = ArrayList<String>()
                var n = project.plates.size + 1
                repeat((packed.size - freeIndexes.size).coerceAtLeast(0)) {
                    while (Strings.Plates.defaultName(n) in taken) n++
                    newNames += Strings.Plates.defaultName(n)
                    taken += Strings.Plates.defaultName(n)
                }
                // Oversize models stay on the plate they were on, parked beside its bed.
                val oversize = remaining.map { originals.getValue(it.id) }
                val oversizeOf = project.plates.associate { p -> p.id to oversize.filter { o -> p.objects.any { it.id == o.id } } }
                val plates = project.plates.mapIndexed { i, p ->
                    val slot = freeIndexes.indexOf(i)
                    if (slot < 0) return@mapIndexed p
                    val stay = oversizeOf.getValue(p.id)
                    val objects = packed.getOrNull(slot).orEmpty() + stay
                    p.copy(objects = if (stay.isEmpty()) objects else arrangement.park(objects = objects, ids = stay.map { it.id }, hullOf = hullOf, bed = bed))
                } + newNames.mapIndexed { k, name -> ProjectPlate(id = newObjectId(), name = name, objects = packed[freeIndexes.size + k]) }
                if (plates == project.plates) {
                    showToast(if (oversize.isEmpty()) Strings.Arrange.ALREADY_ARRANGED else Strings.Arrange.dontFit(oversize.size))
                    return@launch
                }
                Napier.i(tag = TAG, message = "Arrange all plates done: ${movable.size} objects on ${plates.size} plates (${plates.size - project.plates.size} new), ${oversize.size} too big")
                pushPlatesUndo(project)
                val entry = undoStack.peek()
                discardOtherResults()
                update {
                    it.copy(
                        project = it.project?.copy(plates = plates),
                        phase = if (it.phase is Phase.Preview) Phase.Edit else it.phase,
                        session = ArrangeSession(),
                        selectedPart = null,
                        plateFailed = emptySet(),
                        plateThumbs = emptyMap(),
                        thumbnailStale = true,
                        outsideBedDialog = false,
                    )
                }
                plateChanged()
                scheduleThumbnail()
                showUndoToast(
                    if (oversize.isEmpty()) Strings.Plates.arrangedOn(plates.count { it.objects.isNotEmpty() }) else Strings.Arrange.dontFit(oversize.size),
                    ToastUndo.Arranged(entry),
                )
            } finally {
                hideArrangeLoader(loader)
            }
        }
    }

    fun onOutsideBedArrangeAll() {
        Napier.i(tag = TAG, message = "onOutsideBedArrangeAll")
        update { it.copy(outsideBedDialog = false) }
        onArrangeAll()
    }

    fun onOutsideBedCancelled() {
        Napier.i(tag = TAG, message = "onOutsideBedCancelled")
        update { it.copy(outsideBedDialog = false) }
    }

    // Lay on face (AC20, AC21)

    fun onLayOnFaceOpened() {
        Napier.i(tag = TAG, message = "onLayOnFaceOpened")
        if (!editing() || selectedObject() == null) return
        update { it.copy(session = it.session.copy(layOnFace = true, faceNormal = null)) }
    }

    /** The canvas picked the coplanar face region whose outward normal (world coordinates) is ([x], [y], [z]). */
    fun onFacePicked(x: Double, y: Double, z: Double) {
        Napier.i(tag = TAG, message = "onFacePicked(x=$x, y=$y, z=$z)")
        if (internal.session.layOnFace) update { it.copy(session = it.session.copy(faceNormal = listOf(x, y, z))) }
    }

    /** Tapping the selected region again clears it. */
    fun onFaceCleared() {
        Napier.i(tag = TAG, message = "onFaceCleared")
        if (internal.session.layOnFace) update { it.copy(session = it.session.copy(faceNormal = null)) }
    }

    /** Reset view button of lay on face: the canvas returns to the default view of the object. */
    fun onLayOnFaceResetView() {
        Napier.i(tag = TAG, message = "onLayOnFaceResetView")
        if (internal.session.layOnFace) update { it.copy(resetViewRequest = it.resetViewRequest + 1) }
    }

    fun onLayOnFaceApply() {
        Napier.i(tag = TAG, message = "onLayOnFaceApply")
        val normal = internal.session.faceNormal ?: return
        if (!internal.session.layOnFace) return
        val before = selectedObject()
        editSelected { hull, t -> PlateOps.layOnFace(hull, t, normal) }
        val after = selectedObject()
        // The canvas shows the object turning and settling onto the bed; the state already holds the final transform.
        val animation = if (before != null && after != null && !PlateOps.same(before.transform, after.transform)) {
            TransformAnimation(objectId = after.id, from = before.transform, to = after.transform, id = ++animationCounter)
        } else {
            null
        }
        update { it.copy(session = it.session.copy(layOnFace = false, faceNormal = null, panel = ArrangePanel.Tools), layAnimation = animation ?: it.layAnimation) }
    }

    fun onLayOnFaceCancel() {
        Napier.i(tag = TAG, message = "onLayOnFaceCancel")
        if (internal.session.layOnFace) update { it.copy(session = it.session.copy(layOnFace = false, faceNormal = null)) }
    }

    // ---- Paint workspace ------------------------------------------------

    /**
     * The engine paint session of the open workspace (Orca's `TriangleSelector`); null while preparing or closed. Every call runs under
     * [paintLock] on [ioDispatcher], in the order the calls were made (the lock is fair), so a stroke's steps never overtake each other.
     */
    @kotlin.concurrent.Volatile
    private var paintSession: PaintSession? = null
    private val paintLock = Mutex()
    private var paintGeneration = 0
    private var paintRenderCounter = 0
    private var paintEpochCounter = 0
    @kotlin.concurrent.Volatile
    private var paintStrokeMode: PaintMode? = null

    /** Some step of the running stroke changed the paint (a hit): a cancel then has to restore the engine. Read and written under [paintLock]. */
    private var paintStrokeChanged = false

    /** One mesh of an object that carries paint: the object mesh, or each part's. [owner] names its paint files. */
    private class PaintTarget(val meshFile: String, val owner: String, val supportPaint: String?, val seamPaint: String?, val colorPaint: String?)

    private fun paintTargets(o: ProjectObject): List<PaintTarget> =
        if (o.parts.isEmpty()) {
            listOf(PaintTarget(meshFile = o.meshFile, owner = o.id, supportPaint = o.supportPaint, seamPaint = o.seamPaint, colorPaint = o.colorPaint))
        } else {
            o.parts.map { PaintTarget(meshFile = it.meshFile, owner = "${o.id}-${it.id}", supportPaint = it.supportPaint, seamPaint = it.seamPaint, colorPaint = it.colorPaint) }
        }

    private fun paintUi(change: (PaintUi) -> PaintUi) {
        if (internal.paint != null) update { it.copy(paint = it.paint?.let(change)) }
    }

    private fun PaintSession.summary(): PaintSummary = PaintSummary(
        enforcers = PaintMode.entries.filter { it != PaintMode.Color && hasState(it, 1) }.toSet(),
        blockers = PaintMode.entries.filter { it != PaintMode.Color && hasState(it, 2) }.toSet(),
        canUndo = canUndo,
        lastCleared = lastStepClearedMode(),
        changed = changed,
        colorMask = colorMask(),
    )

    /** Hands [bytes] (an engine render) to the canvas: one more entry of the render queue the hosts feed the page from. */
    private fun addRender(bytes: ByteArray, epoch: Int, answers: Int = 0, hit: Boolean = true, meshOffset: Int = 0, distance: Double = 0.0, encoded: String? = null) {
        // With a page: a blob the page fetches (a megabyte of base64 through the state and a script costs 100+ ms on Main and in the page).
        val sink = PaintFastPath.pageSink
        if (answers == 0 && encoded == null && sink != null) {
            val now = clockMs()
            sink(PlateScript.paintStepApply(epoch, 0, hit, distance, now, 0.0, now, if (bytes.isEmpty()) 0 else PaintBlobs.put(bytes), meshOffset))
            return
        }
        val render = CanvasPaintRender(
            id = ++paintRenderCounter,
            epoch = epoch,
            data = encoded ?: if (bytes.isEmpty()) "" else kotlin.io.encoding.Base64.encode(bytes),
            meshOffset = meshOffset,
            answers = answers,
            hit = hit,
            distance = distance,
        )
        update { it.copy(paintRenders = it.paintRenders + render) }
    }

    /** Debug timing of the paint open path: `PK_TIMING paintPhase <name> +<ms since the tap> at=<epoch ms mod 100000>` (the page logs the same clock). */
    private fun platePhase(name: String, since: kotlin.time.TimeSource.Monotonic.ValueTimeMark) {
        Napier.i(tag = TAG, message = "PK_TIMING paintPhase $name +${since.elapsedNow().inWholeMilliseconds} ms at=${(clockMs() % 100000).toLong()}")
    }

    /** AC4: the Paint tile. The workspace opens at once ("Preparing model…"); the engine session loads on IO (AC5). */
    fun onPaintOpened() {
        Napier.i(tag = TAG, message = "onPaintOpened")
        if (!editing() || internal.session.layOnFace) return
        val obj = selectedObject() ?: return
        val project = internal.project ?: return
        val bridge = paintBridge ?: return
        val generation = ++paintGeneration
        val epoch = ++paintEpochCounter
        val opening = kotlin.time.TimeSource.Monotonic.markNow()
        platePhase("start", opening)
        // The engine session loads on IO while the state below renders on Main (about 100 ms on a phone): the two overlap.
        val targets = paintTargets(obj)
        val specs = targets.map { t ->
            PaintMeshSpec(
                meshPath = repository.filePath(id = project.id, relative = t.meshFile),
                part = obj.parts.isNotEmpty(),
                supportPath = t.supportPaint?.let { repository.filePath(id = project.id, relative = it) },
                seamPath = t.seamPaint?.let { repository.filePath(id = project.id, relative = it) },
                colorPath = t.colorPaint?.let { repository.filePath(id = project.id, relative = it) },
            )
        }
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            paintLock.withLock {
                if (generation != paintGeneration) return@withLock // left while waiting
                val opened = scope.async(ioDispatcher) {
                    runCatching {
                        val start = kotlin.time.TimeSource.Monotonic.markNow()
                        val (session, info) = PaintSession.open(bridge = bridge, objectId = obj.id, meshes = specs)
                        platePhase("sessionOpened", opening)
                        val render = session.renderAll()
                        platePhase("renderAll ${render.size} bytes", opening)
                        Napier.i(tag = TAG, message = "PK_TIMING paintOpen ${start.elapsedNow().inWholeMilliseconds} ms, ${info.sumOf { it.triangles }} triangles in ${info.size} mesh(es)")
                        Triple(session, info, render)
                    }
                }
                // Color painting AC2: the workspace opens in the mode used last (AC6: Color then starts with its default brush).
                val startMode = PaintMode.entries.firstOrNull { it.name == preferences.paintMode } ?: PaintMode.Supports
                update {
                    it.copy(
                        paint = PaintUi(
                            objectId = obj.id,
                            mode = startMode,
                            colorBrush = if (startMode == PaintMode.Color) defaultColorBrush(it, obj) else null,
                            sizeMm = preferences.paintBrushMm,
                            fillAngleDeg = preferences.paintFillAngleDeg,
                            penMode = preferences.penUsed || penSignal(),
                            epoch = epoch,
                        ),
                    )
                }
                platePhase("preparingState", opening)
                val result = opened.await()
                val failure = result.exceptionOrNull()
                if (failure != null) {
                    if (generation != paintGeneration) return@withLock
                    Napier.w(tag = TAG, message = "Paint workspace closed: the engine could not open the model", throwable = failure)
                    update { it.copy(paint = null) }
                    showToast(Strings.Paint.NOT_REPAIRABLE)
                    return@withLock
                }
                val (session, info, render) = result.getOrThrow()
                if (generation != paintGeneration) {
                    withContext(ioDispatcher) { session.close() }
                    return@withLock
                }
                paintSession = session
                paintStepEpoch = epoch
                PaintFastPath.eventSink = ::onPaintFastEvent
                if (info.any { it.supportDropped || it.seamDropped || it.colorDropped }) dropMismatchedPaint(obj = obj, info = info)
                // The tools do not wait for the paint geometry: the render goes to the page as a blob it fetches (no base64, no state update).
                addRender(bytes = render, epoch = epoch)
                platePhase("renderSent", opening)
                update { it.copy(paint = it.paint?.copy(preparing = false, summary = session.summary())) }
                platePhase("readyState", opening)
            }
        }
    }

    /** AC25: slicing found paint that does not belong to its mesh: every object named [name] loses its paint and a toast says so. */
    private fun dropPaintOfObjectsNamed(name: String?) {
        val objects = plateObjects()
        val hit = objects.firstOrNull { it.name == name && it.hasPaint } ?: return
        Napier.w(tag = TAG, message = "Paint of ${objects.count { it.name == name }} object(s) dropped: the engine refused it at slicing")
        fun bare(o: ProjectObject) = o.copy(supportPaint = null, seamPaint = null, colorPaint = null, parts = o.parts.map { it.copy(supportPaint = null, seamPaint = null, colorPaint = null) })
        setPlate(objects.map { if (it.name == name) bare(it) else it })
        showToast(Strings.Paint.removedBecauseModelChanged(hit.name))
    }

    /** AC25: the engine found paint files that do not belong to the meshes (triangle count): drop them from the object, log it and say so. */
    private fun dropMismatchedPaint(obj: ProjectObject, info: List<PaintMeshInfo>) {
        Napier.w(tag = TAG, message = "Paint of object ${obj.id} dropped: it does not match its mesh (${info.count { it.supportDropped || it.seamDropped || it.colorDropped }} of ${info.size} meshes)")
        val current = plateObjects().firstOrNull { it.id == obj.id } ?: return
        val next = if (current.parts.isEmpty()) {
            current.copy(
                supportPaint = current.supportPaint.takeUnless { info[0].supportDropped },
                seamPaint = current.seamPaint.takeUnless { info[0].seamDropped },
                colorPaint = current.colorPaint.takeUnless { info[0].colorDropped },
            )
        } else {
            current.copy(
                parts = current.parts.mapIndexed { i, p ->
                    val dropped = info.getOrNull(i)
                    p.copy(
                        supportPaint = p.supportPaint.takeUnless { dropped?.supportDropped == true },
                        seamPaint = p.seamPaint.takeUnless { dropped?.seamDropped == true },
                        colorPaint = p.colorPaint.takeUnless { dropped?.colorDropped == true },
                    )
                },
            )
        }
        setPlate(CloneGroups.syncShared(plateObjects().map { if (it.id == obj.id) next else it }, next))
        showToast(Strings.Paint.removedBecauseModelChanged(obj.name))
    }

    /** AC8: Supports | Seam | Color (color-painting AC1); remembered for the next workspace (AC2). */
    fun onPaintModeSelected(mode: PaintMode) {
        Napier.i(tag = TAG, message = "onPaintModeSelected(mode=$mode)")
        val ui = internal.paint ?: return
        preferences.paintMode = mode.name
        val obj = plateObjects().firstOrNull { it.id == ui.objectId }
        // AC6: the first time Color is picked in a workspace its brush is the first slot that is not the part slot.
        paintUi { it.copy(mode = mode, colorBrush = it.colorBrush ?: if (mode == PaintMode.Color && obj != null) defaultColorBrush(internal, obj) else null) }
    }

    // ---- Color painting: slot row and Add slot sheet (color-painting spec AC3 to AC11) -----------------------------------------

    /** The slot (0-based) every part of [o] prints with (a one-part object: its slot), null when its parts use different slots (AC4). */
    private fun partSlot(s: Internal, o: ProjectObject): Int? {
        val last = (slotCount(s) - 1).coerceAtLeast(0)
        if (o.parts.isEmpty()) return o.filamentSlot.coerceIn(0, last)
        return o.parts.map { it.filamentSlot.coerceIn(0, last) }.distinct().singleOrNull()
    }

    /** AC6: the Color brush a workspace starts with (1-based slot): the first slot that is not the part slot; a free user's brush is the part slot (the others are locked, AC11). */
    private fun defaultColorBrush(s: Internal, obj: ProjectObject): Int {
        val part = partSlot(s, obj)
        if (isFree()) return (part ?: 0) + 1
        return (0 until slotCount(s)).firstOrNull { it != part }?.plus(1) ?: 1
    }

    /** The Color brush in effect: the chosen one while its slot exists, else the default. */
    private fun colorBrushOf(s: Internal, ui: PaintUi, obj: ProjectObject): Int = ui.colorBrush?.takeIf { it <= slotCount(s) } ?: defaultColorBrush(s, obj)

    /** AC11: a free user can only paint with the part slot; objects whose parts use different slots have none (every slot is locked). */
    private fun slotLocked(s: Internal, obj: ProjectObject, slot0: Int): Boolean = isFree() && partSlot(s, obj) != slot0

    /** AC7 / AC11: the brush becomes slot [slot] (1-based); a locked slot opens the multi-color paywall first. */
    fun onPaintSlotSelected(slot: Int) {
        Napier.i(tag = TAG, message = "onPaintSlotSelected(slot=$slot)")
        val ui = internal.paint ?: return
        if (ui.preparing || ui.mode != PaintMode.Color || slot !in 1..slotCount(internal)) return
        val obj = plateObjects().firstOrNull { it.id == ui.objectId } ?: return
        val select = { paintUi { it.copy(colorBrush = slot) } }
        if (slotLocked(internal, obj, slot - 1)) gate()?.request(feature = de.crysxd.pocketknife.feature.pro.ProFeature.MultiColor, onGranted = select) ?: select() else select()
    }

    /** AC5 / AC7: the brush erases colour paint (state 0 = back to the part's slot). */
    fun onPaintEraseSelected() {
        Napier.i(tag = TAG, message = "onPaintEraseSelected")
        val ui = internal.paint ?: return
        if (ui.preparing || ui.mode != PaintMode.Color) return
        paintUi { it.copy(colorBrush = 0) }
    }

    /** AC9 / AC11: "+" and "Add a color" open the Add slot sheet (free users: the paywall first). Not offered at 24 slots or on a tool changer. */
    fun onPaintAddSlotClicked() {
        Napier.i(tag = TAG, message = "onPaintAddSlotClicked")
        val ui = internal.paint ?: return
        if (ui.preparing || ui.mode != PaintMode.Color) return
        val slots = slotsOf(internal) ?: return
        if (!slots.canAdd || slots.fixed) return
        val open = { paintUi { it.copy(addSheet = PaintAddSheetUi()) } }
        gate()?.request(feature = de.crysxd.pocketknife.feature.pro.ProFeature.MultiColor, onGranted = open) ?: open()
    }

    /** AC9: the sheet's search field (the text is not logged). */
    fun onPaintAddSlotSearchChanged(query: String) {
        Napier.i(tag = TAG, message = "onPaintAddSlotSearchChanged")
        paintUi { ui -> ui.addSheet?.let { ui.copy(addSheet = it.copy(query = query)) } ?: ui }
    }

    /** AC9: the sheet's material chip ("" = All). */
    fun onPaintAddSlotTypeChipPicked(id: String) {
        Napier.i(tag = TAG, message = "onPaintAddSlotTypeChipPicked(id=$id)")
        paintUi { ui -> ui.addSheet?.let { ui.copy(addSheet = it.copy(typeChip = id.ifEmpty { null })) } ?: ui }
    }

    /** AC9: Cancel, scrim, swipe down: nothing is added. */
    fun onPaintAddSlotDismissed() {
        Napier.i(tag = TAG, message = "onPaintAddSlotDismissed")
        paintUi { it.copy(addSheet = null) }
    }

    /**
     * AC9 / AC10: the filament becomes the next slot (a project change like the Filaments tab's "Add color": it stays when the workspace is
     * cancelled), the new slot is the brush and a toast offers Undo.
     */
    fun onPaintAddSlotPicked(filamentId: String) {
        Napier.i(tag = TAG, message = "onPaintAddSlotPicked")
        val ui = internal.paint ?: return
        if (ui.addSheet == null) return
        paintUi { it.copy(addSheet = null) }
        val index = slotCount(internal)
        scope.launch {
            profiles.filaments.markUsed(filamentId).onFailure { Napier.w(tag = TAG, message = "Marking the filament as used failed", throwable = it) }
            if (!addSlot(filamentId)) return@launch
            Napier.i(tag = TAG, message = "Slot ${index + 1} added from the paint workspace")
            paintUi { it.copy(colorBrush = index + 1) }
            showUndoToast(Strings.Paint.slotAdded(n = index + 1, name = slotName(internal, index)), ToastUndo.SlotAdded(index = index))
        }
    }

    /**
     * AC9 Undo: the slot goes again while it is still the last one. Paint made with it in this session goes back to the part's slot (a remap of the
     * session's paint, one step of the workspace's Undo); paint already on disk (Done was pressed meanwhile) goes back the same way.
     */
    private suspend fun undoAddedSlot(index: Int) {
        if (index < 1 || slotCount(internal) != index + 1) return
        val bridge = paintBridge
        val map = List(PaintSession.COLOR_STATES + 1) { state -> if (state == index + 1) 0 else state }
        val ui = internal.paint
        if (ui != null && bridge != null) {
            paintLock.withLock {
                val session = paintSession ?: return@withLock
                val done = withContext(ioDispatcher) { session.remapColor(map = map, scratch = "$workDir/paint-remap")?.let { it to session.summary() } } ?: return@withLock
                done.first.forEach { addRender(bytes = it, epoch = ui.epoch) }
                paintUi { it.copy(summary = done.second) }
            }
        }
        if (removeSlot(index = index, replacement = 0, paintState = { old -> if (old == index) 0 else old + 1 })) {
            removedSlot = null
            Napier.i(tag = TAG, message = "Slot ${index + 1} added from the paint workspace was undone")
            paintUi { if (it.colorBrush == index + 1) it.copy(colorBrush = null) else it }
        }
    }

    /** AC8: the brush of the current mode (Erase is valid in both). */
    fun onPaintBrushSelected(brush: PaintBrush) {
        Napier.i(tag = TAG, message = "onPaintBrushSelected(brush=$brush)")
        val ui = internal.paint ?: return
        // Color has its own row (onPaintSlotSelected / onPaintEraseSelected).
        if (ui.preparing || ui.mode == PaintMode.Color || (brush.mode != null && brush.mode != ui.mode)) return
        paintUi { it.copy(brushes = it.brushes + (it.mode to brush)) }
    }

    /** AC14: brush diameter in model mm, remembered across sessions. */
    fun onPaintSizeChanged(mm: Int) {
        Napier.i(tag = TAG, message = "onPaintSizeChanged(mm=$mm)")
        if (internal.paint == null) return
        val size = mm.coerceIn(PAINT_BRUSH_MIN_MM, PAINT_BRUSH_MAX_MM)
        preferences.paintBrushMm = size
        paintUi { it.copy(sizeMm = size) }
    }

    /** AC35: Brush or Fill; the tool is the same in both modes and starts as Brush in every workspace. */
    fun onPaintToolSelected(tool: PaintTool) {
        Napier.i(tag = TAG, message = "onPaintToolSelected(tool=$tool)")
        val ui = internal.paint ?: return
        if (ui.preparing) return
        paintUi { it.copy(tool = tool) }
    }

    /** AC36: smart fill angle in degrees (Orca's 0 to 90), remembered across sessions. */
    fun onPaintFillAngleChanged(deg: Int) {
        Napier.i(tag = TAG, message = "onPaintFillAngleChanged(deg=$deg)")
        if (internal.paint == null) return
        val angle = deg.coerceIn(PAINT_FILL_ANGLE_MIN_DEG, PAINT_FILL_ANGLE_MAX_DEG)
        preferences.paintFillAngleDeg = angle
        paintUi { it.copy(fillAngleDeg = angle) }
    }

    /** AC16: takes the last stroke (or Clear) back; the engine goes back to the snapshot before it and the canvas gets the new geometry. */
    fun onPaintUndo() {
        Napier.i(tag = TAG, message = "onPaintUndo")
        val ui = internal.paint ?: return
        if (ui.preparing || !ui.summary.canUndo) return
        if (internal.toastUndo is ToastUndo.PaintCleared) update { it.copy(toast = null, toastUndo = null) }
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            paintLock.withLock {
                val session = paintSession ?: return@withLock
                val renders = withContext(ioDispatcher) { session.undo()?.let { it to session.summary() } } ?: return@withLock
                renders.first.forEach { addRender(bytes = it, epoch = ui.epoch) }
                paintUi { it.copy(summary = renders.second) }
            }
        }
    }

    /** AC17: removes all paint of the current mode; a toast offers Undo. */
    fun onPaintClear() {
        Napier.i(tag = TAG, message = "onPaintClear")
        val ui = internal.paint ?: return
        val mode = ui.mode
        if (ui.preparing || !ui.summary.hasPaint(mode)) return
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            paintLock.withLock {
                val session = paintSession ?: return@withLock
                val done = withContext(ioDispatcher) { session.clear(mode)?.let { it to session.summary() } } ?: return@withLock
                addRender(bytes = done.first, epoch = ui.epoch)
                paintUi { it.copy(summary = done.second) }
                showUndoToast(
                    when (mode) {
                        PaintMode.Supports -> Strings.Paint.SUPPORT_CLEARED
                        PaintMode.Seam -> Strings.Paint.SEAM_CLEARED
                        PaintMode.Color -> Strings.Paint.COLOR_CLEARED
                    },
                    ToastUndo.PaintCleared(mode),
                )
            }
        }
    }

    /** AC32: fingers paint again this session (pen mode only). */
    fun onPaintFingerToggled(on: Boolean) {
        Napier.i(tag = TAG, message = "onPaintFingerToggled(on=$on)")
        if (internal.paint?.penMode == true) paintUi { it.copy(fingerPaints = on) }
    }

    /** AC18: the session becomes one undo step of the editor (new immutable paint files); nothing changed = no step. */
    fun onPaintDone() {
        Napier.i(tag = TAG, message = "onPaintDone")
        val ui = internal.paint ?: return
        if (ui.preparing || ui.saving) return
        paintUi { it.copy(saving = true) }
        scope.launch {
            val snapshot = finishPaintSession()
            val doneMark = kotlin.time.TimeSource.Monotonic.markNow()
            if (snapshot != null && snapshot.changed) commitPaint(snapshot)
            val committed = doneMark.elapsedNow().inWholeMilliseconds
            closePaint()
            Napier.i(tag = TAG, message = "PK_TIMING paintDone main: commit $committed ms, close ${doneMark.elapsedNow().inWholeMilliseconds - committed} ms")
        }
    }

    /** AC19: discards the session; with changes a toast offers Undo (= apply it after all). Also what Android back and the iOS swipe do. */
    fun onPaintCancel() {
        Napier.i(tag = TAG, message = "onPaintCancel")
        val ui = internal.paint ?: return
        if (ui.saving) return
        closePaint()
        scope.launch {
            val snapshot = finishPaintSession()
            if (snapshot != null && snapshot.changed) showUndoToast(Strings.Paint.DISCARDED, ToastUndo.PaintDiscarded(snapshot))
        }
    }

    /** Ends the engine session (after every call queued before) and returns its paint; null when it never opened. */
    private suspend fun finishPaintSession(): PaintSnapshot? = paintLock.withLock {
        val session = paintSession ?: return@withLock null
        paintSession = null
        withContext(ioDispatcher) { session.finish() }
    }

    /** Brush steps, stroke ends and cancels from the canvas on the fast path: one sink, so their order is the page's order. */
    private fun onPaintFastEvent(event: CanvasEvent) {
        when (event) {
            is CanvasEvent.PaintStep -> onPaintStrokeStep(event)
            CanvasEvent.PaintStrokeEnd -> onPaintStrokeEnd()
            CanvasEvent.PaintStrokeCancel -> onPaintStrokeCancel()
            else -> Unit
        }
    }

    private fun closePaint() {
        paintStepEpoch = -1
        PaintFastPath.eventSink = null
        paintGeneration++
        paintStrokeMode = null
        // The canvas dropped the plate preview when the workspace opened: it needs a new one even when Done changed nothing (new epoch).
        paintPreviewRequested.clear()
        update { it.copy(paint = null, paintPreviews = emptyMap(), session = it.session.copy(panel = ArrangePanel.Tools)) }
    }

    /**
     * Writes the session's paint as new immutable files and puts them on the object (and its clone group) as one undo step, the result goes
     * stale (AC18, AC23). Under the project lock so the file clean-up cannot delete the new files before the plate points at them.
     */
    private suspend fun commitPaint(snapshot: PaintSnapshot) {
        projectLock.withLock {
            val project = internal.project ?: return@withLock
            val obj = plateObjects().firstOrNull { it.id == snapshot.objectId } ?: return@withLock
            val targets = paintTargets(obj)
            if (targets.size != snapshot.bytes.size) return@withLock
            val refs = withContext(ioDispatcher) {
                targets.mapIndexed { i, t ->
                    fun write(mode: PaintMode) = paintStorage.write(projectId = project.id, owner = t.owner, mode = mode, bytes = snapshot.bytes[i][mode.ordinal])
                    Triple(write(PaintMode.Supports), write(PaintMode.Seam), write(PaintMode.Color))
                }
            }
            val next = if (obj.parts.isEmpty()) {
                obj.copy(supportPaint = refs[0].first, seamPaint = refs[0].second, colorPaint = refs[0].third)
            } else {
                obj.copy(parts = obj.parts.mapIndexed { i, p -> p.copy(supportPaint = refs[i].first, seamPaint = refs[i].second, colorPaint = refs[i].third) })
            }
            if (next == obj) return@withLock
            Napier.i(tag = TAG, message = "Paint applied to object ${obj.id}: support=${refs.any { it.first != null }}, seam=${refs.any { it.second != null }}, color=${refs.any { it.third != null }}")
            val before = plateObjects()
            pushUndo(before = before, affectedId = obj.id, mergeKey = null)
            setPlate(CloneGroups.syncShared(before.map { if (it.id == obj.id) next else it }, next))
        }
    }

    /**
     * One brush step of the canvas (AC11), fast path: the WebView host hands it here on its own thread
     * ([PaintFastPath.stepSink]); the engine call runs on [stepDispatcher] in order with every other paint call (the lock is taken before
     * this returns, so arrival order = engine order) and the render goes straight to the page. Neither the editor state nor the main thread
     * is touched per step. Without a page sink (tests) the render goes through the state like the others. Not logged per step (up to 60 a
     * second): the stroke end logs the timing.
     */
    fun onPaintStrokeStep(step: CanvasEvent.PaintStep) {
        val received = clockMs()
        val epoch = paintStepEpoch
        if (epoch < 0) return
        paintStrokeMode = step.mode
        val fill = if (step.fill) """"fill":true,"angle":${step.angleDeg},""" else ""
        val json = """{"mode":${step.mode.engineMode},"state":${step.state},"radius":${step.radiusMm},$fill"first":${step.first},""" +
            """"origin":${step.origin},"dir":${step.dir},"camera":${step.camera}}"""
        scope.launch(stepDispatcher, start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            paintLock.withLock {
                val session = paintSession ?: return@withLock
                // The lock is taken (in call order) on the caller's thread; the engine runs on the step thread.
                val start = kotlin.time.TimeSource.Monotonic.markNow()
                val call = withContext(stepDispatcher) { runCatching { session.step(json) } }
                val native = start.elapsedNow().inWholeMicroseconds
                val result = call.getOrNull()
                if (result == null) Napier.w(tag = TAG, message = "Paint step failed", throwable = call.exceptionOrNull())
                val hit = result?.hit == true
                if (hit) paintStrokeChanged = true
                val distance = result?.distance ?: 0.0
                paintStepUs += start.elapsedNow().inWholeMicroseconds
                paintNativeUs += native
                paintStepCount++
                val sink = PaintFastPath.pageSink
                if (sink != null) {
                    val blob = result?.bytes?.takeIf { it.isNotEmpty() }?.let { PaintBlobs.put(it) } ?: 0
                    sink(PlateScript.paintStepApply(epoch, step.seq, hit, distance, received, native / 1000.0, clockMs(), blob))
                } else {
                    scope.launch { addRender(bytes = result?.bytes ?: ByteArray(0), epoch = epoch, answers = step.seq, hit = hit, distance = distance) }
                }
            }
        }
    }

    private fun clockMs(): Double {
        val now = kotlin.time.Clock.System.now()
        return now.epochSeconds * 1000.0 + now.nanosecondsOfSecond / 1e6
    }

    /** Where brush steps run: off the main thread, one at a time (tests: the injected IO dispatcher). */
    private val stepDispatcher: CoroutineDispatcher = paintStepDispatcher ?: ioDispatcher

    /** The epoch brush steps are answered in; -1 = no workspace takes steps (preparing, closed). */
    @kotlin.concurrent.Volatile
    private var paintStepEpoch = -1

    private var paintStepUs = 0L
    private var paintNativeUs = 0L
    private var paintStepCount = 0

    /** The stroke is finished (AC16): the paint after it becomes one step of the in-workspace Undo. */
    fun onPaintStrokeEnd() {
        if (paintStepEpoch < 0) return
        val mode = paintStrokeMode ?: return
        paintStrokeMode = null
        Napier.i(tag = TAG, message = "onPaintStrokeEnd(mode=$mode)")
        scope.launch(stepDispatcher, start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            paintLock.withLock {
                // Under the lock: every step of the stroke has been answered.
                if (paintStepCount > 0) Napier.i(tag = TAG, message = "PK_TIMING paintStroke steps=$paintStepCount engineAvgMs=${paintStepUs / paintStepCount / 1000.0} nativeAvgMs=${paintNativeUs / paintStepCount / 1000.0}")
                paintStepUs = 0
                paintNativeUs = 0
                paintStepCount = 0
                val session = paintSession ?: return@withLock
                paintStrokeChanged = false
                val summary = withContext(stepDispatcher) { if (session.endStroke(mode)) session.summary() else null }
                if (summary != null) scope.launch {
                    // A new step ends the Undo of an earlier Clear's toast (its step is not the last any more).
                    if (internal.toastUndo is ToastUndo.PaintCleared) update { it.copy(toast = null, toastUndo = null) }
                    paintUi { it.copy(summary = summary) }
                }
            }
        }
    }

    /**
     * The canvas took the stroke back (AC12 stray dab, pointer cancel): the engine returns to the paint before the stroke. The page restores
     * the chunks the stroke replaced by itself (it kept them) and ignores the renders of the cancelled steps, so nothing is sent to it and the
     * editor state is not touched; the engine's render of the restore is dropped. A stroke whose steps all missed the model changed nothing:
     * no engine call at all.
     */
    fun onPaintStrokeCancel() {
        Napier.i(tag = TAG, message = "onPaintStrokeCancel")
        val epoch = paintStepEpoch
        if (epoch < 0) return
        val mode = paintStrokeMode ?: return
        paintStrokeMode = null
        scope.launch(stepDispatcher, start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            paintLock.withLock {
                val session = paintSession ?: return@withLock
                val start = kotlin.time.TimeSource.Monotonic.markNow()
                val changed = paintStrokeChanged
                paintStrokeChanged = false
                if (changed) withContext(stepDispatcher) { session.revertStroke(mode) }
                paintStepUs = 0
                paintNativeUs = 0
                paintStepCount = 0
                Napier.i(tag = TAG, message = "PK_TIMING paintCancel kotlin ${start.elapsedNow().inWholeMicroseconds / 1000.0} ms engineRestore=$changed")
            }
        }
    }

    /** The canvas confirmed every render up to [id] (it has drawn them): they are not kept any longer. */
    fun onPaintApplied(id: Int) {
        if (internal.paintRenders.none { it.id <= id }) return
        update { s -> s.copy(paintRenders = s.paintRenders.filter { it.id > id }) }
    }

    /** The canvas saw a pen (pointer type "pen") touch or hover (AC31): pen mode from now on, and from the start next time. */
    fun onPenDetected() {
        Napier.i(tag = TAG, message = "onPenDetected")
        if (internal.paint == null) return
        preferences.penUsed = true
        paintUi { if (it.penMode) it else it.copy(penMode = true) }
    }

    /** The canvas saw a mouse or trackpad (mac spec AC11). It never changes pen mode (AC12). */
    fun onMouseDetected() {
        Napier.i(tag = TAG, message = "onMouseDetected")
        update { it.copy(mouseUsed = true) }
    }

    /** A canvas page that restarted starts empty: the workspace (or preview) gets a new epoch and all of the session's paint again. */
    private fun resyncPaintCanvas() {
        update { it.copy(paintRenders = emptyList(), paintPreviews = emptyMap()) }
        val ui = internal.paint ?: return
        if (ui.preparing) return
        val epoch = ++paintEpochCounter
        paintStepEpoch = epoch
        paintUi { it.copy(epoch = epoch) }
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            paintLock.withLock {
                val session = paintSession ?: return@withLock
                addRender(bytes = withContext(ioDispatcher) { session.renderAll() }, epoch = epoch)
            }
        }
    }

    /** AC26: Orca's `has_support` is false for [obj]: support off (object override wins over the project) and no forced support layers. */
    private fun supportOff(s: Internal, obj: ProjectObject): Boolean {
        fun value(key: String) = obj.overrides[key] ?: s.resolved?.print?.get(key)
        val enabled = value("enable_support")?.let { it == "1" || it.equals("true", ignoreCase = true) } == true
        val enforced = (value("enforce_support_layers")?.toIntOrNull() ?: 0) > 0
        return !enabled && !enforced
    }

    /** AC27: the banner's button opens the choice. */
    fun onPaintEnableSupportClicked() {
        Napier.i(tag = TAG, message = "onPaintEnableSupportClicked")
        val ui = internal.paint ?: return
        if (ui.preparing || renderPaintWarning(internal) == null) return
        paintUi { it.copy(choiceOpen = true) }
    }

    /** AC27, AC28: "This object" ([project] false: the object override `enable_support` = 1, a clone group shares it) or "Whole project" (the project's print settings). */
    fun onPaintEnableSupportPicked(project: Boolean) {
        Napier.i(tag = TAG, message = "onPaintEnableSupportPicked(project=$project)")
        val ui = internal.paint
        val objectId = if (ui != null) ui.objectId.takeIf { ui.choiceOpen } else internal.supportChoiceFor
        val obj = plateObjects().firstOrNull { it.id == objectId } ?: return
        if (ui != null) paintUi { it.copy(choiceOpen = false) } else update { it.copy(supportChoiceFor = null) }
        if (project) {
            setProjectPrintValue(key = "enable_support", value = "1")
            showToast(Strings.Paint.SUPPORT_TURNED_ON_PROJECT)
        } else {
            applyOverrides(mapOf(obj.id to (obj.overrides + ("enable_support" to "1"))))
            showToast(Strings.Paint.supportTurnedOn(obj.name))
        }
    }

    fun onPaintEnableSupportDismissed() {
        Napier.i(tag = TAG, message = "onPaintEnableSupportDismissed")
        if (internal.paint != null) paintUi { it.copy(choiceOpen = false) } else update { it.copy(supportChoiceFor = null) }
    }

    /** AC28: the plate warning's button (above the Slice button) and the result warning's button open the same choice as the workspace. */
    fun onEnableSupportWarningClicked() {
        Napier.i(tag = TAG, message = "onEnableSupportWarningClicked")
        val obj = paintedSupportOffObject(internal) ?: return
        update { it.copy(supportChoiceFor = obj.id) }
    }

    /** The paint file [ref] has at least one enforcer (paint files are immutable, so the answer is cached). */
    private fun hasEnforcers(projectId: String, ref: String): Boolean = enforcerCache.getOrPut("$projectId/$ref") {
        paintStorage.header(projectId = projectId, relative = ref)?.has(1) == true
    }

    /** AC28: the first object of the plate that has support paint (an enforcer) while support is off for it, null when none. */
    private fun paintedSupportOffObject(s: Internal): ProjectObject? {
        val projectId = s.project?.id ?: return null
        return plateObjects(s).firstOrNull { o ->
            val refs = listOfNotNull(o.supportPaint) + o.parts.mapNotNull { it.supportPaint }
            refs.any { hasEnforcers(projectId, it) } && supportOff(s, o)
        }
    }

    private fun renderPaintWarning(s: Internal): PaintWarningState? {
        val ui = s.paint ?: return null
        val obj = plateObjects(s).firstOrNull { it.id == ui.objectId } ?: return null
        if (ui.mode != PaintMode.Supports || ui.preparing || !ui.summary.has(PaintMode.Supports, 1) || !supportOff(s, obj)) return null
        return PaintWarningState(text = Strings.Paint.SUPPORT_OFF_WARNING, actionLabel = Strings.Paint.ENABLE_SUPPORT)
    }

    private fun renderPaint(s: Internal): PaintState? {
        val ui = s.paint ?: return null
        val obj = plateObjects(s).firstOrNull { it.id == ui.objectId } ?: return null
        val summary = ui.summary
        val mode = ui.mode
        val warning = renderPaintWarning(s)
        val supports = mode == PaintMode.Supports
        val color = mode == PaintMode.Color
        val brush = ui.brushes[mode] ?: PaintBrush.Erase
        val painted = summary.hasAnyPaint
        val slotCount = slotCount(s)
        fun brushOption(id: PaintBrush, label: String, swatch: PaintSwatch) = PaintBrushOption(id = id, label = label, swatch = swatch, selected = brush == id)
        fun row(label: String, swatch: PaintSwatch, rowMode: PaintMode, state: Int) = PaintLegendRow(
            label = label,
            swatch = swatch,
            value = if (summary.has(rowMode, state)) Strings.Paint.LEGEND_PAINTED else Strings.Paint.LEGEND_NONE,
            dimmed = rowMode != mode,
        )
        return PaintState(
            title = Strings.Paint.TITLE,
            subtitle = obj.name,
            cancelLabel = Strings.Paint.CANCEL,
            doneLabel = Strings.Paint.DONE,
            doneEnabled = !ui.preparing && !ui.saving,
            preparing = ui.preparing,
            preparingText = Strings.Paint.PREPARING,
            hint = when {
                warning != null || s.toast != null -> null
                ui.tool != PaintTool.Fill && painted -> null
                color && slotCount == 1 -> Strings.Paint.HINT_ADD_COLOR
                s.mouseUsed -> if (ui.tool == PaintTool.Fill) Strings.Paint.HINT_FILL_MOUSE else Strings.Paint.HINT_MOUSE
                ui.tool == PaintTool.Fill && ui.penMode -> if (copyForIos) Strings.Paint.HINT_FILL_PENCIL else Strings.Paint.HINT_FILL_PEN
                ui.tool == PaintTool.Fill -> Strings.Paint.HINT_FILL
                ui.penMode -> if (copyForIos) Strings.Paint.HINT_PENCIL else Strings.Paint.HINT_PEN
                else -> Strings.Paint.HINT
            },
            warning = warning,
            modes = listOf(
                PaintModeOption(PaintMode.Supports, Strings.Paint.MODE_SUPPORTS, selected = supports),
                PaintModeOption(PaintMode.Seam, Strings.Paint.MODE_SEAM, selected = mode == PaintMode.Seam),
                PaintModeOption(PaintMode.Color, Strings.Paint.MODE_COLOR, selected = color),
            ),
            clearAccessibilityLabel = when (mode) {
                PaintMode.Supports -> Strings.Paint.CLEAR_SUPPORT_A11Y
                PaintMode.Seam -> Strings.Paint.CLEAR_SEAM_A11Y
                PaintMode.Color -> Strings.Paint.CLEAR_COLOR_A11Y
            },
            clearEnabled = !ui.preparing && summary.hasPaint(mode),
            slotRow = if (color) renderSlotRow(s, ui, obj) else null,
            addSlotSheet = if (color) renderAddSlotSheet(s, ui) else null,
            brushes = if (color) {
                emptyList()
            } else if (supports) {
                listOf(
                    brushOption(PaintBrush.AddSupport, Strings.Paint.BRUSH_ADD_SUPPORT, PaintSwatch.Add),
                    brushOption(PaintBrush.BlockSupport, Strings.Paint.BRUSH_BLOCK_SUPPORT, PaintSwatch.Block),
                    brushOption(PaintBrush.Erase, Strings.Paint.BRUSH_ERASE, PaintSwatch.Erase),
                )
            } else {
                listOf(
                    brushOption(PaintBrush.SeamHere, Strings.Paint.BRUSH_SEAM_HERE, PaintSwatch.Seam),
                    brushOption(PaintBrush.NoSeam, Strings.Paint.BRUSH_NO_SEAM, PaintSwatch.NoSeam),
                    brushOption(PaintBrush.Erase, Strings.Paint.BRUSH_ERASE, PaintSwatch.Erase),
                )
            },
            tools = listOf(
                PaintToolOption(PaintTool.Brush, Strings.Paint.TOOL_BRUSH, selected = ui.tool == PaintTool.Brush),
                PaintToolOption(PaintTool.Fill, Strings.Paint.TOOL_FILL, selected = ui.tool == PaintTool.Fill),
            ),
            fillSelected = ui.tool == PaintTool.Fill,
            fillAngleDeg = ui.fillAngleDeg,
            fillAngleMinDeg = PAINT_FILL_ANGLE_MIN_DEG,
            fillAngleMaxDeg = PAINT_FILL_ANGLE_MAX_DEG,
            fillAngleLabel = Strings.Paint.fillAngleLabel(ui.fillAngleDeg),
            sliderLabel = if (ui.tool == PaintTool.Fill) Strings.Paint.FILL_ANGLE_LABEL else Strings.Paint.SIZE_LABEL,
            sizeMm = ui.sizeMm,
            sizeMinMm = PAINT_BRUSH_MIN_MM,
            sizeMaxMm = PAINT_BRUSH_MAX_MM,
            sizeLabel = Strings.Paint.sizeLabel(ui.sizeMm),
            undoEnabled = !ui.preparing && summary.canUndo,
            undoAccessibilityLabel = Strings.Paint.UNDO_A11Y,
            fingerToggle = if (ui.penMode) PaintFingerToggleState(label = Strings.Paint.FINGER_TOGGLE, on = ui.fingerPaints) else null,
            legend = if (color) {
                colorLegend(s, obj, summary)
            } else {
                listOf(
                    row(Strings.Paint.BRUSH_ADD_SUPPORT, PaintSwatch.Add, PaintMode.Supports, 1),
                    row(Strings.Paint.BRUSH_BLOCK_SUPPORT, PaintSwatch.Block, PaintMode.Supports, 2),
                    row(Strings.Paint.BRUSH_SEAM_HERE, PaintSwatch.Seam, PaintMode.Seam, 1),
                    row(Strings.Paint.BRUSH_NO_SEAM, PaintSwatch.NoSeam, PaintMode.Seam, 2),
                )
            },
            legendTitle = Strings.Paint.LEGEND_TITLE,
            enableSupportChoice = EnableSupportChoiceState(
                title = Strings.Paint.ENABLE_SUPPORT_TITLE,
                objectLabel = Strings.Paint.ENABLE_FOR_OBJECT,
                projectLabel = Strings.Paint.ENABLE_FOR_PROJECT,
                cancelLabel = Strings.Paint.CANCEL,
            ).takeIf { ui.choiceOpen },
        )
    }

    /** AC3 to AC5, AC8, AC11: the slot row. */
    private fun renderSlotRow(s: Internal, ui: PaintUi, obj: ProjectObject): PaintSlotRowState {
        val count = slotCount(s)
        val part = partSlot(s, obj)
        val brush = colorBrushOf(s, ui, obj)
        val free = isFree()
        val swatches = (0 until count).map { i ->
            val color = slotColor(s, i)
            val name = slotName(s, i)
            val isPart = part == i
            PaintSlotSwatch(
                slot = i + 1,
                number = "${i + 1}",
                color = color,
                darkNumber = isLightArgb(color),
                partTag = Strings.Paint.SLOT_PART_TAG.takeIf { isPart },
                selected = brush == i + 1,
                locked = slotLocked(s, obj, i),
                accessibilityLabel = Strings.Paint.slotA11y(n = i + 1, name = name, part = isPart),
            )
        }
        val slots = slotsOf(s)
        val canAdd = slots != null && slots.canAdd && !slots.fixed
        val line = when {
            brush == 0 -> PaintSlotLine(text = Strings.Paint.ERASE_LINE, dotColor = null)
            count == 1 -> PaintSlotLine(text = Strings.Paint.ONE_SLOT_LINE, dotColor = null)
            free && part == brush - 1 -> PaintSlotLine(text = Strings.Paint.freeSlotLine(brush), dotColor = slotColor(s, brush - 1))
            else -> PaintSlotLine(text = Strings.Paint.slotLine(n = brush, name = slotName(s, brush - 1), part = part == brush - 1), dotColor = slotColor(s, brush - 1))
        }
        return PaintSlotRowState(
            accessibilityLabel = Strings.Paint.SLOT_ROW_A11Y,
            swatches = swatches,
            erase = PaintEraseOption(selected = brush == 0, accessibilityLabel = Strings.Paint.ERASE_COLOR_A11Y),
            add = if (canAdd) {
                PaintAddSlotButton(wide = count == 1, label = if (count == 1) Strings.Paint.ADD_COLOR else Strings.Paint.ADD_SLOT_A11Y, pro = free, proLabel = Strings.Pro.BADGE)
            } else {
                null
            },
            scrolls = count > PAINT_SLOT_ROW_WRAP_MAX,
            line = line,
        )
    }

    /** AC9: the Add slot sheet over the Filaments tab's list pieces. */
    private fun renderAddSlotSheet(s: Internal, ui: PaintUi): PaintAddSlotSheetState? {
        val sheet = ui.addSheet ?: return null
        val pieces = filaments.listPieces(query = sheet.query, typeChip = sheet.typeChip)
        return PaintAddSlotSheetState(
            title = Strings.Paint.addSlotTitle(slotCount(s) + 1),
            subtitle = Strings.Paint.ADD_SLOT_SUBTITLE,
            cancelLabel = Strings.CANCEL,
            search = pieces.search,
            typeChips = pieces.typeChips,
            sections = pieces.sections,
            empty = pieces.empty,
        )
    }

    /** AC15: Color's "ON THIS MODEL": the part slot row, then one row per painted slot (the live session's paint). */
    private fun colorLegend(s: Internal, obj: ProjectObject, summary: PaintSummary): List<PaintLegendRow> {
        val part = partSlot(s, obj)
        val painted = (1..PaintSession.COLOR_STATES).filter { summary.has(PaintMode.Color, it) }.map { it - 1 }
        fun row(slot: Int, value: String) = PaintLegendRow(
            label = Strings.Paint.legendSlot(n = slot + 1, name = slotName(s, slot)),
            swatch = PaintSwatch.Erase,
            value = value,
            dimmed = false,
            color = slotColor(s, slot),
        )
        return listOfNotNull(part?.let { row(it, if (it in painted) Strings.Paint.LEGEND_PART_COLOR_PAINTED else Strings.Paint.LEGEND_PART_COLOR) }) +
            painted.filter { it != part }.map { row(it, Strings.Paint.LEGEND_PAINTED) }
    }

    /** Colour paint (AC13, AC14): slot colours for the canvas while the workspace is open or an object carries colour paint. */
    private fun paintPalette(s: Internal): List<Long> =
        if (s.project == null || (s.paint == null && plateObjects(s).none { it.hasColorPaint })) emptyList() else (0 until slotCount(s)).map { slotColor(s, it) }

    /** The canvas side of the workspace of [selected] (null = closed). */
    private fun renderCanvasPaint(s: Internal, selected: ProjectObject?): CanvasPaint? {
        val ui = s.paint ?: return null
        if (selected == null || selected.id != ui.objectId) return null
        return CanvasPaint(
            objectId = ui.objectId,
            ready = !ui.preparing,
            epoch = ui.epoch,
            mode = ui.mode,
            brush = if (ui.mode == PaintMode.Color) PaintBrush.Erase else ui.brushes.getValue(ui.mode),
            brushState = if (ui.mode == PaintMode.Color) colorBrushOf(s, ui, selected) else ui.brushes.getValue(ui.mode).state,
            sizeMm = ui.sizeMm,
            fill = ui.tool == PaintTool.Fill,
            fillAngleDeg = ui.fillAngleDeg,
            penMode = ui.penMode,
            fingerPaints = ui.fingerPaints || !ui.penMode,
        )
    }

    /**
     * The paint files [o] shows on the plate, as the key of its preview: changes with every Done, undo and copy. The selected object shows all modes,
     * the others colour; with colour paint only both keys are the same, so selecting keeps the preview (no new render, no blink).
     */
    private fun paintPreviewKey(o: ProjectObject, selected: Boolean): String {
        val targets = paintTargets(o)
        val full = selected && targets.any { it.supportPaint != null || it.seamPaint != null }
        return targets.joinToString(",") { if (full) "${it.supportPaint}|${it.seamPaint}|${it.colorPaint}" else "${it.colorPaint}" }
    }

    /** A preview [key] for [o] that may stay on screen while the wanted one renders: the other selection state's (it shows the same colour paint). */
    private fun previewShowable(o: ProjectObject, key: String, selected: Boolean): Boolean =
        key == paintPreviewKey(o, selected) || (o.hasColorPaint && key == paintPreviewKey(o, !selected))

    /** The plate (models, paint, prime tower) is on screen: editing, and while slicing (it stays until the toolpaths replace it). */
    private fun platePhase(phase: Phase): Boolean = phase == Phase.Edit || phase is Phase.Slicing

    private fun previewWanted(o: ProjectObject, selected: Boolean): Boolean = if (selected) o.hasPaint else o.hasColorPaint

    /**
     * AC30: the selected object's paint on the plate (both modes), none while the workspace is open. The engine makes the geometry
     * (`pk_paint_preview`) on IO the first time a paint state is shown; until it arrives the canvas shows the object unpainted.
     */
    private fun renderCanvasPaintPreview(s: Internal, selected: ProjectObject?): CanvasPaintPreview? {
        if (s.paint != null || selected == null || !selected.hasPaint || !platePhase(s.phase)) return null
        val preview = s.paintPreviews[selected.id] ?: return null
        return if (previewShowable(selected, preview.key, selected = true)) CanvasPaintPreview(objectId = preview.objectId, epoch = preview.epoch) else null
    }

    /** Color-painting AC14: the colour paint of every other object on the plate (it is what prints). */
    private fun renderCanvasPaintPreviews(s: Internal, selected: ProjectObject?): List<CanvasPaintPreview> {
        if (s.paint != null || !platePhase(s.phase)) return emptyList()
        return plateObjects(s).filter { it.id != selected?.id && it.hasColorPaint }.mapNotNull { o ->
            val preview = s.paintPreviews[o.id] ?: return@mapNotNull null
            if (previewShowable(o, preview.key, selected = false)) CanvasPaintPreview(objectId = preview.objectId, epoch = preview.epoch) else null
        }
    }

    /** After every state change: an object shows paint on the plate that the engine has not rendered yet (AC30, AC14) -> render it. */
    private fun ensurePaintPreview() {
        val s = internal
        if (s.paint != null || !platePhase(s.phase)) return
        for (o in plateObjects(s)) {
            val isSelected = o.id == s.session.selectedId
            if (!previewWanted(o, isSelected)) continue
            val key = paintPreviewKey(o, isSelected)
            if (s.paintPreviews[o.id]?.key == key) continue
            requestPaintPreview(selected = o, key = key, full = isSelected)
        }
    }

    private fun requestPaintPreview(selected: ProjectObject, key: String, full: Boolean) {
        val bridge = paintBridge ?: return
        val projectId = internal.project?.id ?: return
        val request = "${selected.id}|$key"
        if (!paintPreviewRequested.add(request)) return
        scope.launch {
            val renders = withContext(ioDispatcher) {
                runCatching {
                    paintTargets(selected).map { t ->
                        bridge.paintPreview(
                            meshPath = repository.filePath(id = projectId, relative = t.meshFile),
                            part = selected.parts.isNotEmpty(),
                            supportPath = if (full) t.supportPaint?.let { repository.filePath(id = projectId, relative = it) } else null,
                            seamPath = if (full) t.seamPaint?.let { repository.filePath(id = projectId, relative = it) } else null,
                            colorPath = t.colorPaint?.let { repository.filePath(id = projectId, relative = it) },
                        )
                    }
                }.onFailure { e -> Napier.w(tag = TAG, message = "Paint preview of ${selected.id} threw", throwable = e) }.getOrNull()
            }
            if (!paintPreviewRequested.remove(request)) return@launch
            // The epoch is taken after the engine answered, so epochs grow in the order the renders reach the page (the canvas drops older ones).
            val epoch = ++paintEpochCounter
            Napier.i(tag = TAG, message = "Paint preview of ${selected.id}: epoch $epoch, full=$full, ${renders?.count { it.ok } ?: 0}/${renders?.size ?: 0} renders ok, ${renders?.sumOf { it.bytes.size } ?: 0} bytes")
            renders?.forEachIndexed { i, call ->
                if (call.ok) addRender(bytes = call.bytes, epoch = epoch, meshOffset = i)
                else Napier.w(tag = TAG, message = "Paint preview of ${selected.id} failed: ${call.error}")
            }
            update { it.copy(paintPreviews = it.paintPreviews + (selected.id to PaintPreviewUi(objectId = selected.id, key = key, epoch = epoch))) }
        }
    }

    private fun parseNumber(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

    // ---- Project menu (AC21) -------------------------------------------------------------------

    fun onProjectMenuAction(action: ProjectAction) {
        Napier.i(tag = TAG, message = "onProjectMenuAction(action=$action)")
        val project = internal.project ?: return
        when (action) {
            ProjectAction.Rename -> update { it.copy(renameText = project.name) }
            ProjectAction.Duplicate -> scope.launch {
                flushPlate()
                // Loader only when it takes noticeably long (projects edge case).
                var loader = false
                val loaderJob = launch {
                    delay(LOADER_DELAY)
                    loader = true
                    update { it.copy(importing = true, loader = BlockingLoaderState.duplicating) }
                }
                val copy = withContext(ioDispatcher) { runCatching { repository.duplicate(project.id) } }
                loaderJob.cancel()
                if (loader) update { it.copy(importing = false) }
                copy.fold(
                    onSuccess = { c ->
                        Napier.i(tag = TAG, message = "Project ${project.id} duplicated as ${c?.id}")
                        if (c != null) showToast(Strings.duplicatedAs(c.name))
                    },
                    onFailure = { e ->
                        Napier.w(tag = TAG, message = "Duplicating project ${project.id} failed", throwable = e)
                        update { it.copy(dialog = dialog(Strings.DUPLICATE_FAILED_TITLE, e.message.orEmpty())) }
                    },
                )
            }
            ProjectAction.Export, ProjectAction.Share -> {
                update { it.copy(importing = true, loader = BlockingLoaderState.export3mf) }
                scope.launch {
                    val result = withContext(ioDispatcher) {
                        runCatching { export3mf(repository = repository, threeMf = threeMf, profiles = profiles, project = project, dir = "$workDir/share-3mf") }
                    }
                    result.fold(
                        onSuccess = { share ->
                            Napier.i(tag = TAG, message = "3MF exported for project ${project.id} (${action.name})")
                            update { it.copy(importing = false, share = share) }
                        },
                        onFailure = { e ->
                            Napier.w(tag = TAG, message = "3MF export of project ${project.id} failed", throwable = e)
                            update { it.copy(importing = false, dialog = dialog(Strings.EXPORT_FAILED_TITLE, Strings.EXPORT_FAILED_MESSAGE)) }
                        },
                    )
                }
            }
            ProjectAction.Open, ProjectAction.Delete, ProjectAction.Select -> Unit
        }
    }

    fun onRenameTextChanged(text: String) {
        if (internal.renameText != null) update { it.copy(renameText = text.take(MAX_PROJECT_NAME)) }
    }

    fun onRenameConfirmed() {
        Napier.i(tag = TAG, message = "onRenameConfirmed")
        val project = internal.project ?: return
        val name = internal.renameText?.trim()?.take(MAX_PROJECT_NAME)?.ifEmpty { null } ?: return
        update { it.copy(renameText = null) }
        scope.launch {
            val renamed = withContext(ioDispatcher) { repository.rename(id = project.id, name = name) }
            Napier.i(tag = TAG, message = "Project ${project.id} renamed (${if (renamed != null) "ok" else "not found"})")
            if (renamed != null) update { it.copy(project = renamed.withPlateOf(it.project)) }
        }
    }

    fun onRenameDismissed() {
        Napier.i(tag = TAG, message = "onRenameDismissed")
        update { it.copy(renameText = null) }
    }

    fun onToastExpired() {
        Napier.i(tag = TAG, message = "onToastExpired")
        val wasDelete = internal.toastUndo is ToastUndo.Delete
        update { it.copy(toast = null, toastUndo = null) }
        if (wasDelete) collectMeshes()
        toastQueue.removeFirstOrNull()?.let { showToast(it) }
    }


    private fun showToast(message: String) = update { it.copy(toast = ToastState(message = message, actionLabel = null, id = ++toastCounter), toastUndo = null) }

    fun onCancelClicked() {
        Napier.i(tag = TAG, message = "onCancelClicked")
        cancelSlice()
    }

    /**
     * tablet-layout AC1: the UI reports its window size (dp / pt) on first layout and on every change. The layout derives from the width;
     * the width itself feeds the canvas insets of the sidebar. Logged only when the layout or the 100 dp width bucket changes.
     */
    fun onWindowSizeChanged(widthDp: Int, heightDp: Int) {
        val layout = de.crysxd.pocketknife.core.WindowLayout.of(widthDp = widthDp)
        if (layout == internal.layout && widthDp == internal.widthDp) return
        if (layout != internal.layout || widthDp / SIZE_LOG_BUCKET != internal.widthDp / SIZE_LOG_BUCKET) {
            Napier.i(tag = TAG, message = "onWindowSizeChanged(width=$widthDp, height=$heightDp, layout=$layout)")
        }
        val sidebarWidth = sidebarSize.setWindowWidth(widthDp)
        update { withSidebarReframe(before = it, after = it.copy(layout = layout, widthDp = widthDp, sidebarWidthDp = sidebarWidth)) }
    }

    /** tablet-layout AC16: hides / shows the sidebar (Expanded); the camera re-centres on the free area. */
    fun onSidebarToggleClicked() {
        Napier.i(tag = TAG, message = "onSidebarToggleClicked")
        if (internal.layout != de.crysxd.pocketknife.core.WindowLayout.Expanded || internal.inWorkspace) return
        // Chip navigation AC14: hiding the sidebar closes a chip's content: the canvas is what was asked for.
        update { withSidebarReframe(before = it, after = it.copy(sidebarHidden = !it.sidebarHidden, sheet = if (it.sidebarHidden) it.sheet else null)) }
    }

    /** True while the sidebar covers the left of the window (Expanded, not hidden, not in lay on face). */
    private fun Internal.sidebarShown() = layout == de.crysxd.pocketknife.core.WindowLayout.Expanded && !sidebarHidden && !inWorkspace

    /** The sidebar appeared / disappeared in the edit state: ask the canvas to re-centre the selected model or the plate in the free area. */
    private fun withSidebarReframe(before: Internal, after: Internal): Internal {
        val inPreview = after.phase is Phase.Preview
        val moved = before.sidebarShown() != after.sidebarShown()
        if (!moved || (after.phase != Phase.Edit && !inPreview) || after.inWorkspace) return after
        return reframed(after)
    }

    /** The canvas centres the selected model (else the plate) in the free area again. */
    private fun reframed(after: Internal): Internal {
        val inPreview = after.phase is Phase.Preview
        return after.copy(
            // tablet-layout AC14: in the preview the plate is re-framed (no selection).
            focusObjectId = if (inPreview || after.selectionQuiet) null else after.session.selectedId, focusIfNeeded = false, focusReframe = false, focusPending = null,
            focusRequestId = after.focusRequestId + 1,
        )
    }

    /** tablet-layout AC25: a resize ended: the insets follow and the plate is centred again. */
    private fun onSidebarWidthSettled(width: Int) = update {
        val next = it.copy(sidebarWidthDp = width)
        if (width == it.sidebarWidthDp || !next.sidebarShown() || (next.phase != Phase.Edit && next.phase !is Phase.Preview)) next else reframed(next)
    }

    fun onTabClicked(tab: Tab) {
        Napier.i(tag = TAG, message = "onTabClicked(tab=$tab)")
        // Chip navigation AC8, AC15: without a printer only the Printer chip works; the others say why.
        if (tab != Tab.Slice && tab != Tab.Printer && noPrinter()) {
            Napier.i(tag = TAG, message = "onTabClicked: no printer, tab ignored")
            showToast(Strings.NavBar.ADD_PRINTER_TOAST)
            return
        }
        if (internal.phase is Phase.Slicing) {
            if (tab == Tab.Slice) return // AC9: the active tab does nothing
            cancelSlice()
        }
        update {
            // AC8: opening a sheet from the tab bar closes the Arrange sheet first.
            val closed = if (tab == Tab.Slice) it else it.copy(session = ArrangeSession(), towerSelected = false)
            when {
                // Reselecting Slice while the Arrange sheet is open closes it (= Done).
                tab == Tab.Slice -> it.copy(sheet = null, session = if (it.inWorkspace) it.session else ArrangeSession(), towerSelected = false)
                // AC3, AC12: tapping the open chip closes its content. AC14: a hidden sidebar stays hidden, the content is a card at the chips.
                it.sheet == tab -> closed.copy(sheet = null)
                else -> closed.copy(sheet = tab, sheetExpanded = true) // sheets open full height
            }
        }
    }

    /** Cube button: shows / hides the camera view chips. */
    fun onViewsToggled() {
        Napier.i(tag = TAG, message = "onViewsToggled")
        update { it.copy(viewsOpen = !it.viewsOpen) }
    }

    fun onViewPicked(view: CameraView) {
        Napier.i(tag = TAG, message = "onViewPicked(view=$view)")
        update { it.copy(viewsOpen = false, cameraRequest = CameraRequest(view = view, id = (it.cameraRequest?.id ?: 0) + 1)) }
    }

    /** AC24: banner button; the stale result is dropped and the same project is sliced again. */
    fun onSliceAgainClicked() {
        Napier.i(tag = TAG, message = "onSliceAgainClicked")
        val preview = internal.phase as? Phase.Preview ?: return
        if (!preview.stale) return
        revealJob?.cancel()
        discardPreviewFiles()
        update { it.copy(phase = Phase.Edit) }
        onSliceClicked()
    }

    private fun noPrinter(): Boolean = printers.state.value.let { it.loaded && it.rows.isEmpty() }

    /** Reactions to the printer list (select, editor Done, reset, delete); the project follows the printer the user picked (AC1, AC21). False = not applied. */
    private suspend fun onPrinterEvent(event: PrinterEvent): Boolean = when (event) {
        is PrinterEvent.Selected ->
            applyProfiles(printerId = event.id, filamentId = null, printId = null, edited = false, reason = StaleReason.Printer, plan = ChangePlan(carry = mapOf(ChangeKind.Printer to event.carry)))
        // The sheet stays open after a pick, so the nozzle / plate cards of the new printer are right there.
        is PrinterEvent.Edited -> {
            if (event.fromGcodeError) update { it.copy(sheet = null) }
            if (event.id == internal.resolved?.printerId) {
                applyProfiles(printerId = event.id, filamentId = null, printId = null, edited = true, reason = StaleReason.Printer, plan = ChangePlan(updates = mapOf(ChangeKind.Printer to event.update)))
            } else {
                // Values for a printer the project does not use cannot be applied; a reset of another printer has nothing to do.
                event.update !is ChangesUpdate.Set
            }
        }
        is PrinterEvent.ProjectOnlySaved -> if (event.oldId == internal.resolved?.printerId) {
            applyProfiles(printerId = event.id, filamentId = null, printId = null, edited = true, reason = StaleReason.Printer, plan = ChangePlan(carry = mapOf(ChangeKind.Printer to Carry.Keep)))
        } else {
            true
        }
        is PrinterEvent.PlateChosen -> { choosePlateType(event.plate); true }
        // Nozzle and plate AC9: the card re-based the project's printer; the project follows like after the Process sheet switch (AC3).
        is PrinterEvent.NozzleSwitched -> if (event.printerId == internal.resolved?.printerId) {
            applyProfiles(printerId = event.printerId, filamentId = null, printId = null, edited = true, reason = StaleReason.Printer)
        } else {
            true
        }
        is PrinterEvent.Removed -> if (event.id == internal.resolved?.printerId) {
            val replacement = event.replacementId
            if (replacement != null) {
                applyProfiles(printerId = replacement, filamentId = null, printId = null, edited = false, reason = StaleReason.Printer, plan = ChangePlan(carry = mapOf(ChangeKind.Printer to Carry.Discard)))
            } else {
                update { it.copy(resolved = null, entries = null, draft = null) }
                true
            }
        } else {
            true
        }
    }

    /**
     * Nozzle and plate AC12/AC13: [plate] becomes the project's plate type. Only plates without their own bed type go stale (their kept
     * result is dropped, a shown one goes back to the edit state); a running slice of such a plate is cancelled.
     */
    private fun choosePlateType(plate: String) {
        val project = internal.project ?: return
        val next = ProjectPlateType.normalize(plate) ?: return
        if (project.plateType == next) return
        Napier.i(tag = TAG, message = "Project plate type set")
        val following = project.plates.filter { it.settings[PlateSettings.BED_TYPE].isNullOrBlank() }
        if (internal.phase is Phase.Slicing && (internal.sliceAll != null || project.plate in following)) cancelSlice()
        update { it.copy(project = it.project?.copy(plateType = next)) }
        following.forEach { discardResultOf(it.id) }
        plateChanged()
    }

    /** Reactions to the filament list (pick, editor Done, reset, delete); the project follows (AC3, AC6, AC9). False = not applied. */
    private suspend fun onFilamentEvent(event: FilamentEvent): Boolean {
        val applied = applyFilamentEvent(event)
        if (applied) rememberToolSlots(event)
        return applied
    }

    /** Multi-color AC56: the slots the user sets up on a tool changer are kept for the next new project on it. */
    private suspend fun rememberToolSlots(event: FilamentEvent) {
        when (event) {
            is FilamentEvent.Selected, is FilamentEvent.SlotAdded, is FilamentEvent.SlotRemoved, FilamentEvent.SlotRemoveUndone, is FilamentEvent.SlotMoved,
            is FilamentEvent.SlotColor, is FilamentEvent.SlotColorReset, is FilamentEvent.Edited, is FilamentEvent.ProjectOnlySaved, is FilamentEvent.Deleted -> Unit
            else -> return
        }
        val resolved = internal.resolved ?: return
        val tools = toolCount(resolved) ?: return
        val slots = ToolSlots(filaments = resolved.filamentIds.take(tools), colors = explicitColors(resolved.filamentIds.size).take(tools))
        withContext(ioDispatcher) {
            runCatching { profiles.rememberToolSlots(printerId = resolved.printerId, slots = slots) }
                .onFailure { Napier.w(tag = TAG, message = "Remembering the tool slots failed", throwable = it) }
        }
    }

    private suspend fun applyFilamentEvent(event: FilamentEvent): Boolean {
        val printerId = internal.resolved?.printerId ?: return false
        val ids = internal.resolved?.filamentIds.orEmpty()
        val current = ids.firstOrNull()
        fun plan(update: ChangesUpdate) = ChangePlan(updates = mapOf(ChangeKind.Filament to update))
        return when (event) {
            is FilamentEvent.Selected -> {
                val slot = internal.activeSlot.coerceIn(0, (internal.resolved?.filamentIds?.size ?: 1) - 1)
                // A colour the user chose for the slot survives the filament change; a colour that was just the old filament's follows the new one.
                val ownColor = slotColorsOf(internal).getOrNull(slot)?.let { stored ->
                    stored != internal.resolved?.filaments?.getOrNull(slot)?.let { FilamentColors.of(it) }
                } == true
                // Multi-color AC2: a picked filament brings its own colour into the slot.
                applyProfiles(
                    printerId = printerId,
                    filamentId = event.id,
                    printId = null,
                    edited = false,
                    reason = StaleReason.Filament,
                    plan = ChangePlan(carry = mapOf(ChangeKind.Filament to event.carry)),
                    filamentSlot = slot,
                ).also { applied ->
                    if (applied && !ownColor) resetSlotColor(slot)
                    if (applied && slot == 0 && !event.keepSheet && (internal.resolved?.filamentIds?.size ?: 1) <= 1) closeSheetAfterPick(applied)
                }
            }
            is FilamentEvent.SlotSelected -> {
                update { it.copy(activeSlot = event.index.coerceIn(0, (it.resolved?.filamentIds?.size ?: 1) - 1)) }
                true
            }
            is FilamentEvent.SlotAdded -> addSlot(event.id)
            is FilamentEvent.SlotRemoved -> removeSlot(index = event.index, replacement = event.replacement)
            FilamentEvent.SlotRemoveUndone -> undoRemoveSlot()
            is FilamentEvent.SlotMoved -> moveSlot(event.index, event.delta)
            is FilamentEvent.SlotColor -> setSlotColor(event.index, event.argb)
            is FilamentEvent.SlotColorReset -> internal.resolved?.filaments?.getOrNull(event.index)?.let { setSlotColor(event.index, FilamentColors.of(it)) } ?: false
            FilamentEvent.TowerSwitch -> { toggleTower(); true }
            is FilamentEvent.TowerWallType -> { setTowerWallType(event.id); true }
            is FilamentEvent.TowerWidth -> { stepTowerWidth(event.direction); true }
            is FilamentEvent.TowerBrim -> { stepTowerBrim(event.direction); true }
            FilamentEvent.TowerAllSettings -> { openTowerSettings(); true }
            is FilamentEvent.FlushAuto -> { setFlushAuto(event.on); true }
            is FilamentEvent.FlushMultiplier -> { setFlushMultiplier(nozzle = event.nozzle, value = event.value); true }
            is FilamentEvent.FlushCell -> { setFlushCell(nozzle = event.nozzle, from = event.from, to = event.to, raw = event.raw); true }
            is FilamentEvent.Edited -> when {
                // A library filament saved from the list: every slot that uses the preset moves to the new profile.
                event.replacesRef != null && event.replacesRef in ids -> applyProfiles(
                    printerId = printerId,
                    filamentId = event.id,
                    printId = null,
                    edited = true,
                    reason = StaleReason.Filament,
                    plan = plan(event.update),
                    filamentSlot = ids.indexOf(event.replacesRef),
                    replacedFilament = event.replacesRef,
                )
                event.id in ids -> {
                    // The slot the editor was opened for; its changes go to every slot with that filament (multi-color AC8).
                    val slot = (event.slotColor?.index ?: internal.activeSlot).takeIf { ids.getOrNull(it) == event.id } ?: ids.indexOf(event.id)
                    // Only the slot's colour changed: the filament's changes stay as they are.
                    val same = event.slotColor != null && event.update == ChangesUpdate.Set(internal.resolved?.changes?.filamentOf(slot).orEmpty())
                    same || applyProfiles(
                        printerId = printerId,
                        filamentId = null,
                        printId = null,
                        edited = true,
                        reason = StaleReason.Filament,
                        plan = plan(event.update),
                        filamentSlot = slot,
                    )
                }
                else -> event.update !is ChangesUpdate.Set
            }.let { applied -> if (applied && event.slotColor != null) setEditedSlotColor(event.slotColor) else applied }
            is FilamentEvent.ProjectOnlySaved -> if (event.oldId == current) {
                applyProfiles(printerId = printerId, filamentId = event.id, printId = null, edited = true, reason = StaleReason.Filament, plan = ChangePlan(carry = mapOf(ChangeKind.Filament to Carry.Keep)))
            } else {
                true
            }
            is FilamentEvent.Deleted -> if (event.id != current && event.id in internal.resolved?.filamentIds.orEmpty()) {
                // Multi-color: another slot used it; that slot falls back to Generic PLA like the first one does.
                // The deleted filament's changes go with it.
                update { it.copy(resolved = it.resolved?.withChanges(it.resolved.changes.withFilament(slot = ids.indexOf(event.id), values = emptyMap(), filamentIds = ids))) }
                val next = ids.map { if (it == event.id) ProfileRef.formatPreset(Library.SEED_FILAMENT) else it }
                applySlots(filamentIds = next, slotColors = slotColorsOf(internal), order = next.indices.toList(), oldToNew = { it }, active = internal.activeSlot)
            } else if (event.id == current) {
                applyProfiles(
                    printerId = printerId,
                    filamentId = ProfileRef.formatPreset(Library.SEED_FILAMENT),
                    printId = null,
                    edited = true,
                    reason = StaleReason.Filament,
                    plan = ChangePlan(carry = mapOf(ChangeKind.Filament to Carry.Discard)),
                )
            } else {
                true
            }
        }
    }

    // ---- Objects bar, sheet and slot picker (multi-color spec AC10 to AC14) ------------------------------------------------

    /** Debug only (DebugAutomation `proGrant`): the slot picker no longer gates. */
    internal var debugUngated = false

    private fun gate() = if (debugUngated) null else pro?.gate

    /** The parts of a multi-part object (more than one); null = it prints as one part. */
    private fun multiParts(o: ProjectObject): List<ProjectPart>? = o.parts.takeIf { it.size > 1 }

    /** Slot of a one-part object. */
    private fun singleSlot(o: ProjectObject): Int = o.parts.firstOrNull()?.filamentSlot ?: o.filamentSlot

    /** Every part row's key, the object's own for a one-part object. */
    private fun partCount(o: ProjectObject): Int = o.parts.size.coerceAtLeast(1)

    /** The slot's filament profile name; a filament without a library name (imported 3MF) falls back to its material type, "PLA". */
    private fun slotName(s: Internal, slot: Int): String =
        shortProfileName(s.resolved?.names?.filaments?.getOrNull(slot)?.name.orEmpty())
            .ifBlank { s.resolved?.filaments?.getOrNull(slot)?.get("filament_type")?.firstValue()?.uppercase().orEmpty() }

    /** Explicit slot colours: the project's, on the empty plate the scratch set's (multi-color AC54). */
    private fun slotColorsOf(s: Internal): List<Long> = if (s.project != null) s.project.slotColors else s.draft?.slotColors.orEmpty()

    /** Edited flushing volumes of the project, on the empty plate of the scratch set. */
    private fun flushOf(s: Internal): FlushSettings? = if (s.project != null) s.project.flush else s.draft?.flush

    /** Display colour of a slot: the project's explicit colour, else its filament's. */
    private fun slotColor(s: Internal, slot: Int): Long =
        slotColorsOf(s).getOrNull(slot)
            ?: s.resolved?.filaments?.getOrNull(slot)?.let { FilamentColors.of(it) }
            ?: DEFAULT_FILAMENT_COLOR

    private fun slotCount(s: Internal): Int = s.resolved?.filamentIds?.size ?: s.project?.filamentIds?.size ?: 1

    // ---- Validation, gate and result extras (multi-color spec AC19 to AC26, AC44) -------------------------------------------

    /**
     * Slots (0-based) the plate's objects and parts print with, and the slots their colour paint uses (color-painting AC12: painted slots count as
     * used, so a free user's plate with colour paint is a multi-color plate).
     */
    private fun usedSlots(s: Internal, objects: List<ProjectObject> = plateObjects(s)): List<Int> {
        val last = (slotCount(s) - 1).coerceAtLeast(0)
        return objects
            .flatMap { o -> (if (o.parts.isEmpty()) listOf(o.filamentSlot) else o.parts.map { it.filamentSlot }) + paintedSlots(s, o) }
            .map { it.coerceIn(0, last) }
            .distinct()
            .sorted()
    }

    /** Colour paint file [ref]'s painted slots as a mask (bits 1..24), read from its header once (files are immutable). 0 = unreadable / none. */
    private fun colorMask(projectId: String, ref: String): Int = colorMaskCache.getOrPut("$projectId/$ref") {
        paintStorage.header(projectId = projectId, relative = ref)?.takeIf { it.color }?.usedMask?.and(PaintSession.COLOR_SLOTS_MASK) ?: 0
    }

    /** The slots (0-based) [o]'s colour paint uses, from the PKP3 header masks (no engine). */
    private fun paintedSlots(s: Internal, o: ProjectObject): List<Int> {
        if (!o.hasColorPaint) return emptyList()
        val projectId = s.project?.id ?: return emptyList()
        val mask = o.colorPaintFiles.fold(0) { acc, ref -> acc or colorMask(projectId, ref) }
        return (1..PaintSession.COLOR_STATES).filter { (mask shr it) and 1 == 1 }.map { it - 1 }
    }

    /** Color painting AC16: how many colours [o] is painted with: its painted slots other than the part slot. 0 = none. */
    private fun paintedColorCount(s: Internal, o: ProjectObject): Int = paintedSlots(s, o).count { it != partSlot(s, o) }

    /** Free tier (no Pro, no trial); never in tests without a [pro] and not after the debug `proGrant`. */
    private fun isFree(): Boolean = !debugUngated && pro?.state?.value?.tier == de.crysxd.pocketknife.feature.pro.ProTier.Free

    /** AC44: the config of slot 1 alone. */
    private fun ResolvedProfiles.oneColor(): ResolvedProfiles =
        if (filaments.size <= 1) this else copy(filamentIds = filamentIds.take(1), filaments = filaments.take(1), names = names.copy(filaments = names.filaments.take(1)))

    /** AC21: App settings "Allow mixed temperatures" -> the engine's `pk_allow_mix_temp` (Orca `allow_mix_temp`), multi-filament slices only. */
    private fun mixedTemperatureOverrides(slots: Int): Map<String, String> =
        if (slots > 1 && preferences.allowMixedTemperatures) mapOf("pk_allow_mix_temp" to "1") else emptyMap()

    /** Tools of a tool changer (several nozzles, not Bambu), null for every other printer. */
    private fun toolCount(resolved: ResolvedProfiles?): Int? = resolved?.printer?.let { profiles.toolCount(it) }

    /** Orca's validation text -> the cards of the sheet (AC20 to AC23). Orca reports one problem per run. */
    private fun problemsOf(orca: String): List<SliceProblem> {
        val s = internal
        return when {
            orca.contains("nozzle temperatures are incompatible", ignoreCase = true) -> listOf(mixedTemperatureProblem(s))
            orca.contains("prime tower requires", ignoreCase = true) -> listOf(layerProblem(s, orca))
            else -> listOf(SliceProblem(id = "orca", text = orca.ifBlank { Strings.SLICE_FAILED_TITLE }, hint = null, actionLabel = null, fix = null))
        }
    }

    /** AC20: names the first pair of used filaments whose temperatures do not fit (Orca: each one's temperature inside the other's range). */
    private fun mixedTemperatureProblem(s: Internal): SliceProblem {
        class Info(val slot: Int, val temp: Int?, val low: Int?, val high: Int?)
        fun info(slot: Int): Info {
            val f = s.resolved?.filaments?.getOrNull(slot).orEmpty()
            fun int(key: String) = f[key]?.firstValue()?.toIntOrNull()?.takeIf { it > 0 }
            return Info(slot, int("nozzle_temperature"), int("nozzle_temperature_range_low"), int("nozzle_temperature_range_high"))
        }
        val used = usedSlots(s).map { info(it) }
        fun fits(a: Info, b: Info) = a.temp == null || b.low == null || b.high == null || a.temp in b.low..b.high
        var pair: Pair<Info, Info>? = null
        loop@ for (i in used.indices) for (j in i + 1 until used.size) {
            if (!(fits(used[i], used[j]) && fits(used[j], used[i]))) {
                pair = used[i] to used[j]
                break@loop
            }
        }
        val (a, b) = pair ?: (used.firstOrNull() ?: info(0)) to (used.getOrNull(1) ?: info(0))
        fun range(i: Info) = if (i.low != null && i.high != null) Strings.MultiColor.tempRange(i.low, i.high) else null
        return SliceProblem(
            id = "mixed",
            text = Strings.MultiColor.mixedTemps(first = slotName(s, a.slot), firstRange = range(a), second = slotName(s, b.slot), secondRange = range(b)),
            hint = Strings.MultiColor.MIXED_HINT,
            actionLabel = Strings.MultiColor.OPEN_APP_SETTINGS,
            fix = ProblemFix.OpenSettings,
        )
    }

    /** AC22: Orca's prime tower layering message + the object that sets its own layer height / raft, and the plate's value. */
    private fun layerProblem(s: Internal, orca: String): SliceProblem {
        val print = s.resolved?.print.orEmpty()
        val raft = orca.contains("raft", ignoreCase = true)
        val keys = if (raft) setOf("raft_layers") else setOf("layer_height", "initial_layer_print_height")
        val culprit = plateObjects(s).firstOrNull { o -> keys.any { it in o.overrides && o.overrides[it] != print[it] } }
        if (culprit == null) return SliceProblem(id = "layers", text = orca, hint = null, actionLabel = null, fix = null)
        val key = keys.first { it in culprit.overrides && culprit.overrides[it] != print[it] }
        fun unit(v: String?) = if (raft) v ?: "0" else Strings.MultiColor.layerMm(v?.toDoubleOrNull() ?: 0.0)
        val what = if (raft) Strings.MultiColor.RAFT_WORDS else Strings.MultiColor.LAYER_HEIGHT_WORDS
        return SliceProblem(
            id = "layers",
            text = Strings.MultiColor.layerHeightProblem(orca = orca, uses = Strings.MultiColor.objectUses(culprit.name, unit(culprit.overrides[key])), plate = unit(print[key])),
            hint = null,
            actionLabel = if (raft) Strings.MultiColor.USE_PLATE_RAFT else Strings.MultiColor.USE_PLATE_LAYER,
            fix = ProblemFix.UsePlate(objectId = culprit.id, keys = keys, what = what),
        )
    }

    private fun renderCantSlice(problems: List<SliceProblem>) = CantSliceState(
        title = if (problems.isEmpty()) Strings.MultiColor.READY_TITLE else Strings.MultiColor.CANT_SLICE_TITLE,
        lead = if (problems.isEmpty()) Strings.MultiColor.CANT_SLICE_ALL_FIXED else Strings.MultiColor.cantSliceLead(problems.size),
        cards = problems.map { CantSliceCardState(id = it.id, text = it.text, hint = it.hint, actionLabel = it.actionLabel) },
        doneLabel = Strings.MultiColor.CANT_SLICE_DONE,
        sliceLabel = Strings.MultiColor.CANT_SLICE_SLICE.takeIf { problems.isEmpty() },
    )

    /** The action of a card: "Open App settings" (leaves the editor), or removes the object's own layer setting. */
    fun onCantSliceActionClicked(id: String) {
        Napier.i(tag = TAG, message = "onCantSliceActionClicked(id=$id)")
        val problem = internal.cantSlice?.firstOrNull { it.id == id } ?: return
        when (val fix = problem.fix) {
            null -> Unit
            ProblemFix.OpenSettings -> {
                update { it.copy(cantSlice = null, settingsAfterLeave = true) }
                onBackClicked()
            }
            is ProblemFix.UsePlate -> {
                val obj = plateObjects().firstOrNull { it.id == fix.objectId } ?: return
                val before = plateObjects()
                pushUndo(before = before, affectedId = obj.id, mergeKey = null)
                setPlate(before.map { if (it.id == obj.id) it.copy(overrides = it.overrides - fix.keys) else it })
                update { it.copy(cantSlice = it.cantSlice?.filter { p -> p.id != id }) }
                showToast(Strings.MultiColor.nowUsesPlate(name = obj.name, what = fix.what))
            }
        }
    }

    fun onCantSliceDismissed() {
        Napier.i(tag = TAG, message = "onCantSliceDismissed")
        update { it.copy(cantSlice = null) }
    }

    /** "Ready to slice" -> Slice: closes the sheet and slices (a next validation error opens the sheet again). */
    fun onCantSliceSliceClicked() {
        Napier.i(tag = TAG, message = "onCantSliceSliceClicked")
        if (internal.cantSlice?.isNotEmpty() != false) return
        update { it.copy(cantSlice = null) }
        onSliceClicked()
    }

    /** Debug only (DebugAutomation `mixTemps`): the App settings switch. */
    internal fun debugMixedTemperatures(on: Boolean) {
        preferences.allowMixedTemperatures = on
    }

    /** Debug only and tests: a project change of the printer profile (what the printer editor writes). */
    internal fun debugPrinterChange(key: String, value: String) {
        scope.launch {
            applyLock.withLock {
                val old = internal.resolved ?: return@withLock
                publish(resolved = old.withChanges(old.changes.with(ChangeKind.Printer, old.changes.printer + (key to value))), reason = StaleReason.Printer, pending = null)
            }
        }
    }

    /** Debug only (DebugAutomation `objOverride`): sets a per-object Orca key on the [index]-th plate object. */
    internal fun debugObjectOverride(index: Int, key: String, value: String) {
        val obj = plateObjects().getOrNull(index) ?: return
        setPlate(plateObjects().map { if (it.id == obj.id) it.copy(overrides = it.overrides + (key to value)) else it })
    }

    private fun renderSliceGate(s: Internal): SliceGateState {
        val first = slotName(s, 0)
        return SliceGateState(
            title = Strings.MultiColor.GATE_TITLE,
            text = Strings.MultiColor.gateText(first),
            rows = usedSlots(s).map { slot ->
                SliceGateRowState(
                    number = "${slot + 1}",
                    color = slotColor(s, slot),
                    name = slotName(s, slot),
                    note = if (slot == 0) Strings.MultiColor.GATE_STAYS else Strings.MultiColor.GATE_PRINTS_AS,
                )
            },
            trialLabel = if (pro?.state?.value?.trialAvailable == false) Strings.MultiColor.GATE_UNLOCK else Strings.MultiColor.GATE_TRIAL,
            oneColorLabel = Strings.MultiColor.GATE_ONE_COLOR,
        )
    }

    /** AC44 "Try Pro free for 3 days": the paywall (trial / purchase); on success the slice starts as a normal multi-color slice. */
    fun onSliceGateTrialClicked() {
        Napier.i(tag = TAG, message = "onSliceGateTrialClicked")
        if (!internal.sliceGate) return
        update { it.copy(sliceGate = false) }
        gate()?.request(feature = de.crysxd.pocketknife.feature.pro.ProFeature.MultiColor, onGranted = { if (sliceAllIntent) onSliceAllClicked() else onSliceClicked() })
    }

    /** AC44 "Slice in one color": every part on slot 1 for this slice only; the project keeps its slots. */
    fun onSliceGateOneColorClicked() {
        Napier.i(tag = TAG, message = "onSliceGateOneColorClicked")
        if (!internal.sliceGate) return
        update { it.copy(sliceGate = false) }
        if (plateObjects().isEmpty() || internal.phase != Phase.Edit || internal.importing || internal.resolved == null) return
        if (sliceAllIntent) {
            sliceAllIntent = false
            startSliceAll(oneColor = true)
        } else {
            startSlice(oneColor = true)
        }
    }

    fun onSliceGateDismissed() {
        Napier.i(tag = TAG, message = "onSliceGateDismissed")
        sliceAllIntent = false
        update { it.copy(sliceGate = false) }
    }

    /** AC25: rows per used slot + waste + filament changes; null on a single filament result. */
    private fun resultDetails(p: Phase.Preview, s: Internal): ResultDetailsState? {
        if (p.oneColor || p.filaments.size < 2) return null
        val flush = p.filaments.sumOf { it.flushGrams }
        val tower = p.filaments.sumOf { it.towerGrams }
        return ResultDetailsState(
            title = Strings.MultiColor.RESULT_FILAMENTS,
            changes = Strings.MultiColor.changes(p.filamentChanges),
            rows = p.filaments.sortedBy { it.slot }.map { f ->
                ResultRowState(
                    number = "${f.slot}",
                    color = slotColor(s, f.slot - 1),
                    name = slotName(s, f.slot - 1).ifBlank { Strings.MultiColor.slotTitle(f.slot) },
                    length = Strings.MultiColor.metres(f.millimetres),
                    grams = formatGrams(f.grams),
                )
            },
            waste = if (flush + tower > 0.05) {
                ResultWasteState(title = Strings.MultiColor.RESULT_WASTE, detail = Strings.MultiColor.waste(flush = formatGrams(flush), tower = formatGrams(tower)), total = formatGrams(flush + tower))
            } else {
                null
            },
            doneLabel = Strings.MultiColor.RESULT_DONE,
            accessibilityLabel = Strings.MultiColor.RESULT_DETAILS_A11Y,
        )
    }

    fun onResultDetailsClicked() {
        Napier.i(tag = TAG, message = "onResultDetailsClicked")
        updatePreview { it.copy(detailsOpen = true) }
    }

    fun onResultDetailsDismissed() {
        Napier.i(tag = TAG, message = "onResultDetailsDismissed")
        updatePreview { it.copy(detailsOpen = false) }
    }

    /** Names of what prints with [slot] (0-based): objects, or "part of object" for parts of a multi-part object. */
    private fun slotUsers(s: Internal, slot: Int): List<String> = plateObjects(s).flatMap { o ->
        if (o.parts.isEmpty()) {
            listOfNotNull(o.name.takeIf { o.filamentSlot == slot })
        } else {
            o.parts.filter { it.filamentSlot == slot }.map { if (o.parts.size == 1) o.name else Strings.MultiColor.partOf(part = it.name, obj = o.name) }
        }
    }

    /** AC26 (no filament change script), AC23a (a used slot beyond the tool count). Only for results that changed filaments. */
    private fun resultWarnings(p: Phase.Preview, s: Internal): List<ResultWarningState> {
        if (p.stale) return emptyList()
        val resolved = s.resolved ?: return emptyList()
        val printer = shortName(resolved.names.printer)
        val tools = toolCount(resolved)
        val warnings = mutableListOf<ResultWarningState>()
        // Painting AC28: painted support that did nothing because support is off (Orca's own warning text is never shown).
        paintedSupportOffObject(s)?.let { warnings += ResultWarningState(id = WARNING_SUPPORT, text = Strings.Paint.supportOffForObject(it.name), actionLabel = Strings.Paint.ENABLE_SUPPORT) }
        // AC31: a pause item on a printer without a pause script prints through the pause.
        if (s.project?.layerItems.orEmpty().any { it.type == LayerItemType.Pause } && resolved.printer["machine_pause_gcode"].isNullOrBlank()) {
            warnings += ResultWarningState(id = WARNING_PAUSE, text = Strings.MultiColor.NO_PAUSE_SCRIPT, actionLabel = Strings.MultiColor.SET_UP_M601)
        }
        // nozzle-and-plate AC18: Orca only returns this as a warning, the engine slices.
        unheatedBedText(s, oneColor = p.oneColor)?.let { warnings += ResultWarningState(id = WARNING_BED, text = it, actionLabel = null) }
        if (p.oneColor || p.filaments.size < 2) return warnings
        if (tools == null && resolved.printer["change_filament_gcode"].isNullOrBlank()) {
            warnings += ResultWarningState(id = WARNING_M600, text = Strings.MultiColor.noChangeScript(printer), actionLabel = Strings.MultiColor.SET_UP_M600)
        }
        if (tools != null) {
            usedSlots(s).filter { it >= tools }.forEach { slot ->
                val users = slotUsers(s, slot).let { n -> if (n.size <= 2) n.joinToString(" and ") else n.dropLast(1).joinToString(", ") + " and " + n.last() }
                warnings += ResultWarningState(
                    id = "$WARNING_TOOL$slot",
                    text = Strings.MultiColor.noTool(printer = printer, tools = tools, slot = slot + 1, users = users),
                    actionLabel = Strings.MultiColor.moveToSlot(tools),
                )
            }
        }
        return warnings
    }

    /**
     * nozzle-and-plate AC18: a filament of the plate has bed temperature 0 for the plate the slice uses. Same rule as Orca's `Print::validate`:
     * only printers with several bed types, and the temperature after the first layer. Null = no warning; Bambu Lab printers get none, there the
     * slice fails with Orca's reason.
     */
    private fun unheatedBedText(s: Internal, oneColor: Boolean = false): String? {
        val resolved = s.resolved ?: return null
        if (ConfigAssembler.isBblPrinter(resolved.printer)) return null
        if (resolved.printer["support_multi_bed_types"]?.firstValue() !in setOf("1", "true")) return null
        val plate = FilamentSchema.plateOf(slicePlate(s))
        val slots = if (oneColor) listOf(0) else usedSlots(s)
        val unheated = slots.filter { resolved.filaments.getOrNull(it)?.get(plate.otherKey)?.firstValue()?.toDoubleOrNull() == 0.0 }
        if (unheated.isEmpty()) return null
        return Strings.unheatedBed(filaments = unheated.map { slotName(s, it) }.distinct(), plate = Strings.Printers.plateValue(plate.id))
    }

    /** nozzle-and-plate AC11: the plate a slice uses, the project's plate type or the printer's default plate. */
    private fun slicePlate(s: Internal): String? {
        val resolved = s.resolved
        val printerDefault = resolved?.let { r -> profiles.printers.profiles.value.firstOrNull { it.id == r.printerId }?.defaultPlate }
            ?: resolved?.printer?.get("curr_bed_type")?.firstValue()
        return ProjectPlateType.normalize(s.project?.plateType) ?: ProjectPlateType.normalize(printerDefault)
    }

    /** The action of a result warning: M600 printer changes, or moving the parts of a tool-less slot to the last tool's slot. Both drop the result. */
    fun onResultWarningClicked(id: String) {
        Napier.i(tag = TAG, message = "onResultWarningClicked(id=${id.takeWhile { !it.isDigit() }})")
        if (internal.phase !is Phase.Preview) return
        when {
            id == WARNING_SUPPORT -> {
                val obj = paintedSupportOffObject(internal) ?: return
                update { it.copy(supportChoiceFor = obj.id) }
            }
            id == WARNING_PAUSE -> scope.launch {
                applyLock.withLock {
                    val old = internal.resolved ?: return@withLock
                    val printer = old.changes.printer + mapOf("machine_pause_gcode" to "M601")
                    publish(resolved = old.withChanges(old.changes.with(ChangeKind.Printer, printer)), reason = StaleReason.Printer, pending = null)
                    showToast(Strings.MultiColor.M601_DONE)
                }
            }
            id == WARNING_M600 -> scope.launch {
                applyLock.withLock {
                    val old = internal.resolved ?: return@withLock
                    val printer = old.changes.printer + mapOf("change_filament_gcode" to "M600", "manual_filament_change" to "1")
                    publish(resolved = old.withChanges(old.changes.with(ChangeKind.Printer, printer)), reason = StaleReason.Printer, pending = null)
                    showToast(Strings.MultiColor.M600_DONE)
                }
            }
            id.startsWith(WARNING_TOOL) -> {
                val slot = id.removePrefix(WARNING_TOOL).toIntOrNull() ?: return
                val last = (toolCount(internal.resolved) ?: return) - 1
                val before = plateObjects()
                val next = before.map { o ->
                    o.copy(
                        filamentSlot = if (o.filamentSlot == slot) last else o.filamentSlot,
                        parts = o.parts.map { if (it.filamentSlot == slot) it.copy(filamentSlot = last) else it },
                    )
                }
                if (next == before) return
                pushUndo(before = before, affectedId = null, mergeKey = null)
                setPlate(next)
                showToast(Strings.MultiColor.movedToSlot(last + 1))
            }
        }
    }


    // ---- Preview: colour by filament and layer items (multi-color spec AC29 to AC36) --------------------------------------------

    /** A multi-color result: more than one filament was used and it was not sliced in one color. */
    private fun multiColorResult(p: Phase.Preview) = !p.oneColor && p.filaments.size > 1

    private fun colorsByFilament(p: Phase.Preview, s: Internal) = multiColorResult(p) && !s.colorByFeature

    /** AC29: the canvas colours the paths by tool with the slots' colours; null = by feature (single filament results, or the user's choice). */
    private fun toolColors(s: Internal, p: Phase.Preview): List<Long>? =
        if (colorsByFilament(p, s)) (0 until slotCount(s)).map { slotColor(s, it) } else null

    /** AC29: the legend by filament: one chip per used slot (swatch + name). */
    private fun filamentLegend(p: Phase.Preview, s: Internal): List<LegendItem> =
        p.filaments.sortedBy { it.slot }.map { f ->
            LegendItem(label = slotName(s, f.slot - 1).ifBlank { Strings.MultiColor.slotTitle(f.slot) }, color = slotColor(s, f.slot - 1))
        }

    fun onColorModeSelected(byFilament: Boolean) {
        Napier.i(tag = TAG, message = "onColorModeSelected(byFilament=$byFilament)")
        update { it.copy(colorByFeature = !byFilament) }
    }

    private fun layerZ(p: Phase.Preview, layer: Int): Double = p.layerZ.getOrNull(layer - 1) ?: (layer * layerHeight())

    /** The 1-based layer whose print Z is nearest to [z]. */
    private fun layerOfZ(p: Phase.Preview, z: Double): Int {
        val count = p.layerEnds?.size ?: return 1
        if (p.layerZ.isEmpty()) return (z / layerHeight()).roundToInt().coerceIn(1, count)
        return (p.layerZ.indices.minByOrNull { kotlin.math.abs(p.layerZ[it] - z) } ?: 0) + 1
    }

    /** Why a filament change cannot be added (AC32): fewer than two slots, or objects on the plate already use different filaments; null = allowed. */
    private fun filamentChangeBlock(s: Internal): String? = when {
        slotCount(s) < 2 -> Strings.MultiColor.FC_DISABLED_ONE_SLOT
        usedSlots(s).size > 1 -> Strings.MultiColor.FC_DISABLED_MULTI
        else -> null
    }

    private fun typeLabel(type: LayerItemType) = when (type) {
        LayerItemType.Pause -> Strings.MultiColor.ITEM_PAUSE
        LayerItemType.FilamentChange -> Strings.MultiColor.ITEM_FILAMENT_CHANGE
        LayerItemType.Custom -> Strings.MultiColor.ITEM_CUSTOM
    }

    private fun renderLayerItems(p: Phase.Preview, s: Internal): LayerItemsState {
        val block = filamentChangeBlock(s)
        val items = s.project?.layerItems.orEmpty()
        return LayerItemsState(
            colorMode = if (multiColorResult(p)) {
                ColorModeState(
                    byFilament = !s.colorByFeature,
                    currentLabel = if (s.colorByFeature) Strings.MultiColor.COLOR_BY_FEATURE else Strings.MultiColor.COLOR_BY_FILAMENT,
                    filamentLabel = Strings.MultiColor.COLOR_BY_FILAMENT,
                    featureLabel = Strings.MultiColor.COLOR_BY_FEATURE,
                    accessibilityLabel = Strings.MultiColor.COLOR_MODE_A11Y,
                )
            } else {
                null
            },
            markers = items.map { item ->
                val layer = layerOfZ(p, item.printZ)
                LayerMarkerState(id = item.id, layer = layer, type = item.type, accessibilityLabel = Strings.MultiColor.markerA11y(typeLabel(item.type), layer))
            },
            addLabel = Strings.MultiColor.addAtLayer(p.layer),
            menu = if (s.layerMenuOpen) {
                LayerAddMenuState(
                    title = Strings.MultiColor.atLayer(p.layer, layerZ(p, p.layer)),
                    // With objects on several filaments the option is not offered at all; with fewer than two slots it stays, disabled with its hint.
                    items = LayerItemType.entries.filterNot { it == LayerItemType.FilamentChange && usedSlots(s).size > 1 }.map { type ->
                        val off = type == LayerItemType.FilamentChange && block != null
                        LayerAddItemState(type = type, label = typeLabel(type), enabled = !off, hint = block.takeIf { off })
                    },
                )
            } else {
                null
            },
            sheet = s.layerSheet?.let { renderLayerSheet(it, p, s) },
        )
    }

    private fun layerCount(p: Phase.Preview): Int = p.layerEnds?.size ?: p.layer

    /** The nearest layer from [from] in [direction] (+1 up, -1 down) that no other draft of the sheet uses, null = none. */
    private fun freeLayer(p: Phase.Preview, d: LayerSheetDraft, from: Int, direction: Int): Int? {
        val taken = d.items.filter { it.id != d.currentId }.map { it.layer }.toSet()
        var layer = from + direction
        while (layer in 1..layerCount(p)) {
            if (layer !in taken) return layer
            layer += direction
        }
        return null
    }

    private fun renderLayerSheet(d: LayerSheetDraft, p: Phase.Preview, s: Internal): LayerItemSheetState {
        val block = filamentChangeBlock(s)
        val fcError = block?.let { Strings.MultiColor.FC_ERROR_MULTI.takeIf { block == Strings.MultiColor.FC_DISABLED_MULTI } ?: block }
        val slots = slotCount(s)
        val cur = d.current
        val sameType = d.items.filter { it.type == cur.type }.sortedBy { it.layer }
        return LayerItemSheetState(
            selectorName = typeLabel(cur.type),
            selectorSubtitle = Strings.MultiColor.itemPosition(index = sameType.indexOfFirst { it.id == cur.id } + 1, count = sameType.size, total = d.items.size),
            listA11y = Strings.MultiColor.ITEM_LIST_A11Y,
            listGroups = listOf(
                LayerItemType.Pause to Strings.MultiColor.ITEM_GROUP_PAUSES,
                LayerItemType.FilamentChange to Strings.MultiColor.ITEM_GROUP_FILAMENT_CHANGES,
                LayerItemType.Custom to Strings.MultiColor.ITEM_GROUP_CUSTOM,
            ).map { (type, title) ->
                LayerItemGroupState(
                    title = title,
                    rows = d.items.filter { it.type == type }.sortedBy { it.layer }.map {
                        LayerItemRowState(id = it.id, type = type, label = Strings.MultiColor.itemLayerTitle(it.layer), z = Strings.MultiColor.zMm(it.printZ), selected = it.id == cur.id)
                    },
                )
            }.filter { it.rows.isNotEmpty() },
            type = cur.type,
            typeLabel = Strings.MultiColor.ITEM_ACTION_A11Y,
            types = LayerItemType.entries.map { LayerTypeOptionState(type = it, label = typeLabel(it), enabled = it != LayerItemType.FilamentChange || block == null) },
            layerTitle = Strings.MultiColor.ITEM_LAYER_TITLE,
            layerValue = "${cur.layer}",
            zText = Strings.MultiColor.zMm(cur.printZ),
            canLayerDown = freeLayer(p, d, cur.layer, -1) != null,
            canLayerUp = freeLayer(p, d, cur.layer, 1) != null,
            layerDownA11y = Strings.MultiColor.ITEM_LAYER_DOWN_A11Y,
            layerUpA11y = Strings.MultiColor.ITEM_LAYER_UP_A11Y,
            deleteA11y = Strings.MultiColor.ITEM_DELETE_A11Y,
            doneLabel = Strings.MultiColor.ITEM_DONE,
            slots = if (cur.type == LayerItemType.FilamentChange) {
                (0 until slots).map { slot ->
                    LayerSlotOptionState(
                        slot = slot,
                        number = "${slot + 1}",
                        name = slotName(s, slot).ifBlank { Strings.MultiColor.slotTitle(slot + 1) },
                        color = slotColor(s, slot),
                        selected = slot == cur.slot,
                    )
                }
            } else {
                emptyList()
            },
            slotsTitle = Strings.MultiColor.ITEM_SLOT_TITLE,
            gcode = cur.gcode,
            gcodeTitle = Strings.MultiColor.ITEM_GCODE_TITLE,
            note = when (cur.type) {
                LayerItemType.Pause -> Strings.MultiColor.pauseNote(cur.layer)
                LayerItemType.FilamentChange -> Strings.MultiColor.filamentChangeNote(cur.layer)
                LayerItemType.Custom -> Strings.MultiColor.customNote(cur.layer)
            },
            error = fcError.takeIf { cur.type == LayerItemType.FilamentChange && block != null },
        )
    }

    private fun previewWithToolpaths(): Phase.Preview? = (internal.phase as? Phase.Preview)?.takeIf { it.layerEnds != null && !it.stale }

    /** AC30: the "+" at the slider thumb opens (or closes) the menu "At layer N". */
    fun onLayerAddClicked() {
        Napier.i(tag = TAG, message = "onLayerAddClicked")
        if (previewWithToolpaths() == null) return
        update { it.copy(layerMenuOpen = !it.layerMenuOpen, layerSheet = null) }
    }

    fun onLayerAddDismissed() {
        Napier.i(tag = TAG, message = "onLayerAddDismissed")
        update { it.copy(layerMenuOpen = false) }
    }

    /** AC31 to AC33: Pause adds directly (toast with Undo); Filament change and Custom G-code open the item sheet. */
    fun onLayerAddPicked(type: LayerItemType) {
        Napier.i(tag = TAG, message = "onLayerAddPicked(type=$type)")
        val preview = previewWithToolpaths() ?: return
        if (type == LayerItemType.FilamentChange && filamentChangeBlock(internal) != null) return
        val layer = preview.layer
        val z = layerZ(preview, layer)
        if (type == LayerItemType.Pause) {
            val before = internal.project?.layerItems.orEmpty()
            commitLayerItems(withItemAt(before, LayerItem(id = newItemId(), printZ = z, type = LayerItemType.Pause), preview))
            showUndoToast(Strings.MultiColor.pauseAdded(layer), ToastUndo.Items(before))
            return
        }
        val draft = ItemDraft(id = newItemId(), isNew = true, layer = layer, printZ = z, type = type, slot = defaultChangeSlot(internal), gcode = "")
        openLayerSheet(preview, draft)
    }

    /** Opens the sheet on [current] (a new item) or the existing item [currentId], with a draft of every item in the file. One item per layer: a new item on an occupied layer moves to the nearest free one. */
    private fun openLayerSheet(preview: Phase.Preview, current: ItemDraft?, currentId: String? = null) {
        val before = internal.project?.layerItems.orEmpty()
        val drafts = before.map { item ->
            ItemDraft(id = item.id, isNew = false, layer = layerOfZ(preview, item.printZ), printZ = item.printZ, type = item.type, slot = item.slot, gcode = item.gcode)
        }
        val taken = drafts.map { it.layer }.toSet()
        val placed = current?.let { c ->
            val layer = (0..layerCount(preview)).map { c.layer + it }.flatMap { listOf(it, 2 * c.layer - it) }.firstOrNull { it in 1..layerCount(preview) && it !in taken } ?: return
            c.copy(layer = layer, printZ = if (layer == c.layer) c.printZ else layerZ(preview, layer))
        }
        val id = placed?.id ?: currentId ?: return
        update { it.copy(layerMenuOpen = false, layerSheet = LayerSheetDraft(currentId = id, items = drafts + listOfNotNull(placed), before = before)) }
    }

    /** AC34: a marker on the slider opens its item. */
    fun onLayerMarkerTapped(id: String) {
        Napier.i(tag = TAG, message = "onLayerMarkerTapped")
        val preview = previewWithToolpaths() ?: return
        if (internal.project?.layerItems?.none { it.id == id } != false) return
        openLayerSheet(preview, current = null, currentId = id)
    }

    private fun editCurrentItem(change: (ItemDraft) -> ItemDraft) =
        update { s ->
            s.layerSheet?.let { sheet -> s.copy(layerSheet = sheet.copy(items = sheet.items.map { if (it.id == sheet.currentId) change(it) else it })) } ?: s
        }

    fun onLayerItemTypeSelected(type: LayerItemType) {
        Napier.i(tag = TAG, message = "onLayerItemTypeSelected(type=$type)")
        if (type == LayerItemType.FilamentChange && filamentChangeBlock(internal) != null) return
        editCurrentItem { it.copy(type = type) }
    }

    fun onLayerItemSlotSelected(slot: Int) {
        Napier.i(tag = TAG, message = "onLayerItemSlotSelected")
        if (slot !in 0 until slotCount(internal)) return
        editCurrentItem { it.copy(slot = slot) }
    }

    /** The text the user types is never logged. */
    fun onLayerItemGcodeChanged(text: String) {
        Napier.i(tag = TAG, message = "onLayerItemGcodeChanged")
        editCurrentItem { it.copy(gcode = text) }
    }

    /** The selector's list: switches the sheet to the item [id]; the drafts stay. */
    fun onLayerItemPicked(id: String) {
        Napier.i(tag = TAG, message = "onLayerItemPicked")
        update { s -> s.layerSheet?.takeIf { sheet -> sheet.items.any { it.id == id } }?.let { s.copy(layerSheet = it.copy(currentId = id)) } ?: s }
    }

    /** The Layer stepper: [direction] +1 / -1 moves the item to the next layer without an item of the sheet (AC34). */
    fun onLayerItemLayerStepped(direction: Int) {
        Napier.i(tag = TAG, message = "onLayerItemLayerStepped(direction=$direction)")
        val preview = previewWithToolpaths() ?: return
        val sheet = internal.layerSheet ?: return
        val target = freeLayer(preview, sheet, sheet.current.layer, if (direction > 0) 1 else -1) ?: return
        editCurrentItem { it.copy(layer = target, printZ = layerZ(preview, target)) }
    }

    /** Done and swipe down: applies all drafts at once, one slice and one Undo toast; nothing changed = nothing happens (AC34). */
    fun onLayerItemDone() {
        Napier.i(tag = TAG, message = "onLayerItemDone")
        applyLayerSheet(deleteId = null)
    }

    /** The trash button: deletes the current item and closes the sheet; the other drafts are applied with it (one slice). */
    fun onLayerItemDeleted() {
        Napier.i(tag = TAG, message = "onLayerItemDeleted")
        val sheet = internal.layerSheet ?: return
        applyLayerSheet(deleteId = sheet.currentId)
    }

    private fun applyLayerSheet(deleteId: String?) {
        val sheet = internal.layerSheet ?: return
        if (previewWithToolpaths() == null) {
            update { it.copy(layerSheet = null) }
            return
        }
        val block = filamentChangeBlock(internal)
        val before = sheet.before
        val removed = sheet.items.firstOrNull { it.id == deleteId }
        val result = sheet.items.filter { it.id != deleteId }.mapNotNull { draft ->
            val valid = when (draft.type) {
                LayerItemType.Pause -> true
                LayerItemType.FilamentChange -> block == null
                LayerItemType.Custom -> draft.gcode.isNotBlank()
            }
            when {
                valid -> LayerItem(
                    id = draft.id,
                    printZ = draft.printZ,
                    type = draft.type,
                    slot = if (draft.type == LayerItemType.FilamentChange) draft.slot else 0,
                    gcode = if (draft.type == LayerItemType.Custom) draft.gcode.trimEnd() else "",
                )
                // An invalid draft (empty G-code) is not created; an existing item keeps its old version.
                draft.isNew -> null
                else -> before.firstOrNull { it.id == draft.id }
            }
        }
        if (result.sortedBy { it.id } == before.sortedBy { it.id }) {
            update { it.copy(layerSheet = null) }
            return
        }
        commitLayerItems(result)
        val message = if (removed != null && !removed.isNew) Strings.MultiColor.itemRemoved(typeLabel(removed.type)) else Strings.MultiColor.ITEMS_UPDATED
        showUndoToast(message, ToastUndo.Items(before))
    }

    /** The slot a new filament change switches to: the first slot the plate does not print with. */
    private fun defaultChangeSlot(s: Internal): Int {
        val used = usedSlots(s).firstOrNull() ?: 0
        return (0 until slotCount(s)).firstOrNull { it != used } ?: 0
    }

    /** One item per layer (Orca keeps one per height): [item] replaces whatever sits on the same layer. */
    private fun withItemAt(items: List<LayerItem>, item: LayerItem, preview: Phase.Preview): List<LayerItem> {
        val layer = layerOfZ(preview, item.printZ)
        return items.filter { layerOfZ(preview, it.printZ) != layer } + item
    }

    private fun newItemId(): String = kotlin.random.Random.nextLong(0, Long.MAX_VALUE).toString(36)

    /**
     * Stores [items] with the project and slices again (AC35). Assumption: Orca applies layer items while it generates the G-code, which the
     * engine cannot run on its own without the slice, so the whole plate is sliced again (the layer stays where it was).
     */
    private fun commitLayerItems(items: List<LayerItem>) {
        val preview = internal.phase as? Phase.Preview ?: return
        Napier.i(tag = TAG, message = "Layer items: ${items.size} (${items.groupingBy { it.type }.eachCount()})")
        update { it.copy(project = it.project?.withLayerItems(items.sortedBy { item -> item.printZ }), layerMenuOpen = false, layerSheet = null) }
        plateChanged()
        revealJob?.cancel()
        discardPreviewFiles()
        keepLayerAfterSlice = preview.layer
        startSlice(oneColor = preview.oneColor)
    }

    /** AC10: the Objects bar button (phone) and the header of the Arrange sheet open the Objects sheet. */
    fun onObjectsClicked() {
        Napier.i(tag = TAG, message = "onObjectsClicked")
        if (!editing()) return
        // Tablet: the card is the sidebar's list; the Arrange header's tap = Done shows it again.
        if (internal.layout == de.crysxd.pocketknife.core.WindowLayout.Expanded) {
            if (internal.session.selectedId != null) onArrangeDone()
            return
        }
        update { it.copy(objectsOpen = true, slotPicker = null, objectsSelecting = false, objectsChecked = emptySet(), viewsOpen = false) }
    }

    /** Closes the Objects sheet (Done, swipe down); select mode and the picker end with it. */
    fun onObjectsDismissed() {
        Napier.i(tag = TAG, message = "onObjectsDismissed")
        update { it.copy(objectsOpen = false, slotPicker = null, objectsSelecting = false, objectsChecked = emptySet()) }
    }

    /**
     * AC11: a tap on a row name selects the object (and the part) on the plate for move / rotate / scale; in select mode it ticks the row instead.
     * Phone: the sheet closes so the Arrange sheet shows. Tablet: the selected object's row = Done, like the old Models list (tablet-layout AC8).
     */
    fun onObjectRowTapped(objectId: String, partId: String? = null) {
        Napier.i(tag = TAG, message = "onObjectRowTapped")
        if (!editing() || internal.inWorkspace || plateObjects().none { it.id == objectId }) return
        if (internal.objectsSelecting) {
            onObjectRowChecked(objectId = objectId, partId = partId)
            return
        }
        // A part row of a clone group (its parts are shared) keeps the selected clone when it belongs to the group (instances.md AC9).
        val objects = plateObjects()
        val members = objects.firstOrNull { it.id == objectId }?.let { CloneGroups.members(objects, it) }.orEmpty()
        if (partId != null && members.any { it.id == internal.session.selectedId }) {
            update { it.copy(selectionQuiet = false, selectedPart = it.session.selectedId?.let { id -> id to partId }, objectsOpen = false, slotPicker = null, viewsOpen = false) }
            return
        }
        val expanded = internal.layout == de.crysxd.pocketknife.core.WindowLayout.Expanded
        if (expanded && partId == null && internal.session.selectedId == objectId && internal.selectedPart == null && !internal.selectionQuiet) {
            onArrangeDone()
            return
        }
        val part = partId?.takeIf { id -> plateObjects().firstOrNull { it.id == objectId }?.parts?.any { it.id == id } == true }
        update {
            it.copy(
                session = if (it.session.selectedId == objectId) it.session else it.session.copy(selectedId = objectId),
                selectionQuiet = false,
                selectedPart = part?.let { id -> objectId to id },
                objectsOpen = false,
                slotPicker = null,
                sheet = if (expanded) it.sheet else null,
                viewsOpen = false,
            )
        }
    }

    fun onObjectExpandToggled(objectId: String) {
        Napier.i(tag = TAG, message = "onObjectExpandToggled")
        update { it.copy(objectsExpanded = if (objectId in it.objectsExpanded) it.objectsExpanded - objectId else it.objectsExpanded + objectId) }
    }

    /** AC12: the swatch of a row opens the slot picker for that part, or for all parts of a multi-part object. */
    fun onObjectSwatchTapped(objectId: String, partId: String? = null) {
        Napier.i(tag = TAG, message = "onObjectSwatchTapped")
        if (!editing()) return
        // Clones share filament and parts (instances.md AC14): the picker works on the group's first clone and applies to all.
        val obj = plateObjects().let { objects -> objects.firstOrNull { it.id == objectId }?.let { CloneGroups.members(objects, it).first() } } ?: return
        val objectId = obj.id
        if (partId != null && obj.parts.none { it.id == partId }) return
        val anchor = if (partId == null) objectId else "$objectId/$partId"
        update { it.copy(slotPicker = SlotPickerTarget(anchor = anchor, objectId = objectId, partId = partId, many = false)) }
    }

    /** Multi-plate AC33: the Filament tile of the Arrange sheet opens the slot picker for the selected object as a whole, anchored to the tile. */
    fun onArrangeFilamentClicked() {
        Napier.i(tag = TAG, message = "onArrangeFilamentClicked")
        if (!editing()) return
        val selectedId = internal.session.selectedId ?: return
        val objects = plateObjects()
        // Clones share filament and parts: the picker works on the group's first clone and applies to all (as the Objects sheet).
        val obj = objects.firstOrNull { it.id == selectedId }?.let { CloneGroups.members(objects, it).first() } ?: return
        update { it.copy(slotPicker = SlotPickerTarget(anchor = SlotPickerState.ARRANGE_ANCHOR, objectId = obj.id, partId = null, many = false)) }
    }

    /** The Filament tile of [obj] (AC33): its slot's colour and filament name, or a split dot and "<n> filaments" when its parts use different slots. */
    private fun renderArrangeFilament(s: Internal, obj: ProjectObject): ArrangeFilamentState {
        val slots = (multiParts(obj)?.map { it.filamentSlot } ?: listOf(singleSlot(obj))).distinct()
        val value = if (slots.size == 1) slotName(s, slots[0]).ifEmpty { Strings.MultiColor.slotTitle(slots[0] + 1) } else Strings.Arrange.filaments(slots.size)
        return ArrangeFilamentState(
            label = Strings.Arrange.FILAMENT,
            value = value,
            colors = if (slotCount(s) > 1 || slots.size > 1) rowSwatch(s, slots) else listOf(display(s).filamentColor),
            accessibilityLabel = Strings.Arrange.filamentA11y(name = obj.name, value = value),
            enabled = s.phase == Phase.Edit,
            picker = s.slotPicker?.takeIf { it.anchor == SlotPickerState.ARRANGE_ANCHOR }?.let { renderPicker(s, it) },
        )
    }

    /** AC13: Select / Cancel. The selection of a single object ends, so its Arrange sheet closes. */
    fun onObjectSelectModeToggled() {
        Napier.i(tag = TAG, message = "onObjectSelectModeToggled")
        update {
            it.copy(
                session = ArrangeSession(), selectionQuiet = false, selectedPart = null, towerSelected = false,
                objectsSelecting = !it.objectsSelecting, objectsChecked = emptySet(), slotPicker = null,
            )
        }
    }

    /**
     * Mac spec AC27: the Objects list's selection mode with every object of the plate ticked; with everything ticked it leaves the
     * mode. A hidden sidebar is shown, on a phone the Objects sheet opens.
     */
    fun onSelectAllClicked() {
        Napier.i(tag = TAG, message = "onSelectAllClicked")
        if (!editing() || internal.inWorkspace || internal.importing) return
        val objects = plateObjects()
        if (objects.isEmpty()) return
        if (allTicked(internal)) {
            update { it.copy(objectsSelecting = false, objectsChecked = emptySet(), slotPicker = null, objectsOpen = false) }
            return
        }
        val expanded = internal.layout == de.crysxd.pocketknife.core.WindowLayout.Expanded
        val ticks = objects.map { CloneGroups.members(objects, it).first().id }.toSet()
        update {
            withSidebarReframe(
                before = it,
                after = it.copy(
                    session = ArrangeSession(), selectionQuiet = false, selectedPart = null, towerSelected = false, sheet = null, viewsOpen = false,
                    objectsSelecting = true, objectsChecked = ticks, slotPicker = null, objectsOpen = !expanded,
                    sidebarHidden = it.sidebarHidden && !expanded,
                ),
            )
        }
    }

    /** The objects with a tick of their own or on one of their parts, clones with their group; empty outside the selection mode. */
    private fun tickedIds(s: Internal): Set<String> {
        if (!s.objectsSelecting || s.objectsChecked.isEmpty()) return emptySet()
        val objects = plateObjects(s)
        val keys = s.objectsChecked.map { it.substringBefore('/') }.toSet()
        return objects.filter { CloneGroups.members(objects, it).first().id in keys }.map { it.id }.toSet()
    }

    private fun allTicked(s: Internal): Boolean {
        if (!s.objectsSelecting) return false
        val objects = plateObjects(s)
        return objects.isNotEmpty() && objects.all { CloneGroups.members(objects, it).first().id in s.objectsChecked }
    }

    fun onObjectRowChecked(objectId: String, partId: String? = null) {
        Napier.i(tag = TAG, message = "onObjectRowChecked")
        if (!internal.objectsSelecting) return
        // A tick on any clone ticks the group (keyed by its first clone).
        val objectId = plateObjects().let { objects -> objects.firstOrNull { it.id == objectId }?.let { CloneGroups.members(objects, it).first().id } } ?: objectId
        val key = if (partId == null) objectId else "$objectId/$partId"
        update {
            val checked = it.objectsChecked
            val siblings = plateObjects(it).firstOrNull { o -> o.id == objectId }?.parts?.map { p -> "$objectId/${p.id}" }.orEmpty()
            it.copy(
                objectsChecked = when {
                    // Unticking one part of a ticked object: the object gives way to its other parts.
                    partId != null && objectId in checked -> checked - objectId + siblings.filter { k -> k != key }
                    key in checked -> checked - key
                    else -> checked + key
                },
            )
        }
    }

    /** The whole objects ticked in select mode (a group by its first clone); null when a part is ticked or nothing is (AC13a, AC13b). */
    private fun tickedWholeObjects(): List<ProjectObject>? {
        val checked = internal.objectsChecked
        if (!internal.objectsSelecting || checked.isEmpty() || checked.any { '/' in it }) return null
        return plateObjects().filter { it.id in checked }.ifEmpty { null }
    }

    /**
     * AC13a: the footer's trash deletes the ticked whole objects (a ticked group = all its clones) in one undo step; no confirm, the toast
     * offers Undo. Select mode ends and the sheet closes so the toast with Undo shows over the plate.
     */
    fun onObjectsDeleteClicked() {
        Napier.i(tag = TAG, message = "onObjectsDeleteClicked")
        if (!editing()) return
        val ticked = tickedWholeObjects() ?: return
        val before = plateObjects()
        val removed = before.filter { o -> ticked.any { it.id == o.id || (o.cloneGroup != null && it.cloneGroup == o.cloneGroup) } }
        deleteObjects(removed = removed, oneGroup = ticked.size == 1)
    }

    /** Mac spec AC28: every object of the plate goes in one undo step; no confirm, the toast offers Undo. */
    fun onDeleteAllClicked() {
        Napier.i(tag = TAG, message = "onDeleteAllClicked")
        if (!editing() || internal.inWorkspace || internal.importing || internal.arranging) return
        val objects = plateObjects()
        if (objects.isEmpty()) return
        deleteObjects(removed = objects, oneGroup = CloneGroups.members(objects, objects.first()).size == objects.size)
    }

    /** Deletes [removed] in one undo step and ends the selection mode; [oneGroup]: they are the clones of one model. */
    private fun deleteObjects(removed: List<ProjectObject>, oneGroup: Boolean) {
        val before = plateObjects()
        val message = when {
            removed.size > 1 && oneGroup -> Strings.Arrange.deletedClones(removed.size)
            removed.size > 1 -> Strings.Arrange.deletedObjects(removed.size)
            else -> Strings.Arrange.deleted(removed.first().name)
        }
        pushUndo(before = before, affectedId = removed.first().id, mergeKey = null)
        val after = before.filter { o -> removed.none { it.id == o.id } }
        setPlate(after) { it.copy(session = ArrangeSession(), selectedPart = null) }
        update { it.copy(objectsSelecting = false, objectsChecked = emptySet(), slotPicker = null, objectsOpen = false) }
        showUndoToast(message, ToastUndo.Delete(objs = removed, indices = removed.map { r -> before.indexOfFirst { it.id == r.id } }, entry = undoStack.peek(), plateId = internal.project?.plate?.id))
    }

    // ---- Shortcuts, Copy and right-click menu (mac spec AC14, AC18 to AC25) ---------------------

    /** AC25: whether copying objects needs Pro the user does not have. Arrange tool Copy, menu Copy, Duplicate and their shortcuts. */
    private fun copyingLocked(): Boolean = COPY_FEATURE != null && isFree()

    /** Runs a copying [action], behind the paywall while [copyingLocked]. */
    private fun copyGated(action: () -> Unit) {
        val gate = pro?.gate
        val feature = COPY_FEATURE
        if (gate == null || feature == null || !copyingLocked()) action() else gate.request(feature = feature) { action() }
    }

    private fun childPageOpen(s: de.crysxd.pocketknife.feature.printers.PrintersState) =
        s.add != null || s.editor != null || s.confirm != null || s.switchPrompt != null

    private fun childPageOpen(s: de.crysxd.pocketknife.feature.filaments.FilamentsState) =
        s.add != null || s.editor != null || s.confirm != null || s.switchPrompt != null

    private fun childPageOpen(s: de.crysxd.pocketknife.feature.prints.PrintsState) =
        s.add != null || s.editor != null || s.confirm != null || s.switchPrompt != null

    private fun canPaste(s: Internal): Boolean = s.project != null && s.phase == Phase.Edit && !s.inWorkspace && !s.importing && !s.arranging &&
        if (s.copyIsLatest) s.copied != null else s.project.clipboard.isNotEmpty()

    /** [appOverlay]: also ask whether a screen of the app lies over the editor (asked when something is about to happen). */
    private fun commandFacts(s: Internal, appOverlay: Boolean = false) = CommandFacts(
        hasObjects = plateObjects(s).isNotEmpty() && !s.importing,
        selecting = s.objectsSelecting,
        ticked = tickedIds(s).size,
        allTicked = allTicked(s),
        canDeleteTicked = s.objectsSelecting && s.objectsChecked.isNotEmpty() && s.objectsChecked.none { '/' in it },
        canPaste = canPaste(s),
        copyingLocked = copyingLocked(),
        covered = childPageOpen(printers.state.value) || childPageOpen(filaments.state.value) || childPageOpen(prints.state.value) ||
            (appOverlay && appOverlayShowing()),
    )

    /**
     * AC14: a keyboard shortcut; ignored while the action is not enabled. False = ignored, so the key can go on to what lies over the
     * editor.
     */
    fun onShortcut(action: EditorAction): Boolean {
        Napier.i(tag = TAG, message = "onShortcut(action=$action)")
        val screen = commandScreen()
        if (!EditorCommands.enabled(action = action, state = screen, facts = commandFacts(internal, appOverlay = true))) return false
        when (action) {
            EditorAction.Copy -> onCopySelected()
            EditorAction.Cut -> if (internal.objectsSelecting) onObjectsCutClicked() else onCutSelected()
            EditorAction.SelectAll -> onSelectAllClicked()
            EditorAction.Paste -> onPasteRequested()
            EditorAction.Duplicate -> onDuplicateSelected()
            EditorAction.Delete -> if (internal.objectsSelecting) onObjectsDeleteClicked() else onDeleteSelected()
            EditorAction.Undo -> if (screen.paint != null) onPaintUndo() else onUndo()
            EditorAction.Slice -> if (screen.preview != null) onSliceAgainClicked() else onSliceClicked()
            EditorAction.AddModel -> onAddClicked()
            EditorAction.BrushSmaller -> screen.paint?.let { onPaintSizeChanged(it.sizeMm - 1) }
            EditorAction.BrushLarger -> screen.paint?.let { onPaintSizeChanged(it.sizeMm + 1) }
            EditorAction.Escape -> escape(screen)
            EditorAction.Done -> onPaintDone()
        }
        return true
    }

    /** Closes the innermost mode that is open. */
    private fun escape(screen: EditorState) {
        when {
            screen.paint != null -> onPaintCancel()
            screen.layOnFace != null -> onLayOnFaceCancel()
            screen.navBar?.open == true -> onBackClicked()
            screen.views.open -> onViewsToggled()
            internal.objectsSelecting -> onObjectSelectModeToggled()
            screen.arrange != null -> onArrangeBack()
            screen.tower != null -> onTowerDone()
            screen.preview != null -> onBackClicked()
            screen.progress != null -> onCancelClicked()
        }
    }

    /** AC18: remembers the selected object as it is now; nothing on the plate changes. */
    fun onCopySelected() {
        Napier.i(tag = TAG, message = "onCopySelected")
        if (!editing()) return
        val obj = selectedObject() ?: return
        if (copyingLocked()) return
        update { it.copy(copied = obj.copy(cloneGroup = null), copyIsLatest = true) }
        showToast(Strings.Commands.COPIED)
    }

    /** AC18: Paste of the shortcut and the menu: whichever came last, Copy or Cut. */
    fun onPasteRequested() {
        Napier.i(tag = TAG, message = "onPasteRequested")
        if (!canPaste(internal)) return
        val copy = internal.copied.takeIf { internal.copyIsLatest }
        if (copy == null) {
            onPasteClicked()
            return
        }
        // The slot may be gone since the Copy.
        val last = slotCount(internal) - 1
        val source = copy.copy(filamentSlot = copy.filamentSlot.coerceAtMost(last), parts = copy.parts.map { it.copy(filamentSlot = it.filamentSlot.coerceAtMost(last)) })
        val hull = internal.hulls[source.meshFile] ?: return
        val bed = display(internal).bed
        if (FillPlanner.tooBig(hull = hull, transform = source.transform, bed = bed, name = source.name, printer = "") != null) {
            showToast(Strings.Arrange.DOESNT_FIT)
            return
        }
        multiply(source = source, fill = false, count = 1, linked = false, arrangeAfter = false)
    }

    /** AC14, AC20: one independent copy of the selected object, with its settings and paint, into free space. */
    fun onDuplicateSelected() {
        Napier.i(tag = TAG, message = "onDuplicateSelected")
        if (!editing()) return
        val obj = selectedObject() ?: return
        if (copyingLocked()) return
        multiply(source = obj, fill = false, count = 1, linked = false, arrangeAfter = false)
    }

    /** AC19: a right click on the canvas at ([x], [y]); [objectId] = the model under it, which is selected first (AC20). */
    fun onContextMenuRequested(x: Double, y: Double, objectId: String?) {
        Napier.i(tag = TAG, message = "onContextMenuRequested(objectId=$objectId)")
        val screen = commandScreen()
        if (commandFacts(internal, appOverlay = true).covered || EditorCommands.covered(screen) || internal.importing) return
        val hit = objectId?.takeIf { id -> internal.phase == Phase.Edit && !internal.inWorkspace && plateObjects().any { it.id == id } }
        if (hit != null) markQuietly(hit)
        val anchor = MenuAnchor(id = (lastMenu?.id ?: 0) + 1, x = x, y = y, onObject = hit != null)
        lastMenu = anchor
        update { it.copy(contextMenu = anchor, viewsOpen = false) }
    }

    /**
     * AC20: the right-clicked model is selected on the canvas without its Arrange sheet; a sheet open for this model stays. While
     * several are ticked (AC27) the ticks stay as they are.
     */
    private fun markQuietly(id: String) {
        if (tickedIds(internal).isNotEmpty()) return
        if (internal.session.selectedId == id && !internal.selectionQuiet) return
        update {
            it.copy(
                session = ArrangeSession(selectedId = id), selectionQuiet = true, selectedPart = null, viewsOpen = false,
                objectsSelecting = false, objectsChecked = emptySet(),
            )
        }
    }

    fun onContextMenuDismissed() {
        Napier.i(tag = TAG, message = "onContextMenuDismissed")
        if (internal.contextMenu != null) update { it.copy(contextMenu = null) }
    }

    /** A row of the right-click menu; a disabled row does nothing. */
    fun onContextMenuItemPicked(id: String) {
        Napier.i(tag = TAG, message = "onContextMenuItemPicked(id=$id)")
        val anchor = lastMenu ?: return
        if (internal.contextMenu != null) update { it.copy(contextMenu = null) }
        val screen = commandScreen()
        val facts = commandFacts(internal, appOverlay = true)
        if (facts.covered || EditorCommands.covered(screen)) return
        val rows = EditorCommands.menu(state = screen, facts = facts, onObject = anchor.onObject).flatMap { it.items }
        if (rows.none { it.id == id && it.enabled }) return
        // AC20: no row opens the Arrange sheet, also not for what it selects or when it is done with its workspace.
        val quiet = state.value.arrange == null
        if (quiet && !internal.selectionQuiet) update { it.copy(selectionQuiet = true) }
        val ticked = tickedIds(internal).isNotEmpty()
        when (id) {
            ContextMenuIds.SELECT_ALL -> onSelectAllClicked()
            ContextMenuIds.CENTER -> centre(follow = CameraFollow.None)
            ContextMenuIds.COPY -> onCopySelected()
            ContextMenuIds.CUT -> if (ticked) onObjectsCutClicked() else onCutSelected()
            ContextMenuIds.PASTE -> onPasteRequested()
            ContextMenuIds.DUPLICATE -> onDuplicateSelected()
            ContextMenuIds.LAY_ON_FACE -> onLayOnFaceOpened()
            ContextMenuIds.PAINT -> onPaintOpened()
            ContextMenuIds.SETTINGS -> onModelSettingsOpened()
            ContextMenuIds.DELETE -> if (ticked) onObjectsDeleteClicked() else onDeleteSelected()
            ContextMenuIds.DELETE_ALL -> onDeleteAllClicked()
            ContextMenuIds.ADD_MODEL -> {
                onAddClicked()
                if (quiet) update { it.copy(selectionQuiet = true) } // the added model is only marked, too
            }
            ContextMenuIds.ARRANGE_ALL -> onArrangeAll()
            ContextMenuIds.RESET_VIEW -> onResetViewClicked()
            ContextMenuIds.BACK_TO_EDITING -> {
                if (internal.sheet != null) update { it.copy(sheet = null) }
                onBackClicked()
            }
            ContextMenuIds.UNDO_STROKE -> onPaintUndo()
            ContextMenuIds.ERASE_COLOR -> onPaintEraseSelected()
            else -> {
                EditorCommands.brushOf(id)?.let { onPaintBrushSelected(it) }
                EditorCommands.toolOf(id)?.let { onPaintToolSelected(it) }
                if (id.startsWith(ContextMenuIds.SLOT)) id.removePrefix(ContextMenuIds.SLOT).toIntOrNull()?.let { onPaintSlotSelected(it) }
            }
        }
    }

    /** AC21: the camera goes back to its default view. */
    fun onResetViewClicked() {
        Napier.i(tag = TAG, message = "onResetViewClicked")
        update { it.copy(resetViewRequest = it.resetViewRequest + 1) }
    }

    // ---- Cut / Paste (multi-plate AC17 to AC19) ------------------------------------------------

    /** AC17: the Cut tool of the Arrange sheet cuts the selected object (one clone of a group: only that clone). */
    fun onCutSelected() {
        Napier.i(tag = TAG, message = "onCutSelected")
        if (!editing()) return
        val obj = selectedObject() ?: return
        cut(listOf(obj))
    }

    /** AC17: the Objects select bar cuts the ticked objects (a ticked part = its object, a ticked clone group = all its clones). */
    fun onObjectsCutClicked() {
        Napier.i(tag = TAG, message = "onObjectsCutClicked")
        if (!editing() || !internal.objectsSelecting || internal.objectsChecked.isEmpty()) return
        val ids = internal.objectsChecked.map { it.substringBefore('/') }.toSet()
        val objects = plateObjects()
        val ticked = objects.filter { it.id in ids }
        val removed = objects.filter { o -> ticked.any { it.id == o.id || (o.cloneGroup != null && it.cloneGroup == o.cloneGroup) } }
        if (removed.isEmpty()) return
        update { it.copy(objectsSelecting = false, objectsChecked = emptySet(), slotPicker = null, objectsOpen = false) }
        cut(removed)
    }

    /** Moves [removed] from the plate into the project clipboard (AC18: it accumulates); one undo step that restores both. */
    private fun cut(removed: List<ProjectObject>) {
        val project = internal.project ?: return
        val before = plateObjects()
        val ids = removed.map { it.id }.toSet()
        Napier.i(tag = TAG, message = "Cut ${removed.size} objects (clipboard had ${project.clipboard.size})")
        pushUndo(before = before, affectedId = removed.first().id, mergeKey = null, clipboard = project.clipboard)
        setPlate(before.filter { it.id !in ids }) {
            it.copy(session = ArrangeSession(), selectedPart = null, copyIsLatest = false, project = it.project?.let { p -> p.copy(clipboard = p.clipboard + removed) })
        }
        showToast(Strings.Plates.cut(removed.size))
    }

    private fun pasteItems(s: Internal): List<AddMenuItemState> {
        val count = s.project?.clipboard?.size ?: 0
        return if (count == 0) emptyList() else listOf(AddMenuItemState(source = AddSource.Paste, label = Strings.Plates.paste(count)))
    }

    private var pasting = false

    /**
     * AC19: the "+" menu's Paste. All clipboard objects go onto the current plate: each keeps its transform when all of them fit the bed
     * without overlap, otherwise they are placed into the free space like an add (arrange of the new objects only). Spawn animation,
     * clipboard emptied, one undo step that puts them back into the clipboard.
     */
    fun onPasteClicked() {
        Napier.i(tag = TAG, message = "onPasteClicked")
        val project = internal.project ?: return
        val clip = project.clipboard
        if (clip.isEmpty() || !addEnabled(internal) || internal.arranging || pasting) return
        pasting = true
        scope.launch {
            try {
                val before = plateObjects()
                val bed = display(internal).bed
                val hulls = HashMap(internal.hulls)
                withContext(ioDispatcher) {
                    for (o in clip) {
                        if (o.meshFile !in hulls) runCatching { MeshHull.load(repository.meshPath(id = project.id, obj = o)) }.getOrNull()?.let { hulls[o.meshFile] = it }
                    }
                }
                val pasteable = clip.filter { it.meshFile in hulls }
                if (pasteable.size < clip.size) Napier.w(tag = TAG, message = "Paste: ${clip.size - pasteable.size} clipboard objects have no readable mesh")
                if (pasteable.isEmpty()) return@launch
                val hullOf = { o: ProjectObject -> hulls[o.meshFile] }
                val all = before + pasteable
                val fits = PlateGeometry.fits(objects = all, hullOf = hullOf, bed = bed, exact = exactOverlap(internal).check)
                val keep = pasteable.none { fits.getValue(it.id).let { f -> f.outside || f.overlaps } }
                val placement = if (keep) Placement(all, unplaced = 0, failed = false) else plateImport.place(existing = before, added = pasteable, fileTransforms = null, bed = bed, hulls = hulls)
                // The plate or clipboard changed while placing (a slice started, another edit): drop this paste.
                if (!addEnabled(internal) || plateObjects() != before || internal.project?.clipboard != clip) return@launch
                Napier.i(tag = TAG, message = "Paste: ${pasteable.size} objects, kept positions=$keep, ${placement.unplaced} unplaced")
                pushUndo(before = before, affectedId = null, mergeKey = null, clipboard = clip)
                setPlate(placement.objects) {
                    it.copy(
                        hulls = hulls,
                        session = ArrangeSession(),
                        project = it.project?.copy(clipboard = emptyList()),
                        spawnAnimation = SpawnAnimation(objectIds = pasteable.map { o -> o.id }, id = (it.spawnAnimation?.id ?: 0) + 1),
                        outsideBedDialog = false,
                    )
                }
                showToast(if (placement.unplaced > 0) Strings.Arrange.DOESNT_FIT else Strings.Plates.pasted(pasteable.size))
            } finally {
                pasting = false
            }
        }
    }

    /** AC13b: the footer's gear opens Model settings on the ticked whole objects; the sheet and select mode close. */
    fun onObjectsSettingsClicked() {
        Napier.i(tag = TAG, message = "onObjectsSettingsClicked")
        if (!editing()) return
        val ticked = tickedWholeObjects() ?: return
        update { it.copy(objectsOpen = false, objectsSelecting = false, objectsChecked = emptySet(), slotPicker = null) }
        openModelSettings(ticked)
    }

    /** AC13: the footer button opens the picker for the ticked rows. */
    fun onAssignSlotClicked() {
        Napier.i(tag = TAG, message = "onAssignSlotClicked")
        if (!internal.objectsSelecting || internal.objectsChecked.isEmpty()) return
        update { it.copy(slotPicker = SlotPickerTarget(anchor = SlotPickerState.FOOTER_ANCHOR, objectId = null, partId = null, many = true)) }
    }

    fun onSlotPickerDismissed() {
        Napier.i(tag = TAG, message = "onSlotPickerDismissed")
        update { it.copy(slotPicker = null) }
    }

    /** "Manage filaments" of the picker: closes it and the sheet and opens the Filaments tab. */
    fun onManageFilamentsClicked() {
        Napier.i(tag = TAG, message = "onManageFilamentsClicked")
        update { it.copy(slotPicker = null, objectsOpen = false, objectsSelecting = false, objectsChecked = emptySet()) }
        if (internal.sidebarShown() && internal.sheet == Tab.Filaments) return
        onTabClicked(Tab.Filaments)
    }

    /** AC12, AC13: sets [slot] (0-based) for the picker's target. Free users: only slot 1 is free, others open the paywall (AC42). */
    fun onSlotPicked(slot: Int) {
        Napier.i(tag = TAG, message = "onSlotPicked")
        val target = internal.slotPicker ?: return
        if (!editing() || slot !in 0 until slotCount(internal)) return
        val apply = { applySlotPick(target = target, slot = slot) }
        if (slot == 0) {
            apply()
        } else {
            update { it.copy(slotPicker = null) }
            gate()?.request(feature = de.crysxd.pocketknife.feature.pro.ProFeature.MultiColor, onGranted = { apply() }) ?: apply()
        }
    }

    private fun applySlotPick(target: SlotPickerTarget, slot: Int) {
        val objects = plateObjects()
        val checked = internal.objectsChecked
        val next = objects.map { o ->
            // An object hit as a whole (its own row, or ticked) sets all its parts; a part row sets that part.
            val whole = if (target.many) o.id in checked else o.id == target.objectId && target.partId == null
            val parts = o.parts.map { p ->
                val hit = whole || (target.many && "${o.id}/${p.id}" in checked) || (!target.many && o.id == target.objectId && p.id == target.partId)
                if (hit) p.copy(filamentSlot = slot) else p
            }
            o.copy(filamentSlot = if (whole) slot else o.filamentSlot, parts = parts)
        }
        // Clones share their filament slot and parts (instances.md AC14): a change on one applies to its whole group.
        val synced = next.fold(next) { acc, o -> if (o.cloneGroup != null && o != objects.first { it.id == o.id }) CloneGroups.syncShared(acc, o) else acc }
        // Items = ticked rows; an object ticked as a whole counts once.
        val wholeObjects = objects.filter { it.id in checked }.map { it.id }.toSet()
        val touched = wholeObjects.size + checked.count { key -> '/' in key && key.substringBefore('/') !in wholeObjects }
        val name = slotName(internal, slot)
        update { it.copy(slotPicker = null, objectsSelecting = if (target.many) false else it.objectsSelecting, objectsChecked = if (target.many) emptySet() else it.objectsChecked) }
        if (synced != objects) {
            pushUndo(before = objects, affectedId = target.objectId, mergeKey = null)
            setPlate(synced)
        }
        showToast(if (target.many) Strings.MultiColor.toastMany(n = slot + 1, count = touched) else Strings.MultiColor.toastSlot(n = slot + 1, name = name))
    }

    /** The slots of an object for its swatch: one colour, or each distinct slot's colour (split swatch). */
    private fun rowSwatch(s: Internal, slots: List<Int>): List<Long> = slots.distinct().map { slotColor(s, it) }

    /**
     * The Objects card (AC11, AC13): one row per object, or per clone group (instances.md AC9: "×12"; the group of the selected clone lists
     * its clones). Expanded, a row lists its parts; a clone group's parts and filament are shared, so a slot set on its row applies to all clones.
     */
    private fun renderObjects(s: Internal): ObjectListState {
        val objects = plateObjects(s)
        val selectedPart = s.selectedPart?.takeIf { it.first == s.session.selectedId }
        val rows = ArrayList<ObjectRowState>()
        for (group in CloneGroups.groups(objects)) {
            val o = group.first()
            val clones = group.size > 1
            val inGroup = group.any { it.id == s.session.selectedId }
            val parts = multiParts(o)
            val expanded = (parts != null || clones) && (o.id in s.objectsExpanded || (clones && inGroup))
            val slots = parts?.map { it.filamentSlot } ?: listOf(singleSlot(o))
            val distinct = slots.distinct()
            val one = distinct.size == 1
            val sub = if (parts != null) Strings.MultiColor.partsCount(parts.size) else Strings.MultiColor.slotSub(n = distinct[0] + 1, filament = slotName(s, distinct[0]))
            rows += ObjectRowState(
                key = o.id,
                objectId = o.id,
                partId = null,
                name = o.name,
                sub = sub,
                swatchColors = rowSwatch(s, slots),
                swatchNumber = if (one) "${distinct[0] + 1}" else "",
                swatchA11y = if (parts != null) Strings.MultiColor.swatchAllA11y(o.name) else Strings.MultiColor.swatchA11y(n = distinct[0] + 1, name = o.name),
                level = 0,
                expandable = parts != null || clones,
                expanded = expanded,
                caretA11y = if (expanded) Strings.MultiColor.COLLAPSE_A11Y else Strings.MultiColor.EXPAND_A11Y,
                selected = !clones && s.session.selectedId == o.id && selectedPart == null,
                checked = o.id in s.objectsChecked,
                checkA11y = Strings.MultiColor.checkA11y(o.name),
                countLabel = if (clones) Strings.Arrange.groupCount(group.size) else null,
            )
            if (expanded) {
                for (p in parts.orEmpty()) {
                    val part = ObjectRowState(
                        key = "${o.id}/${p.id}",
                        objectId = o.id,
                        partId = p.id,
                        name = p.name,
                        sub = Strings.MultiColor.slotSub(n = p.filamentSlot + 1, filament = slotName(s, p.filamentSlot)),
                        swatchColors = listOf(slotColor(s, p.filamentSlot)),
                        swatchNumber = "${p.filamentSlot + 1}",
                        swatchA11y = Strings.MultiColor.swatchA11y(n = p.filamentSlot + 1, name = p.name),
                        level = 1,
                        expandable = false,
                        expanded = false,
                        caretA11y = "",
                        selected = inGroup && selectedPart?.second == p.id,
                        checked = "${o.id}/${p.id}" in s.objectsChecked || o.id in s.objectsChecked,
                        checkA11y = Strings.MultiColor.checkA11y(p.name),
                    )
                    rows += part
                }
                if (clones) {
                    group.forEachIndexed { i, c ->
                        rows += ObjectRowState(
                            key = "clone:${c.id}",
                            objectId = c.id,
                            partId = null,
                            name = Strings.Arrange.cloneRow(i + 1),
                            sub = sub,
                            swatchColors = rowSwatch(s, slots),
                            swatchNumber = if (one) "${distinct[0] + 1}" else "",
                            swatchA11y = Strings.MultiColor.swatchA11y(n = distinct[0] + 1, name = o.name),
                            level = 1,
                            expandable = false,
                            expanded = false,
                            caretA11y = "",
                            selected = s.session.selectedId == c.id && selectedPart == null,
                            checked = o.id in s.objectsChecked,
                            checkA11y = Strings.MultiColor.checkA11y(Strings.Arrange.cloneRow(i + 1)),
                            clone = true,
                        )
                    }
                }
            }
        }
        val partTotal = objects.sumOf { partCount(it) }
        val ticked = s.objectsChecked.size
        val partTicked = s.objectsChecked.any { '/' in it }
        return ObjectListState(
            title = Strings.MultiColor.OBJECTS,
            subtitle = Strings.MultiColor.objectsSubtitle(objects = objects.size, parts = partTotal),
            selectLabel = if (s.objectsSelecting) Strings.MultiColor.CANCEL else Strings.MultiColor.SELECT,
            selecting = s.objectsSelecting,
            rows = rows,
            footer = if (s.objectsSelecting) {
                val whole = ticked > 0 && partTicked.not() && s.phase == Phase.Edit
                ObjectsFooterState(
                    label = Strings.MultiColor.SET_FILAMENT,
                    enabled = ticked > 0,
                    settingsEnabled = whole,
                    deleteEnabled = whole,
                    cutEnabled = ticked > 0 && s.phase == Phase.Edit,
                    cutA11y = Strings.Plates.cutA11y(ticked),
                    settingsA11y = Strings.MultiColor.editSettingsA11y(ticked),
                    deleteA11y = Strings.MultiColor.deleteA11y(ticked),
                )
            } else {
                null
            },
            note = if (s.objectsSelecting) (if (partTicked) Strings.MultiColor.WHOLE_OBJECTS_HINT else Strings.MultiColor.NOTE_SELECT) else Strings.MultiColor.NOTE_PLAIN,
            picker = s.slotPicker?.let { renderPicker(s, it) },
            enabled = s.phase == Phase.Edit,
            doneLabel = Strings.MultiColor.DONE,
            emptyLabel = Strings.NO_MODELS_YET.takeIf { objects.isEmpty() },
        )
    }

    private fun renderPicker(s: Internal, target: SlotPickerTarget): SlotPickerState {
        val objects = plateObjects(s)
        val obj = objects.firstOrNull { it.id == target.objectId }
        val part = obj?.parts?.firstOrNull { it.id == target.partId }
        val label = when {
            target.many -> Strings.MultiColor.pickerMany(s.objectsChecked.size)
            part != null -> if (obj.parts.size > 1) "${obj.name} · ${part.name}" else part.name
            obj != null && multiParts(obj) != null -> Strings.MultiColor.pickerAll(obj.name)
            else -> obj?.name.orEmpty()
        }
        val current: Int? = when {
            target.many -> null
            part != null -> part.filamentSlot
            obj != null -> multiParts(obj)?.map { it.filamentSlot }?.distinct()?.singleOrNull() ?: singleSlot(obj).takeIf { multiParts(obj) == null }
            else -> null
        }
        val badge = if (debugUngated) null else pro?.badge()
        return SlotPickerState(
            anchor = target.anchor,
            target = label,
            rows = List(slotCount(s)) { i ->
                SlotPickerRow(slot = i, number = "${i + 1}", name = slotName(s, i), color = slotColor(s, i), current = i == current, badge = badge.takeIf { i > 0 })
            },
            manageLabel = Strings.MultiColor.MANAGE_FILAMENTS,
        )
    }

    private fun renderObjectsBar(s: Internal): ObjectsBarState {
        val objects = plateObjects(s)
        val parts = objects.sumOf { partCount(it) }
        val used = objects.flatMap { o -> multiParts(o)?.map { it.filamentSlot } ?: listOf(singleSlot(o)) }.distinct().sorted().take(3)
        return ObjectsBarState(
            label = Strings.MultiColor.OBJECTS,
            sub = Strings.MultiColor.partsCount(parts),
            dots = used.map { slotColor(s, it) },
            accessibilityLabel = Strings.MultiColor.barA11y(parts),
        )
    }

    /**
     * Debug only (DebugAutomation `splitObject:I`): no multi-part import exists yet, so this splits the I-th object's binary STL at the middle of its
     * X range into two parts (own mesh files, slots 1 and 2 when there is a second slot) to show parts in the Objects sheet and on the canvas.
     */
    internal suspend fun debugSplitObject(index: Int) {
        val project = internal.project ?: return
        val obj = plateObjects().getOrNull(index) ?: return
        if (obj.parts.isNotEmpty()) return
        val source = repository.meshPath(id = project.id, obj = obj)
        val halves = withContext(ioDispatcher) {
            val bytes = kotlinx.io.files.SystemFileSystem.source(kotlinx.io.files.Path(source)).buffered().use { it.readByteArray() }
            fun int(at: Int) = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8) or ((bytes[at + 2].toInt() and 0xFF) shl 16) or ((bytes[at + 3].toInt() and 0xFF) shl 24)
            val count = int(80)
            if (bytes.size.toLong() != 84L + count * 50L) return@withContext null
            fun x(tri: Int, v: Int) = Float.fromBits(int(84 + tri * 50 + 12 + v * 12))
            val centres = FloatArray(count) { t -> (x(t, 0) + x(t, 1) + x(t, 2)) / 3f }
            val mid = (centres.min() + centres.max()) / 2f
            listOf(0, 1).map { half ->
                val picked = (0 until count).filter { (centres[it] < mid) == (half == 0) }
                ByteArray(84 + picked.size * 50).also { out ->
                    for (i in picked.indices) bytes.copyInto(out, 84 + i * 50, 84 + picked[i] * 50, 84 + picked[i] * 50 + 50)
                    for (b in 0 until 4) out[80 + b] = (picked.size shr (8 * b)).toByte()
                }
            }
        } ?: return
        val parts = halves.mapIndexed { i, data ->
            val id = "p${i + 1}"
            val file = "objects/${obj.id}-$id.stl"
            val part = ProjectPart(id = id, name = if (i == 0) "Left half" else "Right half", meshFile = file, filamentSlot = if (i == 0) 0 else 1.coerceAtMost(slotCount(internal) - 1))
            withContext(ioDispatcher) { kotlinx.io.files.SystemFileSystem.sink(kotlinx.io.files.Path(repository.partPath(id = project.id, part = part))).buffered().use { it.write(data) } }
            part
        }
        Napier.i(tag = TAG, message = "debugSplitObject: ${obj.id} -> ${parts.size} parts")
        val objects = plateObjects()
        setPlate(objects.map { if (it.id == obj.id) it.copy(parts = parts) else it })
    }

    // ---- multi-color slots (multi-color spec AC2-AC7) -----------------------------------------------------------------

    /** Most slots this printer takes: a tool changer one per tool (AC7), everything else 24. */
    private fun maxSlots(resolved: ResolvedProfiles?): Int {
        val printer = resolved?.printer ?: return MAX_SLOTS
        val nozzles = printer["nozzle_diameter"]?.split(',')?.size ?: 1
        return if (nozzles > 1 && !ConfigAssembler.isBblPrinter(printer)) nozzles else MAX_SLOTS
    }

    /**
     * AC55: a tool changer always has at least one slot per tool. Missing slots are copies of slot 1's filament in the next palette colours no
     * slot shows yet; more slots than tools stay (AC23a). The empty plate takes the slots last set up on this printer instead (AC56).
     * Not an undo step. Holds [applyLock].
     */
    private suspend fun padToolSlotsLocked() {
        val resolved = internal.resolved ?: return
        val tools = toolCount(resolved) ?: return
        val ids = resolved.filamentIds
        if (ids.isEmpty() || ids.size >= tools) return
        val remembered = if (internal.project == null && ids.size == 1) {
            withContext(ioDispatcher) { profiles.rememberedToolSlots(printerId = resolved.printerId, tools = tools, fallback = ids.first()) }
        } else {
            null
        }
        val base = remembered?.filaments ?: ids
        val baseColors = remembered?.colors ?: explicitColors(ids.size)
        val added = paddingColors(shown = baseColors, count = tools - base.size)
        Napier.i(tag = TAG, message = "Padded filament slots to $tools for a tool changer (${remembered?.filaments?.size ?: 0} remembered)")
        applySlotsLocked(
            filamentIds = base + added.map { base.first() },
            slotColors = baseColors + added,
            // A remembered slot is the old one only while its filament is the same (its name, snapshot and project changes come along).
            order = base.indices.map { i -> i.takeIf { ids.getOrNull(i) == base[i] } } + added.map { null },
            oldToNew = { it },
            active = internal.activeSlot,
        )
    }

    /** AC55: the next [count] palette colours no slot shows yet. */
    private fun paddingColors(shown: List<Long>, count: Int): List<Long> {
        val all = shown.toMutableList()
        return List(count) { (SLOT_PALETTE.firstOrNull { it !in all } ?: SLOT_PALETTE[all.size % SLOT_PALETTE.size]).also { all += it } }
    }

    /**
     * AC56: an opened project whose slots still are what AC55 made of them (copies of one filament in palette colours, everything prints with
     * slot 1) takes the colours last set up on its printer. Never the filaments: a slot whose remembered filament is another one keeps its
     * colour. Not an undo step. Holds [applyLock].
     */
    private suspend fun adoptToolSlotColorsLocked() {
        val project = internal.project ?: return
        val resolved = internal.resolved ?: return
        val tools = toolCount(resolved) ?: return
        val ids = resolved.filamentIds
        if (ids.size != tools || ids.distinct().size != 1 || project.flush != null) return
        val own = listOf(FilamentColors.of(resolved.filaments.first()))
        if (project.slotColors != own + paddingColors(shown = own, count = tools - 1)) return
        val slotsUsed = project.referencedObjects.any { o -> o.filamentSlot > 0 || o.parts.any { it.filamentSlot > 0 } || o.colorPaintFiles.isNotEmpty() } ||
            project.plates.any { plate -> plate.layerItems.any { it.type == LayerItemType.FilamentChange } }
        if (slotsUsed) return
        val remembered = withContext(ioDispatcher) { profiles.rememberedToolSlots(printerId = resolved.printerId, tools = tools, fallback = ids.first()) } ?: return
        val colors = project.slotColors.mapIndexed { i, color -> remembered.colors.getOrNull(i)?.takeIf { remembered.filaments[i] == ids[i] } ?: color }
        if (colors == project.slotColors) return
        Napier.i(tag = TAG, message = "Untouched slot colors take the ones last set up on the printer")
        applySlotsLocked(filamentIds = ids, slotColors = colors, order = ids.indices.toList(), oldToNew = { it }, active = internal.activeSlot)
    }

    private suspend fun addSlot(filamentId: String): Boolean {
        val ids = internal.resolved?.filamentIds ?: return false
        if (ids.size >= maxSlots(internal.resolved)) return false
        return applySlots(filamentIds = ids + filamentId, slotColors = slotColorsOf(internal), order = ids.indices.toList() + listOf(null), oldToNew = { it }, active = ids.size)
    }

    /** What a removed slot needs to come back exactly as it was (AC6 Undo). */
    private class RemovedSlot(
        val index: Int,
        val active: Int,
        val project: ProjectFile,
        val names: de.crysxd.pocketknife.feature.project.ProfileNames,
        val changes: ProjectChanges,
        val snapshots: de.crysxd.pocketknife.feature.project.ProjectSnapshots,
        /** The filament ids after the removal: Undo applies only while the slots are still those. */
        val afterIds: List<String>,
        /**
         * Colour paint of the meshes ("<object id>" / "<object id>-<part id>") before and after the removal's remap; Undo points a mesh back to its old
         * file only while it still has the remapped one (color-painting AC22). Null = no colour paint.
         */
        val paintBefore: Map<String, String?> = emptyMap(),
        val paintAfter: Map<String, String?> = emptyMap(),
    )

    private var removedSlot: RemovedSlot? = null

    /** The empty plate's removed slot (multi-color AC54): the scratch set before the removal. */
    private class RemovedScratchSlot(val draft: ProjectProfileSet, val active: Int, val afterIds: List<String>)

    private var removedScratch: RemovedScratchSlot? = null

    /** Colour paint refs of every mesh of [project] by mesh key ("<object id>" / "<object id>-<part id>"). */
    private fun paintRefs(project: ProjectFile): Map<String, String?> = buildMap {
        project.referencedObjects.forEach { o ->
            put(o.id, o.colorPaint)
            o.parts.forEach { put("${o.id}-${it.id}", it.colorPaint) }
        }
    }

    /**
     * AC6: what printed with the slot (parts, filament-change items) moves to [replacement] (0-based, before the shift; it used to be
     * slot 1), higher slots shift down. The last slot stays. Undo: [undoRemoveSlot].
     */
    private suspend fun removeSlot(index: Int, replacement: Int, paintState: ((Int) -> Int)? = null): Boolean {
        val ids = internal.resolved?.filamentIds ?: return false
        if (ids.size <= 1 || index !in ids.indices) return false
        val before = internal.project
        val draftBefore = internal.draft.takeIf { before == null }
        val old = internal.resolved
        val activeBefore = internal.activeSlot
        val order = ids.indices.filter { it != index }
        val target = replacement.takeIf { it in ids.indices && it != index } ?: if (index == 0) 1 else 0
        val newTarget = if (target > index) target - 1 else target
        val colors = slotColorsOf(internal).filterIndexed { i, _ -> i != index }
        val applied = applySlots(
            filamentIds = order.map { ids[it] },
            slotColors = colors,
            order = order,
            oldToNew = { i -> when { i == index -> newTarget; i > index -> i - 1; else -> i } },
            active = newTarget,
            paintState = paintState,
        )
        // Only the latest removal can be undone: each record clears the other.
        if (applied && draftBefore != null) {
            removedScratch = RemovedScratchSlot(draft = draftBefore, active = activeBefore, afterIds = order.map { ids[it] })
            removedSlot = null
        }
        if (applied && before != null && old != null) {
            removedScratch = null
            removedSlot = RemovedSlot(
                paintBefore = paintRefs(before),
                paintAfter = internal.project?.let { paintRefs(it) }.orEmpty(),
                index = index,
                active = activeBefore,
                project = before,
                names = old.names,
                changes = old.changes,
                snapshots = old.snapshots,
                afterIds = order.map { ids[it] },
            )
        }
        return applied
    }

    /**
     * AC6 Undo: the slot comes back at its index with its filament, colour, project changes, flush rows and columns, the parts that used it
     * and the active slot. Objects and parts that still exist get their old slot back; ones added since keep theirs.
     */
    private suspend fun undoRemoveSlot(): Boolean {
        removedScratch?.let { scratch ->
            removedScratch = null
            return applyLock.withLock {
                if (internal.project != null || internal.resolved?.filamentIds != scratch.afterIds) return@withLock false
                val resolved = withContext(ioDispatcher) { profiles.resolve(scratch.draft).getOrNull() } ?: return@withLock false
                update { it.copy(draft = scratch.draft, activeSlot = scratch.active.coerceIn(0, scratch.draft.filamentIds.size - 1)) }
                publish(resolved = resolved, reason = StaleReason.Filament, pending = internal.pendingTransfer)
                true
            }
        }
        val undo = removedSlot ?: return false
        removedSlot = null
        return applyLock.withLock {
            val project = internal.project ?: return@withLock false
            if (internal.resolved?.filamentIds != undo.afterIds) return@withLock false
            val slotOf = undo.project.referencedObjects.associate { o -> o.id to (o.filamentSlot to o.parts.associate { it.id to it.filamentSlot }) }
            val restored = project.copy(
                filamentIds = undo.project.filamentIds,
                profileNames = undo.names,
                changes = undo.changes,
                slotColors = undo.project.slotColors,
                flush = undo.project.flush,
            ).mapAllObjects { o ->
                val old = slotOf[o.id] ?: return@mapAllObjects o
                // Colour paint points back at its old file where the removal's remap is still what the mesh has (AC22).
                fun paint(key: String, current: String?): String? = if (undo.paintAfter.containsKey(key) && undo.paintAfter[key] == current && undo.paintBefore.containsKey(key)) undo.paintBefore[key] else current
                o.copy(
                    filamentSlot = old.first,
                    colorPaint = paint(o.id, o.colorPaint),
                    parts = o.parts.map { it.copy(filamentSlot = old.second[it.id] ?: it.filamentSlot, colorPaint = paint("${o.id}-${it.id}", it.colorPaint)) },
                )
            }.let { restoredObjects ->
                val oldItems = undo.project.plates.flatMap { it.layerItems }
                restoredObjects.mapAllLayerItems { item -> oldItems.firstOrNull { it.id == item.id }?.let { item.copy(slot = it.slot) } ?: item }
            }
            val resolved = withContext(ioDispatcher) { profiles.resolve(restored, undo.snapshots).getOrNull() } ?: return@withLock false
            Napier.i(tag = TAG, message = "Filament slots: restored slot ${undo.index + 1}")
            if (internal.phase is Phase.Slicing) cancelSlice()
            update { it.copy(project = restored, activeSlot = undo.active.coerceIn(0, restored.filamentIds.size - 1)) }
            publish(resolved = resolved, reason = StaleReason.Filament, pending = internal.pendingTransfer)
            true
        }
    }

    /** AC5: swaps two slots; parts keep their filament (their slot numbers follow). */
    private suspend fun moveSlot(index: Int, delta: Int): Boolean {
        val ids = internal.resolved?.filamentIds ?: return false
        val other = index + delta
        if (index !in ids.indices || other !in ids.indices) return false
        val order = ids.indices.map { when (it) { index -> other; other -> index; else -> it } }
        val colors = explicitColors(ids.size).let { c -> order.map { c[it] } }
        return applySlots(
            filamentIds = order.map { ids[it] },
            slotColors = colors,
            order = order,
            oldToNew = { i -> when (i) { index -> other; other -> index; else -> i } },
            active = other,
        )
    }

    /** AC4: only the slot's display colour, never the profile. */
    private suspend fun setSlotColor(index: Int, argb: Long): Boolean {
        val ids = internal.resolved?.filamentIds ?: return false
        if (index !in ids.indices) return false
        val colors = explicitColors(ids.size).toMutableList().also { it[index] = argb }
        return applySlots(filamentIds = ids, slotColors = colors, order = ids.indices.toList(), oldToNew = { it }, active = internal.activeSlot)
    }

    /** AC8: a colour picked in the filament editor replaces the slot's own colour (without one, slot 1 follows its filament anyway). */
    private suspend fun setEditedSlotColor(edit: SlotColorEdit): Boolean {
        if (edit.index == 0 && slotColorsOf(internal).isEmpty()) return true
        val saved = internal.resolved?.savedFilaments?.getOrNull(edit.index) ?: return false
        return setSlotColor(index = edit.index, argb = edit.argb ?: FilamentColors.of(saved))
    }

    /** AC2: a picked filament brings its colour; an explicit slot colour gives way to it. */
    private fun resetSlotColor(index: Int) {
        val stored = slotColorsOf(internal)
        if (index >= stored.size) return
        val filament = internal.resolved?.filaments?.getOrNull(index) ?: return
        val colors = stored.toMutableList().also { it[index] = FilamentColors.of(filament) }
        if (internal.project == null) {
            update { it.copy(draft = it.draft?.copy(slotColors = colors)) }
            return
        }
        update { it.copy(project = it.project?.copy(slotColors = colors)) }
        plateChanged()
    }

    /** The slot colours with every slot filled in (an implicit one = its filament's colour). */
    private fun explicitColors(size: Int): List<Long> {
        val stored = slotColorsOf(internal)
        val filaments = internal.resolved?.filaments.orEmpty()
        return List(size) { i -> stored.getOrNull(i) ?: filaments.getOrNull(i)?.let { FilamentColors.of(it) } ?: 0xFFFF9A4DL }
    }

    /**
     * Rewrites the project's slots: [filamentIds] / [slotColors] are the new lists, [order] = for each new slot the old slot it comes from (null =
     * new), [oldToNew] maps the objects' and parts' old slot numbers. Names, snapshots and per-slot changes follow [order]. Re-resolves and saves.
     */
    private suspend fun applySlots(
        filamentIds: List<String>,
        slotColors: List<Long>,
        order: List<Int?>,
        oldToNew: (Int) -> Int,
        active: Int,
        /** Colour paint (color-painting AC22): the new state (0 = the part's slot, else a 1-based slot) of old slot [it] (0-based); default = its new slot. */
        paintState: ((Int) -> Int)? = null,
    ): Boolean = applyLock.withLock { applySlotsLocked(filamentIds = filamentIds, slotColors = slotColors, order = order, oldToNew = oldToNew, active = active, paintState = paintState) }

    /** [applySlots] for callers that hold [applyLock]. */
    private suspend fun applySlotsLocked(
        filamentIds: List<String>,
        slotColors: List<Long>,
        order: List<Int?>,
        oldToNew: (Int) -> Int,
        active: Int,
        paintState: ((Int) -> Int)? = null,
    ): Boolean {
        val old = internal.resolved ?: return false
        val project = internal.project ?: return applyScratchSlots(old = old, filamentIds = filamentIds, slotColors = slotColors, order = order, active = active)
        // Colour paint follows the slots: the engine rewrites the PKP3 files (new immutable files, undo points back); no-op when no state changes.
        val stateMap = List(PaintSession.COLOR_STATES + 1) { st ->
            if (st == 0) 0 else (paintState?.invoke(st - 1) ?: (oldToNew(st - 1).coerceAtLeast(0) + 1)).coerceIn(0, PaintSession.COLOR_STATES)
        }
        val remapped: Map<String, String?> = if (stateMap.withIndex().all { it.index == it.value }) {
            emptyMap()
        } else {
            val refs = (project.referencedObjects + listOfNotNull(internal.copied)).flatMap { it.colorPaintFiles }.distinct()
            val bridge = paintBridge
            if (refs.isEmpty() || bridge == null) {
                emptyMap()
            } else {
                val done = withContext(ioDispatcher) { runCatching { paintStorage.remapColor(projectId = project.id, bridge = bridge, map = stateMap, refs = refs) } }
                val list = done.getOrNull() ?: run {
                    Napier.w(tag = TAG, message = "Filament slots: the colour paint could not follow, nothing changed", throwable = done.exceptionOrNull())
                    return false
                }
                refs.zip(list).toMap()
            }
        }
        fun follow(o: ProjectObject) = o.copy(
            filamentSlot = oldToNew(o.filamentSlot).coerceAtLeast(0),
            colorPaint = o.colorPaint?.let { remapped[it] ?: if (remapped.containsKey(it)) null else it },
            parts = o.parts.map { it.copy(filamentSlot = oldToNew(it.filamentSlot).coerceAtLeast(0), colorPaint = it.colorPaint?.let { ref -> remapped[ref] ?: if (remapped.containsKey(ref)) null else ref }) },
        )
        fun <T> reorder(list: List<T>, fill: () -> T): List<T> = order.map { o -> if (o != null && o < list.size) list[o] else fill() }
        val changes = old.changes.copy(filaments = if (old.changes.filaments.isEmpty()) emptyList() else reorder(old.changes.filaments) { emptyMap() })
        val next = project.copy(
            filamentIds = filamentIds,
            profileNames = old.names.copy(filaments = reorder(old.names.filaments) { FilamentLabel(name = "", color = 0) }),
            changes = changes,
            slotColors = slotColors,
        ).mapAllObjects(::follow).mapAllLayerItems { if (it.type == LayerItemType.FilamentChange) it.copy(slot = oldToNew(it.slot).coerceAtLeast(0)) else it }
        val snapshots = old.snapshots.copy(filaments = reorder(old.snapshots.filaments) { emptyMap() })
        val resolved = withContext(ioDispatcher) { profiles.resolve(next, snapshots).getOrNull() } ?: return false
        Napier.i(tag = TAG, message = "Filament slots: ${old.filamentIds.size} -> ${filamentIds.size}, active ${active + 1}")
        // AC51: an edited flush matrix follows the slots (permuted, a row and column dropped or added from the colours).
        val colors = List(filamentIds.size) { i -> slotColors.getOrNull(i) ?: resolved.filaments.getOrNull(i)?.let { FilamentColors.of(it) } ?: DEFAULT_FILAMENT_COLOR }
        val flush = reshapedFlush(flush = project.flush, oldN = old.filamentIds.size, order = order, resolved = resolved, colors = colors)
        val flushed = next.copy(flush = flush)
        if (internal.phase is Phase.Slicing) cancelSlice()
        update { it.copy(project = flushed, copied = it.copied?.let(::follow), activeSlot = active.coerceIn(0, filamentIds.size - 1)) }
        publish(resolved = resolved, reason = StaleReason.Filament, pending = internal.pendingTransfer)
        return true
    }

    /** [applySlots] on the empty plate (multi-color AC54): the scratch set takes the slots, there are no objects or paint to follow. Holds [applyLock]. */
    private suspend fun applyScratchSlots(old: ResolvedProfiles, filamentIds: List<String>, slotColors: List<Long>, order: List<Int?>, active: Int): Boolean {
        val draft = internal.draft ?: return false
        fun <T> reorder(list: List<T>, fill: () -> T): List<T> = order.map { o -> if (o != null && o < list.size) list[o] else fill() }
        val set = draft.copy(
            filamentIds = filamentIds,
            names = old.names.copy(filaments = reorder(old.names.filaments) { FilamentLabel(name = "", color = 0) }),
            changes = old.changes.copy(filaments = if (old.changes.filaments.isEmpty()) emptyList() else reorder(old.changes.filaments) { emptyMap() }),
            snapshots = old.snapshots.copy(filaments = reorder(old.snapshots.filaments) { emptyMap() }),
            slotColors = slotColors,
        )
        val resolved = withContext(ioDispatcher) { profiles.resolve(set).getOrNull() } ?: return false
        Napier.i(tag = TAG, message = "Filament slots (empty plate): ${old.filamentIds.size} -> ${filamentIds.size}, active ${active + 1}")
        val colors = List(filamentIds.size) { i -> slotColors.getOrNull(i) ?: resolved.filaments.getOrNull(i)?.let { FilamentColors.of(it) } ?: DEFAULT_FILAMENT_COLOR }
        val flush = reshapedFlush(flush = draft.flush, oldN = old.filamentIds.size, order = order, resolved = resolved, colors = colors)
        update { it.copy(draft = set.copy(flush = flush), activeSlot = active.coerceIn(0, filamentIds.size - 1)) }
        publish(resolved = resolved, reason = StaleReason.Filament, pending = internal.pendingTransfer)
        return true
    }

    /** What the Filaments tab shows for the slots (FilamentsViewModel.setSlots). */
    private fun slotsOf(s: Internal): FilamentSlots? {
        val resolved = s.resolved ?: return null
        val project = s.project
        val objects = project?.allObjects.orEmpty()
        // Colour paint counts as use (color-painting AC22): removing a painted slot asks for a replacement.
        val painted = if (s.project == null) emptySet() else objects.flatMap { paintedSlots(s, it) }.toSet()
        val slots = resolved.filamentIds.mapIndexed { i, id ->
            val users = objects.flatMap { o ->
                if (o.parts.isEmpty()) listOfNotNull(o.name.takeIf { o.filamentSlot == i })
                else o.parts.filter { it.filamentSlot == i }.map { Strings.MultiColor.partOf(part = it.name, obj = o.name) }
            }
            FilamentSlot(
                filamentId = id,
                used = users.isNotEmpty() || i in painted || project?.plates.orEmpty().flatMap { it.layerItems }.any { it.type == LayerItemType.FilamentChange && it.slot == i },
                name = resolved.names.filaments.getOrNull(i)?.name.orEmpty(),
                color = slotColorsOf(s).getOrNull(i) ?: FilamentColors.of(resolved.filaments.getOrNull(i).orEmpty()),
                users = users,
                filamentColor = FilamentColors.of(resolved.filaments.getOrNull(i).orEmpty()),
            )
        }
        val max = maxSlots(resolved)
        val nozzles = resolved.printer["nozzle_diameter"]?.split(',')?.size ?: 1
        return FilamentSlots(
            slots = slots,
            active = s.activeSlot.coerceIn(0, slots.size - 1),
            maxSlots = max,
            fixed = max < MAX_SLOTS && nozzles > 1,
            canAdd = slots.size < max,
        )
    }

    /** Reactions to the print profile list (pick, editor Done, reset, delete); the project follows (print-settings AC3, AC5, AC8). False = not applied. */
    private suspend fun onPrintEvent(event: PrintEvent): Boolean {
        val printerId = internal.resolved?.printerId ?: return false
        val current = internal.resolved?.printProfileId
        fun plan(update: ChangesUpdate) = ChangePlan(updates = mapOf(ChangeKind.Print to update))
        return when (event) {
            is PrintEvent.Selected ->
                applyProfiles(printerId = printerId, filamentId = null, printId = event.id, edited = false, reason = StaleReason.Print, plan = ChangePlan(carry = mapOf(ChangeKind.Print to event.carry)))
            // The sheet stays open after a pick.
            is PrintEvent.Edited -> when {
                // A library profile saved from the list: the project moves from the preset to the new profile.
                event.replacesRef != null && event.replacesRef == current ->
                    applyProfiles(printerId = printerId, filamentId = null, printId = event.id, edited = true, reason = StaleReason.Print, plan = plan(event.update))
                event.id == current -> applyProfiles(printerId = printerId, filamentId = null, printId = null, edited = true, reason = StaleReason.Print, plan = plan(event.update))
                else -> event.update !is ChangesUpdate.Set
            }
            is PrintEvent.ProjectOnlySaved -> if (event.oldId == current) {
                applyProfiles(printerId = printerId, filamentId = null, printId = event.id, edited = true, reason = StaleReason.Print, plan = ChangePlan(carry = mapOf(ChangeKind.Print to Carry.Keep)))
            } else {
                true
            }
            is PrintEvent.Deleted -> if (event.id == current) {
                val default = profiles.printers.defaultPrintOf(printerId) ?: Library.SEED_PRINT
                applyProfiles(
                    printerId = printerId,
                    filamentId = null,
                    printId = ProfileRef.formatPreset(default),
                    edited = true,
                    reason = StaleReason.Print,
                    plan = ChangePlan(carry = mapOf(ChangeKind.Print to Carry.Discard)),
                )
            } else {
                true
            }
        }
    }

    /**
     * Debug (`PK_DEBUG` command `orphan:KIND`, KIND = printer | filament | print): deletes the profile the project uses behind its back (a printer: a copy
     * stays; a filament / print profile: a custom one is created and picked first) and resolves again, so the project runs on its snapshot and the sheet
     * shows the "Project only" row (project-changes AC17).
     */
    internal suspend fun debugOrphan(kind: String) {
        val resolved = internal.resolved ?: return
        when (kind) {
            "printer" -> withContext(ioDispatcher) {
                profiles.printers.duplicate(resolved.printerId).getOrThrow()
                profiles.printers.delete(resolved.printerId).getOrThrow()
            }
            "filament" -> {
                val created = withContext(ioDispatcher) { profiles.filaments.createCustom().getOrThrow() }
                onFilamentEvent(FilamentEvent.Selected(created.id))
                withContext(ioDispatcher) { profiles.filaments.delete(created.id).getOrThrow() }
            }
            "print" -> {
                val created = withContext(ioDispatcher) { profiles.prints.createCustom().getOrThrow() }
                onPrintEvent(PrintEvent.Selected(created.id))
                withContext(ioDispatcher) { profiles.prints.delete(created.id).getOrThrow() }
            }
            else -> return
        }
        val now = internal.resolved ?: return
        applyProfiles(printerId = now.printerId, filamentId = null, printId = null, edited = true, reason = StaleReason.Printer)
    }

    /** A printer, filament or print profile was picked in its sheet: the sheet closes, back to the slice screen. */
    private fun closeSheetAfterPick(applied: Boolean) {
        if (applied) update { it.copy(sheet = null) }
    }

    private enum class StaleReason { Printer, Filament, Print }

    /**
     * What an apply does with the project's changes: [carry] = kinds the user switched explicitly (Transfer / Discard); [updates] = changes
     * set / cleared in place. A kind switched without either (the printer change moved the filament or print profile, AC10) discards its
     * changes and asks.
     */
    private class ChangePlan(
        val carry: Map<ChangeKind, Carry> = emptyMap(),
        val updates: Map<ChangeKind, ChangesUpdate> = emptyMap(),
    )

    /** AC10: Transfer applies the changes the switch dropped (moved onto the profiles the project uses now), Discard keeps them dropped. */
    fun onChangesPromptPicked(action: SwitchAction) {
        Napier.i(tag = TAG, message = "onChangesPromptPicked(action=$action)")
        val pending = internal.pendingTransfer ?: return
        update { it.copy(pendingTransfer = null) }
        scope.launch { settlePending(pending = pending, transfer = action == SwitchAction.Transfer) }
    }

    /**
     * Answers the AC10 prompt: with [transfer] the dropped changes of [pending] are recomputed against the saved profiles the project uses
     * now (a second printer switch or an edit while the prompt was up must not apply values relative to a stale profile) and set below the
     * newer changes; the stored pending transfer is removed either way.
     */
    private suspend fun settlePending(pending: PendingTransfer, transfer: Boolean) = applyLock.withLock {
        val old = internal.resolved ?: return@withLock
        var next = old.changes
        if (transfer) {
            for (kind in ChangeKind.entries) {
                if (pending.changes.of(kind).isEmpty()) continue
                val candidate = pending.changes.transferredTo(kind = kind, oldSaved = pending.oldSaved.of(kind), newSaved = old.savedOf(kind)).of(kind)
                next = next.with(kind, candidate + next.of(kind))
            }
        }
        val resolved = old.withChanges(next)
        if (resolved.changes != old.changes) {
            // The slice result is stale because of the kinds that actually changed (a filament-only transfer says "filament").
            val changed = ChangeKind.entries.filter { resolved.changes.of(it) != old.changes.of(it) }
            val reason = when {
                filamentOnly(changed) -> StaleReason.Filament
                ChangeKind.Print in changed -> StaleReason.Print
                else -> StaleReason.Printer
            }
            publish(resolved = resolved, reason = reason, pending = null)
        } else {
            // Nothing changed: only the stored pending transfer goes.
            val project = internal.project ?: return@withLock
            val saved = withContext(ioDispatcher) { persistProfiles(project = project, resolved = old, pending = null) }
            update { it.copy(project = saved.withPlateOf(it.project)) }
        }
    }

    /** Saved values of the project's profile of [kind] (id null) or of profile [id] resolved for the project; the sheet of AC9 compares against them. */
    private suspend fun savedOf(kind: ChangeKind, id: String?): Map<String, String>? {
        val old = internal.resolved ?: return null
        val slot = if (kind == ChangeKind.Filament) internal.activeSlot.coerceIn(0, (old.filamentIds.size - 1).coerceAtLeast(0)) else 0
        fun ResolvedProfiles.saved() = if (kind == ChangeKind.Filament) savedFilaments.getOrNull(slot).orEmpty() else savedOf(kind)
        if (id == null) return old.saved()
        val resolved = withContext(ioDispatcher) {
            profiles.resolveWithPrinter(
                printerId = if (kind == ChangeKind.Printer) id else old.printerId,
                printProfileId = if (kind == ChangeKind.Print) id else old.printProfileId,
                filamentIds = if (kind == ChangeKind.Filament) old.filamentIds.mapIndexed { i, ref -> if (i == slot) id else ref } else old.filamentIds,
                names = old.names,
            ).getOrNull()
        }
        return resolved?.saved()
    }

    /** AC10: one block per affected profile; the names are the old profiles in kind order (a merged second switch can break the pairing, then the kind names the block). */
    private fun changesPromptOf(pending: PendingTransfer): SwitchPromptState {
        val kinds = ChangeKind.entries.filter { pending.changes.of(it).isNotEmpty() }
        val named = kinds.size == pending.names.size
        val groups = kinds.mapIndexed { i, kind ->
            ChangeList.profile(
                name = if (named) pending.names[i] else kind.name,
                kind = kind,
                changes = pending.changes.of(kind),
                saved = pending.oldSaved.of(kind),
            )
        }
        return SwitchPromptState(
            title = Strings.Changes.autoTitle(first = pending.names.first(), second = pending.names.getOrNull(1)),
            message = Strings.Changes.AUTO_MESSAGE,
            groups = groups,
            canDismiss = false,
            actions = listOf(
                SwitchPromptAction(SwitchAction.Transfer, Strings.Changes.TRANSFER, destructive = false),
                SwitchPromptAction(SwitchAction.Discard, Strings.Changes.DISCARD, destructive = true),
            ),
        )
    }

    /** A second automatic switch while the prompt is up adds to it: both lists of dropped changes are answered together. */
    private fun PendingTransfer.merged(other: PendingTransfer): PendingTransfer {
        var changes = changes
        var oldSaved = oldSaved
        for (kind in ChangeKind.entries) {
            changes = changes.with(kind, this.changes.of(kind) + other.changes.of(kind))
            // The first profile the changes came from wins: the move is recomputed from there.
            oldSaved = oldSaved.with(kind, other.oldSaved.of(kind) + this.oldSaved.of(kind))
        }
        return PendingTransfer(changes = changes, oldSaved = oldSaved, names = (names + other.names).distinct())
    }

    /** AC8: the "Switched to ..." toast is tapped or dismissed. */

    /**
     * The project uses [printerId] now (AC1) and / or [filamentId] (AC3; null = keep its filament), or its printer / filament was
     * [edited] (AC21, AC9): re-resolve in one pass (the print preset and the filament are both checked against the printer, AC8), store the
     * refs and snapshot once, cancel a running slice and mark an existing result stale (AC24).
     */
    private suspend fun applyProfiles(
        printerId: String,
        filamentId: String?,
        printId: String?,
        edited: Boolean,
        reason: StaleReason,
        plan: ChangePlan = ChangePlan(),
        /** Multi-color: the slot [filamentId] goes into and [plan]'s filament changes are for (0 = the first). */
        filamentSlot: Int = 0,
        /** [filamentId] goes into every slot with this filament. */
        replacedFilament: String? = null,
    ): Boolean = applyLock.withLock {
        applyProfilesLocked(
            printerId = printerId,
            filamentId = filamentId,
            printId = printId,
            edited = edited,
            reason = reason,
            plan = plan,
            filamentSlot = filamentSlot,
            replacedFilament = replacedFilament,
        )
    }

    /** True when the project uses the result (or nothing had to change); false when the profiles did not resolve and the project stays as it was. */
    private suspend fun applyProfilesLocked(
        printerId: String,
        filamentId: String?,
        printId: String?,
        edited: Boolean,
        reason: StaleReason,
        plan: ChangePlan,
        filamentSlot: Int = 0,
        replacedFilament: String? = null,
    ): Boolean {
        val old = internal.resolved
        if (!edited && old?.printerId == printerId && (filamentId == null || filamentId == old.filamentIds.getOrNull(filamentSlot)) && (printId == null || printId == old.printProfileId)) return true
        val project = internal.project
        if (internal.phase is Phase.Slicing) cancelSlice()
        fun filamentIds(current: List<String>) = when {
            filamentId == null -> current
            replacedFilament != null -> current.map { if (it == replacedFilament) filamentId else it }
            filamentSlot <= 0 || current.isEmpty() -> listOf(filamentId) + current.drop(1)
            filamentSlot < current.size -> current.toMutableList().also { it[filamentSlot] = filamentId }
            else -> current + filamentId
        }
        // Changes set / cleared in place first; switched kinds are settled after the new profiles are known.
        var changes = old?.changes ?: project?.changes ?: internal.draft?.changes ?: ProjectChanges()
        val oldIds = old?.filamentIds ?: project?.filamentIds ?: internal.draft?.filamentIds.orEmpty()
        fun ProjectChanges.changed(kind: ChangeKind, values: Map<String, String>, ids: List<String>) =
            if (kind == ChangeKind.Filament && ids.isNotEmpty()) withFilament(slot = filamentSlot, values = values, filamentIds = ids) else with(kind, values)
        for ((kind, update) in plan.updates) {
            changes = when (update) {
                ChangesUpdate.Keep -> changes
                ChangesUpdate.Clear -> changes.changed(kind = kind, values = emptyMap(), ids = oldIds)
                is ChangesUpdate.Set -> changes.changed(kind = kind, values = update.values, ids = oldIds)
            }
        }
        val resolved0 = withContext(ioDispatcher) {
            when {
                old != null -> profiles.resolveWithPrinter(printerId = printerId, printProfileId = printId ?: old.printProfileId, filamentIds = filamentIds(old.filamentIds), names = old.names, changes = changes, previous = old)
                project != null -> profiles.resolveWithPrinter(printerId = printerId, printProfileId = printId ?: project.printProfileId, filamentIds = filamentIds(project.filamentIds), names = project.profileNames, changes = changes)
                else -> profiles.newProjectProfiles().mapCatching { profiles.resolve(it).getOrThrow() }
            }.getOrNull()
        }
        if (resolved0 == null) {
            // The list must not show a printer the project does not use.
            printers.setSelected(old?.printerId)
            return false
        }
        // Nozzle and plate AC14: a printer switch keeps the project's plate type only when the new printer offers it.
        if (old != null && resolved0.printerId != old.printerId) {
            val kept = project?.plateType?.let { ProjectPlateType.keptOnPrinterSwitch(it, withContext(ioDispatcher) { profiles.printerPlates(resolved0.printerId) }) }
            if (kept != project?.plateType) update { it.copy(project = it.project?.copy(plateType = kept)) }
        }
        var resolved = resolved0
        var newPending: PendingTransfer? = null
        if (old != null) {
            val switched = mapOf(
                ChangeKind.Printer to (resolved0.printerId != old.printerId),
                ChangeKind.Filament to (resolved0.filamentIds.getOrNull(filamentSlot) != old.filamentIds.getOrNull(filamentSlot)),
                ChangeKind.Print to (resolved0.printProfileId != old.printProfileId),
            )
            var settled = changes
            var transferred = ProjectChanges()
            var transferredFrom = ProjectChanges()
            val auto = mutableListOf<String>()
            // Multi-color: another slot's filament the printer change moved takes its changes along; one that is also in this slot follows this slot.
            old.filamentIds.forEachIndexed { i, id ->
                val own = settled.filamentOf(i)
                if (i == filamentSlot || own.isEmpty() || resolved0.filamentIds.getOrNull(i) == id) return@forEachIndexed
                val moved = if (id == old.filamentIds.getOrNull(filamentSlot)) {
                    emptyMap()
                } else {
                    ChangeTransfer.filament(changes = own, oldSaved = old.savedFilaments.getOrNull(i).orEmpty(), newSaved = resolved0.savedFilaments.getOrNull(i).orEmpty())
                }
                settled = settled.copy(filaments = resolved0.filamentIds.indices.map { if (it == i) moved else settled.filamentOf(it) })
            }
            for (kind in ChangeKind.entries) {
                val current = if (kind == ChangeKind.Filament) changes.filamentOf(filamentSlot) else changes.of(kind)
                if (switched.getValue(kind) != true || current.isEmpty()) continue
                val candidate = if (kind == ChangeKind.Filament) {
                    ChangeTransfer.filament(
                        changes = current,
                        oldSaved = old.savedFilaments.getOrNull(filamentSlot).orEmpty(),
                        newSaved = resolved0.savedFilaments.getOrNull(filamentSlot).orEmpty(),
                    )
                } else {
                    changes.transferredTo(kind = kind, oldSaved = old.savedOf(kind), newSaved = resolved0.savedOf(kind)).of(kind)
                }
                // Dropped changes only leave this slot: another slot that still has the filament keeps them.
                fun dropped() = if (kind == ChangeKind.Filament) {
                    settled.copy(filaments = resolved0.filamentIds.indices.map { if (it == filamentSlot) emptyMap() else settled.filamentOf(it) })
                } else {
                    settled.with(kind, emptyMap())
                }
                when (plan.carry[kind]) {
                    Carry.Transfer -> settled = settled.changed(kind = kind, values = candidate, ids = resolved0.filamentIds)
                    Carry.Discard -> settled = dropped()
                    Carry.Keep -> Unit
                    null -> {
                        settled = dropped()
                        // Stored as it was on the old profile; Transfer moves it again against the then current profiles.
                        transferred = transferred.with(kind, changes.of(kind))
                        transferredFrom = transferredFrom.with(kind, old.savedOf(kind).filterKeys { it in changes.of(kind) })
                        auto += old.nameOf(kind)
                    }
                }
            }
            resolved = resolved0.withChanges(settled)
            if (auto.isNotEmpty() && !transferred.isEmpty) newPending = PendingTransfer(changes = transferred, oldSaved = transferredFrom, names = auto)
        } else {
            resolved = resolved0.withChanges(changes)
        }
        val existing = internal.pendingTransfer
        val effective = if (newPending != null) existing?.merged(newPending) ?: newPending else existing
        publish(resolved = resolved, reason = reason, pending = effective)
        return true
    }

    /** Stores [resolved] in the project (refs, snapshot, changes) and the state; stops a running slice and marks a result stale (AC24). */
    private suspend fun publish(
        resolved: ResolvedProfiles,
        reason: StaleReason,
        /** The pending AC10 transfer after this publish (stored in the project, null = none). */
        pending: PendingTransfer?,
    ) {
        val project = internal.project
        // AC26: a printer switch re-bases the plate; the undo steps no longer apply.
        val printerChanged = internal.resolved != null && internal.resolved?.printerId != resolved.printerId
        Napier.i(
            tag = TAG,
            message = "Project profiles applied (${reason.name}): printer ${resolved.printerId}, print ${resolved.printProfileId}, " +
                "filaments ${resolved.filamentIds}, pending transfer=${pending != null}",
        )
        if (printerChanged) undoStack.clear()
        val entries = withContext(ioDispatcher) { profiles.sheetEntries(resolved).getOrNull() }
        val saved = project?.let { withContext(ioDispatcher) { persistProfiles(project = it, resolved = resolved, pending = pending) } }
        // A slice that started while the profiles resolved assembled the old config: stop it, its result would look current.
        if (internal.phase is Phase.Slicing) cancelSlice()
        // A shown result no longer matches the settings: back to the slice state (was a stale banner + "Slice again").
        val dropPreview = internal.phase is Phase.Preview
        if (dropPreview) {
            revealJob?.cancel()
            discardPreviewFiles()
        }
        // Multi-plate AC15: the other plates' results no longer match the settings either.
        discardOtherResults()
        update {
            it.copy(
                project = saved?.withPlateOf(it.project) ?: it.project,
                undoAvailable = it.undoAvailable && !printerChanged,
                resolved = resolved.copy(snapshotChanged = false, fallback = false),
                entries = entries ?: it.entries,
                pendingTransfer = pending,
                draft = if (it.project == null) {
                    ProjectProfileSet(
                        printerId = resolved.printerId,
                        printProfileId = resolved.printProfileId,
                        filamentIds = resolved.filamentIds,
                        names = resolved.names,
                        snapshots = resolved.snapshots,
                        changes = resolved.changes,
                        pendingTransfer = pending,
                        slotColors = it.draft?.slotColors.orEmpty(),
                        flush = it.draft?.flush,
                    )
                } else {
                    it.draft
                },
                phase = if (it.phase is Phase.Preview) Phase.Edit else it.phase,
            )
        }
        pruneOverrides()
        // A printer switch (or a changed tool count) to a tool changer pads the slots (AC55).
        padToolSlotsLocked()
    }

    /** A profile switch keeps the object overrides whose keys are still valid per-object keys and drops the rest (arrange-objects AC24). */
    private fun pruneOverrides() {
        val project = internal.project ?: return
        val pruned = project.mapAllObjects { o -> ObjectOverrides.pruned(o.overrides).let { if (it === o.overrides) o else o.copy(overrides = it) } }
        if (pruned.plates == project.plates && pruned.clipboard == project.clipboard) return
        update { it.copy(project = it.project?.copy(plates = pruned.plates, clipboard = pruned.clipboard)) }
        plateChanged()
    }

    fun onSheetExpandedChanged(expanded: Boolean) {
        Napier.i(tag = TAG, message = "onSheetExpandedChanged(expanded=$expanded)")
        update { it.copy(sheetExpanded = expanded) }
    }

    fun onSheetDismissed() {
        Napier.i(tag = TAG, message = "onSheetDismissed")
        update { it.copy(sheet = null) }
    }

    fun onLayerChanged(layer: Int) {
        revealJob?.cancel() // user takes over
        updatePreview { preview ->
            val ends = preview.layerEnds ?: return@updatePreview preview
            val clamped = layer.coerceIn(1, ends.size)
            preview.copy(layer = clamped, move = movesIn(ends, clamped), scrubbing = false)
        }
    }

    /** Layer step buttons: ±1 layer (same as the slider: moves reset to the layer end, scrubbing ends). */
    fun onLayerStepped(delta: Int) {
        val preview = internal.phase as? Phase.Preview ?: return
        onLayerChanged(preview.layer + delta)
    }

    /** Move step buttons: ±1 move within the layer (same as the slider: starts scrubbing). */
    fun onMoveStepped(delta: Int) {
        val preview = internal.phase as? Phase.Preview ?: return
        onMoveChanged(preview.move + delta)
    }

    fun onMoveChanged(move: Int) {
        revealJob?.cancel()
        updatePreview { preview ->
            val ends = preview.layerEnds ?: return@updatePreview preview
            preview.copy(move = move.coerceIn(0, movesIn(ends, preview.layer)), scrubbing = true)
        }
    }

    /**
     * Print: opens the Print sheet with the slice result; the sheet's Share G-code keeps the old path
     * (copy to the cache, system share sheet). Without a sheet (tests) nothing happens.
     */
    fun onPrintClicked() {
        Napier.i(tag = TAG, message = "onPrintClicked")
        val preview = internal.phase as? Phase.Preview ?: return
        if (preview.stale) return
        val sheet = printSheet ?: return
        val resolved = internal.resolved?.let { if (preview.oneColor) it.oneColor() else it } ?: return
        val projectName = internal.project?.name?.sanitizeFileName()?.ifBlank { null } ?: Strings.APP_NAME
        // Multi-plate AC16: "<project> - Plate <n>" (renamed: "<project> - <n> <plate>"), also with one plate.
        val name = internal.project?.let {
            PrintFileName.of(
                project = projectName,
                plateName = it.plate.name.sanitizeFileName(),
                number = it.currentIndex + 1,
            )
        } ?: projectName
        val projectId = internal.project?.id
        scope.launch {
            // The config of the slice (identical file when nothing changed since): the Bambu `.gcode.3mf` is built from the slice's inputs.
            val assembled = profiles.assemble(
                resolved,
                slotColors = if (preview.oneColor) emptyList() else internal.project?.slotColors.orEmpty(),
                flush = if (preview.oneColor) null else internal.project?.flush,
                plateType = internal.project?.plateType,
            ).getOrNull()
            val plate = projectId?.let {
                PlateBuilder.plate(
                    objects = plateObjects(),
                    meshPath = { obj -> repository.meshPath(id = it, obj = obj) },
                    bed = display(internal).bed,
                    slots = resolved.filaments.size,
                    partPath = { part -> repository.partPath(id = it, part = part) },
                    layerItems = internal.project?.layerItems.orEmpty(),
                    paintPath = { relative -> repository.filePath(id = it, relative = relative) },
                    colorPaint = !preview.oneColor,
                )
            }
            if (internal.phase !is Phase.Preview || (internal.phase as Phase.Preview).stale) return@launch
            // AC3: the slice's 512 x 512 plate picture, else the project card picture
            val thumbnail = preview.thumbnailDir?.let { GcodeThumbnails.path(dir = it, size = GcodeThumbnails.BAMBU_PLATE) }?.takeIf { Files.exists(it) }
                ?: projectId?.let { repository.thumbnailPath(it) }?.takeIf { Files.exists(it) }
            sheet.open(
                job = de.crysxd.pocketknife.feature.print.PrintJob(
                    gcodePath = preview.gcodePath,
                    fileBaseName = name,
                    timeSeconds = preview.printTime.inWholeSeconds,
                    grams = preview.grams,
                    filamentMillimetres = preview.filamentMillimetres,
                    printer = de.crysxd.pocketknife.feature.print.PkPrinter.of(id = resolved.printerId, name = resolved.names.printer, config = resolved.printer),
                    plate = plate,
                    configPath = assembled?.path,
                    overrides = assembled?.overrides.orEmpty() + mixedTemperatureOverrides(resolved.filaments.size),
                    thumbnailPath = thumbnail,
                    platePicturePath = preview.thumbnailDir?.let { GcodeThumbnails.platePicture(dir = it) },
                ),
                onSliceAgain = ::onSliceClicked,
            )
        }
    }

    fun onShareDismissed() {
        Napier.i(tag = TAG, message = "onShareDismissed")
        update { it.copy(share = null) }
    }

    /** The Print sheet this editor opens (debug automation drives it). */
    internal val printSheetViewModel: de.crysxd.pocketknife.feature.print.PrintSheetViewModel? get() = printSheet as? de.crysxd.pocketknife.feature.print.PrintSheetViewModel

    /** AC26: "Edit <field>": opens the printer editor on the project's printer with that G-code field open; Save returns to the Slice tab. */
    fun onGcodeErrorEditClicked() {
        Napier.i(tag = TAG, message = "onGcodeErrorEditClicked")
        val error = internal.gcodeError ?: return
        val printerId = internal.resolved?.printerId ?: return
        update { it.copy(gcodeError = null) }
        printers.onEditGcodeClicked(id = printerId, configKey = error.configKey)
    }

    fun onGcodeErrorDismissed() {
        Napier.i(tag = TAG, message = "onGcodeErrorDismissed")
        update { it.copy(gcodeError = null) }
    }

    /**
     * The failed template of Orca's message (`<key> <error>`, possibly several lines with the offending line and a caret) without the key
     * and without the boilerplate around it; the whole message when the key is not found.
     */
    private fun gcodeErrorMessage(text: String, key: String): String {
        val lines = text.lines()
        val start = lines.indexOfFirst { it.startsWith("$key ") }
        if (start < 0) return text.trim()
        val rest = lines.drop(start + 1).takeWhile { !it.startsWith("Please check") }
        return (listOf(lines[start].removePrefix("$key ")) + rest).joinToString("\n").trim()
    }

    fun onDialogDismissed() {
        Napier.i(tag = TAG, message = "onDialogDismissed")
        val leave = internal.openFailed
        update { it.copy(dialog = null, openFailed = false) }
        if (leave) onClose()
    }

    fun onCanvasEvent(event: CanvasEvent) {
        when (event) {
            CanvasEvent.Tap -> onEmptyCanvasTapped()
            is CanvasEvent.ObjectTapped -> onObjectTapped(event.id)
            CanvasEvent.TowerTapped -> onTowerTapped()
            is CanvasEvent.TowerMoved -> onTowerMoved(x = event.x, y = event.y)
            is CanvasEvent.ObjectMoved -> onObjectDragged(id = event.id, x = event.x, y = event.y)
            is CanvasEvent.FacePicked -> onFacePicked(x = event.x, y = event.y, z = event.z)
            is CanvasEvent.PaintStep -> onPaintStrokeStep(event)
            CanvasEvent.PaintStrokeEnd -> onPaintStrokeEnd()
            CanvasEvent.PaintStrokeCancel -> onPaintStrokeCancel()
            is CanvasEvent.PaintApplied -> onPaintApplied(event.id)
            CanvasEvent.PenDetected -> onPenDetected()
            CanvasEvent.MouseDetected -> onMouseDetected()
            is CanvasEvent.MenuRequested -> onContextMenuRequested(x = event.x, y = event.y, objectId = event.objectId)
            CanvasEvent.FaceCleared -> onFaceCleared()
            is CanvasEvent.ToolpathsLoaded -> {
                val ends = event.layerEnds.ifEmpty { listOf(0) }
                val setting = preferences.previewLayers
                val gpuLost = preferences.previewGpuLost
                val window = PreviewWindow.layers(
                    setting = setting,
                    layerEnds = ends,
                    alwaysMoves = event.alwaysMoves,
                    fullFrameMs = event.fullFrameMs,
                    gpuLost = gpuLost,
                )
                Napier.i(
                    tag = TAG,
                    message = "Toolpaths loaded: ${event.layerEnds.size} layers, ${ends.last()} moves (${event.alwaysMoves} always shown), " +
                        "${event.features.size} features, full frame ${event.fullFrameMs?.let { "${it.roundToInt()} ms" } ?: "not measured"}, " +
                        "preview $setting${if (gpuLost) " (GPU lost this run)" else ""} -> ${window?.let { "top $it layers" } ?: "all layers"}",
                )
                // Preview performance AC6: the build-up only runs when every layer is drawn as toolpaths.
                val keep = keepLayerAfterSlice
                keepLayerAfterSlice = null
                val animate = keep == null && animateThisSlice && revealDuration > Duration.ZERO && ends.size > 1 && window == null
                val first = keep?.coerceIn(1, ends.size) ?: if (animate) 1 else ends.size
                updatePreview {
                    it.copy(
                        layerEnds = ends,
                        alwaysMoves = event.alwaysMoves,
                        windowLayers = window,
                        features = event.features,
                        layerZ = event.layerZ,
                        tools = event.tools,
                        layer = first,
                        move = movesIn(ends, first),
                    )
                }
                when {
                    !animate -> Unit
                    appInBackground -> pendingReveal = ends
                    else -> revealLayers(ends)
                }
            }
            CanvasEvent.GpuLost -> onCanvasGpuLost()
            CanvasEvent.GpuRestored -> Napier.i(tag = TAG, message = "Canvas GPU context restored")
            is CanvasEvent.Error -> Napier.w(tag = TAG, message = "Canvas error: ${event.message}")
            is CanvasEvent.ModelLoaded -> {
                Napier.i(tag = TAG, message = "Canvas model loaded")
                update { it.copy(modelShown = true) }
                // AC20: thumbnail right after a model import (the canvas is showing the new model).
                if (internal.thumbnailStale && internal.phase == Phase.Edit && !internal.leaving) requestSnapshot()
            }
            is CanvasEvent.Snapshot -> onSnapshot(event.dataUrl)
            is CanvasEvent.Thumbnails -> thumbnailWaiter?.takeIf { it.first == event.id }?.second?.complete(event)
            CanvasEvent.Ready -> {
                Napier.i(tag = TAG, message = "Canvas ready")
                update { it.copy(canvasReady = true) }
                resyncPaintCanvas()
            }
        }
    }

    /** Preview performance AC13: remembered for this app run; the current preview drops to a window within the safe move count. */
    private fun onCanvasGpuLost() {
        preferences.previewGpuLost = true
        val preview = internal.phase as? Phase.Preview
        val ends = preview?.layerEnds?.takeIf { it.size > 1 }
        if (preview == null || ends == null) {
            Napier.w(tag = TAG, message = "Canvas GPU context lost")
            return
        }
        val window = PreviewWindow.afterGpuLoss(current = preview.windowLayers, layerEnds = ends, alwaysMoves = preview.alwaysMoves)
        Napier.w(
            tag = TAG,
            message = "Canvas GPU context lost while drawing ${preview.windowLayers?.let { "top $it layers" } ?: "all layers"}, now top $window layers",
        )
        updatePreview { it.copy(windowLayers = window) }
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private fun onSnapshot(dataUrl: String) {
        val id = projectId
        val plateId = snapshotPlateId
        val png = if (internal.thumbnailStale && id != null && internal.phase == Phase.Edit || internal.leaving) {
            runCatching { kotlin.io.encoding.Base64.decode(dataUrl.substringAfter("base64,")) }.getOrNull()
        } else {
            null
        }
        scope.launch {
            if (png != null && id != null) {
                val first = internal.project?.plates?.firstOrNull()?.id
                withContext(ioDispatcher) {
                    // Plate 1's picture is the project card's (multi-plate AC25).
                    if (plateId == null || plateId == first) {
                        runCatching { repository.saveThumbnail(id = id, png = png) }
                            .onFailure { Napier.w(tag = TAG, message = "Saving thumbnail failed", throwable = it) }
                    }
                    if (plateId != null) {
                        runCatching { repository.savePlateThumbnail(id = id, plateId = plateId, png = png) }
                            .onFailure { Napier.w(tag = TAG, message = "Saving plate thumbnail failed", throwable = it) }
                    }
                }
                // A change after the request keeps it stale (its own debounced snapshot follows).
                val current = snapshotForEdit == plateEdits && plateId == internal.project?.plate?.id
                update {
                    it.copy(
                        thumbnailStale = it.thumbnailStale && !current,
                        plateThumbs = if (plateId != null) it.plateThumbs + (plateId to ((it.plateThumbs[plateId] ?: 0) + 1)) else it.plateThumbs,
                    )
                }
            }
            finishLeaving()
        }
    }

    /** AC12: remember that a slice was running when the app went to the background. */
    fun onAppBackgrounded() {
        Napier.i(tag = TAG, message = "onAppBackgrounded")
        appInBackground = true
        scope.launch { flushPlate() }
        // The app may not come back: take a stale thumbnail now (the page is still drawn at this point).
        thumbnailJob?.cancel()
        requestSnapshot()
        if (internal.phase is Phase.Slicing) {
            if (!backgroundThisSlice) {
                // App settings AC5: no background mode, the slice ends with the foreground; the flag stays for a process that dies before the return.
                Napier.i(tag = TAG, message = "App left the foreground, background slicing is off: slice cancelled")
                cancelledInBackground = true
                cancelSlice()
            }
            setInterrupted(true)
        }
    }

    fun onAppForegrounded() {
        Napier.i(tag = TAG, message = "onAppForegrounded")
        appInBackground = false
        setInterrupted(false)
        if (cancelledInBackground) {
            cancelledInBackground = false
            update { it.copy(dialog = dialog(Strings.INTERRUPTED_TITLE, Strings.INTERRUPTED_MESSAGE)) }
        }
        pendingReveal?.let { ends ->
            pendingReveal = null
            if ((internal.phase as? Phase.Preview)?.layerEnds === ends) revealLayers(ends)
        }
    }

    override fun close() {
        releasePendingZip()
        printSheet?.onEditorClosed()
        // The plate is written and the unused meshes are removed off the main thread, after any running write (this view model's scope ends here).
        val project = internal.project
        val dirty = plateDirty
        plateDirty = false
        // AC26: the undo steps end with the editor, so the meshes only they still referenced can go.
        undoStack.clear()
        // Mac spec AC18: the copied object ends with the editor too.
        internal = internal.copy(copied = null)
        val keep = meshesInUse()
        if (project != null) {
            CoroutineScope(SupervisorJob() + ioDispatcher).launch {
                projectLock.withLock {
                    if (dirty) runCatching { repository.save(project) }.onFailure { Napier.w(tag = TAG, message = "Saving plate on close failed", throwable = it) }
                    runCatching { deleteUnusedMeshes(project.id, keep) }.onFailure { Napier.w(tag = TAG, message = "Deleting unused meshes failed", throwable = it) }
                }
            }
        }
        Napier.i(tag = TAG, message = "Editor closed (project ${project?.id})")
        sliceJob?.cancel()
        printers.close()
        filaments.close()
        prints.close()
        super.close()
    }

    // ---- Plates ---------------------------------------------------------

    /** The dropdown and the plate menu work while the editor is idle (AC1). */
    private fun platesEnabled(s: Internal = internal): Boolean = s.project != null && s.phase !is Phase.Slicing && !s.importing

    /** The slice result of [plate] while it is current (AC15): the shown preview, else the one kept for the session. */
    private fun resultOf(s: Internal, plate: ProjectPlate): Phase.Preview? {
        val current = s.project?.plate?.id == plate.id
        val result = if (current) s.phase as? Phase.Preview else s.plateResults[plate.id]
        return result?.takeUnless { it.stale }
    }

    /** AC15: the other plates' results no longer match (profile, printer, filament, slot or project change). */
    private fun discardOtherResults() {
        val results = internal.plateResults
        if (results.isEmpty()) return
        update { it.copy(plateResults = emptyMap()) }
        scope.launch(ioDispatcher) {
            results.values.forEach { r ->
                Files.delete(r.gcodePath)
                r.thumbnailDir?.let { Files.deleteRecursively(it) }
            }
        }
    }

    /**
     * Shows [next] (a project whose plate list and / or current plate changed). Switching to another plate keeps the result of the plate left
     * (AC15), shows the result of the target (AC4), closes selection and panels, and asks for the target's thumbnail when it has none (AC8).
     * [block] adjusts the state on top. Does not write the project; callers call [plateChanged].
     */
    private fun showPlate(next: ProjectFile, block: (Internal) -> Internal = { it }) {
        val previousId = internal.project?.plate?.id
        val nextId = next.plate.id
        val switching = previousId != nextId
        var results = internal.plateResults
        val phase = internal.phase
        if (switching) {
            revealJob?.cancel()
            if (phase is Phase.Preview && previousId != null) results = results + (previousId to phase)
        }
        val shown = if (switching) results[nextId] else null
        if (switching) results = results - nextId
        keepLayerAfterSlice = shown?.layer
        update { s ->
            val base = s.copy(project = next, plateResults = results, plateMenuOpen = false, platesOverviewOpen = false, sliceMenuOpen = false)
            block(
                if (!switching) {
                    base
                } else {
                    base.copy(
                        phase = shown?.copy(layerEnds = null, features = emptyList(), scrubbing = false, detailsOpen = false) ?: Phase.Edit,
                        session = ArrangeSession(),
                        selectedPart = null,
                        towerSelected = false,
                        towerEstimate = null,
                        objectsOpen = false,
                        objectsSelecting = false,
                        objectsChecked = emptySet(),
                        objectsExpanded = emptySet(),
                        slotPicker = null,
                        layerMenuOpen = false,
                        layerSheet = null,
                        viewsOpen = false,
                        outsideBedDialog = false,
                        toast = if (s.toastUndo != null) null else s.toast,
                        toastUndo = null,
                        thumbnailStale = next.plate.objects.isNotEmpty() && nextId !in s.plateThumbs,
                    )
                },
            )
        }
        if (switching) {
            plateChanged()
            if (internal.thumbnailStale) scheduleThumbnail()
        }
    }

    /** Records all plates as they are, before a plate is added or deleted (undo restores them, AC26). */
    private fun pushPlatesUndo(project: ProjectFile) {
        undoStack.push(
            before = project.objects,
            affectedId = null,
            mergeKey = null,
            nowMs = nowMs(),
            plateId = project.plate.id,
            plates = project.plates,
            currentPlateId = project.plate.id,
        )
        update { it.copy(undoAvailable = true) }
    }

    /** AC1: the dropdown. */
    fun onPlateMenuClicked() {
        Napier.i(tag = TAG, message = "onPlateMenuClicked")
        if (!platesEnabled()) return
        update { it.copy(plateMenuOpen = !it.plateMenuOpen, viewsOpen = false, layerMenuOpen = false) }
    }

    fun onPlateMenuDismissed() {
        Napier.i(tag = TAG, message = "onPlateMenuDismissed")
        if (internal.plateMenuOpen) update { it.copy(plateMenuOpen = false) }
    }

    /** AC27: the menu item and the result card link. */
    fun onPlatesOverviewClicked() {
        Napier.i(tag = TAG, message = "onPlatesOverviewClicked")
        if (!platesEnabled() || !overviewAvailable(internal)) return
        update { it.copy(platesOverviewOpen = true, plateMenuOpen = false, sliceMenuOpen = false, viewsOpen = false, layerMenuOpen = false) }
    }

    fun onPlatesOverviewDismissed() {
        Napier.i(tag = TAG, message = "onPlatesOverviewDismissed")
        if (internal.platesOverviewOpen) update { it.copy(platesOverviewOpen = false) }
    }

    /** AC29: lock toggle of a menu row and Unlock of the note; saves, toast, no undo entry. */
    fun onPlateLockToggled(plateId: String) {
        Napier.i(tag = TAG, message = "onPlateLockToggled")
        if (!platesEnabled()) return
        val plate = internal.project?.plates?.firstOrNull { it.id == plateId } ?: return
        val locked = !plate.locked
        undoStack.lockPlate(plateId = plateId, locked = locked)
        update { it.copy(project = it.project?.withPlate(plateId) { p -> p.copy(locked = locked) }) }
        plateChanged()
        showToast(if (locked) Strings.Plates.lockedToast(plate.name) else Strings.Plates.unlockedToast(plate.name))
    }

    /** AC4: makes [plateId] the current plate. */
    fun onPlatePicked(plateId: String) {
        Napier.i(tag = TAG, message = "onPlatePicked")
        if (!platesEnabled() || !(internal.plateMenuOpen || internal.platesOverviewOpen)) return
        val project = internal.project ?: return
        val index = project.plates.indexOfFirst { it.id == plateId }
        if (index < 0) return
        showPlate(project.copy(currentPlate = index))
    }

    /** AC5: appends "Plate N", makes it current. */
    fun onAddPlateClicked() {
        Napier.i(tag = TAG, message = "onAddPlateClicked")
        if (!platesEnabled() || !internal.plateMenuOpen) return
        val project = internal.project ?: return
        val taken = project.plates.map { it.name }.toSet()
        val n = generateSequence(project.plates.size + 1) { it + 1 }.first { Strings.Plates.defaultName(it) !in taken }
        val plate = ProjectPlate(id = newObjectId(), name = Strings.Plates.defaultName(n))
        pushPlatesUndo(project)
        showPlate(project.copy(plates = project.plates + plate, currentPlate = project.plates.size))
        plateChanged()
        showToast(Strings.Plates.added(plate.name))
    }

    /**
     * AC34: the settings button of a row opens Plate settings (the settings editor over the plate's name and options) and closes the plate
     * sheet. It starts at the process values the plate follows plus the plate's own settings; Done stores name and settings (AC36).
     */
    fun onPlateSettingsClicked(plateId: String) {
        Napier.i(tag = TAG, message = "onPlateSettingsClicked")
        if (!platesEnabled() || !internal.plateMenuOpen || internal.plateSettings != null) return
        val project = internal.project ?: return
        val index = project.plates.indexOfFirst { it.id == plateId }
        val resolved = internal.resolved ?: return
        if (index < 0) return
        val plate = project.plates[index]
        val slots = slotCount(internal)
        scope.launch {
            val plates = profiles.printerPlates(resolved.printerId)
            if (internal.plateSettings != null || !internal.plateMenuOpen) return@launch
            val printer = resolved.printer
            // Nozzle and plate AC11: "Same as process" follows the project's plate type, then the printer's default plate.
            val printerDefault = profiles.printers.profiles.value.firstOrNull { it.id == resolved.printerId }?.defaultPlate ?: printer["curr_bed_type"]
            val bedDefault = ProjectPlateType.effective(plateOverride = null, projectPlate = project.plateType, printerDefault = printerDefault, offered = plates)
            val process = resolved.print + listOfNotNull(bedDefault?.let { "curr_bed_type" to it })
            val session = PlateSettingsSession(
                plateName = plate.name,
                defaultName = Strings.Plates.defaultName(index + 1),
                process = process,
                settings = plate.settings,
                slots = slots,
                plates = plates,
                facts = ProfileFacts(
                    source = ProfileSource.Custom,
                    nozzleDiameter = printer["nozzle_diameter"]?.firstValue()?.toDoubleOrNull(),
                    activePlate = null,
                    extra = emptyMap(),
                ),
                apply = { name, settings -> applyPlateSettings(plateId = plate.id, name = name, settings = settings) },
            )
            val editor = SettingsEditor(scope = scope, schema = session.schema, session = session)
            update { it.copy(plateSettings = editor, plateMenuOpen = false) }
            scope.launch {
                editor.state.first { it.closed }
                update { it.copy(plateSettings = null) }
            }
        }
    }

    /**
     * Done of Plate settings (AC36): the name (not an undo step, snapshots follow it) and the settings (one undo step). A changed setting
     * makes that plate's result stale. False = the plate is gone.
     */
    private fun applyPlateSettings(plateId: String, name: String, settings: Map<String, String>): Boolean {
        val project = internal.project ?: return false
        val plate = project.plates.firstOrNull { it.id == plateId } ?: return false
        val settingsChanged = settings != plate.settings
        val renamed = name != plate.name
        if (!settingsChanged && !renamed) return true
        Napier.i(tag = TAG, message = "Plate settings applied (${settings.keys.joinToString()}), renamed=$renamed")
        if (settingsChanged) pushPlatesUndo(project)
        if (renamed) undoStack.renamePlate(plateId = plateId, name = name)
        update { it.copy(project = it.project?.withPlate(plateId) { p -> p.copy(name = name, settings = settings) }) }
        if (settingsChanged) discardResultOf(plateId)
        plateChanged()
        return true
    }

    /** The result of [plateId] (shown or kept) no longer matches its settings: back to the edit state / no kept result. */
    private fun discardResultOf(plateId: String) {
        if (internal.project?.plate?.id == plateId) {
            if (internal.phase is Phase.Preview) {
                revealJob?.cancel()
                discardPreviewFiles()
                update { it.copy(phase = Phase.Edit) }
            }
        } else {
            val kept = internal.plateResults[plateId] ?: return
            update { it.copy(plateResults = it.plateResults - plateId) }
            scope.launch(ioDispatcher) {
                Files.delete(kept.gcodePath)
                kept.thumbnailDir?.let { Files.deleteRecursively(it) }
            }
        }
        update { it.copy(plateFailed = it.plateFailed - plateId) }
    }

    /** AC7: the trash of a row; an empty plate goes at once, one with models asks first. */
    fun onPlateDeleteClicked(plateId: String) {
        Napier.i(tag = TAG, message = "onPlateDeleteClicked")
        if (!platesEnabled() || !internal.plateMenuOpen) return
        val project = internal.project ?: return
        val plate = project.plates.firstOrNull { it.id == plateId } ?: return
        if (project.plates.size < 2) return
        if (plate.objects.isEmpty()) {
            update { it.copy(plateMenuOpen = false) }
            deletePlate(plateId)
        } else {
            // The sheet stays open under the confirmation; deleting closes it (showPlate), Cancel returns to it.
            update { it.copy(plateDelete = plateId) }
        }
    }

    fun onPlateDeleteConfirmed() {
        Napier.i(tag = TAG, message = "onPlateDeleteConfirmed")
        val plateId = internal.plateDelete ?: return
        update { it.copy(plateDelete = null) }
        deletePlate(plateId)
    }

    fun onPlateDeleteDismissed() {
        Napier.i(tag = TAG, message = "onPlateDeleteDismissed")
        if (internal.plateDelete != null) update { it.copy(plateDelete = null) }
    }

    /**
     * Plate sheet "Delete empty plates": deletes every empty plate but always keeps one (the first when all are empty). The current plate
     * moves to the nearest remaining one (before it on a tie). One undo step; the toast offers Undo.
     */
    fun onDeleteEmptyPlatesClicked() {
        Napier.i(tag = TAG, message = "onDeleteEmptyPlatesClicked")
        if (!platesEnabled() || !internal.plateMenuOpen) return
        val project = internal.project ?: return
        val doomed = emptyPlatesToDelete(project)
        if (doomed.isEmpty()) return
        val remaining = project.plates.filter { p -> doomed.none { it.id == p.id } }
        val currentIndex = project.currentIndex
        val currentId = if (doomed.any { it.id == project.plate.id }) {
            remaining.minByOrNull { p -> kotlin.math.abs(project.plates.indexOf(p) - currentIndex) * 2 + if (project.plates.indexOf(p) > currentIndex) 1 else 0 }!!.id
        } else {
            project.plate.id
        }
        Napier.i(tag = TAG, message = "Empty plates deleted (${doomed.size} of ${project.plates.size})")
        pushPlatesUndo(project)
        val entry = undoStack.peek()
        showPlate(project.copy(plates = remaining, currentPlate = remaining.indexOfFirst { it.id == currentId }))
        plateChanged()
        showUndoToast(Strings.Plates.emptyDeleted(doomed.size), ToastUndo.Arranged(entry))
    }

    /** The plates "Delete empty plates" removes: all empty ones, but never the last plate (all empty: the first stays). */
    private fun emptyPlatesToDelete(project: ProjectFile): List<ProjectPlate> {
        if (project.plates.size < 2) return emptyList()
        val empty = project.plates.filter { it.objects.isEmpty() }
        return if (empty.size == project.plates.size) empty.drop(1) else empty
    }

    private fun deletePlate(plateId: String) {
        val project = internal.project ?: return
        val index = project.plates.indexOfFirst { it.id == plateId }
        if (index < 0 || project.plates.size < 2 || !platesEnabled()) return
        val plate = project.plates[index]
        Napier.i(tag = TAG, message = "Plate deleted (${plate.objects.size} objects, ${project.plates.size - 1} plates left)")
        pushPlatesUndo(project)
        val remaining = project.plates.filterNot { it.id == plateId }
        // The plate before it becomes current, else the next one.
        val currentId = if (plateId == project.plate.id) project.plates.getOrNull(index - 1)?.id ?: project.plates[index + 1].id else project.plate.id
        showPlate(project.copy(plates = remaining, currentPlate = remaining.indexOfFirst { it.id == currentId }))
        plateChanged()
        showUndoToast(Strings.Plates.DELETED, ToastUndo.PlateDeleted(plate = plate, index = index, entry = undoStack.peek()))
    }

    /** The delete toast's Undo: the plate comes back at its position (and current again when the undo step is still the last one). */
    private fun restoreDeletedPlate(undo: ToastUndo.PlateDeleted) {
        val project = internal.project ?: return
        if (project.plates.any { it.id == undo.plate.id }) return
        if (undoStack.peek() === undo.entry) {
            onUndo()
            return
        }
        undoStack.reinsertPlate(deleteEntry = undo.entry, plate = undo.plate, index = undo.index)
        val plates = project.plates.toMutableList().also { it.add(undo.index.coerceIn(0, it.size), undo.plate) }
        showPlate(project.copy(plates = plates, currentPlate = plates.indexOfFirst { it.id == project.plate.id }))
        plateChanged()
    }

    private fun plateThumb(s: Internal, plate: ProjectPlate): PlateThumbState {
        val project = s.project
        val version = s.plateThumbs[plate.id]
        val first = plate.objects.firstOrNull()
        val color = when {
            first == null -> EMPTY_PLATE_COLOR
            slotCount(s) > 1 -> slotColor(s, singleSlot(first))
            else -> display(s).filamentColor
        }
        return PlateThumbState(
            imagePath = if (project != null && version != null && plate.objects.isNotEmpty()) repository.plateThumbnailPath(id = project.id, plateId = plate.id) else null,
            imageVersion = version ?: 0,
            color = color,
            empty = first == null,
        )
    }

    /** AC13: how many plates there are when every non-empty plate (at least two) has a current result, else null. */
    private fun allSlicedCount(s: Internal): Int? {
        val used = s.project?.plates.orEmpty().filter { it.objects.isNotEmpty() }
        return used.size.takeIf { it >= 2 && used.all { p -> resultOf(s, p) != null } }
    }

    private fun plateStatus(s: Internal, plate: ProjectPlate): Pair<String, Tone> {
        val result = resultOf(s, plate)
        return when {
            s.sliceAll == null && s.project?.plate?.id == plate.id && s.phase is Phase.Slicing -> Strings.Plates.SLICING to Tone.Accent
            s.sliceAll?.status?.get(plate.id) == RunStatus.Running -> Strings.Plates.SLICING to Tone.Accent
            result != null -> Strings.Plates.sliced(time = result.printTime.formatPrintTime(), grams = formatGrams(result.grams)) to Tone.Success
            plate.objects.isEmpty() -> Strings.Plates.EMPTY to Tone.Neutral
            plate.id in s.plateFailed -> Strings.Plates.FAILED to Tone.Error
            else -> Strings.Plates.notSliced(plate.objects.size) to Tone.Neutral
        }
    }

    private fun renderPlateSwitcher(s: Internal): PlateSwitcherState {
        val project = s.project
        val plate = project?.plate
        val name = plate?.name ?: Strings.Plates.defaultName(1)
        val index = (project?.currentIndex ?: 0) + 1
        val count = project?.plates?.size ?: 1
        return PlateSwitcherState(
            name = name,
            subtitle = Strings.Plates.subtitle(index = index, count = count),
            thumbnail = if (plate != null) plateThumb(s, plate) else PlateThumbState(
                imagePath = null,
                imageVersion = 0,
                color = EMPTY_PLATE_COLOR,
                empty = true,
            ),
            enabled = platesEnabled(s),
            accessibilityLabel = Strings.Plates.switcherA11y(name = name, index = index, count = count),
            locked = plate?.locked == true,
        )
    }

    private fun renderPlateMenu(s: Internal): PlateMenuState? {
        val project = s.project ?: return null
        if (!s.plateMenuOpen) return null
        val used = project.plates.filter { it.objects.isNotEmpty() }
        val allSliced = used.isNotEmpty() && used.all { resultOf(s, it) != null }
        return PlateMenuState(
            popover = s.layout == de.crysxd.pocketknife.core.WindowLayout.Expanded,
            title = Strings.Plates.MENU_TITLE,
            doneLabel = Strings.Plates.DONE,
            header = Strings.Plates.header(count = project.plates.size, project = project.name, allSliced = allSliced),
            summary = plateTotals(s = s, used = used),
            rows = project.plates.map { plate ->
                val (status, tone) = plateStatus(s, plate)
                PlateRowState(
                    id = plate.id,
                    name = plate.name,
                    status = status,
                    statusTone = tone,
                    current = plate.id == project.plate.id,
                    thumbnail = plateThumb(s, plate),
                    settingsLabel = Strings.Plates.settingsA11y(plate.name),
                    deleteLabel = Strings.Plates.deleteA11y(plate.name),
                    deleteEnabled = project.plates.size > 1,
                    locked = plate.locked,
                    lockLabel = if (plate.locked) Strings.Plates.unlockA11y(plate.name) else Strings.Plates.lockA11y(plate.name),
                )
            },
            addLabel = Strings.Plates.ADD,
            overviewLabel = Strings.Plates.OVERVIEW_MENU.takeIf { overviewAvailable(s) },
            arrangeLabel = Strings.Plates.ARRANGE_ALL_PLATES,
            arrangeEnabled = s.phase == Phase.Edit && !s.importing && !s.arranging && project.allObjects.isNotEmpty(),
            deleteEmptyLabel = Strings.Plates.DELETE_EMPTY,
            deleteEmptyEnabled = emptyPlatesToDelete(project).isNotEmpty(),
            footnote = Strings.Plates.MENU_FOOTNOTE,
        )
    }

    /** AC27: at least two plates and one non-empty plate with a current result. */
    private fun overviewAvailable(s: Internal): Boolean {
        val plates = s.project?.plates ?: return false
        return plates.size >= 2 && plates.any { it.objects.isNotEmpty() && resultOf(s, it) != null }
    }

    /** AC27: "All plates · <time>" for the result card, null when the overview is not available. */
    private fun allPlatesLink(s: Internal): String? {
        if (!overviewAvailable(s)) return null
        val results = s.project!!.plates.mapNotNull { resultOf(s, it) }
        return Strings.Plates.allPlatesLink(results.fold(kotlin.time.Duration.ZERO) { acc, r -> acc + r.printTime }.formatPrintTime())
    }

    /** Orca `filament_cost` (per kg) of a 0-based slot; 0 when the profile has none. */
    private fun slotCost(s: Internal, slot: Int): Double =
        s.resolved?.filaments?.getOrNull(slot)?.get("filament_cost")?.firstValue()?.toDoubleOrNull() ?: 0.0

    /** AC28: totals over the sliced plates, FILAMENT per slot and PLATES. */
    private fun renderPlatesOverview(s: Internal): PlatesOverviewState? {
        if (!s.platesOverviewOpen || !overviewAvailable(s) || s.phase is Phase.Slicing) return null
        val project = s.project ?: return null
        val used = project.plates.filter { it.objects.isNotEmpty() }
        val results = used.mapNotNull { resultOf(s, it) }
        val time = results.fold(kotlin.time.Duration.ZERO) { acc, r -> acc + r.printTime }
        val grams = results.sumOf { it.grams }
        val millimetres = results.sumOf { r -> if (r.filaments.isEmpty()) r.filamentMillimetres else r.filaments.sumOf { it.millimetres } }
        // Per slot (0-based): totals, plus model / support only from results that carry a breakdown.
        val perSlot = mutableMapOf<Int, SlotTotals>()
        var cost = 0.0
        for (r in results) {
            if (r.filaments.isEmpty()) {
                perSlot.getOrPut(0) { SlotTotals() }.add(grams = r.grams, millimetres = r.filamentMillimetres, model = null, support = null)
                cost += r.grams / 1000.0 * slotCost(s, 0)
            } else {
                for (f in r.filaments) {
                    perSlot.getOrPut(f.slot - 1) { SlotTotals() }.add(grams = f.grams, millimetres = f.millimetres, model = f.modelGrams, support = f.supportGrams)
                    cost += f.grams / 1000.0 * slotCost(s, f.slot - 1)
                }
            }
        }
        val stats = buildList {
            add(StatTileState(value = time.formatPrintTime(), caption = Strings.Plates.OVERVIEW_TIME))
            add(StatTileState(value = formatGrams(grams), caption = Strings.MultiColor.metres(millimetres)))
            if (cost > 0.0) add(StatTileState(value = formatCurrency(cost), caption = Strings.Plates.OVERVIEW_COST))
        }
        val none = Strings.Plates.OVERVIEW_NONE
        return PlatesOverviewState(
            title = Strings.Plates.OVERVIEW_TITLE,
            subtitle = Strings.Plates.overviewSubtitle(project = project.name, sliced = results.size, count = used.size),
            doneLabel = Strings.Plates.OVERVIEW_DONE,
            stats = stats,
            filamentHeader = Strings.Plates.OVERVIEW_FILAMENT,
            modelLabel = Strings.Plates.OVERVIEW_MODEL,
            supportLabel = Strings.Plates.OVERVIEW_SUPPORT,
            totalLabel = Strings.Plates.OVERVIEW_TOTAL,
            filamentRows = perSlot.entries.sortedBy { it.key }.map { (slot, t) ->
                // Length splits in proportion to the grams.
                fun length(part: Double) = Strings.MultiColor.metres(if (t.grams > 0.0) t.millimetres * part / t.grams else 0.0)
                OverviewFilamentRowState(
                    color = slotColor(s, slot),
                    name = slotName(s, slot).ifBlank { Strings.MultiColor.slotTitle(slot + 1) },
                    modelGrams = t.model?.let { formatGrams(it) } ?: none,
                    modelLength = t.model?.let { length(it) } ?: none,
                    supportGrams = t.support?.let { formatGrams(it) } ?: none,
                    supportLength = t.support?.let { length(it) } ?: none,
                    totalGrams = formatGrams(t.grams),
                    totalLength = Strings.MultiColor.metres(t.millimetres),
                )
            },
            platesHeader = Strings.Plates.OVERVIEW_PLATES,
            plateRows = project.plates.map { plate ->
                val result = resultOf(s, plate)
                OverviewPlateRowState(
                    id = plate.id,
                    name = plate.name,
                    sub = Strings.Plates.overviewPlateSub(
                        grams = when {
                            result != null -> formatGrams(result.grams)
                            plate.objects.isEmpty() -> Strings.Plates.EMPTY
                            else -> Strings.Plates.NOT_SLICED
                        },
                        locked = plate.locked,
                    ),
                    time = result?.printTime?.formatPrintTime() ?: none,
                    thumbnail = plateThumb(s, plate),
                    sliced = result != null,
                )
            },
        )
    }

    private class SlotTotals {
        var grams = 0.0
        var millimetres = 0.0
        var model: Double? = null
        var support: Double? = null

        fun add(grams: Double, millimetres: Double, model: Double?, support: Double?) {
            this.grams += grams
            this.millimetres += millimetres
            if (model != null) this.model = (this.model ?: 0.0) + model
            if (support != null) this.support = (this.support ?: 0.0) + support
        }
    }

    /** Plate menu totals over the non-empty plates with a current result. */
    private fun plateTotals(s: Internal, used: List<ProjectPlate>): String? {
        if ((s.project?.plates?.size ?: 0) < 2) return null
        val results = used.mapNotNull { resultOf(s, it) }
        if (results.isEmpty()) return null
        val time = results.fold(kotlin.time.Duration.ZERO) { acc, r -> acc + r.printTime }.formatPrintTime()
        val grams = formatGrams(results.sumOf { it.grams })
        return if (results.size == used.size) {
            Strings.Plates.total(time = time, grams = grams)
        } else {
            Strings.Plates.partialTotal(sliced = results.size, count = used.size, time = time, grams = grams)
        }
    }

    /** AC11: the card of a Slice all run. */
    private fun renderSliceAll(s: Internal, run: SliceAllRun): ProgressState {
        val project = s.project
        val index = (run.queue.indexOfFirst { run.status[it] == RunStatus.Running }.takeIf { it >= 0 } ?: run.finished.coerceAtMost(run.queue.size - 1)) + 1
        val runningName = project?.plates?.firstOrNull { it.id == run.running }?.name.orEmpty()
        val overall = run.overall
        val left = if (overall >= ETA_MIN_FRACTION) run.startedAt.elapsedNow() * ((1.0 - overall) / overall) else null
        return ProgressState(
            title = Strings.Plates.slicingPlate(index = index, count = run.queue.size),
            stage = Strings.dotted(runningName, left?.let { Strings.Plates.timeLeft(it) } ?: run.stage),
            fraction = overall,
            cancelLabel = Strings.CANCEL,
            rows = project?.plates.orEmpty().map { plate ->
                val (status, tone) = when (run.status[plate.id]) {
                    RunStatus.Done -> run.results[plate.id]?.printTime?.formatPrintTime().orEmpty() to Tone.Success
                    RunStatus.Running -> Strings.Plates.SLICING to Tone.Accent
                    RunStatus.Waiting -> Strings.Plates.WAITING to Tone.Neutral
                    RunStatus.Failed -> Strings.Plates.FAILED to Tone.Error
                    null -> if (plate.objects.isEmpty()) {
                        Strings.Plates.EMPTY to Tone.Neutral
                    } else {
                        // Not queued: sliced before (result still current).
                        resultOf(s, plate)?.printTime?.formatPrintTime().orEmpty() to Tone.Success
                    }
                }
                SliceAllRowState(name = plate.name, status = status, tone = tone, thumbnail = plateThumb(s, plate))
            },
        )
    }

    private fun renderPlateDelete(s: Internal): PlateDeleteConfirmState? {
        val plate = s.plateDelete?.let { id -> s.project?.plates?.firstOrNull { it.id == id } } ?: return null
        return PlateDeleteConfirmState(
            title = Strings.Plates.deleteTitle(plate.name),
            message = Strings.Plates.deleteMessage(plate.objects.size),
            deleteLabel = Strings.Plates.DELETE,
            cancelLabel = Strings.Plates.CANCEL,
        )
    }

    // ---- Internals -----------------------------------------------------------------------------

    /** Preview builds up from the bed: layer 1 → top over [revealDuration] (ease in-out), slider follows. */
    private fun revealLayers(ends: List<Int>) {
        revealJob?.cancel()
        revealJob = scope.launch {
            val start = timeSource.markNow()
            while (true) {
                val t = (start.elapsedNow() / revealDuration).coerceIn(0.0, 1.0)
                val eased = if (t < 0.5) 2 * t * t else 1 - (-2 * t + 2).let { it * it } / 2
                val layer = (1 + (ends.size - 1) * eased).roundToInt().coerceIn(1, ends.size)
                updatePreview { if (it.layerEnds === ends) it.copy(layer = layer, move = movesIn(ends, layer)) else it }
                if (t >= 1.0) break
                delay(16)
            }
        }
    }

    private fun reportBackgroundProgress() {
        val slicing = internal.phase as? Phase.Slicing ?: return
        // Slice all: the notification shows the whole run ("Slicing plate i of m", bar over all plates).
        val run = internal.sliceAll
        if (run != null) {
            val index = run.queue.indexOfFirst { run.status[it] == RunStatus.Running }.takeIf { it >= 0 } ?: run.finished.coerceAtMost(run.queue.size - 1)
            if (backgroundActive) background.update(fraction = run.overall, subtitle = Strings.Plates.slicingPlate(index = index + 1, count = run.queue.size))
            return
        }
        if (backgroundActive) background.update(fraction = slicing.fraction, subtitle = slicing.stage)
    }

    /** Ends the background work once per slice; the notification only when the app is hidden (bg AC7/AC8). */
    private fun finishBackground(notification: BackgroundNotification?) {
        if (!backgroundActive) return
        backgroundActive = false
        background.finish(notification = notification?.takeIf { appInBackground })
    }

    private fun setInterrupted(value: Boolean) {
        projectId?.let { repository.setSlicingInterrupted(id = it, value = value) }
    }

    private fun cancelSlice() {
        sliceJob?.cancel()
        sliceJob = null
        // AC12: Slice all keeps the finished plates.
        if (internal.sliceAll != null) finishSliceAll(cancelled = true)
        if (internal.phase is Phase.Slicing) update { it.copy(phase = Phase.Edit) }
    }

    private fun discardPreviewFiles() {
        val preview = internal.phase as? Phase.Preview ?: return
        scope.launch(ioDispatcher) {
            Files.delete(preview.gcodePath)
            preview.thumbnailDir?.let { Files.deleteRecursively(it) }
        }
    }

    /** Answer the canvas owes for the current [Internal.thumbnailRequest] (request id to waiter). */
    private var thumbnailWaiter: Pair<Int, kotlinx.coroutines.CompletableDeferred<CanvasEvent.Thumbnails>>? = null

    /**
     * AC4: asks the canvas for the pictures and writes them into [dir]. Waits at most [THUMBNAIL_TIMEOUT]; true when at least one picture
     * was written. Never throws for a thumbnail problem (the slice runs without).
     */
    private suspend fun renderThumbnails(sizes: List<de.crysxd.pocketknife.canvas.ThumbnailSize>, dir: String): Boolean {
        // A canvas that never reported Ready cannot answer (page not loaded yet); don't make the slice wait for nothing.
        if (sizes.isEmpty() || !internal.canvasReady) return false
        val id = (internal.thumbnailRequest?.id ?: 0) + 1
        val started = timeSource.markNow()
        val waiter = kotlinx.coroutines.CompletableDeferred<CanvasEvent.Thumbnails>()
        thumbnailWaiter = id to waiter
        update { it.copy(thumbnailRequest = de.crysxd.pocketknife.canvas.ThumbnailRequest(id = id, sizes = sizes)) }
        val answer = try {
            kotlinx.coroutines.withTimeoutOrNull(THUMBNAIL_TIMEOUT) { waiter.await() }
        } finally {
            thumbnailWaiter = null
        }
        val images = answer?.images.orEmpty().filter { image -> sizes.any { it.width == image.width && it.height == image.height } }
        println("PK_THUMBS ${images.size}/${sizes.size} pictures in ${started.elapsedNow().inWholeMilliseconds} ms${if (answer == null) " (timeout)" else ""}")
        if (images.isEmpty()) return false
        return withContext(ioDispatcher) { runCatching { GcodeThumbnails.write(images = images, dir = dir) > 0 }.getOrDefault(false) }
    }

    private fun plateObjects(s: Internal = internal): List<ProjectObject> = s.project?.objects.orEmpty()

    /**
     * Multi-color: the prime tower anchor the engine gets (`wipe_tower_x` / `wipe_tower_y`, engine coordinates). The project's stored
     * position (plate coordinates + printer origin), else Orca's automatic position for this plate (pk_wipe_tower; multi-color AC15).
     * Orca's own default (15, 220) is off the bed on small printers. Empty when the engine can't estimate (the config's value stays).
     */
    private suspend fun primeTowerOverrides(configPath: String, overrides: Map<String, String>, output: String, plate: Plate, stored: PrimeTowerPlacement?): Map<String, String> {
        val bed = display(internal).bed
        val (x, y) = if (stored != null) {
            (stored.x + bed.originX) to (stored.y + bed.originY)
        } else {
            val estimate = engine.wipeTower(SliceRequest(configPath = configPath, overrides = overrides, outputPath = output, plate = plate))
                ?: return emptyMap()
            Napier.i(tag = TAG, message = "Prime tower: automatic position ${estimate.autoX}, ${estimate.autoY} (${estimate.width} x ${estimate.depth} mm)")
            estimate.autoX to estimate.autoY
        }
        return mapOf("wipe_tower_x" to x.toString(), "wipe_tower_y" to y.toString())
    }


    // ---- Multi color settings: flushing volumes (AC47 to AC52) ------------------------------------------------------------------

    private data class FlushKey(
        val printer: Map<String, String>,
        val filaments: List<Map<String, String>>,
        val filamentIds: List<String>,
        val colors: List<Long>,
    )

    private var flushKey: FlushKey? = null
    private var flushJob: Job? = null

    private fun nozzleCountOf(resolved: ResolvedProfiles?): Int = resolved?.printer?.get("nozzle_diameter")?.split(',')?.size?.coerceAtLeast(1) ?: 1

    /** Several slots: the engine's colour based matrix depends on the printer, the filaments and the slot colours. */
    private fun flushKeyOf(s: Internal): FlushKey? {
        val resolved = s.resolved ?: return null
        if (slotCount(s) <= 1) return null
        return FlushKey(printer = resolved.printer, filaments = resolved.filaments, filamentIds = resolved.filamentIds, colors = explicitColors(slotCount(s)))
    }

    /** Keeps [Internal.autoFlush] current (debounced, off the main thread); the project's edited matrix is not touched. */
    private fun withFlush(s: Internal): Internal {
        val key = flushKeyOf(s)
        if (key == flushKey) return s
        flushKey = key
        flushJob?.cancel()
        if (key == null) return if (s.autoFlush != null) s.copy(autoFlush = null) else s
        flushJob = scope.launch {
            delay(FLUSH_DEBOUNCE)
            val matrix = try {
                autoFlushOf(resolved = s.resolved ?: return@launch, colors = key.colors)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Napier.w(tag = TAG, message = "Flush matrix failed", throwable = e)
                null
            }
            if (flushKey == key) update { it.copy(autoFlush = matrix) }
        }
        return s
    }

    /** pk_flush_matrix for [resolved] with slot [colors]: always the colour based values (no project flush in the config). */
    private suspend fun autoFlushOf(resolved: ResolvedProfiles, colors: List<Long>): de.crysxd.pocketknife.engine.FlushMatrix? {
        val assembled = profiles.assemble(resolved, slotColors = colors).getOrNull() ?: return null
        return engine.flushMatrix(SliceRequest(configPath = assembled.path, overrides = assembled.overrides, outputPath = "$workDir/slices/flush-estimate.gcode"))
    }

    private fun usableAuto(s: Internal): de.crysxd.pocketknife.engine.FlushMatrix? =
        s.autoFlush?.takeIf { it.n == slotCount(s) && it.nozzles == nozzleCountOf(s.resolved) && it.matrix.size == it.n * it.n * it.nozzles }

    /** What the Filaments tab shows for the tower and the flushing volumes (several slots only). */
    private fun multiColorOf(s: Internal): MultiColorData? {
        val n = slotCount(s)
        if (s.resolved == null || n <= 1) return null
        val nozzles = nozzleCountOf(s.resolved)
        val flush = flushOf(s)
        val auto = usableAuto(s)
        val own = flush?.takeIf { it.usesMatrix(n, nozzles) }
        val given = flush?.multiplier ?: auto?.multiplier ?: emptyList()
        val multiplier = List(nozzles) { given.getOrNull(it) ?: given.lastOrNull() ?: 1.0 }
        return MultiColorData(
            tower = renderTowerPanel(s),
            flush = FlushData(
                isAuto = own == null,
                n = n,
                nozzles = nozzles,
                matrix = own?.matrix ?: auto?.matrix.orEmpty(),
                autoMatrix = auto?.matrix,
                multiplier = multiplier,
                maxVolume = auto?.maxVolume ?: de.crysxd.pocketknife.engine.FlushMatrix.MAX_VOLUME,
            ),
        )
    }

    private fun storeFlush(flush: FlushSettings?) {
        val normalized = flush?.takeUnless { it.auto && it.matrix == null && it.multiplier == null }
        if (flushOf(internal) == normalized) return
        if (internal.project == null) {
            update { it.copy(draft = it.draft?.copy(flush = normalized)) }
            return
        }
        discardOtherResults()
        setPlate(plateObjects()) { it.copy(project = it.project?.copy(flush = normalized)) }
    }

    /** AC48: on = the colours decide again (edits dropped); off = the current values stay and become editable. */
    private fun setFlushAuto(on: Boolean) {
        val current = flushOf(internal)
        if (on) {
            storeFlush(FlushSettings(auto = true, matrix = null, multiplier = current?.multiplier))
            return
        }
        val matrix = multiColorOf(internal)?.flush?.takeIf { it.matrix.size == it.n * it.n * it.nozzles }?.matrix ?: return
        storeFlush(FlushSettings(auto = false, matrix = matrix, multiplier = current?.multiplier))
    }

    /** AC50: the multiplier of one nozzle; matrix and Auto stay as they are. */
    private fun setFlushMultiplier(nozzle: Int, value: Double) {
        val data = multiColorOf(internal)?.flush ?: return
        if (nozzle !in 0 until data.nozzles) return
        val multiplier = data.multiplier.toMutableList().also { it[nozzle] = value.coerceIn(0.0, 3.0) }
        val current = flushOf(internal)
        storeFlush(FlushSettings(auto = current?.auto ?: true, matrix = current?.matrix, multiplier = multiplier))
    }

    /** AC49: one value of the matrix (raw, nozzle [nozzle], row [from], column [to]); Auto turns off, the other values stay as shown. */
    private fun setFlushCell(nozzle: Int, from: Int, to: Int, raw: Double) {
        val data = multiColorOf(internal)?.flush ?: return
        val n = data.n
        if (nozzle !in 0 until data.nozzles || from !in 0 until n || to !in 0 until n || from == to || data.matrix.size != n * n * data.nozzles) return
        val matrix = data.matrix.toMutableList().also { it[nozzle * n * n + from * n + to] = raw.coerceIn(0.0, data.maxVolume) }
        val current = flushOf(internal)
        storeFlush(FlushSettings(auto = false, matrix = matrix, multiplier = current?.multiplier))
    }

    /**
     * AC51: the project's edited matrix after the slots changed ([order] = the old slot of each new slot, null = a new slot). New rows and
     * columns come from the colours (the engine's matrix of the new slots); an auto matrix has nothing to keep. One slot left = automatic.
     */
    private suspend fun reshapedFlush(flush: FlushSettings?, oldN: Int, order: List<Int?>, resolved: ResolvedProfiles, colors: List<Long>): FlushSettings? {
        if (flush == null) return null
        val nozzles = nozzleCountOf(resolved)
        if (!flush.usesMatrix(oldN, nozzles)) return flush
        val newN = order.size
        if (newN <= 1) return FlushSettings(auto = true, matrix = null, multiplier = flush.multiplier)
        val auto = if (order.any { it == null }) runCatching { autoFlushOf(resolved = resolved, colors = colors) }.getOrNull() else null
        val reshaped = FlushSettings.reshaped(matrix = flush.matrix.orEmpty(), oldN = oldN, nozzles = nozzles, order = order) { nozzle, from, to ->
            auto?.matrix?.getOrNull(nozzle * newN * newN + from * newN + to) ?: 0.0
        }
        return flush.copy(matrix = reshaped)
    }

    // ---- Prime tower (multi-color AC15 to AC18) ----------------------------------------------------------------------------------

    private data class TowerKey(
        val objects: List<ProjectObject>,
        val print: Map<String, String>,
        val printer: Map<String, String>,
        val filamentIds: List<String>,
        val placement: PrimeTowerPlacement?,
        val bed: Bed,
        /** The flushing volumes change the tower's size. */
        val flush: FlushSettings?,
    )

    private var towerKey: TowerKey? = null
    private var towerPresence: Pair<Pair<String, String?>, Boolean>? = null // project + plate id and whether the tower prints there
    private var towerJob: Job? = null

    /**
     * More than one slot and objects on the plate: the tower may exist (the engine says whether Orca prints one). Independent of the phase, so
     * slicing and the toolpath preview keep the estimate (nothing on the plate changes meanwhile) and the tower is back at once ([towerShown] gates drawing).
     */
    private fun towerKeyOf(s: Internal): TowerKey? {
        val resolved = s.resolved ?: return null
        if (slotCount(s) <= 1 || plateObjects(s).isEmpty() || s.project == null) return null
        return TowerKey(
            objects = plateObjects(s),
            print = resolved.print,
            printer = resolved.printer,
            filamentIds = resolved.filamentIds,
            placement = s.project.primeTower,
            bed = display(s).bed,
            flush = s.project.flush,
        )
    }

    /** Keeps the tower estimate current: re-estimates (debounced, off the main thread) when objects, slots, print settings, printer or the position change. */
    /**
     * The tower came or went on the same plate of a loaded editor (a second colour, the switch, the last model deleted): bumps [Internal.towerToggle]
     * so the canvas animates it. Opening a project or switching plates does not. Phase-independent (it may come while slicing and show after).
     */
    private fun withTowerToggle(s: Internal): Internal {
        val where = s.project?.let { it.id to it.plate?.id }
        if (where == null || !s.loaded) {
            towerPresence = null
            return s
        }
        val wanted = towerKeyOf(s) != null && s.resolved?.print?.get("enable_prime_tower") == "1"
        // Asked for but the engine's estimate is not in yet: undecided (a project that just opened must not count its tower as new).
        if (wanted && s.towerEstimate == null) return s
        val present = wanted && s.towerEstimate?.printed == true
        val before = towerPresence
        towerPresence = where to present
        return if (before != null && before.first == where && before.second != present) s.copy(towerToggle = s.towerToggle + 1) else s
    }

    private fun withTower(s: Internal): Internal {
        var out = s
        if (out.towerSelected && (out.session.selectedId != null || out.phase != Phase.Edit || slotCount(out) <= 1)) out = out.copy(towerSelected = false)
        val key = towerKeyOf(out)
        if (key == towerKey) return out
        towerKey = key
        towerJob?.cancel()
        if (key == null) return out.copy(towerEstimate = null, towerSelected = false)
        towerJob = scope.launch {
            delay(TOWER_DEBOUNCE)
            val estimate = try {
                estimateTower(out)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Napier.w(tag = TAG, message = "Prime tower estimate failed", throwable = e)
                null
            }
            if (towerKey == key) update { it.copy(towerEstimate = estimate, towerRibs = towerRibsOf(out.resolved)) }
        }
        return out
    }

    /** Engine coordinates of a stored tower position (plate coordinates + the printer origin). */
    private fun towerOverrides(placement: PrimeTowerPlacement, bed: Bed): Map<String, String> =
        mapOf("wipe_tower_x" to (placement.x + bed.originX).toString(), "wipe_tower_y" to (placement.y + bed.originY).toString())

    private suspend fun estimateTower(s: Internal): de.crysxd.pocketknife.engine.WipeTowerEstimate? {
        val resolved = s.resolved ?: return null
        val project = s.project ?: return null
        val bed = display(s).bed
        val assembled = profiles.assemble(resolved, slotColors = project.slotColors, flush = project.flush, plateType = project.plateType).getOrNull() ?: return null
        val plate = PlateBuilder.plate(
            objects = plateObjects(s),
            meshPath = { repository.meshPath(id = project.id, obj = it) },
            bed = bed,
            slots = resolved.filaments.size,
            partPath = { repository.partPath(id = project.id, part = it) },
            paintPath = { repository.filePath(id = project.id, relative = it) },
        )
        fun request(extra: Map<String, String>) = SliceRequest(
            configPath = assembled.path,
            overrides = assembled.overrides + PlateSettings.toOrca(project.plate.settings) + extra,
            outputPath = "$workDir/slices/tower-estimate.gcode",
            plate = plate,
        )
        withContext(ioDispatcher) { Files.mkdirs("$workDir/slices") }
        val stored = project.primeTower
        if (stored != null) return engine.wipeTower(request(towerOverrides(stored, bed)))
        // Automatic: the first call gives Orca's position, the second checks collisions at that position.
        val first = engine.wipeTower(request(emptyMap())) ?: return null
        if (!first.printed) return first
        return engine.wipeTower(request(mapOf("wipe_tower_x" to first.autoX.toString(), "wipe_tower_y" to first.autoY.toString()))) ?: first
    }

    /** Why Slice is off because of the tower (the text of AC18), null = free or no tower. */
    private fun towerBlock(s: Internal): String? {
        val e = towerShown(s) ?: return null
        return when {
            e.collides.isNotEmpty() -> {
                val names = e.collides.mapNotNull { plateObjects(s).getOrNull(it)?.name }
                Strings.MultiColor.towerTouches(name = names.firstOrNull() ?: Strings.MultiColor.TOWER_OBJECT_FALLBACK, others = names.size - 1)
            }
            e.outside -> Strings.MultiColor.TOWER_OFF_BED
            else -> null
        }
    }

    /** The estimate while the tower is drawn: more than one slot, switched on, and Orca prints one. */
    private fun towerShown(s: Internal): de.crysxd.pocketknife.engine.WipeTowerEstimate? {
        if (!platePhase(s.phase) || towerKeyOf(s) == null || s.resolved?.print?.get("enable_prime_tower") != "1") return null
        return s.towerEstimate?.takeIf { it.printed && it.outline.size >= 3 }
    }

    /** The anchor of the tower in plate coordinates: the stored position, else Orca's automatic one. */
    private fun towerAnchor(s: Internal, e: de.crysxd.pocketknife.engine.WipeTowerEstimate): Pair<Double, Double> {
        val bed = display(s).bed
        val stored = s.project?.primeTower
        return if (stored != null) stored.x to stored.y else (e.autoX - bed.originX) to (e.autoY - bed.originY)
    }

    private fun canvasTower(s: Internal): CanvasTower? {
        val e = towerShown(s) ?: return null
        val (x, y) = towerAnchor(s, e)
        val height = plateObjects(s).maxOfOrNull { o -> s.hulls[o.meshFile]?.let { PlateGeometry.bounds(it, o.transform).maxZ } ?: 0.0 } ?: 0.0
        return CanvasTower(
            x = x,
            y = y,
            outline = e.outline,
            brim = e.brimWidth,
            height = height.coerceAtLeast(1.0),
            colors = e.usedSlots.map { slotColor(s, it - 1) },
            selected = s.towerSelected,
            error = towerBlock(s) != null,
            ribWidth = s.towerRibs.first,
            ribExtra = s.towerRibs.second,
        )
    }

    /** The tower body + brim as a rectangle (plate coordinates) for arrange, null = no tower. */
    private fun towerObstacle(s: Internal): List<List<Pair<Double, Double>>> {
        val e = towerShown(s) ?: return emptyList()
        val (x, y) = towerAnchor(s, e)
        val b = e.brimWidth
        val x0 = x + e.outline.minOf { it.first } - b
        val x1 = x + e.outline.maxOf { it.first } + b
        val y0 = y + e.outline.minOf { it.second } - b
        val y1 = y + e.outline.maxOf { it.second } + b
        return listOf(listOf(x0 to y0, x1 to y0, x1 to y1, x0 to y1))
    }

    /** The keep-out of a tower "No sparse layers" compacts (Orca 2.5.3) in plate coordinates, for the engine's arrange; null otherwise. */
    private fun towerKeepOut(s: Internal): ArrangeTower? {
        val e = towerShown(s) ?: return null
        val c = e.compacted ?: return null
        val (x, y) = towerAnchor(s, e)
        return ArrangeTower(
            hull = c.zone.map { (zx, zy) -> listOf(x + zx, y + zy) },
            bodyRadius = c.bodyRadius,
            nozzleHeight = c.nozzleHeight,
            rodHeight = c.rodHeight,
            rodDistance = c.rodDistance,
        )
    }

    private fun towerPosition(s: Internal, e: de.crysxd.pocketknife.engine.WipeTowerEstimate): String {
        val bed = display(s).bed
        val (x, y) = towerAnchor(s, e)
        val cx = x + (e.outline.minOf { it.first } + e.outline.maxOf { it.first }) / 2
        val cy = y + (e.outline.minOf { it.second } + e.outline.maxOf { it.second }) / 2
        val vertical = when {
            cy > bed.depth * 2 / 3 -> Strings.MultiColor.TOWER_BACK
            cy < bed.depth / 3 -> Strings.MultiColor.TOWER_FRONT
            else -> ""
        }
        val horizontal = when {
            cx > bed.width * 2 / 3 -> Strings.MultiColor.TOWER_RIGHT
            cx < bed.width / 3 -> Strings.MultiColor.TOWER_LEFT
            else -> ""
        }
        return when {
            vertical.isEmpty() && horizontal.isEmpty() -> Strings.MultiColor.TOWER_CENTER
            vertical.isEmpty() -> horizontal.replaceFirstChar { it.uppercase() }
            horizontal.isEmpty() -> vertical
            else -> "$vertical $horizontal"
        }
    }

    private fun mm(value: Double): String = if (value == kotlin.math.floor(value)) value.toInt().toString() else value.toString()

    private fun renderTowerPanel(s: Internal): PrimeTowerState {
        val print = s.resolved?.print.orEmpty()
        val on = print["enable_prime_tower"] == "1"
        val e = s.towerEstimate
        val shown = towerShown(s)
        val block = towerBlock(s)
        val width = print["prime_tower_width"]?.toDoubleOrNull() ?: e?.width ?: TOWER_WIDTH_DEFAULT
        val brim = print["prime_tower_brim_width"]?.toDoubleOrNull() ?: e?.brimWidth ?: TOWER_BRIM_DEFAULT
        val wall = towerWallType(s.resolved)
        val widthShown = wall != TOWER_WALL_RIB
        val wallOptions = buildList {
            add(TowerWallOption(id = TOWER_WALL_RIB, label = Strings.MultiColor.TOWER_WALL_RIB, selected = wall == TOWER_WALL_RIB))
            add(TowerWallOption(id = TOWER_WALL_RECTANGLE, label = Strings.MultiColor.TOWER_WALL_RECTANGLE, selected = wall == TOWER_WALL_RECTANGLE))
            if (towerConeSupported(s.resolved)) {
                add(TowerWallOption(id = TOWER_WALL_CONE, label = Strings.MultiColor.TOWER_WALL_CONE, selected = wall == TOWER_WALL_CONE))
            }
        }
        return PrimeTowerState(
            title = Strings.MultiColor.TOWER_TITLE,
            subtitle = when {
                !on -> Strings.MultiColor.TOWER_OFF
                block != null -> shown?.collides?.firstOrNull()?.let { plateObjects(s).getOrNull(it)?.name }?.let(Strings.MultiColor::towerTouchesShort) ?: Strings.MultiColor.TOWER_OFF_BED_SHORT
                shown != null -> Strings.MultiColor.towerSub(position = towerPosition(s, shown), width = shown.width.roundToInt(), depth = shown.depth.roundToInt())
                else -> Strings.MultiColor.towerSize(width.roundToInt())
            },
            error = block != null,
            errorText = block,
            placeLabel = Strings.MultiColor.TOWER_PLACE_AUTO,
            on = on,
            switchHint = Strings.MultiColor.TOWER_SWITCH_HINT,
            wallTitle = Strings.MultiColor.TOWER_WALL_TYPE,
            wallValue = wallOptions.first { it.selected }.label,
            wallOptions = wallOptions,
            wallA11y = Strings.MultiColor.TOWER_WALL_TYPE_A11Y,
            widthTitle = Strings.MultiColor.TOWER_WIDTH,
            widthValue = Strings.MultiColor.towerSize(width.roundToInt()),
            widthShown = widthShown,
            canNarrower = widthShown && width - TOWER_WIDTH_STEP >= TOWER_WIDTH_MIN,
            canWider = widthShown && width + TOWER_WIDTH_STEP <= TOWER_WIDTH_MAX,
            brimTitle = Strings.MultiColor.TOWER_BRIM,
            brimValue = Strings.MultiColor.towerBrim(brim.roundToInt()),
            canSmaller = brim - 1 >= TOWER_BRIM_MIN,
            canBigger = brim + 1 <= TOWER_BRIM_MAX,
            narrowerA11y = Strings.MultiColor.TOWER_NARROWER_A11Y,
            widerA11y = Strings.MultiColor.TOWER_WIDER_A11Y,
            smallerA11y = Strings.MultiColor.TOWER_SMALLER_BRIM_A11Y,
            biggerA11y = Strings.MultiColor.TOWER_BIGGER_BRIM_A11Y,
            allSettingsLabel = Strings.MultiColor.TOWER_ALL_SETTINGS,
            doneLabel = Strings.MultiColor.TOWER_DONE,
            accessibilityLabel = Strings.MultiColor.TOWER_A11Y,
        )
    }

    /** AC17: a tap on the tower selects it (deselects objects) and opens its panel. */
    fun onTowerTapped() {
        Napier.i(tag = TAG, message = "onTowerTapped")
        if (!editing() || internal.inWorkspace || canvasTower(internal) == null) return
        update { it.copy(session = ArrangeSession(), selectedPart = null, towerSelected = true, sheet = null, viewsOpen = false, objectsOpen = false, objectsSelecting = false, slotPicker = null) }
    }

    /** AC16: a drag of the selected tower ended; [x] / [y] = its new anchor in plate coordinates (mm). Stored with the project. */
    fun onTowerMoved(x: Double, y: Double) {
        Napier.i(tag = TAG, message = "onTowerMoved")
        if (!internal.towerSelected || internal.project == null) return
        val placement = PrimeTowerPlacement(x = (x * 10).roundToInt() / 10.0, y = (y * 10).roundToInt() / 10.0)
        setPlate(plateObjects()) { it.copy(project = it.project?.withPrimeTower(placement)) }
    }

    /** AC18: back to Orca's automatic position. */
    fun onTowerPlaceAutomatically() {
        Napier.i(tag = TAG, message = "onTowerPlaceAutomatically")
        if (!internal.towerSelected || internal.project?.primeTower == null && towerBlock(internal) == null) return
        setPlate(plateObjects()) { it.copy(project = it.project?.withPrimeTower(null)) }
    }

    fun onTowerSwitchToggled() {
        Napier.i(tag = TAG, message = "onTowerSwitchToggled")
        if (!internal.towerSelected) return
        toggleTower()
    }

    /** AC17: width stepper, [direction] = +1 / -1 (5 mm steps). */
    fun onTowerWidthStepped(direction: Int) {
        Napier.i(tag = TAG, message = "onTowerWidthStepped(direction=$direction)")
        if (!internal.towerSelected) return
        stepTowerWidth(direction)
    }

    /** AC17: brim stepper, [direction] = +1 / -1 (1 mm steps). */
    fun onTowerBrimStepped(direction: Int) {
        Napier.i(tag = TAG, message = "onTowerBrimStepped(direction=$direction)")
        if (!internal.towerSelected) return
        stepTowerBrim(direction)
    }

    // The tower controls are shared by the canvas panel (AC17) and the Multi color settings tab (AC46): same print overrides.
    private fun toggleTower() {
        val on = internal.resolved?.print?.get("enable_prime_tower") == "1"
        setTowerPrintValue(key = "enable_prime_tower", value = if (on) "0" else "1")
    }

    private fun stepTowerWidth(direction: Int) {
        val print = internal.resolved?.print ?: return
        if (towerWallType(internal.resolved) == TOWER_WALL_RIB) return
        val current = print["prime_tower_width"]?.toDoubleOrNull() ?: internal.towerEstimate?.width ?: TOWER_WIDTH_DEFAULT
        val next = (current + direction * TOWER_WIDTH_STEP).coerceIn(TOWER_WIDTH_MIN, TOWER_WIDTH_MAX)
        if (next != current) setTowerPrintValue(key = "prime_tower_width", value = mm(next))
    }

    /** Rib width (null = not a rib wall) and extra rib length of [resolved]'s print settings. */
    private fun towerRibsOf(resolved: ResolvedProfiles?): Pair<Double?, Double> {
        val print = resolved?.print.orEmpty()
        val width = if (towerWallType(resolved) == TOWER_WALL_RIB) print["wipe_tower_rib_width"]?.toDoubleOrNull() ?: TOWER_RIB_WIDTH_DEFAULT else null
        return width to (print["wipe_tower_extra_rib_length"]?.toDoubleOrNull() ?: 0.0)
    }

    /**
     * Orca's `wipe_tower_wall_type` of the project's print (default and unset: rib). Rib sizes a square tower from the flush volume and ignores
     * `prime_tower_width`. A stored cone on a printer that cannot do cones is shown (and sliced by Orca) as rectangle.
     */
    private fun towerWallType(resolved: ResolvedProfiles?): String {
        val stored = resolved?.print?.get("wipe_tower_wall_type")?.takeIf { it in TOWER_WALL_TYPES } ?: TOWER_WALL_RIB
        return if (stored == TOWER_WALL_CONE && !towerConeSupported(resolved)) TOWER_WALL_RECTANGLE else stored
    }

    /** Orca offers Cone walls only on a non-Bambu printer with wipe tower Type 2 (ConfigManipulation `supports_wipe_tower_2`). */
    private fun towerConeSupported(resolved: ResolvedProfiles?): Boolean {
        val printer = resolved?.printer ?: return false
        return !ConfigAssembler.isBblPrinter(printer) && (printer["wipe_tower_type"] ?: "type2") == "type2"
    }

    private fun setTowerWallType(id: String) {
        if (id !in TOWER_WALL_TYPES || id == TOWER_WALL_CONE && !towerConeSupported(internal.resolved)) return
        setTowerPrintValue(key = "wipe_tower_wall_type", value = id)
    }

    /** AC53: wall type menu of the tower panel ([id] = rib, rectangle or cone). */
    fun onTowerWallTypeSelected(id: String) {
        Napier.i(tag = TAG, message = "onTowerWallTypeSelected(id=$id)")
        if (!internal.towerSelected) return
        setTowerWallType(id)
    }

    private fun stepTowerBrim(direction: Int) {
        val print = internal.resolved?.print ?: return
        val current = print["prime_tower_brim_width"]?.toDoubleOrNull() ?: internal.towerEstimate?.brimWidth ?: TOWER_BRIM_DEFAULT
        val next = (current + direction).coerceIn(TOWER_BRIM_MIN, TOWER_BRIM_MAX)
        if (next != current) setTowerPrintValue(key = "prime_tower_brim_width", value = mm(next))
    }

    /** The tower keys live in the project's print changes (like every edit of the project's print profile). */
    private fun setTowerPrintValue(key: String, value: String) = setProjectPrintValue(key = key, value = value)

    /** Sets [key] in the project's print settings (a project change, not saved into the profile), like every edit of the project's print profile. */
    private fun setProjectPrintValue(key: String, value: String) {
        scope.launch {
            applyLock.withLock {
                val old = internal.resolved ?: return@withLock
                publish(resolved = old.withChanges(old.changes.with(ChangeKind.Print, old.changes.print + (key to value))), reason = StaleReason.Print, pending = null)
            }
        }
    }

    /** Tests: the project's print has the prime tower on (the library default of Orca's `enable_prime_tower` is off). */
    internal fun debugEnableTower() = setTowerPrintValue(key = "enable_prime_tower", value = "1")

    /** "All prime tower settings": the print editor opens as its own sheet on the Multi-color section, no tab switch (AC46). */
    fun onTowerAllSettingsClicked() {
        Napier.i(tag = TAG, message = "onTowerAllSettingsClicked")
        openTowerSettings()
    }

    private fun openTowerSettings() {
        prints.openProjectEditorAt(PrintSchema.MULTI_COLOR_ID)
    }

    fun onTowerDone() {
        Napier.i(tag = TAG, message = "onTowerDone")
        if (internal.towerSelected) update { it.copy(towerSelected = false) }
    }

    /** Height of the tallest object (layer count estimate). */
    private fun plateHeight(plate: ProjectPlate): Double = plate.objects.maxOfOrNull { o -> internal.hulls[o.meshFile]?.let { PlateGeometry.bounds(it, o.transform).maxZ } ?: 0.0 } ?: 0.0

    private data class OverlapKey(val meshA: String, val transformA: Transform, val meshB: String, val transformB: Transform)

    /** [check] for [PlateGeometry.fits]: cached answers from [overlapCache], new ones collected in [found] (merged on the main thread). */
    private class ExactCheck(val check: (ProjectObject, List<Point2>, ProjectObject, List<Point2>) -> Boolean, val found: Map<OverlapKey, Boolean>)

    private fun exactOverlap(s: Internal): ExactCheck {
        val known = overlapCache
        val found = HashMap<OverlapKey, Boolean>()
        val project = s.project ?: return ExactCheck(check = { _, _, _, _ -> true }, found = found)
        val check = { a: ProjectObject, fa: List<Point2>, b: ProjectObject, fb: List<Point2> ->
            // Order-independent key: the pair is asked once per side.
            val key = if (a.meshFile + a.transform < b.meshFile + b.transform) OverlapKey(a.meshFile, a.transform, b.meshFile, b.transform) else OverlapKey(b.meshFile, b.transform, a.meshFile, a.transform)
            known[key] ?: found[key] ?: runCatching {
                ExactOverlap.overlap(
                    pathA = repository.meshPath(id = project.id, obj = a),
                    transformA = a.transform,
                    footprintA = fa,
                    pathB = repository.meshPath(id = project.id, obj = b),
                    transformB = b.transform,
                    footprintB = fb,
                )
            }.getOrElse { e ->
                Napier.w(tag = TAG, message = "Exact overlap check failed, using the convex footprints", throwable = e)
                true
            }.also { found[key] = it }
        }
        return ExactCheck(check = check, found = found)
    }

    private class FitsKey(val objects: List<ProjectObject>, val bed: Bed, val hulls: Map<String, MeshHull>) {
        fun matches(o: List<ProjectObject>, b: Bed, h: Map<String, MeshHull>) = objects === o && bed == b && hulls === h
    }

    /**
     * Fit states of all objects (AC5), exact for [s]: used where the decision matters (Slice, AC6). Computes now when the background check
     * has not finished, so Slice never decides on a stale result.
     */
    private fun fitsOf(s: Internal): Map<String, Fit> {
        val objects = plateObjects(s)
        val bed = display(s).bed
        if (fitsKey?.matches(objects, bed, s.hulls) == true) return fitsResult
        fitsJob?.cancel()
        val exact = exactOverlap(s)
        fitsResult = PlateGeometry.fits(objects = objects, hullOf = { s.hulls[it.meshFile] }, bed = bed, exact = exact.check)
        overlapCache = (overlapCache + exact.found).let { if (it.size > OVERLAP_CACHE_MAX) exact.found else it }
        hotResult = PlateGeometry.hotExcluded(objects = objects, hullOf = { s.hulls[it.meshFile] }, bed = bed)
        fitsKey = FitsKey(objects, bed, s.hulls)
        return fitsResult
    }

    /** Plate, bed or hulls changed: the fit check runs in the background (latest wins) and the red / warning state follows when it is done. */
    /**
     * What [roomResult] was worked out for: the plate, the selected model's shape (mesh, rotation, scale: clones of one group share it, so
     * picking another clone needs no new check), the bed and whether the Copy panel wants the full count.
     */
    private data class RoomKey(val objects: List<ProjectObject>, val shape: RoomShape, val bed: Bed, val fullCount: Boolean, val arrangeFirst: Boolean, val blocked: List<List<Pair<Double, Double>>>, val compacted: ArrangeTower?)

    private data class RoomShape(val meshFile: String, val rotation: List<Double>, val scale: List<Double>)

    private fun ProjectObject.roomShape() = RoomShape(meshFile = meshFile, rotation = transform.rotation, scale = transform.scale)

    /** instances.md AC4 / AC5: [room] = one more of the selected model fits; [fit] = how many more fit (≤ 50), null = not asked. */
    private class RoomResult(val key: RoomKey, val room: Boolean, val fit: Int?)

    private var roomKey: RoomKey? = null
    private var roomResult: RoomResult? = null
    private var roomJob: Job? = null

    /**
     * Asks the engine's arrange (dry run, nothing changes) whether the selected model fits once more, or with the Copy panel open how
     * many more fit. Debounced; a newer plate or selection cancels the run.
     */
    private fun scheduleRoom(s: Internal) {
        val selectedId = s.session.selectedId?.takeIf { s.phase == Phase.Edit && !s.importing && !s.inWorkspace }
        val objects = plateObjects(s)
        val obj = selectedId?.let { id -> objects.firstOrNull { it.id == id } }
        val key = obj?.let { RoomKey(objects = objects, shape = it.roomShape(), bed = display(s).bed, fullCount = s.session.panel == ArrangePanel.Copy, arrangeFirst = s.arrangeAfterCopy, blocked = towerObstacle(s), compacted = towerKeepOut(s)) }
        if (key == roomKey) return
        roomKey = key
        roomJob?.cancel()
        if (key == null || obj == null) return
        val hull = s.hulls[obj.meshFile] ?: return
        if (FillPlanner.tooBig(hull = hull, transform = obj.transform, bed = key.bed, name = obj.name, printer = "") != null) return
        roomJob = scope.launch {
            delay(ROOM_DEBOUNCE)
            // Copy panel open: the full Fill bed plan (its count is the "Fill bed · N" label and the hint); else one is enough.
            var n = 0
            // "Arrange all afterwards" on: count against the arranged layout Add / Fill bed would use (not applied to the plate).
            val base = if (key.arrangeFirst) preArranged(objects = objects, hullOf = { s.hulls[it.meshFile] }, bed = key.bed, blocked = key.blocked, compacted = key.compacted) else objects
            val placed = place(
                fixed = base,
                make = { count -> (1..count).map { obj.copy(id = "room-${++n}", cloneGroup = null) } },
                target = if (key.fullCount) FillPlanner.MAX_FILL else 1,
                firstBatch = if (key.fullCount) FillPlanner.fillCandidates(hull = hull, transform = obj.transform, bed = key.bed) else 1,
                bed = key.bed,
                hullOf = { s.hulls[it.meshFile] },
                blocked = key.blocked,
                compacted = key.compacted,
            )
            if (placed == null || roomKey != key) return@launch
            Napier.d(tag = TAG, message = "Room check: ${placed.size} more fit")
            roomResult = RoomResult(key = key, room = placed.isNotEmpty(), fit = if (key.fullCount) placed.size else null)
            mutableState.value = render(internal)
        }
    }

    /**
     * [roomResult] when it was worked out for the selected model's shape on this bed. After a plate change the last answer stays until the
     * new check is done (no flicker of the note while the debounced check runs).
     */
    private fun roomOf(s: Internal, selected: ProjectObject): RoomResult? =
        roomResult?.takeIf { it.key.shape == selected.roomShape() && it.key.bed == display(s).bed && it.key.arrangeFirst == s.arrangeAfterCopy && it.key.blocked == towerObstacle(s) && it.key.compacted == towerKeepOut(s) }

    private fun scheduleFits(s: Internal) {
        val objects = plateObjects(s)
        val bed = display(s).bed
        val hulls = s.hulls
        if (fitsKey?.matches(objects, bed, hulls) == true) return
        if (objects.isEmpty() && fitsResult.isEmpty()) {
            fitsKey = FitsKey(objects, bed, hulls)
            return
        }
        fitsJob?.cancel()
        val exact = exactOverlap(s)
        fitsJob = scope.launch {
            val result = withContext(fitsRunner) {
                PlateGeometry.fits(objects = objects, hullOf = { hulls[it.meshFile] }, bed = bed, exact = exact.check) to
                    PlateGeometry.hotExcluded(objects = objects, hullOf = { hulls[it.meshFile] }, bed = bed)
            }
            overlapCache = (overlapCache + exact.found).let { if (it.size > OVERLAP_CACHE_MAX) exact.found else it }
            if (plateObjects(internal) !== objects || internal.hulls !== hulls || display(internal).bed != bed) return@launch
            fitsResult = result.first
            hotResult = result.second
            fitsKey = FitsKey(objects, bed, hulls)
            mutableState.value = render(internal)
        }
    }

    private fun layerHeight(): Double = display(internal).layerHeight

    /**
     * AC9: a project whose live profiles differ from its snapshot (or that fell back) stores the new snapshot, refs and names on
     * the first slice. Blocking.
     */
    private fun persistProfiles(project: ProjectFile, resolved: ResolvedProfiles, pending: PendingTransfer?): ProjectFile {
        repository.saveSnapshots(id = project.id, snapshots = resolved.snapshots)
        return repository.save(
            project.copy(
                printerId = resolved.printerId,
                printProfileId = resolved.printProfileId,
                filamentIds = resolved.filamentIds,
                profileNames = resolved.names,
                changes = resolved.changes,
                pendingTransfer = pending,
            ),
        )
    }

    private fun movesIn(layerEnds: List<Int>, layer: Int): Int = layerEnds[layer - 1] - layerStart(layerEnds, layer)

    private fun layerStart(layerEnds: List<Int>, layer: Int): Int = if (layer <= 1) 0 else layerEnds[layer - 2]

    private fun updatePreview(block: (Phase.Preview) -> Phase.Preview) {
        val preview = internal.phase as? Phase.Preview ?: return
        update { it.copy(phase = block(preview)) }
    }

    private fun update(block: (Internal) -> Internal) {
        val updateStart = kotlin.time.TimeSource.Monotonic.markNow()
        var next = block(internal)
        val afterBlock = updateStart.elapsedNow().inWholeMilliseconds
        // Add model AC3: a slice or an import that starts closes the add sheet.
        if (next.addSheet && !addEnabled(next)) next = next.copy(addSheet = false)
        // AC19 (print sheet): a result that goes away while the sheet is open is stale for it.
        if (internal.phase is Phase.Preview && next.phase !is Phase.Preview) printSheet?.onResultStale()
        // The toolpath preview hides the plate and the canvas drops its paint overlays (their renders come once): forget them, so the plate
        // gets them rendered again when it comes back.
        if (!platePhase(next.phase) && next.paintPreviews.isNotEmpty()) next = next.copy(paintPreviews = emptyMap())
        if (next.resolved?.printerId != internal.resolved?.printerId) {
            // AC17 "most recently used": a project opens with its printer, or a printer is picked for it.
            next.resolved?.printerId?.let { pro?.recordPrinterUsed(it) }
            printers.setSelected(next.resolved?.printerId)
            filaments.setPrinter(next.resolved?.printerId)
            prints.setPrinter(next.resolved?.printerId)
        }
        // Nozzle and plate AC16: bed temperatures follow the project's plate type.
        if (next.project?.plateType != internal.project?.plateType) {
            filaments.setPlate(next.project?.plateType?.let { ProjectPlateType.normalize(it) })
            printers.setPlate(next.project?.plateType)
        }
        // Multi-color: the list selects the active slot's filament and shows its changes.
        fun activeFilament(i: Internal) = i.resolved?.filamentIds?.let { ids -> ids.getOrNull(i.activeSlot.coerceIn(0, (ids.size - 1).coerceAtLeast(0))) }
        if (activeFilament(next) != activeFilament(internal)) filaments.setSelected(activeFilament(next))
        filaments.setSlots(slotsOf(next))
        filaments.setMultiColor(multiColorOf(next))
        if (next.resolved?.printProfileId != internal.resolved?.printProfileId) prints.setSelected(next.resolved?.printProfileId)
        next.resolved.let { r ->
            printers.setProjectOnly(r?.projectOnlyOf(ChangeKind.Printer))
            filaments.setProjectOnly(r?.projectOnlyOf(ChangeKind.Filament))
            prints.setProjectOnly(r?.projectOnlyOf(ChangeKind.Print))
        }
        if (next.resolved?.changes?.printer != internal.resolved?.changes?.printer) printers.setChanges(next.resolved?.changes?.printer.orEmpty())
        fun activeChanges(i: Internal) = i.resolved?.changes?.filamentOf(i.activeSlot).orEmpty()
        if (activeChanges(next) != activeChanges(internal)) filaments.setChanges(activeChanges(next))
        if (next.resolved?.changes?.print != internal.resolved?.changes?.print) prints.setChanges(next.resolved?.changes?.print.orEmpty())
        // Sticky: once the editor was ready it stays ready (later imports must not hide it again).
        if (!next.loaded && next.projectLoaded && (next.timedOut || (if (plateObjects(next).isEmpty()) next.canvasReady else next.modelShown))) {
            next = withTowerToggle(withFlush(withTower(next.copy(loaded = true))))
            internal = next
            scheduleFits(next)
            scheduleRoom(next)
            mutableState.value = render(internal)
            ensurePaintPreview()
            onLoaded()
            return
        }
        fun filamentsShown(i: Internal) = i.sheet == Tab.Filaments || i.paint?.addSheet != null
        if (filamentsShown(next) != filamentsShown(internal)) filaments.setVisible(filamentsShown(next))
        val beforeFlush = updateStart.elapsedNow().inWholeMilliseconds
        // A selection that went away (Delete, Cut) takes its quiet mark with it.
        if (next.selectionQuiet && next.session.selectedId == null && internal.session.selectedId != null) next = next.copy(selectionQuiet = false)
        next = withTowerToggle(withFlush(withTower(withFocus(next))))
        internal = next
        scheduleFits(next)
        scheduleRoom(next)
        val beforeRender = updateStart.elapsedNow().inWholeMilliseconds
        val rendered = render(internal)
        val afterRender = updateStart.elapsedNow().inWholeMilliseconds
        mutableState.value = rendered
        ensurePaintPreview()
        val total = updateStart.elapsedNow().inWholeMilliseconds
        if (total > 16) {
            Napier.i(tag = TAG, message = "PK_TIMING slowUpdate $total ms: block $afterBlock, setters ${beforeFlush - afterBlock}, flush/focus/fits ${beforeRender - beforeFlush}, render ${afterRender - beforeRender}, publish+preview ${total - afterRender}")
        }
    }

    /** A newly selected model (not while lay on face is open, whose exit brings the old view back) asks the canvas to focus it. */
    private fun withFocus(next: Internal): Internal {
        val selected = next.session.selectedId.takeIf { next.phase == Phase.Edit && !next.selectionQuiet }
        return when {
            selected == null -> {
                focusFallbackJob?.cancel()
                when {
                    next.focusedId == null -> next
                    // The sheet closed on the edit screen (Done, empty tap, tab reselect, back): one glide back to the plate framing.
                    next.phase == Phase.Edit -> next.copy(
                        focusedId = null, focusPending = null, coverageForOpen = false, coverageMeasuredOpen = false,
                        focusObjectId = null, focusIfNeeded = false, focusReframe = false, focusRequestId = next.focusRequestId + 1,
                    )
                    else -> next.copy(focusedId = null, focusPending = null, coverageForOpen = false, coverageMeasuredOpen = false)
                }
            }
            next.inWorkspace || selected == next.focusedId -> next
            // Sheet already open and measured: focus at once with the current coverage.
            next.coverageForOpen -> next.copy(focusedId = selected).focusing(selected)
            // Sheet opening: wait for its settled coverage (fallback timer if the UI does not report in time).
            else -> {
                focusFallbackJob?.cancel()
                focusFallbackJob = scope.launch {
                    delay(if (next.coverageMeasured) FOCUS_FALLBACK else FOCUS_FALLBACK_UNMEASURED)
                    update { s -> s.focusPending?.takeIf { s.focusEligible() }?.let { s.focusing(it) } ?: s }
                }
                next.copy(focusedId = selected, focusPending = selected)
            }
        }
    }

    private fun Internal.focusEligible(): Boolean = phase == Phase.Edit && session.selectedId != null && !selectionQuiet && !inWorkspace

    private fun dialog(title: String, message: String) = DialogState(title = title, message = message, button = Strings.OK)

    private fun String.sanitizeFileName() = replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), "_").trim()

    private companion object {
        /** AC25: the Pro feature that copying objects needs; null makes it free in the Arrange tool, the menu and the shortcuts. */
        val COPY_FEATURE: de.crysxd.pocketknife.feature.pro.ProFeature? = de.crysxd.pocketknife.feature.pro.ProFeature.Duplicate

        /** Filament chip (chip-navigation AC2): colour dots shown before "+N". */
        const val NAV_MAX_DOTS = 4
        const val WARNING_BED = "bed"
        const val WARNING_M600 = "m600"
        const val WARNING_PAUSE = "pause"
        const val WARNING_SUPPORT = "support"
        const val WARNING_TOOL = "tool"
        val SNAPSHOT_TIMEOUT = 1500.milliseconds

        /** Multi-color: filament slots per project. */
        const val MAX_SLOTS = 24

        /** Color painting AC3: up to this many slot swatches wrap onto several lines, more scroll in one line. */
        const val PAINT_SLOT_ROW_WRAP_MAX = 12
        /** Thumbnail after the last plate change (AC20): after the spawn animation, short enough to be done before most exits. */
        val THUMBNAIL_DEBOUNCE = 1500.milliseconds

        /** Exact overlap answers kept (each is a pair of placements that touch); past this the cache starts over. */
        const val OVERLAP_CACHE_MAX = 500

        /** [onWindowSizeChanged] logs a width change only when it crosses a multiple of this (dp), so a resize drag does not spam the log. */
        const val SIZE_LOG_BUCKET = 100

        /** gcode-thumbnails.md AC4: the slice never waits longer for the canvas. */
        val THUMBNAIL_TIMEOUT = 2000.milliseconds
        val SAVE_DEBOUNCE = 500.milliseconds

        /** Slice all shows "about x left" once this share of the whole run is done. */
        const val ETA_MIN_FRACTION = 0.04f
        val TOWER_DEBOUNCE = 250.milliseconds
        val FLUSH_DEBOUNCE = 150.milliseconds
        const val TOWER_WIDTH_MIN = 20.0
        const val TOWER_WIDTH_MAX = 80.0
        const val TOWER_WIDTH_STEP = 5.0
        const val TOWER_WALL_RIB = "rib"
        const val TOWER_WALL_RECTANGLE = "rectangle"
        const val TOWER_WALL_CONE = "cone"
        val TOWER_WALL_TYPES = setOf(TOWER_WALL_RIB, TOWER_WALL_RECTANGLE, TOWER_WALL_CONE)
        const val TOWER_WIDTH_DEFAULT = 35.0
        /** Orca's `wipe_tower_rib_width` default. */
        const val TOWER_RIB_WIDTH_DEFAULT = 8.0
        const val TOWER_BRIM_MIN = 0.0
        const val TOWER_BRIM_MAX = 10.0
        const val TOWER_BRIM_DEFAULT = 3.0
        /** Fraction of the viewport the prime tower panel covers (the camera frames the plate above it). */
        const val TOWER_PANEL_COVERED = 0.43
        const val TOWER_PANEL_COVERED_ERROR = 0.64
        /** instances.md AC5: the room check waits for the plate to settle (nudge runs). */
        val ROOM_DEBOUNCE = 300.milliseconds
        /** instances.md AC3: cap on extra engine passes after the first Fill bed pass; they stop as soon as one adds nothing (a pass takes a few ms). */
        const val FILL_PASSES = 100
        val COVERAGE_DEBOUNCE = 120.milliseconds
        /** Waiting for the opening sheet's settled coverage: give up after this and use the last known coverage. */
        val FOCUS_FALLBACK = 300.milliseconds
        /** Nothing was ever measured (default coverage is a guess): wait longer for the real value. */
        val FOCUS_FALLBACK_UNMEASURED = 1500.milliseconds
        /** Before the UI has measured the sheet: about the Tools menu on a phone. */
        const val DEFAULT_ARRANGE_COVERED = 0.5
        const val MIN_ARRANGE_COVERED = 0.2
        const val MAX_ARRANGE_COVERED = 0.8
        const val COVERAGE_EPS = 0.02

        /** Scale animation (220 ms) plus a short pause, so a hold-to-repeat run reframes once at its end. */
        const val REFRAME_DELAY_MS = 450L

        /** Move animation (220 ms) plus a short pause, so a nudge run follows once at its end. */
        const val REFRAME_AFTER_MOVE_MS = 400L
        const val UNDO_TOAST_MS = 5000L
        const val DEFAULT_LAYER_HEIGHT = 0.2
        const val TAG = "EditorViewModel"
        const val DEFAULT_FILAMENT_COLOR = 0xFFFF9A4DL

        /** Tile colour of an empty plate's thumbnail. */
        const val EMPTY_PLATE_COLOR = 0xFF9AA0A6L
        val LOADER_DELAY = 200.milliseconds
        val LOAD_TIMEOUT = 2500.milliseconds
        val RESOLVE_WAIT = 5.seconds
        const val EXPLAINER_INTERVAL_MS = 14L * 24 * 60 * 60 * 1000

        /** Add model AC1: the source rows of the add sheet (Paste comes first when the clipboard has models). */
        val ADD_SOURCES = listOf(
            AddMenuItemState(source = AddSource.File, label = Strings.AddModel.OPEN_FILE),
            AddMenuItemState(source = AddSource.Printables, label = Strings.AddModel.PRINTABLES),
            AddMenuItemState(source = AddSource.MakerWorld, label = Strings.AddModel.MAKERWORLD),
            AddMenuItemState(source = AddSource.Thingiverse, label = Strings.AddModel.THINGIVERSE),
        )

        val EXPLAINER = NotificationExplainerState(
            title = Strings.EXPLAINER_TITLE,
            message = Strings.EXPLAINER_MESSAGE,
            bullets = listOf(
                ExplainerBullet(icon = ExplainerIcon.Phone, title = Strings.EXPLAINER_PHONE_TITLE, text = Strings.EXPLAINER_PHONE_TEXT),
                ExplainerBullet(icon = ExplainerIcon.Bell, title = Strings.EXPLAINER_BELL_TITLE, text = Strings.EXPLAINER_BELL_TEXT),
                ExplainerBullet(icon = ExplainerIcon.Shield, title = Strings.EXPLAINER_SHIELD_TITLE, text = Strings.EXPLAINER_SHIELD_TEXT),
            ),
            allowLabel = Strings.EXPLAINER_ALLOW,
            notNowLabel = Strings.EXPLAINER_NOT_NOW,
            footnote = Strings.EXPLAINER_FOOTNOTE,
            previewApp = Strings.APP_NAME,
            previewTime = Strings.EXPLAINER_PREVIEW_TIME,
            previewTitle = Strings.SLICE_FINISHED,
            previewText = Strings.readyToPrint(Strings.EXPLAINER_PREVIEW_PROJECT),
        )

        val VIEW_OPTIONS = listOf(
            ViewOption(view = CameraView.Top, label = Strings.VIEW_TOP, face = CubeFace.Top, hiddenFace = false),
            ViewOption(view = CameraView.Front, label = Strings.VIEW_FRONT, face = CubeFace.Left, hiddenFace = false),
            ViewOption(view = CameraView.Right, label = Strings.VIEW_RIGHT, face = CubeFace.Right, hiddenFace = false),
            ViewOption(view = CameraView.Back, label = Strings.VIEW_BACK, face = CubeFace.Left, hiddenFace = true),
            ViewOption(view = CameraView.Left, label = Strings.VIEW_LEFT, face = CubeFace.Right, hiddenFace = true),
            ViewOption(view = CameraView.Bottom, label = Strings.VIEW_BOTTOM, face = CubeFace.Top, hiddenFace = true),
        )
    }

    // ---- Rendering -----------------------------------------------------------------------------

    /** Sidebar of the Expanded layout (tablet-layout AC6 to AC9, AC16). */
    private fun renderSidebar(s: Internal, preview: Boolean): SidebarState {
        val visible = !s.sidebarHidden && !s.inWorkspace
        // AC13: while slicing the list stays (dimmed, rows disabled); the preview shows stats instead (AC14).
        val showModels = (s.phase == Phase.Edit || s.phase is Phase.Slicing) && s.sheet == null
        val objects = plateObjects(s)
        return SidebarState(
            visible = visible,
            // Chip navigation AC13: with chip content open the row leads back to the list / stats it replaced.
            backLabel = when {
                s.sheet != null -> if (preview) Strings.TAB_PREVIEW else Strings.MultiColor.OBJECTS
                preview -> Strings.BACK_A11Y
                else -> Strings.PROJECTS_TITLE
            },
            toggleAccessibilityLabel = if (visible) Strings.SIDEBAR_HIDE else Strings.SIDEBAR_SHOW,
            previewTitle = if (preview) Strings.TAB_PREVIEW else null,
            objects = if (showModels) renderObjects(s) else null,
        )
    }

    /**
     * What the shortcut and menu rules read: the rendered state including the Arrange sheet's content of a selection that is only
     * marked (its buttons say what may be done with it).
     */
    private var commandState: EditorState? = null

    private fun commandScreen(): EditorState = commandState?.copy(contextMenu = state.value.contextMenu) ?: state.value

    private fun render(s: Internal): EditorState {
        val screen = renderScreen(s)
        val facts = commandFacts(s)
        val menu = s.contextMenu?.takeIf { !facts.covered && !EditorCommands.covered(screen) }?.let {
            ContextMenuState(id = it.id, x = it.x, y = it.y, sections = EditorCommands.menu(state = screen, facts = facts, onObject = it.onObject))
        }
        val full = screen.copy(contextMenu = menu)
        commandState = full
        return full.copy(shortcuts = EditorCommands.shortcuts(state = full, facts = facts), arrange = full.arrange.takeUnless { s.selectionQuiet || s.objectsSelecting })
    }

    private fun renderScreen(s: Internal): EditorState {
        val phase = s.phase
        val preview = phase as? Phase.Preview
        val slicing = phase as? Phase.Slicing
        val display = display(s)
        val fits = fitsResult
        val hasObjects = plateObjects(s).isNotEmpty()
        val plateEmpty = !hasObjects && !s.importing && s.projectLoaded
        val shownSheet = s.sheet.takeUnless { s.inWorkspace }
        // The card hides while a sheet is open (it showed through the sheet's glass); the ghost stays.
        val emptyPlate = if (plateEmpty && shownSheet == null) {
            EmptyPlateState(title = Strings.EMPTY_PLATE_TITLE, message = Strings.EMPTY_PLATE_MESSAGE, importLabel = Strings.ADD_MODEL)
        } else {
            null
        }
        val selected = plateObjects(s).firstOrNull { it.id == s.session.selectedId }.takeIf { phase == Phase.Edit }
        val selectedId = selected?.id
        // What the sheets, the camera and the insets see: nothing for a selection that is only marked.
        val sheetSelected = selected.takeUnless { s.selectionQuiet }
        // Mac spec AC27: ticked objects are marked on the canvas like selected ones.
        val ticked = tickedIds(s)
        val marked = ticked + listOfNotNull(selectedId)
        val missingPrinter = s.resolved == null && noPrinter()
        val expanded = s.layout == de.crysxd.pocketknife.core.WindowLayout.Expanded
        return EditorState(
            layout = s.layout,
            plateSwitcher = renderPlateSwitcher(s),
            plateMenu = renderPlateMenu(s),
            plateDelete = renderPlateDelete(s),
            platesOverview = renderPlatesOverview(s),
            // chip-navigation AC18: the split view's Back is the sidebar's row, on the canvas only while the sidebar is hidden.
            backButton = BackButtonState(accessibilityLabel = Strings.BACK_A11Y).takeIf { !expanded || (s.sidebarHidden && !s.inWorkspace) },
            sidebar = (if (expanded) renderSidebar(s = s, preview = preview != null) else null),
            objectsBar = if (!expanded && phase == Phase.Edit && hasObjects && sheetSelected == null && !s.towerSelected) renderObjectsBar(s) else null,
            tower = if (phase == Phase.Edit && s.towerSelected) renderTowerPanel(s) else null,
            objects = if (!expanded && s.objectsOpen && phase == Phase.Edit) renderObjects(s) else null,
            views = ViewsMenuState(
                open = s.viewsOpen,
                accessibilityLabel = Strings.CAMERA_VIEWS_A11Y,
                options = if (s.viewsOpen) VIEW_OPTIONS else emptyList(),
            ),
            addButton = AddButtonState(enabled = slicing == null && !s.importing, label = Strings.ADD_MODEL, accessibilityLabel = Strings.ADD_MODEL_A11Y),
            navBar = if (s.inWorkspace) null else renderNavBar(s = s, shownSheet = shownSheet, display = display, missingPrinter = missingPrinter),
            sheet = s.sheet?.let { renderSheet(tab = it, expanded = s.sheetExpanded, s = s, display = display) },
            canvas = CanvasState(
                bed = display.bed,
                hulls = plateObjects(s).mapNotNull { o -> s.hulls[o.meshFile]?.let { repository.meshPath(id = s.project!!.id, obj = o) to it } }.toMap(),
                objects = plateObjects(s).map { o ->
                    val parts = multiParts(o)
                    val slotColors = slotCount(s) > 1
                    // Multi-color AC14: with several slots an object draws in its slot's colour; one slot looks exactly as before.
                    CanvasObject(
                        id = o.id,
                        meshPath = repository.meshPath(id = s.project!!.id, obj = o),
                        transform = o.transform,
                        color = (if (slotColors) slotColor(s, singleSlot(o)) else display.filamentColor),
                        selected = o.id in marked,
                        error = (fits[o.id]?.error == true),
                        footprint = if (selectedId == o.id) s.hulls[o.meshFile]?.let { selectionFootprint(hull = it, transform = o.transform) } else null,
                        parts = parts?.map { p ->
                            val owner = o.id in marked
                            val chosen = s.selectedPart?.takeIf { owner && it.first == o.id }?.second
                            // A ticked part is outlined by itself; an object ticked as a whole with all its parts.
                            val partTicks = s.objectsChecked.filter { o.id in ticked && it.startsWith("${o.id}/") }
                            CanvasPart(
                                meshPath = repository.partPath(id = s.project.id, part = p),
                                color = if (slotColors) slotColor(s, p.filamentSlot) else display.filamentColor,
                                // A selected object outlines all its parts; a part chosen from the list only itself, the others dim.
                                outlined = owner && (chosen == null || chosen == p.id) && (partTicks.isEmpty() || "${o.id}/${p.id}" in partTicks),
                                dimmed = marked.isNotEmpty() && (!owner || (chosen != null && chosen != p.id) || (partTicks.isNotEmpty() && "${o.id}/${p.id}" !in partTicks)),
                            )
                        }.orEmpty(),
                        colorPainted = o.hasColorPaint,
                    )
                },
                ghostCube = plateEmpty,
                revealed = s.shown,
                dragEnabled = (selected != null || s.towerSelected) && !s.inWorkspace && !s.importing,
                dark = darkAppearance.value,
                tower = (if (platePhase(phase) && !s.inWorkspace) canvasTower(s) else null),
                highlightedExcluded = (if (phase == Phase.Edit) hotResult else emptyList()),
                layOnFaceObjectId = selected?.takeIf { s.session.layOnFace }?.id,
                paint = renderCanvasPaint(s, selected),
                paintPreview = renderCanvasPaintPreview(s, selected),
                paintPreviews = renderCanvasPaintPreviews(s, selected),
                paintRenders = s.paintRenders,
                paintPalette = paintPalette(s),
                resetViewRequest = s.resetViewRequest,
                focusRequest = if (s.focusRequestId > 0) FocusRequest(objectId = s.focusObjectId, id = s.focusRequestId, onlyIfNeeded = s.focusIfNeeded, reframe = s.focusReframe) else null,
                transformAnimation = s.layAnimation,
                selectionColor = SelectionColor.forFilament((selected ?: plateObjects(s).firstOrNull { it.id in ticked })?.let { o -> if (slotCount(s) > 1) slotColor(s, singleSlot(o)) else null } ?: display.filamentColor),
                toolColors = preview?.let { toolColors(s, it) },
                spawnAnimation = s.spawnAnimation,
                removeAnimation = s.removeAnimation,
                towerToggle = s.towerToggle,
                gcodeDimmed = preview?.stale == true,
                gcodePath = preview?.gcodePath,
                visibleMoves = preview?.layerEnds?.let { layerStart(it, preview.layer) + preview.move },
                focusFrom = preview?.takeIf { it.scrubbing }?.layerEnds?.let { layerStart(it, preview.layer) },
                focusTo = preview?.takeIf { it.scrubbing }?.layerEnds?.let { it[preview.layer - 1] },
                nozzle = preview?.scrubbing == true,
                windowFrom = preview?.layerEnds?.let { PreviewWindow.windowFrom(layers = preview.windowLayers, layerEnds = it, layer = preview.layer) },
                cameraRequest = s.cameraRequest,
                snapshotRequest = s.snapshotRequest,
                thumbnailRequest = s.thumbnailRequest,
                insets = when {
                    // Chip navigation AC14: with the sidebar hidden the preview card and the chip row cover the bottom, as on the phone.
                    preview != null && expanded && s.sidebarHidden -> ViewportInsets.PreviewExpanded.copy(bottom = ViewportInsets.Preview.bottom)
                    preview != null && expanded -> ViewportInsets.PreviewExpanded
                    preview != null -> ViewportInsets.Preview
                    selected != null && s.session.layOnFace -> ViewportInsets.LayOnFace
                    // Paint workspace: phone = bottom panel, tablet = left sidebar (painting AC8).
                    selected != null && s.paint != null -> if (expanded && s.widthDp > 0) {
                        ViewportInsets.Paint.copy(
                            top = 0.15,
                            bottom = 0.05,
                            left = 0.04 + de.crysxd.pocketknife.core.WindowLayout.sidebarFootprint(s.sidebarWidthDp).toDouble() / s.widthDp,
                        )
                    } else {
                        ViewportInsets.Paint
                    }
                    sheetSelected != null -> ViewportInsets.arrange(bottom = s.arrangeCovered)
                    s.towerSelected -> ViewportInsets.arrange(bottom = if (towerBlock(s) != null) TOWER_PANEL_COVERED_ERROR else TOWER_PANEL_COVERED)
                    else -> ViewportInsets.Edit
                }.let { base ->
                    // tablet-layout AC6: the sidebar (and its gap) covers the left of the window; the camera centres in the rest.
                    if (s.sidebarShown() && s.widthDp > 0) base.copy(left = base.left + de.crysxd.pocketknife.core.WindowLayout.sidebarFootprint(s.sidebarWidthDp).toDouble() / s.widthDp) else base
                },
            ),
            emptyPlate = emptyPlate,
            hint = Strings.NO_PRINTER_HINT.takeIf { missingPrinter && phase == Phase.Edit && !plateEmpty },
            warning = when {
                phase != Phase.Edit || fits.values.any { it.outside } -> null
                towerBlock(s) != null && !s.towerSelected -> towerBlock(s)
                fits.values.any { it.overlaps } -> Strings.Arrange.OVERLAPS_OBJECTS
                fits.values.any { it.excluded } -> Strings.OVERLAPS_EXCLUDED
                else -> paintedSupportOffObject(s)?.let { Strings.Paint.supportOffForObject(it.name) } ?: unheatedBedText(s)
            },
            warningActionLabel = Strings.Paint.ENABLE_SUPPORT.takeIf {
                phase == Phase.Edit && fits.values.none { it.outside || it.overlaps || it.excluded } && towerBlock(s) == null && paintedSupportOffObject(s) != null
            },
            sliceButton = if (phase == Phase.Edit && !plateEmpty) {
                val enabled = hasObjects && !s.importing && !s.arranging && s.resolved != null && towerBlock(s) == null
                val plates = s.project?.plates?.size ?: 1
                ButtonState(
                    label = Strings.SLICE,
                    enabled = enabled,
                    split = plates > 1,
                    moreLabel = Strings.Plates.MORE_SLICE_A11Y,
                    menu = if (plates > 1 && s.sliceMenuOpen) {
                        SliceMenuState(
                            thisLabel = Strings.Plates.SLICE_THIS,
                            thisSubtitle = s.project?.plate?.name.orEmpty(),
                            allLabel = Strings.Plates.sliceAll(plates),
                            allSubtitle = Strings.Plates.SLICE_ALL_SUB,
                        )
                    } else {
                        null
                    },
                )
            } else {
                null
            },
            progress = s.sliceAll?.let { renderSliceAll(s, it) } ?: slicing?.let {
                ProgressState(
                    title = Strings.slicingProgress((it.fraction * 100).roundToInt()),
                    stage = it.stage,
                    fraction = it.fraction,
                    cancelLabel = Strings.CANCEL,
                )
            },
            preview = preview?.let { renderPreview(it, display, s) },
            cantSlice = s.cantSlice?.let { renderCantSlice(it) },
            matchFilaments = s.pendingMatch?.match?.render(pro = !isFree()),
            sliceGate = if (s.sliceGate && phase == Phase.Edit) renderSliceGate(s) else null,
            blockingLoader = if (s.importing && s.zipPicker == null) s.loader else if (s.filePicker) BlockingLoaderState.filePicker else s.arrangeLoader,
            dialog = s.dialog,
            changesPrompt = s.pendingTransfer?.let { changesPromptOf(it) },
            gcodeError = s.gcodeError?.let {
                GcodeErrorState(
                    title = Strings.GCODE_ERROR_TITLE,
                    message = it.message,
                    editLabel = Strings.gcodeErrorEdit(PrinterSchema.gcodeLabels[it.configKey].orEmpty()),
                    closeLabel = Strings.GCODE_ERROR_CLOSE,
                )
            },
            filePicker = s.filePicker,
            zipPicker = s.zipPicker?.render(),
            addSourceSheet = s.addSource?.let { renderAddSourceSheet(source = it, dontShowChecked = s.dontShowChecked) },
            addSheet = if (!s.addSheet) {
                null
            } else {
                AddSheetState(
                    title = Strings.ADD_MODEL,
                    cancelLabel = Strings.AddModel.CANCEL,
                    sources = pasteItems(s) + ADD_SOURCES,
                    sections = HandyModelCatalog.sections,
                )
            },
            openUrl = s.openUrl,
            share = s.share,
            successHaptic = s.successHaptic,
            requestReview = s.requestReview,
            notificationPermissionRequest = s.notificationPermissionRequest,
            notificationExplainer = EXPLAINER.takeIf { s.notificationExplainer },
            projectMenu = s.project?.let { project ->
                val has = project.allObjects.isNotEmpty()
                val editing = phase == Phase.Edit
                ProjectMenuState(
                    popover = expanded,
                    accessibilityLabel = Strings.PROJECT_MENU_A11Y,
                    projectTitle = Strings.Arrange.MENU_PROJECT,
                    toolsTitle = Strings.Arrange.MENU_TOOLS,
                    tools = if (editing && !s.inWorkspace) {
                        val ready = hasObjects && !s.importing && !s.arranging
                        listOfNotNull(
                            // Tablets have it as a button in the top bar (tablet-layout AC30).
                            MoreToolState(tool = MoreTool.ArrangeAll, label = Strings.Arrange.ARRANGE_ALL, enabled = ready)
                                .takeIf { s.layout == de.crysxd.pocketknife.core.WindowLayout.Compact },
                            MoreToolState(
                                tool = MoreTool.SelectAll,
                                label = if (allTicked(s)) Strings.Commands.DESELECT_ALL else Strings.Commands.SELECT_ALL,
                                enabled = ready,
                            ),
                            MoreToolState(tool = MoreTool.DeleteAll, label = Strings.Commands.DELETE_ALL, enabled = ready, destructive = true),
                        )
                    } else {
                        emptyList()
                    },
                    items = listOf(
                        MenuItemState(ProjectAction.Duplicate, Strings.MENU_DUPLICATE, enabled = has, destructive = false),
                        MenuItemState(ProjectAction.Export, Strings.MENU_EXPORT_3MF, enabled = has && s.resolved != null, destructive = false),
                        MenuItemState(ProjectAction.Rename, Strings.MENU_RENAME_PROJECT, enabled = true, destructive = false),
                    ),
                )
            },
            renameDialog = s.renameText?.let {
                RenameDialogState(
                    title = Strings.RENAME_TITLE,
                    text = it,
                    saveEnabled = it.isNotBlank(),
                    saveLabel = Strings.SAVE,
                    cancelLabel = Strings.CANCEL,
                )
            },
            toast = s.toast,
            arrange = if (selected != null && !s.inWorkspace) {
                val hull = s.hulls[selected.meshFile]
                val room = roomOf(s, selected)
                ArrangeRenderer.arrange(
                    session = s.session,
                    objects = plateObjects(s),
                    selected = selected,
                    hull = hull,
                    arranging = s.arranging,
                    filament = renderArrangeFilament(s, selected),
                    dotColor = if (slotCount(s) > 1) slotColor(s, singleSlot(selected)) else display.filamentColor,
                    proBadge = pro?.badge().takeIf { COPY_FEATURE != null },
                    room = room?.room,
                    // A count for an older plate is not shown while the new one is worked out ("Calculating copies…").
                    copyFit = room?.takeIf { it.key == roomKey }?.fit,
                    tooBig = hull?.let { FillPlanner.tooBig(hull = it, transform = selected.transform, bed = display.bed, name = selected.name, printer = display.printer) },
                    linkCopies = s.linkCopies,
                    arrangeAfterCopy = s.arrangeAfterCopy,
                    filling = s.filling,
                    paintEnabled = !s.importing,
                    paintedColors = paintedColorCount(s, selected).takeIf { it > 0 },
                )
            } else {
                null
            },
            paint = renderPaint(s),
            enableSupportChoice = EnableSupportChoiceState(
                title = Strings.Paint.ENABLE_SUPPORT_TITLE,
                objectLabel = Strings.Paint.ENABLE_FOR_OBJECT,
                projectLabel = Strings.Paint.ENABLE_FOR_PROJECT,
                cancelLabel = Strings.Paint.CANCEL,
            ).takeIf { s.supportChoiceFor != null && s.paint == null },
            modelSettings = s.modelSettings,
            plateSettings = s.plateSettings,
            layOnFace = if (selected != null && s.session.layOnFace) ArrangeRenderer.layOnFace(session = s.session) else null,
            undo = UndoButtonState(
                visible = phase == Phase.Edit && s.project != null,
                enabled = s.undoAvailable && !s.importing,
                accessibilityLabel = Strings.Arrange.UNDO_A11Y,
            ),
            arrangeAll = ArrangeAllState(
                visible = phase == Phase.Edit && hasObjects,
                enabled = !s.importing && !s.arranging,
                label = Strings.Arrange.ARRANGE_ALL,
                accessibilityLabel = Strings.Arrange.ARRANGE_ALL_A11Y,
                inTopBar = phase == Phase.Edit && s.project != null && s.layout != de.crysxd.pocketknife.core.WindowLayout.Compact,
            ),
            outsideBedDialog = OutsideBedDialogState(
                title = Strings.Arrange.OUTSIDE_TITLE,
                message = Strings.Arrange.OUTSIDE_MESSAGE,
                arrangeLabel = Strings.Arrange.ARRANGE_ALL,
                cancelLabel = Strings.Arrange.CANCEL,
            ).takeIf { s.outsideBedDialog },
            loaded = s.loaded,
        )
    }

    private fun renderPreview(p: Phase.Preview, display: Display, s: Internal): PreviewState {
        val details = resultDetails(p, s)
        val ends = p.layerEnds
        val layerCount = ends?.size ?: 0
        val moveCount = ends?.let { movesIn(it, p.layer) } ?: 0
        return PreviewState(
            loading = ends == null,
            loadingLabel = Strings.LOADING_TOOLPATHS,
            layer = p.layer,
            layerCount = layerCount,
            layerLabel = p.layer.toString(),
            layerCountLabel = Strings.layerOf(layerCount),
            move = p.move,
            moveCount = moveCount,
            moveLabel = Strings.movesLabel(p.move, moveCount),
            layerUp = StepButtonState(enabled = ends != null && p.layer < layerCount, accessibilityLabel = Strings.LAYER_UP),
            layerDown = StepButtonState(enabled = ends != null && p.layer > 1, accessibilityLabel = Strings.LAYER_DOWN),
            movePrevious = StepButtonState(enabled = ends != null && p.move > 0, accessibilityLabel = Strings.MOVE_PREVIOUS),
            moveNext = StepButtonState(enabled = ends != null && p.move < moveCount, accessibilityLabel = Strings.MOVE_NEXT),
            time = p.printTime.formatPrintTime(),
            material = (if (details != null) Strings.dotted(formatGrams(p.grams), Strings.MultiColor.filamentsCount(details.rows.size), details.changes) else Strings.material(formatGrams(p.grams), display.filament)),
            // "all n plates sliced" left the subtitle: the "All plates" link (AC27) says it.
            details = details,
            detailsOpen = details != null && p.detailsOpen,
            warnings = resultWarnings(p, s),
            printLabel = Strings.PRINT,
            printEnabled = !p.stale,
            stale = if (p.stale) StaleState(message = if (p.staleFilament) Strings.Filaments.STALE_BANNER else Strings.STALE_BANNER, actionLabel = Strings.STALE_SLICE_AGAIN) else null,
            legend = if (colorsByFilament(p, s)) filamentLegend(p, s) else p.features.map { LegendItem(label = Strings.featureType(it.name), color = it.color) },
            layerItems = if (ends != null) renderLayerItems(p, s) else null,
            allPlatesLink = allPlatesLink(s),
        )
    }

    /** What the screen shows of the resolved profiles; formatting only, the numbers come from the Orca config. */
    private class Display(
        val printer: String,
        val filament: String,
        val filamentColor: Long,
        val print: String,
        val bed: Bed,
        val layerHeight: Double,
    )

    private fun display(s: Internal): Display {
        val resolved = s.resolved
        val names = resolved?.names
        val print = resolved?.print.orEmpty()
        val layer = print["layer_height"]?.toDoubleOrNull() ?: DEFAULT_LAYER_HEIGHT
        return Display(
            printer = names?.printer.orEmpty(),
            filament = shortName(names?.filaments?.firstOrNull()?.name.orEmpty()),
            filamentColor = names?.filaments?.firstOrNull()?.color ?: DEFAULT_FILAMENT_COLOR,
            print = shortName(names?.print.orEmpty()),
            bed = resolved?.let { PrinterGeometry.bed(it.printer) } ?: PrinterGeometry.fallbackBed(),
            layerHeight = layer,
        )
    }

    /** "Generic PLA @System" -> "Generic PLA": Orca presets carry their vendor / printer after " @". */
    private fun shortName(name: String) = name.substringBefore(" @")

    /** Chip navigation AC1, AC2, AC8, AC10, AC14: printer / filament / print profile chips; [shownSheet] = the sheet that is on screen. */
    private fun renderNavBar(s: Internal, shownSheet: Tab?, display: Display, missingPrinter: Boolean): NavBarState {
        val open = shownSheet != null
        val changes = s.resolved?.changes
        fun chip(tab: Tab, value: String, kicker: String, enabled: Boolean = true, accent: Boolean = false, dot: Boolean = false, color: Long? = null, slotDots: List<Long> = emptyList(), more: String? = null, a11y: String? = null) =
            NavChipState(
                tab = tab, value = value, kicker = kicker, selected = shownSheet == tab, enabled = enabled, accent = accent, dot = dot,
                color = color, slotDots = slotDots, more = more, a11y = a11y ?: Strings.NavBar.a11y(value = value, kicker = kicker),
            )
        if (missingPrinter) {
            return NavBarState(
                open = open,
                chips = listOf(
                    chip(tab = Tab.Printer, value = Strings.NavBar.NO_PRINTER, kicker = if (shownSheet == Tab.Printer) Strings.NavBar.NOT_SET_UP else Strings.NavBar.TAP_TO_ADD, accent = true),
                    chip(tab = Tab.Filaments, value = Strings.NavBar.FILAMENT, kicker = Strings.NavBar.NEEDS_PRINTER, enabled = false),
                    chip(tab = Tab.Settings, value = Strings.NavBar.PROFILE, kicker = Strings.NavBar.NEEDS_PRINTER, enabled = false),
                ),
            )
        }
        val resolved = s.resolved
        val printerCfg = resolved?.printer.orEmpty()
        val plate = slicePlate(s)
        val nozzle = printerCfg["nozzle_diameter"]?.firstValue()?.takeIf { it.isNotBlank() }?.let { Strings.Printers.nozzleLabel(it) }
        val printerKicker = Strings.dotted(nozzle, plate?.let { Strings.Printers.plateValue(it) })
        val count = slotCount(s)
        // AC2: "N Filaments" over the slots' colour dots and their materials ("ABS", or "ABS, PLA" when they differ).
        val filamentTypes = resolved?.filaments.orEmpty()
            .mapNotNull { it["filament_type"]?.firstValue()?.uppercase()?.takeIf { type -> type.isNotBlank() } }
            .distinct()
        val filamentDots = (0 until count).map { slotColor(s, it) }
        val printName = display.print
        val split = Regex("""^(\d+(?:\.\d+)?mm)\s+(.+)$""").matchEntire(printName)
        val layerCents = (display.layerHeight * 100).roundToInt()
        val layerText = "${layerCents / 100}.${(layerCents % 100).toString().padStart(2, '0')}"
        return NavBarState(
            open = open,
            chips = listOf(
                chip(tab = Tab.Printer, value = display.printer, kicker = printerKicker, dot = changes?.printer?.isNotEmpty() == true),
                chip(
                    tab = Tab.Filaments,
                    value = Strings.NavBar.filaments(count),
                    kicker = filamentTypes.joinToString(", "),
                    dot = changes?.filaments.orEmpty().any { it.isNotEmpty() },
                    slotDots = filamentDots.take(NAV_MAX_DOTS),
                    more = if (count > NAV_MAX_DOTS) "+${count - NAV_MAX_DOTS}" else null,
                ),
                if (split != null) {
                    chip(tab = Tab.Settings, value = split.groupValues[1], kicker = split.groupValues[2], dot = changes?.print?.isNotEmpty() == true)
                } else {
                    chip(tab = Tab.Settings, value = printName, kicker = Strings.NavBar.layers(layerText), dot = changes?.print?.isNotEmpty() == true)
                },
            ),
        )
    }

    private fun renderSheet(tab: Tab, expanded: Boolean, s: Internal, display: Display): SheetState? = when (tab) {
        Tab.Slice -> null
        Tab.Printer -> SheetState(
            tab = tab,
            title = Strings.SHEET_PRINTER,
            expanded = expanded,
            sectionTitle = null,
            rows = s.entries?.printers.orEmpty().map {
                SheetRow(
                    id = it.id,
                    title = it.name,
                    subtitle = Strings.Printers.subtitle(nozzle = it.nozzle, width = it.width.roundToInt(), depth = it.depth.roundToInt(), height = it.height.roundToInt()),
                    value = null,
                    icon = RowIcon.Printer,
                    color = null,
                    selected = it.id == s.resolved?.printerId,
                )
            },
        )
        // The UIs render the Filaments sheet from `FilamentsViewModel.state`; only the tab, title and detent come from here.
        Tab.Filaments -> SheetState(tab = tab, title = Strings.SHEET_FILAMENT, expanded = expanded, sectionTitle = null, rows = emptyList())
        // The UIs render the Settings sheet from `PrintsViewModel.state`; only the tab, title and detent come from here.
        Tab.Settings -> SheetState(tab = tab, title = Strings.SHEET_SETTINGS, expanded = expanded, sectionTitle = null, rows = emptyList())
    }
}
