package de.crysxd.pocketknife.feature.pro

import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.Purchase

/** A product as the adapter needs it, copied from Play's `ProductDetails` so the mapping runs in plain JVM tests. */
internal data class PlayProductInfo(
    val productId: String,
    val isSubscription: Boolean,
    /** One-time products: the price. Subscriptions: empty, see [offers]. */
    val oneTimePrice: String = "",
    /** One-time products: the price in micros (0 = unknown). */
    val oneTimeMicros: Long = 0,
    val offers: List<PlayOfferInfo> = emptyList(),
)

/** One subscription offer: [offerId] null = the plain base plan (no intro offer or trial). [phasePrices] are the formatted prices in order. */
internal data class PlayOfferInfo(
    val offerId: String?,
    val offerToken: String,
    val phasePrices: List<String>,
)

/** A purchase as the adapter needs it (no token: tokens never leave the adapter). */
internal data class PlayPurchaseInfo(
    val productIds: List<String>,
    val state: Int,
    val acknowledged: Boolean,
    val purchaseTimeMs: Long,
    /** Play's `isAutoRenewing`: a subscription that charges again (false for one-time products and cancelled subscriptions). */
    val autoRenewing: Boolean = false,
)

/** Pure mapping between Play Billing and the Kotlin store interface; the rules (which plan unlocks what) stay in [Entitlements]. */
internal object PlayBillingMapping {
    /** The offer to buy: the base plan without intro offers or trials (the app has its own trial), else the first offer. */
    fun offerFor(product: PlayProductInfo): PlayOfferInfo? = product.offers.firstOrNull { it.offerId == null } ?: product.offers.firstOrNull()

    /** The localized price to show: for a subscription the recurring price (the last phase of the offer), else the one-time price. Null = not purchasable. */
    fun priceOf(product: PlayProductInfo): String? {
        val price = if (product.isSubscription) offerFor(product)?.phasePrices?.lastOrNull() else product.oneTimePrice
        return price?.takeIf { it.isNotBlank() }
    }

    fun toStoreProducts(products: List<PlayProductInfo>): List<StoreProduct> =
        products.mapNotNull { p ->
            priceOf(p)?.let { StoreProduct(productId = p.productId, price = it, priceMicros = if (p.isSubscription) 0 else p.oneTimeMicros) }
        }

    /**
     * What the account owns: PURCHASED purchases only (PENDING grants nothing). Play does not report the end of a subscription period on
     * the device, so [StoreEntitlement.expiresAt] stays null: a subscription is owned while Play still lists it, and Play drops it when it ends.
     */
    fun toEntitlements(purchases: List<PlayPurchaseInfo>): List<StoreEntitlement> =
        purchases.filter { it.state == Purchase.PurchaseState.PURCHASED }.flatMap { p ->
            p.productIds.map { id -> StoreEntitlement(productId = id, purchasedAt = p.purchaseTimeMs, expiresAt = null, renews = p.autoRenewing) }
        }

    /** Unacknowledged PURCHASED purchases must be acknowledged within 3 days or Google refunds them. */
    fun needsAcknowledge(purchase: PlayPurchaseInfo): Boolean = purchase.state == Purchase.PurchaseState.PURCHASED && !purchase.acknowledged

    /** The answer to a purchase attempt for a billing response code (launch result or `PurchasesUpdatedListener`). */
    fun resultOfCode(code: Int): PurchaseResult = when (code) {
        BillingResponseCode.OK -> PurchaseResult.Success
        BillingResponseCode.USER_CANCELED -> PurchaseResult.Cancelled
        // Already owned is not a result by itself: the store checks what the account owns ([alreadyOwnedResult]) and the entitlements decide.
        else -> PurchaseResult.Failed
    }

    /** Play said ITEM_ALREADY_OWNED for [productId]: Success only when the refreshed [owned] set really holds it (PURCHASED, never a pending one). */
    fun alreadyOwnedResult(productId: String, owned: List<StoreEntitlement>): PurchaseResult =
        if (owned.any { it.productId == productId }) PurchaseResult.Success else PurchaseResult.Failed

    /** The state of one purchase delivered by `PurchasesUpdatedListener` with code OK. */
    fun resultOfPurchase(purchase: PlayPurchaseInfo): PurchaseResult = when (purchase.state) {
        Purchase.PurchaseState.PURCHASED -> PurchaseResult.Success
        Purchase.PurchaseState.PENDING -> PurchaseResult.Pending
        else -> PurchaseResult.Failed
    }

    /** Worth reconnecting: the Play service went away or is busy. */
    fun isRetryable(code: Int): Boolean = code == BillingResponseCode.SERVICE_DISCONNECTED ||
        code == BillingResponseCode.SERVICE_UNAVAILABLE ||
        code == BillingResponseCode.NETWORK_ERROR

    /** No Play Store (or no billing on this device / account): no point in retrying; the app stays Free. */
    fun isUnavailable(code: Int): Boolean = code == BillingResponseCode.BILLING_UNAVAILABLE || code == BillingResponseCode.FEATURE_NOT_SUPPORTED

    const val MAX_CONNECT_ATTEMPTS = 4

    /** Delay before reconnect attempt [attempt] (1 based): 1 s, 2 s, 4 s, ... capped at 30 s. */
    fun backoffMs(attempt: Int): Long = (1_000L shl (attempt - 1).coerceIn(0, 5)).coerceAtMost(30_000L)
}
