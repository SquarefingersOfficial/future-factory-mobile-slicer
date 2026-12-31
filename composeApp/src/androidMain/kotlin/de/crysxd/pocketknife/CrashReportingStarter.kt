package de.crysxd.pocketknife

import android.content.Context
import de.crysxd.pocketknife.core.AndroidPlatform
import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.core.crash.AnrDetector
import de.crysxd.pocketknife.core.crash.BreadcrumbAntiLog
import de.crysxd.pocketknife.core.crash.BreadcrumbSink
import de.crysxd.pocketknife.core.crash.CrashDetector
import de.crysxd.pocketknife.core.crash.CrashRecorder
import de.crysxd.pocketknife.core.crash.CrashReporting
import de.crysxd.pocketknife.core.crash.SentryDsn
import de.crysxd.pocketknife.core.crash.CrashReportingPlan
import de.crysxd.pocketknife.engine.EngineLog
import io.github.aakira.napier.Napier
import io.sentry.Breadcrumb
import io.sentry.Sentry
import io.sentry.SentryLevel
import io.sentry.android.core.SentryAndroid

/**
 * Crash reporting on Android. Order matters: Sentry first (installs its uncaught exception handler and the NDK signal handler), then
 * [CrashDetector] on top (writes `last-crash.txt`, chains to Sentry's handler, which chains to the system default).
 */
internal object CrashReportingStarter {
    private const val TAG = "CrashReporting"

    /** Releasing, toggle on: Sentry starts. [releaseBuild] = `R.bool.pk_crash_reporting` (release build type only). */
    fun start(context: Context, platform: AndroidPlatform, preferences: Preferences, releaseBuild: Boolean) {
        val plan = CrashReporting.plan(
            releaseBuild = releaseBuild,
            enabled = preferences.crashReporting,
            dsn = SentryDsn.ANDROID,
            appVersion = platform.appVersion,
            engineVersion = { platform.nativeBridge.version },
        )
        if (plan != null) startSentry(context, plan)
        Napier.i(tag = TAG, message = if (plan != null) "Sentry started (${plan.releaseName})" else "Sentry off (release build=$releaseBuild, toggle=${preferences.crashReporting})")

        val recorder = CrashRecorder(
            filesDir = platform.filesDir,
            appVersion = platform.appVersion,
            platformName = platform.name,
            engineVersion = { platform.nativeBridge.version },
        )
        CrashDetector.install(recorder)
        AnrDetector.checkLastExit(context = context, recorder = recorder)
    }

    private fun startSentry(context: Context, plan: CrashReportingPlan) {
        SentryAndroid.init(context) { options ->
            options.dsn = plan.dsn
            options.release = plan.releaseName
            options.environment = plan.environment
            options.isSendDefaultPii = false
            options.isEnableAutoSessionTracking = false
            options.isEnableNdk = true
            // SDK diagnostics (logcat tag Sentry) only in local verification builds, where the debug entry is on (never in a shipping release).
            options.isDebug = context.resources.getBoolean(R.bool.pk_debug_entry)
            options.setBeforeBreadcrumb { breadcrumb, _ ->
                breadcrumb.message = breadcrumb.message?.let(EngineLog::sanitize)
                breadcrumb
            }
        }
        Napier.base(
            BreadcrumbAntiLog(
                object : BreadcrumbSink {
                    override fun add(level: String, category: String, message: String) {
                        Sentry.addBreadcrumb(
                            Breadcrumb().also {
                                it.category = category
                                it.message = message.ifEmpty { null }
                                it.level = when (level) {
                                    "error" -> SentryLevel.ERROR
                                    "warning" -> SentryLevel.WARNING
                                    "debug" -> SentryLevel.DEBUG
                                    else -> SentryLevel.INFO
                                }
                            },
                        )
                    }
                },
            ),
        )
    }
}
