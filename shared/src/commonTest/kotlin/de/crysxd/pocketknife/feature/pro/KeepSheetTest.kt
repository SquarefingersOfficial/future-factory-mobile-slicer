package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.project.FakeDateFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** AC17 (keep sheet), AC18 (keep instead) and AC4 (Pro again) of the pro spec through the paywall view model. */
@OptIn(ExperimentalCoroutinesApi::class)
class KeepSheetTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val closers = mutableListOf<() -> Unit>()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() {
        closers.forEach { it() }
        Dispatchers.resetMain()
    }

    private val a1 = printer("a1", "A", "Alpha")
    private val b1 = printer("b1", "B", "Beta")
    private val c1 = printer("c1", "C", "Gamma")

    private inner class Env(printers: List<PrinterRef> = listOf(a1, b1, c1)) {
        val h = ProHarness()
        val gate = ProGate(tier = { h.state.tier })
        val ran = mutableListOf<String>()
        val vm: PaywallViewModel
        val s get() = vm.state.value

        init {
            h.printers.set(printers)
            // Gamma used 2 days ago, Beta 1 day ago, Alpha just now: Alpha is the most recently used.
            h.entitlements.recordPrinterUsed("c1")
            h.advance(DAY)
            h.entitlements.recordPrinterUsed("b1")
            h.advance(DAY)
            h.entitlements.recordPrinterUsed("a1")
            vm = PaywallViewModel(
                entitlements = h.entitlements,
                gate = gate,
                appConfig = h.appConfig,
                dateFormatter = FakeDateFormatter(),
                clock = { h.now },
                storeKind = StoreKind.GooglePlay,
                restoreOnPaywall = false,
                trialFromStore = false,
            )
            closers += { vm.close() }
            closers += { h.close() }
        }

        /** Trial runs, ends, and the app comes back (the next foreground). */
        fun lapse() {
            h.entitlements.purchase(ConfigPlan.Trial)
            h.foreground(after = 73 * HOUR)
        }
    }

    @Test
    fun `AC17 keep sheet shows once after a lapse with two printer models`() {
        val e = Env()
        assertFalse(e.s.visible)
        e.lapse()
        assertTrue(e.s.visible)
        assertEquals(PaywallPhase.KeepPrinter, e.s.phase)
        assertEquals(Strings.Pro.KEEP_TITLE, e.s.title)
        assertEquals(listOf("Alpha", "Beta", "Gamma"), e.s.keepRows.map { it.name })
        assertEquals(listOf("Used 3 days ago", "Used 4 days ago", "Used 5 days ago"), e.s.keepRows.map { it.subtitle })
        assertEquals(listOf(true, false, false), e.s.keepRows.map { it.selected }, "preselected = most recently used")
        assertEquals(Strings.Pro.KEEP_CONFIRM, e.s.primaryLabel)
        assertEquals(Strings.Pro.KEEP_UNLOCK, e.s.keepUnlockLabel)

        e.vm.onKeepConfirmed()
        assertFalse(e.s.visible)
        e.h.foreground(after = HOUR)
        e.h.foreground(after = HOUR)
        assertFalse(e.s.visible, "never twice")
    }

    @Test
    fun `AC17 relative time wording`() {
        assertEquals("Used today", Strings.Pro.usedAgo(0))
        assertEquals("Used yesterday", Strings.Pro.usedAgo(1))
        assertEquals("Used 3 days ago", Strings.Pro.usedAgo(3))
        assertEquals("Used last week", Strings.Pro.usedAgo(8))
        assertEquals("Used 3 weeks ago", Strings.Pro.usedAgo(21))
        assertEquals("Used last month", Strings.Pro.usedAgo(30))
        assertEquals("Used 3 months ago", Strings.Pro.usedAgo(95))
        assertNull(Strings.Pro.usedAgo(null))
    }

    @Test
    fun `AC17 keep this printer locks the others and shows the toast`() {
        val e = Env()
        e.lapse()
        e.vm.onKeepRowSelected(e.s.keepRows[1].id)
        assertEquals(listOf(false, true, false), e.s.keepRows.map { it.selected })
        e.vm.onKeepConfirmed()
        assertFalse(e.s.visible)
        assertEquals("Keeping Beta", e.s.toast?.message)
        assertEquals("lib:V/B", e.h.state.keptPrinterModel)
        assertEquals(setOf("a1", "c1"), e.h.state.lockedPrinterIds)
        e.vm.onToastShown()
        assertNull(e.s.toast)
    }

    @Test
    fun `AC17 dismiss keeps the most recently used`() {
        val e = Env()
        e.lapse()
        e.vm.onCloseClicked()
        assertFalse(e.s.visible)
        assertEquals("lib:V/A", e.h.state.keptPrinterModel)
        assertEquals(setOf("b1", "c1"), e.h.state.lockedPrinterIds)
        assertFalse(e.h.state.needsKeepChoice)
        e.h.foreground(after = HOUR)
        assertFalse(e.s.visible, "dismissed once = handled")
    }

    @Test
    fun `AC17 Unlock Pro opens the paywall with the printers kicker and closing it keeps the most recent`() {
        val e = Env()
        e.lapse()
        e.vm.onKeepUnlockClicked()
        assertTrue(e.s.visible)
        assertEquals(PaywallPhase.Plans, e.s.phase)
        assertEquals(Strings.Pro.KICKER_PRINTERS, e.s.kicker)
        assertNull(e.s.showKeepInstead)
        e.vm.onCloseClicked()
        assertFalse(e.s.visible)
        assertEquals("lib:V/A", e.h.state.keptPrinterModel)
        assertFalse(e.h.state.needsKeepChoice)
    }

    @Test
    fun `AC17 never shows for Pro Trial or a single model`() {
        val one = Env(printers = listOf(a1, printer("a2", "A", "Alpha 0.6")))
        one.lapse()
        assertFalse(one.s.visible, "one model")

        val trial = Env()
        trial.h.entitlements.purchase(ConfigPlan.Trial)
        trial.h.foreground()
        assertEquals(ProTier.Trial, trial.h.state.tier)
        assertFalse(trial.s.visible, "trial")

        val pro = Env()
        pro.h.store.grant(lifetime(pro.h.now))
        pro.h.foreground(after = 100 * DAY)
        assertEquals(ProTier.Pro, pro.h.state.tier)
        assertFalse(pro.s.visible, "pro")

        val never = Env()
        never.h.foreground()
        assertFalse(never.s.visible, "Free that was never entitled")
    }

    @Test
    fun `AC17 a lapse while the app is in use waits for the next foreground`() {
        val e = Env()
        e.h.entitlements.purchase(ConfigPlan.Trial)
        e.h.advance(73 * HOUR)
        // Something refreshes the state while the app is in use (a printer is added): lapsed, choice open, but no sheet yet.
        e.h.printers.set(listOf(a1, b1, c1, printer("d1", "D", "Delta")))
        assertTrue(e.h.state.needsKeepChoice)
        assertFalse(e.s.visible)
        e.h.foreground()
        assertTrue(e.s.visible)
        assertEquals(4, e.s.keepRows.size)
    }

    @Test
    fun `AC17 the sheet waits while the paywall is open and shows after it closes`() {
        val e = Env()
        e.gate.request(feature = ProFeature.Duplicate) {}
        assertTrue(e.s.visible)
        e.lapse()
        assertEquals(PaywallPhase.Plans, e.s.phase, "the open paywall stays")
        e.vm.onCloseClicked()
        assertEquals(PaywallPhase.KeepPrinter, e.s.phase)
        assertTrue(e.s.visible)
    }

    @Test
    fun `AC18 keep this printer instead switches once and then only the paywall remains`() {
        val e = Env()
        e.lapse()
        e.vm.onKeepConfirmed()
        assertEquals("lib:V/A", e.h.state.keptPrinterModel)
        assertTrue(e.h.state.canSwitchKeptPrinter)

        e.gate.request(feature = ProFeature.MultiplePrinters, printerId = "b1", onCancelled = { e.ran += "cancelled" }, onGranted = { e.ran += "granted" })
        assertTrue(e.s.visible)
        assertEquals(Strings.Pro.KICKER_PRINTERS, e.s.kicker)
        assertEquals(Strings.Pro.KEEP_INSTEAD, e.s.showKeepInstead)
        e.vm.onKeepInsteadClicked()
        assertFalse(e.s.visible)
        assertEquals("Keeping Beta", e.s.toast?.message)
        assertEquals("lib:V/B", e.h.state.keptPrinterModel)
        assertEquals(setOf("a1", "c1"), e.h.state.lockedPrinterIds)
        assertFalse(e.h.state.canSwitchKeptPrinter)
        assertEquals(listOf("cancelled"), e.ran)

        e.gate.request(feature = ProFeature.MultiplePrinters, printerId = "c1") {}
        assertTrue(e.s.visible)
        assertNull(e.s.showKeepInstead, "the switch is used")
        e.vm.onKeepInsteadClicked()
        assertEquals("lib:V/B", e.h.state.keptPrinterModel)
    }

    @Test
    fun `AC18 no keep instead while the keep choice is still open or without a tapped printer`() {
        val e = Env()
        e.gate.request(feature = ProFeature.MultiplePrinters) {}
        assertNull(e.s.showKeepInstead)
        e.vm.onCloseClicked()
        e.lapse()
        e.vm.onCloseClicked() // dismiss the keep sheet
        e.gate.request(feature = ProFeature.Duplicate) {}
        assertNull(e.s.showKeepInstead, "only the printer paywall offers it")
    }

    @Test
    fun `AC4 regaining Pro unlocks everything at once and the sheet is gone`() {
        val e = Env()
        e.lapse()
        assertTrue(e.s.visible)
        e.h.store.grant(lifetime(e.h.now))
        assertEquals(ProTier.Pro, e.h.state.tier)
        assertFalse(e.s.visible, "keep sheet closes when Pro is back")
        assertTrue(e.h.state.lockedPrinterIds.isEmpty())
        assertNull(e.h.state.keptPrinterModel)
        assertTrue(e.h.state.canAddPrinter)
        assertFalse(e.h.state.needsKeepChoice)
        assertNotNull(e.s)
    }

    // region review findings

    @Test
    fun `a gate request that arrives while the keep sheet is up waits and opens after the keep choice`() {
        val e = Env()
        e.lapse()
        assertEquals(PaywallPhase.KeepPrinter, e.s.phase)
        e.gate.request(feature = ProFeature.Duplicate, onCancelled = { e.ran += "cancelled" }, onGranted = { e.ran += "granted" })
        assertEquals(PaywallPhase.KeepPrinter, e.s.phase, "the keep sheet stays first")
        assertTrue(e.ran.isEmpty())
        e.vm.onKeepConfirmed()
        assertTrue(e.h.state.needsKeepChoice.not(), "the choice is resolved, not lost")
        assertEquals(PaywallPhase.Plans, e.s.phase)
        assertEquals(Strings.Pro.KICKER_DUPLICATE, e.s.kicker)
        e.vm.onCloseClicked()
        assertEquals(listOf("cancelled"), e.ran)
    }

    @Test
    fun `dismissing the keep sheet also resolves the choice and then shows the waiting request`() {
        val e = Env()
        e.lapse()
        e.gate.request(feature = ProFeature.Duplicate, onCancelled = { e.ran += "cancelled" }, onGranted = { e.ran += "granted" })
        e.vm.onCloseClicked() // swipe the keep sheet away
        assertFalse(e.h.state.needsKeepChoice, "dismissed = most recently used model kept")
        assertTrue(e.s.visible)
        assertEquals(Strings.Pro.KICKER_DUPLICATE, e.s.kicker)
        assertTrue(e.ran.isEmpty(), "the gate request is still alive")
        e.vm.onCloseClicked()
        assertEquals(listOf("cancelled"), e.ran)
    }

    // endregion
}
