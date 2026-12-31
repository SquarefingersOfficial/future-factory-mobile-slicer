package de.crysxd.pocketknife

import android.content.Intent
import android.content.res.Configuration
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.crysxd.pocketknife.core.Appearance
import de.crysxd.pocketknife.core.WindowLayout
import de.crysxd.pocketknife.core.crash.DebugCrash
import de.crysxd.pocketknife.settings.demo.DemoEditorViewModel
import de.crysxd.pocketknife.ui.App
import de.crysxd.pocketknife.ui.editor.KeyShortcuts
import de.crysxd.pocketknife.ui.theme.applySystemBars
import de.crysxd.pocketknife.ui.settings.DemoEditorScreen
import io.github.aakira.napier.Napier

class MainActivity : ComponentActivity() {

    private companion object {
        const val TAG = "MainActivity"
    }

    private val graph get() = (application as PocketKnifeApplication).graph
    private val host by lazy {
        ViewModelProvider(this, viewModelFactory { initializer { AppHost(graph) } })[AppHost::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Bar icons right from the first frame; the Compose root follows changes (SystemAppearance).
        applySystemBars(
            dark = when (graph.appearance.appearance.value) {
                Appearance.System -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                Appearance.Light -> false
                Appearance.Dark -> true
            },
        )
        super.onCreate(savedInstanceState)
        // The activity is not recreated by rotation / fold / resize (manifest configChanges, tablet-layout AC3); state lives in the
        // AppHost / editor view models anyway.
        Napier.i(tag = TAG, message = "MainActivity created (restored=${savedInstanceState != null}, action=${intent?.action})")
        applyOrientationPolicy()
        if (savedInstanceState == null) debugCrash()
        val demo = demoEditor()
        if (demo == null && savedInstanceState == null) applyDebugCommands()
        // Only a fresh launch handles its intent; after rotation (savedInstanceState) or a relaunch from recents it was handled already.
        if (demo == null && savedInstanceState == null) handleIncoming(intent)
        setContent {
            if (demo != null) DemoEditorScreen(viewModel = demo) else App(app = host.app, projects = host.projects, editor = host.editor, incoming = host.incoming, profileImport = host.profileImport, printSheet = host.printSheet, paywall = host.paywall, settings = host.settings)
        }
    }

    /** Keyboard shortcuts of the editor come first (mac spec AC14), also while the canvas' WebView has the focus. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        KeyShortcuts.dispatch(event = event, focused = currentFocus) || super.dispatchKeyEvent(event)

    /** Fold / unfold, rotation, window resize and the light / dark change arrive here instead of recreating the activity; Compose reads the new configuration itself. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyOrientationPolicy()
    }

    /**
     * Tablet-layout AC5: phones and folded cover screens (smallest width < 600 dp) stay portrait, tablets and unfolded inner screens
     * rotate. Evaluated at launch and on every configuration change (the request goes stale on a fold).
     */
    private fun applyOrientationPolicy() {
        val smallest = resources.configuration.smallestScreenWidthDp
        val wanted =
            if (smallest >= WindowLayout.MEDIUM_MIN_WIDTH) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        Napier.i(tag = TAG, message = "Orientation policy: smallestWidth=${smallest}dp, requestedOrientation=$wanted (was $requestedOrientation)")
        requestedOrientation = wanted
    }

    /** launchMode singleTask: a file opened while the app runs reaches the one existing activity (one editor). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Napier.i(tag = TAG, message = "onNewIntent(action=${intent.action})")
        setIntent(intent)
        handleIncoming(intent)
    }

    /** ACTION_VIEW (data) or ACTION_SEND (EXTRA_STREAM) with a content: or file: URI; shared code copies it and routes it. */
    private fun handleIncoming(intent: Intent?) {
        intent ?: return
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_VIEW -> {
                // AC13: several files opened together arrive as clip data.
                val clip = intent.clipData
                val fromClip = if (clip != null) (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } else emptyList()
                fromClip.ifEmpty { listOfNotNull(intent.data) }
            }
            Intent.ACTION_SEND -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM),
            )
            Intent.ACTION_SEND_MULTIPLE ->
                (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)).orEmpty()
            else -> emptyList()
        }.filter { it.scheme == "content" || it.scheme == "file" }.distinct()
        if (uris.isEmpty()) return
        Napier.i(tag = TAG, message = "Incoming ${intent.action}: ${uris.size} files (${uris.map { it.scheme }.distinct().joinToString()}), mime ${intent.type}")
        uris.forEach { host.onIncomingUri(resolver = contentResolver, uri = it, mimeType = intent.type) }
        // Consumed: a later recreation of the activity must not see it again.
        intent.action = null
        intent.data = null
    }

    /**
     * Debug and benchmark builds only (R.bool.pk_debug_entry): `adb shell am start -n de.crysxd.pocketknife/.MainActivity --es pk_debug settingsDemo,editorMode:advanced`
     * opens the demo settings editor (same commands as PK_DEBUG on iOS, see DemoEditorViewModel).
     */
    private fun demoEditor(): DemoEditorViewModel? {
        val debuggable = resources.getBoolean(R.bool.pk_debug_entry)
        val commands = intent?.getStringExtra("pk_debug")
        if (!debuggable || !DemoEditorViewModel.isDemoRequest(commands)) return null
        val factory = viewModelFactory { initializer { ViewModelHolder(DemoEditorViewModel.fromCommands(commands)!!) } }
        return ViewModelProvider(this, factory)["settingsDemo", ViewModelHolder::class.java].viewModel as DemoEditorViewModel
    }

    /**
     * Crash reporting check, only where R.bool.pk_debug_entry is true (debug, benchmark, `-PpkLocalRelease` release):
     * `adb shell am start -n de.crysxd.pocketknife/.MainActivity --es pk_crash kotlin|native` crashes the app 2 s after launch.
     */
    private fun debugCrash() {
        if (!resources.getBoolean(R.bool.pk_debug_entry)) return
        val kind = intent?.getStringExtra("pk_crash") ?: return
        Napier.w(tag = TAG, message = "Crash test requested: $kind")
        Handler(Looper.getMainLooper()).postDelayed({ DebugCrash.trigger(kind = kind, platform = graph.platform) }, 2000)
    }

    /** Debug builds: `--es pk_debug newProject,wait:2500,import:file:///...,filamentsOpen` drives the editor like PK_DEBUG on iOS. */
    private fun applyDebugCommands() {
        if (!resources.getBoolean(R.bool.pk_debug_entry)) return
        val commands = intent?.getStringExtra("pk_debug") ?: return
        host.debugCommands = commands
        // OctoApp fakes first: the paywall debug command reads the cross-app tier at once.
        de.crysxd.pocketknife.feature.print.applyOctoAppDebug(bridge = graph.platform.octoApp, debug = commands)
        graph.applyProDebug(commands)
        if (commands.contains("newProject")) host.projects.onNewProjectClicked()
    }

    override fun onResume() {
        super.onResume()
        (graph.platform as de.crysxd.pocketknife.core.AndroidPlatform).activityHolder.set(this)
    }

    override fun onPause() {
        super.onPause()
        (graph.platform as de.crysxd.pocketknife.core.AndroidPlatform).activityHolder.clear(this)
    }

    override fun onStart() {
        super.onStart()
        Napier.i(tag = TAG, message = "App in the foreground")
        host.editor.value?.onAppForegrounded()
        host.printSheet.onAppForegrounded()
        host.projects.onAppForegrounded()
        graph.onAppForegrounded()
    }

    override fun onStop() {
        super.onStop()
        Napier.i(tag = TAG, message = "App in the background (configuration change=$isChangingConfigurations)")
        if (!isChangingConfigurations) {
            host.editor.value?.onAppBackgrounded()
            host.printSheet.onAppBackgrounded()
            host.projects.onAppBackgrounded()
            graph.onAppBackgrounded()
        }
    }
}
