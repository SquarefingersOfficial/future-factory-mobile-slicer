package de.crysxd.pocketknife.core.crash

/** What the platform needs to start Sentry. */
data class CrashReportingPlan(
    val dsn: String,
    val releaseName: String,
    val environment: String,
)

/**
 * Crash reporting decisions (app-settings spec AC10), shared by Android and iOS. The platforms only start
 * the Sentry SDK when [plan] returns a plan, and feed it Napier lines through [BreadcrumbAntiLog].
 */
object CrashReporting {
    /** Beta builds will report "beta" once the CI knows the channel. */
    const val ENVIRONMENT = "production"

    private const val APP_ID = "de.crysxd.pocketknife"

    /**
     * Release name: app version + engine version, e.g. `de.crysxd.pocketknife@0.1+orca.2.5.0`. Sentry ignores what follows the `+`
     * for ordering but keeps releases with another engine apart. [engineVersion] is the engine's `pk_version()` ("OrcaSlicer 2.5.0").
     */
    fun releaseName(appVersion: String, engineVersion: String): String {
        val engine = engineVersion.removePrefix("OrcaSlicer").trim().ifEmpty { "unknown" }.replace(Regex("[^A-Za-z0-9.\\-]+"), "-")
        return "$APP_ID@${appVersion.trim().ifEmpty { "unknown" }}+orca.$engine"
    }

    /**
     * Null (Sentry stays off) unless this is a [releaseBuild] and the user left Crash reporting [enabled]. Debug builds never send (E9);
     * the toggle is read at start, so a change applies at the next start. A blank [dsn] also keeps it off.
     */
    fun plan(
        releaseBuild: Boolean,
        enabled: Boolean,
        dsn: String,
        appVersion: String,
        engineVersion: () -> String,
    ): CrashReportingPlan? {
        if (!releaseBuild || !enabled || dsn.isBlank()) return null
        // Lazy: reading the engine version loads the native library, which a build that does not report need not do at start.
        val engine = runCatching(engineVersion).getOrDefault("unknown")
        return CrashReportingPlan(dsn = dsn, releaseName = releaseName(appVersion = appVersion, engineVersion = engine), environment = ENVIRONMENT)
    }
}
