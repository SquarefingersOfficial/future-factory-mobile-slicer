package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.core.BlockingLoaderState
import de.crysxd.pocketknife.feature.editor.DialogState
import de.crysxd.pocketknife.feature.editor.ShareState
import de.crysxd.pocketknife.feature.pro.SaleBannerState

/** Render-ready Projects screen (projects spec). Colors 0xAARRGGBB. */
data class ProjectsState(
    val title: String,
    val searchQuery: String,
    val searchPlaceholder: String,
    val searchVisible: Boolean,
    val countLabel: String,
    val sortLabel: String,
    val sortVisible: Boolean,
    val cards: List<ProjectCardState>,
    /** Null while cards are shown (or the list is still loading). */
    val emptyTitle: String?,
    val emptyMessage: String?,
    val openFileLabel: String,
    val newProjectLabel: String,
    val blockingLoader: BlockingLoaderState?,
    /** UI shows the system picker (STL + 3MF, single) → onFilePicked / onFilePickCancelled. */
    val filePicker: Boolean,
    /** Zip-picker AC1: the ZIP picker sheet, null = closed. Import -> onZipImportClicked, dismiss -> onZipPickerDismissed. */
    val zipPicker: ZipPickerState? = null,
    /** UI shows the system share sheet → onShareDismissed. */
    val share: ShareState?,
    val renameDialog: RenameDialogState?,
    /** Undo toast after delete. */
    val toast: ToastState?,
    val dialog: DialogState?,
    /** The system stopped the app mid-slice (stopped-while-slicing spec AC3). Buttons: onStoppedDialogOpenClicked / onStoppedDialogDismissed. */
    val stoppedDialog: StoppedWhileSlicingDialog? = null,
    /** One-shot navigation: UI forwards to AppViewModel, then calls onEditorOpened. */
    val openEditor: OpenEditorEvent?,
    /** One-shot navigation: changes when the gear was tapped; the UI forwards to AppViewModel.onOpenSettings (App settings AC1). */
    val openSettings: Int,
    /** Label of the gear button (Projects header). */
    val settingsLabel: String,
    /** Gear glyph as SVG path data (24 x 24, stroke). */
    val settingsIconPath: String,
    /** AC28: the sale card above the projects (Free and Trial only); X = onSaleBannerDismissed, tap = onSaleBannerClicked. Null = none. */
    val saleBanner: SaleBannerState? = null,
    /** The "Select" button next to the sort toggle, null = hidden (projects spec AC27). */
    val selectLabel: String? = null,
    /** Non-null while selecting (AC28). Card taps still go to onCardClicked. */
    val selection: ProjectSelectionState? = null,
    /** AC29: the confirm dialog, null = closed. */
    val confirmDelete: ConfirmDeleteState? = null,
    /** Store review AC7: one-shot, the UI calls the store's review API once and answers onReviewRequestHandled. */
    val requestReview: Boolean = false,
)

data class ProjectSelectionState(
    val cancelLabel: String,
    /** "Select all" / "Deselect all"; shown in place of the count. */
    val selectAllLabel: String,
    val deleteLabel: String,
    val deleteEnabled: Boolean,
)

data class ConfirmDeleteState(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val cancelLabel: String,
)

data class StoppedWhileSlicingDialog(
    val title: String,
    val message: String,
    val openLabel: String,
    val okLabel: String,
)

data class OpenEditorEvent(
    /** Null = new, unsaved project. */
    val projectId: String?,
    val counter: Int,
)

data class ProjectCardState(
    val id: String,
    val name: String,
    val date: String,
    val meta: String,
    val filamentColors: List<Long>,
    /** Absolute, resolved at runtime (never persisted). Null = placeholder bed. */
    val thumbnailPath: String?,
    /** Changes when the thumbnail file was rewritten (the path stays the same): reload the picture. */
    val thumbnailVersion: Int,
    val openEnabled: Boolean,
    val menuAccessibilityLabel: String,
    val menu: List<MenuItemState>,
    /** Ticked state while selecting; null = not selecting (no checkbox). */
    val selected: Boolean? = null,
)
