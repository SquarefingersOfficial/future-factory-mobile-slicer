package de.crysxd.pocketknife.feature.pro

import org.junit.Assume.assumeTrue
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * Pro AC21 release guard: a build that goes to Google Play is never unlocked. Android has no run-time guard (`platformAllowsBetaUnlock()` is
 * always true, Firebase APKs are unlocked on purpose), so CI runs this in the same Gradle call as every Play-bound bundle (release tag + the
 * locked beta AAB) with `PK_RELEASE_CHECK=1`; it then tests the very `BuildConstants.kt` that build compiles. Skipped otherwise, because local
 * and Firebase beta builds may be unlocked.
 */
class ReleaseLockedTest {
    private val harness = ProHarness()

    @AfterTest
    fun cleanup() = harness.close()

    @Test
    fun `AC21 a Play build is compiled locked and a fresh install is Free`() {
        assumeTrue("only with PK_RELEASE_CHECK=1 (CI, Play-bound builds)", System.getenv("PK_RELEASE_CHECK") == "1")

        assertFalse(BuildFlags.proUnlocked, "BuildFlags.proUnlocked is true in a build for Google Play (PK_PRO_UNLOCKED set?)")

        // The production default of `unlocked` (compiled flag + platform guard), not the harness's explicit value.
        val entitlements = Entitlements(
            store = harness.store,
            appConfig = harness.appConfig,
            prefs = harness.prefs,
            trial = harness.trial,
            printers = harness.printers,
            clock = { harness.now },
            scope = harness.scope,
        )
        assertEquals(ProTier.Free, entitlements.state.value.tier, "a fresh install without purchases must be Free")
    }
}
