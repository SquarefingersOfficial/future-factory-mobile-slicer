package de.crysxd.pocketknife.feature.pro

import kotlinx.coroutines.flow.StateFlow

/**
 * What a gated view model needs of Pro (State contract): the app-wide [state] to render badges and the [gate] to ask
 * before a locked action. Null in a view model = nothing is gated (tests, previews).
 */
class ProAccess(
    val state: StateFlow<ProState>,
    val gate: ProGate,
    /** Printer profile [id] became the active one or a project opened with it (AC17 "most recently used"). */
    private val printerUsed: (id: String) -> Unit = {},
) {
    constructor(entitlements: Entitlements, gate: ProGate) : this(
        state = entitlements.state,
        gate = gate,
        printerUsed = entitlements::recordPrinterUsed,
    )

    /** AC5: badges show for Free and Trial. */
    val showBadges: Boolean get() = state.value.showBadges

    /** The badge text for a render-ready state, null when no badge shows. */
    fun badge(): String? = if (showBadges) de.crysxd.pocketknife.core.Strings.Pro.BADGE else null

    fun recordPrinterUsed(id: String) = printerUsed(id)
}
