package de.crysxd.pocketknife.feature.pro

import kotlinx.coroutines.flow.MutableStateFlow

/** A [ProAccess] with a settable tier for the gated view model tests; no store, no config. */
internal class TestPro(tier: ProTier = ProTier.Free, canAddPrinter: Boolean = tier != ProTier.Free) {
    val state = MutableStateFlow(stateOf(tier, canAddPrinter))
    val gate = ProGate(tier = { state.value.tier })
    val used = mutableListOf<String>()
    val access = ProAccess(state = state, gate = gate, printerUsed = { used += it })

    fun set(tier: ProTier, canAddPrinter: Boolean = tier != ProTier.Free) {
        state.value = stateOf(tier, canAddPrinter)
    }

    /** Free after having been entitled (AC19: Advanced is read-only). */
    fun lapse() {
        state.value = state.value.copy(tier = ProTier.Free, showBadges = true, trialAvailable = false, lapsed = true, canAddPrinter = false)
    }

    val pending get() = gate.pending.value

    /** AC18: these printer profiles can't be picked (their model is not the kept one); nothing may stop a project from using them (AC20). */
    fun lockPrinters(ids: Set<String>) {
        state.value = state.value.copy(lockedPrinterIds = ids)
    }

    private fun stateOf(tier: ProTier, canAddPrinter: Boolean) = ProState(
        tier = tier,
        showBadges = tier != ProTier.Pro,
        trialAvailable = tier == ProTier.Free,
        lapsed = false,
        canAddPrinter = canAddPrinter,
    )
}
