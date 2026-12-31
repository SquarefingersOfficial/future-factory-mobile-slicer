package de.crysxd.pocketknife.feature.incoming

import de.crysxd.pocketknife.feature.app.AppViewModel
import de.crysxd.pocketknife.feature.editor.EditorCommands
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.project.ProjectsViewModel
import io.github.aakira.napier.Napier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** What the router drives. Paths are absolute. [onFinished] runs once the import ended, successfully or not. */
interface IncomingTargets {
    /** A project is open in the editor. */
    val editorOpen: Boolean

    /** The open project is loaded and takes models. */
    val editorReady: Boolean

    /** Files may be dropped on what is on screen now: not while a workspace (paint, lay on face), sheet or dialog of the editor is open. */
    val acceptsDrop: Boolean

    /** Closes the editor if open, then creates a project named after the file. False when the editor would not close. */
    suspend fun openNewProject(path: String, displayName: String, onFinished: () -> Unit): Boolean

    /** Adds the model to the plate of the open project (same as the editor "+"). False when there is no editor. */
    fun addToOpenProject(path: String, displayName: String, onFinished: () -> Unit): Boolean
}

/** The real targets: the Projects "Open file" import and the editor "+" import, unchanged. */
class ViewModelIncomingTargets(
    private val app: AppViewModel,
    private val projects: ProjectsViewModel,
) : IncomingTargets {
    var editor: EditorViewModel? = null

    override val editorOpen: Boolean get() = app.state.value.editorOpen

    override val editorReady: Boolean get() = editor != null && app.state.value.let { it.editorOpen && it.editorLoaded }

    override val acceptsDrop: Boolean
        get() {
            if (!editorOpen) return true
            val screen = editor?.state?.value ?: return false
            return editorReady && screen.paint == null && screen.layOnFace == null && !EditorCommands.covered(screen)
        }

    override suspend fun openNewProject(path: String, displayName: String, onFinished: () -> Unit): Boolean {
        if (editorOpen) {
            // The normal back path: a slice is cancelled, the plate saved, the thumbnail taken.
            val current = editor ?: run {
                Napier.w(tag = TAG, message = "Open editor has no view model bound, cannot start a new project")
                return false
            }
            if (current.state.value.preview != null) current.onBackClicked()
            current.onBackClicked()
            withTimeoutOrNull(CLOSE_TIMEOUT_MS) { app.state.first { !it.editorOpen } } ?: run {
                Napier.w(tag = TAG, message = "Editor did not close within ${CLOSE_TIMEOUT_MS} ms, incoming file not opened")
                return false
            }
        }
        projects.onFilePicked(source = path, fileName = displayName, onFinished = onFinished)
        return true
    }

    override fun addToOpenProject(path: String, displayName: String, onFinished: () -> Unit): Boolean {
        val current = editor ?: return false
        current.onCancelClicked()
        current.onFilePicked(source = path, fileName = displayName, onFinished = onFinished)
        return true
    }

    private companion object {
        const val TAG = "IncomingTargets"
        const val CLOSE_TIMEOUT_MS = 15_000L
    }
}
