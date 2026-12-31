package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.feature.project.SwitchPromptState
import de.crysxd.pocketknife.core.Strings

/** Simple | Advanced. */
enum class EditMode { Simple, Advanced }

/** Scroll = one list with all sections; Pages = section menu + one page per section. The UI picks its layout once. */
enum class EditNavigation { Scroll, Pages }

/** Marker next to a row: accent = unsaved change (tap undoes), subtle = differs from the library (tap asks to reset). Accent wins. */
enum class RowMarker { Off, Unsaved, Library }

enum class RowKind { Number, Toggle, Pick, Text, Gcode, Areas, ReadOnly, Colour }

enum class PromptKind { Discard, DiscardGcode, FixInvalid, UndoField, ResetField, ResetSection, ResetAll, SaveFailed }

/**
 * Render-ready state of one settings editor.
 * UIs render it 1:1 and forward intents to [SettingsEditor].
 */
data class EditState(
    val title: String,
    val caption: String,
    /** Line under the header (Model settings: "Changes here override the plate settings for this model only."), null = none. */
    val note: String? = null,
    val mode: EditMode,
    val showModeToggle: Boolean,
    /** Pro badge text on the Advanced segment (AC5, Free and Trial), null = none. */
    val advancedBadge: String? = null,
    val navigation: EditNavigation,
    /** Always filled: Pages menu page, tablet left pane, jump badges. */
    val menu: List<SectionSummary>,
    /** What the scroll renders: Scroll = all visible sections, Pages = the open section, empty on the menu page. */
    val sections: List<EditSection>,
    /** Pages only: the section menu page is showing (never while `wide`). */
    val onMenu: Boolean,
    /** Pages: id of the open section (tablet highlight), null on the menu page. */
    val openSectionId: String?,
    /** False on a plain page (Notes): the UI hides the Simple / Advanced control and the search button there. */
    val showToolbar: Boolean,
    /** Echo of `onLayoutChanged`. */
    val wide: Boolean,
    /** Direct-section launch (`SettingsEditor.onOpenedDirect`): the open section is the root, the UI shows no back, menu, two-pane layout or search. */
    val direct: Boolean = false,
    val jumpItems: List<JumpItem>,
    /**
     * Jump dropdown is shown only with at least two targets. The UIs additionally hide it while the
     * list does not scroll (layout fact). The sticky bar itself (search button, mode switch) stays.
     */
    val showJumpMenu: Boolean,
    val jumpLabel: String?,
    val canResetAll: Boolean,
    val dirty: Boolean,
    val canSave: Boolean,
    /** Header action text: "Done" / "Create" (project-changes.md). */
    val primaryLabel: String,
    val saving: Boolean,
    /** The UI dismisses the editor (after Save or a confirmed discard). */
    val closed: Boolean,
    val prompt: EditPrompt?,
    val picker: PickerState?,
    val help: HelpState?,
    val gcode: GcodeEditorState?,
    val search: SearchState?,
    /** Row, group or section id the UI scrolls to, then answers with `onScrolled()`. */
    val scrollToRowId: String?,
    val flashRowId: String?,
    /** Fixed control texts (UIs hard-code no strings). Constant, so equal across emissions. */
    val labels: EditLabels,
    /** Debug only (performance run): the UI auto-scrolls the open list in steps and calls `onDebugScrollFinished`. */
    val debugAutoScroll: Boolean = false,
)

/** Texts of the editor chrome; [Default] is the only instance. */
data class EditLabels(
    val cancel: String,
    val save: String,
    val saving: String,
    val simple: String,
    val advanced: String,
    val resetSection: String,
    val resetAll: String,
    val jumpHeader: String,
    val resetFieldA11y: String,
    val helpA11y: String,
    val backA11y: String,
    val searchA11y: String,
    val done: String,
    val addArea: String,
    val removeAreaA11y: String,
    val useDefault: String,
    val edit: String,
    val close: String,
    val searchAllSettings: String,
    val searchOpenA11y: String,
    val clearSearch: String,
    val advancedTag: String,
    val pickerSearch: String,
    val colourTitle: String,
    val colourCustom: String,
    val colourPresets: List<ColourPreset>,
    val gcodeEmpty: String,
    val gcodeMeta: String,
    val gcodeInfo: String,
    val gcodeInfoTitle: String,
    val gcodeInfoIntro: String,
) {
    companion object {
        val Default = EditLabels(
            cancel = Strings.CANCEL,
            save = Strings.SAVE,
            saving = Strings.EDIT_SAVING,
            simple = Strings.EDIT_SIMPLE,
            advanced = Strings.EDIT_ADVANCED,
            resetSection = Strings.EDIT_RESET_SECTION,
            resetAll = Strings.EDIT_RESET_ALL,
            jumpHeader = Strings.EDIT_JUMP_HEADER,
            resetFieldA11y = Strings.EDIT_RESET_FIELD_A11Y,
            helpA11y = Strings.EDIT_HELP_A11Y,
            backA11y = Strings.EDIT_BACK_A11Y,
            searchA11y = Strings.EDIT_SEARCH_A11Y,
            done = Strings.EDIT_DONE,
            addArea = Strings.EDIT_ADD_AREA,
            removeAreaA11y = Strings.EDIT_REMOVE_AREA_A11Y,
            useDefault = Strings.EDIT_USE_DEFAULT,
            edit = Strings.EDIT_EDIT,
            close = Strings.EDIT_CLOSE,
            searchAllSettings = Strings.EDIT_SEARCH_ALL,
            searchOpenA11y = Strings.EDIT_SEARCH_A11Y,
            clearSearch = Strings.EDIT_CLEAR_SEARCH,
            advancedTag = Strings.EDIT_ADVANCED,
            pickerSearch = Strings.EDIT_PICKER_SEARCH,
            colourTitle = Strings.EDIT_COLOUR_TITLE,
            colourCustom = Strings.EDIT_COLOUR_CUSTOM,
            colourPresets = ColourPreset.Defaults,
            gcodeEmpty = Strings.EDIT_GCODE_EMPTY,
            gcodeMeta = Strings.EDIT_GCODE_META,
            gcodeInfo = Strings.EDIT_GCODE_INFO,
            gcodeInfoTitle = Strings.EDIT_GCODE_INFO_TITLE,
            gcodeInfoIntro = Strings.EDIT_GCODE_INFO_INTRO,
        )
    }
}

/** Preset swatch of the colour sheet; [hex] is "#RRGGBB" (what `onColourPicked` takes). */
data class ColourPreset(val name: String, val hex: String) {
    companion object {
        val Defaults = listOf(
            ColourPreset(name = Strings.EDIT_COLOUR_ORANGE, hex = "#FF9A4D"),
            ColourPreset(name = Strings.EDIT_COLOUR_RUST, hex = "#C2410C"),
            ColourPreset(name = Strings.EDIT_COLOUR_RED, hex = "#E5484D"),
            ColourPreset(name = Strings.EDIT_COLOUR_YELLOW, hex = "#FFD60A"),
            ColourPreset(name = Strings.EDIT_COLOUR_GREEN, hex = "#5CC17A"),
            ColourPreset(name = Strings.EDIT_COLOUR_BLUE, hex = "#3B8BFF"),
            ColourPreset(name = Strings.EDIT_COLOUR_PURPLE, hex = "#8E6CEF"),
            ColourPreset(name = Strings.EDIT_COLOUR_WHITE, hex = "#F2F2F0"),
            ColourPreset(name = Strings.EDIT_COLOUR_BLACK, hex = "#3A3D45"),
        )
    }
}

/** One alert for all prompts: confirm = [confirm] button, dismiss = [cancel] button. */
data class EditPrompt(
    val kind: PromptKind,
    val title: String,
    val message: String,
    val confirm: String,
    val cancel: String,
    val destructive: Boolean,
    /** Section / group / override reset: the changes sheet listing what resets (answered Reset = confirm, Cancel = dismiss); the UIs show it instead of the alert. */
    val sheet: SwitchPromptState? = null,
)

data class SectionSummary(
    val id: String,
    val title: String,
    /** Icon name (SectionIcon), null = none. */
    val icon: String?,
    /** SVG path data of the icon (24 x 24 viewBox, stroke 1.9, round), null = the UI's fallback for [icon]. */
    val iconPath: String?,
    val settingCount: Int,
    /** Fields with an unsaved change. */
    val unsavedCount: Int,
    /** Fields that differ from the library (saved or not). */
    val libraryCount: Int,
    val warningCount: Int,
    /** "12 settings". */
    val summary: String,
    /** Accent "2 changed" badge text (unsaved changes), null without any. */
    val changedBadge: String?,
    /** "1 warning" badge text, null without warnings. */
    val warningBadge: String?,
)

data class JumpItem(
    val id: String,
    val title: String,
    /** "12 settings", plus " · 2 changed" (unsaved) and " · 3 from library". */
    val detail: String,
    val unsavedCount: Int,
)

data class EditSection(
    val id: String,
    val title: String,
    val groups: List<EditGroup>,
    /** Tab rule warning (amber banner). */
    val warning: String?,
    val canReset: Boolean,
    /** Pages: the section has Advanced rows only and the editor shows Simple: explanation instead of rows ("All Motion settings are advanced..."). */
    val advancedOnlyNote: String? = null,
) {
    val rows: List<EditRow> get() = groups.flatMap { it.rows }
}

data class EditGroup(val id: String, val title: String?, val rows: List<EditRow>, val canReset: Boolean = false)

data class EditRow(
    val id: String,
    val label: String,
    val kind: RowKind,
    /** Display string (Number: formatted or what the user typed; Toggle: On / Off; Pick: option label or raw). */
    val value: String,
    val unit: String,
    /** Why the row can not be edited (greyed and read only rows); null on editable rows. The UI shows it whenever it is set. */
    val hint: String?,
    /** The draft value differs from the saved one (accent marker). */
    val unsaved: Boolean,
    /** The draft value differs from the library value (subtle marker); false for custom profiles. */
    val fromLibrary: Boolean,
    /** Spoken text of the marker (null without one). */
    val markerA11y: String?,
    val error: String?,
    val warning: String?,
    val enabled: Boolean,
    val readOnly: Boolean,
    val hasHelp: Boolean,
    /** Toggle position. */
    val checked: Boolean,
    /** FloatOrPercent: mm | % switch. */
    val unitSwitch: UnitSwitch?,
    /** Auto codec: value is the sentinel, UI shows grey "Auto". */
    val auto: Boolean,
    /** Colour: valid hex of the swatch. */
    val swatchHex: String?,
    val areas: List<AreaRow>,
    val gcodePreview: List<String>,
    val gcodeMoreLines: String?,
    /** Pick: options for the native menu / dialog (shared list instance per field), empty for other kinds. */
    val options: List<PickerOption>,
    /** Pick: id of the selected option, null for an unlisted raw value. */
    val selectedOptionId: String?,
    /** Pick: true opens the searchable sheet (`onPickerOpened`), false the native menu (`options`, `onOptionChosen`). */
    val searchable: Boolean,
    /** Number with Auto codec: the UI offers "Use default" (`onAutoCleared`) while the value is not Auto. */
    val autoCapable: Boolean,
    /**
     * AC19: the Pro badge text of an Advanced-only row that is read-only after a lapse (the row is also [enabled] false with the hint
     * "Pro; read-only after your trial"); the UI draws the badge after the label and a tap on the row calls `onProLockedTapped`. Null = normal row.
     */
    val proBadge: String? = null,
) {
    /** Which marker to draw; tap = `onMarkerTapped(id)`. */
    val marker: RowMarker get() = if (unsaved) RowMarker.Unsaved else if (fromLibrary) RowMarker.Library else RowMarker.Off
}

data class UnitSwitch(val options: List<String>, val index: Int, val enabled: Boolean)

data class AreaRow(val index: Int, val x: String, val y: String, val w: String, val d: String, val error: String?, /** "x" | "y" | "w" | "d": the one invalid cell (only it gets the error border), null without error. */ val errorCell: String?)

/** [enabled] false: greyed, not selectable, [description] is the subtitle ("Coming soon"). */
data class PickerOption(val id: String, val label: String, val description: String?, val enabled: Boolean = true)

data class PickerState(
    val rowId: String,
    val title: String,
    val options: List<PickerOption>,
    val selectedId: String?,
    /** Option of the library value (marked in the list), null for custom profiles. */
    val libraryId: String?,
    val searchable: Boolean,
    /** Text of the sheet's search field (`options` is already filtered by it). */
    val query: String,
)

data class HelpState(val title: String, val path: String, val text: String, val rangeLine: String?)

data class GcodeChip(val label: String, val insert: String)

data class InfoGroup(val title: String, val items: List<GcodeChip>)

data class GcodeEditorState(
    val title: String,
    val initialText: String,
    val revision: Int,
    val cursor: Int,
    val lineCount: String,
    val chips: List<GcodeChip>,
    val infoOpen: Boolean,
    val infoGroups: List<InfoGroup>,
    val canSave: Boolean,
)

data class SearchResult(
    val rowId: String,
    val label: String,
    /** Flat start / end pairs of the matches in [label]. */
    val matches: List<Int>,
    val path: String,
    val value: String,
    /** Two-line help excerpt for results that match by help text only. */
    val snippet: String?,
    /** Flat start / end pairs of the matches in [snippet]. */
    val snippetMatches: List<Int>,
    /** Exists only in Advanced while the editor shows Simple. */
    val advancedOnly: Boolean,
    /** Pro badge text after the Advanced tag of an Advanced-only result (AC5), null = none. */
    val proBadge: String? = null,
)

data class SearchState(
    val query: String,
    val results: List<SearchResult>,
    val count: String,
    val hint: String,
    val emptyText: String,
)
