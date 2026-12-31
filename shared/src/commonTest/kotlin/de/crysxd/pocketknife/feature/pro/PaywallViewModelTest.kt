package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.project.FakeDateFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** One test per acceptance criterion of the pro spec the paywall view model owns (AC6, AC10 to AC15). */
@OptIn(ExperimentalCoroutinesApi::class)
class PaywallViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val formatter = FakeDateFormatter()
    private val closers = mutableListOf<() -> Unit>()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() {
        closers.forEach { it() }
        Dispatchers.resetMain()
    }

    private inner class Env(
        storeKind: StoreKind = StoreKind.GooglePlay,
        trialUsed: Boolean = false,
        prices: Boolean = true,
        testStore: Boolean = false,
        upgradeSold: Boolean = true,
        upgradeMicros: Long = 34_990_000,
        /** AC27: a Lifetime sale product at this amount (micros; 0 = the store reports none); null = no sale in the config. */
        saleMicros: Long? = null,
        saleEndsAt: String? = null,
        /** AC28: more fields of the config's sale object, e.g. `,"label":"Launch"`. */
        saleExtra: String = "",
        /** Cross-app spec: the other app's tier; the discount products are sold at [octo10Micros] / [octo30Micros] (null = the store lacks the product). */
        tier: CrossAppTier = CrossAppTier.None,
        octo10Micros: Long? = 44_990_000,
        octo30Micros: Long? = 34_990_000,
        /** Cross-app spec P2: the config's `label` of the installed / lifetime tier (a config is downloaded when set). */
        installedLabel: String? = null,
        ownerLabel: String? = null,
        /** Cross-app spec P8: the config's `promoteInstall` (android) is on. */
        promote: Boolean = false,
        /** The downloaded config tags Lifetime "Best value". */
        bestValue: Boolean = false,
    ) {
        val crossApp = FakeCrossApp(tier)
        val ios = storeKind == StoreKind.AppStore
        val prefs = InMemoryProPrefs().also { if (trialUsed && !ios) it.trialStartedAt = 1_800_000_000_000L - 30 * DAY }
        val h = ProHarness(storeKind = storeKind, trial = if (ios) StoreTrialSource() else LocalTrialSource(), prefs = prefs)
        val gate = ProGate(tier = { h.state.tier })
        val ran = mutableListOf<String>()
        val vm: PaywallViewModel

        init {
            if (saleMicros != null || installedLabel != null || ownerLabel != null || promote) {
                val ends = saleEndsAt?.let { ""","endsAt":"$it"""" }.orEmpty() + saleExtra
                val sale = if (saleMicros != null) ""","sale":{"plan":"lifetime","android":"pro_lifetime_sale","ios":"pro_lifetime_sale"$ends}""" else ""
                val bestTag = if (bestValue) ""","lifetime":"best_value"""" else ""
                val l10 = installedLabel?.let { ""","label":"$it"""" }.orEmpty()
                val l30 = ownerLabel?.let { ""","label":"$it"""" }.orEmpty()
                h.http.body = """{"version":1,"purchase":{
                    "android":{"monthly":"pro_monthly","yearly":"pro_yearly","lifetime":"pro_lifetime","lifetimeUpgrade":"pro_lifetime_from_yearly"},
                    "ios":{"trial":"pro_trial_3d","monthly":"pro_monthly","yearly":"pro_yearly","lifetime":"pro_lifetime","lifetimeUpgrade":"pro_lifetime_from_yearly"},
                    "tags":{"yearly":"popular"$bestTag},
                    "crossApp":{"promoteInstall":{"android":$promote,"ios":false},"installed":{"android":"pro_lifetime_octoapp_10","ios":"pro_lifetime_octoapp_10"$l10},"lifetime":{"android":"pro_lifetime_octoapp_30","ios":"pro_lifetime_octoapp_30"$l30}}$sale}}"""
                runBlocking { h.appConfig.refreshIfStale() }
            }
            h.store.products = listOf(
                StoreProduct("pro_monthly", "2,99 €"),
                StoreProduct("pro_yearly", "19,99 €"),
                StoreProduct("pro_lifetime", "49,99 €", priceMicros = 49_990_000),
                StoreProduct("pro_trial_3d", "0,00 €"),
            ) + listOfNotNull(saleMicros?.let { StoreProduct("pro_lifetime_sale", "${it / 1_000_000},${(it / 10_000) % 100} €", priceMicros = it) }) +
                listOfNotNull(StoreProduct("pro_lifetime_from_yearly", "34,99 €", priceMicros = upgradeMicros).takeIf { upgradeSold }) +
                listOfNotNull(
                    octo10Micros?.let { StoreProduct("pro_lifetime_octoapp_10", "${it / 1_000_000},${(it / 10_000) % 100} €", priceMicros = it) },
                    octo30Micros?.let { StoreProduct("pro_lifetime_octoapp_30", "${it / 1_000_000},${(it / 10_000) % 100} €", priceMicros = it) },
                )
            h.store.reachable = prices
            vm = PaywallViewModel(
                entitlements = h.entitlements,
                gate = gate,
                appConfig = h.appConfig,
                dateFormatter = formatter,
                clock = { h.now },
                storeKind = storeKind,
                restoreOnPaywall = ios,
                trialFromStore = ios,
                testStore = testStore,
                crossApp = crossApp,
                octoAppStoreUrl = "https://store.test/octoapp",
            )
            closers += { vm.close() }
            closers += { h.close() }
            if (trialUsed && ios) h.store.grant(StoreEntitlement(productId = "pro_trial_3d", purchasedAt = h.now - 30 * DAY, expiresAt = null))
        }

        val s get() = vm.state.value

        fun request(feature: ProFeature = ProFeature.AdvancedPrintSettings) =
            gate.request(feature = feature, onCancelled = { ran += "cancelled" }, onGranted = { ran += "granted" })
    }

    @Test
    fun `AC6 Done after Pro runs the gated action once and close drops it`() {
        val a = Env()
        a.request()
        assertTrue(a.s.visible)
        a.vm.onPlanSelected("lifetime")
        a.vm.onPrimaryClicked()
        assertEquals(PaywallPhase.SuccessPro, a.s.phase)
        assertTrue(a.ran.isEmpty(), "nothing runs before Done")
        a.vm.onResultAction("done")
        assertEquals(listOf("granted"), a.ran)
        assertFalse(a.s.visible)
        assertNull(a.gate.pending.value)

        val b = Env()
        b.request()
        b.vm.onCloseClicked()
        assertEquals(listOf("cancelled"), b.ran)
        assertFalse(b.s.visible)
        assertNull(b.gate.pending.value)
    }

    @Test
    fun `AC6 the paywall opens for the feature with kicker and highlighted row`() {
        val e = Env()
        e.request(ProFeature.AdvancedPrintSettings)
        assertEquals(Strings.Pro.KICKER_ADVANCED, e.s.kicker)
        assertEquals(listOf("advanced"), e.s.features.filter { it.highlighted }.map { it.id })
        e.request(ProFeature.Duplicate)
        assertEquals(Strings.Pro.KICKER_DUPLICATE, e.s.kicker)
        assertEquals(listOf("duplicate"), e.s.features.filter { it.highlighted }.map { it.id })
        assertTrue(e.s.features.none { it.id == "import" }, "profile import is free, not a Pro feature")
        assertEquals(listOf("cancelled"), e.ran, "the replaced request is dropped")
    }

    @Test
    fun `AC6 opened from App settings has no kicker and no highlighted row`() {
        val e = Env()
        e.vm.onOpenFromSettings()
        assertTrue(e.s.visible)
        assertNull(e.s.kicker)
        assertTrue(e.s.features.none { it.highlighted })
    }

    @Test
    fun `AC10 plans follow the config order with store prices tags and Yearly preselected`() {
        val e = Env()
        e.request()
        assertEquals(listOf("trial", "monthly", "yearly", "lifetime"), e.s.plans.map { it.id })
        assertEquals("yearly", e.s.plans.single { it.selected }.id)
        assertEquals(listOf("Free", "2,99 € / month", "19,99 € / year", "49,99 € once"), e.s.plans.map { it.price })
        assertEquals(listOf(null, null, "Popular", "Best value"), e.s.plans.map { it.tag })
        assertEquals(
            listOf("Advanced print settings", "Fill bed, clone and copy", "Multi-color", "More than one printer", "Calibration"),
            e.s.features.map { it.title },
        )
        assertEquals("Coming later; included in Future Factory Mobile Slicer Pro", e.s.features.last().subtitle)
        e.vm.onPlanSelected("monthly")
        assertEquals("monthly", e.s.plans.single { it.selected }.id)
    }

    @Test
    fun `AC10 the trial row is gone once the trial was used`() {
        for (kind in listOf(StoreKind.GooglePlay, StoreKind.AppStore)) {
            val e = Env(storeKind = kind, trialUsed = true)
            e.request()
            assertEquals(listOf("monthly", "yearly", "lifetime"), e.s.plans.map { it.id }, kind.name)
            assertEquals("yearly", e.s.plans.single { it.selected }.id)
        }
    }

    @Test
    fun `AC10 Restore shows on iOS only`() {
        val android = Env()
        android.request()
        assertFalse(android.s.showRestore)
        val ios = Env(storeKind = StoreKind.AppStore)
        ios.request()
        assertTrue(ios.s.showRestore)
    }

    @Test
    fun `AC11 primary label follows the selected plan`() {
        val e = Env()
        e.request()
        e.vm.onPlanSelected("trial")
        assertEquals("Start free trial", e.s.primaryLabel)
        e.vm.onPlanSelected("monthly")
        assertEquals("Subscribe", e.s.primaryLabel)
        e.vm.onPlanSelected("lifetime")
        assertEquals("Buy", e.s.primaryLabel)
    }

    @Test
    fun `AC13 a result screen with its own actions hides the top close`() {
        val e = Env()
        e.request()
        assertTrue(e.s.showsCloseButton)
        e.vm.debugShow("paywall,paywallPhase:failed")
        assertTrue(e.s.showsResult)
        assertFalse(e.s.showsCloseButton)
    }

    @Test
    fun `AC25 the sandbox store tells the buyer that no money is charged`() {
        val store = Env(storeKind = StoreKind.AppStore)
        store.request()
        assertNull(store.s.testStoreNote)
        val test = Env(storeKind = StoreKind.AppStore, testStore = true)
        test.request()
        assertEquals("Test purchases: this install uses a virtual test card, so no money is charged.", test.s.testStoreNote)
    }

    @Test
    fun `AC12 prices unavailable disables the primary button and shows the line`() {
        val e = Env(prices = false)
        e.request()
        assertEquals("Can't reach Google Play. Check your connection.", e.s.pricesUnavailable)
        assertEquals(listOf("Free", "Price unavailable", "Price unavailable", "Price unavailable"), e.s.plans.map { it.price })
        assertFalse(e.s.primaryEnabled)
        e.vm.onPrimaryClicked()
        assertTrue(e.h.store.purchases.isEmpty())
        // The local trial (Android) still works, on iOS it needs the store too.
        e.vm.onPlanSelected("trial")
        assertTrue(e.s.primaryEnabled)
        val ios = Env(storeKind = StoreKind.AppStore, prices = false)
        ios.request()
        ios.vm.onPlanSelected("trial")
        assertFalse(ios.s.primaryEnabled)
    }

    @Test
    fun `AC13 a bought lifetime plan shows Pro is unlocked a subscription Pro is active with the manage hint`() {
        val e = Env()
        e.request()
        e.vm.onPlanSelected("lifetime")
        e.vm.onPrimaryClicked()
        assertEquals(PaywallPhase.SuccessPro, e.s.phase)
        assertEquals("Future Factory Mobile Slicer Pro is unlocked", e.s.resultTitle)
        assertTrue(e.s.resultText!!.contains("5% of what I earn goes to them"))
        assertFalse(e.s.resultText!!.contains("Manage your subscription"))
        assertEquals(listOf("pro_lifetime"), e.h.store.purchases)
        assertEquals(listOf("Done"), e.s.resultActions.map { it.label })

        val sub = Env()
        sub.request()
        sub.vm.onPrimaryClicked()
        assertEquals("Future Factory Mobile Slicer Pro is active", sub.s.resultTitle)
        assertTrue(sub.s.resultText!!.endsWith("Manage your subscription anytime in Google Play."))
    }

    @Test
    fun `AC13 the trial shows the end date and time in the device format`() {
        val e = Env()
        e.request()
        e.vm.onPlanSelected("trial")
        e.vm.onPrimaryClicked()
        assertEquals(PaywallPhase.SuccessTrial, e.s.phase)
        assertEquals("Your trial has started", e.s.resultTitle)
        val end = e.h.now + Entitlements.TRIAL_MS
        assertEquals(
            "Future Factory Mobile Slicer Pro is yours until ${formatter.formatDate(end, withYear = false)}, ${formatter.formatTime(end)}. When it ends you keep one printer and all your settings; nothing is deleted.",
            e.s.resultText,
        )
        e.vm.onResultAction("done")
        assertEquals(listOf("granted"), e.ran)
    }

    @Test
    fun `AC13 failed purchase offers Try again and Close`() {
        val e = Env()
        e.h.store.purchaseResult = PurchaseResult.Failed
        e.request()
        e.vm.onPrimaryClicked()
        assertEquals(PaywallPhase.Failed, e.s.phase)
        assertEquals("Purchase did not go through", e.s.resultTitle)
        assertEquals("You were not charged. Try again, or check your payment method in Google Play.", e.s.resultText)
        assertEquals(listOf("Try again", "Close"), e.s.resultActions.map { it.label })
        e.vm.onResultAction("tryAgain")
        assertEquals(PaywallPhase.Plans, e.s.phase)
        assertTrue(e.s.visible)
        e.vm.onPrimaryClicked()
        e.vm.onResultAction("close")
        assertFalse(e.s.visible)
        assertEquals(listOf("cancelled"), e.ran)
    }

    @Test
    fun `AC13 cancelled by the user goes back to the paywall without a message`() {
        val e = Env()
        e.h.store.purchaseResult = PurchaseResult.Cancelled
        e.request()
        e.vm.onPrimaryClicked()
        assertEquals(PaywallPhase.Plans, e.s.phase)
        assertNull(e.s.resultTitle)
        assertTrue(e.s.visible)
        assertTrue(e.s.primaryEnabled)
        assertFalse(e.s.busy)
    }

    @Test
    fun `AC13 pending approval says Waiting for approval and OK drops the action`() {
        val e = Env(storeKind = StoreKind.AppStore)
        e.h.store.purchaseResult = PurchaseResult.Pending
        e.request()
        e.vm.onPrimaryClicked()
        assertEquals(PaywallPhase.Pending, e.s.phase)
        assertEquals("Waiting for approval", e.s.resultTitle)
        assertEquals("Future Factory Mobile Slicer Pro unlocks as soon as the App Store confirms the purchase.", e.s.resultText)
        e.vm.onResultAction("ok")
        assertFalse(e.s.visible)
        assertEquals(listOf("cancelled"), e.ran)
    }

    @Test
    fun `AC13 while the system sheet is up the state is busy and double taps are ignored`() {
        val e = Env()
        e.h.store.holdPurchases = true
        e.request()
        e.vm.onPrimaryClicked()
        e.vm.onPrimaryClicked()
        assertEquals(PaywallPhase.Busy, e.s.phase)
        assertTrue(e.s.busy)
        assertFalse(e.s.primaryEnabled)
        assertEquals(1, e.h.store.purchases.size)
        e.vm.onPlanSelected("monthly")
        assertEquals("yearly", e.s.plans.single { it.selected }.id, "plans are locked while busy")
        e.h.store.answerPurchase()
        assertEquals(PaywallPhase.SuccessPro, e.s.phase)
    }

    @Test
    fun `AC14 restore that finds a purchase shows success Pro`() {
        val e = Env(storeKind = StoreKind.AppStore)
        e.request()
        e.h.store.ownSilently(lifetime(e.h.now))
        e.vm.onRestoreClicked()
        assertEquals(PaywallPhase.SuccessPro, e.s.phase)
        e.vm.onResultAction("done")
        assertEquals(listOf("granted"), e.ran)
    }

    @Test
    fun `AC14 restore from App settings is busy then No purchase found with OK and See Pro`() {
        val e = Env()
        e.h.store.restoreResult = null
        e.vm.onRestoreFromSettings()
        assertTrue(e.s.visible)
        assertEquals(PaywallPhase.NothingFound, e.s.phase)
        assertEquals("No purchase found", e.s.resultTitle)
        assertEquals(
            "I could not find a Future Factory Mobile Slicer Pro purchase for this Google account. If you bought it with another account, switch to it and try again.",
            e.s.resultText,
        )
        assertEquals(listOf("OK", "See Future Factory Mobile Slicer Pro"), e.s.resultActions.map { it.label })
        e.vm.onResultAction("seePro")
        assertEquals(PaywallPhase.Plans, e.s.phase)
    }

    @Test
    fun `AC14 restore shows Checking your purchases while the store works and a failure can be retried`() {
        val e = Env()
        e.h.store.reachable = false
        e.vm.onRestoreFromSettings()
        assertEquals(PaywallPhase.Failed, e.s.phase)
        assertEquals("Could not check your purchases", e.s.resultTitle)
        e.h.store.reachable = true
        e.h.store.ownSilently(lifetime(e.h.now))
        e.vm.onResultAction("tryAgain")
        assertEquals(PaywallPhase.SuccessPro, e.s.phase)
        assertNotNull(e.s.resultText)
    }

    @Test
    fun `AC15 close is blocked while the system purchase sheet is up and works otherwise`() {
        val e = Env()
        e.h.store.holdPurchases = true
        e.request()
        assertTrue(e.s.closeEnabled)
        e.vm.onPrimaryClicked()
        assertFalse(e.s.closeEnabled)
        e.vm.onCloseClicked()
        assertTrue(e.s.visible, "close is ignored")
        assertTrue(e.ran.isEmpty())
        e.h.store.answerPurchase()
        assertTrue(e.s.closeEnabled)
        e.vm.onCloseClicked()
        assertFalse(e.s.visible)
        assertEquals(listOf("cancelled"), e.ran)
    }

    // region review findings

    @Test
    fun `store success without the tier stays busy and never grants until the tier arrives`() {
        val e = Env()
        e.h.store.listPurchases = false
        e.request()
        e.vm.onPlanSelected("lifetime")
        e.vm.onPrimaryClicked()
        assertEquals(PaywallPhase.Busy, e.s.phase, "the store said Success but Pro is not there")
        assertTrue(e.ran.isEmpty())
        e.vm.onCloseClicked()
        assertTrue(e.s.visible, "close stays blocked while busy")
        e.h.store.grant(lifetime(e.h.now))
        assertEquals(PaywallPhase.SuccessPro, e.s.phase)
        e.vm.onResultAction("done")
        assertEquals(listOf("granted"), e.ran)
    }

    @Test
    fun `the tier never arrives after 15 s the result is pending and a late tier turns it into success`() {
        val e = Env()
        e.h.store.listPurchases = false
        e.request()
        e.vm.onPlanSelected("lifetime")
        e.vm.onPrimaryClicked()
        dispatcher.scheduler.advanceTimeBy(16_000)
        assertEquals(PaywallPhase.Pending, e.s.phase)
        e.vm.onResultAction("ok")
        assertEquals(listOf("cancelled"), e.ran, "nothing was granted")

        val late = Env()
        late.h.store.listPurchases = false
        late.request()
        late.vm.onPlanSelected("lifetime")
        late.vm.onPrimaryClicked()
        dispatcher.scheduler.advanceTimeBy(16_000)
        late.h.store.grant(lifetime(late.h.now))
        assertEquals(PaywallPhase.SuccessPro, late.s.phase)
    }

    @Test
    fun `Done after Pro was lost does not run the gated action`() {
        val e = Env()
        e.request()
        e.vm.onPlanSelected("lifetime")
        e.vm.onPrimaryClicked()
        assertEquals(PaywallPhase.SuccessPro, e.s.phase)
        e.h.store.revoke("pro_lifetime") // refunded before the user tapped Done
        e.vm.onResultAction("done")
        assertEquals(listOf("cancelled"), e.ran)
    }

    @Test
    fun `restore finding only an expired iOS trial item says nothing found`() {
        val e = Env(storeKind = StoreKind.AppStore, trialUsed = true)
        e.vm.onRestoreFromSettings()
        assertEquals(PaywallPhase.NothingFound, e.s.phase)
    }

    @Test
    fun `a store that never answers does not trap the user after the store timeout the paywall offers Try again and close`() {
        val e = Env()
        e.h.store.holdPurchases = true
        e.request()
        e.vm.onPrimaryClicked()
        dispatcher.scheduler.advanceTimeBy(STORE_TIMEOUT_MS - 1_000)
        assertEquals(PaywallPhase.Busy, e.s.phase)
        dispatcher.scheduler.advanceTimeBy(2_000)
        assertEquals(PaywallPhase.Failed, e.s.phase)
        assertTrue(e.s.closeEnabled)
        e.vm.onCloseClicked()
        assertFalse(e.s.visible)
        assertEquals(listOf("cancelled"), e.ran)
    }

    @Test
    fun `an answer in time stops the watchdog`() {
        val e = Env()
        e.h.store.holdPurchases = true
        e.request()
        e.vm.onPrimaryClicked()
        e.h.store.answerPurchase()
        assertEquals(PaywallPhase.SuccessPro, e.s.phase)
        dispatcher.scheduler.advanceTimeBy(STORE_TIMEOUT_MS * 2)
        assertEquals(PaywallPhase.SuccessPro, e.s.phase)
    }

    // endregion

    // region AC26 switch to lifetime

    /** A subscriber of [productId] whose subscription renews (or not), then "Switch to lifetime" from App settings. */
    private fun Env.subscribeAndSwitch(productId: String = "pro_yearly", renews: Boolean = true) {
        h.store.grant(StoreEntitlement(productId = productId, purchasedAt = h.now - DAY, expiresAt = h.now + 300 * DAY, renews = renews))
        vm.onSwitchToLifetime()
    }

    @Test
    fun `AC26 a yearly subscriber switches with one lifetime plan at the subscriber price`() {
        val e = Env(storeKind = StoreKind.AppStore)
        e.subscribeAndSwitch()
        assertTrue(e.s.visible)
        assertEquals("Switch to lifetime", e.s.kicker)
        assertEquals(listOf("lifetimeUpgrade"), e.s.plans.map { it.id })
        assertEquals("34,99 € once", e.s.plans.single().price)
        assertEquals("-30%", e.s.plans.single().tag)
        assertEquals("49,99 €", e.s.plans.single().originalPrice)
        assertEquals("instead of 49,99 €", e.s.plans.single().originalPriceA11y)
        assertEquals("Buy", e.s.primaryLabel)
        assertFalse(e.s.showRestore)
        assertTrue(e.s.intro.contains("does not stop by itself"))
        e.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime_from_yearly"), e.h.store.purchases)
        assertEquals(ProPlan.Lifetime, e.h.state.plan)
    }

    @Test
    fun `AC26 a monthly subscriber pays the full lifetime price and so does yearly when the store lacks the subscriber product`() {
        val monthly = Env()
        monthly.subscribeAndSwitch(productId = "pro_monthly")
        assertEquals(listOf("lifetime"), monthly.s.plans.map { it.id })
        assertEquals("49,99 € once", monthly.s.plans.single().price)

        val missing = Env(upgradeSold = false)
        missing.subscribeAndSwitch()
        assertEquals(listOf("lifetime"), missing.s.plans.map { it.id })
        missing.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime"), missing.h.store.purchases)
    }

    @Test
    fun `AC26 after the switch a renewing subscription must be cancelled behind a 5 second countdown and the sheet cannot be dismissed`() {
        val e = Env()
        e.subscribeAndSwitch()
        e.vm.onPrimaryClicked()
        assertEquals(PaywallPhase.CancelSubscription, e.s.phase)
        assertEquals(ResultKind.Warning, e.s.resultKind)
        assertEquals("One more step: cancel your subscription", e.s.resultTitle)
        assertTrue(e.s.resultText!!.contains("Cancel it in Google Play now"))
        assertFalse(e.s.closeEnabled)
        assertFalse(e.s.showsCloseButton)
        val button = e.s.resultActions.single()
        assertEquals("Cancel my subscription (5)", button.label)
        assertFalse(button.enabled)

        // Close, scrim, back, swipe and an early tap do nothing.
        e.vm.onCloseClicked()
        e.vm.onResultAction(button.id)
        assertTrue(e.s.visible)
        assertNull(e.s.openUrl)

        for (left in 4 downTo 1) {
            dispatcher.scheduler.advanceTimeBy(1_000)
            dispatcher.scheduler.runCurrent()
            assertEquals("Cancel my subscription ($left)", e.s.resultActions.single().label)
            assertFalse(e.s.resultActions.single().enabled)
        }
        dispatcher.scheduler.advanceTimeBy(1_000)
        dispatcher.scheduler.runCurrent()
        assertEquals("Cancel my subscription", e.s.resultActions.single().label)
        assertTrue(e.s.resultActions.single().enabled)
        e.vm.onCloseClicked()
        assertTrue(e.s.visible)

        e.vm.onResultAction(button.id)
        assertFalse(e.s.visible)
        assertEquals("https://play.google.com/store/account/subscriptions?package=de.crysxd.pocketknife", e.s.openUrl)
        e.vm.onUrlOpened()
        assertNull(e.s.openUrl)
    }

    @Test
    fun `AC26 a subscription that is already cancelled gets the normal success screen`() {
        val e = Env()
        e.subscribeAndSwitch(renews = false)
        e.vm.onPrimaryClicked()
        assertEquals(PaywallPhase.SuccessPro, e.s.phase)
        assertEquals("Future Factory Mobile Slicer Pro is unlocked", e.s.resultTitle)
        assertTrue(e.s.closeEnabled)
    }

    @Test
    fun `AC26 without comparable amounts or without a discount the row says Subscriber price and crosses nothing out`() {
        val unknown = Env(upgradeMicros = 0)
        unknown.subscribeAndSwitch()
        assertEquals("Subscriber price", unknown.s.plans.single().tag)
        assertNull(unknown.s.plans.single().originalPrice)

        val same = Env(upgradeMicros = 49_990_000)
        same.subscribeAndSwitch()
        assertEquals("Subscriber price", same.s.plans.single().tag)
        assertNull(same.s.plans.single().originalPrice)
    }

    @Test
    fun `AC26 the subscriber product is not a plan of the normal paywall`() {
        val e = Env()
        e.request()
        assertFalse(e.s.plans.any { it.id == "lifetimeUpgrade" })
    }

    // endregion

    // region AC27 lifetime sale

    private fun Env.lifetimeRow() = s.plans.single { it.id == "lifetime" }

    @Test
    fun `AC27 a running lifetime sale sells the sale product with the discount and the full price crossed out`() {
        val e = Env(saleMicros = 34_990_000)
        e.request()
        val row = e.lifetimeRow()
        assertEquals("34,99 € once", row.price)
        assertEquals("30% off", row.tag)
        assertEquals("49,99 €", row.originalPrice)
        assertEquals("instead of 49,99 €", row.originalPriceA11y)
        assertNull(e.s.plans.single { it.id == "yearly" }.originalPrice)
        e.vm.onPlanSelected("lifetime")
        e.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime_sale"), e.h.store.purchases)
        assertEquals(ProPlan.Lifetime, e.h.state.plan)
    }

    @Test
    fun `AC27 without an amount for the sale product the row says Sale and crosses nothing out`() {
        val e = Env(saleMicros = 0)
        e.request()
        assertEquals("Sale", e.lifetimeRow().tag)
        assertNull(e.lifetimeRow().originalPrice)
    }

    @Test
    fun `AC27 a sale product that is not cheaper says Sale and crosses nothing out`() {
        val e = Env(saleMicros = 49_990_000)
        e.request()
        assertEquals("Sale", e.lifetimeRow().tag)
        assertNull(e.lifetimeRow().originalPrice)
    }

    @Test
    fun `AC27 an ended sale is a normal lifetime row`() {
        val e = Env(saleMicros = 34_990_000, saleEndsAt = "2020-01-01T00:00:00Z")
        e.request()
        assertEquals("49,99 € once", e.lifetimeRow().price)
        assertNull(e.lifetimeRow().tag)
        assertNull(e.lifetimeRow().originalPrice)
        e.vm.onPlanSelected("lifetime")
        e.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime"), e.h.store.purchases)
    }

    @Test
    fun `AC27 the AC26 discount is still measured against the full lifetime during a sale`() {
        val e = Env(storeKind = StoreKind.AppStore, saleMicros = 40_000_000)
        e.subscribeAndSwitch()
        val row = e.s.plans.single()
        assertEquals("lifetimeUpgrade", row.id)
        assertEquals("-30%", row.tag)
        assertEquals("49,99 €", row.originalPrice)
        e.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime_from_yearly"), e.h.store.purchases)
    }

    @Test
    fun `AC27 a yearly subscriber switching gets the sale product when it is cheaper than the subscriber product`() {
        val e = Env(saleMicros = 29_990_000)
        e.subscribeAndSwitch()
        val row = e.s.plans.single()
        assertEquals("lifetime", row.id)
        assertEquals("29,99 € once", row.price)
        assertEquals("40% off", row.tag)
        assertEquals("49,99 €", row.originalPrice)
        e.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime_sale"), e.h.store.purchases)
    }

    @Test
    fun `AC27 a yearly subscriber switching keeps the subscriber product on a tie or an unknown sale amount`() {
        val tie = Env(saleMicros = 34_990_000)
        tie.subscribeAndSwitch()
        assertEquals("lifetimeUpgrade", tie.s.plans.single().id)

        val unknown = Env(saleMicros = 0)
        unknown.subscribeAndSwitch()
        assertEquals("lifetimeUpgrade", unknown.s.plans.single().id)

        val dearer = Env(saleMicros = 45_000_000)
        dearer.subscribeAndSwitch()
        assertEquals("lifetimeUpgrade", dearer.s.plans.single().id)
    }

    @Test
    fun `AC27 a monthly subscriber switching gets the sale product`() {
        val e = Env(saleMicros = 34_990_000)
        e.subscribeAndSwitch(productId = "pro_monthly")
        val row = e.s.plans.single()
        assertEquals("lifetime", row.id)
        assertEquals("30% off", row.tag)
        assertEquals("49,99 €", row.originalPrice)
        e.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime_sale"), e.h.store.purchases)
        assertEquals(ProPlan.Lifetime, e.h.state.plan)
    }

    @Test
    fun `AC27 the bundled config lists the sale product so it unlocks lifetime without a download and no sale runs`() {
        val bundled = AppConfig.bundled()
        assertNull(bundled.purchase.sale)
        for (store in StoreKind.entries) {
            assertEquals(ConfigPlan.Lifetime, bundled.planOf(store, "pro_lifetime_sale"))
            assertEquals("pro_lifetime", bundled.productIdOf(store, ConfigPlan.Lifetime, 1_800_000_000_000L))
        }
        val h = ProHarness()
        h.store.grant(StoreEntitlement(productId = "pro_lifetime_sale", purchasedAt = h.now, expiresAt = null))
        assertEquals(ProPlan.Lifetime, h.state.plan)
        h.close()
    }

    // endregion

    // region AC28 sale label and banner

    private val bannerJson = ""","banner":{"title":"Launch offer","text":"Lifetime is 30% off.","countdown":true}"""
    private fun Env.inDays(ms: Long) = SaleBanners.iso(h.now + ms)
    private val Env.lifetimeLine get() = s.plans.single { it.id == "lifetime" }.subtitle

    private fun tick(e: Env, ms: Long) {
        e.h.advance(ms)
        dispatcher.scheduler.advanceTimeBy(ms)
        dispatcher.scheduler.runCurrent()
    }

    @Test
    fun `AC28 the sale row says the computed percent and is highlighted`() {
        val e = Env(saleMicros = 34_990_000)
        e.request()
        val row = e.s.plans.single { it.id == "lifetime" }
        assertEquals("Pay once; 30% off for a few days", row.subtitle)
        assertEquals("30% off", row.tag)
        assertTrue(row.highlight)
        assertFalse(e.s.plans.single { it.id == "yearly" }.highlight)
        assertEquals("Pay once; yours for good", Env(saleMicros = null).also { it.request() }.lifetimeLine)
    }

    @Test
    fun `AC28 without a discount the sale row says on sale`() {
        val e = Env(saleMicros = 0)
        e.request()
        assertEquals("Pay once; on sale for a few days", e.lifetimeLine)
        assertEquals("Sale", e.s.plans.single { it.id == "lifetime" }.tag)
        assertTrue(e.s.plans.single { it.id == "lifetime" }.highlight)
    }

    @Test
    fun `AC28 a config label replaces the whole sale subtitle`() {
        val e = Env(saleMicros = 34_990_000, saleEndsAt = SaleBanners.iso(1_800_000_000_000L + 10 * DAY), saleExtra = ""","label":"Launch offer"""")
        e.request()
        assertEquals("Launch offer", e.lifetimeLine)
    }

    @Test
    fun `AC28 the subscriber row keeps its minus percent tag`() {
        val e = Env(storeKind = StoreKind.AppStore, saleMicros = 40_000_000)
        e.subscribeAndSwitch()
        assertEquals("-30%", e.s.plans.single().tag)
        assertFalse(e.s.plans.single().highlight)
    }

    @Test
    fun `AC28 Lifetime is preselected while a Lifetime sale runs unless the user picked a plan`() {
        val sale = Env(saleMicros = 34_990_000)
        sale.request()
        assertEquals("lifetime", sale.s.plans.single { it.selected }.id)
        sale.vm.onPlanSelected("monthly")
        assertEquals("monthly", sale.s.plans.single { it.selected }.id)

        val none = Env()
        none.request()
        assertEquals("yearly", none.s.plans.single { it.selected }.id)

        val ended = Env(saleMicros = 34_990_000, saleEndsAt = "2020-01-01T00:00:00Z")
        ended.request()
        assertEquals("yearly", ended.s.plans.single { it.selected }.id)
    }

    @Test
    fun `AC28 the banner shows only while a sale with a banner runs`() {
        val none = Env(saleMicros = 34_990_000)
        none.request()
        assertNull(none.s.saleBanner)

        val running = Env(saleMicros = 34_990_000, saleExtra = bannerJson)
        running.request()
        assertEquals("LAUNCH OFFER", running.s.saleBanner?.title)
        assertEquals("Lifetime is 30% off.", running.s.saleBanner?.text)
        assertNull(running.s.saleBanner?.dismissLabel)

        val ended = Env(saleMicros = 34_990_000, saleEndsAt = "2020-01-01T00:00:00Z", saleExtra = bannerJson)
        ended.request()
        assertNull(ended.s.saleBanner)
    }

    private fun SaleBannerState?.tiles() = this?.countdownTiles?.joinToString(" ") { it.number + it.unit }

    @Test
    fun `AC28 the countdown tiles read days then hours minutes seconds and tick every second`() {
        val days = Env(saleMicros = 34_990_000, saleExtra = bannerJson, saleEndsAt = SaleBanners.iso(1_800_000_000_000L + 2 * DAY + 4 * HOUR + 13 * 60_000 + 9_000))
        days.request()
        assertEquals("2d 04h 13m 09s", days.s.saleBanner.tiles())
        assertEquals("ENDS IN", days.s.saleBanner?.countdownLabel)
        assertEquals("Offer ends in 2d 04h 13m 09s", days.s.saleBanner?.countdownA11y)
        tick(days, 1_000)
        assertEquals("2d 04h 13m 08s", days.s.saleBanner.tiles())
        assertEquals("Offer ends in 2d 04h 13m 08s", days.s.saleBanner?.countdownA11y)
        tick(days, 3_000)
        assertEquals("2d 04h 13m 05s", days.s.saleBanner.tiles())

        val one = Env(saleMicros = 34_990_000, saleExtra = bannerJson, saleEndsAt = SaleBanners.iso(1_800_000_000_000L + DAY + 5_000))
        one.request()
        assertEquals("1d 00h 00m 05s", one.s.saleBanner.tiles())

        val hours = Env(saleMicros = 34_990_000, saleExtra = bannerJson, saleEndsAt = SaleBanners.iso(1_800_000_000_000L + 4 * HOUR + 13 * 60_000 + 9_000))
        hours.request()
        assertEquals("0d 04h 13m 09s", hours.s.saleBanner.tiles())
        assertEquals(listOf("0", "04", "13", "09"), hours.s.saleBanner?.countdownTiles?.map { it.number })
        assertEquals(listOf("d", "h", "m", "s"), hours.s.saleBanner?.countdownTiles?.map { it.unit })
    }

    @Test
    fun `AC28 no countdown tiles without the flag or without an end`() {
        val off = Env(
            saleMicros = 34_990_000,
            saleEndsAt = SaleBanners.iso(1_800_000_000_000L + DAY),
            saleExtra = ""","banner":{"title":"Launch offer","text":"Lifetime is 30% off."}""",
        )
        off.request()
        assertNull(off.s.saleBanner?.countdownTiles)
        assertNull(off.s.saleBanner?.countdownLabel)
        assertNull(off.s.saleBanner?.countdownA11y)
        assertEquals("LAUNCH OFFER", off.s.saleBanner?.title)

        val open = Env(saleMicros = 34_990_000, saleExtra = bannerJson)
        open.request()
        assertNull(open.s.saleBanner?.countdownTiles)
        assertNull(open.s.saleBanner?.countdownLabel)
    }

    @Test
    fun `AC28 label and banner disappear and the row turns back when the sale ends while the paywall is open`() {
        val e = Env(saleMicros = 34_990_000, saleExtra = ""","label":"Launch offer"""" + bannerJson, saleEndsAt = SaleBanners.iso(1_800_000_000_000L + 5_000))
        e.request()
        assertNotNull(e.s.saleBanner)
        assertEquals("34,99 € once", e.s.plans.single { it.id == "lifetime" }.price)
        tick(e, 6_000)
        assertNull(e.s.saleBanner)
        assertEquals("Pay once; yours for good", e.lifetimeLine)
        assertEquals("49,99 € once", e.s.plans.single { it.id == "lifetime" }.price)

        // without a countdown the end is still noticed
        val quiet = Env(
            saleMicros = 34_990_000,
            saleEndsAt = SaleBanners.iso(1_800_000_000_000L + 60_000),
            saleExtra = ""","banner":{"title":"Launch offer","text":"Lifetime is 30% off."}""",
        )
        quiet.request()
        assertNotNull(quiet.s.saleBanner)
        tick(quiet, 61_000)
        assertNull(quiet.s.saleBanner)
    }

    @Test
    fun `AC28 the paywall countdown stops when the sheet closes and in the background`() {
        val e = Env(saleMicros = 34_990_000, saleExtra = bannerJson, saleEndsAt = SaleBanners.iso(1_800_000_000_000L + 2 * DAY))
        e.request()
        tick(e, 1_000)
        assertEquals("1d 23h 59m 59s", e.s.saleBanner.tiles())

        e.vm.onAppBackgrounded()
        tick(e, 10_000)
        assertEquals("1d 23h 59m 59s", e.s.saleBanner.tiles(), "paused in the background")
        e.vm.onAppForegrounded()
        assertEquals("1d 23h 59m 49s", e.s.saleBanner.tiles())
        tick(e, 1_000)
        assertEquals("1d 23h 59m 48s", e.s.saleBanner.tiles())

        e.vm.onCloseClicked()
        val shown = e.s.saleBanner
        tick(e, 10_000)
        assertEquals(shown, e.s.saleBanner, "no timer once the sheet is closed")
    }

    @Test
    fun `AC28 a tap on the banner selects the sale plan`() {
        val e = Env(saleMicros = 34_990_000, saleExtra = bannerJson)
        e.request()
        e.vm.onPlanSelected("yearly")
        assertEquals("yearly", e.s.plans.single { it.selected }.id)
        e.vm.onSaleBannerClicked()
        assertEquals("lifetime", e.s.plans.single { it.selected }.id)
    }

    @Test
    fun `AC28 opened from the project list the paywall has the sale plan selected`() {
        val e = Env(saleMicros = 34_990_000, saleExtra = bannerJson)
        e.vm.onOpenSale()
        assertTrue(e.s.visible)
        assertEquals("lifetime", e.s.plans.single { it.selected }.id)
    }

    @Test
    fun `AC28 the switch paywall shows the banner only when it sells the sale product`() {
        val sale = Env(saleMicros = 29_990_000, saleExtra = bannerJson)
        sale.subscribeAndSwitch()
        assertEquals("lifetime", sale.s.plans.single().id)
        assertNotNull(sale.s.saleBanner)

        val upgrade = Env(saleMicros = 34_990_000, saleExtra = bannerJson)
        upgrade.subscribeAndSwitch()
        assertEquals("lifetimeUpgrade", upgrade.s.plans.single().id)
        assertNull(upgrade.s.saleBanner)
        assertEquals(Strings.Pro.PLAN_LIFETIME_UPGRADE_SUB, upgrade.s.plans.single().subtitle)
    }

    @Test
    fun `AC28 a config without the new fields reads as before`() {
        val config = AppConfig.parse("""{"version":1,"purchase":{"sale":{"plan":"lifetime","android":"a","ios":"b"}}}""").getOrThrow()
        assertNull(config.purchase.sale?.label)
        assertNull(config.purchase.sale?.banner)
        assertNull(SaleBanners.stateOf(config.purchase.sale, now = 0))
        val newer = AppConfig.parse("""{"version":1,"purchase":{"sale":{"plan":"lifetime","android":"a","unknown":1,"banner":{"title":"T","extra":true}}}}""").getOrThrow()
        assertEquals("T", newer.purchase.sale?.banner?.title)
        assertFalse(newer.purchase.sale?.banner?.countdown ?: true)
    }

    // endregion

    // region cross-app Lifetime discount (cross-app spec P2 to P4)

    @Test
    fun `P2 the config label replaces the subtitle and fills both percents`() {
        val installed = Env(tier = CrossAppTier.Installed, installedLabel = "{percent}% off; owners get {ownerPercent}%")
        installed.request()
        assertEquals("10% off; owners get 30%", installed.lifetimeRow().subtitle)

        val owner = Env(tier = CrossAppTier.Lifetime, ownerLabel = "Thanks for supporting OctoApp; {percent}% off")
        owner.request()
        assertEquals("Thanks for supporting OctoApp; 30% off", owner.lifetimeRow().subtitle)
    }

    @Test
    fun `P2 a config label with a placeholder that has no value falls back to the built-in text`() {
        val noOwnerPrice = Env(tier = CrossAppTier.Installed, octo30Micros = null, installedLabel = "{percent}% off; owners get {ownerPercent}%")
        noOwnerPrice.request()
        assertEquals("Pay once; yours for good", noOwnerPrice.lifetimeRow().subtitle)
    }

    @Test
    fun `P2 a blank config label gives the plain Lifetime subtitle`() {
        val installed = Env(tier = CrossAppTier.Installed, octo10Micros = 44_990_000, octo30Micros = null, installedLabel = "")
        installed.request()
        assertEquals("Pay once; yours for good", installed.lifetimeRow().subtitle)
    }

    @Test
    fun `P2 the discount row says the computed percent shows the OctoApp subtitle and crosses the full price out`() {
        // Empty labels: the built-in texts (the bundled config may carry labels)
        val installed = Env(tier = CrossAppTier.Installed, octo10Micros = 44_990_000, installedLabel = "", ownerLabel = "", bestValue = true)
        installed.request()
        val row = installed.lifetimeRow()
        assertEquals("44,99 € once", row.price)
        assertEquals("Best value", row.tag)
        assertEquals("Pay once; yours for good", row.subtitle)
        assertEquals("49,99 €", row.originalPrice)
        assertEquals("instead of 49,99 €", row.originalPriceA11y)
        assertTrue(row.highlight)
        assertNull(installed.s.saleBanner)
        installed.vm.onPlanSelected("lifetime")
        installed.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime_octoapp_10"), installed.h.store.purchases)
        assertEquals(ProPlan.Lifetime, installed.h.state.plan)

        val owner = Env(tier = CrossAppTier.Lifetime, installedLabel = "", ownerLabel = "", bestValue = true)
        owner.request()
        assertEquals("Best value", owner.lifetimeRow().tag)
        assertEquals("Pay once; yours for good", owner.lifetimeRow().subtitle)
        owner.vm.onPlanSelected("lifetime")
        owner.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime_octoapp_30"), owner.h.store.purchases)
    }

    @Test
    fun `P2 without a tier or without the product in the store the row is the normal lifetime row`() {
        val none = Env(tier = CrossAppTier.None)
        none.request()
        assertEquals("49,99 € once", none.lifetimeRow().price)
        assertNull(none.lifetimeRow().originalPrice)
        assertFalse(none.lifetimeRow().highlight)

        val missing = Env(tier = CrossAppTier.Lifetime, octo30Micros = null)
        missing.request()
        assertEquals("49,99 € once", missing.lifetimeRow().price)
        assertEquals("Pay once; yours for good", missing.lifetimeRow().subtitle)
    }

    @Test
    fun `P2 a discount product without a computable percent keeps the plain subtitle`() {
        val e = Env(tier = CrossAppTier.Installed, octo10Micros = 49_990_000)
        e.request()
        assertEquals("Pay once; yours for good", e.lifetimeRow().subtitle)
        assertNull(e.lifetimeRow().originalPrice)
    }

    @Test
    fun `P2 the row follows the tier in place`() {
        val e = Env(tier = CrossAppTier.None)
        e.request()
        assertEquals("49,99 € once", e.lifetimeRow().price)
        e.crossApp.set(CrossAppTier.Lifetime)
        assertEquals("34,99 € once", e.lifetimeRow().price)
        e.crossApp.set(CrossAppTier.None)
        assertEquals("49,99 € once", e.lifetimeRow().price)
    }

    @Test
    fun `X2 the tier is read when the paywall opens and when the app comes back`() {
        val e = Env()
        val before = e.crossApp.refreshes
        e.request()
        assertEquals(before + 1, e.crossApp.refreshes)
        e.vm.onAppForegrounded()
        assertEquals(before + 2, e.crossApp.refreshes)
    }

    @Test
    fun `P3 the discount opens the paywall with Lifetime preselected unless the user picked a plan`() {
        val e = Env(tier = CrossAppTier.Lifetime)
        e.request()
        assertEquals("lifetime", e.s.plans.single { it.selected }.id)
        e.vm.onPlanSelected("monthly")
        assertEquals("monthly", e.s.plans.single { it.selected }.id)
        assertEquals("yearly", Env().also { it.request() }.s.plans.single { it.selected }.id)
    }

    @Test
    fun `X4 the cheaper of sale and discount wins and a tie goes to the sale`() {
        val saleCheaper = Env(saleMicros = 29_990_000, tier = CrossAppTier.Lifetime)
        saleCheaper.request()
        assertEquals("29,99 € once", saleCheaper.lifetimeRow().price)
        assertEquals("Pay once; 40% off for a few days", saleCheaper.lifetimeRow().subtitle)
        
        val discountCheaper = Env(saleMicros = 40_000_000, tier = CrossAppTier.Lifetime)
        discountCheaper.request()
        assertEquals("34,99 € once", discountCheaper.lifetimeRow().price)
        assertEquals("Pay once; yours for good", discountCheaper.lifetimeRow().subtitle)
        discountCheaper.vm.onPlanSelected("lifetime")
        discountCheaper.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime_octoapp_30"), discountCheaper.h.store.purchases)

        val tie = Env(saleMicros = 34_990_000, tier = CrossAppTier.Lifetime)
        tie.request()
        assertEquals("Pay once; 30% off for a few days", tie.lifetimeRow().subtitle)
        tie.vm.onPlanSelected("lifetime")
        tie.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime_sale"), tie.h.store.purchases)
    }

    @Test
    fun `P4 a yearly subscriber switching gets the cheapest of subscriber product sale and discount with the tie order`() {
        // discount cheaper than the subscriber product (34,99 EUR): 29,99 EUR
        val cheaper = Env(tier = CrossAppTier.Lifetime, octo30Micros = 29_990_000)
        cheaper.subscribeAndSwitch()
        assertEquals("lifetime", cheaper.s.plans.single().id)
        assertEquals("29,99 € once", cheaper.s.plans.single().price)
        assertNotEquals("40% off", cheaper.s.plans.single().tag)
        cheaper.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime_octoapp_30"), cheaper.h.store.purchases)

        // tie with the subscriber product: the subscriber product wins
        val tieUpgrade = Env(tier = CrossAppTier.Lifetime, octo30Micros = 34_990_000)
        tieUpgrade.subscribeAndSwitch()
        assertEquals("lifetimeUpgrade", tieUpgrade.s.plans.single().id)

        // sale and discount tie below the subscriber product: the sale wins
        val tieSale = Env(saleMicros = 29_990_000, tier = CrossAppTier.Lifetime, octo30Micros = 29_990_000)
        tieSale.subscribeAndSwitch()
        tieSale.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime_sale"), tieSale.h.store.purchases)

        // the discount product is sold by a store without the subscriber product
        val noUpgrade = Env(tier = CrossAppTier.Installed, upgradeSold = false)
        noUpgrade.subscribeAndSwitch()
        assertEquals("lifetime", noUpgrade.s.plans.single().id)
        assertNotEquals("10% off", noUpgrade.s.plans.single().tag)
    }

    @Test
    fun `P4 a monthly subscriber switching gets the cheapest of sale discount and full`() {
        val discount = Env(tier = CrossAppTier.Lifetime)
        discount.subscribeAndSwitch(productId = "pro_monthly")
        assertEquals("34,99 € once", discount.s.plans.single().price)
        assertNotEquals("30% off", discount.s.plans.single().tag)
        assertEquals("49,99 €", discount.s.plans.single().originalPrice)
        discount.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime_octoapp_30"), discount.h.store.purchases)

        val sale = Env(saleMicros = 30_000_000, tier = CrossAppTier.Installed)
        sale.subscribeAndSwitch(productId = "pro_monthly")
        sale.vm.onPrimaryClicked()
        assertEquals(listOf("pro_lifetime_sale"), sale.h.store.purchases)

        val full = Env(tier = CrossAppTier.None)
        full.subscribeAndSwitch(productId = "pro_monthly")
        assertEquals("49,99 € once", full.s.plans.single().price)
    }

    @Test
    fun `P1 the discount products unlock Lifetime without any download`() {
        for (id in listOf("pro_lifetime_octoapp_10", "pro_lifetime_octoapp_30")) {
            val h = ProHarness()
            h.store.grant(StoreEntitlement(productId = id, purchasedAt = h.now, expiresAt = null))
            assertEquals(ProPlan.Lifetime, h.state.plan)
            h.close()
        }
    }


    // region discount box (cross-app spec P2 footer, P3, P6 to P9)

    private fun Env.box() = s.plans.firstOrNull { it.discountBox != null }?.discountBox
    private fun Env.rows() = box()?.rows.orEmpty()

    @Test
    fun `P2 the footnote shows with Lifetime selected and a discount product sold`() {
        val e = Env(tier = CrossAppTier.Installed)
        e.request()
        assertEquals("lifetime", e.s.plans.single { it.selected }.id)
        assertEquals("Your OctoApp discount is included in this price.", e.s.footnote)
        e.vm.onPlanSelected("monthly")
        assertNull(e.s.footnote)
        val none = Env()
        none.request()
        none.vm.onPlanSelected("lifetime")
        assertNull(none.s.footnote)
    }

    @Test
    fun `P3 the sale banner shows only while the sale product is the one sold`() {
        val saleWins = Env(saleMicros = 29_990_000, tier = CrossAppTier.Installed, saleExtra = ""","banner":{"title":"Sale","text":"20% off"}""")
        saleWins.request()
        assertNotNull(saleWins.s.saleBanner)
        val discountWins = Env(saleMicros = 40_000_000, tier = CrossAppTier.Lifetime, saleExtra = ""","banner":{"title":"Sale","text":"20% off"}""")
        discountWins.request()
        assertNull(discountWins.s.saleBanner)
    }

    @Test
    fun `P6 tier Installed with nothing else sold applies 10 and offers the 30 with a Get`() {
        val e = Env(tier = CrossAppTier.Installed)
        e.request()
        assertEquals("Your Lifetime discount", e.box()?.kicker)
        val (installed, life) = e.rows()
        assertEquals("-10%", installed.pill)
        assertEquals(PillStyle.Applied, installed.pillStyle)
        assertEquals("OctoApp installed", installed.title)
        assertEquals("Applied to Lifetime", installed.subtitle)
        assertFalse(installed.showsGet)
        assertEquals("-30%", life.pill)
        assertEquals(PillStyle.Plain, life.pillStyle)
        assertEquals("Get OctoApp Lifetime", life.title)
        assertEquals("Replaces your 10%; discounts do not add up", life.subtitle)
        assertTrue(life.showsGet)
        assertTrue(life.orBefore)
        assertFalse(installed.orBefore)
    }

    @Test
    fun `P6 tier Lifetime applies 30 and shows the 10 as not added`() {
        val e = Env(tier = CrossAppTier.Lifetime)
        e.request()
        val (installed, life) = e.rows()
        assertEquals(PillStyle.NotAdded, installed.pillStyle)
        assertEquals("Not added; your 30% applies instead", installed.subtitle)
        assertFalse(installed.showsGet)
        assertEquals(PillStyle.Applied, life.pillStyle)
        assertEquals("OctoApp Lifetime owned", life.title)
        assertEquals("Applied to Lifetime", life.subtitle)
    }

    @Test
    fun `P6 without OctoApp the default subtitles show and no best exists`() {
        val e = Env(tier = CrossAppTier.None, promote = true)
        e.request()
        assertEquals("Unlock a Lifetime discount", e.box()?.kicker)
        val (installed, life) = e.rows()
        assertEquals("Install OctoApp", installed.title)
        assertEquals("Both apps are a team", installed.subtitle)
        assertTrue(installed.showsGet)
        assertEquals("Get OctoApp", installed.getA11y)
        assertEquals("Already own it? Just open OctoApp once", life.subtitle)
        assertEquals("Get OctoApp Lifetime", life.getA11y)
    }

    @Test
    fun `P6 a sale beats a lower discount and a higher one is offered with Replaces`() {
        // sale 40% (29,99), tier None, promote: 10% is lower, 30% is lower too
        val low = Env(saleMicros = 29_990_000, tier = CrossAppTier.None, promote = true)
        low.request()
        assertEquals("Lower than the 40% sale", low.rows()[0].subtitle)
        assertFalse(low.rows()[0].showsGet)
        assertEquals("Lower than the 40% sale", low.rows()[1].subtitle)
        // sale 20% (39,99): 30% is bigger
        val bigger = Env(saleMicros = 39_990_000, tier = CrossAppTier.None, promote = true)
        bigger.request()
        assertEquals("Lower than the 20% sale", bigger.rows()[0].subtitle)
        assertEquals("Replaces the 20% sale; discounts do not add up", bigger.rows()[1].subtitle)
        assertTrue(bigger.rows()[1].showsGet)
        assertEquals("Unlock a Lifetime discount", bigger.box()?.kicker)
    }

    @Test
    fun `P6 a discount as big as the sale reads Same as`() {
        // sale 30% (34,99) = the 30% product: the sale wins the tie (X4), the 30% row is the same, not lower
        val e = Env(saleMicros = 34_990_000, tier = CrossAppTier.None, promote = true)
        e.request()
        assertEquals("Lower than the 30% sale", e.rows()[0].subtitle)
        assertEquals("Same as the 30% sale", e.rows()[1].subtitle)
        assertFalse(e.rows()[1].showsGet)
    }

    @Test
    fun `P6 an OctoApp discount that beats the sale adds a struck competitor row`() {
        val e = Env(saleMicros = 39_990_000, tier = CrossAppTier.Lifetime)
        e.request()
        val rows = e.rows()
        assertEquals(3, rows.size)
        assertEquals("Introductory sale", rows[0].title)
        assertEquals("-20%", rows[0].pill)
        assertEquals(PillStyle.NotAdded, rows[0].pillStyle)
        assertEquals("Not added; your 30% applies instead", rows[0].subtitle)
        assertEquals(PillStyle.NotAdded, rows[1].pillStyle)
        assertEquals(PillStyle.Applied, rows[2].pillStyle)
        assertTrue(rows[1].orBefore && rows[2].orBefore)
    }

    @Test
    fun `P6 the sale is the best when it ties or wins and an installed tier is not added`() {
        val e = Env(saleMicros = 34_990_000, tier = CrossAppTier.Lifetime)
        e.request()
        val (installed, life) = e.rows()
        assertEquals("Not added; the 30% sale applies instead", installed.subtitle)
        assertEquals("Not added; the 30% sale applies instead", life.subtitle)
        assertEquals("Unlock a Lifetime discount", e.box()?.kicker)
    }

    @Test
    fun `P6 a row whose product has no price is left out and the box goes without any price`() {
        val one = Env(tier = CrossAppTier.Installed, octo30Micros = null)
        one.request()
        assertEquals(listOf("installed"), one.rows().map { it.id })
        val none = Env(tier = CrossAppTier.Installed, octo10Micros = null, octo30Micros = null)
        none.request()
        assertNull(none.box())
    }

    @Test
    fun `P6 on Switch to lifetime the subscriber price takes the sale's place`() {
        val e = Env(tier = CrossAppTier.Lifetime, octo30Micros = 29_990_000)
        e.subscribeAndSwitch()
        val rows = e.rows()
        assertEquals("Subscriber price", rows[0].title)
        assertEquals("-30%", rows[0].pill)
        assertEquals("Not added; your 40% applies instead", rows[0].subtitle)
        assertEquals("Your Lifetime discount", e.box()?.kicker)

        val upgrade = Env(tier = CrossAppTier.None, promote = true)
        upgrade.subscribeAndSwitch()
        assertEquals("lifetimeUpgrade", upgrade.s.plans.single().id)
        assertEquals(listOf("Lower than your subscriber price", "Same as your subscriber price"), upgrade.rows().map { it.subtitle })
    }

    @Test
    fun `P7 Get opens the store page for Install and the purchase screen for Lifetime when OctoApp is installed`() {
        val none = Env(tier = CrossAppTier.None, promote = true)
        none.request()
        none.vm.onPlanSelected("monthly")
        none.vm.onGetOctoAppClicked("lifetime")
        assertEquals("https://store.test/octoapp", none.s.octoAppLaunch?.url)
        assertFalse(none.s.octoAppLaunch!!.preferOctoApp)
        none.vm.onOctoAppLaunched()
        assertNull(none.s.octoAppLaunch)
        none.vm.onGetOctoAppClicked("installed")
        assertEquals("https://store.test/octoapp", none.s.octoAppLaunch?.url)
        assertEquals("monthly", none.s.plans.single { it.selected }.id)

        val installed = Env(tier = CrossAppTier.Installed)
        installed.request()
        installed.vm.onGetOctoAppClicked("lifetime")
        assertEquals("https://app.octoapp.eu/become-supporter", installed.s.octoAppLaunch?.url)
        assertTrue(installed.s.octoAppLaunch!!.preferOctoApp)
        assertNull(installed.s.toast)
    }

    @Test
    fun `P8 promoteInstall defaults to false and is read per platform`() {
        val bundled = AppConfig.bundled().purchase.crossApp
        assertFalse(bundled!!.promotesInstall(StoreKind.GooglePlay))
        assertFalse(bundled.promotesInstall(StoreKind.AppStore))
        val missing = AppConfig.parse("""{"version":1,"purchase":{"crossApp":{}}}""").getOrThrow().purchase.crossApp!!
        assertFalse(missing.promotesInstall(StoreKind.GooglePlay))
        val android = AppConfig.parse("""{"version":1,"purchase":{"crossApp":{"promoteInstall":{"android":true}}}}""").getOrThrow().purchase.crossApp!!
        assertTrue(android.promotesInstall(StoreKind.GooglePlay))
        assertFalse(android.promotesInstall(StoreKind.AppStore))
    }

    @Test
    fun `P9 the box is hidden without OctoApp or before the first read or outside the plans view`() {
        val none = Env(tier = CrossAppTier.None)
        none.request()
        assertNull(none.box())
        val promoted = Env(tier = CrossAppTier.None, promote = true)
        promoted.request()
        assertNotNull(promoted.box())

        val unread = Env(tier = CrossAppTier.Installed)
        unread.crossApp.setRead(false)
        unread.request()
        assertNull(unread.box())
        unread.crossApp.setRead(true)
        assertNotNull(unread.box())

        unread.vm.onPlanSelected("lifetime")
        unread.vm.onPrimaryClicked()
        assertNull(unread.box())
    }

    // endregion

    private companion object {
        /** Mirrors PaywallViewModel.STORE_TIMEOUT_MS (private there): 2 min, long enough to type card details in the store sheet. */
        const val STORE_TIMEOUT_MS = 120_000L
    }
}
