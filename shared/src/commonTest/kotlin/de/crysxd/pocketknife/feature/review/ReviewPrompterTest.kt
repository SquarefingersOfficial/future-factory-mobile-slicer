package de.crysxd.pocketknife.feature.review

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.FilePreferences
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.feature.report.CollectingAntilog
import de.crysxd.pocketknife.feature.project.FakeDateFormatter
import io.github.aakira.napier.Napier
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** One test per AC of the store-review spec that the prompter owns (AC1 to AC7, AC12). */
class ReviewPrompterTest {
    private val day = FakeDateFormatter.DAY
    private var now = FakeDateFormatter.at(2026, 12, 1, 12, 0)
    private val preferences = InMemoryPreferences()
    private var overlay = false
    private val log = CollectingAntilog()

    @BeforeTest
    fun setUp() {
        Napier.takeLogarithm()
        Napier.base(log)
    }

    @AfterTest
    fun tearDown() = Napier.takeLogarithm()

    private fun prompter(prefs: Preferences = preferences, version: String = "1.0.8") = ReviewPrompter(
        preferences = prefs,
        appVersion = version,
        clock = { now },
        localDay = FakeDateFormatter()::localDay,
        overlayShowing = { overlay },
    ).also { it.debugBuild = false }

    /** Three slices on two days. */
    private fun ReviewPrompter.eligible() {
        onSliceSucceeded()
        onSliceSucceeded()
        now += day
        onSliceSucceeded()
    }

    private fun lines() = log.lines.filter { it.startsWith("ReviewPrompter:") && it.contains("Review prompt") }

    @Test
    fun `AC1 a successful slice adds a slice and a day only when the local date changes`() {
        val p = prompter()
        p.onSliceSucceeded()
        assertEquals(1, preferences.reviewSliceCount)
        assertEquals(1, preferences.reviewSliceDays)
        assertEquals("2026-12-01", preferences.reviewLastSliceDay)
        p.onSliceSucceeded()
        assertEquals(2, preferences.reviewSliceCount)
        assertEquals(1, preferences.reviewSliceDays, "same day")
        now += day
        p.onSliceSucceeded()
        assertEquals(3, preferences.reviewSliceCount)
        assertEquals(2, preferences.reviewSliceDays)
        assertEquals("2026-12-02", preferences.reviewLastSliceDay)
    }

    @Test
    fun `AC1 the counters persist across app starts`() {
        val dir = TestFiles.newDir()
        val first = prompter(prefs = FilePreferences(dir))
        first.onSliceSucceeded()
        first.onSliceSucceeded()
        val reopened = FilePreferences(dir)
        assertEquals(2, reopened.reviewSliceCount)
        assertEquals(1, reopened.reviewSliceDays)
        assertEquals("2026-12-01", reopened.reviewLastSliceDay)
        reopened.reviewLastAskedAt = 5L
        reopened.reviewLastAskedVersion = "1.0.8"
        reopened.lastReportSentAt = 7L
        val again = FilePreferences(dir)
        assertEquals(5L, again.reviewLastAskedAt)
        assertEquals("1.0.8", again.reviewLastAskedVersion)
        assertEquals(7L, again.lastReportSentAt)
    }

    @Test
    fun `AC2 needs three slices on two days`() {
        val p = prompter()
        p.onSliceSucceeded()
        p.onSliceSucceeded()
        p.onSliceSucceeded()
        assertFalse(p.tryFire(ReviewMoment.ProjectList), "three slices on one day")
        val two = prompter(prefs = InMemoryPreferences())
        two.onSliceSucceeded()
        now += day
        two.onSliceSucceeded()
        assertFalse(two.tryFire(ReviewMoment.ProjectList), "two slices on two days")
        now += day
        two.onSliceSucceeded()
        assertTrue(two.tryFire(ReviewMoment.ProjectList))
    }

    @Test
    fun `AC3 once per app version and not within 120 days`() {
        val p = prompter()
        p.eligible()
        assertTrue(p.tryFire(ReviewMoment.ProjectList))
        assertFalse(p.tryFire(ReviewMoment.ProjectList), "same version, just asked")
        now += 121 * day
        assertFalse(prompter(version = "1.0.8").tryFire(ReviewMoment.ProjectList), "same version after 120 days")
        assertTrue(prompter(version = "1.0.9").tryFire(ReviewMoment.ProjectList), "new version after 120 days")
        now += 10 * day
        assertFalse(prompter(version = "1.1.0").tryFire(ReviewMoment.ProjectList), "new version but asked 10 days ago")
    }

    @Test
    fun `AC3 never asked before is fine`() {
        val p = prompter()
        p.eligible()
        assertNull(preferences.reviewLastAskedAt)
        assertTrue(p.tryFire(ReviewMoment.EditorPlate))
    }

    @Test
    fun `AC4 a failed slice and an engine error or a paywall blocks for the session`() {
        for (block in listOf<(ReviewPrompter) -> Unit>({ it.onSliceFailed() }, { it.onEngineError() }, { it.onPaywallShown() })) {
            val prefs = InMemoryPreferences()
            val p = prompter(prefs = prefs)
            p.eligible()
            block(p)
            assertFalse(p.tryFire(ReviewMoment.ProjectList))
            assertNull(prefs.reviewLastAskedAt, "a blocked moment writes nothing")
            // A new session (process) starts clean.
            assertTrue(prompter(prefs = prefs).tryFire(ReviewMoment.ProjectList))
            now -= day
        }
    }

    @Test
    fun `AC4 a report or feedback in the last 14 days blocks`() {
        val p = prompter()
        p.eligible()
        p.onReportSent()
        assertEquals(now, preferences.lastReportSentAt)
        assertFalse(p.tryFire(ReviewMoment.ProjectList))
        now += 13 * day
        assertFalse(p.tryFire(ReviewMoment.ProjectList))
        now += 2 * day
        assertTrue(p.tryFire(ReviewMoment.ProjectList))
    }

    @Test
    fun `AC5 debug builds never fire and only the debug force does`() {
        val p = prompter()
        p.eligible()
        p.debugBuild = true
        assertFalse(p.tryFire(ReviewMoment.ProjectList))
        val fresh = prompter(prefs = InMemoryPreferences())
        fresh.debugForce = true
        fresh.debugBuild = false
        assertFalse(fresh.tryFire(ReviewMoment.ProjectList), "the force is ignored in store builds")
        fresh.debugBuild = true
        assertTrue(fresh.tryFire(ReviewMoment.ProjectList), "the force works in debug builds")
        // The default of a prompter nobody configured blocks.
        val unset = ReviewPrompter(preferences = InMemoryPreferences(), appVersion = "1", clock = { now }, localDay = { 0 })
        assertTrue(unset.debugBuild)
    }

    @Test
    fun `AC6 something on screen at the moment means not now and the prompt waits for the next moment`() {
        val p = prompter()
        p.eligible()
        assertFalse(p.tryFire(ReviewMoment.ProjectList, busy = true))
        overlay = true
        assertFalse(p.tryFire(ReviewMoment.ProjectList))
        overlay = false
        assertNull(preferences.reviewLastAskedAt)
        assertTrue(p.tryFire(ReviewMoment.ProjectList), "the next calm moment fires")
    }

    @Test
    fun `AC7 firing writes the timestamp and version at once`() {
        val p = prompter(version = "1.0.8")
        p.eligible()
        assertTrue(p.tryFire(ReviewMoment.EditorPlate))
        assertEquals(now, preferences.reviewLastAskedAt)
        assertEquals("1.0.8", preferences.reviewLastAskedVersion)
    }

    @Test
    fun `AC12 every moment logs one line saying fires or what blocks and without user data`() {
        val p = prompter()
        p.tryFire(ReviewMoment.ProjectList)
        p.eligible()
        p.tryFire(ReviewMoment.ProjectList, busy = true)
        p.tryFire(ReviewMoment.EditorPlate)
        val lines = lines()
        assertEquals(3, lines.size)
        assertTrue(lines[0].contains("not now (fewer than 3 slices)"))
        assertTrue(lines[1].contains("something is showing"))
        assertTrue(lines[2].contains("EditorPlate: fires"))
    }

    @Test
    fun `isoDate formats epoch days`() {
        assertEquals("1970-01-01", ReviewPrompter.isoDate(0))
        assertEquals("2026-12-15", ReviewPrompter.isoDate(FakeDateFormatter.at(2026, 12, 15) / FakeDateFormatter.DAY))
        assertEquals("2024-02-29", ReviewPrompter.isoDate(FakeDateFormatter.at(2024, 2, 29) / FakeDateFormatter.DAY))
    }
}
