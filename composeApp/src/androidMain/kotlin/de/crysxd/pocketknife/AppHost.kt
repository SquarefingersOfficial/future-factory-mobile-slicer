package de.crysxd.pocketknife

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.viewModelScope
import de.crysxd.pocketknife.feature.incoming.IncomingClassifier
import io.github.aakira.napier.Napier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import de.crysxd.pocketknife.feature.app.Screen
import de.crysxd.pocketknife.core.runDebugCommands
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Survives configuration changes. Owns navigation + Projects view models and creates/closes the editor view model
 * while the editor is on top of the stack (a fresh editor per open).
 */
class AppHost(private val graph: AppGraph) : androidx.lifecycle.ViewModel() {
    val app = graph.appViewModel()
    val projects = graph.projectsViewModel()

    private val mutableEditor = MutableStateFlow<EditorViewModel?>(null)
    val editor: StateFlow<EditorViewModel?> = mutableEditor

    private val mutableSettings = MutableStateFlow<de.crysxd.pocketknife.feature.settings.AppSettingsViewModel?>(null)

    /** App settings: created when it is on top of the stack, closed when it leaves. */
    val settings: StateFlow<de.crysxd.pocketknife.feature.settings.AppSettingsViewModel?> = mutableSettings

    /** Debug builds: `--es pk_debug` commands for the next editor (core/DebugAutomation.kt, same as PK_DEBUG on iOS); consumed once. */
    var debugCommands: String? = null

    /** Files the OS hands to the app (shared router, bound to this host's view models). */
    val incoming = graph.incoming

    /** The profile import flow (process singleton of the graph, shown above everything). */
    val profileImport = graph.profileImport

    /** The Print sheet and OctoApp hand-off (process singleton of the graph, shown above the editor). */
    val printSheet = graph.printSheet

    /** The paywall sheet (process singleton of the graph, shown above everything). */
    val paywall = graph.paywall

    init {
        incoming.bind(app = app, projects = projects)
        viewModelScope.launch {
            app.state.collect { state ->
                val top = state.top
                val current = mutableEditor.value
                val settingsCurrent = mutableSettings.value
                if (top is Screen.Settings && settingsCurrent == null) {
                    mutableSettings.value = graph.appSettingsViewModel(onClose = app::onSettingsClosed)
                } else if (top !is Screen.Settings && settingsCurrent != null) {
                    mutableSettings.value = null
                    settingsCurrent.close()
                }
                if (top is Screen.Editor && current == null) {
                    mutableEditor.value = graph.editorViewModel(projectId = top.projectId, onClose = app::onEditorClosed, onLoaded = app::onEditorLoaded, onOpenSettings = app::onOpenSettingsFromEditor).also { vm ->
                        debugCommands?.let { vm.runDebugCommands(it) }
                        debugCommands = null
                        incoming.bindEditor(vm)
                    }
                } else if (top !is Screen.Editor && current != null) {
                    mutableEditor.value = null
                    incoming.bindEditor(null)
                    current.close()
                }
            }
        }
    }

    /**
     * An ACTION_VIEW / ACTION_SEND content or file URI: resolves the display name off the main thread, then hands it to the router,
     * which copies it into app storage.
     */
    fun onIncomingUri(resolver: ContentResolver, uri: Uri, mimeType: String?) {
        viewModelScope.launch {
            val name = withContext(Dispatchers.IO) { displayName(resolver, uri) }
            Napier.i(tag = "AppHost", message = "Incoming file resolved: $name")
            incoming.onFileOffered(source = uri.toString(), displayName = IncomingClassifier.withMimeExtension(displayName = name, mimeType = mimeType))
        }
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String {
        val fromProvider = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.onFailure { Napier.w(tag = "AppHost", message = "Reading the display name of an incoming file failed", throwable = it) }.getOrNull()
        return fromProvider?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment.orEmpty().ifBlank { "file" }
    }

    override fun onCleared() {
        mutableEditor.value?.close()
        mutableSettings.value?.close()
        projects.close()
        app.close()
    }
}
