package de.crysxd.pocketknife.feature.app

import de.crysxd.pocketknife.core.Appearance
import de.crysxd.pocketknife.core.AppearanceSetting
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.core.ViewModel
import io.github.aakira.napier.Napier
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Projects : Screen

    /** [projectId] null = new, unsaved project. */
    data class Editor(val projectId: String?) : Screen

    /** App settings, opened from the Projects gear; sits on top of Projects. */
    data object Settings : Screen
}

data class AppState(
    val stack: List<Screen>,
    val editorLoaded: Boolean = false,
    /** Dark mode AC3: the root of both UIs applies it to everything on screen. */
    val appearance: Appearance = Appearance.System,
) {
    val top: Screen get() = stack.last()

    /** Swift-friendly view of [top] (sealed types are awkward in Swift). */
    val editorOpen: Boolean get() = top is Screen.Editor

    /** Swift-friendly: App settings is on top (phone: full screen, tablet: centered panel over Projects). */
    val settingsOpen: Boolean get() = top is Screen.Settings

    /** Null = new, unsaved project (or the editor is not open). */
    val editorProjectId: String? get() = (top as? Screen.Editor)?.projectId

    /** The project whose editor is still loading (its card shows a spinner); null for none / a new project. */
    val openingProjectId: String? get() = if (editorLoaded) null else editorProjectId
}

/** Navigation, owned by Kotlin and rendered by both UIs (spec projects.md AC1, AC17). */
class AppViewModel(
    private val appearance: AppearanceSetting = AppearanceSetting(InMemoryPreferences()),
) : ViewModel() {
    private val mutableState = MutableStateFlow(AppState(stack = listOf(Screen.Projects), appearance = appearance.appearance.value))
    val state: StateFlow<AppState> = mutableState

    init {
        scope.launch { appearance.appearance.collect { mutableState.value = mutableState.value.copy(appearance = it) } }
    }

    /** The UI root resolved the appearance (it follows the phone with System), at start and on every change. */
    fun onAppearanceResolved(dark: Boolean) {
        Napier.i(tag = TAG, message = "onAppearanceResolved(dark=$dark)")
        appearance.resolve(dark)
    }

    fun onOpenProject(id: String) {
        Napier.i(tag = TAG, message = "onOpenProject(id=$id)")
        push(Screen.Editor(projectId = id))
    }

    fun onNewProject() {
        Napier.i(tag = TAG, message = "onNewProject")
        push(Screen.Editor(projectId = null))
    }

    fun onOpenSettings() {
        Napier.i(tag = TAG, message = "onOpenSettings")
        val stack = mutableState.value.stack
        if (stack.last() == Screen.Projects) mutableState.value = mutableState.value.copy(stack = stack + Screen.Settings, editorLoaded = false)
    }

    /**
     * Multi-color AC20 ("Open App settings" of the can't slice sheet): closes the editor, then opens App settings over Projects once the
     * editor's pop has finished (a navigation change in the same update as the pop gets lost on iOS).
     */
    fun onOpenSettingsFromEditor() {
        Napier.i(tag = TAG, message = "onOpenSettingsFromEditor")
        onEditorClosed()
        scope.launch {
            delay(SETTINGS_AFTER_EDITOR_MS)
            onOpenSettings()
        }
    }

    fun onSettingsClosed() {
        Napier.i(tag = TAG, message = "onSettingsClosed")
        val stack = mutableState.value.stack
        if (stack.last() is Screen.Settings) mutableState.value = mutableState.value.copy(stack = stack.dropLast(1), editorLoaded = false)
    }

    fun onEditorClosed() {
        Napier.i(tag = TAG, message = "onEditorClosed")
        val stack = mutableState.value.stack
        if (stack.size > 1) mutableState.value = mutableState.value.copy(stack = stack.dropLast(1), editorLoaded = false)
    }

    /** The editor on top finished loading (hosts slide it in now). */
    fun onEditorLoaded() {
        Napier.i(tag = TAG, message = "onEditorLoaded")
        val state = mutableState.value
        if (state.top is Screen.Editor) mutableState.value = state.copy(editorLoaded = true)
    }

    private fun push(screen: Screen) {
        // A file handed to the app while App settings is open replaces settings by the editor.
        val stack = mutableState.value.stack.filter { it !is Screen.Settings }
        if (stack.last() is Screen.Editor) return
        mutableState.value = mutableState.value.copy(stack = stack + screen, editorLoaded = false)
    }

    private companion object {
        const val TAG = "AppViewModel"
        const val SETTINGS_AFTER_EDITOR_MS = 600L
    }
}
