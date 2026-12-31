package de.crysxd.pocketknife

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.compose.runtime.Composer
import androidx.compose.runtime.ExperimentalComposeRuntimeApi
import androidx.compose.runtime.tooling.ComposeStackTraceMode
import de.crysxd.pocketknife.core.AndroidPlatform
import de.crysxd.pocketknife.core.logging.Logging
import de.crysxd.pocketknife.core.logging.LogcatAntiLog
import de.crysxd.pocketknife.profiles.runEngineDeviceCheck
import de.crysxd.pocketknife.profiles.runLibraryDeviceCheck
import java.io.File

class PocketKnifeApplication : Application() {
    val graph by lazy { AppGraph(platform = AndroidPlatform(context = this)) }

    @OptIn(ExperimentalComposeRuntimeApi::class)
    override fun onCreate() {
        super.onCreate()
        // Crashes inside the Compose runtime carry the composable call stack (group keys, mapped back with the R8 mapping),
        // otherwise their stack trace only shows runtime internals.
        Composer.setDiagnosticStackTraceMode(ComposeStackTraceMode.GroupKeys)
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        // Console (logcat) only in debuggable builds; the log file (cache/logs/app.log) starts with the AppGraph.
        Logging.install(console = if (debuggable) LogcatAntiLog else null)
        // Store review AC5: debug, benchmark and local release builds never ask for a review.
        graph.reviewPrompter.debugBuild = resources.getBoolean(R.bool.pk_debug_entry)
        graph.platform // creates the AppGraph now so the log file starts with the process
        // Sentry (release builds, toggle on) and the crash / ANR files; the toggle applies at the next start.
        CrashReportingStarter.start(
            context = this,
            platform = graph.platform as AndroidPlatform,
            preferences = graph.preferences,
            releaseBuild = resources.getBoolean(R.bool.pk_crash_reporting),
        )
        // Pro (pro spec AC3, AC24): store re-check and config refresh. The first network call and the first store connection.
        graph.onAppStarted()
        // Debuggable builds only: `adb shell run-as de.crysxd.pocketknife touch files/pk_library_check` then launch; logcat tag text PK_LIBRARY_CHECK.
        if (debuggable && File(filesDir, "pk_library_check").exists()) runLibraryDeviceCheck(graph)
        if (debuggable && File(filesDir, "pk_engine_check").exists()) runEngineDeviceCheck(graph)
    }
}
