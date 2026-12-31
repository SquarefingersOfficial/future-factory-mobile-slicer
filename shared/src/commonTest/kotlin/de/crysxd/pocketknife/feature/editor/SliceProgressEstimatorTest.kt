package de.crysxd.pocketknife.feature.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class SliceProgressEstimatorTest {
    private val time = TestTimeSource()
    private val estimator = SliceProgressEstimator(layerCount = 100, timeSource = time)

    @Test
    fun reportedMilestoneIsShownImmediately() {
        estimator.report(percent = 15, stage = "Generating walls")
        assertEquals(0.15f, estimator.fraction())
    }

    @Test
    fun creepsTowardNextMilestoneButNeverReachesIt() {
        estimator.report(percent = 15, stage = "Generating walls")
        time += 4.seconds
        val early = estimator.fraction()
        time += 600.seconds
        val late = estimator.fraction()
        assertTrue(early > 0.15f && early < late, "early=$early late=$late")
        assertTrue(late < 0.25f, "must stay below the next milestone (25), was $late")
        assertTrue(late >= 0.23f, "should get close to 25 (85% of the gap), was $late")
    }

    @Test
    fun gcodeLayersGiveRealProgress() {
        estimator.report(percent = 80, stage = "Generating G-code: layer 50")
        assertEquals(0.90f, estimator.fraction())
    }

    @Test
    fun neverGoesBackwards() {
        estimator.report(percent = 50, stage = "Generating support")
        time += 30.seconds
        val before = estimator.fraction()
        estimator.report(percent = 40, stage = "Z contouring") // late / out-of-order report
        assertTrue(estimator.fraction() >= before)
    }
}
