package de.crysxd.pocketknife.feature.sheet

/**
 * Render-ready empty state shared by the editor's Printer, Filaments and Settings sheets: title, optional message, a primary button
 * (always "add", intent `onAddClicked`) and a secondary text button ("Import from Orca", `onImportHelpClicked`, the import help screen).
 */
data class SheetEmptyState(
    val title: String,
    val message: String?,
    val primaryLabel: String,
    val secondaryLabel: String,
)
