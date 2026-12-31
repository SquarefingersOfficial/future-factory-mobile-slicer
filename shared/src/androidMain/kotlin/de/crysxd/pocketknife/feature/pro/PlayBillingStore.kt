package de.crysxd.pocketknife.feature.pro

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import io.github.aakira.napier.Napier

/**
 * Google Play Billing adapter of [PurchaseStore]. Maps Play to the Kotlin types ([PlayBillingMapping]) and
 * forwards; every rule lives in [Entitlements]. Device only: no server verification.
 *
 * Nothing connects at construction: the client is built and connected on the first call, so an unused store costs nothing. All Play callbacks
 * are posted to the main thread, which is also where this class runs its work (the listener contract allows any thread).
 * Never logs purchase tokens, order ids or account data.
 */
class PlayBillingStore(
    context: Context,
    private val activities: ActivityHolder,
) : PurchaseStore {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var listener: PurchaseStoreListener? = null
    private var client: BillingClient? = null
    private var connecting = false
    private val waiting = mutableListOf<Pending>()
    private val details = mutableMapOf<String, ProductDetails>()
    private var purchasingId: String? = null

    private class Pending(val onReady: (BillingClient) -> Unit, val onFailed: (Int) -> Unit)

    override fun setListener(listener: PurchaseStoreListener) {
        this.listener = listener
    }

    override fun loadProducts(productIds: List<String>) {
        Napier.i(tag = TAG, message = "loadProducts(${productIds.size})")
        main.post {
            withClient(
                onFailed = { code -> productsFailed(code) },
                onReady = { client -> queryDetails(client, productIds) { ok -> if (ok) deliverProducts(productIds) else productsFailed(BillingResponseCode.ERROR) } },
            )
        }
    }

    override fun purchase(productId: String) {
        Napier.i(tag = TAG, message = "purchase")
        main.post {
            val listener = listener ?: return@post
            withClient(
                onFailed = { code -> listener.onPurchaseResult(productId, PurchaseResult.Failed).also { Napier.w(tag = TAG, message = "purchase: billing unavailable (code $code)") } },
                onReady = { client ->
                    val known = details[productId]
                    if (known != null) launch(client, productId, known) else queryDetails(client, listOf(productId)) {
                        val loaded = details[productId]
                        if (loaded != null) launch(client, productId, loaded) else listener.onPurchaseResult(productId, PurchaseResult.Failed)
                    }
                },
            )
        }
    }

    override fun restore() {
        Napier.i(tag = TAG, message = "restore")
        main.post {
            val listener = listener ?: return@post
            withClient(
                onFailed = { listener.onRestoreResult(RestoreResult.Failed) },
                onReady = { client ->
                    queryOwned(client) { owned ->
                        if (owned == null) {
                            listener.onRestoreResult(RestoreResult.Failed)
                        } else {
                            val entitlements = PlayBillingMapping.toEntitlements(owned)
                            listener.onEntitlements(entitlements)
                            listener.onRestoreResult(if (entitlements.isEmpty()) RestoreResult.NothingFound else RestoreResult.Found)
                        }
                    }
                },
            )
        }
    }

    override fun refreshEntitlements() {
        main.post { sendEntitlements() }
    }

    // region purchase flow

    private fun launch(client: BillingClient, productId: String, product: ProductDetails) {
        val listener = listener ?: return
        val activity = activities.get()
        if (activity == null) {
            Napier.w(tag = TAG, message = "purchase: no Activity in the foreground")
            listener.onPurchaseResult(productId, PurchaseResult.Failed)
            return
        }
        val params = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(product)
        if (product.productType == BillingClient.ProductType.SUBS) {
            val token = PlayBillingMapping.offerFor(info(product))?.offerToken
            if (token == null) {
                Napier.w(tag = TAG, message = "purchase: subscription has no offer")
                listener.onPurchaseResult(productId, PurchaseResult.Failed)
                return
            }
            params.setOfferToken(token)
        }
        purchasingId = productId
        val result = client.launchBillingFlow(activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(params.build())).build())
        if (result.responseCode != BillingResponseCode.OK) {
            purchasingId = null
            Napier.w(tag = TAG, message = "launchBillingFlow failed (code ${result.responseCode})")
            if (result.responseCode == BillingResponseCode.ITEM_ALREADY_OWNED) resolveAlreadyOwned(productId)
            else listener.onPurchaseResult(productId, PlayBillingMapping.resultOfCode(result.responseCode))
        }
    }

    private fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) {
        val listener = listener ?: return
        val pendingId = purchasingId
        purchasingId = null
        Napier.i(tag = TAG, message = "onPurchasesUpdated(code ${result.responseCode}, ${purchases?.size ?: 0} purchases)")
        if (result.responseCode != BillingResponseCode.OK || purchases.isNullOrEmpty()) {
            when {
                result.responseCode == BillingResponseCode.ITEM_ALREADY_OWNED && pendingId != null -> resolveAlreadyOwned(pendingId)
                result.responseCode == BillingResponseCode.ITEM_ALREADY_OWNED -> sendEntitlements()
                pendingId != null -> listener.onPurchaseResult(pendingId, PlayBillingMapping.resultOfCode(result.responseCode))
            }
            return
        }
        val client = client
        for (purchase in purchases) {
            val info = info(purchase)
            if (client != null && PlayBillingMapping.needsAcknowledge(info)) acknowledge(client, purchase)
            val outcome = PlayBillingMapping.resultOfPurchase(info)
            for (id in purchase.products) listener.onPurchaseResult(id, outcome)
        }
        sendEntitlements()
    }

    /** The account already owns [productId] (Play refused a second purchase): refresh what it owns first, report Success only if it really holds the product. */
    private fun resolveAlreadyOwned(productId: String) {
        val listener = listener ?: return
        withClient(
            onFailed = { listener.onPurchaseResult(productId, PurchaseResult.Failed) },
            onReady = { client ->
                queryOwned(client) { owned ->
                    if (owned == null) {
                        listener.onPurchaseResult(productId, PurchaseResult.Failed)
                    } else {
                        val entitlements = PlayBillingMapping.toEntitlements(owned)
                        listener.onEntitlements(entitlements)
                        listener.onPurchaseResult(productId, PlayBillingMapping.alreadyOwnedResult(productId, entitlements))
                    }
                }
            },
        )
    }

    private fun acknowledge(client: BillingClient, purchase: Purchase) {
        client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()) { result ->
            // A failure is retried by the next entitlement refresh (unacknowledged purchases are listed again); Google refunds after 3 days.
            main.post {
                if (result.responseCode == BillingResponseCode.OK) Napier.i(tag = TAG, message = "purchase acknowledged")
                else Napier.w(tag = TAG, message = "acknowledge failed (code ${result.responseCode})")
            }
        }
    }

    // endregion

    // region queries

    /** Sends the current entitlements; stays silent when Play can not answer (the cached plan keeps counting, AC3). */
    private fun sendEntitlements() {
        val listener = listener ?: return
        withClient(
            onFailed = { code -> Napier.w(tag = TAG, message = "entitlements: billing unavailable (code $code)") },
            onReady = { client ->
                queryOwned(client) { owned -> if (owned != null) listener.onEntitlements(PlayBillingMapping.toEntitlements(owned)) }
            },
        )
    }

    /** Subscriptions and one-time purchases of the account; acknowledges what is still open. Null = a query failed. */
    private fun queryOwned(client: BillingClient, done: (List<PlayPurchaseInfo>?) -> Unit) {
        val all = mutableListOf<PlayPurchaseInfo>()
        var failed = false
        var remaining = 2
        for (type in listOf(BillingClient.ProductType.SUBS, BillingClient.ProductType.INAPP)) {
            client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build()) { result, purchases ->
                // Play calls back on its own thread; the shared lists and the listener are only touched on the main thread.
                main.post {
                    if (result.responseCode == BillingResponseCode.OK) {
                        for (purchase in purchases) {
                            val info = info(purchase)
                            if (PlayBillingMapping.needsAcknowledge(info)) acknowledge(client, purchase)
                            all += info
                        }
                    } else {
                        Napier.w(tag = TAG, message = "queryPurchases($type) failed (code ${result.responseCode})")
                        failed = true
                    }
                    if (--remaining == 0) done(if (failed) null else all)
                }
            }
        }
    }

    /** Fills [details] for [productIds] (subscriptions and one-time products; the id decides which query finds it). [done] gets false when both failed. */
    private fun queryDetails(client: BillingClient, productIds: List<String>, done: (Boolean) -> Unit) {
        var succeeded = false
        var remaining = 2
        for (type in listOf(BillingClient.ProductType.SUBS, BillingClient.ProductType.INAPP)) {
            val products = productIds.distinct().map { id -> QueryProductDetailsParams.Product.newBuilder().setProductId(id).setProductType(type).build() }
            if (products.isEmpty()) {
                if (--remaining == 0) done(succeeded)
                continue
            }
            client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(products).build()) { result, found ->
                main.post {
                    if (result.responseCode == BillingResponseCode.OK) {
                        succeeded = true
                        for (detail in found.productDetailsList) details[detail.productId] = detail
                    } else {
                        Napier.w(tag = TAG, message = "queryProductDetails($type) failed (code ${result.responseCode})")
                    }
                    if (--remaining == 0) done(succeeded)
                }
            }
        }
    }

    private fun deliverProducts(productIds: List<String>) {
        val wanted = productIds.toSet()
        listener?.onProducts(PlayBillingMapping.toStoreProducts(details.values.filter { it.productId in wanted }.map(::info)))
    }

    private fun productsFailed(code: Int) {
        Napier.w(tag = TAG, message = "products not available (code $code)")
        listener?.onProductsFailed()
    }

    // endregion

    // region connection

    /** Runs [onReady] with a connected client, connecting (with backoff for transient errors) when needed; [onFailed] gets the response code. */
    private fun withClient(onFailed: (Int) -> Unit, onReady: (BillingClient) -> Unit) {
        val current = client
        if (current != null && current.isReady) {
            onReady(current)
            return
        }
        waiting += Pending(onReady = onReady, onFailed = onFailed)
        if (!connecting) connect(attempt = 1)
    }

    private fun connect(attempt: Int) {
        connecting = true
        val billing = client ?: BillingClient.newBuilder(appContext)
            .setListener { result, purchases -> main.post { onPurchasesUpdated(result, purchases) } }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().enablePrepaidPlans().build())
            .build()
            .also { client = it }
        billing.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                main.post {
                    val code = result.responseCode
                    when {
                        code == BillingResponseCode.OK -> {
                            connecting = false
                            Napier.i(tag = TAG, message = "billing connected")
                            val ready = waiting.toList()
                            waiting.clear()
                            ready.forEach { it.onReady(billing) }
                        }
                        PlayBillingMapping.isRetryable(code) && attempt < PlayBillingMapping.MAX_CONNECT_ATTEMPTS -> {
                            Napier.w(tag = TAG, message = "billing connect failed (code $code), retry ${attempt + 1}")
                            main.postDelayed({ connect(attempt + 1) }, PlayBillingMapping.backoffMs(attempt))
                        }
                        else -> {
                            // BILLING_UNAVAILABLE (no Play Store) and friends: the app keeps working Free.
                            connecting = false
                            Napier.w(tag = TAG, message = "billing unavailable (code $code${if (PlayBillingMapping.isUnavailable(code)) ", no Play billing" else ""})")
                            val failed = waiting.toList()
                            waiting.clear()
                            failed.forEach { it.onFailed(code) }
                        }
                    }
                }
            }

            override fun onBillingServiceDisconnected() {
                // The next call reconnects (isReady is false again); nothing runs in the background meanwhile.
                Napier.w(tag = TAG, message = "billing service disconnected")
            }
        })
    }

    // endregion

    private fun info(product: ProductDetails): PlayProductInfo {
        val subscription = product.productType == BillingClient.ProductType.SUBS
        return PlayProductInfo(
            productId = product.productId,
            isSubscription = subscription,
            oneTimePrice = product.oneTimePurchaseOfferDetails?.formattedPrice.orEmpty(),
            oneTimeMicros = product.oneTimePurchaseOfferDetails?.priceAmountMicros ?: 0,
            offers = product.subscriptionOfferDetails.orEmpty().map { offer ->
                PlayOfferInfo(
                    offerId = offer.offerId,
                    offerToken = offer.offerToken,
                    phasePrices = offer.pricingPhases.pricingPhaseList.map { it.formattedPrice },
                )
            },
        )
    }

    private fun info(purchase: Purchase) = PlayPurchaseInfo(
        productIds = purchase.products,
        state = purchase.purchaseState,
        acknowledged = purchase.isAcknowledged,
        purchaseTimeMs = purchase.purchaseTime,
        autoRenewing = purchase.isAutoRenewing,
    )

    private companion object {
        const val TAG = "PlayBillingStore"
    }
}
