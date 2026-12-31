package de.crysxd.pocketknife.core

/** Small persisted app flags. Blocking; cheap enough for the main thread (tiny files). */
interface Preferences {
    /** Background slicing AC1: when the notification explainer sheet was last shown (epoch ms), null = never. */
    var notificationExplainerShownAt: Long?

    /** The user answered the system notification prompt (granted or declined): the explainer never shows again. */
    var notificationPromptAnswered: Boolean

    /** Projects AC6: sort order persisted (true = by name, false = recent). */
    var projectsSortByName: Boolean

    /** Profiles AC11: the global active printer profile id (seeds new projects), null = none. */
    var activePrinterId: String?

    /** Profiles AC18: the filament profile id last used (seeds new projects), null = none. */
    var lastFilamentId: String?

    /** Profiles AC18: the print profile id last used (seeds new projects), null = none. */
    var lastPrintProfileId: String?

    /** AC15: the one-time MockProfiles migration finished. */
    var mockMigrationDone: Boolean

    /** AC15: JSON `{mockId: newId}` written by the migration, read by the project v1 -> v2 reader. */
    var mockMigrationMap: String?

    /** Print sheet AC7: the OctoApp promo card was closed; it never shows again on this install. */
    var octoAppPromoDismissed: Boolean

    /** Print sheet AC17: JSON `{pocketKnifePrinterId: octoAppPrinterId}`, the OctoApp printer that last printed or received a file for a printer profile. Ids only, never paths. */
    var octoAppPrinterMemory: String?

    /** Multi-color AC56: JSON `{printerId: {filaments, colors}}`, the slots last set up on each tool changer (seeds new projects). */
    var toolSlotMemory: String?

    /** App settings AC4: play the layer build-up when a slice finishes (default on). */
    var animatePreview: Boolean

    /** App settings AC5: keep slicing while the app is in the background (default on). */
    var backgroundSlicing: Boolean

    /** Multi-color AC21: slice plates whose filament temperatures do not overlap (Orca `allow_mix_temp`, default off). */
    var allowMixedTemperatures: Boolean

    /** App settings AC10: initialise Sentry at the next start (default on). */
    var crashReporting: Boolean

    /** Preview performance AC1: how many top layers the preview draws as toolpaths (default Auto). */
    var previewLayers: PreviewLayers

    /**
     * Preview performance AC13: the canvas lost its GPU context during this app run; the preview draws at most `PreviewWindow.GPU_LOST_MOVES`
     * moves. Runtime only, never written to disk: a new app start tries the normal preview again.
     */
    var previewGpuLost: Boolean

    /** App settings AC4b: multisampled model / toolpath edges in the 3D canvas (default on); applies when the next project opens. */
    var smoothEdges: Boolean

    /** Dark mode AC2: the App settings Theme choice (default System). */
    var appearance: Appearance

    /** Bug reports AC4: id of the saved project the editor opened last (never a path); cleared when that project is deleted for good. */
    var lastOpenedProjectId: String?

    /** Add model AC5: the add sources (`AddSource.name`) whose explanation sheet is skipped ("Don't show this again"). Never reset in v1. */
    var hiddenAddSourceSheets: Set<String>

    /** tablet-layout AC26: the split view's sidebar width in dp / pt, for all projects; the standard width until dragged. */
    var sidebarWidth: Int

    /** Painting AC14: brush diameter in model mm, 1 to 20 (default 4); kept across sessions and projects. */
    var paintBrushMm: Int

    /** Painting AC36: smart fill angle in degrees, 0 to 90 (Orca's range, default 30); kept across sessions and projects. */
    var paintFillAngleDeg: Int

    /** Painting AC31: a pen has painted before, so the workspace starts in pen mode. */
    var penUsed: Boolean

    /** Color painting AC2: `PaintMode.name` of the mode the paint workspace was last used in ("Supports", "Seam", "Color"); the workspace opens in it. */
    var paintMode: String

    /** Store review AC1: successful slices so far (survives updates). */
    var reviewSliceCount: Int

    /** Store review AC1: local calendar days with at least one successful slice. */
    var reviewSliceDays: Int

    /** Store review AC1: local date (ISO `yyyy-MM-dd`) of the last counted slice, null = none. */
    var reviewLastSliceDay: String?

    /** Store review AC3: when the review prompt last fired (epoch ms), null = never. */
    var reviewLastAskedAt: Long?

    /** Store review AC3: the app version the review prompt last fired in, null = never. */
    var reviewLastAskedVersion: String?

    /** Store review AC4: when a bug report or feedback was last sent (epoch ms), null = never. */
    var lastReportSentAt: Long?
}

class FilePreferences(
    private val dir: String,
) : Preferences {
    override var notificationExplainerShownAt: Long?
        get() = read("notification-explainer-shown-at")?.toLongOrNull()
        set(value) = write("notification-explainer-shown-at", value?.toString())

    override var notificationPromptAnswered: Boolean
        get() = read("notification-prompt-answered") == "1"
        set(value) = write("notification-prompt-answered", if (value) "1" else null)

    override var projectsSortByName: Boolean
        get() = read("projects-sort-by-name") == "1"
        set(value) = write("projects-sort-by-name", if (value) "1" else null)

    override var activePrinterId: String?
        get() = read("active-printer-id")
        set(value) = write("active-printer-id", value)

    override var lastFilamentId: String?
        get() = read("last-filament-id")
        set(value) = write("last-filament-id", value)

    override var lastPrintProfileId: String?
        get() = read("last-print-profile-id")
        set(value) = write("last-print-profile-id", value)

    override var mockMigrationDone: Boolean
        get() = read("mock-migration-done") == "1"
        set(value) = write("mock-migration-done", if (value) "1" else null)

    override var mockMigrationMap: String?
        get() = read("mock-migration-map")
        set(value) = write("mock-migration-map", value)

    override var octoAppPromoDismissed: Boolean
        get() = read("octoapp-promo-dismissed") == "1"
        set(value) = write("octoapp-promo-dismissed", if (value) "1" else null)

    override var octoAppPrinterMemory: String?
        get() = read("octoapp-printer-memory")
        set(value) = write("octoapp-printer-memory", value)

    // Stored inverted (`*-off`): a missing file means on, the default.
    override var toolSlotMemory: String?
        get() = read("tool-slot-memory")
        set(value) = write("tool-slot-memory", value)

    override var animatePreview: Boolean
        get() = read("animate-preview-off") != "1"
        set(value) = write("animate-preview-off", if (value) null else "1")

    override var backgroundSlicing: Boolean
        get() = read("background-slicing-off") != "1"
        set(value) = write("background-slicing-off", if (value) null else "1")

    override var allowMixedTemperatures: Boolean
        get() = read("allow-mixed-temperatures") == "1"
        set(value) = write("allow-mixed-temperatures", if (value) "1" else null)

    override var crashReporting: Boolean
        get() = read("crash-reporting-off") != "1"
        set(value) = write("crash-reporting-off", if (value) null else "1")

    override var previewLayers: PreviewLayers
        get() = read("preview-layers")?.let { name -> PreviewLayers.entries.firstOrNull { it.name == name } } ?: PreviewLayers.Auto
        set(value) = write("preview-layers", value.takeIf { it != PreviewLayers.Auto }?.name)

    override var previewGpuLost = false // runtime only (AC13)

    override var smoothEdges: Boolean
        get() = read("smooth-edges-off") != "1"
        set(value) = write("smooth-edges-off", if (value) null else "1")

    override var appearance: Appearance
        get() = read("appearance")?.let { name -> Appearance.entries.firstOrNull { it.name == name } } ?: Appearance.Dark // Future Factory Mobile Slicer : fond noir par defaut
        set(value) = write("appearance", value.takeIf { it != Appearance.Dark }?.name)

    override var lastOpenedProjectId: String?
        get() = read("last-opened-project-id")
        set(value) = write("last-opened-project-id", value)

    override var hiddenAddSourceSheets: Set<String>
        get() = read("hidden-add-source-sheets")?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
        set(value) = write("hidden-add-source-sheets", value.sorted().joinToString(",").ifEmpty { null })

    override var sidebarWidth: Int
        get() = read("sidebar-width")?.toIntOrNull()?.coerceIn(WindowLayout.SIDEBAR_MIN_WIDTH, WindowLayout.SIDEBAR_MAX_WIDTH) ?: WindowLayout.SIDEBAR_WIDTH
        set(value) = write("sidebar-width", value.takeIf { it != WindowLayout.SIDEBAR_WIDTH }?.toString())

    override var paintBrushMm: Int
        get() = read("paint-brush-mm")?.toIntOrNull()?.coerceIn(PAINT_BRUSH_MIN_MM, PAINT_BRUSH_MAX_MM) ?: PAINT_BRUSH_DEFAULT_MM
        set(value) = write("paint-brush-mm", value.coerceIn(PAINT_BRUSH_MIN_MM, PAINT_BRUSH_MAX_MM).takeIf { it != PAINT_BRUSH_DEFAULT_MM }?.toString())

    override var paintFillAngleDeg: Int
        get() = read("paint-fill-angle")?.toIntOrNull()?.coerceIn(PAINT_FILL_ANGLE_MIN_DEG, PAINT_FILL_ANGLE_MAX_DEG) ?: PAINT_FILL_ANGLE_DEFAULT_DEG
        set(value) = write("paint-fill-angle", value.coerceIn(PAINT_FILL_ANGLE_MIN_DEG, PAINT_FILL_ANGLE_MAX_DEG).takeIf { it != PAINT_FILL_ANGLE_DEFAULT_DEG }?.toString())

    override var penUsed: Boolean
        get() = read("pen-used") == "1"
        set(value) = write("pen-used", if (value) "1" else null)

    override var paintMode: String
        get() = read("paint-mode") ?: "Supports"
        set(value) = write("paint-mode", value.takeIf { it != "Supports" })

    override var reviewSliceCount: Int
        get() = read("review-slice-count")?.toIntOrNull() ?: 0
        set(value) = write("review-slice-count", value.takeIf { it != 0 }?.toString())

    override var reviewSliceDays: Int
        get() = read("review-slice-days")?.toIntOrNull() ?: 0
        set(value) = write("review-slice-days", value.takeIf { it != 0 }?.toString())

    override var reviewLastSliceDay: String?
        get() = read("review-last-slice-day")
        set(value) = write("review-last-slice-day", value)

    override var reviewLastAskedAt: Long?
        get() = read("review-last-asked-at")?.toLongOrNull()
        set(value) = write("review-last-asked-at", value?.toString())

    override var reviewLastAskedVersion: String?
        get() = read("review-last-asked-version")
        set(value) = write("review-last-asked-version", value)

    override var lastReportSentAt: Long?
        get() = read("last-report-sent-at")?.toLongOrNull()
        set(value) = write("last-report-sent-at", value?.toString())

    private fun read(name: String) = Files.readText("$dir/$name")?.trim()?.ifEmpty { null }

    private fun write(name: String, value: String?) {
        if (value != null) {
            Files.mkdirs(dir)
            Files.writeText("$dir/$name", value)
        } else {
            Files.delete("$dir/$name")
        }
    }
}

class InMemoryPreferences : Preferences {
    override var notificationExplainerShownAt: Long? = null
    override var notificationPromptAnswered = false
    override var projectsSortByName = false
    override var activePrinterId: String? = null
    override var lastFilamentId: String? = null
    override var lastPrintProfileId: String? = null
    override var mockMigrationDone = false
    override var mockMigrationMap: String? = null
    override var octoAppPromoDismissed = false
    override var octoAppPrinterMemory: String? = null
    override var toolSlotMemory: String? = null
    override var animatePreview = true
    override var backgroundSlicing = true
    override var allowMixedTemperatures = false
    override var crashReporting = true
    override var previewLayers = PreviewLayers.Auto
    override var previewGpuLost = false
    override var smoothEdges = true
    override var appearance = Appearance.System
    override var lastOpenedProjectId: String? = null
    override var hiddenAddSourceSheets: Set<String> = emptySet()
    override var sidebarWidth = WindowLayout.SIDEBAR_WIDTH
    override var paintBrushMm = PAINT_BRUSH_DEFAULT_MM
    override var paintFillAngleDeg = PAINT_FILL_ANGLE_DEFAULT_DEG
    override var penUsed = false
    override var paintMode = "Supports"
    override var reviewSliceCount = 0
    override var reviewSliceDays = 0
    override var reviewLastSliceDay: String? = null
    override var reviewLastAskedAt: Long? = null
    override var reviewLastAskedVersion: String? = null
    override var lastReportSentAt: Long? = null
}

const val PAINT_BRUSH_MIN_MM = 1
const val PAINT_BRUSH_MAX_MM = 20
const val PAINT_BRUSH_DEFAULT_MM = 4

/** Smart fill angle (Orca's smart fill, GLGizmoPainterBase). 1 to 10 degrees, default 2 (Orca's 0 to 90 / 30 fills whole smooth hulls). */
const val PAINT_FILL_ANGLE_MIN_DEG = 1
const val PAINT_FILL_ANGLE_MAX_DEG = 10
const val PAINT_FILL_ANGLE_DEFAULT_DEG = 2

/** Preview performance AC1: top layers drawn as toolpaths; [layers] null = all (Auto decides per G-code, see `PreviewWindow`). */
enum class PreviewLayers(val layers: Int?) {
    Auto(null),
    All(null),
    Top100(100),
    Top50(50),
    Top10(10),
    Top3(3),
    Top1(1),
}
