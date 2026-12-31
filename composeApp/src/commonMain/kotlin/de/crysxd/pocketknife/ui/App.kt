package de.crysxd.pocketknife.ui

import de.crysxd.pocketknife.ui.theme.SystemAppearance
import de.crysxd.pocketknife.core.Appearance
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import de.crysxd.pocketknife.feature.app.AppViewModel
import de.crysxd.pocketknife.feature.app.Screen
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.incoming.IncomingContentRouter
import de.crysxd.pocketknife.feature.print.PrintSheetViewModel
import de.crysxd.pocketknife.feature.pro.PaywallViewModel
import de.crysxd.pocketknife.ui.pro.PaywallHost
import de.crysxd.pocketknife.feature.settings.AppSettingsViewModel
import de.crysxd.pocketknife.ui.appsettings.AppSettingsHost
import de.crysxd.pocketknife.feature.profileimport.ProfileImportViewModel
import de.crysxd.pocketknife.feature.project.ProjectsViewModel
import de.crysxd.pocketknife.ui.print.PrintHost
import de.crysxd.pocketknife.ui.profileimport.ProfileImportHost
import de.crysxd.pocketknife.ui.editor.EditorScreen
import de.crysxd.pocketknife.ui.projects.ProjectsScreen
import de.crysxd.pocketknife.ui.theme.PocketKnifeTheme
import de.crysxd.pocketknife.ui.theme.currentWindowLayout
import kotlinx.coroutines.flow.StateFlow

/**
 * Navigation is Kotlin state ([AppViewModel]); this only renders the top screen.
 * [editor] is non-null exactly while the editor is on top (created/closed by the host).
 */
@Composable
fun App(
    app: AppViewModel,
    projects: ProjectsViewModel,
    editor: StateFlow<EditorViewModel?>,
    incoming: IncomingContentRouter,
    profileImport: ProfileImportViewModel,
    printSheet: PrintSheetViewModel,
    paywall: PaywallViewModel,
    settings: StateFlow<AppSettingsViewModel?>,
) {
    val appState by app.state.collectAsState()
    val dark = when (appState.appearance) {
        Appearance.System -> isSystemInDarkTheme()
        Appearance.Light -> false
        Appearance.Dark -> true
    }
    SystemAppearance(appearance = appState.appearance, dark = dark)
    LaunchedEffect(dark) { app.onAppearanceResolved(dark) }
    PocketKnifeTheme(dark = dark) {
        val projectsState by projects.state.collectAsState()
        val editorViewModel by editor.collectAsState()

        // One-shot navigation from the Projects screen (spec: ProjectsState.openEditor).
        LaunchedEffect(projectsState.openEditor?.counter) {
            val event = projectsState.openEditor ?: return@LaunchedEffect
            if (event.projectId == null) app.onNewProject() else app.onOpenProject(event.projectId!!)
            projects.onEditorOpened()
        }

        // One-shot navigation from the Projects gear (ProjectsState.openSettings).
        LaunchedEffect(projectsState.openSettings) {
            if (projectsState.openSettings > 0) {
                app.onOpenSettings()
                projects.onSettingsOpened()
            }
        }
        val settingsViewModel by settings.collectAsState()

        // Projects always underneath. The editor is composed (hidden) as soon as it exists so it can load, and
        // slides in only once its state says `loaded`; on close it slides out and is dropped afterwards.
        var lastEditor by remember { mutableStateOf<EditorViewModel?>(null) }
        editorViewModel?.let { lastEditor = it }
        val editorOnTop = appState.top is Screen.Editor
        val loaded = editorViewModel?.let { it.state.collectAsState().value.loaded } ?: false
        val progress by animateFloatAsState(
            targetValue = if (editorOnTop && loaded) 1f else 0f,
            animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
            label = "editor",
        )
        LaunchedEffect(progress, editorOnTop) {
            if (progress == 0f && !editorOnTop) lastEditor = null
        }

        // App settings: same push as the editor on phone (Projects parallax + dim), scrim/panel fade + scale on tablet.
        // The last view model is kept after it goes null so the exit can play; dropped once progress is back at 0.
        var lastSettings by remember { mutableStateOf<AppSettingsViewModel?>(null) }
        settingsViewModel?.let { lastSettings = it }
        val settingsOnTop = settingsViewModel != null
        val settingsProgress by animateFloatAsState(
            targetValue = if (settingsOnTop) 1f else 0f,
            // A file handed to the app replaces settings by the editor: drop settings at once, no exit.
            animationSpec = if (editorOnTop) snap() else tween(durationMillis = 320, easing = FastOutSlowInEasing),
            label = "settings",
        )
        LaunchedEffect(settingsProgress, settingsOnTop) {
            if (settingsProgress == 0f && !settingsOnTop) lastSettings = null
        }
        val tablet = currentWindowLayout() != de.crysxd.pocketknife.core.WindowLayout.Compact
        val pushProgress = if (tablet) progress else maxOf(progress, settingsProgress)

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val widthPx = constraints.maxWidth.toFloat()
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationX = -widthPx * 0.25f * pushProgress; alpha = 1f - 0.4f * pushProgress },
            ) {
                ProjectsScreen(state = projectsState, viewModel = projects, openingId = appState.openingProjectId)
            }
            lastEditor?.let { vm ->
                val editorState by vm.state.collectAsState()
                // The slide-in started: the canvas fades in now, not while it loads hidden.
                val shown = editorOnTop && loaded && progress > 0f
                LaunchedEffect(vm, shown) { if (shown) vm.onEditorShown() }
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = widthPx * (1f - progress)
                            alpha = if (progress > 0f) 1f else 0f
                        },
                ) {
                    EditorScreen(state = editorState, viewModel = vm)
                }
            }
            lastSettings?.let { vm ->
                val settingsState by vm.state.collectAsState()
                AppSettingsHost(
                    state = settingsState,
                    viewModel = vm,
                    progress = settingsProgress,
                    active = settingsOnTop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            val importState by profileImport.state.collectAsState()
            ProfileImportHost(state = importState, viewModel = profileImport, modifier = Modifier.fillMaxSize())
            val printState by printSheet.state.collectAsState()
            PrintHost(state = printState, viewModel = printSheet, modifier = Modifier.fillMaxSize())
            IncomingOverlay(incoming = incoming, modifier = Modifier.fillMaxSize())
            // The paywall (Pro gates, App settings) is above every screen and every other sheet.
            val paywallState by paywall.state.collectAsState()
            PaywallHost(state = paywallState, viewModel = paywall, modifier = Modifier.fillMaxSize())
        }
    }
}
