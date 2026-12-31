package de.crysxd.pocketknife.feature.pro

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ProGateTest {
    @Test
    fun `AC6 entitled runs the action at once without a paywall`() {
        for (tier in listOf(ProTier.Trial, ProTier.Pro)) {
            val gate = ProGate(tier = { tier })
            var ran = 0
            gate.request(ProFeature.Duplicate) { ran++ }
            assertEquals(1, ran)
            assertNull(gate.pending.value)
        }
    }

    @Test
    fun `AC6 Free opens the paywall request and grant runs the action once`() {
        val gate = ProGate(tier = { ProTier.Free })
        var ran = 0
        gate.request(ProFeature.Duplicate) { ran++ }
        assertEquals(0, ran)
        assertEquals(ProFeature.Duplicate, assertNotNull(gate.pending.value).feature)
        gate.grant()
        assertEquals(1, ran)
        assertNull(gate.pending.value)
        gate.grant()
        assertEquals(1, ran)
    }

    @Test
    fun `AC15 cancel drops the action`() {
        val gate = ProGate(tier = { ProTier.Free })
        var ran = 0
        gate.request(ProFeature.AdvancedPrintSettings) { ran++ }
        gate.cancel()
        assertNull(gate.pending.value)
        gate.grant()
        assertEquals(0, ran)
    }

    @Test
    fun `AC6 a new request replaces the open one`() {
        val gate = ProGate(tier = { ProTier.Free })
        val ran = mutableListOf<String>()
        gate.request(ProFeature.Duplicate) { ran += "dup" }
        val first = gate.pending.value
        gate.request(ProFeature.MultiplePrinters) { ran += "printers" }
        assertEquals(ProFeature.MultiplePrinters, gate.pending.value?.feature)
        assertEquals(false, first?.id == gate.pending.value?.id)
        gate.grant()
        assertEquals(listOf("printers"), ran)
    }

    @Test
    fun `AC6 the gate follows the live tier`() {
        var tier = ProTier.Free
        val gate = ProGate(tier = { tier })
        var ran = 0
        gate.request(ProFeature.Duplicate) { ran++ }
        tier = ProTier.Trial
        gate.request(ProFeature.Duplicate) { ran++ }
        assertEquals(1, ran)
    }

    @Test
    fun `AC15 cancel and a replacing request run the cancel callback and grant does not`() {
        val gate = ProGate(tier = { ProTier.Free })
        val log = mutableListOf<String>()
        gate.request(ProFeature.MultiplePrinters, onCancelled = { log += "first cancelled" }) { log += "first granted" }
        gate.request(ProFeature.MultiplePrinters, onCancelled = { log += "second cancelled" }) { log += "second granted" }
        assertEquals(listOf("first cancelled"), log, "a new request drops the old one")
        gate.cancel()
        assertEquals(listOf("first cancelled", "second cancelled"), log)
        gate.request(ProFeature.MultiplePrinters, onCancelled = { log += "third cancelled" }) { log += "third granted" }
        gate.grant()
        assertEquals(listOf("first cancelled", "second cancelled", "third granted"), log)
    }
}
