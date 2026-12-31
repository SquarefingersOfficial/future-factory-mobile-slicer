package de.crysxd.pocketknife.feature.project

/** Rename dialog (Projects AC10, Editor AC21). */
data class RenameDialogState(
    val title: String,
    val text: String,
    val saveEnabled: Boolean,
    val saveLabel: String,
    val cancelLabel: String,
)

/** Toast with optional action; UI auto-dismisses after 5 s with `onToastExpired`. [id] changes per toast. */
data class ToastState(
    val message: String,
    val actionLabel: String?,
    val id: Int,
    /** How long the UI keeps the toast up before it calls `onToastExpired` (5 s for every toast; the UI fills the toast background over this time). */
    val durationMs: Long = DEFAULT_MS,
) {
    companion object {
        const val DEFAULT_MS = 5000L
    }
}

enum class ProjectAction { Open, Rename, Duplicate, Share, Delete, Export, Select }

data class MenuItemState(
    val action: ProjectAction,
    val label: String,
    val enabled: Boolean,
    val destructive: Boolean,
)

/** Max project name length (AC10). */
const val MAX_PROJECT_NAME = 80
