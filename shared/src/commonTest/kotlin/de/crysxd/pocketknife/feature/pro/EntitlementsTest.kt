package de.crysxd.pocketknife.feature.pro

import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EntitlementsTest {
    private val open = mutableListOf<ProHarness>()

    private fun harness(
        storeKind: StoreKind = StoreKind.GooglePlay,
        trial: TrialSource = LocalTrialSource(),
        unlocked: Boolean = false,
        prefs: ProPrefs = InMemoryProPrefs(),
    ) = ProHarness(storeKind = storeKind, trial = trial, unlocked = unlocked, prefs = prefs).also { open += it }

    @AfterTest
    fun cleanup() = open.forEach { it.close() }

    @Test
    fun `AC1 active subscription is Pro`() {
        val h = harness()
        h.store.grant(sub("pro_monthly", h.now))
        assertEquals(ProTier.Pro, h.state.tier)
        assertEquals(ProPlan.Monthly, h.state.plan)
        assertTrue(!h.state.showBadges)
    }

    @Test
    fun `AC1 yearly beats monthly and lifetime beats both`() {
        val h = harness()
        h.store.grant(sub("pro_monthly", h.now))
        h.store.grant(sub("pro_yearly", h.now, 365))
        assertEquals(ProPlan.Yearly, h.state.plan)
        h.store.grant(lifetime(h.now))
        assertEquals(ProPlan.Lifetime, h.state.plan)
    }

    @Test
    fun `AC26 lifetime with a subscription that still renews is flagged and the subscriber product unlocks Lifetime`() {
        val h = harness()
        h.store.grant(StoreEntitlement(productId = "pro_yearly", purchasedAt = h.now, expiresAt = h.now + 365 * DAY, renews = true))
        assertTrue(h.state.subscriptionRenews)
        h.store.grant(StoreEntitlement(productId = "pro_lifetime_from_yearly", purchasedAt = h.now, expiresAt = null))
        assertEquals(ProPlan.Lifetime, h.state.plan)
        assertTrue(h.state.subscriptionRenews)
        // Cancelled: the store keeps listing it until the period ends, but it no longer renews.
        h.store.revoke("pro_yearly")
        h.store.grant(StoreEntitlement(productId = "pro_yearly", purchasedAt = h.now, expiresAt = h.now + 365 * DAY, renews = false))
        assertFalse(h.state.subscriptionRenews)
        assertEquals(ProPlan.Lifetime, h.state.plan)
    }

    @Test
    fun `AC1 lifetime purchase is Pro and never expires`() {
        val h = harness()
        h.store.grant(lifetime(h.now))
        h.foreground(after = 1000 * DAY)
        assertEquals(ProTier.Pro, h.state.tier)
        assertEquals(ProPlan.Lifetime, h.state.plan)
    }

    @Test
    fun `AC1 ended subscription is Free once the store stops listing it`() {
        val h = harness()
        h.store.grant(sub("pro_monthly", h.now, lengthDays = 30))
        h.advance(31 * DAY)
        h.store.revoke("pro_monthly")
        h.entitlements.onAppForegrounded()
        assertEquals(ProTier.Free, h.state.tier)
    }

    @Test
    fun `AC1 a subscription the store still lists past its end stays Pro billing grace period`() {
        val h = harness(storeKind = StoreKind.AppStore, trial = StoreTrialSource())
        h.store.grant(sub("pro_monthly", h.now, lengthDays = 30))
        h.advance(31 * DAY)
        h.entitlements.onAppForegrounded()
        assertEquals(ProTier.Pro, h.state.tier, "the store's list decides, not our own expiry check")
        h.store.revoke("pro_monthly")
        assertEquals(ProTier.Free, h.state.tier)
    }

    @Test
    fun `AC1 trial younger than 72 hours is Trial and ends at start plus 72 hours`() {
        val h = harness()
        val start = h.now
        h.entitlements.purchase(ConfigPlan.Trial)
        assertEquals(ProTier.Trial, h.state.tier)
        assertEquals(start + 72 * HOUR, h.state.trialEndsAt)
        assertTrue(h.state.showBadges)
        h.foreground(after = 71 * HOUR)
        assertEquals(ProTier.Trial, h.state.tier)
        h.foreground(after = 2 * HOUR)
        assertEquals(ProTier.Free, h.state.tier)
        assertNull(h.state.trialEndsAt)
    }

    @Test
    fun `AC1 iOS trial start is the store transaction date`() {
        val h = harness(storeKind = StoreKind.AppStore, trial = StoreTrialSource())
        h.store.grant(StoreEntitlement(productId = "pro_trial_3d", purchasedAt = h.now - 10 * HOUR, expiresAt = null))
        assertEquals(ProTier.Trial, h.state.tier)
        assertEquals(h.now - 10 * HOUR + 72 * HOUR, h.state.trialEndsAt)
        assertFalse(h.state.trialAvailable)
    }

    @Test
    fun `AC1 no entitlement and no trial is Free with the trial available`() {
        val h = harness()
        h.entitlements.onAppStarted()
        assertEquals(ProTier.Free, h.state.tier)
        assertTrue(h.state.trialAvailable)
        assertTrue(h.state.showBadges)
        assertFalse(h.state.lapsed)
    }

    @Test
    fun `AC2 the trial can be started once on Android`() {
        val h = harness()
        h.entitlements.purchase(ConfigPlan.Trial)
        val start = h.state.trialEndsAt!! - 72 * HOUR
        assertEquals(PurchaseResult.Success, h.entitlements.purchaseOutcome.value?.result)
        h.foreground(after = 80 * HOUR)
        assertFalse(h.state.trialAvailable)
        h.entitlements.purchase(ConfigPlan.Trial)
        assertEquals(PurchaseResult.Failed, h.entitlements.purchaseOutcome.value?.result)
        assertEquals(ProTier.Free, h.state.tier)
        assertEquals(start, (h.prefs.trialStartedAt))
    }

    @Test
    fun `AC2 iOS trial survives a reinstall because the store keeps it`() {
        val first = harness(storeKind = StoreKind.AppStore, trial = StoreTrialSource())
        first.store.grant(StoreEntitlement("pro_trial_3d", first.now, null))
        first.advance(100 * HOUR)
        // reinstall: empty prefs, the store still reports the trial item
        val second = harness(storeKind = StoreKind.AppStore, trial = StoreTrialSource())
        second.now = first.now
        second.store.grant(StoreEntitlement("pro_trial_3d", first.now - 100 * HOUR, null))
        assertEquals(ProTier.Free, second.state.tier)
        assertFalse(second.state.trialAvailable)
    }

    @Test
    fun `AC2 trial plan is bought through the store item on iOS`() {
        val h = harness(storeKind = StoreKind.AppStore, trial = StoreTrialSource())
        h.entitlements.purchase(ConfigPlan.Trial)
        assertEquals(listOf("pro_trial_3d"), h.store.purchases)
        assertEquals(ProTier.Trial, h.state.tier)
    }

    @Test
    fun `AC3 last known Pro is used offline and a store answer that differs wins`() {
        val prefs = InMemoryProPrefs()
        val first = harness(prefs = prefs)
        first.store.grant(sub("pro_yearly", first.now, 365))
        assertEquals("Yearly", prefs.cachedPlan)

        // next start, the store has not answered yet
        val second = harness(prefs = prefs)
        second.now = first.now
        assertEquals(ProTier.Pro, second.state.tier)
        assertEquals(ProPlan.Yearly, second.state.plan)

        // refund: the store answers with nothing
        second.store.clearOwned()
        second.entitlements.onAppForegrounded()
        assertEquals(ProTier.Free, second.state.tier)
        assertNull(prefs.cachedPlan)
    }

    @Test
    fun `AC3 cached subscription is trusted only a few days past its end`() {
        val prefs = InMemoryProPrefs()
        val first = harness(prefs = prefs)
        first.store.grant(sub("pro_monthly", first.now, 30))
        val offline = harness(prefs = prefs)
        offline.store.reachable = false
        offline.now = first.now + 32 * DAY
        offline.entitlements.onAppForegrounded()
        assertEquals(ProTier.Pro, offline.state.tier)
        offline.advance(2 * DAY)
        offline.entitlements.onAppForegrounded()
        assertEquals(ProTier.Free, offline.state.tier)
    }

    @Test
    fun `AC3 the trial ends by the clock even offline`() {
        val h = harness()
        h.store.reachable = false
        h.entitlements.purchase(ConfigPlan.Trial)
        assertEquals(ProTier.Trial, h.state.tier)
        h.foreground(after = 73 * HOUR)
        assertEquals(ProTier.Free, h.state.tier)
    }

    @Test
    fun `AC3 app start and foreground re-check the store`() {
        val h = harness()
        h.entitlements.onAppStarted()
        assertEquals(1, h.store.refreshCount)
        assertEquals(1, h.store.loadCount)
        h.entitlements.onAppForegrounded()
        assertEquals(2, h.store.refreshCount)
    }

    @Test
    fun `AC4 trial end sets lapsed and Pro again unlocks at once`() {
        val h = harness()
        h.entitlements.purchase(ConfigPlan.Trial)
        assertFalse(h.state.lapsed)
        h.foreground(after = 73 * HOUR)
        assertTrue(h.state.lapsed)
        assertEquals(ProTier.Free, h.state.tier)
        h.store.grant(sub("pro_monthly", h.now))
        assertEquals(ProTier.Pro, h.state.tier)
        assertFalse(h.state.lapsed)
    }

    @Test
    fun `AC4 lapse is remembered across restarts`() {
        val prefs = InMemoryProPrefs()
        val first = harness(prefs = prefs)
        first.store.grant(sub("pro_monthly", first.now, 30))
        val second = harness(prefs = prefs)
        second.now = first.now + 40 * DAY
        second.entitlements.onAppStarted()
        assertEquals(ProTier.Free, second.state.tier)
        assertTrue(second.state.lapsed)
    }

    @Test
    fun `AC4 refund after a purchase lapses`() {
        val h = harness()
        h.store.grant(lifetime(h.now))
        h.store.revoke("pro_lifetime")
        assertTrue(h.state.lapsed)
    }

    @Test
    fun `AC13 purchase asks the store for the plan product and reports the result`() {
        val h = harness()
        h.entitlements.purchase(ConfigPlan.Yearly)
        assertEquals(listOf("pro_yearly"), h.store.purchases)
        val outcome = assertNotNull(h.entitlements.purchaseOutcome.value)
        assertEquals(ConfigPlan.Yearly, outcome.plan)
        assertEquals(PurchaseResult.Success, outcome.result)
        assertEquals(ProPlan.Yearly, h.state.plan)
    }

    @Test
    fun `AC13 cancelled and pending purchases change nothing`() {
        val h = harness()
        h.store.purchaseResult = PurchaseResult.Cancelled
        h.entitlements.purchase(ConfigPlan.Monthly)
        assertEquals(PurchaseResult.Cancelled, h.entitlements.purchaseOutcome.value?.result)
        h.store.purchaseResult = PurchaseResult.Pending
        h.entitlements.purchase(ConfigPlan.Monthly)
        assertEquals(PurchaseResult.Pending, h.entitlements.purchaseOutcome.value?.result)
        assertEquals(ProTier.Free, h.state.tier)
    }

    @Test
    fun `AC14 restore reports found and none`() {
        val h = harness()
        h.entitlements.restore()
        assertEquals(RestoreResult.NothingFound, h.entitlements.restoreOutcome.value?.result)
        h.store.grant(lifetime(h.now))
        h.entitlements.restore()
        assertEquals(RestoreResult.Found, h.entitlements.restoreOutcome.value?.result)
    }

    @Test
    fun `AC12 prices load from the store and a failure is reported`() {
        val h = harness()
        h.store.products = listOf(StoreProduct("pro_monthly", "1,99 EUR"), StoreProduct("other", "x"))
        h.entitlements.loadProducts()
        assertEquals(mapOf("pro_monthly" to "1,99 EUR"), h.entitlements.prices.value.prices)
        h.store.reachable = false
        h.entitlements.loadProducts()
        assertTrue(h.entitlements.prices.value.failed)
        assertFalse(h.entitlements.prices.value.loaded)
    }

    @Test
    fun `AC21 unlocked build is Pro without badges and stores nothing`() {
        val prefs = InMemoryProPrefs()
        val h = harness(unlocked = true, prefs = prefs)
        assertEquals(ProTier.Pro, h.state.tier)
        assertFalse(h.state.showBadges)
        assertTrue(h.state.entitled)
        assertFalse(prefs.everEntitled)
        assertNull(prefs.cachedPlan)
    }

    @Test
    fun `AC21 debug override pro trial free lapsed`() {
        val h = harness()
        h.entitlements.applyDebugTokens("newProject,pro")
        assertEquals(ProTier.Pro, h.state.tier)
        h.entitlements.applyDebugTokens("trial")
        assertEquals(ProTier.Trial, h.state.tier)
        assertNotNull(h.state.trialEndsAt)
        h.entitlements.applyDebugTokens("lapsed")
        assertEquals(ProTier.Free, h.state.tier)
        assertTrue(h.state.lapsed)
        h.entitlements.applyDebugTokens("free")
        assertEquals(ProTier.Free, h.state.tier)
        assertFalse(h.state.lapsed)
        assertTrue(h.state.trialAvailable)
        // nothing was persisted by the forced tiers
        assertFalse(h.prefs.everEntitled)
        assertTrue(Entitlements.hasDebugToken("a,lapsed"))
        assertFalse(Entitlements.hasDebugToken("newProject,slice"))
    }

    @Test
    fun `edge clock moved before the trial start ends the trial`() {
        val h = harness()
        h.entitlements.purchase(ConfigPlan.Trial)
        h.foreground(after = -2 * HOUR)
        assertEquals(ProTier.Free, h.state.tier)
        assertFalse(h.state.trialAvailable)
    }

    @Test
    fun `edge a bought sale product keeps unlocking after the sale left the config`() {
        val h = harness()
        h.store.grant(sub("pro_yearly_sale", h.now, 365))
        // the product is unknown to the bundled config: no unlock
        assertEquals(ProTier.Free, h.state.tier)
        val saleJson = """{"version":1,"purchase":{"android":{"monthly":"pro_monthly","yearly":"pro_yearly","lifetime":"pro_lifetime"},
            "ios":{"monthly":"pro_monthly","yearly":"pro_yearly","lifetime":"pro_lifetime"},
            "sale":{"plan":"yearly","android":"pro_yearly_sale","ios":"pro_yearly_sale","endsAt":"2000-01-01T00:00:00Z"}}}"""
        h.http.body = saleJson
        h.entitlements.onAppStarted()
        assertEquals(ProPlan.Yearly, h.state.plan)
    }

    // region review findings

    private fun configWith(h: ProHarness, json: String) {
        h.http.body = json
        // fetched when stale (the first call, or a day later)
        runTest { h.appConfig.refreshIfStale() }
    }

    private fun saleConfig(withSale: Boolean) = """{"version":1,"purchase":{
        "android":{"monthly":"pro_monthly","yearly":"pro_yearly","lifetime":"pro_lifetime"},
        "ios":{"trial":"pro_trial_3d","monthly":"pro_monthly","yearly":"pro_yearly","lifetime":"pro_lifetime"}
        ${if (withSale) ""","sale":{"plan":"lifetime","android":"lifetime_sale","ios":"lifetime_sale"}""" else ""}}}"""

    @Test
    fun `a sale product keeps unlocking after the sale left the config`() {
        val prefs = InMemoryProPrefs()
        val h = harness(prefs = prefs)
        configWith(h, saleConfig(withSale = true))
        h.store.grant(StoreEntitlement(productId = "lifetime_sale", purchasedAt = h.now, expiresAt = null))
        assertEquals(ProPlan.Lifetime, h.state.plan)
        assertEquals("lifetime", prefs.productPlans["lifetime_sale"])

        // a day later the sale is gone from the downloaded file
        h.advance(2 * DAY)
        configWith(h, saleConfig(withSale = false))
        h.entitlements.onAppForegrounded()
        assertEquals(ProPlan.Lifetime, h.state.plan, "learned mapping")

        // and after a restart (new instance, same prefs, store not answered yet)
        val restarted = harness(prefs = prefs)
        restarted.store.grant(StoreEntitlement(productId = "lifetime_sale", purchasedAt = h.now, expiresAt = null))
        assertEquals(ProPlan.Lifetime, restarted.state.plan)
    }

    @Test
    fun `past sales listed in the config unlock too and an old file without them still parses`() {
        val config = AppConfig.parse(
            """{"version":1,"purchase":{"android":{"monthly":"m","yearly":"y","lifetime":"l"},
            "sales":[{"plan":"yearly","android":"y_old"}]}}""",
        ).getOrThrow()
        assertEquals(ConfigPlan.Yearly, config.planOf(StoreKind.GooglePlay, "y_old"))
        assertTrue(AppConfig.parse("""{"version":1,"purchase":{}}""").getOrThrow().purchase.sales.isEmpty())
    }

    @Test
    fun `a downloaded config can not remap a bundled product id to a bigger plan`() {
        val h = harness()
        configWith(h, """{"version":1,"purchase":{"android":{"monthly":"pro_yearly","yearly":"pro_yearly","lifetime":"pro_monthly"}}}""")
        h.store.grant(sub("pro_monthly", h.now))
        assertEquals(ProPlan.Monthly, h.state.plan, "pro_monthly stays Monthly, not Lifetime")
    }

    @Test
    fun `the iOS trial item never becomes Pro whatever the downloaded config says`() {
        val h = harness(storeKind = StoreKind.AppStore, trial = StoreTrialSource())
        configWith(h, """{"version":1,"purchase":{"ios":{"trial":"x","monthly":"pro_monthly","yearly":"pro_yearly","lifetime":"pro_trial_3d"}}}""")
        h.store.grant(StoreEntitlement(productId = "pro_trial_3d", purchasedAt = h.now, expiresAt = null))
        assertEquals(ProTier.Trial, h.state.tier)
        assertNull(h.state.plan)
    }

    @Test
    fun `a downloaded config can add a new product id`() {
        val h = harness()
        configWith(h, saleConfig(withSale = true))
        h.store.grant(StoreEntitlement(productId = "lifetime_sale", purchasedAt = h.now, expiresAt = null))
        assertEquals(ProPlan.Lifetime, h.state.plan)
    }

    @Test
    fun `a cached subscription without a known end is trusted 7 days after the store last listed it`() {
        val prefs = InMemoryProPrefs()
        val first = harness(prefs = prefs)
        // Android: Play reports no period end
        first.store.grant(StoreEntitlement(productId = "pro_monthly", purchasedAt = first.now, expiresAt = null))
        assertEquals(first.now, prefs.cachedPlanConfirmedAt)

        val offline = harness(prefs = prefs)
        offline.store.reachable = false
        offline.now = first.now + 6 * DAY
        offline.entitlements.onAppForegrounded()
        assertEquals(ProTier.Pro, offline.state.tier, "6 days: still trusted")
        offline.advance(2 * DAY)
        offline.entitlements.onAppForegrounded()
        assertEquals(ProTier.Free, offline.state.tier, "8 days without the store: not trusted")
    }

    @Test
    fun `a store answer renews the 7 days and lifetime is trusted forever`() {
        val prefs = InMemoryProPrefs()
        val first = harness(prefs = prefs)
        first.store.grant(StoreEntitlement(productId = "pro_yearly", purchasedAt = first.now, expiresAt = null))
        first.advance(5 * DAY)
        first.entitlements.onAppForegrounded() // the store lists it again
        assertEquals(first.now, prefs.cachedPlanConfirmedAt)
        val offline = harness(prefs = prefs)
        offline.store.reachable = false
        offline.now = first.now + 6 * DAY
        offline.entitlements.onAppForegrounded()
        assertEquals(ProTier.Pro, offline.state.tier)

        val lifetimePrefs = InMemoryProPrefs()
        val l = harness(prefs = lifetimePrefs)
        l.store.grant(lifetime(l.now))
        val lOffline = harness(prefs = lifetimePrefs)
        lOffline.store.reachable = false
        lOffline.now = l.now + 2000 * DAY
        lOffline.entitlements.onAppForegrounded()
        assertEquals(ProTier.Pro, lOffline.state.tier)
    }

    @Test
    fun `restore that finds only an expired iOS trial item is nothing found`() {
        val h = harness(storeKind = StoreKind.AppStore, trial = StoreTrialSource())
        h.store.ownSilently(StoreEntitlement(productId = "pro_trial_3d", purchasedAt = h.now - 30 * DAY, expiresAt = null))
        h.entitlements.restore()
        assertEquals(RestoreResult.NothingFound, h.entitlements.restoreOutcome.value?.result)
        assertEquals(ProTier.Free, h.state.tier)
    }

    @Test
    fun `restore counts when it yields Pro or a running trial`() {
        val pro = harness()
        pro.store.ownSilently(lifetime(pro.now))
        pro.entitlements.restore()
        assertEquals(RestoreResult.Found, pro.entitlements.restoreOutcome.value?.result)

        val trial = harness(storeKind = StoreKind.AppStore, trial = StoreTrialSource())
        trial.store.ownSilently(StoreEntitlement(productId = "pro_trial_3d", purchasedAt = trial.now - HOUR, expiresAt = null))
        trial.entitlements.restore()
        assertEquals(RestoreResult.Found, trial.entitlements.restoreOutcome.value?.result)
        assertEquals(ProTier.Trial, trial.state.tier)

        val unknown = harness()
        unknown.store.ownSilently(StoreEntitlement(productId = "something_else", purchasedAt = unknown.now, expiresAt = null))
        unknown.entitlements.restore()
        assertEquals(RestoreResult.NothingFound, unknown.entitlements.restoreOutcome.value?.result)
    }

    // endregion
}
