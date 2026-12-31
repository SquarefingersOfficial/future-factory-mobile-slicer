package de.crysxd.pocketknife.feature.pro

import io.github.aakira.napier.Napier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A gated feature waiting for the paywall. [id] changes for every request so the UI can tell two requests for the same feature apart. */
data class PaywallRequest(
    val id: Int,
    val feature: ProFeature,
    /** [ProFeature.MultiplePrinters] from a locked printer row (AC18): the printer profile that was tapped; enables "Keep this printer instead". */
    val printerId: String? = null,
)

/**
 * AC6: gated view models call [request]. Entitled (Trial / Pro) runs the action at once; Free publishes a [PaywallRequest] on [pending]
 * and keeps the action until the paywall ends: [grant] (Done on the success screen) runs it, [cancel] (any close) drops it.
 * The paywall view model observes [pending] and calls [grant] / [cancel]. One request at a time: a new one replaces the old.
 */
class ProGate(
    private val tier: () -> ProTier,
) {
    private var nextId = 0
    private var action: (() -> Unit)? = null
    private var cancelAction: (() -> Unit)? = null

    private val mutablePending = MutableStateFlow<PaywallRequest?>(null)

    /** The open paywall request, null = none. */
    val pending: StateFlow<PaywallRequest?> = mutablePending

    constructor(entitlements: Entitlements) : this(tier = { entitlements.state.value.tier })

    /** [onCancelled] runs when the paywall closes without a result or another request replaces this one. */
    fun request(feature: ProFeature, printerId: String? = null, onCancelled: (() -> Unit)? = null, onGranted: () -> Unit) {
        if (tier() != ProTier.Free) {
            Napier.d(tag = TAG, message = "request ${feature.name}: entitled, runs")
            onGranted()
            return
        }
        if (action != null) {
            Napier.i(tag = TAG, message = "request replaces the open one")
            cancelAction?.invoke()
        }
        Napier.i(tag = TAG, message = "request ${feature.name}: paywall")
        action = onGranted
        cancelAction = onCancelled
        mutablePending.value = PaywallRequest(id = ++nextId, feature = feature, printerId = printerId)
    }

    /** The paywall ended with Trial or Pro: runs the waiting action once. */
    fun grant() {
        val run = action
        action = null
        cancelAction = null
        mutablePending.value = null
        Napier.i(tag = TAG, message = "grant: ${if (run == null) "nothing waiting" else "runs the action"}")
        run?.invoke()
    }

    /** The paywall closed without a result: drops the waiting action. */
    fun cancel() {
        val dropped = action != null
        val onCancelled = cancelAction
        action = null
        cancelAction = null
        mutablePending.value = null
        Napier.i(tag = TAG, message = "cancel: ${if (dropped) "action dropped" else "nothing waiting"}")
        onCancelled?.invoke()
    }

    private companion object {
        const val TAG = "ProGate"
    }
}
