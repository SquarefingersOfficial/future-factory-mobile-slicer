package de.crysxd.pocketknife.feature.pro

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** AC21: a beta build never unlocks Pro when it runs from the App Store. */
class BetaUnlockTest {
    @Test
    fun `App Store production receipt blocks the beta unlock`() {
        assertFalse(betaUnlockAllowed(receiptName = "receipt", simulator = false, debugBinary = false))
    }

    @Test
    fun `TestFlight sandbox receipt and dev builds and the simulator keep the beta unlock`() {
        assertTrue(betaUnlockAllowed(receiptName = "sandboxReceipt", simulator = false, debugBinary = false))
        assertTrue(betaUnlockAllowed(receiptName = null, simulator = false, debugBinary = false))
        assertTrue(betaUnlockAllowed(receiptName = "receipt", simulator = true, debugBinary = false))
        assertTrue(betaUnlockAllowed(receiptName = "receipt", simulator = false, debugBinary = true), "a development build on a Mac")
    }

    @Test
    fun `the running test host is not production`() {
        assertTrue(platformAllowsBetaUnlock())
    }

    @Test
    fun `AC25 only the sandbox receipt or the simulator count as the test store`() {
        assertTrue(storeIsTest(receiptName = "sandboxReceipt", simulator = false))
        assertTrue(storeIsTest(receiptName = null, simulator = true))
        assertFalse(storeIsTest(receiptName = "receipt", simulator = false))
        assertFalse(storeIsTest(receiptName = null, simulator = false))
    }
}
