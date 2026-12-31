package de.crysxd.pocketknife.feature.pro

/** A product the store sells, with its localized price ("4,99 €"). */
data class StoreProduct(
    val productId: String,
    val price: String,
    /** The same price in millionths of the currency unit (Play `priceAmountMicros`, StoreKit `price`); 0 = unknown. Only for comparing (AC26 discount). */
    val priceMicros: Long = 0,
)

/**
 * One thing the store account currently owns: an active subscription, a lifetime purchase or the trial item.
 * The store reports only valid entitlements (refunded / revoked ones are gone); [expiresAt] is set for subscriptions.
 */
data class StoreEntitlement(
    val productId: String,
    /** Transaction date (epoch ms). For the iOS trial item this is the trial start (AC2). */
    val purchasedAt: Long,
    /** Subscriptions: end of the paid period (epoch ms); null = does not expire. */
    val expiresAt: Long?,
    /**
     * Subscriptions: the store will charge again at the end of the period (auto-renew on; iOS `willAutoRenew`, Play `isAutoRenewing`).
     * False for one-time products and for a cancelled subscription that runs out. An adapter that can't tell says true (the app then warns
     * once too often instead of letting a lifetime buyer pay twice, AC26).
     */
    val renews: Boolean = false,
)

enum class PurchaseResult { Success, Cancelled, Pending, Failed }

enum class RestoreResult { Found, NothingFound, Failed }

/**
 * The store layer (Play Billing on Android, a StoreKit 2 Swift adapter on iOS, [FakePurchaseStore] in tests).
 * Shape for Swift: no generics on the interface, no suspend, no default arguments. Every call returns at once; the answer
 * arrives later on the [PurchaseStoreListener] set with [setListener], from any thread. The adapter owns no rules and no state
 * beyond what the store API needs.
 *
 * Never put receipts, purchase tokens, transaction ids or account names into logs or listener calls.
 */
interface PurchaseStore {
    /** Kotlin calls this once at construction; the adapter keeps the listener for its lifetime. */
    fun setListener(listener: PurchaseStoreListener)

    /** Asks for the products; answers with [PurchaseStoreListener.onProducts] or [PurchaseStoreListener.onProductsFailed]. */
    fun loadProducts(productIds: List<String>)

    /** Opens the system purchase sheet for [productId]; answers with [PurchaseStoreListener.onPurchaseResult]. */
    fun purchase(productId: String)

    /** Re-syncs with the store account (iOS `AppStore.sync`, Android re-query); answers with [PurchaseStoreListener.onRestoreResult]. */
    fun restore()

    /** Asks for the current entitlements (app start, foreground); answers with [PurchaseStoreListener.onEntitlements]. */
    fun refreshEntitlements()
}

/** What the adapter reports. Called on any thread. */
interface PurchaseStoreListener {
    fun onProducts(products: List<StoreProduct>)

    fun onProductsFailed()

    /**
     * The full current set of entitlements. Sent for [PurchaseStore.refreshEntitlements] and on every transaction update
     * (purchase finished while the app was closed, renewal, refund, family sharing change). An empty list = owns nothing.
     */
    fun onEntitlements(entitlements: List<StoreEntitlement>)

    fun onPurchaseResult(productId: String, result: PurchaseResult)

    /** Call [onEntitlements] first, then this: the rules count a restore as found only when the entitlements gave Pro or a running trial. */
    fun onRestoreResult(result: RestoreResult)
}

/** Test and debug store: answers at once, owns what the test sets. */
class FakePurchaseStore(
    var products: List<StoreProduct> = emptyList(),
    var reachable: Boolean = true,
) : PurchaseStore {
    private var listener: PurchaseStoreListener? = null
    private val owned = mutableListOf<StoreEntitlement>()

    /** What the next [purchase] answers. */
    var purchaseResult: PurchaseResult = PurchaseResult.Success
    var restoreResult: RestoreResult? = null

    /** Time source for entitlements the fake creates itself. */
    var clock: () -> Long = { 0L }

    /** Subscription length the fake gives a bought subscription. */
    var subscriptionLengthMs: Long = 30L * 24 * 60 * 60 * 1000

    /** False = a successful purchase is reported but the entitlement list does not hold it yet (the tier flips later, see [grant]). */
    var listPurchases = true

    /** True = [purchase] records the call but does not answer until [answerPurchase] (the system sheet is still up). */
    var holdPurchases = false
    private var held: String? = null

    val purchases = mutableListOf<String>()
    var refreshCount = 0
        private set
    var loadCount = 0
        private set

    override fun setListener(listener: PurchaseStoreListener) {
        this.listener = listener
    }

    override fun loadProducts(productIds: List<String>) {
        loadCount++
        if (!reachable) listener?.onProductsFailed() else listener?.onProducts(products.filter { it.productId in productIds })
    }

    /** Test helper: the held purchase gets its answer now. */
    fun answerPurchase() {
        val id = held ?: return
        held = null
        answer(id)
    }

    override fun purchase(productId: String) {
        purchases += productId
        if (holdPurchases) held = productId else answer(productId)
    }

    private fun answer(productId: String) {
        val result = if (reachable) purchaseResult else PurchaseResult.Failed
        if (result == PurchaseResult.Success && !listPurchases) {
            listener?.onPurchaseResult(productId, result)
        } else if (result == PurchaseResult.Success) {
            val now = clock()
            owned += StoreEntitlement(
                productId = productId,
                purchasedAt = now,
                expiresAt = if (productId.contains("lifetime") || productId.contains("trial")) null else now + subscriptionLengthMs,
                renews = !(productId.contains("lifetime") || productId.contains("trial")),
            )
            listener?.onPurchaseResult(productId, result)
            listener?.onEntitlements(owned.toList())
        } else {
            listener?.onPurchaseResult(productId, result)
        }
    }

    override fun restore() {
        val result = restoreResult ?: if (!reachable) RestoreResult.Failed else if (owned.isEmpty()) RestoreResult.NothingFound else RestoreResult.Found
        if (reachable) listener?.onEntitlements(owned.toList())
        listener?.onRestoreResult(result)
    }

    override fun refreshEntitlements() {
        refreshCount++
        if (reachable) listener?.onEntitlements(owned.toList())
    }

    /** Test helper: the account owns [entitlement] and the store pushes the new set (transaction update). */
    fun grant(entitlement: StoreEntitlement) {
        owned += entitlement
        listener?.onEntitlements(owned.toList())
    }

    /** Test helper: the account owns [entitlement] but nothing is pushed (the next refresh / restore reports it). */
    fun ownSilently(entitlement: StoreEntitlement) {
        owned += entitlement
    }

    /** Test helper: refund / revoke / expiry; the store pushes the new set. */
    fun revoke(productId: String) {
        owned.removeAll { it.productId == productId }
        listener?.onEntitlements(owned.toList())
    }

    fun clearOwned() {
        owned.clear()
    }
}
