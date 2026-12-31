package de.crysxd.pocketknife.core.crash

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.setUnhandledExceptionHook

/** Swift side of crash reporting: receives what Sentry cannot see about an unhandled Kotlin exception (its native crash report is a bare abort). */
interface KotlinCrashSink {
    fun onKotlinCrash(type: String, message: String, stack: String)
}

/**
 * Kotlin/Native unhandled exception hook: writes `last-crash.txt`, tells [sink] (Swift adds it to the Sentry scope, so the SIGABRT
 * event that follows carries the exception), then returns; the runtime terminates the process (abort).
 */
object IosCrashDetector {
    @OptIn(ExperimentalNativeApi::class)
    fun install(recorder: CrashRecorder, sink: KotlinCrashSink?) {
        setUnhandledExceptionHook { throwable ->
            recorder.recordCrash(throwable = throwable, threadName = "unhandled Kotlin exception")
            runCatching {
                sink?.onKotlinCrash(
                    type = throwable::class.simpleName ?: "Throwable",
                    message = de.crysxd.pocketknife.core.logging.SensitiveDataMask.mask(throwable.message.orEmpty()).take(500),
                    stack = de.crysxd.pocketknife.core.logging.SensitiveDataMask.mask(throwable.stackTraceToString()).take(6000),
                )
            }
        }
    }
}

/** Swift entry points of crash reporting: decision, crash file hook, breadcrumbs, test trigger. */
object IosCrashReporting {
    private const val TAG = "CrashReporting"

    /** Non-null = Swift starts Sentry with it (release build and toggle on at this start). */
    fun plan(graph: de.crysxd.pocketknife.AppGraph, releaseBuild: Boolean): CrashReportingPlan? {
        val enabled = graph.preferences.crashReporting
        val plan = CrashReporting.plan(
            releaseBuild = releaseBuild,
            enabled = enabled,
            dsn = SentryDsn.IOS,
            appVersion = graph.platform.appVersion,
            engineVersion = { graph.platform.nativeBridge.version },
        )
        io.github.aakira.napier.Napier.i(tag = TAG, message = if (plan != null) "Sentry started (${plan.releaseName})" else "Sentry off (release build=$releaseBuild, toggle=$enabled)")
        return plan
    }

    /** Napier lines become Sentry breadcrumbs; call only when Sentry started. */
    fun attachBreadcrumbs(sink: BreadcrumbSink) {
        io.github.aakira.napier.Napier.base(BreadcrumbAntiLog(sink))
    }

    /** Always (toggle off included): `last-crash.txt` for the next bug report. [sink] only when Sentry runs. */
    fun installCrashDetector(graph: de.crysxd.pocketknife.AppGraph, sink: KotlinCrashSink?) {
        val platform = graph.platform
        IosCrashDetector.install(
            recorder = CrashRecorder(
                filesDir = platform.filesDir,
                appVersion = platform.appVersion,
                platformName = platform.name,
                engineVersion = { platform.nativeBridge.version },
            ),
            sink = sink,
        )
    }

    /** `PK_CRASH=kotlin|native` in builds with the PK_CRASH_TEST condition (see DebugCrash). */
    fun debugCrash(graph: de.crysxd.pocketknife.AppGraph, kind: String) = DebugCrash.trigger(kind = kind, platform = graph.platform)
}
