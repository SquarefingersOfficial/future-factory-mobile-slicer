package de.crysxd.pocketknife.core

import de.crysxd.pocketknife.feature.project.CheckState

/**
 * All user-facing English text (AC21). Kept in one place so it can move to translatable resources later;
 * UIs never hard-code strings.
 */
object Strings {
    /** Blocking loader message card (title + subtitle). */
    object Loader {
        fun opening(fileName: String) = "Opening $fileName"
        const val OPENING_FILE = "Opening file"
        const val READING_3MF = "Reading models and colors"
        const val READING_MODEL = "Reading the model"
        const val ADDING_MODELS = "Adding models to the plate"
        const val PREPARING_3MF = "Preparing 3MF"
        const val PACKING_3MF = "Packing models and settings"
        const val DUPLICATING = "Duplicating project"
        const val ARRANGING = "Arranging models"
        const val ARRANGING_PLATE = "Finding space on the plate"
        const val ARRANGING_PLATES = "Finding space on all plates"
        const val EXPORTING_PROFILES = "Preparing export"
        const val PACKING_PROFILES = "Packing profiles"
        const val DELETING_PROFILES = "Deleting profiles"
    }

    const val TAB_PREVIEW = "Preview"
    const val TOAST_DISMISS_A11Y = "Dismiss"

    const val SHEET_PRINTER = "Printer"
    const val SHEET_FILAMENT = "Filaments"
    const val SHEET_SETTINGS = "Process"
    /** Chip navigation: the three setup chips at the bottom of the editor. */
    object NavBar {
        const val NO_PRINTER = "No printer"
        const val TAP_TO_ADD = "Tap to add one"
        const val NOT_SET_UP = "Not set up yet"
        const val FILAMENT = "Filament"
        const val PROFILE = "Profile"
        const val NEEDS_PRINTER = "Needs a printer"
        const val ADD_PRINTER_TOAST = "Add a printer"
        fun filaments(count: Int) = if (count == 1) "1 Filament" else "$count Filaments"
        fun layers(height: String) = "$height mm layers"
        fun a11y(value: String, kicker: String) = "$value, $kicker"
    }

    const val SECTION_PROCESS = "Basic settings"

    const val CUSTOM_PRINTER_NAME = "Custom printer"
    const val CUSTOM_FILAMENT_NAME = "My PLA"
    const val CUSTOM_PRINT_NAME = "Custom print profile"

    const val ADD_MODEL = "Add model"
    const val EMPTY_PLATE_TITLE = "Your plate is empty"
    const val EMPTY_PLATE_MESSAGE = "Import an STL, 3MF or ZIP file."
    const val ADD_MODEL_A11Y = "Add model"
    const val BACK_A11Y = "Back to editing"
    const val SIDEBAR_HIDE = "Hide sidebar"
    const val SIDEBAR_SHOW = "Show sidebar"
    const val SIDEBAR_WIDTH_A11Y = "Sidebar width"
    const val MODELS = "Models"
    const val NO_MODELS_YET = "No models yet"
    const val CAMERA_VIEWS_A11Y = "Camera views"
    const val VIEW_TOP = "Top"
    const val VIEW_FRONT = "Front"
    const val VIEW_RIGHT = "Right"
    const val VIEW_BACK = "Back"
    const val VIEW_LEFT = "Left"
    const val VIEW_BOTTOM = "Bottom"
    const val SLICE = "Slice"
    const val CANCEL = "Cancel"
    const val PRINT = "Print"
    const val STATS_TIME = "Print time"
    const val STATS_MATERIAL = "Filament"
    const val LAYER_UP = "Layer up"
    const val LAYER_DOWN = "Layer down"
    const val MOVE_PREVIOUS = "Previous move"
    const val MOVE_NEXT = "Next move"
    const val OK = "OK"
    const val LOADING_TOOLPATHS = "Loading toolpaths…"

    fun slicingProgress(percent: Int?) = if (percent == null) "Slicing…" else "Slicing… $percent%"
    fun layerOf(total: Int) = "of $total"
    fun movesLabel(move: Int, count: Int) = "$move/$count"
    /** "a · b · c": joins the parts that are neither null nor blank (a missing part never leaves a leading or doubled separator). */
    fun dotted(vararg parts: String?): String = parts.filter { !it.isNullOrBlank() }.joinToString(separator = " · ")

    private val unitAfterNumber = Regex("""(\d) (mm/s²|mm/s|mm²|mm|°C|%|g|min|h)(?![\p{L}\d])""")

    /**
     * Keeps a number and its unit on one line (U+00A0 between them) and "mm/s" unbreakable (U+2060 word joiners around the slash), so
     * summaries never wrap as "350 mm/" | "s travel" or "0,4" | "mm lines". Both platforms render the resulting string as is.
     */
    fun keepUnits(text: String): String =
        unitAfterNumber.replace(text) { m -> m.groupValues[1] + "\u00A0" + m.groupValues[2] }
            .replace("mm/s", "mm\u2060/\u2060s")

    fun material(grams: String, filament: String) = dotted(grams, filament)

    const val MODEL_TOO_BIG = "The model is larger than the printer's build volume."

    fun importFailedTitle(fileName: String) = "Couldn't open “$fileName”"
    const val IMPORT_FAILED_NOT_STL = "The file is not a valid STL file."
    const val IMPORT_FAILED_EMPTY = "The file doesn't contain any triangles."
    const val IMPORT_FAILED_READ = "The file couldn't be read."

    const val SLICE_FAILED_TITLE = "Slicing failed"
    const val SLICE_FAILED_OUTSIDE = "The model is outside the printable area."
    const val SLICE_FAILED_EMPTY = "There is nothing to print. The model may be too small or too thin."
    const val PROFILES_UNAVAILABLE = "The printer profiles couldn't be loaded."
    const val PROFILE_FALLBACK = "A profile of this project was removed; a default is used instead."
    const val VALUE_OFF = "Off"
    const val VALUE_ON = "On"
    const val VALUE_AUTO = "Auto"

    const val INTERRUPTED_TITLE = "Slicing interrupted"
    const val INTERRUPTED_MESSAGE = "Slicing was interrupted because the app was closed in the background."

    /** The system killed the app while it sliced (stopped-while-slicing spec AC3). */
    object StoppedWhileSlicing {
        const val TITLE = "Slicing stopped"
        const val OPEN = "Open project"
        const val OK = "OK"

        fun message(projectName: String): String {
            val os = if (copyForIos) "iOS" else "Android"
            return "$os stopped Future Factory Mobile Slicer while it was slicing “$projectName”, most likely because slicing needed more memory " +
                "than this device allows. Try fewer or smaller objects per plate, or split them across plates."
        }
    }

    const val SHARE_FAILED_TITLE = "Sharing failed"

    // Background slicing
    const val APP_NAME = "Future Factory Mobile Slicer"
    const val NOTIFICATION_CHANNEL_SLICING = "Slicing"
    const val NOTIFICATION_CHANNEL_SLICE_RESULT = "Slice results"
    fun backgroundTitle(projectName: String) = "Slicing $projectName"

    /** Status bar chip of the Android Live Update; under 7 characters so the system never cuts it. */
    fun backgroundChip(percent: Int) = "$percent%"
    const val SLICE_FINISHED = "Slicing finished"
    fun readyToPrint(projectName: String) = "$projectName is ready to print."

    // Notification explainer sheet (design: Main / AndroidSlice "Slice in the background")
    const val EXPLAINER_TITLE = "Slice in the background"
    const val EXPLAINER_MESSAGE = "Slicing large models can take a few minutes. Allow notifications and you can leave " +
        "the app; you get a notification when your plate is ready."
    const val EXPLAINER_PHONE_TITLE = "Keep using your phone"
    const val EXPLAINER_PHONE_TEXT = "Slicing continues while Future Factory Mobile Slicer is closed."
    const val EXPLAINER_BELL_TITLE = "Know when it is done"
    const val EXPLAINER_BELL_TEXT = "One alert when slicing finishes or fails."
    const val EXPLAINER_SHIELD_TITLE = "Only about your slices"
    const val EXPLAINER_SHIELD_TEXT = "No marketing, no daily nudges."
    const val EXPLAINER_ALLOW = "Allow notifications"
    const val EXPLAINER_NOT_NOW = "Not now"
    const val EXPLAINER_FOOTNOTE = "You can change this anytime in Settings."
    const val EXPLAINER_PREVIEW_TIME = "now"
    const val EXPLAINER_PREVIEW_PROJECT = "Benchy test plate"

    // Projects
    const val PROJECTS_TITLE = "Projects"
    const val PROJECTS_EMPTY_TITLE = "No projects yet"
    const val PROJECTS_EMPTY_MESSAGE = "Tap New project or open an STL, 3MF or ZIP file."
    const val PROJECTS_NO_MATCH = "No projects match your search."
    const val OPEN_FILE = "Open file"
    const val SEARCH_PLACEHOLDER = "Search projects"
    fun cardOptions(name: String) = "Options for $name"
    const val NEW_PROJECT = "New project"
    const val SAVE = "Save"
    const val UNDO = "Undo"
    const val MENU_OPEN = "Open"
    const val MENU_RENAME = "Rename"
    const val MENU_RENAME_PROJECT = "Rename project"
    const val MENU_DUPLICATE = "Duplicate"
    const val MENU_EXPORT_3MF = "Export 3MF"
    const val MENU_DELETE = "Delete"
    const val PROJECT_MENU_A11Y = "Project menu"
    const val RENAME_TITLE = "Rename project"
    const val DAMAGED_PROJECT = "Damaged project"
    const val PROJECT_TOO_NEW = "Can't open; update the app"
    const val SORT_BY_RECENT = "Sort: Recent"
    const val SORT_BY_NAME = "Sort: Name"
    const val TODAY = "Today"
    const val YESTERDAY = "Yesterday"
    const val IMPORT_FAILED_3MF = "The file is not a valid 3MF file."
    const val IMPORT_FAILED_NO_MODELS = "No models in this 3MF."
    const val IMPORT_FAILED_ZIP_NO_MODELS = "No STL or 3MF files in this ZIP."
    const val IMPORT_FAILED_ZIP_TOO_LARGE = "This ZIP is too large to open."
    const val EXPORT_FAILED_TITLE = "Export failed"
    const val EXPORT_FAILED_MESSAGE = "The 3MF file couldn't be created."
    const val DUPLICATE_FAILED_TITLE = "Duplicate failed"
    const val OPEN_FAILED_TITLE = "Can't open project"
    const val OPEN_FAILED_MESSAGE = "The project is damaged or its model is missing."
    const val FILE_FAILED = "Couldn't open the file"
    fun projectCount(count: Int) = if (count == 1) "1 project" else "$count projects"
    const val SELECT = "Select"
    const val SELECT_PROJECTS_TITLE = "Select projects"
    const val SELECT_ALL = "Select all"
    const val DESELECT_ALL = "Deselect all"
    fun selectedCount(count: Int) = "$count selected"
    fun deleteProjects(count: Int) = when (count) {
        0 -> "Delete"
        1 -> "Delete 1 project"
        else -> "Delete $count projects"
    }
    fun deleteProjectsQuestion(count: Int) = if (count == 1) "Delete 1 project?" else "Delete $count projects?"
    fun projectsDeleted(count: Int) = if (count == 1) "1 project deleted" else "$count projects deleted"
    fun deleteProjectsMessage(names: List<String>): String {
        val shown = if (names.size > 3) names.take(2) + "${names.size - 2} more" else names
        val list = if (shown.size > 1) shown.dropLast(1).joinToString(", ") + " and " + shown.last() else shown.firstOrNull().orEmpty()
        return "$list will be removed from this device. This cannot be undone."
    }
    fun modelCount(count: Int) = when (count) {
        0 -> "empty"
        1 -> "1 model"
        else -> "$count models"
    }
    fun projectMeta(printer: String, models: Int) = dotted(printer, modelCount(models))
    fun todayAt(time: String) = "Today, $time"
    fun deleted(name: String) = "Deleted “$name”"
    fun duplicatedAs(name: String) = "Duplicated as “$name”"

    /** Orca's progress texts → plain English ("Generating walls"). Unknown texts are shown as they are. (No engine name.) */
    fun stage(orca: String): String {
        val lower = orca.lowercase()
        val text = when {
            "slicing mesh" in lower || "slicing" == lower.trim() -> "Slicing layers"
            "perimeter" in lower || "wall" in lower -> "Generating walls"
            "infill" in lower -> "Generating infill"
            "support" in lower -> "Generating supports"
            "skirt" in lower || "brim" in lower -> "Generating skirt and brim"
            "export" in lower || "g-code" in lower || "gcode" in lower -> "Writing G-code"
            "overhang" in lower -> "Detecting overhangs"
            "ironing" in lower -> "Generating ironing"
            "process" in lower && "object" in lower -> "Preparing model"
            "validat" in lower || "initializ" in lower || "prepar" in lower -> "Preparing"
            else -> orca
        }
        return text
    }

    /** Orca feature type (G-code ;TYPE:) → legend label. */
    fun featureType(orca: String): String = when (orca) {
        "Inner wall" -> "Inner wall"
        "Outer wall" -> "Outer wall"
        "Overhang wall" -> "Overhang wall"
        "Sparse infill" -> "Sparse infill"
        "Internal solid infill" -> "Solid infill"
        "Top surface" -> "Top surface"
        "Bottom surface" -> "Bottom surface"
        "Ironing" -> "Ironing"
        "Bridge" -> "Bridge"
        "Internal Bridge" -> "Internal bridge"
        "Gap infill" -> "Gap fill"
        "Skirt" -> "Skirt"
        "Brim" -> "Brim"
        "Support" -> "Support"
        "Support interface" -> "Support interface"
        "Support transition" -> "Support transition"
        "Prime tower" -> "Prime tower"
        "Custom" -> "Custom"
        else -> orca
    }

    // ---- Settings editor ----
    const val EDIT_ERR_NUMBER = "Enter a number"
    const val EDIT_ERR_NAME = "Enter a name"
    const val EDIT_ERR_COLOUR = "Enter a colour like #FF8800"
    const val EDIT_ERR_AREA_SIZE = "Must be greater than 0"
    fun editMin(value: String) = "Minimum $value"
    fun editMax(value: String) = "Maximum $value"

    const val EDIT_ON = "On"
    const val EDIT_OFF = "Off"
    const val EDIT_AUTO = "Auto"
    const val EDIT_CUSTOM_SHAPE = "Custom shape"
    const val EDIT_NO_AREAS = "none"
    fun editAreas(count: Int) = if (count == 1) "1 area" else "$count areas"
    fun editLines(count: Int) = when (count) {
        0 -> "Empty"
        1 -> "1 line"
        else -> "$count lines"
    }
    fun editMoreLines(count: Int) = if (count == 1) "… 1 more line" else "… $count more lines"
    fun editSettingCount(count: Int) = if (count == 1) "1 setting" else "$count settings"
    fun editChangedCount(count: Int) = "$count changed"
    fun editFromLibraryCount(count: Int) = "$count from library"
    fun editUnsavedA11y(label: String) = "$label has an unsaved change. Tap to undo."
    fun editLibraryA11y(label: String) = "$label differs from the library. Tap to reset to the default value."
    fun editLibraryYours(library: String, yours: String) = dotted("Default: $library", "Yours: $yours") // "Default" in reset confirms

    const val EDIT_DISCARD_TITLE = "Discard changes?"
    const val EDIT_DISCARD_MESSAGE = "Your changes will be lost."
    const val EDIT_DISCARD = "Discard"
    const val EDIT_KEEP_EDITING = "Keep editing"
    const val EDIT_FIX_TITLE = "Some values are invalid"
    const val EDIT_FIX_MESSAGE = "Fix them to save, or discard your changes."
    const val EDIT_FIX = "Fix"
    const val EDIT_DISCARD_CHANGES = "Discard changes"
    fun editUndoFieldTitle(label: String) = "Undo your change to $label?"
    fun editUndoFieldMessage(saved: String) = if (saved.isEmpty()) "Back to the saved value." else "Back to the saved value: $saved."
    const val EDIT_UNDO = "Undo"
    fun editResetFieldTitle(label: String) = "Reset $label?"
    fun editResetGcodeTitle(label: String) = "Reset $label to the default G-code?"
    fun editResetValuesTitle(count: Int, section: String) = if (count == 1) "Reset 1 value in $section?" else "Reset $count values in $section?"
    fun editResetSectionMessage(count: Int) = "${editSettingCount(count)} will return to the default values."
    fun editResetAllTitle(name: String) = "Reset $name to default?"
    fun editResetAllMessage(count: Int) = "${editSettingCount(count)} will return to the default values."
    const val EDIT_RESET = "Reset"
    const val EDIT_KEEP_MINE = "Keep mine"
    const val EDIT_SAVE_FAILED_TITLE = "Couldn't save"
    const val EDIT_SAVE_FAILED_MESSAGE = "The changes couldn't be saved."
    const val EDIT_TRY_AGAIN = "Try again"

    // Editor chrome (labels of fixed controls)
    const val EDIT_SAVING = "Saving…"
    const val EDIT_SIMPLE = "Simple"
    const val EDIT_ADVANCED = "Advanced"
    const val EDIT_RESET_SECTION = "Reset section to defaults"
    const val EDIT_RESET_ALL = "Reset whole profile to defaults"
    const val EDIT_RESET_ALL_PRINTER = "Reset whole printer to defaults"
    const val EDIT_ADVANCED_ONLY = "advanced only"
    fun editAdvancedOnlyNote(section: String) = "All $section settings are advanced. Switch to Advanced to see them."
    const val EDIT_JUMP_HEADER = "Jump to group"
    const val EDIT_RESET_FIELD_A11Y = "Reset to default value"
    const val EDIT_HELP_A11Y = "Show help"
    const val EDIT_BACK_A11Y = "Back"
    const val EDIT_SEARCH_A11Y = "Search settings"
    const val EDIT_DONE = "Done"
    const val EDIT_EDITED = "edited"
    fun editWarningCount(count: Int) = if (count == 1) "1 warning" else "$count warnings"
    const val EDIT_ADD_AREA = "Add area"
    const val EDIT_REMOVE_AREA_A11Y = "Remove area"
    const val EDIT_USE_DEFAULT = "Use default"
    const val EDIT_EDIT = "Edit"
    const val EDIT_CLOSE = "Close"
    const val EDIT_SEARCH_ALL = "Search all settings"
    const val EDIT_CLEAR_SEARCH = "Clear search"
    const val EDIT_PICKER_SEARCH = "Search"
    const val EDIT_COLOUR_TITLE = "Colour"
    const val EDIT_COLOUR_CUSTOM = "Custom"
    const val EDIT_COLOUR_ORANGE = "Orange"
    const val EDIT_COLOUR_RUST = "Rust"
    const val EDIT_COLOUR_RED = "Red"
    const val EDIT_COLOUR_YELLOW = "Yellow"
    const val EDIT_COLOUR_GREEN = "Green"
    const val EDIT_COLOUR_BLUE = "Blue"
    const val EDIT_COLOUR_PURPLE = "Purple"
    const val EDIT_COLOUR_WHITE = "White"
    const val EDIT_COLOUR_BLACK = "Black"
    const val EDIT_GCODE_EMPTY = "Empty"
    const val EDIT_GCODE_META = "Monospace · soft wrap"
    const val EDIT_GCODE_INFO = "Info"
    const val EDIT_GCODE_INFO_TITLE = "Placeholders"
    const val EDIT_GCODE_INFO_INTRO = "Available in this field. Tap one to insert it at the cursor. [square] values come from the profile; {curly} values are computed while slicing."
    const val EDIT_CLOSED_TITLE = "Editor closed"
    const val EDIT_REOPEN = "Open again"

    // G-code editor (AC15 to AC17)
    const val EDIT_DISCARD_GCODE_TITLE = "Discard G-code changes?"
    const val EDIT_DISCARD_GCODE_MESSAGE = "Your changes to this G-code will be lost."

    // Search and help (print-settings AC15, AC17 to AC20)
    fun editSearchHint(count: Int) = "Search all $count settings by name, help text or group."
    fun editSearchEmpty(query: String) = "No setting matches “$query”"
    fun editResultCount(count: Int) = if (count == 1) "1 result" else "$count results"
    fun editPath(section: String, group: String?) = if (group.isNullOrBlank()) section else "$section › $group"
    fun editHelpRange(min: String, max: String) = "Range $min to $max."
    fun editHelpRangePercent(min: String, max: String, percentMin: String, percentMax: String) =
        "Range $min to $max or $percentMin to $percentMax."
    fun editHelpMinimum(min: String) = "Minimum $min."
    fun editHelpMaximum(max: String) = "Maximum $max."
    fun editHelpDefault(value: String) = "Default $value."
    fun editHelpOptions(labels: List<String>) = "Options: ${labels.joinToString(separator = ", ")}."

    // G-code placeholder reference (names are real Orca placeholders)
    const val GCODE_INFO_TEMPERATURES = "Temperatures"
    const val GCODE_INFO_LAYERS = "Layers"
    const val GCODE_INFO_POSITIONS = "Positions"
    const val GCODE_INFO_FILAMENT = "Filament"
    const val GCODE_INFO_CONDITIONALS = "Conditionals"
    const val GCODE_INFO_NOZZLE_TEMP_FIRST = "Nozzle, first layer"
    const val GCODE_INFO_NOZZLE_TEMP = "Nozzle"
    const val GCODE_INFO_BED_TEMP_FIRST = "Bed, first layer"
    const val GCODE_INFO_LAYER_NUM = "Layer number"
    const val GCODE_INFO_LAYER_Z = "Layer height (Z)"
    const val GCODE_INFO_MAX_LAYER_Z = "Highest layer Z"
    const val GCODE_INFO_LAYER_COUNT = "Total layers"
    const val GCODE_INFO_FIRST_LAYER_HEIGHT = "First layer height"
    const val GCODE_INFO_PRINT_MIN_X = "Print area min X"
    const val GCODE_INFO_PRINT_MIN_Y = "Print area min Y"
    const val GCODE_INFO_PRINT_MAX_X = "Print area max X"
    const val GCODE_INFO_PRINT_MAX_Y = "Print area max Y"
    const val GCODE_INFO_BED_MAX_X = "Bed max X"
    const val GCODE_INFO_BED_MAX_Y = "Bed max Y"
    const val GCODE_INFO_FILAMENT_TYPE = "Filament type"
    const val GCODE_INFO_INITIAL_TOOL = "First tool"
    const val GCODE_INFO_CURRENT_EXTRUDER = "Current extruder"
    const val GCODE_INFO_NEXT_EXTRUDER = "Next extruder"
    const val GCODE_INFO_PREVIOUS_EXTRUDER = "Previous extruder"
    const val GCODE_INFO_IF_LAYER = "If after the first layer"
    const val GCODE_INFO_IF_FILAMENT = "If filament is PLA"
    const val GCODE_INFO_IF_NOZZLE = "If nozzle is 0.4 mm"
    const val GCODE_INFO_ELSE = "Else"

    /** Printer editor schema. */
    object PrinterEditor {
        const val TAB_BASIC = "Basic"
        const val TAB_EXTRUDER = "Extruder"
        const val TAB_MOTION = "Motion"
        const val TAB_GCODE = "G-code"

        const val NAME = "Name"
        const val CAPTION_LIBRARY = "Library printer"
        fun captionLibrary(name: String?) = if (name.isNullOrBlank()) CAPTION_LIBRARY else dotted("From library", name)

        // Section summaries (Pages menu); numbers arrive formatted with the user's decimal separator.
        const val TAB_NOTES = "Notes"
        const val SUMMARY_CUSTOM_BED = "Custom bed shape"
        fun summaryBasic(bed: String, flavor: String) = dotted(bed, flavor)

        fun summaryExtruder(length: String, speed: String, zHop: String?) =
            dotted("Retract $length mm at $speed mm/s", if (zHop == null) "Z-hop off" else "Z-hop $zHop mm")
        fun summaryMotion(speed: String, accel: String) = dotted("$speed mm/s", "$accel mm/s²")
        fun summaryGcode(start: Int, end: Int) = dotted("Start ${gcodeLines(start)}", "End ${gcodeLines(end)}")
        private fun gcodeLines(n: Int) = when (n) {
            0 -> "empty"
            1 -> "1 line"
            else -> "$n lines"
        }
        const val NOTES = "Printer notes"
        const val CAPTION_CUSTOM = "Custom printer"
        const val BED_X = "Bed size X"
        const val BED_Y = "Bed size Y"
        const val ORIGIN_X = "Origin X"
        const val ORIGIN_Y = "Origin Y"
        const val HEIGHT = "Printable height"
        const val NOZZLE_DIAMETER = "Nozzle diameter"
        const val FLAVOR = "G-code flavor"
        const val Z_OFFSET = "Z offset"
        const val EXCLUDED_AREAS = "Excluded areas"
        const val RETRACTION_LENGTH = "Retraction length"
        const val RETRACTION_SPEED = "Retraction speed"
        const val DERETRACTION_SPEED = "Deretraction speed"
        const val Z_HOP = "Z-hop height"
        const val RETRACT_ON_LAYER = "Retract on layer change"
        const val RESTART_EXTRA = "Extra length on restart"
        const val TRAVEL_THRESHOLD = "Travel distance threshold"
        const val WIPE = "Wipe while retracting"
        const val WIPE_DISTANCE = "Wipe distance"
        const val RETRACT_BEFORE_WIPE = "Retract before wipe"
        const val Z_HOP_TYPE = "Z-hop type"
        const val Z_HOP_SURFACES = "Z-hop on surfaces"
        const val LIFT_ABOVE = "Only lift Z above"
        const val LIFT_BELOW = "Only lift Z below"
        const val TRAVEL_ANGLE = "Traveling angle"
        const val MIN_LAYER = "Min layer height"
        const val MAX_LAYER = "Max layer height"
        const val SPEED_X = "Max speed X"
        const val SPEED_Y = "Max speed Y"
        const val SPEED_Z = "Max speed Z"
        const val SPEED_E = "Max speed E"
        const val ACCEL_X = "Max acceleration X"
        const val ACCEL_Y = "Max acceleration Y"
        const val ACCEL_Z = "Max acceleration Z"
        const val ACCEL_E = "Max acceleration E"
        const val ACCEL_EXTRUDING = "Max acceleration extruding"
        const val ACCEL_RETRACTING = "Max acceleration retracting"
        const val ACCEL_TRAVEL = "Max acceleration travel"
        const val JERK_X = "Jerk X"
        const val JERK_Y = "Jerk Y"
        const val JERK_Z = "Jerk Z"
        const val JERK_E = "Jerk E"
        const val JUNCTION_DEVIATION = "Junction deviation"
        const val EMIT_LIMITS = "Emit limits to G-code"
        const val GCODE_START = "Machine start G-code"
        const val GCODE_END = "Machine end G-code"
        const val GCODE_BEFORE_LAYER = "Before layer change G-code"
        const val GCODE_LAYER = "Layer change G-code"
        const val GCODE_PAUSE = "Pause G-code"
        const val GCODE_CHANGE_FILAMENT = "Change filament G-code"

        const val FLAVOR_MARLIN2 = "Marlin 2"
        const val FLAVOR_MARLIN = "Marlin (legacy)"
        const val FLAVOR_KLIPPER = "Klipper"
        const val FLAVOR_REPRAP = "RepRapFirmware"
        const val ZHOP_AUTO = "Auto"
        const val ZHOP_NORMAL = "Normal"
        const val ZHOP_SLOPE = "Slope"
        const val ZHOP_SPIRAL = "Spiral"
        const val SURFACES_ALL = "All surfaces"
        const val SURFACES_TOP = "Top only"
        const val SURFACES_BOTTOM = "Bottom only"
        const val SURFACES_TOP_BOTTOM = "Top and bottom"

        // Warnings (AC16, never block Save)
        const val WARN_BED_ZERO = "Bed size is 0; nothing can be printed."
        const val WARN_LAYER_MIN = "Min layer height is above 80% of the nozzle diameter."
        const val WARN_LAYER_MAX = "Max layer height is above the nozzle diameter."
        const val WARN_LAYER_ORDER = "Max layer height is below the min layer height."
        const val WARN_START_EMPTY = "Start G-code is empty; the printer will not heat or home."
        const val WARN_EXCLUDED_OUTSIDE = "An excluded area is outside the bed."
        const val WARN_EXCLUDED_OVERLAP = "Two excluded areas overlap."

        // G-code placeholder chips
        const val CHIP_NOZZLE_TEMP_FIRST = "Nozzle temp"
        const val CHIP_BED_TEMP_FIRST = "Bed temp"
        const val CHIP_BED_X = "Bed max X"
        const val CHIP_BED_Y = "Bed max Y"
        const val CHIP_PRINT_MIN_X = "Print min X"
        const val CHIP_PRINT_MIN_Y = "Print min Y"
        const val CHIP_PRINT_MAX_X = "Print max X"
        const val CHIP_PRINT_MAX_Y = "Print max Y"
        const val CHIP_LAYER_NUM = "Layer number"
        const val CHIP_LAYER_Z = "Layer Z"
        const val CHIP_MAX_LAYER_Z = "Highest Z"
        const val CHIP_LAYER_COUNT = "Total layers"
    }

    /** Filament editor schema. */
    object FilamentEditor {
        const val TAB_FILAMENT = "Filament"
        const val TAB_COOLING = "Cooling"
        const val TAB_GCODE = "G-code"
        const val TAB_NOTES = "Notes"

        const val NAME = "Name"
        const val CAPTION_CUSTOM = "Custom filament"
        const val CAPTION_LIBRARY = "Library filament"
        fun captionLibrary(name: String?) = if (name.isNullOrBlank()) CAPTION_LIBRARY else dotted("From library", name)
        const val TYPE = "Type"
        const val VENDOR = "Vendor"
        const val VENDOR_UNKNOWN = "(Unknown)"
        const val LIBRARY_HINT = "Set by the library profile"
        const val LIBRARY_TYPE_HINT = "Set by the library profile. To use another material, add a filament in the Filaments list."
        const val COLOUR = "Colour"
        const val DIAMETER = "Diameter"
        const val DENSITY = "Density"
        const val PRICE = "Price"
        const val NOZZLE_FIRST = "Nozzle temperature, first layer"
        const val NOZZLE_OTHER = "Nozzle temperature, other layers"
        const val FLOW_RATIO = "Flow ratio"
        const val MAX_VOLUMETRIC_SPEED = "Max volumetric speed"
        const val SOFTENING = "Softening temperature"
        const val IDLE = "Idle temperature"
        const val IDLE_HINT = "0 turns it off"
        const val RANGE_MIN = "Recommended nozzle temperature, min"
        const val RANGE_MAX = "Recommended nozzle temperature, max"
        const val SHRINK_XY = "Shrinkage XY"
        const val SHRINK_Z = "Shrinkage Z"
        const val SOLUBLE = "Soluble material"
        const val SUPPORT_MATERIAL = "Support material"
        const val RAMMING = "Filament ramming length"
        const val CHAMBER_TARGET = "Chamber temperature, target"
        const val CHAMBER_MIN = "Chamber temperature, minimal"
        const val PRESSURE_ADVANCE_ENABLE = "Enable pressure advance"
        const val PRESSURE_ADVANCE = "Pressure advance"
        const val ADAPTIVE_PRESSURE_ADVANCE = "Enable adaptive pressure advance (beta)"

        fun bedLabel(plate: String, first: Boolean) = "$plate, ${if (first) "first layer" else "other layers"}"

        const val FAN_MIN = "Min fan speed threshold, fan speed"
        const val FAN_MIN_TIME = "Min fan speed threshold, layer time"
        const val FAN_MAX = "Max fan speed threshold, fan speed"
        const val FAN_MAX_TIME = "Max fan speed threshold, layer time"
        const val FAN_OFF_LAYERS = "No cooling for the first layers"
        const val FAN_FULL_LAYER = "Full fan speed at layer"
        const val FAN_ALWAYS_ON = "Keep fan always on"
        const val SLOW_DOWN = "Slow printing down for better layer cooling"
        const val KEEP_OUTER_WALLS = "Don't slow down outer walls"
        const val SLOW_DOWN_MIN_SPEED = "Min print speed"
        const val OVERHANG_FAN = "Force cooling for overhangs and bridges"
        const val OVERHANG_THRESHOLD = "Overhang cooling activation threshold"
        const val OVERHANG_SPEED = "Overhangs and external bridges fan speed"
        const val INTERNAL_BRIDGE_FAN = "Internal bridges fan speed"
        const val SUPPORT_INTERFACE_FAN = "Support interface fan speed"
        const val IRONING_FAN = "Ironing fan speed"

        const val GCODE_START = "Filament start G-code"
        const val GCODE_ROLE = "Change extrusion role G-code"
        const val GCODE_END = "Filament end G-code"
        const val NOTES = "Filament notes"

        // Filament types (Orca's own ids), with one line each.
        const val TYPE_OTHER = "Other"
        val TYPES: List<Triple<String, String, String>> = listOf(
            Triple("PLA", "PLA", "Polylactic acid; easy, low warp"),
            Triple("PETG", "PETG", "Tough, slightly flexible, glossy"),
            Triple("ABS", "ABS", "Heat resistant; needs an enclosure"),
            Triple("ASA", "ASA", "Like ABS, UV resistant for outdoor parts"),
            Triple("TPU", "TPU", "Flexible; print slowly"),
            Triple("PA", "PA", "Nylon; strong, absorbs moisture"),
            Triple("PC", "PC", "Polycarbonate; very heat resistant"),
            Triple("PVA", "PVA", "Water-soluble support"),
            Triple("HIPS", "HIPS", "Support for ABS; dissolves in limonene"),
            Triple("PP", "PP", "Polypropylene; chemical resistant"),
            Triple("PET", "PET", "Food-safe grades, rigid"),
            Triple("PEEK", "PEEK", "High temperature engineering polymer"),
            Triple("PLA-CF", "PLA-CF", "Carbon-fibre filled PLA; needs hardened nozzle"),
            Triple("PETG-CF", "PETG-CF", "Carbon-fibre filled PETG; needs hardened nozzle"),
            Triple(TYPE_OTHER, TYPE_OTHER, "Anything not listed"),
        )

        // Warnings (AC13, never block Save)
        /** [low] / [high] are null when the filament has no such limit (0 in the profile); both null never warns. */
        fun warnNozzleRange(temp: String, low: String?, high: String?): String = when {
            low != null && high != null -> "Nozzle temperature $temp °C is outside the recommended $low to $high °C for this filament."
            high != null -> "Nozzle temperature $temp °C is above the recommended maximum of $high °C for this filament."
            else -> "Nozzle temperature $temp °C is below the recommended minimum of $low °C for this filament."
        }

        fun warnBedSoftening(bed: String, plate: String, softening: String) =
            "Bed temperature $bed °C for $plate is above the softening temperature $softening °C; the bottom layers may deform."

        fun warnFanOrder(max: String, min: String) = "Max fan speed ($max%) is lower than min fan speed ($min%)."

        // Section summaries (Pages menu)
        fun summaryFilament(type: String, nozzle: String, bed: String) =
            dotted(type, nozzle.takeIf { it.isNotBlank() }?.let { "$it °C" }, bed.takeIf { it.isNotBlank() }?.let { "$it °C" })
        fun summaryCooling(min: String, max: String) = dotted("Fan $min % to $max %")
        fun summaryGcode(start: Int, end: Int) = dotted("Start ${editLines(start).lowercase()}", "End ${editLines(end).lowercase()}")

        // G-code placeholder chips
        const val CHIP_NOZZLE_TEMP_FIRST = "Nozzle temp, first layer"
        const val CHIP_NOZZLE_TEMP = "Nozzle temp"
        const val CHIP_BED_TEMP_FIRST = "Bed temp"
        const val CHIP_PRESSURE_ADVANCE = "Pressure advance"
        const val CHIP_FILAMENT_TYPE = "Filament type"
        const val CHIP_EXTRUDER = "Extruder"
        const val CHIP_ROLE = "Extrusion role"
        const val CHIP_LAST_ROLE = "Previous role"
        const val CHIP_LAYER_NUM = "Layer number"
        const val CHIP_LAYER_Z = "Layer Z"
        const val CHIP_MAX_LAYER_Z = "Highest Z"
        const val INFO_PRESSURE_ADVANCE = "Pressure advance"
        const val INFO_ROLES = "Extrusion roles"
        const val INFO_ROLE = "Extrusion role being switched to"
        const val INFO_LAST_ROLE = "Extrusion role before the switch"
        const val INFO_FILAMENT_EXTRUDER = "Extruder of this filament"
    }

    /** Print profile editor: name row, dependency hints, warnings, section summaries. */
    object PrintEditor {
        const val MULTI_COLOR = "Multi-color"
        const val MULTI_COLOR_TOWER = "Prime tower"
        const val TOWER_WALL_TYPE = MultiColor.TOWER_WALL_TYPE
        const val TOWER_CONE_UNSUPPORTED = MultiColor.TOWER_CONE_UNSUPPORTED
        const val SUMMARY_TOWER_OFF = "Prime tower off"
        fun summaryTowerOn(width: String) = "Prime tower on, $width mm wide"
        const val MULTI_COLOR_FLUSH = "Flush options"
        const val CAPTION_CUSTOM = "Custom print profile"
        const val CAPTION_LIBRARY = "Library print profile"
        fun captionLibrary(name: String?) = if (name.isNullOrBlank()) CAPTION_LIBRARY else dotted("From library", name)

        const val NAME = "Name"
        const val LIBRARY_HINT = "Set by the library profile"

        // Dependency hints (AC14): shown under the label of a greyed row
        const val COMING_SOON = "Coming soon"
        const val HINT_SKIRT_HEIGHT = "Not available with the full height draft shield"
        const val HINT_BRIM_WIDTH = "Choose a brim type with an editable width"
        const val HINT_BRIM_EARS = "Set brim width above zero to change this"
        const val HINT_WALLS = "Set wall loops above zero to change this"
        const val HINT_INFILL_OR_SHELL = "Needs sparse infill or top / bottom shell layers"
        const val HINT_TOP_SHELL = "Needs top shell layers and top surface density"
        const val HINT_TOP_LAYERS = "Set top shell layers above zero to change this"
        const val HINT_BOTTOM_SHELL = "Set bottom shell layers above zero to change this"
        const val HINT_SHELL_THICKNESS = "Needs shell layers and no spiral vase mode"
        const val HINT_TOP_EXPANSION = "Set top surface expansion above zero to change this"
        const val HINT_MULTILINE = "This infill pattern has no multiline option"
        const val HINT_ANCHOR_MAX = "The Line pattern has no infill anchors"
        const val HINT_ANCHOR = "Needs another pattern and an anchor length above zero"
        const val HINT_ROTATE_TEMPLATE = "Not available with this infill pattern"
        const val HINT_DIRECTION_TEMPLATE = "Clear the rotation template to change this"
        const val HINT_ACCELERATION = "Set default acceleration above zero to change this"
        const val HINT_JERK = "Set default jerk above zero to change this"
        const val HINT_JERK_DEFAULT = "Not used with junction deviation"
        const val HINT_JUNCTION_DEVIATION = "Needs Marlin 2 with a junction deviation limit"
        const val HINT_ARC_FITTING = "Not available with extrusion rate smoothing"
        const val HINT_THIN_WALL = "Not available with the Arachne wall generator"
        const val HINT_WIPE_SPEED = "Turn off role based wipe speed to change this"
        const val HINT_PRINT_ORDER = "Fixed when printing by object"
        const val HINT_ANGLE_RECTILINEAR = "Needs the Rectilinear ironing pattern"
        const val HINT_SEAM_SLOPE = "Not available in spiral vase mode"
        const val HINT_SCARF_LENGTH = "Turn off scarfing the entire loop to change this"
        const val HINT_THRESHOLD_ANGLE = "Needs an automatic support type"
        const val HINT_THRESHOLD_OVERLAP = "Needs an automatic support type and threshold angle 0"
        const val HINT_SUPPORT_INTERFACE = "Set support interface layers above zero to change this"
        const val HINT_SUPPORT_IRONING_ON = "Needs a raft or support with top interface layers"
        const val HINT_INTERFACE_SPACING = "Needs interface layers and no support ironing"
        const val HINT_SUPPORT_ON = "Turn on support to change this"
        const val HINT_INNER_WALL_WIDTH = "Turn on walls, a skirt or a brim to change this"
        const val HINT_RAFT_EXPANSION = "Slim, Strong and Hybrid tree supports use first layer expansion"
        const val HINT_RAFT_FIRST_EXPANSION = "Add a raft or choose another tree support style"
        const val HINT_TREE_BRIM = "Turn off automatic brim width to change this"

        // Warnings (never block Done)
        fun warnLayerHeight(height: String, nozzle: String) =
            "Layer height $height mm is above 75% of the $nozzle mm nozzle; layers may not bond well."

        fun warnTopShell(layers: String) = "Only $layers top shell layers; top surfaces may look rough or show gaps."

        fun warnTravelSpeed(travel: String, wall: String) =
            "Travel speed ($travel mm/s) is lower than the outer wall speed ($wall mm/s); travel moves would be slower than printing."

        // Section summaries (Pages menu)
        fun summaryQuality(layer: String, line: String) = dotted("$layer mm layers", line.takeIf { it.isNotBlank() }?.let { "$it mm lines" })

        fun summaryStrength(walls: Int, infill: String, pattern: String) =
            dotted(if (walls == 1) "1 wall" else "$walls walls", if (infill == "0") "No infill" else "$infill % ${pattern.lowercase()}".trim())

        fun summarySpeed(wall: String, travel: String) = dotted("$wall mm/s walls", "$travel mm/s travel")
        const val SUMMARY_SUPPORT_OFF = "Off"
        fun summaryRaft(layers: Int) = "Raft, ${if (layers == 1) "1 layer" else "$layers layers"}"

        fun summaryOthers(skirtLoops: Int, brim: String) =
            dotted(if (skirtLoops <= 0) "No skirt" else if (skirtLoops == 1) "Skirt 1 loop" else "Skirt $skirtLoops loops", brim)
        const val SUMMARY_NO_BRIM = "no brim"
        const val SUMMARY_AUTO_BRIM = "auto brim"
        fun summaryBrim(width: String) = if (width.isBlank()) "brim" else "brim $width mm"
    }

    /** Project changes: editors close with Done, Save is in the list. */
    object Changes {
        const val MODIFIED = "Modified"
        /** Tag of the row of a profile that was deleted (or removed from the library) and only lives in this project. */
        const val PROJECT_ONLY = "Project only"
        const val DONE = "Done"
        const val MENU_SAVE = "Save"
        const val MENU_SAVE_AS_NEW = "Save as new…"
        const val MENU_DISCARD = "Discard changes"
        const val DISCARD = "Discard"
        const val TRANSFER = "Transfer"
        const val SAVE_FIRST = "Save first"
        const val CANCEL = "Cancel"
        const val SAVE = "Save"

        private fun changeCount(count: Int) = if (count == 1) "1 change" else "$count changes"

        fun discardTitle(count: Int, name: String) = "Discard ${changeCount(count)} to $name?"
        const val DISCARD_MESSAGE = "The profile itself stays as it is."
        fun saved(name: String) = "Saved “$name”"
        fun savedAsNew(name: String) = "Saved as “$name”"

        fun switchTitle(name: String) = "Unsaved changes to $name"
        const val SWITCH_MESSAGE = "Transfer your changes to the new profile, discard them or save them into the profile first?"

        const val OTHER = "Other"
        const val NOT_SET = "Not set"
        fun sameIn(name: String) = "Same in $name"
        fun change(from: String, to: String) = "$from → $to"

        fun autoTitle(first: String, second: String?) = if (second == null) "Your changes to $first" else "Your changes to $first and $second"
        const val AUTO_MESSAGE = "The profile was switched to fit the printer. Transfer your changes to the new profile or discard them?"

        /** Reset to library of the project's profile: the project's changes go too (AC11). */
        fun resetProjectNote(count: Int) = "Your ${changeCount(count)} in this project ${if (count == 1) "is" else "are"} discarded too."
    }

    /** Printer list, menus and add flow. */
    object Printers {
        const val SHEET_TITLE = "Printer"
        const val SECTION_USER = "User presets"
        const val SECTION_SYSTEM = "System presets"
        const val ADD_A11Y = "Add printer"
        const val EDIT_A11Y = "Edit printer"
        const val MENU_A11Y = "Printer menu"
        const val SELECTED_A11Y = "Selected"
        const val MODIFIED = "Modified"
        const val EMPTY_TITLE = "Add your printer"
        const val EMPTY_MESSAGE = "Pick it from the library or set up a generic one."
        const val EMPTY_BUTTON = "Add printer"

        const val MENU_DUPLICATE = "Duplicate"
        const val MENU_ADD_OTHER_NOZZLE = "Add with other nozzle…"
        const val MENU_RESET = "Reset to defaults"
        const val MENU_DELETE = "Delete"
        const val MENU_DELETE_ONLY = "Delete (your only printer)"

        fun deleteTitle(name: String) = "Delete “$name”?"
        const val DELETE_MESSAGE = "Projects using it keep working."
        const val DELETE_CONFIRM = "Delete"
        fun resetTitle(name: String) = "Reset $name to default?"
        fun resetMessage(count: Int) = "${Strings.editSettingCount(count)} will return to the default values."
        const val RESET_CONFIRM = "Reset"
        const val KEEP = "Keep"

        fun subtitle(nozzle: String, width: Int, depth: Int, height: Int) = dotted(nozzle.takeIf { it.isNotBlank() }?.let { "$it nozzle" }, "$width × $depth × $height mm")
        fun added(name: String) = "$name added"
        const val SAVED = "Printer saved"
        const val RESET_DONE = "Reset to defaults"
        fun duplicated(name: String) = "Duplicated as “$name”"
        fun deleted(name: String) = "Deleted “$name”"
        const val FAILED = "That didn't work. Please try again."

        // Add flow
        const val ADD_TITLE_CHOOSE = "Choose printer"
        const val ADD_TITLE_NOZZLE = "Nozzle"
        const val ADD_TITLE_PLATE = "Build plate"
        fun step(n: Int, of: Int) = "Step $n of $of"
        const val SEARCH_PLACEHOLDER = "Search printers"
        const val SEARCH_A11Y = "Search printers"
        const val CHIP_ALL = "All"
        const val GENERIC_TITLE = "Custom"
        const val GENERIC_SUBTITLE = "Any size; you set the details"
        const val NO_RESULTS = "No printer matches your search."
        const val CLEAR_SEARCH = "Clear search"
        const val LIBRARY_FAILED = "The printer library couldn't be loaded. You can still add a custom printer."
        const val NEXT = "Next"
        const val ADD_BUTTON = "Add printer"
        const val BACK = "Back"
        const val CANCEL = "Cancel"
        const val ALREADY_ADDED = "Already added"
        const val NOZZLE_STANDARD = "Standard"
        const val NOZZLE_HARDENED = "Hardened steel"
        const val NOZZLE_BRASS = "Brass"
        const val NOZZLE_STAINLESS = "Stainless steel"
        const val PLATE_DEFAULT = "Default"
        fun nozzleLabel(nozzle: String) = "$nozzle mm"
        const val CARD_BED_SURFACE = "Bed surface"
        /** Plate card value: the plate name without " Plate" ("Textured PEI Plate" -> "Textured PEI"). */
        fun plateValue(plate: String) = plate.removeSuffix(" Plate")
        /** Nozzle menu option "0.4 mm · Brass". */
        fun nozzleOption(nozzle: String, type: String) = dotted(nozzleLabel(nozzle), type)
        fun nozzleSizes(sizes: List<String>) = sizes.joinToString(separator = ", ") + " mm nozzle"
    }

    /** Multi-color. */
    object MultiColor {
        const val TITLE_ONE = "Filament"
        const val TITLE_MANY = "Filaments"
        const val ADD_COLOR = "Add color"
        const val ADD_A11Y = "Add a color slot"
        const val PICK_FILAMENT = "Pick a filament"
        const val COLOR_A11Y = "Change slot color"
        const val MOVE_LEFT_A11Y = "Move slot left"
        const val MOVE_RIGHT_A11Y = "Move slot right"
        const val REMOVE_SLOT = "Remove slot"
        const val CANCEL = "Cancel"
        val COLOR_NAMES = listOf("Orange", "Red", "Yellow", "Green", "Blue", "Purple", "White", "Black")
        fun slotTitle(n: Int) = "Slot $n"
        fun moreBadges(n: Int) = "+$n"
        fun pillA11y(n: Int, name: String?) = "Slot $n, " + (name ?: "empty")
        fun badgeA11y(n: Int) = "Slot $n"
        const val USE_FILAMENT_COLOR = "Use filament color"
        fun partOf(part: String, obj: String) = "$part of $obj"

        // 3MF parts import + Match filaments (AC37 to AC41)
        const val MATCH_TITLE = "Match filaments"
        const val MATCH_SECTION = "FILAMENTS IN THE FILE"
        const val MATCH_MATCHED = "Matched"
        const val MATCH_SAME_MATERIAL = "Same material"
        const val MATCH_IMPORT = "Import"
        const val MATCH_PICK_YOURS = "Your filaments"
        const val MATCH_PICK_LIBRARY = "Library"
        const val MATCH_PICK_SAME = "Merge into another slot"
        const val MATCH_SEARCH_PLACEHOLDER = "Search filaments"
        const val MATCH_NO_RESULTS = "No filaments found"
        fun matchSameAsSlot(n: Int) = "Same as slot $n"
        const val MATCH_NOTE_PAINT_PRO = "Painted colors are kept. Each one prints with the slot you match it to below; repaint any part later in Paint."
        const val MATCH_NOTE_PAINT_FREE = "The painted colors are kept but ignored when slicing; they print once you have Pro."
        const val MATCH_SOURCE_FALLBACK = "From a 3MF file"
        fun partFallbackName(n: Int) = "Part $n"
        fun matchSub(source: String?, filaments: Int, parts: Int) =
            (source?.let { "From $it" } ?: MATCH_SOURCE_FALLBACK) + " \u00b7 " + (if (filaments == 1) "1 filament" else "$filaments filaments") + " \u00b7 " + partsCount(parts)
        fun matchFilamentTitle(n: Int) = "Filament $n"
        fun matchUsedBy(users: List<String>): String = when {
            users.isEmpty() -> ""
            users.size <= 3 -> "used by " + users.joinToString(", ")
            else -> "used by " + users.take(2).joinToString(", ") + " and ${users.size - 2} more"
        }
        fun matchRowA11y(filament: String, slot: Int) = "$filament goes to slot $slot"
        fun matchOverflow(count: Int, max: Int, first: Int): String {
            val which = if (first == count) "Filament $count prints" else "Filaments $first to $count print"
            return "This file uses $count filaments and a plate holds up to $max. $which with slot $max; change any match below."
        }
        fun menuTitle(n: Int, name: String) = if (name.isEmpty()) "Slot $n" else "Slot $n · $name"
        // Objects bar, sheet and slot picker (AC10 to AC14)
        const val OBJECTS = "Objects"
        const val SELECT = "Select"
        const val DONE = "Done"
        const val MANAGE_FILAMENTS = "Manage filaments"
        const val NOTE_PLAIN = "Tap a name to select it on the plate. Tap a swatch to choose its filament."
        const val NOTE_SELECT = "Tick objects or parts, then pick one slot for all of them."
        const val EXPAND_A11Y = "Expand parts"
        const val COLLAPSE_A11Y = "Collapse parts"
        fun partsCount(parts: Int) = if (parts == 1) "1 part" else "$parts parts"
        fun objectsSubtitle(objects: Int, parts: Int) = (if (objects == 1) "1 object" else "$objects objects") + " · " + partsCount(parts)
        fun barA11y(parts: Int) = "$OBJECTS, ${partsCount(parts)}"
        fun slotSub(n: Int, filament: String) = if (filament.isEmpty()) "Slot $n" else "Slot $n · $filament"
        const val SET_FILAMENT = "Set filament"
        /** Footer icon buttons of select mode (AC13a, AC13b). */
        fun editSettingsA11y(count: Int) = if (count == 0) "Edit settings" else "Edit settings of " + (if (count == 1) "1 object" else "$count objects")
        fun deleteA11y(count: Int) = if (count == 0) "Delete" else "Delete " + (if (count == 1) "1 object" else "$count objects")
        const val WHOLE_OBJECTS_HINT = "Delete and settings work on whole objects"
        fun swatchA11y(n: Int, name: String) = "Slot $n for $name"
        fun swatchAllA11y(name: String) = "Set one slot for all parts of $name"
        fun checkA11y(name: String) = "Select $name"
        fun pickerAll(name: String) = "$name · all parts"
        fun pickerMany(count: Int) = "$count selected"
        fun toastMany(n: Int, count: Int) = "Slot $n set for $count items"
        fun toastSlot(n: Int, name: String) = slotSub(n = n, filament = name)
        fun toastRemoved(n: Int, replacement: Int) = "Slot $n removed; its parts now print with slot $replacement"
        fun toastRemovedUnused(n: Int) = "Slot $n removed"
        fun removePickerTitle(n: Int) = "Replace slot $n with"

        // Can't slice sheet (AC19 to AC23)
        const val CANT_SLICE_TITLE = "Can\u2019t slice this plate"
        const val READY_TITLE = "Ready to slice"
        const val CANT_SLICE_ALL_FIXED = "All fixed. You can slice now."
        const val CANT_SLICE_DONE = "Done"
        const val CANT_SLICE_SLICE = "Slice"
        const val OPEN_APP_SETTINGS = "Open App settings"
        const val MIXED_HINT = "To slice anyway, turn on Allow mixed temperatures."
        const val USE_PLATE_LAYER = "Use plate layer height"
        const val USE_PLATE_RAFT = "Use plate raft layers"
        fun cantSliceLead(count: Int) = if (count == 1) "Fix this before slicing:" else "Fix these $count things before slicing:"
        fun mixedTemps(first: String, firstRange: String?, second: String, secondRange: String?): String =
            if (firstRange != null && secondRange != null) {
                "Filament temperatures do not overlap. $first prints at $firstRange and $second at $secondRange."
            } else {
                "Filament temperatures do not overlap, so $first and $second cannot print together."
            }
        fun tempRange(low: Int, high: Int) = "$low to $high \u00b0C"
        fun layerHeightProblem(orca: String, uses: String, plate: String) = "$orca $uses; the plate uses $plate."
        fun layerMm(value: Double): String {
            val hundredths = kotlin.math.round(value * 100).toLong()
            return "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')} mm"
        }
        fun objectUses(name: String, value: String) = "$name uses $value"
        fun nowUsesPlate(name: String, what: String) = "$name now uses the plate $what"
        const val LAYER_HEIGHT_WORDS = "layer height"
        const val RAFT_WORDS = "raft layers"

        // Free user gate (AC44)
        const val GATE_TITLE = "Slice in one color?"
        const val GATE_TRIAL = "Try Pro free for 3 days"
        const val GATE_UNLOCK = "Unlock Pro"
        const val GATE_ONE_COLOR = "Slice in one color"
        const val GATE_STAYS = "stays slot 1"
        const val GATE_PRINTS_AS = "prints as slot 1"
        fun gateText(filament: String) =
            "Multi-color is part of Pro. Without it this plate slices in one color with slot 1, $filament. Your colors stay in the project for later."
        fun slicedOneColor(filament: String) = "Sliced in one color with $filament"

        // Result (AC25, AC26, AC23a)
        const val RESULT_FILAMENTS = "Filaments"
        const val RESULT_WASTE = "Waste"
        const val RESULT_DONE = "Done"
        const val RESULT_DETAILS_A11Y = "Show filaments of this result"
        fun changes(n: Int) = if (n == 1) "1 change" else "$n changes"
        fun filamentsCount(n: Int) = if (n == 1) "1 filament" else "$n filaments"
        fun metres(millimetres: Double): String {
            val tenths = kotlin.math.round(millimetres / 100.0).toLong()
            return if (millimetres >= 100_000) "${(millimetres / 1000).toLong()} m" else "${tenths / 10}.${tenths % 10} m"
        }
        fun waste(flush: String, tower: String) = "Flush $flush \u00b7 prime tower $tower"
        fun noChangeScript(printer: String) = "$printer has no filament change script, so the printer will not stop to swap filaments."
        const val SET_UP_M600 = "Set up manual filament change (M600)"
        const val M600_DONE = "Manual filament change set up. Slice again."
        fun noTool(printer: String, tools: Int, slot: Int, users: String) = "$printer has $tools tools; slot $slot (used by $users) has no tool."
        fun moveToSlot(n: Int) = "Move to slot $n"
        fun movedToSlot(n: Int) = "Moved to slot $n. Slice again."

        // Preview: colour mode and layer items (AC29 to AC36)
        const val COLOR_BY_FILAMENT = "Color by filament"
        const val COLOR_BY_FEATURE = "Color by feature"
        const val COLOR_MODE_A11Y = "Color preview by"
        fun zMm(z: Double): String = layerMm(z)
        fun addAtLayer(layer: Int) = "Add at layer $layer"
        fun atLayer(layer: Int, z: Double) = "At layer $layer \u00b7 ${layerMm(z)}"
        const val ITEM_PAUSE = "Pause"
        const val ITEM_FILAMENT_CHANGE = "Filament change"
        const val ITEM_CUSTOM = "Custom G-code"
        const val FC_DISABLED_MULTI = "Objects on this plate already use different filaments"
        const val FC_DISABLED_ONE_SLOT = "Add a second color first"
        fun itemLayerTitle(layer: Int) = "Layer $layer"
        fun markerA11y(type: String, layer: Int) = "$type at layer $layer"
        fun pauseAdded(layer: Int) = "Pause added at layer $layer"
        fun itemRemoved(type: String) = "$type removed"
        const val ITEMS_UPDATED = "Layer items updated"
        fun itemPosition(index: Int, count: Int, total: Int) = "$index of $count \u00b7 " + if (total == 1) "1 item in this file" else "$total items in this file"
        const val ITEM_LIST_A11Y = "Items in this file"
        const val ITEM_GROUP_PAUSES = "PAUSES"
        const val ITEM_GROUP_FILAMENT_CHANGES = "FILAMENT CHANGES"
        const val ITEM_GROUP_CUSTOM = "CUSTOM G-CODE"
        const val ITEM_LAYER_TITLE = "Layer"
        const val ITEM_LAYER_DOWN_A11Y = "Move down one layer"
        const val ITEM_LAYER_UP_A11Y = "Move up one layer"
        const val ITEM_DELETE_A11Y = "Delete this item"
        const val ITEM_DONE = "Done"
        const val ITEM_ACTION_A11Y = "Action"
        const val ITEM_GCODE_TITLE = "G-CODE"
        const val ITEM_SLOT_TITLE = "PRINT FROM THIS LAYER WITH"
        fun customNote(layer: Int) = "Runs once when layer $layer starts."
        fun pauseNote(layer: Int) = "The printer pauses before layer $layer and waits until you resume it."
        fun filamentChangeNote(layer: Int) = "The printer switches filament when layer $layer starts."
        const val FC_ERROR_MULTI = "Filament change is off because objects on this plate already use different filaments."
        const val NO_PAUSE_SCRIPT = "This printer has no pause script, so it will not stop at the pause."
        const val SET_UP_M601 = "Set up pause (M601)"
        const val M601_DONE = "Pause set up. Slice again."

        // Prime tower panel (AC17, AC18)
        const val TOWER_TITLE = "Prime tower"
        const val TOWER_SWITCH_HINT = "Wipes the nozzle after each filament change"
        const val TOWER_WIDTH = "Width"
        const val TOWER_WALL_TYPE = "Wall type"
        const val TOWER_WALL_RIB = "Rib"
        const val TOWER_WALL_RECTANGLE = "Rectangle"
        const val TOWER_WALL_CONE = "Cone"
        const val TOWER_WALL_TYPE_A11Y = "Prime tower wall type"
        const val TOWER_CONE_UNSUPPORTED = "Cone walls need a non-Bambu printer with a Type 2 wipe tower. Rectangle is used instead."
        const val TOWER_BRIM = "Brim"
        const val TOWER_NARROWER_A11Y = "Narrower"
        const val TOWER_WIDER_A11Y = "Wider"
        const val TOWER_SMALLER_BRIM_A11Y = "Smaller brim"
        const val TOWER_BIGGER_BRIM_A11Y = "Bigger brim"
        const val TOWER_ALL_SETTINGS = "All prime tower settings"
        const val TOWER_PLACE_AUTO = "Place automatically"
        const val TOWER_DONE = "Done"
        const val TOWER_OFF = "Off"
        const val TOWER_A11Y = "Prime tower"
        fun towerSize(value: Int) = "$value mm"
        const val TOWER_BRIM_AUTO = "Auto"
        /** Orca's brim width -1 means automatic. */
        fun towerBrim(value: Int) = if (value < 0) TOWER_BRIM_AUTO else towerSize(value)
        fun towerSub(position: String, width: Int, depth: Int) = "$position · $width × $depth mm"
        fun towerTouches(name: String, others: Int) =
            "The prime tower touches " + (if (others <= 0) name else "$name and ${if (others == 1) "1 more object" else "$others more objects"}") +
                ". Drag it to a free spot or tap Place automatically."
        const val TOWER_OFF_BED = "The prime tower is off the bed. Drag it onto the bed or tap Place automatically."
        fun towerTouchesShort(name: String) = "Touches $name"
        const val TOWER_OBJECT_FALLBACK = "an object"
        const val TOWER_OFF_BED_SHORT = "Off the bed"
        const val TOWER_BACK = "Back"
        const val TOWER_FRONT = "Front"
        const val TOWER_LEFT = "left"
        const val TOWER_RIGHT = "right"
        const val TOWER_CENTER = "Center"

        // Multi color settings tab (AC46 to AC52)
        const val SETTINGS_TAB = "Multi color settings"
        const val SETTINGS_TAB_A11Y = "Multi color settings"
        const val SETTINGS_TOWER = "Prime tower"
        const val SETTINGS_FLUSH = "Flushing"
        const val FLUSH_AUTO = "Auto from colors"
        const val FLUSH_AUTO_ON_HINT = "How much filament is flushed follows the colors of the slots."
        const val FLUSH_AUTO_OFF_HINT = "Your values are used. Turn this on to use the colors again."
        const val FLUSH_MULTIPLIER = "Multiplier"
        const val FLUSH_LOWER_A11Y = "Lower multiplier"
        const val FLUSH_HIGHER_A11Y = "Higher multiplier"
        const val FLUSH_MATRIX_TITLE = "Flushing volumes"
        const val FLUSH_EDITED = "Edited"
        const val FLUSH_DONE = "Done"
        const val FLUSH_RESET = "Reset to auto"
        fun flushTableValue(n: Int) = "$n \u00D7 $n"
        const val FLUSH_CORNER = "From \\ To"
        const val FLUSH_UNIT_NOTE = "mm\u00B3 flushed when the printer changes from the row's slot to the column's slot. Tap a value to edit it."
        const val FLUSH_LOADING = "Calculating"
        const val FLUSH_SAVE = "Save"
        const val FLUSH_CANCEL = "Cancel"
        fun flushNozzle(index: Int, count: Int) = if (count == 2) (if (index == 0) "Left nozzle" else "Right nozzle") else "Nozzle ${index + 1}"
        fun flushMultiplier(value: Double) = (kotlin.math.round(value * 10) / 10.0).toString()
        fun flushHeaderA11y(n: Int, name: String) = "Slot $n" + if (name.isBlank()) "" else ", $name"
        fun flushCellA11y(from: Int, to: Int, text: String) = "From slot $from to slot $to, $text cubic millimeters"
        fun flushEditTitle(from: Int, to: Int) = "Slot $from to slot $to"
        fun flushRange(max: Int) = "0 to $max mm\u00B3"
    }

    /** Filament list, row menu, toasts and the project's switch / stale texts. */
    object Filaments {
        const val SHEET_TITLE = "Filaments" // = tab label
        const val ADD_A11Y = "Add filament"
        const val EDIT_A11Y = "Edit filament"
        const val MENU_A11Y = "Filament menu"
        fun editA11y(name: String) = "$EDIT_A11Y $name"
        fun menuA11y(name: String) = "$MENU_A11Y $name"
        const val SELECTED_A11Y = "Selected"
        const val SEARCH_PLACEHOLDER = "Search filaments"
        const val SEARCH_A11Y = "Search filaments"
        const val SEARCH_HIDE_KEYBOARD = "Hide keyboard"
        const val UNKNOWN_VENDOR = "(Unknown)"
        const val CHIP_ALL = "All"

        const val EMPTY_TITLE = "No filaments yet"
        const val EMPTY_MESSAGE = "Pick it from the library or set up a generic one."
        const val EMPTY_BUTTON = "Add filament"

        // Add flow
        const val ADD_TITLE = "Add filament"
        const val CANCEL = "Cancel"
        const val CUSTOM_TITLE = "Custom"
        const val CUSTOM_SUBTITLE = "Start from default values of a material"
        const val NO_RESULTS = "No filaments match your search."
        const val CLEAR_SEARCH = "Clear search"
        const val LIBRARY_FAILED = "The filament library couldn't be loaded. You can still add a custom filament."
        fun customName(type: String) = "Custom $type"
        fun added(name: String) = "Added “$name”"
        fun customSubtitle(type: String, nozzle: String) = dotted(type, nozzle.takeIf { it.isNotBlank() }?.let { "$it °C" })
        fun libraryRowSubtitle(type: String, nozzle: String) = dotted(type, nozzle.takeIf { it.isNotBlank() }?.let { "$it °C" })
        const val LOADING = "Loading temperatures…"
        const val UNRESOLVED = "–"

        const val SECTION_USER = "User presets"
        const val SECTION_SYSTEM = "System presets"
        const val TAG_CUSTOM = "custom"
        const val TAG_EDITED = "edited"

        const val MENU_DUPLICATE = "Duplicate"
        const val MENU_RESET = "Reset to defaults"
        const val MENU_DELETE = "Delete"
        const val DELETE_LIBRARY_HINT = "Pick another filament first; this one is not in your list"

        fun resetTitle(name: String) = "Reset $name to defaults?"
        fun resetMessage(count: Int) = "${Strings.editSettingCount(count)} will return to the default values."
        const val RESET_CONFIRM = "Reset"
        const val KEEP = "Keep mine"

        const val DUPLICATED = "Duplicated as custom filament"
        const val RESET_DONE = "Reset to defaults"
        const val SAVED = "Filament saved"
        fun deleted(name: String) = "Deleted “$name”"
        const val UNDO = "Undo"
        const val FAILED = "That didn't work. Please try again."

        /** Editor header action of a just created custom filament. */
        const val CREATE = "Create"

        fun subtitle(type: String, nozzle: String, bed: String?) = dotted(type, nozzle.takeIf { it.isNotBlank() }?.let { "$it °C" }, "${bed ?: UNRESOLVED} °C".takeIf { bed != null } ?: UNRESOLVED)

        /** AC8: shown on the Slice tab. */
        fun switched(new: String, old: String, printer: String) = "Switched to $new; $old is not compatible with $printer."

        /** The project's filament no longer exists. */
        const val MISSING = "The filament of this project was removed. Generic PLA is used instead."

        /** AC9: the filament changed after the result was sliced. */
        const val STALE_BANNER = "Filament changed. This result is out of date."
    }

    /** Print profile list, menus and add flow. */
    object Prints {
        /** Nozzle control of the sheet (nozzle-and-plate AC1, AC5, AC7). */
        const val NOZZLE_FAILED = "Couldn't change the nozzle"

        const val SHEET_TITLE = "Process" // = tab label ("Process" like Orca)
        const val ADD_A11Y = "Add print profile"
        const val EDIT_A11Y = "Edit print profile"
        const val MENU_A11Y = "Print profile menu"
        fun editA11y(name: String) = "$EDIT_A11Y $name"
        fun menuA11y(name: String) = "$MENU_A11Y $name"
        const val SEARCH_PLACEHOLDER = "Search print profiles"
        const val CHIP_ALL = "All"
        const val OTHER = "Other"

        const val EMPTY_TITLE = "No print profiles yet"
        /** Empty state while no printer is set: print settings come from the printer. */
        const val EMPTY_NO_PRINTER_TITLE = "Add a printer first"
        const val EMPTY_NO_PRINTER_MESSAGE = "Process presets depend on your printer."
        const val EMPTY_BUTTON = "Add print profile"

        // Add flow (AC4)
        const val ADD_TITLE = "Add print profile"
        const val CANCEL = "Cancel"
        const val CUSTOM_TITLE = "Custom"
        const val CUSTOM_SUBTITLE = "Start from the 0.20 mm standard profile"
        const val CUSTOM_ENTRY = "Custom profile"
        const val CUSTOM_ENTRY_SUBTITLE = "Your own settings"
        const val CUSTOM_NAME = "My profile"
        const val NO_RESULTS = "No print profiles match your search."
        const val CLEAR_SEARCH = "Clear search"
        const val LIBRARY_FAILED = "The print profile library couldn't be loaded. You can still add a custom profile."
        fun added(name: String) = "Added “$name”"

        /** Layer height group title and chip, "0.20 mm". */
        fun layerHeight(mm: Double): String = "${formatMm(mm)} mm"

        /** "0.20 mm · 15 % · 2 walls"; empty parts are left out. */
        fun subtitle(layerHeight: Double?, infill: String, walls: Int?) = dotted(
            layerHeight?.let { layerHeight(it) },
            infill.takeIf { it.isNotBlank() }?.let { "$it% infill" },
            walls?.let { if (it == 1) "1 wall" else "$it walls" },
        )

        private fun formatMm(value: Double): String {
            val thousandths = kotlin.math.round(value * 1000).toLong()
            val text = (thousandths / 1000).toString() + "." + (thousandths % 1000).toString().padStart(3, '0')
            return if (text.endsWith("0")) text.dropLast(1) else text
        }

        const val SECTION_USER = "User presets"
        const val SECTION_SYSTEM = "System presets"
        const val TAG_CUSTOM = "custom"
        const val TAG_EDITED = "edited"

        const val MENU_DUPLICATE = "Duplicate"
        const val MENU_RESET = "Reset to defaults"
        const val MENU_DELETE = "Delete"
        const val DELETE_LIBRARY_HINT = "Pick another print profile first; this one is not in your list"

        fun resetTitle(name: String) = "Reset $name to defaults?"
        fun resetMessage(count: Int) = "${Strings.editSettingCount(count)} will return to the default values."
        const val RESET_CONFIRM = "Reset"
        const val KEEP = "Keep mine"

        const val DUPLICATED = "Duplicated as custom print profile"
        const val RESET_DONE = "Reset to defaults"
        const val SAVED = "Print profile saved"
        fun deleted(name: String) = "Deleted “$name”"
        const val UNDO = "Undo"
        const val FAILED = "That didn't work. Please try again."

        /** Editor header action of a just created custom profile. */
        const val CREATE = "Create"

        /** AC7: shown on the Slice tab. */
        fun switched(new: String, old: String, printer: String) = "Switched to $new; $old is not compatible with $printer."
    }


    // Slice tab states of printers (AC21 to AC27)
    const val STALE_BANNER = "Printer settings changed. This result is out of date."
    const val STALE_SLICE_AGAIN = "Slice again"
    const val OVERLAPS_EXCLUDED = "Model overlaps an excluded area"
    /** [plate] = the bed surface as the printer card names it ("Cool", "Textured PEI"). */
    fun unheatedBed(filaments: List<String>, plate: String) =
        "Bed temperature is 0 \u00b0C for ${filaments.joinToString(", ")} on the $plate bed surface; the bed will not heat."
    const val GCODE_ERROR_TITLE = "Printer G-code has an error"
    fun gcodeErrorEdit(field: String) = "Edit $field"
    const val GCODE_ERROR_CLOSE = "Close"
    const val NO_PRINTER_HINT = "Add a printer to slice."

    /** Keyboard shortcuts and the right-click menu (mac spec AC14, AC18 to AC24). */
    object Commands {
        const val COPY = "Copy"
        const val COPY_PRO = "Copy (Pro)"
        const val DUPLICATE_PRO = "Duplicate (Pro)"
        const val SELECT_ALL = "Select all"
        const val DESELECT_ALL = "Deselect all"
        const val DELETE_ALL = "Delete all"
        const val CENTER = "Center"
        const val CUT = "Cut"
        const val PASTE = "Paste"
        const val DUPLICATE = "Duplicate"
        const val DELETE = "Delete"
        const val UNDO = "Undo"
        const val UNDO_STROKE = "Undo last stroke"
        const val SLICE = "Slice"
        const val ADD_MODEL = "Add model"
        const val ARRANGE_ALL = "Arrange all"
        const val LAY_ON_FACE = "Lay on face"
        const val PAINT = "Paint"
        const val SETTINGS = "Settings"
        const val RESET_VIEW = "Reset view"
        const val BACK_TO_EDITING = "Back to editing"
        const val BRUSH_SMALLER = "Smaller brush"
        const val BRUSH_LARGER = "Larger brush"
        const val CANCEL = "Cancel"
        const val DONE = "Done"
        const val COPIED = "Model copied"
    }

    /** Multi-plate. */
    object Plates {
        const val MAX_NAME_LENGTH = 40
        const val ADD = "Add plate"
        const val SLICING = "Slicing\u2026"
        const val FAILED = "Failed"
        const val EMPTY = "Empty"
        const val SAVE = "Save"
        const val CANCEL = "Cancel"
        const val DELETE = "Delete"
        const val DELETED = "Plate deleted"
        const val FIELD_LABEL = "Name"
        const val SWITCH_A11Y = "Switch plate"

        fun defaultName(n: Int) = "Plate $n"

        fun subtitle(index: Int, count: Int) = "Plate $index of $count"

        const val MENU_TITLE = "Plates"
        const val DONE = "Done"
        fun header(count: Int, project: String, allSliced: Boolean) = if (allSliced) "${plates(count)} \u00b7 all sliced" else "${plates(count)} in $project"

        private fun plates(count: Int) = if (count == 1) "1 plate" else "$count plates"

        fun added(name: String) = "$name added"

        fun models(count: Int) = if (count == 1) "1 model" else "$count models"

        fun notSliced(count: Int) = "${models(count)} \u00b7 not sliced"

        fun sliced(time: String, grams: String) = "$time \u00b7 $grams"
        fun total(time: String, grams: String) = "Total $time \u00b7 $grams"
        fun partialTotal(sliced: Int, count: Int, time: String, grams: String) = "$sliced of $count plates sliced \u00b7 $time \u00b7 $grams"

        fun settingsA11y(name: String) = "Settings for $name"

        // Plate settings (multi-plate AC34 / AC35)
        const val SETTINGS_TITLE = "Plate settings"
        const val SETTINGS_NOTE = "Options set here apply to this plate only; the others follow the process settings."
        const val SAME_AS_PROCESS = "Same as process"
        const val RESET_ALL_SETTINGS = "Reset all options"
        const val BED_TYPE = "Bed type"
        const val SKIRT_START = "Skirt start point"
        const val PRINT_SEQUENCE = "Print sequence"
        const val SPIRAL_VASE = "Spiral vase"
        const val FIRST_LAYER_SEQUENCE = "First layer filament sequence"
        const val OTHER_LAYERS_SEQUENCE = "Other layers filament sequence"
        const val FIRST_LAYER_ORDER = "First layer order"
        const val OTHER_LAYERS_ORDER = "Other layers order"
        const val SEQUENCE_AUTO = "Auto"
        const val SEQUENCE_CUSTOMIZE = "Customize"

        fun resetAllSettingsTitle(name: String) = "Reset all options of $name?"

        fun resetAllSettingsMessage(count: Int) = if (count == 1) "1 option returns to the process setting." else "$count options return to the process setting."

        fun settingOverriddenA11y(label: String) = "$label is set for this plate. Tap to reset to the process setting."

        /** One entry of the order pick: "1, 2, 3" (slot numbers as the filament chips show them). */
        fun orderLabel(order: List<Int>) = order.joinToString(", ")

        fun deleteA11y(name: String) = "Delete $name"

        fun deleteTitle(name: String) = "Delete $name?"

        fun deleteMessage(count: Int) = if (count == 1) "Its 1 model is deleted too." else "Its $count models are deleted too."

        fun switcherA11y(name: String, index: Int, count: Int) = "$name, plate $index of $count. Switch plate"

        fun fileName(project: String, plate: String) = "$project - $plate"

        const val WAITING = "Waiting"
        const val MORE_SLICE_A11Y = "More slice options"
        const val SLICE_THIS = "Slice this plate"
        const val SLICE_ALL_SUB = "One after the other; switch plates to see each result"

        fun sliceAll(count: Int) = "Slice all $count plates"

        fun slicingPlate(index: Int, count: Int) = "Slicing plate $index of $count"

        /** "about 2 min left"; under a minute rounds up to 1. */
        fun timeLeft(left: kotlin.time.Duration): String {
            val minutes = ((left.inWholeSeconds + 59) / 60).coerceAtLeast(1)
            return if (minutes >= 60) "about ${minutes / 60} h ${minutes % 60} min left" else "about $minutes min left"
        }

        fun sliceAllSummary(done: Int, total: Int) = when {
            done == total && total == 1 -> "1 plate sliced"
            done == total -> "All $total plates sliced"
            done == 0 -> "No plate could be sliced"
            else -> "$done of $total plates sliced"
        }

        fun allSliced(count: Int) = "all $count plates sliced"

        const val CUT = "Cut"
        const val ARRANGE_ALL_PLATES = "Arrange all plates"

        // Overview of all plates, plate lock (AC27 to AC31)
        const val OVERVIEW_MENU = "Overview of all plates"
        const val OVERVIEW_TITLE = "All plates"
        const val OVERVIEW_DONE = "Done"
        const val OVERVIEW_TIME = "Total time"
        const val OVERVIEW_COST = "Total cost"
        const val OVERVIEW_FILAMENT = "FILAMENT"
        const val OVERVIEW_PLATES = "PLATES"
        const val OVERVIEW_MODEL = "Model"
        const val OVERVIEW_SUPPORT = "Support"
        const val OVERVIEW_TOTAL = "Total"
        const val OVERVIEW_NONE = "\u2013"
        const val NOT_SLICED = "Not sliced"
        const val DELETE_EMPTY = "Delete empty plates"
        const val MENU_FOOTNOTE = "Locked plates are skipped for arranging all plates."

        fun emptyDeleted(count: Int) = if (count == 1) "1 empty plate deleted" else "$count empty plates deleted"
        const val ALL_LOCKED = "All plates are locked"

        fun allPlatesLink(time: String) = "All plates \u00b7 $time"

        fun overviewSubtitle(project: String, sliced: Int, count: Int) = when {
            sliced == count -> "$project \u00b7 ${if (count == 1) "1 plate" else "$count plates"} sliced"
            else -> "$sliced of $count plates sliced"
        }

        fun overviewPlateSub(grams: String, locked: Boolean) = if (locked) "$grams \u00b7 locked" else grams

        fun lockA11y(name: String) = "Lock $name"

        fun unlockA11y(name: String) = "Unlock $name"

        fun lockedToast(name: String) = "$name locked"

        fun unlockedToast(name: String) = "$name unlocked"

        fun cutA11y(count: Int) = if (count == 0) "Cut" else "Cut " + (if (count == 1) "1 object" else "$count objects")

        fun cut(count: Int) = "${models(count)} cut; paste with Add model"

        fun paste(count: Int) = "Paste ${models(count)}"

        fun pasted(count: Int) = "${models(count)} pasted"

        fun arrangedOn(count: Int) = if (count == 1) "Arranged on 1 plate" else "Arranged on $count plates"
    }

    /** Painting supports and seam. */
    object Paint {
        /** AC5: the engine could not repair a mesh. */
        const val NOT_REPAIRABLE = "This model can't be painted because the model is not repairable"

        /** AC25: a paint file no longer matches its mesh and was dropped. */
        fun removedBecauseModelChanged(name: String) = "Paint on $name was removed because the model changed"

        const val TITLE = "Paint"
        const val TOOL = "Paint"
        const val TOOL_DOT_A11Y = "Painted"
        const val CANCEL = "Cancel"
        const val DONE = "Done"
        const val PREPARING = "Preparing model\u2026"
        const val HINT = "One finger to paint \u00b7 two fingers to move"
        const val HINT_PENCIL = "Pencil paints \u00b7 fingers to move"
        const val HINT_PEN = "Pen paints \u00b7 fingers to move"
        const val HINT_MOUSE = "Drag to paint \u00b7 right-drag to turn"
        const val MODE_SUPPORTS = "Supports"
        const val MODE_SEAM = "Seam"
        const val TOOL_BRUSH = "Brush"
        const val TOOL_FILL = "Fill"
        const val HINT_FILL = "Tap to fill · two fingers to move"
        const val HINT_FILL_MOUSE = "Click to fill · right-drag to turn"
        const val HINT_FILL_PENCIL = "Tap with the pencil to fill · fingers to move"
        const val HINT_FILL_PEN = "Tap with the pen to fill · fingers to move"
        const val SIZE_LABEL = "Brush size"
        const val FILL_ANGLE_LABEL = "Stop at edges sharper than"
        const val CLEAR_SUPPORT_A11Y = "Clear support paint"
        const val CLEAR_SEAM_A11Y = "Clear seam paint"
        const val BRUSH_ADD_SUPPORT = "Add support"
        const val BRUSH_BLOCK_SUPPORT = "Block support"
        const val BRUSH_SEAM_HERE = "Seam here"
        const val BRUSH_NO_SEAM = "No seam"
        const val BRUSH_ERASE = "Erase"
        const val UNDO_A11Y = "Undo last stroke"
        const val FINGER_TOGGLE = "Paint with finger"
        const val LEGEND_TITLE = "ON THIS MODEL"
        const val LEGEND_PAINTED = "Painted"
        const val LEGEND_NONE = "None"
        const val MANUAL_SUPPORT_SUBTITLE = "Support only where you painted it"
        const val SUPPORT_OFF_WARNING = "Support is off in the print settings, so painted support does nothing."
        const val ENABLE_SUPPORT = "Enable support"
        const val ENABLE_SUPPORT_TITLE = "Turn on support for"
        const val ENABLE_FOR_OBJECT = "This object"
        const val ENABLE_FOR_PROJECT = "Whole project"
        const val SUPPORT_CLEARED = "Support paint cleared"
        const val SEAM_CLEARED = "Seam paint cleared"
        const val DISCARDED = "Paint changes discarded"
        const val UNDO = "Undo"

        // Color painting
        const val MODE_COLOR = "Color"
        const val CLEAR_COLOR_A11Y = "Clear color paint"
        const val COLOR_CLEARED = "Color paint cleared"
        const val SLOT_ROW_A11Y = "Filament slot to paint with"
        const val ERASE_COLOR_A11Y = "Erase color paint"
        const val SLOT_PART_TAG = "Part"
        const val ERASE_LINE = "Erase: back to each part's color"
        const val ONE_SLOT_LINE = "Add a second filament to paint with it. Everything prints with slot 1 now."
        const val HINT_ADD_COLOR = "Add a color to start painting"
        const val ADD_COLOR = "Add a color"
        const val ADD_SLOT_A11Y = "Add a filament slot"
        const val ADD_SLOT_SUBTITLE = "It becomes your brush"
        const val LEGEND_PART_COLOR = "Part color"
        const val LEGEND_PART_COLOR_PAINTED = "Part color, painted"

        fun slotA11y(n: Int, name: String, part: Boolean) = buildString {
            append("Slot $n")
            if (name.isNotBlank()) append(", $name")
            if (part) append(", part color")
        }

        fun slotLine(n: Int, name: String, part: Boolean) = buildString {
            append("Slot $n")
            if (name.isNotBlank()) append(" \u00b7 $name")
            if (part) append(" (part color)")
        }

        fun freeSlotLine(n: Int) = "Slot $n is the part color. Painting with other slots needs Pro."

        fun addSlotTitle(n: Int) = "Add slot $n"

        fun slotAdded(n: Int, name: String) = if (name.isBlank()) "Slot $n added" else "Slot $n added: $name"

        fun legendSlot(n: Int, name: String) = if (name.isBlank()) "Slot $n" else "Slot $n \u00b7 $name"

        fun paintedWith(colors: Int) = if (colors == 1) "Painted with 1 color" else "Painted with $colors colors"

        fun sizeLabel(mm: Int) = "$mm mm"

        fun fillAngleLabel(deg: Int) = "$deg\u00b0"

        /** AC28: the plate / result warning. */
        fun supportOffForObject(name: String) = "Painted support on $name does nothing: support is off."

        fun supportTurnedOn(name: String) = "Support turned on for $name"
        const val SUPPORT_TURNED_ON_PROJECT = "Support turned on for the project"
    }

    /** Arrange objects. */
    object Arrange {
        const val ARRANGE_ALL = "Arrange all"
        const val ARRANGE_ALL_A11Y = "Arrange all models"
        const val ALREADY_ARRANGED = "Already arranged"
        const val DONE = "Done"
        const val MODELS_MENU_A11Y = "Models on plate"
        const val PLATE_DEFAULTS = "Plate defaults"
        const val OVERLAPS_OBJECTS = "Models overlap"

        const val TOOL_MOVE = "Move"
        const val TOOL_ROTATE = "Rotate"
        const val TOOL_DUPLICATE = "Duplicate"
        const val TOOL_LAY_ON_FACE = "Lay on face"
        const val TOOL_PAINT = "Paint"
        const val TOOL_SCALE = "Scale"
        const val TOOL_DELETE = "Delete"
        const val UNDO_A11Y = "Undo"
        const val MENU_PROJECT = "Project"
        const val MENU_TOOLS = "Tools"
        const val BACK_TO_TOOLS = "Tools"

        const val AXIS_Z = "Z"
        const val AXIS_X = "X"
        const val AXIS_Y = "Y"
        const val HINT_Z = "Spin"
        const val HINT_X = "Tilt"
        const val HINT_Y = "Roll"
        const val RESET_ROTATION = "Reset rotation"
        const val ROTATE_LEFT_A11Y = "Rotate counterclockwise"
        const val ROTATE_RIGHT_A11Y = "Rotate clockwise"
        const val CENTER = "Center"
        const val KEEP_PROPORTIONS = "Keep proportions"
        const val SCALE_TO_FIT = "Scale to fit bed"
        const val RESET_SCALE = "Reset scale"
        const val COPIES = "Copies"
        const val SETTINGS = "Settings"
        const val FILAMENT = "Filament"
        fun filaments(n: Int) = "$n filaments"
        fun filamentA11y(name: String, value: String) = "Filament of $name: $value. Tap to change."
        const val SET = "Set"
        const val NUDGE_UP_A11Y = "Move up (Y+)"
        const val NUDGE_DOWN_A11Y = "Move down (Y-)"
        const val NUDGE_LEFT_A11Y = "Move left (X-)"
        const val NUDGE_RIGHT_A11Y = "Move right (X+)"
        const val SCALE_DOWN_A11Y = "Scale down"
        const val SCALE_UP_A11Y = "Scale up"
        const val FEWER_COPIES_A11Y = "Fewer copies"
        const val MORE_COPIES_A11Y = "More copies"
        const val POSITION_X = "X position (mm)"
        const val POSITION_Y = "Y position (mm)"
        const val ANGLE = "Angle (degrees)"
        const val SCALE_PERCENT = "Scale (%)"
        const val SCALE_X = "X scale (%)"
        const val SCALE_Y = "Y scale (%)"
        const val SCALE_Z = "Z scale (%)"
        const val SIZE_X = "X size (mm)"
        const val SIZE_Y = "Y size (mm)"
        const val SIZE_Z = "Z size (mm)"

        const val DOESNT_FIT = "Doesn't fit on the bed"
        const val BED_FULL = "Bed full"
        const val ARRANGED = "Arranged"
        const val UNDO = "Undo"

        const val OUTSIDE_TITLE = "Some models are outside the bed"
        const val OUTSIDE_MESSAGE = "Arrange all moves every model onto the bed."
        const val CANCEL = "Cancel"
        const val FAILED_TITLE = "Couldn't arrange"
        const val FAILED_MESSAGE = "The models could not be arranged. Try again."

        const val LAY_TITLE = "Lay on face"
        const val LAY_HINT = "Drag to turn · tap the face that goes down"
        const val LAY_NONE_TITLE = "No face selected"
        const val LAY_NONE_TEXT = "Tap a face of the model."
        const val LAY_SELECTED_TITLE = "Face selected"
        const val LAY_SELECTED_TEXT = "This face will rest on the bed."
        const val LAY_APPLY = "Lay on this face"
        const val LAY_RESET_VIEW = "Reset view"

        fun count(n: Int) = if (n == 1) "1 model" else "$n models"

        // Model settings (AC24, AC25)
        const val MODEL_SETTINGS_TITLE = "Model settings"
        const val MODEL_SETTINGS_NOTE = "Changes here override the plate settings for this model only."
        const val RESET_ALL_OVERRIDES = "Reset all overrides"
        /** Several objects in Model settings: header subtitle, a row whose objects differ, toast of a bulk delete. */
        fun modelSettingsObjects(count: Int) = if (count == 1) "1 object" else "$count objects"
        const val MODEL_SETTINGS_NOTE_MANY = "Changes here override the plate settings for these models only. Rows marked Mixed differ between them."
        const val MIXED = "Mixed"
        fun deletedObjects(count: Int) = "$count objects deleted"
        fun resetAllOverridesTitle(name: String) = "Reset all overrides for $name?"
        fun resetAllOverridesMessage(count: Int) = if (count == 1) "1 setting returns to the plate setting." else "$count settings return to the plate setting."
        /** Labels of the six Simple rows of Model settings by Orca key. */
        val MODEL_SETTINGS_LABELS = mapOf(
            "layer_height" to "Layer height",
            "wall_loops" to "Wall loops",
            "sparse_infill_density" to "Infill density",
            "sparse_infill_pattern" to "Infill pattern",
            "enable_support" to "Supports",
            "brim_type" to "Brim",
        )
        fun overriddenA11y(label: String) = "$label overrides the plate setting. Tap to reset to the plate setting."

        fun overrides(n: Int) = when (n) {
            0 -> PLATE_DEFAULTS
            1 -> "1 override"
            else -> "$n overrides"
        }

        fun mm(value: Double): String = "${number(value)} mm"

        /** Models list detail: "X 112 · Y 193" (mm, rounded like the Move panel). */
        fun position(x: Double, y: Double): String = "$AXIS_X ${number(x)} · $AXIS_Y ${number(y)}"

        fun degrees(value: Double): String = "${number(value)}°"

        fun percent(factor: Double): String = "${number(factor * 100)} %"

        /** No decimals unless the value has one (one decimal at most). */
        fun number(value: Double): String {
            val tenths = kotlin.math.round(value * 10).toLong()
            val whole = tenths / 10
            val frac = kotlin.math.abs(tenths % 10)
            val sign = if (tenths < 0 && whole == 0L) "-" else ""
            return if (frac == 0L) "$whole" else "$sign$whole.$frac"
        }

        fun addCopies(n: Int) = if (n == 1) "Add 1 copy" else "Add $n copies"
        fun deleted(name: String) = "Deleted “$name”"
        fun copyOf(name: String) = "$name copy"
        fun copyOf(name: String, n: Int) = "$name copy $n"
        fun added(added: Int) = "$added added, bed full"

        // Fill bed, Copy, clones (instances.md)
        const val TOOL_COPY = "Copy"
        const val TOOL_FILL_BED = "Fill bed"
        const val FILL_BED_FULL = "Bed is full"
        const val FILLING = "Filling…"
        const val CALCULATING_COPIES = "Calculating copies…"
        const val ARRANGE_AFTER_COPY = "Arrange all afterwards"
        const val ARRANGE_AFTER_COPY_SUB = "Repacks every model on the bed"
        /** Toast after Add (AC4), short: "3 clones added", "5 copies added · 2 off the bed". */
        fun addedCopies(count: Int, clones: Boolean, offBed: Int): String {
            val what = if (clones) clonesAdded(count) else copiesAdded(count)
            return if (offBed == 0) what else "$what · $offBed off the bed"
        }
        fun fillBed(count: Int) = "Fill bed · $count"
        const val LINK_COPIES = "Link copies"
        const val LINK_ON_SUB = "Clones share settings and filament with the original"
        const val LINK_OFF_SUB = "Each copy is its own model with its own settings"
        const val NO_ROOM = "No room on the bed"
        const val NO_ROOM_NOTE = "No room on the bed. Move, scale or delete a model to make space."
        const val CLONE_OPTIONS_A11Y = "Clone options"
        const val MAKE_INDEPENDENT = "Make independent"
        const val MAKE_INDEPENDENT_SUB = "Keeps its spot; gets its own settings"
        const val DELETE_THIS_CLONE = "Delete this clone"
        fun addClones(n: Int) = if (n == 1) "Add 1 clone" else "Add $n clones"
        fun clonesAdded(count: Int) = if (count == 1) "1 clone added" else "$count clones added"
        fun cloneOf(index: Int, count: Int) = "Clone $index of $count"
        fun cloneRow(index: Int) = "Clone $index"
        fun groupCount(count: Int) = "×$count"
        fun sharedBy(count: Int) = "Shared by $count clones"
        /** Settings row of a clone (instances.md AC8): "Plate defaults · Shared by 8 clones". */
        fun sharedSettings(summary: String, count: Int) = "$summary · ${sharedBy(count)}"
        fun cloneMenuHeader(name: String, index: Int, count: Int) = "$name · clone $index of $count"
        fun deleteAllClones(count: Int) = "Delete all $count clones"
        fun deleteOtherClones(count: Int) = if (count == 1) "Delete the other clone" else "Delete other $count clones"
        /** Toast after Fill bed (AC3): "24 clones added · bed full". */
        fun filled(count: Int, clones: Boolean) = (if (clones) clonesAdded(count) else copiesAdded(count)) + " · bed full"
        fun copiesAdded(count: Int) = if (count == 1) "1 copy added" else "$count copies added"
        fun moreFit(count: Int) = "$count more fit on the bed"
        fun onlyFit(count: Int) = "Only $count fit on the bed"
        fun madeIndependent(index: Int, name: String) = "Clone $index is now $name"
        fun deletedClone(index: Int) = "Clone $index deleted"
        fun deletedClones(count: Int) = "$count clones deleted"
        /** AC6: [axis] = "wide" / "deep" / "tall". */
        fun tooBig(name: String, size: String, axis: String, printer: String, bed: String) =
            "$name is $size $axis and the $printer bed is $bed, so it does not fit even once. Scale it down first."
        fun tooTall(name: String, size: String, printer: String, height: String) =
            "$name is $size tall and the $printer prints up to $height, so it does not fit even once. Scale it down first."
        const val WIDE = "wide"
        const val PRINTER_FALLBACK = "printer's"
        const val DEEP = "deep"
        fun dontFit(n: Int) = if (n == 1) "1 model doesn't fit" else "$n models don't fit"
        fun step(mm: Int) = "$mm mm"
        fun stepDegrees(degrees: Int) = "$degrees°"
        fun stepPercent(percent: Int) = "$percent %"
    }
    /** The Print sheet and the hand-off to OctoApp (feature/print). */
    object Print {
        const val CLOSE_A11Y = "Close"
        const val PRINTERS_HEADER = "Printers in OctoApp"
        const val UPLOAD_AND_PRINT = "Upload and print"
        const val UPLOAD_ONLY = "Upload only"
        const val SHARE = "Share G-code"
        const val SHARE_HINT = "Save to Files or send to another app"
        const val LOADING = "Reading your OctoApp printers…"

        const val NO_PRINTERS_TITLE = "No printers in OctoApp yet"
        const val NO_PRINTERS_MESSAGE = "Add your printer in OctoApp, then come back here to print this plate."
        const val OPEN_OCTOAPP = "Open OctoApp"

        const val UPDATE_TITLE = "Update OctoApp to print from Future Factory Mobile Slicer"
        fun updateMessage(version: String) = "Version $version or newer is needed"

        const val PROMO_TITLE = "Print straight from your phone"
        const val PROMO_MESSAGE = "OctoApp sends this file to your OctoPrint, Klipper, Bambu Lab or Elegoo Centauri printer and starts the print."
        const val GET_OCTOAPP = "Get OctoApp"
        const val PROMO_DISMISS_A11Y = "Dismiss"
        const val PROMO_REOPEN = "Print with OctoApp"

        const val STALE_MESSAGE = "Settings changed after slicing; slice again to print this plate."
        const val SLICE_AGAIN = "Slice again"

        const val TAG_LARGER = "Larger print volume"
        const val TAG_DIFFERENT_VOLUME = "Different print volume"
        const val TAG_NEEDS_BAMBU = "Needs a Bambu Lab printer profile"
        fun tagLastUsed(printer: String) = "Last used for $printer"
        fun tagSlicedFor(printer: String) = "Sliced for $printer"

        const val MISMATCH_USE = "Use this printer"
        fun mismatchMessage(tag: String, printer: String) = "$tag; print on $printer anyway?"

        fun printing(printer: String) = "Printing on $printer"
        fun uploaded(printer: String) = "Uploaded to $printer"
        fun offline(printer: String) = "$printer is offline"
        fun busy(printer: String) = "$printer is busy"
        const val UPLOAD_FAILED = "Upload failed"
        const val NOT_INSTALLED = "OctoApp is not installed"
        const val HANDOFF_FAILED = "Could not open OctoApp"
        const val PREPARE_FAILED = "Could not prepare the file"

        const val FAMILY_KLIPPER = "Klipper"
        const val FAMILY_MARLIN = "Marlin"
        const val FAMILY_BAMBU = "Bambu Lab"
        const val FAMILY_CENTAURI = "Elegoo Centauri"
        const val HOST_OCTOPRINT = "OctoPrint"
        const val HOST_MOONRAKER = "Moonraker"
        const val HOST_BAMBU = "Bambu Lab"
        const val HOST_CENTAURI = "Elegoo Centauri"

        /** "Benchy.gcode" (or `.gcode.3mf`) title line. */
        fun subtitle(time: String, grams: String, printer: String) = dotted(time, grams, printer)
    }

    /** Files and links the OS hands to the app (feature/incoming). */
    object Incoming {
        const val UNSUPPORTED = "Can't open this file"
        fun receiveFailed(name: String) = "Couldn't read “$name”"
        const val SOME_UNSUPPORTED = "Some files couldn't be opened"
        fun dialogTitle(name: String) = "Open “$name”?"
        fun dialogTitle(count: Int) = "Open $count files?"
        const val DIALOG_MESSAGE = "Add it to the open project or start a new one."
        const val DIALOG_MESSAGE_MANY = "Add them to the open project or start a new one."
        const val ADD = "Add to this project"
        const val NEW_PROJECT = "New project"
    }

    /** Profile import (feature/profileimport). */
    object ProfileImport {
        const val MENU_ITEM = "Import from Orca or Bambu Studio"
        const val EMPTY_BUTTON = "Import from Orca"
        const val TITLE = "Import profiles"
        const val READING = "Reading presets…"
        const val GROUP_PRINTERS = "Printers"
        const val GROUP_FILAMENTS = "Filaments"
        const val GROUP_PRINTS = "Process"
        const val ALREADY_IMPORTED = "Already imported"
        const val ALREADY_ADDED = "Already added"
        const val FROM_LIBRARY = "From the library"
        const val KEEP_BOTH = "Keep both"
        const val REPLACE = "Replace"
        const val IMPORTING = "Importing…"
        const val DONE = "Done"
        const val CLOSE = "Close"
        const val OK = "OK"
        const val HOW_TO_EXPORT = "How to export"
        const val CHOOSE_FILE = "Choose file"
        const val HELP_TITLE = "Get your profiles"
        const val HELP_INTRO = "Bring your printers, filaments and process presets over from OrcaSlicer or Bambu Studio."
        const val HELP_STEP_1 = "Make a new folder."
        const val HELP_STEP_1_DETAIL = "For example in Downloads."
        const val HELP_STEP_2 = "In Orca: File > Export > Export preset bundle."
        const val HELP_STEP_2_DETAIL = "Export “Printer config bundle” (tick all printers), then “Filament bundle” (tick all), both into that folder."
        const val HELP_STEP_3 = "Zip the folder."
        const val HELP_STEP_3_DETAIL = "Right-click it and choose Compress."
        const val HELP_STEP_4 = "Send the zip to your phone."
        const val HELP_STEP_4_DETAIL = "AirDrop, Files or Drive all work. Then open it with Future Factory Mobile Slicer."
        const val HELP_BAMBU = "Bambu Studio: File > Export > Export preset bundle works the same way (.bbscfg and .bbsflmt files). Picking all files at once with Choose file works too."
        const val ERROR_CANT_READ = "Can't read this file"
        const val ERROR_CANT_READ_DETAIL = "The file is damaged or incomplete. Export it again on your computer and send it once more."
        const val ERROR_NOT_A_BUNDLE = "Not a profile bundle"
        const val ERROR_NOT_A_BUNDLE_DETAIL = "Future Factory Mobile Slicer imports .orca_printer, .orca_filament, .bbscfg, .bbsflmt, .json and .zip preset bundles."
        const val ERROR_TOO_BIG = "File is too big"
        const val ERROR_TOO_BIG_DETAIL = "Preset bundles are usually under 5 MB; this file is over 20 MB."
        const val ERROR_STORE_FAILED = "Couldn't import"
        const val ERROR_STORE_FAILED_DETAIL = "Nothing was imported. Try again."

        fun fileSubtitle(presets: Int) = if (presets == 1) "1 preset" else "$presets presets"
        fun filesName(count: Int) = "$count files"
        fun filesUnreadable(count: Int) = if (count == 1) "1 file could not be read" else "$count files could not be read"
        fun skippedBased(parent: String) = "Skipped: based on $parent, which ${Strings.APP_NAME} doesn't have"
        fun basedOn(parent: String) = "Based on $parent"
        fun adds(name: String) = "Adds “$name”"
        fun overwrites(noun: String) = "Overwrites your $noun"
        const val NOUN_PRINTER = "printer"
        const val NOUN_FILAMENT = "filament"
        const val NOUN_PRINT = "print profile"
        fun importButton(count: Int) = if (count > 0) "Import $count" else "Import"
        fun skippedSettings(count: Int) = if (count == 1) "1 setting skipped" else "$count settings skipped"
        fun imported(count: Int) = if (count == 1) "1 profile imported" else "$count profiles imported"
        fun printers(count: Int) = if (count == 1) "1 printer" else "$count printers"
        fun filaments(count: Int) = if (count == 1) "1 filament" else "$count filaments"
        fun prints(count: Int) = if (count == 1) "1 process preset" else "$count process presets"
        fun importedMessage(parts: String) = "Added to your profiles: $parts."
        fun nozzle(mm: String) = "$mm mm nozzle"
        fun bed(width: String, depth: String) = "$width × $depth mm"
        fun layers(mm: String) = "$mm mm layers"
        fun bedTemp(c: String) = "bed $c °C"
        fun celsius(c: String) = "$c °C"
        const val ADD_PRINTER = "Add printer"
        const val ADD_FILAMENT = "Add filament"
        const val ADD_PRINT = "Add print profile"
    }

    /** App settings. */
    object AppSettings {
        const val TITLE = "Settings"
        const val DONE = "Done"
        const val GROUP_APPEARANCE = "Appearance"
        const val THEME = "Theme"
        const val THEME_SUB = "System follows your phone"
        /** `Appearance` order. */
        val THEME_OPTIONS = listOf("System", "Light", "Dark")
        const val GROUP_SLICING = "Slicing"
        const val GROUP_PREVIEW = "Preview"
        const val PREVIEW_DETAIL = "Preview detail"
        const val PREVIEW_DETAIL_SUB = "Top layers as toolpaths, the rest as the model"
        /** Preview performance AC1, in `PreviewLayers` order. */
        val PREVIEW_DETAIL_OPTIONS = listOf("Auto", "All layers", "Top 100 layers", "Top 50 layers", "Top 10 layers", "Top 3 layers", "Top layer")
        const val SMOOTH_EDGES = "Smooth edges"
        const val SMOOTH_EDGES_SUB = "Sharper edges, uses more memory. Applies to the next project you open"
        const val GROUP_PROFILES = "Profiles"
        const val GROUP_PRIVACY = "Privacy"
        const val GROUP_HELP = "Help"
        const val ANIMATE_PREVIEW = "Animate preview"
        const val ANIMATE_PREVIEW_SUB = "Play through the layers when a slice finishes"
        const val MIXED_TEMPS = "Allow mixed temperatures"
        const val MIXED_TEMPS_SUB = "Slice plates whose filament temperatures do not overlap. Layers may not bond."
        const val BACKGROUND_SLICING = "Background slicing"
        const val BACKGROUND_SLICING_SUB = "Keep slicing when you switch apps; you get a notification when it is done"
        const val IMPORT_PROFILES = "Import profiles"
        const val IMPORT_PROFILES_SUB = "From Orca or Bambu Studio"
        const val EXPORT_PROFILES = "Export profiles"
        const val EXPORT_PROFILES_SUB = "Your custom printers, filaments and print profiles as one file"
        const val DELETE_ALL_PROFILES = "Delete all profiles"
        const val DELETE_ALL_PROFILES_SUB = "Removes your custom printers, filaments and print profiles"
        const val CRASH_REPORTING = "Crash reporting"
        const val CRASH_REPORTING_SUB = "Anonymous; no models or files are sent"
        const val FAQ = "FAQ"
        const val BUG_REPORT = "Send a bug report"
        const val BUG_REPORT_SUB = "Tell me what went wrong"
        const val FEEDBACK = "Send feedback"
        const val FEEDBACK_SUB = "Ideas and wishes; I read everything"
        const val RATE = "Rate Future Factory Mobile Slicer"
        const val RATE_SUB_IOS = "Leave a review in the App Store"
        const val RATE_SUB_ANDROID = "Leave a review on Google Play"
        const val RATE_URL_IOS = "https://apps.apple.com/app/id6837209652?action=write-review"
        const val RATE_URL_ANDROID = "market://details?id=de.crysxd.pocketknife"
        val rateSubtitle get() = if (copyForIos) RATE_SUB_IOS else RATE_SUB_ANDROID
        val rateUrl get() = if (copyForIos) RATE_URL_IOS else RATE_URL_ANDROID
        const val COMING_SOON = "Coming soon"

        const val EXPORT_TITLE = "Export profiles"
        const val EXPORT_LEAD = "Saves one file you can import in Future Factory Mobile Slicer on another phone or tablet."
        const val EXPORT_PRINTERS = "Printers"
        const val EXPORT_FILAMENTS = "Filaments"
        const val EXPORT_PRINTS = "Print profiles"
        const val EXPORT_FOOTNOTE = "Future Factory Mobile Slicer profiles.zip · library profiles are not included"
        const val EXPORT_BUTTON = "Export"
        const val EXPORT_FILE_NAME = "Future Factory Mobile Slicer profiles.zip"
        const val EXPORT_FAILED = "Could not export profiles"
        fun exportPrinters(count: Int) = if (count == 1) "1 custom printer" else "$count custom printers"
        fun exportFilaments(count: Int) = if (count == 1) "1 custom filament" else "$count custom filaments"
        fun exportPrints(count: Int) = if (count == 1) "1 custom print profile" else "$count custom print profiles"

        const val DELETE_TITLE = "Delete all custom profiles?"
        const val DELETE_CONFIRM_SHEET = "Delete all profiles"
        const val DELETE_CONFIRM_DIALOG = "Delete all"
        const val DELETE_DONE = "All custom profiles deleted"
        const val DELETE_FAILED = "Could not delete all profiles"
        fun deleteMessage(printers: Int, filaments: Int, prints: Int): String {
            val parts = buildList {
                if (printers > 0) add(exportPrinters(printers))
                if (filaments > 0) add(exportFilaments(filaments))
                if (prints > 0) add(exportPrints(prints))
            }
            val list = if (parts.size <= 1) parts.joinToString() else parts.dropLast(1).joinToString(", ") + " and " + parts.last()
            return "Your $list ${if (parts.size == 1 && printers + filaments + prints == 1) "is" else "are"} removed from this device. " +
                "Library profiles stay. Export them first if you want a backup; this cannot be undone."
        }

        fun versionLine(version: String) = "Version $version was"
        const val MADE_LINE = "made for you with love in Europe 🇪🇺"
        const val MADE_BOLD = "for you"
        fun engineLine(version: String) = "Using Orca $version slicing engine"
        const val LICENSES = "Licenses"
        const val PRIVACY = "Data privacy"
        const val TERMS = "Terms"
        /** Separator between the footer links (en dash with spaces). */
        const val LINK_SEPARATOR = " \u2013 "

        const val LICENSES_TITLE = "Open source licenses"
        const val LICENSES_LEAD = "Future Factory Mobile Slicer est un logiciel libre sous GNU AGPL 3.0, derive de Pocket Knife. Le code source est sur GitHub."
        const val LICENSES_LINK = "GitHub"
        const val SOURCE_URL = "https://github.com/Squarefingers/FutureFactoryMobileSlicer" // provisoire, a confirmer a la publication

        /** Hosted pages (repo pocketknife-web, Firebase Hosting), opened from the footer links (AC13). */
        const val PRIVACY_URL = "https://github.com/Squarefingers/FutureFactoryMobileSlicer" // provisoire
        const val TERMS_URL = "https://github.com/Squarefingers/FutureFactoryMobileSlicer" // provisoire
        const val LICENSE_URL_LABEL = "Project page"
    }

    /** Bug report and feedback sheet. */
    object Report {
        const val RECIPIENT = "hello@octoapp.eu"
        const val BUG_TITLE = "Bug report"
        const val FEEDBACK_TITLE = "Feedback"
        const val SEND = "Send"
        const val BUG_PLACEHOLDER = "What happened, and what did you expect? Steps to reproduce help a lot."
        const val FEEDBACK_PLACEHOLDER = "What would make Future Factory Mobile Slicer better for you?"
        const val BUG_NOTE = "I reply by email if I need more details. Attachments are only used to fix this bug."
        const val FEEDBACK_NOTE = "Attachments are optional and help me understand your setup."
        const val ATTACH = "Attach"
        const val LOGS = "Include logs"
        const val LOGS_REQUIRED = "Required for bug reports"
        const val PROFILES = "Include your profiles"
        const val PROFILES_SUB = "Your custom profiles; no library profiles"
        const val PROJECT = "Include last opened project"
        const val UPLOAD_EXPLAINER = "Your email app cannot take attachments, so the selected data is uploaded for this report. " +
            "It is deleted after 7 days and only used for this support case."
        const val ALERT_TITLE = "No email app"
        const val ALERT_MESSAGE = "Send the file to hello@octoapp.eu with any app."
        const val ALERT_OK = "OK"
        const val MAIL_FAILED = "Could not send the email"
        const val UPLOAD_FAILED = "Upload failed; check your connection"
        const val CREATE_FAILED = "Could not create the report"
        const val PROJECT_TOO_LARGE = "The project was left out because it is too large for email."
        const val PROJECT_FAILED = "The project could not be attached."
        const val DEBUG_ID = "Debug information id (do not remove)"
        const val SHARE_TEXT_NAME = "Future Factory Mobile Slicer report.txt"
        const val NO_LOG_FILE = "no log file"
        fun subject(feedback: Boolean, platform: String, version: String) =
            (if (feedback) "Feedback" else "Bug report") + " Future Factory Mobile Slicer for $platform $version"
        fun footer(version: String, build: String, os: String, model: String) = "Future Factory Mobile Slicer $version ($build) \u00b7 $os \u00b7 $model"
    }

    // Pro: tag texts of the paywall plans; the app config names them by key (AC24)
    object Pro {
        /** The Pro badge text (heart + "Pro", AC5); the UIs draw it, they hard-code no text. */
        const val BADGE = "Pro"
        const val TAG_POPULAR = "Popular"
        const val TAG_BEST_VALUE = "Best value"
        const val TAG_SALE = "Sale"
        const val TAG_SUBSCRIBER = "Subscriber price"
        /** AC26: the subscriber discount on Lifetime ("-30%"). */
        fun tagDiscount(percent: Int) = "-$percent%"
        fun originalPriceA11y(price: String) = "instead of $price"

        /** AC28: the sale row's tag ("30% off"); the AC26 subscriber row keeps [tagDiscount]. */
        fun tagSaleOff(percent: Int) = "$percent% off"

        /** AC28: the sale row's subtitle with the computed percent, and without one. */
        fun saleRowSub(percent: Int) = "Pay once; $percent% off for a few days"
        const val SALE_ROW_SUB_PLAIN = "Pay once; on sale for a few days"

        /** Cross-app spec P6: the discount box. */
        const val DISCOUNT_KICKER_ACTIVE = "Your Lifetime discount"
        const val DISCOUNT_KICKER_OFFER = "Unlock a Lifetime discount"
        const val DISCOUNT_INSTALL = "Install OctoApp"
        const val DISCOUNT_INSTALLED = "OctoApp installed"
        const val DISCOUNT_GET_LIFETIME = "Get OctoApp Lifetime"
        const val DISCOUNT_OWNED = "OctoApp Lifetime owned"
        const val DISCOUNT_COMPETITOR_SALE = "Introductory sale"
        const val DISCOUNT_GET = "Get"
        const val DISCOUNT_GET_A11Y = "Get OctoApp"
        const val DISCOUNT_APPLIED = "Applied to Lifetime"
        const val DISCOUNT_SUB_TEAM = "Both apps are a team"
        const val DISCOUNT_SUB_OPEN = "Already own it? Just open OctoApp once"
        const val DISCOUNT_INCLUDED = "Your OctoApp discount is included in this price."
        const val BEST_SUBSCRIBER = "your subscriber price"
        fun bestSale(percent: Int) = "the $percent% sale"
        fun bestOcto(percent: Int) = "your $percent%"
        fun bestOctoLong(percent: Int) = "your $percent% discount"
        fun discountNotAdded(best: String) = "Not added; $best applies instead"
        fun discountReplaces(best: String) = "Replaces $best; discounts do not add up"
        fun discountLower(best: String) = "Lower than $best"
        fun discountSame(best: String) = "Same as $best"

        /** AC28: banner countdown label and units; the tiles read "2" "d", "04" "h", "13" "m", "04" "s". */
        const val SALE_ENDS_IN = "ENDS IN"
        const val SALE_UNIT_DAYS = "d"
        const val SALE_UNIT_HOURS = "h"
        const val SALE_UNIT_MINUTES = "m"
        const val SALE_UNIT_SECONDS = "s"

        /** AC28: the countdown for a screen reader, "Offer ends in 2d 04h 13m 04s". */
        fun saleEndsInA11y(tiles: String) = "Offer ends in $tiles"

        /** AC28: screen reader label of the X on the project list banner. */
        const val SALE_BANNER_DISMISS = "Hide this offer"

        /** Text of a config tag key; unknown keys give no tag. */
        fun tag(key: String?): String? = when (key) {
            "popular" -> TAG_POPULAR
            "best_value" -> TAG_BEST_VALUE
            "sale" -> TAG_SALE
            else -> null
        }

        // Paywall (AC10 to AC15)
        const val PAYWALL_TITLE = "Future Factory Mobile Slicer Pro"
        const val PAYWALL_INTRO = "Hi, I'm Christian. I build Future Factory Mobile Slicer on my own; Future Factory Mobile Slicer Pro unlocks every supporter feature and keeps the app going. Free or Pro, there are never any ads."
        const val PAYWALL_NOTE = "Free keeps doing the whole job on one printer. Future Factory Mobile Slicer is built using the Orca Slicer engine, so 5% of what I earn from Future Factory Mobile Slicer Pro goes to the Orca Slicer project."
        const val PHOTO_A11Y = "Christian, who makes Future Factory Mobile Slicer"
        const val CLOSE_A11Y = "Close"
        const val PLANS_A11Y = "Plan"

        const val KICKER_ADVANCED = "Advanced settings are part of Future Factory Mobile Slicer Pro"
        const val KICKER_DUPLICATE = "Fill bed, clone and copy are part of Future Factory Mobile Slicer Pro"
        const val KICKER_MULTICOLOR = "Multi-color is part of Future Factory Mobile Slicer Pro"
        const val KICKER_PRINTERS = "More printers are part of Future Factory Mobile Slicer Pro"
        const val BUNDLE_FROM = "From"
        const val BUNDLE_PRESETS = "presets"

        const val PLAN_TRIAL = "Free trial"
        const val PLAN_TRIAL_SUB = "3 days of Future Factory Mobile Slicer Pro; ends on its own"
        const val PLAN_TRIAL_PRICE = "Free"
        const val PLAN_MONTHLY = "Monthly"
        const val PLAN_YEARLY = "Yearly"
        const val PLAN_LIFETIME = "Lifetime"
        const val PLAN_SUB_CANCEL = "Cancel anytime"
        const val PLAN_LIFETIME_SUB = "Pay once; yours for good"
        const val PLAN_LIFETIME_UPGRADE_SUB = "Pay once; a lower price because you have a yearly subscription"
        const val PRICE_UNAVAILABLE = "Price unavailable"
        fun priceMonthly(price: String) = "$price / month"
        fun priceYearly(price: String) = "$price / year"
        fun priceLifetime(price: String) = "$price once"
        fun pricesUnavailableLine(store: String) = "Can't reach $store. Check your connection."

        const val FEATURE_ADVANCED = "Advanced print settings"
        const val FEATURE_ADVANCED_SUB = "Every setting, not only the essentials"
        const val FEATURE_DUPLICATE = "Fill bed, clone and copy"
        const val FEATURE_DUPLICATE_SUB = "Fill the bed with one part in a tap"
        const val FEATURE_MULTICOLOR = "Multi-color"
        const val FEATURE_MULTICOLOR_SUB = "Up to 24 filaments on one plate"
        const val FEATURE_PRINTERS = "More than one printer"
        const val FEATURE_PRINTERS_SUB = "All nozzle sizes of one printer count as one"
        const val FEATURE_CALIBRATION = "Calibration"
        const val FEATURE_CALIBRATION_SUB = "Coming later; included in Future Factory Mobile Slicer Pro"

        const val PRIMARY_TRIAL = "Start free trial"
        const val PRIMARY_SUBSCRIBE = "Subscribe"
        const val PRIMARY_BUY = "Buy"
        const val RESTORE = "Restore purchase"
        const val TEST_STORE_NOTE = "Test purchases: this install uses a virtual test card, so no money is charged."

        const val BUSY_PURCHASE = "Waiting for the store"
        const val BUSY_RESTORE = "Checking your purchases\u2026"

        const val RESULT_PRO_TITLE = "Future Factory Mobile Slicer Pro is unlocked"
        const val RESULT_PRO_ACTIVE_TITLE = "Future Factory Mobile Slicer Pro is active"
        const val RESULT_PRO_TEXT = "Thank you for supporting Future Factory Mobile Slicer, and Orca Slicer too: 5% of what I earn goes to them. Everything marked Pro is yours now, including features that arrive later."
        fun resultProManage(store: String) = " Manage your subscription anytime in $store."
        const val RESULT_TRIAL_TITLE = "Your trial has started"
        fun resultTrialText(endsAt: String) = "Future Factory Mobile Slicer Pro is yours until $endsAt. When it ends you keep one printer and all your settings; nothing is deleted."
        const val RESULT_FAILED_TITLE = "Purchase did not go through"
        fun resultFailedText(store: String) = "You were not charged. Try again, or check your payment method in $store."
        const val RESULT_RESTORE_FAILED_TITLE = "Could not check your purchases"
        fun resultRestoreFailedText(store: String) = "I could not reach $store. Check your connection and try again."
        const val RESULT_PENDING_TITLE = "Waiting for approval"
        fun resultPendingText(store: String) = "Future Factory Mobile Slicer Pro unlocks as soon as $store confirms the purchase."
        const val RESULT_NOTHING_TITLE = "No purchase found"
        fun resultNothingText(account: String) = "I could not find a Future Factory Mobile Slicer Pro purchase for this $account. If you bought it with another account, switch to it and try again."
        const val ACCOUNT_APPLE = "Apple Account"
        const val ACCOUNT_GOOGLE = "Google account"
        const val ACTION_DONE = "Done"
        const val ACTION_TRY_AGAIN = "Try again"
        const val ACTION_CLOSE = "Close"
        const val ACTION_OK = "OK"
        const val ACTION_SEE_PRO = "See Future Factory Mobile Slicer Pro"

        // Switch to lifetime (AC26)
        const val KICKER_SWITCH = "Switch to lifetime"
        const val SWITCH_INTRO = "Pay once and keep Future Factory Mobile Slicer Pro for good. Your subscription does not stop by itself; right after the purchase I'll take you to where you cancel it."
        const val RESULT_CANCEL_TITLE = "One more step: cancel your subscription"
        fun resultCancelText(store: String) = "Lifetime is unlocked, but your subscription still renews. Cancel it in $store now so you are not charged again. You keep everything; lifetime covers it all."
        fun actionCancelSubscription(secondsLeft: Int) = if (secondsLeft > 0) "Cancel my subscription ($secondsLeft)" else "Cancel my subscription"
        const val SWITCH_ROW = "Switch to lifetime"
        const val SWITCH_ROW_SUB = "Pay once instead of every month or year"
        const val SETTINGS_LIFETIME_RENEWS = "Lifetime; your old subscription still renews, tap to cancel it"

        // Lapse (AC17 to AC19)
        const val KEEP_TITLE = "Which printer do you keep?"
        const val KEEP_INTRO = "Future Factory Mobile Slicer Pro has ended. Free Future Factory Mobile Slicer works with one printer at a time. The others stay saved with all their settings; nothing is deleted, and Future Factory Mobile Slicer Pro brings them back."
        const val KEEP_CONFIRM = "Keep this printer"
        const val KEEP_UNLOCK = "Unlock Future Factory Mobile Slicer Pro"
        const val KEEP_INSTEAD = "Keep this printer instead"
        const val KEEP_LIST_A11Y = "Printer to keep"
        fun keeping(name: String) = "Keeping $name"
        const val LOCKED_A11Y = "Locked, needs Future Factory Mobile Slicer Pro"
        const val READ_ONLY_HINT = "Read-only without Future Factory Mobile Slicer Pro"

        /** "Used today" ... "Used last month" from the days since the printer was last used (AC17); null = never recorded. */
        fun usedAgo(days: Int?): String? = when {
            days == null -> null
            days <= 0 -> "Used today"
            days == 1 -> "Used yesterday"
            days < 7 -> "Used $days days ago"
            days < 14 -> "Used last week"
            days < 28 -> "Used ${days / 7} weeks ago"
            days < 60 -> "Used last month"
            else -> "Used ${days / 30} months ago"
        }

        // App settings (AC16)
        const val SETTINGS_ROW_TITLE = "Future Factory Mobile Slicer Pro"
        const val SETTINGS_FREE = "Free \u00b7 try Future Factory Mobile Slicer Pro for 3 days"
        const val SETTINGS_FREE_USED = "Free"
        const val SETTINGS_PRO = "Unlocked; thank you for the support"
        fun settingsTrialDays(days: Int) = "Trial \u00b7 $days ${if (days == 1) "day" else "days"} left"
        fun settingsTrialToday(time: String) = "Trial \u00b7 ends today, $time"
        fun settingsTrialTomorrow(time: String) = "Trial \u00b7 ends tomorrow, $time"
        const val GROUP_PURCHASES = "Purchases"
        const val RESTORE_ROW = "Restore purchase"
        const val RESTORE_ROW_SUB = "Already bought Future Factory Mobile Slicer Pro on this account?"
        const val MANAGE_ROW = "Manage subscription"
        fun manageRowSub(store: String) = "Change or cancel in $store"
        const val MANAGE_URL_GOOGLE = "https://play.google.com/store/account/subscriptions?package=de.crysxd.pocketknife"
        const val MANAGE_URL_APPLE = "itms-apps://apps.apple.com/account/subscriptions"
    }

    // ZIP picker sheet
    object ZipPicker {
        const val TITLE = "Choose models"
        const val SELECT_ALL = "Select all"
        const val TOO_MANY = "Pick up to 100 models."
        const val TOO_LARGE = "Selection is too large to open; pick fewer models."
        fun importLabel(count: Int) = if (count <= 0) "Import" else "Import ${modelCount(count)}"
        fun modelCount(count: Int) = if (count == 1) "1 model" else "$count models"
        fun checkLabel(name: String, state: CheckState) = "$name, " + when (state) {
            CheckState.Checked -> "Checked"
            CheckState.Unchecked -> "Not checked"
            CheckState.Partial -> "Partly checked"
        }
        fun expandLabel(name: String, expanded: Boolean) = if (expanded) "Collapse $name" else "Expand $name"

        /** "812 B", "3.4 kB", "2.4 MB", "1.2 GB" (1024 based, one decimal). */
        fun sizeLabel(bytes: Long): String {
            val kb = 1024L
            val mb = kb * 1024
            val gb = mb * 1024
            fun decimal(unit: Long, suffix: String): String {
                val tenths = bytes * 10 / unit
                return "${tenths / 10}.${tenths % 10} $suffix"
            }
            return when {
                bytes >= gb -> decimal(gb, "GB")
                bytes >= mb -> decimal(mb, "MB")
                bytes >= kb -> decimal(kb, "kB")
                else -> "$bytes B"
            }
        }
    }

    // Add model menu + source sheets 
    object AddModel {
        const val MENU_A11Y = "Add model"
        const val OPEN_FILE = "Open file"
        const val PRINTABLES = "Printables"
        const val MAKERWORLD = "MakerWorld"
        const val THINGIVERSE = "Thingiverse"
        const val PRINTABLES_URL = "https://www.printables.com"
        const val MAKERWORLD_URL = "https://makerworld.com"
        const val THINGIVERSE_URL = "https://www.thingiverse.com"

        const val FILE_TITLE = "Open a model file"
        private const val FILE_LEAD_ANDROID = "Pick a file from your phone, Google Drive or another app."
        private const val FILE_LEAD_IOS = "Pick a file from Files, iCloud Drive or another app."
        val fileLead get() = if (copyForIos) FILE_LEAD_IOS else FILE_LEAD_ANDROID
        const val FILE_CTA = "Choose file"
        const val FILE_STEP_1_TITLE = "Supported files"
        const val FILE_STEP_1_DETAIL = "STL, 3MF and ZIP"
        const val FILE_STEP_2_TITLE = "ZIP files are fine"
        const val FILE_STEP_2_DETAIL = "Archives with several parts open as one plate."
        const val FILE_STEP_3_TITLE = "Tip"
        const val FILE_STEP_3_DETAIL = "You can also open a file straight from Files or a download with Future Factory Mobile Slicer."

        fun siteTitle(site: String) = "Get models from $site"
        fun siteLead(site: String) = "Future Factory Mobile Slicer opens $site in your browser. Download a model there and open it here."
        fun siteCta(site: String) = "Open $site"
        fun siteStep1Title(site: String) = "Find a model on $site"
        const val SITE_STEP_1_DETAIL = "Search or browse like you normally would."
        const val SITE_STEP_2_TITLE = "Download the STL, 3MF or ZIP"
        const val SITE_STEP_2_DETAIL = "ZIP files with several parts are fine."
        private const val SITE_STEP_3_TITLE_ANDROID = "Open it in Future Factory Mobile Slicer"
        private const val SITE_STEP_3_TITLE_IOS = "Share the file with Future Factory Mobile Slicer"
        val siteStep3Title get() = if (copyForIos) SITE_STEP_3_TITLE_IOS else SITE_STEP_3_TITLE_ANDROID
        private const val SITE_STEP_3_DETAIL_ANDROID = "Tap the download and choose Future Factory Mobile Slicer."
        private const val SITE_STEP_3_DETAIL_IOS = "Tap the download, then Share and Future Factory Mobile Slicer."
        val siteStep3Detail get() = if (copyForIos) SITE_STEP_3_DETAIL_IOS else SITE_STEP_3_DETAIL_ANDROID

        const val DONT_SHOW_AGAIN = "Don't show this again"
        const val NOT_NOW = "Not now"

        // The add sheet: built-in models
        const val CANCEL = "Cancel"
        const val SECTION_TEST_MODELS = "Test models"
        const val SECTION_SHAPES = "Shapes"
        const val BENCHY = "3DBenchy"
        const val VORON_CUBE = "Voron cube"
        const val FDM_TEST = "FDM test"
        const val ORCA_CUBE = "Orca cube"
        const val TOLERANCE_TEST = "Orca tolerance test"
        const val STRING_HELL = "Orca string hell"
        const val CUBE = "Cube"
        const val CYLINDER = "Cylinder"
        const val CONE = "Cone"
        const val DISC = "Disc"
        const val TORUS = "Torus"
        fun boxSize(x: Int, y: Int, z: Int) = "$x × $y × $z mm"
        fun roundSize(diameter: Int, height: Int) = "Ø $diameter × $height mm"
        fun tileLabel(name: String, size: String) = "$name, $size"
    }
}
