package de.crysxd.pocketknife.feature.pro

import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.Purchase.PurchaseState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayBillingMappingTest {
    private val base = PlayOfferInfo(offerId = null, offerToken = "base-token", phasePrices = listOf("2,99 €"))
    private val trialOffer = PlayOfferInfo(offerId = "intro", offerToken = "intro-token", phasePrices = listOf("0,00 €", "2,99 €"))

    private fun subscription(vararg offers: PlayOfferInfo) = PlayProductInfo(productId = "pro_monthly", isSubscription = true, offers = offers.toList())

    @Test
    fun `subscription uses the base plan offer and its recurring price`() {
        val product = subscription(trialOffer, base)
        assertEquals("base-token", PlayBillingMapping.offerFor(product)?.offerToken)
        assertEquals("2,99 €", PlayBillingMapping.priceOf(product))
    }

    @Test
    fun `without a base plan the first offer is used and the last phase is the price`() {
        val product = subscription(trialOffer)
        assertEquals("intro-token", PlayBillingMapping.offerFor(product)?.offerToken)
        assertEquals("2,99 €", PlayBillingMapping.priceOf(product))
    }

    @Test
    fun `lifetime product shows the one-time price`() {
        val product = PlayProductInfo(productId = "pro_lifetime", isSubscription = false, oneTimePrice = "49,99 €", oneTimeMicros = 49_990_000)
        assertEquals(listOf(StoreProduct("pro_lifetime", "49,99 €", priceMicros = 49_990_000)), PlayBillingMapping.toStoreProducts(listOf(product)))
    }

    @Test
    fun `a product without a price is not offered`() {
        val noOffers = subscription()
        assertNull(PlayBillingMapping.priceOf(noOffers))
        assertTrue(PlayBillingMapping.toStoreProducts(listOf(noOffers, PlayProductInfo("x", false, oneTimePrice = ""))).isEmpty())
    }

    private fun purchase(state: Int, acknowledged: Boolean = true, vararg ids: String) =
        PlayPurchaseInfo(productIds = ids.toList(), state = state, acknowledged = acknowledged, purchaseTimeMs = 1_000L)

    @Test
    fun `only purchased purchases are entitlements`() {
        val owned = PlayBillingMapping.toEntitlements(
            listOf(
                purchase(PurchaseState.PURCHASED, true, "pro_yearly"),
                purchase(PurchaseState.PENDING, false, "pro_lifetime"),
                purchase(PurchaseState.UNSPECIFIED_STATE, false, "pro_monthly"),
            ),
        )
        assertEquals(listOf(StoreEntitlement(productId = "pro_yearly", purchasedAt = 1_000L, expiresAt = null)), owned)
    }

    @Test
    fun `a purchase with several products gives one entitlement each`() {
        val owned = PlayBillingMapping.toEntitlements(listOf(purchase(PurchaseState.PURCHASED, true, "a", "b")))
        assertEquals(listOf("a", "b"), owned.map { it.productId })
    }

    @Test
    fun `only unacknowledged purchased purchases need an acknowledge`() {
        assertTrue(PlayBillingMapping.needsAcknowledge(purchase(PurchaseState.PURCHASED, false, "a")))
        assertFalse(PlayBillingMapping.needsAcknowledge(purchase(PurchaseState.PURCHASED, true, "a")))
        assertFalse(PlayBillingMapping.needsAcknowledge(purchase(PurchaseState.PENDING, false, "a")))
    }

    @Test
    fun `purchase states map to results`() {
        assertEquals(PurchaseResult.Success, PlayBillingMapping.resultOfPurchase(purchase(PurchaseState.PURCHASED, false, "a")))
        assertEquals(PurchaseResult.Pending, PlayBillingMapping.resultOfPurchase(purchase(PurchaseState.PENDING, false, "a")))
        assertEquals(PurchaseResult.Failed, PlayBillingMapping.resultOfPurchase(purchase(PurchaseState.UNSPECIFIED_STATE, false, "a")))
    }

    @Test
    fun `response codes map to results`() {
        assertEquals(PurchaseResult.Success, PlayBillingMapping.resultOfCode(BillingResponseCode.OK))
        assertEquals(PurchaseResult.Cancelled, PlayBillingMapping.resultOfCode(BillingResponseCode.USER_CANCELED))
        // Already owned is never a result by itself (the store refreshes what the account owns first)
        assertEquals(PurchaseResult.Failed, PlayBillingMapping.resultOfCode(BillingResponseCode.ITEM_ALREADY_OWNED))
        for (code in listOf(BillingResponseCode.ERROR, BillingResponseCode.BILLING_UNAVAILABLE, BillingResponseCode.DEVELOPER_ERROR, BillingResponseCode.ITEM_UNAVAILABLE, BillingResponseCode.NETWORK_ERROR)) {
            assertEquals(PurchaseResult.Failed, PlayBillingMapping.resultOfCode(code), "code $code")
        }
    }

    @Test
    fun `transient codes retry and a missing Play Store does not`() {
        assertTrue(PlayBillingMapping.isRetryable(BillingResponseCode.SERVICE_DISCONNECTED))
        assertTrue(PlayBillingMapping.isRetryable(BillingResponseCode.SERVICE_UNAVAILABLE))
        assertTrue(PlayBillingMapping.isRetryable(BillingResponseCode.NETWORK_ERROR))
        assertFalse(PlayBillingMapping.isRetryable(BillingResponseCode.BILLING_UNAVAILABLE))
        assertTrue(PlayBillingMapping.isUnavailable(BillingResponseCode.BILLING_UNAVAILABLE))
        assertTrue(PlayBillingMapping.isUnavailable(BillingResponseCode.FEATURE_NOT_SUPPORTED))
        assertFalse(PlayBillingMapping.isUnavailable(BillingResponseCode.OK))
    }

    @Test
    fun `backoff doubles and is capped`() {
        assertEquals(listOf(1_000L, 2_000L, 4_000L), (1..3).map { PlayBillingMapping.backoffMs(it) })
        assertEquals(30_000L, PlayBillingMapping.backoffMs(20))
    }

    @Test
    fun `already owned is Success only when the refreshed set holds a purchased product`() {
        val purchased = PlayBillingMapping.toEntitlements(listOf(purchase(PurchaseState.PURCHASED, true, "pro_lifetime")))
        assertEquals(PurchaseResult.Success, PlayBillingMapping.alreadyOwnedResult("pro_lifetime", purchased))
        assertEquals(PurchaseResult.Failed, PlayBillingMapping.alreadyOwnedResult("pro_yearly", purchased))
        // a pending purchase is not owned
        val pending = PlayBillingMapping.toEntitlements(listOf(purchase(PurchaseState.PENDING, false, "pro_lifetime")))
        assertEquals(PurchaseResult.Failed, PlayBillingMapping.alreadyOwnedResult("pro_lifetime", pending))
        assertEquals(PurchaseResult.Pending, PlayBillingMapping.resultOfPurchase(purchase(PurchaseState.PENDING, false, "pro_lifetime")))
    }
}
