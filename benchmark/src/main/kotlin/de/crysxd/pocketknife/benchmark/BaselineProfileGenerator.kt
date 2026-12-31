package de.crysxd.pocketknife.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Collects the baseline profile (needs API 33+ or a rooted device; the emulator works). Output: the test's additional output dir,
 * `BaselineProfileGenerator_*-baseline-prof.txt`; copy it with tools/benchmark/update-baseline-profile.sh.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(
        packageName = PACKAGE,
        includeInStartupProfile = true,
        stableIterations = 2,
        maxIterations = 5,
    ) {
        launchApp()
        editorJourney()
    }
}
