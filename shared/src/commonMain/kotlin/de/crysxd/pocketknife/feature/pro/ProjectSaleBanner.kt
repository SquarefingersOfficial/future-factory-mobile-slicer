package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.core.Strings
import io.github.aakira.napier.Napier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

/**
 * The sale card at the top of the project list (pro spec AC28): only for Free and Trial users, until the X hides it for this sale
 * (key = [SaleConfig.bannerKey], kept in [ProPrefs]). A tap opens the paywall with the sale plan preselected.
 */
class ProjectSaleBanner(
    private val appConfig: AppConfigRepository,
    private val entitlements: Entitlements,
    private val prefs: ProPrefs,
    private val paywall: PaywallEntry,
    private val clock: () -> Long,
    private val storeKind: StoreKind = platformStoreKind(),
) {
    class Current(val state: SaleBannerState, val tickMs: Long?)

    private val dismissals = MutableStateFlow(0)

    /** Emits whenever [current] may have changed (config, tier, dismissal). */
    val changes: Flow<Unit> = merge(appConfig.config.map { }, entitlements.state.map { }, dismissals.map { })

    fun current(): Current? {
        if (entitlements.state.value.tier == ProTier.Pro) return null
        val now = clock()
        val sale = appConfig.config.value.runningSale(storeKind, now) ?: return null
        if (sale.bannerKey() in prefs.dismissedSaleBanners) return null
        val state = SaleBanners.stateOf(sale = sale, now = now, dismissLabel = Strings.Pro.SALE_BANNER_DISMISS) ?: return null
        return Current(state = state, tickMs = SaleBanners.nextTickMs(sale = sale, banner = state, now = now))
    }

    /** Tap on the card. */
    fun open() = paywall.onOpenSale()

    /** X: this sale's card never shows again on this device. */
    fun dismiss() {
        val sale = appConfig.config.value.purchase.sale ?: return
        Napier.i(tag = TAG, message = "sale banner dismissed")
        prefs.dismissedSaleBanners = prefs.dismissedSaleBanners + sale.bannerKey()
        dismissals.value += 1
    }

    private companion object {
        const val TAG = "ProjectSaleBanner"
    }
}
