package de.crysxd.pocketknife.settings.editor

import kotlin.math.roundToInt
import kotlin.test.assertTrue
import kotlin.time.TimeSource

// Regression guard, not the AC20 measurement (that runs on a mid-range phone). Per platform, because the iOS simulator
// (Kotlin/Native debug) swings between runs: the same test measured 5.5 ms in one run and 10.4 ms in the next on one Mac,
// every round of a run shifted together, so a median does not absorb it. The JVM sits near 0.7 ms and keeps the tight
// budget; native only catches gross regressions.
internal expect val PERF_BUDGET_MS: Double

/**
 * Wall-clock keystroke timing for the editor perf guards. CI runners are shared, so one round can catch a noisy neighbour:
 * the check uses the median of [rounds] rounds (each the average of [iterations] keystrokes), and the failure message lists
 * every round so a red run shows the numbers.
 */
internal fun assertKeystrokeUnderBudget(
    label: String,
    warmup: Int,
    iterations: Int,
    rounds: Int = 5,
    budgetMs: Double = PERF_BUDGET_MS,
    keystroke: (Int) -> Unit,
) {
    repeat(warmup) { keystroke(it) } // warm up the JIT
    var i = warmup
    val perRound = List(rounds) {
        val start = TimeSource.Monotonic.markNow()
        repeat(iterations) { keystroke(i++) }
        start.elapsedNow().inWholeMicroseconds / 1000.0 / iterations
    }
    val median = perRound.sorted()[rounds / 2]
    val report = "PERF $label: median ${median.ms()} ms per keystroke, budget ${budgetMs.ms()} ms " +
        "(rounds: ${perRound.joinToString { it.ms() }} ms, $iterations keystrokes each)"
    println(report)
    assertTrue(median < budgetMs, report)
}

private fun Double.ms(): String = ((this * 100).roundToInt() / 100.0).toString()
