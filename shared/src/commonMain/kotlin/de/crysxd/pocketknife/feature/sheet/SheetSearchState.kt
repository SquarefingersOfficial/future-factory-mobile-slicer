package de.crysxd.pocketknife.feature.sheet

/**
 * Render-ready search field at the top of an editor sheet list (filaments.md AC1b): the query the UI shows (edits go to `onSheetSearchChanged`),
 * the placeholder, and [noResults] (non-null while the query hides every row) with the "Clear search" button (`onSheetSearchChanged("")`).
 */
data class SheetSearchState(
    val query: String,
    val placeholder: String,
    val noResults: String?,
    val clearLabel: String,
    /** Round X next to the field while the keyboard is up: hides the keyboard, the query stays (accessibility label). */
    val hideKeyboardLabel: String,
)
