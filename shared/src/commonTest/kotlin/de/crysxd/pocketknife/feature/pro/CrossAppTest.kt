package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.feature.print.FakeOctoApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class FakeCrossApp(initial: CrossAppTier = CrossAppTier.None) : CrossAppSource {
    private val mutableTier = MutableStateFlow(initial)
    override val tier: StateFlow<CrossAppTier> = mutableTier
    private val mutableRead = MutableStateFlow(true)
    override val read: StateFlow<Boolean> = mutableRead
    var refreshes = 0

    fun setRead(done: Boolean) {
        mutableRead.value = done
    }

    override fun refresh() {
        refreshes++
    }

    fun set(tier: CrossAppTier) {
        mutableTier.value = tier
    }
}

/** Cross-app Lifetime discount: X1 (tiers), X3 / P5 (own status), X4 (product choice), P1 (config). */
class CrossAppTest {
    private fun owner(installed: Boolean = true, document: String? = null) = RawOwner(installed = installed, document = document)
    private fun doc(lifetime: Boolean, v: Int = 1) = """{"v":$v,"lifetime":$lifetime,"updatedAt":1795000000000}"""

    // region X1

    @Test
    fun `X1 not detected is None`() {
        assertEquals(CrossAppTier.None, OwnerStatus.tierOf(owner(installed = false)))
    }

    @Test
    fun `X1 a status from an app that is no longer installed never counts`() {
        assertEquals(CrossAppTier.None, OwnerStatus.tierOf(owner(installed = false, document = doc(lifetime = true))))
    }

    @Test
    fun `X1 detected with lifetime true is Lifetime`() {
        assertEquals(CrossAppTier.Lifetime, OwnerStatus.tierOf(owner(document = doc(lifetime = true))))
        // unknown fields are ignored, the age of the status does not matter
        assertEquals(CrossAppTier.Lifetime, OwnerStatus.tierOf(owner(document = """{"v":1,"lifetime":true,"updatedAt":1,"extra":"x"}""")))
    }

    @Test
    fun `X1 detected without a usable status is Installed`() {
        assertEquals(CrossAppTier.Installed, OwnerStatus.tierOf(owner(document = null)))
        assertEquals(CrossAppTier.Installed, OwnerStatus.tierOf(owner(document = doc(lifetime = false))))
        assertEquals(CrossAppTier.Installed, OwnerStatus.tierOf(owner(document = doc(lifetime = true, v = 2))))
        assertEquals(CrossAppTier.Installed, OwnerStatus.tierOf(owner(document = doc(lifetime = true, v = 0))))
        assertEquals(CrossAppTier.Installed, OwnerStatus.tierOf(owner(document = "not json")))
        assertEquals(CrossAppTier.Installed, OwnerStatus.tierOf(owner(document = """{"v":1,"lifetime":"yes"}""")))
        assertEquals(CrossAppTier.Installed, OwnerStatus.tierOf(owner(document = "")))
    }

    @Test
    fun `X2 the discount reads the bridge on refresh and updates the tier`() {
        val bridge = FakeOctoApp()
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        val discount = CrossAppDiscount(bridge = bridge, scope = scope, ioDispatcher = Dispatchers.Unconfined)
        assertEquals(CrossAppTier.None, discount.tier.value)
        bridge.owner = owner(document = doc(lifetime = true))
        discount.refresh()
        assertEquals(CrossAppTier.Lifetime, discount.tier.value)
        bridge.owner = owner(installed = false)
        discount.refresh()
        assertEquals(CrossAppTier.None, discount.tier.value)
        assertEquals(2, bridge.ownerReads)
        bridge.ownerFailure = IllegalStateException("boom")
        bridge.owner = owner(document = doc(lifetime = true))
        discount.refresh()
        assertEquals(CrossAppTier.None, discount.tier.value)
        scope.cancel()
    }

    // endregion

    // region X3 / P5

    @Test
    fun `P5 the document holds only the version the flag and the time`() {
        assertEquals("""{"v":1,"lifetime":true,"updatedAt":42}""", OwnerStatus.document(lifetime = true, now = 42))
        assertEquals(true, OwnerStatus.parse(OwnerStatus.document(lifetime = true, now = 1)))
        assertEquals(false, OwnerStatus.parse(OwnerStatus.document(lifetime = false, now = 1)))
    }

    private fun publisherOf(h: ProHarness, bridge: FakeOctoApp): OwnerStatusPublisher =
        OwnerStatusPublisher(bridge = bridge, state = h.entitlements.state, clock = { h.now }, scope = h.scope, ioDispatcher = Dispatchers.Unconfined)

    private fun FakeOctoApp.last() = OwnerStatus.parse(ownerWrites.last())

    @Test
    fun `P5 lifetime from the store writes true and a refund writes false again`() {
        val h = ProHarness()
        val bridge = FakeOctoApp()
        publisherOf(h, bridge).start()
        assertEquals(false, bridge.last())
        h.store.grant(StoreEntitlement(productId = "pro_lifetime", purchasedAt = h.now, expiresAt = null))
        assertEquals(true, bridge.last())
        h.store.revoke("pro_lifetime")
        assertEquals(false, bridge.last())
        h.close()
    }

    @Test
    fun `P5 a discount product counts as lifetime`() {
        val h = ProHarness()
        val bridge = FakeOctoApp()
        publisherOf(h, bridge).start()
        h.store.grant(StoreEntitlement(productId = "pro_lifetime_octoapp_30", purchasedAt = h.now, expiresAt = null))
        assertEquals(true, bridge.last())
        h.close()
    }

    @Test
    fun `P5 trial subscriptions and the beta unlock write false`() {
        val trial = ProHarness()
        val trialBridge = FakeOctoApp()
        publisherOf(trial, trialBridge).start()
        trial.entitlements.purchase(ConfigPlan.Trial)
        assertEquals(ProTier.Trial, trial.state.tier)
        assertEquals(false, trialBridge.last())
        trial.close()

        val sub = ProHarness()
        val subBridge = FakeOctoApp()
        publisherOf(sub, subBridge).start()
        sub.store.grant(sub(id = "pro_yearly", now = sub.now))
        assertEquals(ProPlan.Yearly, sub.state.plan)
        assertEquals(false, subBridge.last())
        sub.close()

        val beta = ProHarness(unlocked = true)
        val betaBridge = FakeOctoApp()
        publisherOf(beta, betaBridge).start()
        assertEquals(ProTier.Pro, beta.state.tier)
        assertEquals(false, betaBridge.last())
        beta.close()
    }

    @Test
    fun `P5 unchanged state is written once`() {
        val h = ProHarness()
        val bridge = FakeOctoApp()
        publisherOf(h, bridge).start()
        h.foreground()
        h.foreground()
        assertEquals(1, bridge.ownerWrites.size)
        h.close()
    }

    // endregion

    // region X4

    private fun choose(
        own: String? = "own",
        sale: String? = null,
        discount: String? = null,
        micros: Map<String, Long>,
        priced: Set<String> = micros.keys + listOfNotNull(own, sale, discount),
    ) = LifetimeChoice.choose(own = own, sale = sale, discount = discount, priced = { it in priced }, micros = { micros[it] })

    @Test
    fun `X4 the cheapest by micros wins`() {
        assertEquals("sale", choose(sale = "sale", discount = "disc", micros = mapOf("own" to 50, "sale" to 30, "disc" to 40))?.id)
        assertEquals("disc", choose(sale = "sale", discount = "disc", micros = mapOf("own" to 50, "sale" to 45, "disc" to 40))?.id)
        assertEquals("own", choose(sale = "sale", discount = "disc", micros = mapOf("own" to 50, "sale" to 55, "disc" to 60))?.id)
    }

    @Test
    fun `X4 ties go sale then discount then own`() {
        assertEquals("sale", choose(sale = "sale", discount = "disc", micros = mapOf("own" to 40, "sale" to 40, "disc" to 40))?.id)
        assertEquals("disc", choose(discount = "disc", micros = mapOf("own" to 40, "disc" to 40))?.id)
        assertEquals("disc", choose(sale = "sale", discount = "disc", micros = mapOf("own" to 50, "sale" to 60, "disc" to 40))?.id)
        assertEquals(LifetimeChoice.Kind.Discount, choose(discount = "disc", micros = mapOf("own" to 40, "disc" to 40))?.kind)
    }

    @Test
    fun `X4 a product without a price or an amount does not count`() {
        // discount not sold by the store
        assertEquals("own", choose(discount = "disc", micros = mapOf("own" to 50), priced = setOf("own"))?.id)
        // discount sold without an amount
        assertEquals("own", choose(discount = "disc", micros = mapOf("own" to 50, "disc" to 0))?.id)
        assertEquals("own", choose(discount = "disc", micros = mapOf("own" to 50))?.id)
        // the discount competes against a known own price even when the own amount is unknown: only known ones count
        assertEquals("disc", choose(discount = "disc", micros = mapOf("disc" to 40))?.id)
    }

    @Test
    fun `X4 a running sale without an amount keeps selling as before nothing known falls back to sale then own`() {
        assertEquals("sale", choose(sale = "sale", micros = mapOf("own" to 50, "sale" to 0))?.id)
        assertEquals("sale", choose(sale = "sale", micros = emptyMap(), priced = emptySet())?.id)
        assertEquals("own", choose(discount = "disc", micros = emptyMap(), priced = emptySet())?.id)
        assertNull(choose(own = null, micros = emptyMap()))
    }

    // endregion

    // region P1

    @Test
    fun `P1 the bundled config has both discount products for both stores`() {
        val config = AppConfig.bundled()
        for (store in StoreKind.entries) {
            assertEquals("pro_lifetime_octoapp_10", config.crossAppIdOf(store, CrossAppTier.Installed))
            assertEquals("pro_lifetime_octoapp_30", config.crossAppIdOf(store, CrossAppTier.Lifetime))
            assertNull(config.crossAppIdOf(store, CrossAppTier.None))
            assertEquals(ConfigPlan.Lifetime, config.planOf(store, "pro_lifetime_octoapp_10"))
            assertEquals(ConfigPlan.Lifetime, config.planOf(store, "pro_lifetime_octoapp_30"))
            assertTrue("pro_lifetime_octoapp_10" in config.productIds(store))
            assertTrue("pro_lifetime_octoapp_30" in config.productIds(store))
        }
        assertNull(config.purchase.crossApp?.installed?.tag)
    }

    @Test
    fun `P1 a missing section or id means no discount for that tier`() {
        val none = AppConfig.parse("""{"version":1,"purchase":{}}""").getOrThrow()
        assertNull(none.crossAppIdOf(StoreKind.GooglePlay, CrossAppTier.Installed))
        assertFalse(none.productIds(StoreKind.GooglePlay).any { it.contains("octoapp") })
        val half = AppConfig.parse("""{"version":1,"purchase":{"crossApp":{"lifetime":{"android":"x30","ios":""}}}}""").getOrThrow()
        assertNull(half.crossAppIdOf(StoreKind.GooglePlay, CrossAppTier.Installed))
        assertEquals("x30", half.crossAppIdOf(StoreKind.GooglePlay, CrossAppTier.Lifetime))
        assertNull(half.crossAppIdOf(StoreKind.AppStore, CrossAppTier.Lifetime))
        assertTrue("x30" in half.productIds(StoreKind.GooglePlay))
    }

    // endregion

    // region caller policy

    @Test
    fun `the OctoApp caller policy accepts the upload cert and the debug cert only in debug builds`() {
        assertTrue(OctoAppCallerPolicy.isAllowed(listOf(OctoAppCallerPolicy.OCTOAPP_UPLOAD_CERTIFICATE.lowercase().replace(":", "")), debugBuild = false))
        assertFalse(OctoAppCallerPolicy.isAllowed(listOf(OctoAppCallerPolicy.OCTOAPP_DEBUG_CERTIFICATE), debugBuild = false))
        assertTrue(OctoAppCallerPolicy.isAllowed(listOf(OctoAppCallerPolicy.OCTOAPP_DEBUG_CERTIFICATE), debugBuild = true))
        assertFalse(OctoAppCallerPolicy.isAllowed(listOf("00:11"), debugBuild = true))
        assertFalse(OctoAppCallerPolicy.isAllowed(emptyList(), debugBuild = true))
    }

    @Test
    fun `OctoApp from Play is allowed in release builds and a blank value never matches`() {
        assertTrue(OctoAppCallerPolicy.isAllowed(listOf(OctoAppCallerPolicy.OCTOAPP_PLAY_CERTIFICATE), debugBuild = false))
        assertFalse(OctoAppCallerPolicy.isAllowed(listOf(""), debugBuild = false))
        assertEquals(2, OctoAppCallerPolicy.allowlist(debugBuild = false).size)
    }

    // endregion
}
