package de.crysxd.pocketknife.feature.review

import de.crysxd.pocketknife.core.Preferences
import io.github.aakira.napier.Napier

/** The calm moments where the store review prompt may fire (store-review spec AC6). */
enum class ReviewMoment { ProjectList, EditorPlate }

/**
 * Decides when the system review sheet is requested (store-review spec). Counts successful slices, remembers the session blocks (failed
 * slice, engine error, paywall) and answers [tryFire] at the moments of [ReviewMoment]. Firing only writes the timestamps; the view model
 * of the moment sets its `requestReview` flag and the platform UI calls the store API. Singleton in `AppGraph`.
 */
class ReviewPrompter(
    private val preferences: Preferences,
    /** `Platform.appVersion`. */
    private val appVersion: String,
    private val clock: () -> Long,
    /** `DateFormatter.localDay`: days since 1970-01-01 in the device time zone. */
    private val localDay: (epochMs: Long) -> Long,
    /** A sheet, dialog, paywall, toast or incoming-file flow of the app is showing (AC6). */
    private val overlayShowing: () -> Boolean = { false },
) {
    /** Debug, benchmark and test builds never prompt (AC5). The platform entry points set false for store builds; the default blocks. */
    var debugBuild: Boolean = true

    /** Debug builds only (`reviewForce` debug token): skips AC2 to AC5 so the platform API can be verified. */
    var debugForce: Boolean = false

    private var failedSlice = false
    private var engineError = false
    private var paywallShown = false

    /** AC1: a slice ended with a G-code result (foreground or background). */
    fun onSliceSucceeded() {
        val today = isoDate(localDay(clock()))
        preferences.reviewSliceCount += 1
        if (preferences.reviewLastSliceDay != today) {
            preferences.reviewSliceDays += 1
            preferences.reviewLastSliceDay = today
        }
        Napier.i(tag = TAG, message = "Slice counted: ${preferences.reviewSliceCount} slices on ${preferences.reviewSliceDays} days")
    }

    /** AC4: a slice failed in this app session. */
    fun onSliceFailed() {
        Napier.i(tag = TAG, message = "Slice failure noted")
        failedSlice = true
    }

    /** AC4: the engine reported an error in this app session. */
    fun onEngineError() {
        Napier.i(tag = TAG, message = "Engine error noted")
        engineError = true
    }

    /** AC4: a paywall was shown in this app session. */
    fun onPaywallShown() {
        Napier.i(tag = TAG, message = "Paywall shown noted")
        paywallShown = true
    }

    /** AC4: a bug report or feedback went out. */
    fun onReportSent() {
        preferences.lastReportSentAt = clock()
        Napier.i(tag = TAG, message = "Report sent noted")
    }

    /**
     * AC6 / AC7 / AC12: a calm [moment] arrived. [busy] = the screen of the moment has a sheet, dialog, toast or a slice running. Logs one line
     * saying fire or what blocks. True = fire: the timestamps are written now, the caller sets its `requestReview` flag.
     */
    fun tryFire(moment: ReviewMoment, busy: Boolean = false): Boolean {
        val block = if (debugForce && debugBuild) null else block()
        val reason = when {
            block != null -> block
            busy || overlayShowing() -> "something is showing on screen"
            else -> null
        }
        if (reason != null) {
            Napier.i(tag = TAG, message = "Review prompt at $moment: not now ($reason)")
            return false
        }
        preferences.reviewLastAskedAt = clock()
        preferences.reviewLastAskedVersion = appVersion
        Napier.i(tag = TAG, message = "Review prompt at $moment: fires")
        return true
    }

    /** AC2 to AC5: the first condition that does not hold, null = all hold. */
    private fun block(): String? {
        val now = clock()
        if (debugBuild) return "debug build"
        if (preferences.reviewSliceCount < MIN_SLICES) return "fewer than $MIN_SLICES slices"
        if (preferences.reviewSliceDays < MIN_DAYS) return "slices on fewer than $MIN_DAYS days"
        if (preferences.reviewLastAskedVersion == appVersion) return "already asked in this app version"
        val asked = preferences.reviewLastAskedAt
        if (asked != null && now - asked < ASK_INTERVAL_MS) return "asked less than $ASK_INTERVAL_DAYS days ago"
        if (failedSlice) return "a slice failed in this session"
        if (engineError) return "an engine error in this session"
        if (paywallShown) return "a paywall was shown in this session"
        val report = preferences.lastReportSentAt
        if (report != null && now - report < REPORT_QUIET_MS) return "a report was sent in the last $REPORT_QUIET_DAYS days"
        return null
    }

    internal companion object {
        const val TAG = "ReviewPrompter"
        const val MIN_SLICES = 3
        const val MIN_DAYS = 2
        const val ASK_INTERVAL_DAYS = 120
        const val REPORT_QUIET_DAYS = 14
        private const val DAY_MS = 86_400_000L
        const val ASK_INTERVAL_MS = ASK_INTERVAL_DAYS * DAY_MS
        const val REPORT_QUIET_MS = REPORT_QUIET_DAYS * DAY_MS

        /** `yyyy-MM-dd` of [epochDay] (days since 1970-01-01, proleptic Gregorian). */
        fun isoDate(epochDay: Long): String {
            val z = epochDay + 719468
            val era = z.floorDiv(146097)
            val doe = z - era * 146097
            val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153
            val day = doy - (153 * mp + 2) / 5 + 1
            val month = if (mp < 10) mp + 3 else mp - 9
            val year = yoe + era * 400 + if (month <= 2) 1 else 0
            return "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
        }
    }
}
