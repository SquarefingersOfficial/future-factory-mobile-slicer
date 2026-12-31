package de.crysxd.pocketknife.feature.profileimport

import de.crysxd.pocketknife.core.Strings

/** Which screen of the import flow shows. [Closed] = nothing is presented. */
enum class ImportPhase { Closed, Help, Reading, Choosing, Importing, Done, Failed }

/** AC5: Keep both / Replace for a row whose name is taken by a user profile. */
data class ImportConflictState(
    val keepLabel: String,
    val replaceLabel: String,
    val replaceSelected: Boolean,
    /** "Adds “Name (2)”" / "Overwrites your filament". */
    val note: String,
)

data class ImportRowState(
    val id: String,
    val title: String,
    /** "0.4 mm nozzle · 350 × 350 mm"; empty for skipped rows. */
    val detail: String,
    /** "Based on X" (library parent), null for a custom root. */
    val basedOn: String?,
    val checked: Boolean,
    val enabled: Boolean,
    /** "Already imported" (AC12), "Already added" (AC11) or the skip warning (AC3); null for importable rows. */
    val statusText: String?,
    /** True for the AC3 warning rows. */
    val warning: Boolean,
    val conflict: ImportConflictState?,
)

data class ImportGroupState(
    val title: String,
    val rows: List<ImportRowState>,
)

/** AC4: dropped settings, shown only when there are some. */
data class ImportSkippedState(
    val title: String,
    val keys: List<String>,
    val expanded: Boolean,
)

data class ImportHelpStep(val title: String, val detail: String)

/** The help screen; static text, but state so the UIs hold no strings. */
data class ImportHelpState(
    val title: String,
    val intro: String,
    val steps: List<ImportHelpStep>,
    val bambuNote: String,
    val chooseFileLabel: String,
    val closeLabel: String,
)

/** Everything the import screens render. Render-ready: both UIs only draw it and forward intents. */
data class ProfileImportState(
    val phase: ImportPhase,
    /**
     * The page stack since the flow opened, oldest first; the last one is [phase]'s page (Choosing and Importing are one page). iOS binds its
     * NavigationStack path to it (pushes only, no back: Kotlin moves between pages), Android slides to the last one. Kept while closing.
     */
    val pages: List<ImportPage>,
    /** UI shows the system file picker while true; answers `onFilePicked` / `onFilePickCancelled`. */
    val filePicker: Boolean,
    val title: String,
    val fileName: String,
    /** "Reading presets…" while reading, then "7 presets". */
    val fileSubtitle: String,
    val groups: List<ImportGroupState>,
    val skipped: ImportSkippedState?,
    val importCount: Int,
    val importLabel: String,
    val importEnabled: Boolean,
    val cancelLabel: String,
    /** False while importing. */
    val cancelEnabled: Boolean,
    val doneTitle: String,
    val doneMessage: String,
    val doneLabel: String,
    val errorTitle: String,
    val errorMessage: String,
    val okLabel: String,
    val howToExportLabel: String,
    val help: ImportHelpState,
) {
    /** True while any import screen is presented (not the bare file picker). */
    val visible: Boolean get() = phase != ImportPhase.Closed

    /** Choosing and Importing show the list (Importing dimmed, button with a spinner). */
    val showsList: Boolean get() = phase == ImportPhase.Choosing || phase == ImportPhase.Importing

    val busy: Boolean get() = phase == ImportPhase.Importing

    companion object {
        val defaultHelp = ImportHelpState(
            title = Strings.ProfileImport.HELP_TITLE,
            intro = Strings.ProfileImport.HELP_INTRO,
            steps = listOf(
                ImportHelpStep(Strings.ProfileImport.HELP_STEP_1, Strings.ProfileImport.HELP_STEP_1_DETAIL),
                ImportHelpStep(Strings.ProfileImport.HELP_STEP_2, Strings.ProfileImport.HELP_STEP_2_DETAIL),
                ImportHelpStep(Strings.ProfileImport.HELP_STEP_3, Strings.ProfileImport.HELP_STEP_3_DETAIL),
                ImportHelpStep(Strings.ProfileImport.HELP_STEP_4, Strings.ProfileImport.HELP_STEP_4_DETAIL),
            ),
            bambuNote = Strings.ProfileImport.HELP_BAMBU,
            chooseFileLabel = Strings.ProfileImport.CHOOSE_FILE,
            closeLabel = Strings.ProfileImport.CLOSE,
        )

        val initial = ProfileImportState(
            phase = ImportPhase.Closed,
            pages = emptyList(),
            filePicker = false,
            title = Strings.ProfileImport.TITLE,
            fileName = "",
            fileSubtitle = "",
            groups = emptyList(),
            skipped = null,
            importCount = 0,
            importLabel = Strings.ProfileImport.importButton(0),
            importEnabled = false,
            cancelLabel = Strings.CANCEL,
            cancelEnabled = true,
            doneTitle = "",
            doneMessage = "",
            doneLabel = Strings.ProfileImport.DONE,
            errorTitle = "",
            errorMessage = "",
            okLabel = Strings.ProfileImport.OK,
            howToExportLabel = Strings.ProfileImport.HOW_TO_EXPORT,
            help = defaultHelp,
        )
    }
}

/** One page of the import flow's stack: [index] = position (stable id), [title] = its navigation title. */
data class ImportPage(val index: Int, val phase: ImportPhase, val title: String)
