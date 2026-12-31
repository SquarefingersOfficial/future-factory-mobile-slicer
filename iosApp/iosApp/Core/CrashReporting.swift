import Foundation
import Sentry
import Shared

/// Starts Sentry. The decision (release build, Crash reporting toggle at this start, release name) is Kotlin
/// (`IosCrashReporting.plan`); this file only starts the SDK with it and forwards breadcrumbs / the Kotlin exception.
enum CrashReporting {
    static func start(graph: AppGraph) {
        #if DEBUG
        let releaseBuild = false
        #else
        let releaseBuild = true
        #endif
        let plan = IosCrashReporting.shared.plan(graph: graph, releaseBuild: releaseBuild)
        if let plan {
            SentrySDK.start { options in
                options.dsn = plan.dsn
                options.releaseName = plan.releaseName
                options.environment = plan.environment
                options.sendDefaultPii = false
                options.enableAutoSessionTracking = false
                options.beforeBreadcrumb = { crumb in
                    if let message = crumb.message { crumb.message = EngineLog.shared.sanitize(message: message) }
                    return crumb
                }
                options.onCrashedLastRun = { event in
                    NapierProxy.shared.i(tag: "CrashReporting", message: "The last run crashed, Sentry event \(event.eventId.sentryIdString)")
                }
                #if PK_CRASH_TEST
                options.debug = true
                #endif
            }
            IosCrashReporting.shared.attachBreadcrumbs(sink: SentryBreadcrumbs())
        }
        // Always: last-crash.txt for the next bug report; Sentry only hears about the Kotlin exception when it runs.
        IosCrashReporting.shared.installCrashDetector(graph: graph, sink: plan != nil ? SentryKotlinCrash() : nil)
        #if PK_CRASH_TEST
        // Local release verification only: `SIMCTL_CHILD_PK_CRASH=kotlin|native xcrun simctl launch ...` crashes the app 3 s after launch.
        if let kind = ProcessInfo.processInfo.environment["PK_CRASH"] {
            NapierProxy.shared.w(tag: "CrashReporting", message: "Crash test requested: \(kind)")
            DispatchQueue.main.asyncAfter(deadline: .now() + 3) { IosCrashReporting.shared.debugCrash(graph: graph, kind: kind) }
        }
        #endif
    }
}

/// Napier lines (masked in Kotlin) as Sentry breadcrumbs.
private final class SentryBreadcrumbs: BreadcrumbSink {
    func add(level: String, category: String, message: String) {
        let crumb = Breadcrumb()
        crumb.category = category
        crumb.message = message.isEmpty ? nil : message
        switch level {
        case "error": crumb.level = .error
        case "warning": crumb.level = .warning
        case "debug": crumb.level = .debug
        default: crumb.level = .info
        }
        SentrySDK.addBreadcrumb(crumb)
    }
}

/// An unhandled Kotlin exception ends in abort(), which Sentry reports as a bare SIGABRT; the scope context adds what threw.
private final class SentryKotlinCrash: KotlinCrashSink {
    func onKotlinCrash(type: String, message: String, stack: String) {
        SentrySDK.configureScope { scope in
            scope.setContext(value: ["type": type, "message": message, "stacktrace": stack], key: "kotlin_exception")
        }
    }
}
