package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.core.DateFormatter
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.ViewModel
import de.crysxd.pocketknife.feature.project.ToastState
import io.github.aakira.napier.Napier
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The paywall sheet (pro spec AC6, AC10 to AC15), a process singleton like the profile import flow: it opens when a gated action asks
 * ([ProGate.pending]) and from App settings ([PaywallEntry]), and the platform hosts show [state] above every screen. Close = [ProGate.cancel],
 * Done on a success screen = [ProGate.grant]. The store layer is [Entitlements]; this class only decides what the sheet shows.
 */
class PaywallViewModel(
    private val entitlements: Entitlements,
    private val gate: ProGate,
    private val appConfig: AppConfigRepository,
    private val dateFormatter: DateFormatter,
    private val clock: () -> Long,
    private val storeKind: StoreKind = platformStoreKind(),
    /** AC10: Restore on the paywall (iOS). */
    private val restoreOnPaywall: Boolean = platformRestoreOnPaywall(),
    /** AC12: the trial is a store item (iOS) and needs the store's answer; Android starts it locally. */
    private val trialFromStore: Boolean = platformTrialFromStore(),
    /**
     * AC25: the store is the sandbox, where no money is charged; the paywall says so. Detected at run time (the same binary goes
     * TestFlight -> App Store, so no build flag). App Review also uses the sandbox and sees the note, hence its wording never says "test build".
     */
    private val testStore: Boolean = platformStoreIsTest(),
    /** Store review AC4: told when the paywall shows; null = nobody listens (tests). */
    private val review: de.crysxd.pocketknife.feature.review.ReviewPrompter? = null,
    /** Cross-app spec X1, X2: the discount tier of the other app; re-read when the paywall opens and when the app comes to the foreground. */
    private val crossApp: CrossAppSource = NoCrossApp,
    /** Cross-app spec P7: OctoApp's store page on this platform. */
    private val octoAppStoreUrl: String = de.crysxd.pocketknife.feature.print.OctoAppBridge.PLAY_STORE_URL,
) : ViewModel(), PaywallEntry {

    private enum class View { Plans, Purchasing, Restoring, PurchaseSuccess, RestoreFound, PurchaseFailed, RestoreFailed, Pending, NothingFound, Keep, CancelSubscription }

    private data class Internal(
        val visible: Boolean = false,
        val view: View = View.Plans,
        val request: PaywallRequest? = null,
        /** The plan the user picked in this session; null = the default (Lifetime while its sale runs, else Yearly). */
        val selected: ConfigPlan? = null,
        /** The plan the store is buying / just bought. */
        val bought: ConfigPlan? = null,
        /** AC17: the model key selected on the keep sheet. */
        val keepSelected: String? = null,
        /** The paywall was opened from the keep sheet's "Unlock Pro": closing it without Pro counts as dismissing the keep sheet. */
        val fromKeep: Boolean = false,
        /** The tier when the purchase started: success counts only when the tier moved up from it (AC13). */
        val startTier: ProTier = ProTier.Free,
        /** The store said Success but the tier has not flipped yet: still busy, waiting for the entitlements. */
        val awaitingTier: Boolean = false,
        val toast: ToastState? = null,
        /** AC26: "Switch to lifetime" of a subscriber: one lifetime plan, success = the plan became Lifetime. */
        val switchToLifetime: Boolean = false,
        /** AC26: seconds until the cancel button of [View.CancelSubscription] unlocks. */
        val countdown: Int = 0,
        /** AC26: one-shot URL for the host (the store's subscription management). */
        val openUrl: String? = null,
        /** Cross-app spec P7: one-shot link into OctoApp (store page or purchase screen). */
        val octoAppLaunch: OctoAppLaunch? = null,
    )

    /** Debug builds (`paywall` PK_DEBUG tokens): fake prices and a fixed trial / plan state so every screen renders without a store. */
    private class DebugMode(val trialUsed: Boolean, val sale: SaleConfig? = null, val promoteInstall: Boolean = false)

    private var internal = Internal()
    private var debug: DebugMode? = null
    private var seenPurchase = entitlements.purchaseOutcome.value?.seq ?: 0
    private var seenRestore = entitlements.restoreOutcome.value?.seq ?: 0
    private var toastCounter = 0
    private var watchdog: Job? = null
    private var countdownJob: Job? = null
    private var ticker: Job? = null
    private var inBackground = false

    /** A gate request that arrived while the keep sheet was up: it opens when the keep sheet is resolved (AC17 first, then the gated action's paywall). */
    private var queuedRequest: PaywallRequest? = null

    /** The keep sheet was shown for the current due period (the store layer answers a moment after the choice; never twice). */
    private var keepOffered = false

    private val mutableState = MutableStateFlow(render())
    val state: StateFlow<PaywallState> = mutableState

    init {
        scope.launch {
            gate.pending.collect { request ->
                if (request != null && request.id != internal.request?.id && request.id != queuedRequest?.id) {
                    if (internal.view == View.Keep) {
                        Napier.i(tag = TAG, message = "gate request waits for the keep sheet")
                        queuedRequest = request
                    } else {
                        open(request)
                    }
                }
            }
        }
        scope.launch {
            entitlements.state.collect { pro ->
                // Pro came back (or the choice was made elsewhere) while the keep sheet is up: it has nothing left to ask.
                if (internal.view == View.Keep && !pro.needsKeepChoice) {
                    update { it.copy(visible = false, view = View.Plans, keepSelected = null) }
                    openQueued()
                } else if (internal.bought != null && satisfied() && (internal.view == View.Purchasing && internal.awaitingTier || internal.view in LATE_VIEWS)) {
                    // The tier arrived after the store's answer (or after the timeout): now the purchase counts.
                    Napier.i(tag = TAG, message = "tier arrived: purchase success")
                    watchdog?.cancel()
                    showSuccess()
                } else {
                    publish()
                }
            }
        }
        scope.launch {
            entitlements.keepPromptDue.collect { due ->
                if (!due) keepOffered = false
                maybeShowKeep()
            }
        }
        scope.launch { entitlements.prices.collect { publish() } }
        scope.launch { appConfig.config.collect { publish() } }
        scope.launch { crossApp.tier.collect { publish() } }
        scope.launch { crossApp.read.collect { publish() } }
        scope.launch {
            entitlements.purchaseOutcome.collect { outcome ->
                if (outcome == null || outcome.seq <= seenPurchase) return@collect
                seenPurchase = outcome.seq
                onPurchaseOutcome(outcome)
            }
        }
        scope.launch {
            entitlements.restoreOutcome.collect { outcome ->
                if (outcome == null || outcome.seq <= seenRestore) return@collect
                seenRestore = outcome.seq
                onRestoreOutcome(outcome)
            }
        }
    }

    // ---- Intents -------------------------------------------------------------------------------

    /** Radio row. Ignored while busy. */
    fun onPlanSelected(id: String) {
        Napier.i(tag = TAG, message = "onPlanSelected($id)")
        val plan = ConfigPlan.of(id) ?: return
        if (internal.view != View.Plans) return
        update { it.copy(selected = plan) }
    }

    /** Start free trial / Subscribe / Buy (AC13): the system sheet opens, the paywall shows the busy state; double taps are ignored. */
    fun onPrimaryClicked() {
        val s = mutableState.value
        Napier.i(tag = TAG, message = "onPrimaryClicked")
        if (internal.view != View.Plans || !s.primaryEnabled) return
        val plan = selectedPlan()
        Napier.i(tag = TAG, message = "purchase starts: plan ${plan.key}")
        update { it.copy(view = View.Purchasing, bought = plan, startTier = proState().tier, awaitingTier = false) }
        // If the store never answers (Play billing that never connects) the sheet must not trap the user.
        if (debug == null) armWatchdog(awaiting = false, timeoutMs = STORE_TIMEOUT_MS, then = View.PurchaseFailed)
        if (debug == null) entitlements.purchase(plan = plan, productId = storeId(plan))
    }

    /** Restore purchase on the paywall (iOS, AC14). */
    fun onRestoreClicked() {
        Napier.i(tag = TAG, message = "onRestoreClicked")
        if (internal.view != View.Plans) return
        startRestore()
    }

    /**
     * Toolbar close, scrim, swipe down, Android back (AC15): not while the system purchase sheet is up, and never on the cancel-your-subscription
     * screen (AC26: only its button leaves it). Drops the gated action.
     */
    fun onCloseClicked() {
        Napier.i(tag = TAG, message = "onCloseClicked")
        if (internal.view == View.Purchasing || internal.view == View.CancelSubscription) return
        close(granted = false)
    }

    /** A button of a result screen ([ResultAction.id]). */
    fun onResultAction(id: String) {
        Napier.i(tag = TAG, message = "onResultAction($id)")
        when (id) {
            // Done grants the gated action only with Pro or a trial in hand (the success screen is only shown then, this is the second lock).
            ACTION_DONE -> close(granted = proState().entitled)
            ACTION_TRY_AGAIN -> if (internal.view == View.RestoreFailed) startRestore() else update { it.copy(view = View.Plans) }
            ACTION_SEE_PRO -> update { it.copy(view = View.Plans) }
            ACTION_CANCEL_SUBSCRIPTION -> {
                // AC26: the button is the only way out, and only after the countdown; it opens the store's subscription management.
                if (internal.view != View.CancelSubscription || internal.countdown > 0) return
                Napier.i(tag = TAG, message = "switch to lifetime: opening subscription management")
                update { it.copy(openUrl = manageUrl()) }
                close(granted = proState().entitled)
            }
            else -> if (internal.view != View.CancelSubscription) close(granted = false)
        }
    }

    /** AC17: radio row of the keep sheet ([KeepRow.id] = model key). */
    fun onKeepRowSelected(id: String) {
        Napier.i(tag = TAG, message = "onKeepRowSelected")
        if (internal.view != View.Keep || entitlements.printerModels().none { it.key == id }) return
        update { it.copy(keepSelected = id) }
    }

    /** AC17: "Keep this printer". Others lock, the sheet closes, toast "Keeping <name>". */
    fun onKeepConfirmed() {
        Napier.i(tag = TAG, message = "onKeepConfirmed")
        if (internal.view != View.Keep) return
        val model = entitlements.printerModels().firstOrNull { it.key == internal.keepSelected } ?: return
        entitlements.onKeepConfirmed(model.key)
        update { it.copy(visible = false, view = View.Plans, keepSelected = null, toast = toastOf(Strings.Pro.keeping(model.name))) }
        openQueued()
    }

    /** AC17: "Unlock Pro" on the keep sheet shows the paywall (kicker "More printers are Pro"). */
    fun onKeepUnlockClicked() {
        Napier.i(tag = TAG, message = "onKeepUnlockClicked")
        if (internal.view != View.Keep) return
        update { it.copy(view = View.Plans, request = PaywallRequest(id = LOCAL_REQUEST_ID, feature = ProFeature.MultiplePrinters), fromKeep = true) }
        if (!entitlements.prices.value.loaded) entitlements.loadProducts()
    }

    /** AC18: "Keep this printer instead" under the plans of a locked printer: that model becomes the kept one (once), toast, the sheet closes. */
    fun onKeepInsteadClicked() {
        Napier.i(tag = TAG, message = "onKeepInsteadClicked")
        if (internal.view != View.Plans) return
        val printerId = internal.request?.printerId ?: return
        if (debug != null) {
            close(granted = false)
            return
        }
        val model = entitlements.modelOf(printerId)
        if (model == null || !proState().canSwitchKeptPrinter) return
        entitlements.onKeptPrinterSwitched(model.key)
        update { it.copy(toast = toastOf(Strings.Pro.keeping(model.name))) }
        close(granted = false)
    }

    /**
     * Cross-app spec P7: "Get" of a discount box row. The installed row opens OctoApp's store page; the Lifetime row its purchase screen when
     * OctoApp is installed, else the store page. No toast; the foreground read updates the box when the user comes back.
     */
    fun onGetOctoAppClicked(rowId: String) {
        Napier.i(tag = TAG, message = "onGetOctoAppClicked($rowId)")
        if (internal.view != View.Plans) return
        val installed = crossApp.tier.value != CrossAppTier.None
        val launch = when {
            rowId == "lifetime" && installed -> OctoAppLaunch(url = OCTOAPP_PURCHASE_URL, preferOctoApp = true)
            rowId == "lifetime" || rowId == "installed" -> OctoAppLaunch(url = octoAppStoreUrl, preferOctoApp = false)
            else -> return
        }
        update { it.copy(octoAppLaunch = launch) }
    }

    /** The host opened [PaywallState.octoAppLaunch]. */
    fun onOctoAppLaunched() {
        Napier.i(tag = TAG, message = "onOctoAppLaunched")
        update { it.copy(octoAppLaunch = null) }
    }

    /** The host opened [PaywallState.openUrl] (AC26). */
    fun onUrlOpened() {
        Napier.i(tag = TAG, message = "onUrlOpened")
        update { it.copy(openUrl = null) }
    }

    fun onToastShown() {
        Napier.i(tag = TAG, message = "onToastShown")
        update { it.copy(toast = null) }
    }

    override fun onOpenFromSettings() {
        Napier.i(tag = TAG, message = "onOpenFromSettings")
        open(request = null)
    }

    override fun onSwitchToLifetime() {
        Napier.i(tag = TAG, message = "onSwitchToLifetime")
        open(request = null)
        update { it.copy(switchToLifetime = true) }
    }

    /** AC28: the sale card of the project list: the paywall with the sale plan preselected. */
    override fun onOpenSale() {
        Napier.i(tag = TAG, message = "onOpenSale")
        open(request = null)
        val plan = activeSale()?.let { ConfigPlan.of(it.plan) } ?: return
        update { it.copy(selected = plan) }
    }

    /** The app went to the background: the sale countdown stops (AC28). */
    fun onAppBackgrounded() {
        Napier.i(tag = TAG, message = "onAppBackgrounded")
        inBackground = true
        ticker?.cancel()
        ticker = null
    }

    /** The app is back: one render brings the countdown up to date and the timer runs on (AC28). */
    fun onAppForegrounded() {
        Napier.i(tag = TAG, message = "onAppForegrounded")
        inBackground = false
        crossApp.refresh()
        publish()
    }

    /** AC28: tap on the sale card: selects the sale plan. */
    fun onSaleBannerClicked() {
        Napier.i(tag = TAG, message = "onSaleBannerClicked")
        if (internal.view != View.Plans) return
        val plan = visiblePlans().firstOrNull { saleOn(it) != null } ?: return
        update { it.copy(selected = plan) }
    }

    override fun onRestoreFromSettings() {
        Napier.i(tag = TAG, message = "onRestoreFromSettings")
        open(request = null)
        startRestore()
    }

    // ---- Debug ---------------------------------------------------------------------------------

    /**
     * Debug builds: `paywall`, `paywall:advanced|import|duplicate|printers|bundle|keepinstead`, `paywallPhase:<phase>`, `paywallSale` (a running Lifetime sale, AC27) among the PK_DEBUG tokens opens the
     * sheet with fake prices (no store). Phases: plans, used (trial used), purchasing, success-pro, success-sub, success-trial, failed, pending,
     * nothing, restoring. Returns false when [commands] has no paywall token.
     */
    fun debugShow(commands: String?): Boolean {
        val tokens = commands?.split(',')?.map { it.trim() }.orEmpty()
        val feature = tokens.firstOrNull { it == "paywall" || it.startsWith("paywall:") }
        val phase = tokens.firstOrNull { it.startsWith("paywallPhase:") }?.removePrefix("paywallPhase:")
        if (feature == null && phase == null) return false
        Napier.i(tag = TAG, message = "debug paywall ${feature ?: ""} ${phase ?: ""}")
        val request = when (feature?.removePrefix("paywall:")) {
            "advanced" -> PaywallRequest(id = -1, feature = ProFeature.AdvancedPrintSettings)
            "duplicate" -> PaywallRequest(id = -1, feature = ProFeature.Duplicate)
            "multicolor" -> PaywallRequest(id = -1, feature = ProFeature.MultiColor)
            "printers" -> PaywallRequest(id = -1, feature = ProFeature.MultiplePrinters)
            "keepinstead" -> PaywallRequest(id = -1, feature = ProFeature.MultiplePrinters, printerId = "debug")
            else -> null
        }
        val switch = feature == "paywall:switch" || phase == "cancel-sub"
        debug = DebugMode(trialUsed = phase == "used", sale = DebugSale.fromTokens(tokens = tokens, now = clock()), promoteInstall = "paywallPromote" in tokens)
        crossApp.refresh()
        val view = when (phase) {
            "purchasing" -> View.Purchasing
            "restoring" -> View.Restoring
            "success-pro", "success-sub", "success-trial" -> View.PurchaseSuccess
            "failed" -> View.PurchaseFailed
            "pending" -> View.Pending
            "nothing" -> View.NothingFound
            "cancel-sub" -> View.CancelSubscription
            else -> View.Plans
        }
        val bought = when (phase) {
            "success-pro" -> ConfigPlan.Lifetime
            "success-sub" -> ConfigPlan.Yearly
            "success-trial" -> ConfigPlan.Trial
            "purchasing" -> ConfigPlan.Yearly
            "cancel-sub" -> ConfigPlan.LifetimeUpgrade
            else -> null
        }
        update { Internal(visible = true, view = view, request = request, bought = bought, toast = it.toast, switchToLifetime = switch) }
        if (view == View.CancelSubscription) startCountdown()
        return true
    }

    // ---- Internals -----------------------------------------------------------------------------

    private fun open(request: PaywallRequest?) {
        Napier.i(tag = TAG, message = "paywall opens (${request?.feature?.name ?: "settings"})")
        debug = null
        countdownJob?.cancel()
        crossApp.refresh()
        update { Internal(visible = true, view = View.Plans, request = request, toast = it.toast) }
        if (!entitlements.prices.value.loaded) entitlements.loadProducts()
    }

    private fun startRestore() {
        update { it.copy(view = View.Restoring) }
        entitlements.restore()
    }

    private fun close(granted: Boolean) {
        Napier.i(tag = TAG, message = "paywall closes (${if (granted) "done" else "dropped"})")
        debug = null
        watchdog?.cancel()
        countdownJob?.cancel()
        val wasKeep = internal.view == View.Keep
        val fromKeep = internal.fromKeep || wasKeep
        update {
            it.copy(
                visible = false,
                view = View.Plans,
                request = null,
                bought = null,
                keepSelected = null,
                fromKeep = false,
                awaitingTier = false,
                switchToLifetime = false,
                countdown = 0,
            )
        }
        // AC17: leaving the keep sheet (or the paywall it opened) without a choice keeps the most recently used printer.
        if (fromKeep && proState().needsKeepChoice) entitlements.onKeepDismissed()
        if (wasKeep && queuedRequest != null) {
            // The keep sheet is resolved; the gate request that was waiting behind it comes next.
            openQueued()
            return
        }
        queuedRequest = null
        if (granted) gate.grant() else gate.cancel()
        maybeShowKeep()
    }

    /** AC17: the keep sheet shows when it is due and nothing else is on screen; a paywall that is open now defers it to its close. */
    private fun maybeShowKeep() {
        if (!entitlements.keepPromptDue.value || keepOffered || internal.visible || debug != null) return
        val models = entitlements.printerModels()
        if (models.size < 2) return
        keepOffered = true
        Napier.i(tag = TAG, message = "keep sheet opens (${models.size} printer models)")
        update { Internal(visible = true, view = View.Keep, keepSelected = models.first().key, toast = it.toast) }
    }

    /** Opens the gate request that waited for the keep sheet, if the gate still has it; a user who is entitled by now gets the action at once. */
    private fun openQueued() {
        val request = queuedRequest ?: return
        queuedRequest = null
        if (gate.pending.value?.id != request.id) return
        if (proState().entitled) gate.grant() else open(request)
    }

    /** Success needs the tier to have moved up since the purchase started (a failed purchase of a trial user must not read as success). */
    private fun satisfied(): Boolean {
        val bought = internal.bought ?: return false
        // AC26: a subscriber is Pro already; switching counts once the plan is Lifetime.
        if (internal.switchToLifetime) return proState().plan == ProPlan.Lifetime
        val tier = proState().tier
        return if (bought == ConfigPlan.Trial) internal.startTier == ProTier.Free && tier != ProTier.Free else internal.startTier != ProTier.Pro && tier == ProTier.Pro
    }

    /** After [timeoutMs] a purchase that is still busy (and in the same wait kind) ends in [then]. */
    private fun armWatchdog(awaiting: Boolean, timeoutMs: Long, then: View) {
        watchdog?.cancel()
        watchdog = scope.launch {
            delay(timeoutMs)
            if (internal.view == View.Purchasing && internal.awaitingTier == awaiting) {
                Napier.w(tag = TAG, message = "purchase wait timed out (awaiting tier: $awaiting)")
                update { it.copy(view = then, awaitingTier = false) }
            }
        }
    }

    /** The success screen; AC26: after a switch to lifetime while the subscription still renews, the cancel-your-subscription screen first. */
    private fun showSuccess() {
        if (internal.switchToLifetime && proState().subscriptionRenews) {
            Napier.i(tag = TAG, message = "switch to lifetime done, subscription still renews: cancel screen")
            update { it.copy(view = View.CancelSubscription, awaitingTier = false) }
            startCountdown()
        } else {
            update { it.copy(view = View.PurchaseSuccess, awaitingTier = false) }
        }
    }

    /** AC26: the cancel button unlocks after [CANCEL_COUNTDOWN_S] seconds so the text gets read. */
    private fun startCountdown() {
        countdownJob?.cancel()
        update { it.copy(countdown = CANCEL_COUNTDOWN_S) }
        countdownJob = scope.launch {
            while (internal.countdown > 0) {
                delay(1_000)
                if (internal.view != View.CancelSubscription) return@launch
                update { it.copy(countdown = it.countdown - 1) }
            }
        }
    }

    private fun manageUrl(): String = if (storeKind == StoreKind.AppStore) Strings.Pro.MANAGE_URL_APPLE else Strings.Pro.MANAGE_URL_GOOGLE

    private fun toastOf(message: String) = ToastState(message = message, actionLabel = null, id = ++toastCounter)

    private fun onPurchaseOutcome(outcome: PurchaseOutcome) {
        Napier.i(tag = TAG, message = "purchase outcome plan=${outcome.plan?.key} result=${outcome.result.name}")
        if (internal.view != View.Purchasing) return
        watchdog?.cancel()
        update {
            when (outcome.result) {
                PurchaseResult.Success -> it.copy(bought = outcome.plan ?: it.bought)
                PurchaseResult.Cancelled -> it.copy(view = View.Plans, bought = null)
                PurchaseResult.Pending -> it.copy(view = View.Pending)
                PurchaseResult.Failed -> it.copy(view = View.PurchaseFailed)
            }
        }
        if (outcome.result == PurchaseResult.Success) {
            if (satisfied()) {
                showSuccess()
            } else {
                // The store says bought, the tier has not flipped yet: stay busy until it does (never show success or run the gated action without Pro).
                Napier.i(tag = TAG, message = "purchase succeeded, waiting for the tier")
                update { it.copy(awaitingTier = true) }
                armWatchdog(awaiting = true, timeoutMs = TIER_TIMEOUT_MS, then = View.Pending)
            }
        }
    }

    private fun onRestoreOutcome(outcome: RestoreOutcome) {
        Napier.i(tag = TAG, message = "restore outcome result=${outcome.result.name}")
        if (internal.view != View.Restoring) return
        update {
            when (outcome.result) {
                RestoreResult.Found -> it.copy(view = if (proState().entitled) View.RestoreFound else View.NothingFound)
                RestoreResult.NothingFound -> it.copy(view = View.NothingFound)
                RestoreResult.Failed -> it.copy(view = View.RestoreFailed)
            }
        }
    }

    private fun update(block: (Internal) -> Internal) {
        val wasVisible = internal.visible
        internal = block(internal)
        if (internal.visible && !wasVisible) review?.onPaywallShown()
        publish()
    }

    private fun publish() {
        val rendered = render()
        mutableState.value = rendered
        armTicker(rendered)
    }

    /**
     * AC28: re-renders every second while a countdown shows, else once when the running sale ends (label and card go, the row turns back).
     * Nothing runs while the paywall is hidden or no sale with an end is up.
     */
    private fun armTicker(rendered: PaywallState) {
        ticker?.cancel()
        ticker = null
        if (!internal.visible || inBackground) return
        val delayMs = SaleBanners.nextTickMs(sale = activeSale(), banner = rendered.saleBanner, now = clock()) ?: return
        ticker = scope.launch {
            delay(delayMs)
            publish()
        }
    }

    /** The sale that runs now (AC24 [AppConfig.runningSale]; the debug sale replaces it in debug mode). */
    private fun activeSale(): SaleConfig? {
        val now = clock()
        debug?.let { return it.sale?.takeIf { sale -> sale.activeAt(now) } }
        return appConfig.config.value.runningSale(storeKind, now)
    }

    /** The running sale when [plan]'s row sells its sale product (AC27, AC28). */
    private fun saleOn(plan: ConfigPlan): SaleConfig? {
        val sale = activeSale() ?: return null
        val id = storeId(plan)
        return sale.takeIf { ConfigPlan.of(it.plan) == plan && id != ownId(plan) && id == saleProductId(it) }
    }

    /** The product a running [sale] sells (the debug sale has its own fake id). */
    private fun saleProductId(sale: SaleConfig): String? = if (debug != null) DEBUG_SALE_ID else sale.idOf(storeKind)

    /** Cross-app spec P2: the discount product when it is the one the Lifetime row sells (X4); null otherwise. */
    private fun discountOn(plan: ConfigPlan): LifetimeChoice.Pick? = lifetimePick()?.takeIf { plan == ConfigPlan.Lifetime && it.kind == LifetimeChoice.Kind.Discount }

    /** Cross-app spec X4: the Lifetime product to sell now: cheapest of the plan's own, a running sale's and the current tier's discount product. */
    private fun lifetimePick(): LifetimeChoice.Pick? {
        val prices = prices()
        val config = appConfig.config.value
        return LifetimeChoice.choose(
            own = ownId(ConfigPlan.Lifetime),
            sale = lifetimeSaleId(),
            // Debug paywall: the bundled ids (a downloaded config may not have the section yet).
            discount = (if (debug != null) AppConfig.bundled() else config).crossAppIdOf(storeKind, crossApp.tier.value),
            priced = { prices.prices[it] != null },
            micros = { micros(it, prices) },
        )
    }

    /** The Lifetime sale product id while a sale runs (debug: the fake one), else null. */
    private fun lifetimeSaleId(): String? =
        if (debug != null) DEBUG_SALE_ID.takeIf { activeSale() != null } else appConfig.config.value.saleIdOf(storeKind, ConfigPlan.Lifetime, clock())

    /** Cross-app spec P2: the discount row's subtitle: the tier's config label with its percents, else the plain Lifetime subtitle. */
    private fun discountLine(discount: Discount?): String =
        configLabel(tier = crossApp.tier.value, percent = discount?.percent, ownerPercent = ownerDiscountPercent()) ?: Strings.Pro.PLAN_LIFETIME_SUB

    /** Cross-app spec P2: the config's `label` of [tier] with its placeholders filled; null when unset or a placeholder has no value. */
    private fun configLabel(tier: CrossAppTier, percent: Int?, ownerPercent: Int?): String? {
        val offer = when (tier) {
            CrossAppTier.Installed -> crossAppConfig()?.installed
            CrossAppTier.Lifetime -> crossAppConfig()?.lifetime
            CrossAppTier.None -> null
        }
        var text = offer?.label?.takeIf { it.isNotBlank() } ?: return null
        listOf("{percent}" to percent, "{ownerPercent}" to ownerPercent).forEach { (key, value) ->
            if (key in text) text = text.replace(key, value?.toString() ?: return null)
        }
        return text
    }

    private fun crossAppConfig(): CrossAppConfig? = (if (debug != null) AppConfig.bundled() else appConfig.config.value).purchase.crossApp

    /** Cross-app spec P2: how much the Lifetime tier's discount product saves against the full Lifetime; null when a price is missing. */
    private fun ownerDiscountPercent(): Int? {
        val ids = if (debug != null) AppConfig.bundled() else appConfig.config.value
        return discountOf(id = ids.crossAppIdOf(storeKind, CrossAppTier.Lifetime), fullId = ownId(ConfigPlan.Lifetime), prices = prices())?.percent
    }

    /** AC28: the sale row's subtitle: the config `label` if set, else "Pay once; 30% off for a few days" (without a discount: "on sale"). */
    private fun saleLine(sale: SaleConfig, discount: Discount?): String =
        sale.label?.takeIf { it.isNotBlank() }
            ?: discount?.let { Strings.Pro.saleRowSub(it.percent) }
            ?: Strings.Pro.SALE_ROW_SUB_PLAIN

    /**
     * Cross-app spec P6, P9: the discount box under the Lifetime row (on the switch paywall under its one row). Hidden until the first tier
     * read, without a priced discount product, with tier None unless `promoteInstall` is on, and outside the plans view.
     */
    private fun discountBox(plan: ConfigPlan): DiscountBoxState? {
        if (internal.view != View.Plans || !crossApp.read.value) return null
        val tier = crossApp.tier.value
        val config = if (debug != null) AppConfig.bundled() else appConfig.config.value
        val offers = config.purchase.crossApp ?: return null
        if (tier == CrossAppTier.None && debug?.promoteInstall != true && !offers.promotesInstall(storeKind)) return null
        val prices = prices()
        val full = ownId(ConfigPlan.Lifetime)
        fun offer(t: CrossAppTier): BoxOffer? {
            val id = config.crossAppIdOf(storeKind, t) ?: return null
            return discountOf(id = id, fullId = full, prices = prices)?.let { BoxOffer(productId = id, percent = it.percent) }
        }
        val soldId = storeId(plan)
        val pct = discountOf(id = soldId, fullId = full, prices = prices)?.percent ?: 0
        val pick = lifetimePick()
        val sold = when {
            plan == ConfigPlan.LifetimeUpgrade -> BoxSold(BoxSold.Kind.Upgrade, pct, soldId)
            pick?.kind == LifetimeChoice.Kind.Discount -> BoxSold(BoxSold.Kind.Discount, pct, soldId)
            pick?.kind == LifetimeChoice.Kind.Sale -> BoxSold(BoxSold.Kind.Sale, pct, soldId)
            else -> BoxSold(BoxSold.Kind.Own, 0, soldId)
        }
        var rival: BoxRival? = null
        if (sold.kind == BoxSold.Kind.Discount) {
            val upgradeId = storeId(ConfigPlan.LifetimeUpgrade)
            val upgradeSold = internal.switchToLifetime && (debug != null || proState().plan == ProPlan.Yearly) && upgradeId != null && prices.prices[upgradeId] != null
            val rivalId = if (upgradeSold) upgradeId else lifetimeSaleId()
            val rivalPct = discountOf(id = rivalId, fullId = full, prices = prices)?.percent
            if (rivalPct != null) rival = BoxRival(title = if (upgradeSold) Strings.Pro.TAG_SUBSCRIBER else Strings.Pro.DISCOUNT_COMPETITOR_SALE, percent = rivalPct)
        }
        return DiscountBoxes.build(tier = tier, installed = offer(CrossAppTier.Installed), lifetime = offer(CrossAppTier.Lifetime), sold = sold, rival = rival)
    }

    /** AC28: the card, while the paywall shows plans and one of them sells the sale product (on the switch paywall only then). */
    private fun saleBanner(): SaleBannerState? {
        if (internal.view != View.Plans && internal.view != View.Purchasing) return null
        val sale = activeSale() ?: return null
        if (visiblePlans().none { saleOn(it) != null }) return null
        return SaleBanners.stateOf(sale = sale, now = clock())
    }

    private fun proState(): ProState = entitlements.state.value

    private fun prices(): PriceState =
        if (debug != null) {
            PriceState(loaded = true, failed = false, prices = DEBUG_PRICES)
        } else {
            entitlements.prices.value
        }

    private fun trialAvailable(): Boolean = debug?.let { !it.trialUsed } ?: proState().trialAvailable

    private fun visiblePlans(): List<ConfigPlan> =
        if (internal.switchToLifetime) {
            listOf(switchPlan())
        } else {
            appConfig.config.value.planOrder().filter { it != ConfigPlan.Trial || trialAvailable() }
        }

    /**
     * AC26: what a subscriber switches to. Yearly subscribers get the subscriber-price product while the config names it and the store sells it
     * (unknown while prices load); everyone else, or when the store doesn't have it, the normal Lifetime row. During a Lifetime sale (AC27)
     * that row sells the sale product, and a yearly subscriber gets it instead of the subscriber product when it is cheaper by micros
     * (tie or an unknown amount = the subscriber product); the cross-app discount product (P4) competes the same way.
     */
    private fun switchPlan(): ConfigPlan {
        val yearly = debug != null || proState().plan == ProPlan.Yearly
        if (!yearly) return ConfigPlan.Lifetime
        val prices = prices()
        val id = storeId(ConfigPlan.LifetimeUpgrade)
        val sold = id != null && (!prices.loaded || prices.prices[id] != null)
        if (!sold) return ConfigPlan.Lifetime
        // Cross-app spec P4: the cheapest of sale / discount (X4's order) replaces the subscriber product only when strictly cheaper.
        val pick = lifetimePick()
        if (pick != null && pick.kind != LifetimeChoice.Kind.Own && prices.prices[pick.id] != null) {
            val other = micros(pick.id, prices)
            val upgrade = micros(id, prices)
            if (other != null && upgrade != null && other in 1 until upgrade) return ConfigPlan.Lifetime
        }
        return ConfigPlan.LifetimeUpgrade
    }

    private fun selectedPlan(): ConfigPlan {
        val plans = visiblePlans()
        // AC28: while a Lifetime sale runs the normal paywall opens on it, unless the user already picked a plan.
        val onSale = plans.firstOrNull { it == ConfigPlan.Lifetime && (saleOn(it) != null || discountOn(it) != null) }
        return internal.selected?.takeIf { it in plans } ?: onSale ?: ConfigPlan.Yearly.takeIf { it in plans } ?: plans.firstOrNull() ?: ConfigPlan.Yearly
    }

    /** The price of [plan] as the store reports it; null = unknown. */
    private fun storePrice(plan: ConfigPlan, prices: PriceState): String? {
        val productId = storeId(plan) ?: return null
        return prices.prices[productId]
    }

    private fun planAvailable(plan: ConfigPlan, prices: PriceState): Boolean = when {
        plan == ConfigPlan.Trial && !trialFromStore -> true
        else -> prices.loaded && storePrice(plan, prices) != null
    }

    private class Discount(val percent: Int, val fullPrice: String)

    /**
     * How much cheaper [id] is than [fullId], from the store's prices in micros (same storefront, same currency); [fullId] is the plan's own
     * product, never a sale product (AC26, AC27). Null when a price or its amount is missing, or [id] isn't cheaper by at least 1%.
     */
    private fun discountOf(id: String?, fullId: String?, prices: PriceState): Discount? {
        if (id == null || fullId == null || id == fullId) return null
        val full = micros(fullId, prices)?.takeIf { it > 0 } ?: return null
        val now = micros(id, prices) ?: return null
        val percent = ((full - now) * 100.0 / full).roundToInt()
        if (now <= 0 || percent < 1) return null
        return Discount(percent = percent, fullPrice = prices.prices[fullId] ?: return null)
    }

    private fun micros(id: String, prices: PriceState): Long? = debug?.let { DEBUG_MICROS[id] } ?: prices.micros[id]

    /** The product [plan] buys now: the sale product while its sale runs, else the plan's own one. */
    private fun storeId(plan: ConfigPlan): String? {
        if (plan == ConfigPlan.Lifetime) lifetimePick()?.let { return it.id }
        if (debug != null) return DEBUG_IDS[plan]
        return appConfig.config.value.productIdOf(storeKind, plan, clock())
    }

    /** The plan's own product, ignoring sales (what AC26 / AC27 discounts compare against). */
    private fun ownId(plan: ConfigPlan): String? = debug?.let { DEBUG_IDS[plan] } ?: appConfig.config.value.ownIdOf(storeKind, plan)

    private fun priceText(plan: ConfigPlan, prices: PriceState): String {
        if (plan == ConfigPlan.Trial && !trialFromStore) return Strings.Pro.PLAN_TRIAL_PRICE
        val price = storePrice(plan, prices)
        return when {
            price != null -> when (plan) {
                ConfigPlan.Trial -> Strings.Pro.PLAN_TRIAL_PRICE
                ConfigPlan.Monthly -> Strings.Pro.priceMonthly(price)
                ConfigPlan.Yearly -> Strings.Pro.priceYearly(price)
                ConfigPlan.Lifetime, ConfigPlan.LifetimeUpgrade -> Strings.Pro.priceLifetime(price)
            }
            prices.failed || prices.loaded -> Strings.Pro.PRICE_UNAVAILABLE
            else -> ""
        }
    }

    private fun render(): PaywallState {
        val prices = prices()
        val config = appConfig.config.value
        val now = clock()
        val store = storeKind.displayName
        val selected = selectedPlan()
        val view = internal.view
        val purchasing = view == View.Purchasing
        val request = internal.request
        val featureId = when (request?.feature) {
            ProFeature.AdvancedPrintSettings -> "advanced"
            ProFeature.Duplicate -> "duplicate"
            ProFeature.MultiplePrinters -> "printers"
            ProFeature.MultiColor -> "multicolor"
            null -> null
        }
        val plans = visiblePlans().map { plan ->
            // AC26: the subscriber product against the full Lifetime; AC27: any plan's sale product against the plan's own product.
            val discount = when (plan) {
                ConfigPlan.LifetimeUpgrade -> discountOf(id = storeId(plan), fullId = ownId(ConfigPlan.Lifetime), prices = prices)
                else -> discountOf(id = storeId(plan), fullId = ownId(plan), prices = prices)
            }
            val sale = saleOn(plan)
            val crossAppPick = discountOn(plan)
            PlanRow(
                id = plan.key,
                name = when (plan) {
                    ConfigPlan.Trial -> Strings.Pro.PLAN_TRIAL
                    ConfigPlan.Monthly -> Strings.Pro.PLAN_MONTHLY
                    ConfigPlan.Yearly -> Strings.Pro.PLAN_YEARLY
                    ConfigPlan.Lifetime, ConfigPlan.LifetimeUpgrade -> Strings.Pro.PLAN_LIFETIME
                },
                subtitle = sale?.let { saleLine(it, discount) } ?: crossAppPick?.let { discountLine(discount) } ?: when (plan) {
                    ConfigPlan.Trial -> Strings.Pro.PLAN_TRIAL_SUB
                    ConfigPlan.Lifetime -> Strings.Pro.PLAN_LIFETIME_SUB
                    ConfigPlan.LifetimeUpgrade -> Strings.Pro.PLAN_LIFETIME_UPGRADE_SUB
                    else -> Strings.Pro.PLAN_SUB_CANCEL
                },
                price = priceText(plan, prices),
                tag = if (plan == ConfigPlan.LifetimeUpgrade) {
                    discount?.let { Strings.Pro.tagDiscount(it.percent) } ?: Strings.Pro.TAG_SUBSCRIBER
                } else {
                    // P2: a discount product keeps the plan's own tag; only a sale shows "N% off".
                    discount?.takeIf { sale != null }?.let { Strings.Pro.tagSaleOff(it.percent) }
                        ?: Strings.Pro.tag(config.tagOf(plan, now))
                },
                highlight = sale != null || crossAppPick != null,
                selected = plan == selected,
                originalPrice = discount?.fullPrice,
                originalPriceA11y = discount?.fullPrice?.let { Strings.Pro.originalPriceA11y(it) },
                discountBox = if (plan == ConfigPlan.Lifetime || plan == ConfigPlan.LifetimeUpgrade) discountBox(plan) else null,
            )
        }
        val subscription = selected == ConfigPlan.Monthly || selected == ConfigPlan.Yearly
        val result = result(view = view, store = store, now = now)
        val keep = view == View.Keep
        val keepRows = if (keep) {
            entitlements.printerModels().map { model ->
                KeepRow(
                    id = model.key,
                    name = model.name,
                    subtitle = Strings.Pro.usedAgo(model.lastUsedAt?.let { ((now - it) / Entitlements.DAY_MS).toInt() }),
                    selected = model.key == internal.keepSelected,
                )
            }
        } else {
            emptyList()
        }
        val switch = internal.switchToLifetime
        val keepInstead = request?.printerId != null && view == View.Plans &&
            (debug != null || (proState().canSwitchKeptPrinter && entitlements.modelOf(request.printerId) != null))
        return PaywallState(
            visible = internal.visible,
            phase = phaseOf(view),
            title = if (keep) Strings.Pro.KEEP_TITLE else Strings.Pro.PAYWALL_TITLE,
            intro = when {
                keep -> Strings.Pro.KEEP_INTRO
                switch -> Strings.Pro.SWITCH_INTRO
                else -> Strings.Pro.PAYWALL_INTRO
            },
            note = Strings.Pro.PAYWALL_NOTE,
            kicker = if (switch) Strings.Pro.KICKER_SWITCH else when (request?.feature) {
                ProFeature.AdvancedPrintSettings -> Strings.Pro.KICKER_ADVANCED
                ProFeature.Duplicate -> Strings.Pro.KICKER_DUPLICATE
                ProFeature.MultiplePrinters -> Strings.Pro.KICKER_PRINTERS
                ProFeature.MultiColor -> Strings.Pro.KICKER_MULTICOLOR
                null -> null
            },
            plans = plans,
            features = FEATURES.map { f ->
                FeatureRow(id = f.id, title = f.title, subtitle = f.subtitle, iconPath = f.icon, highlighted = f.id == featureId)
            },
            pricesUnavailable = Strings.Pro.pricesUnavailableLine(store).takeIf { prices.failed && debug == null },
            primaryLabel = when {
                keep -> Strings.Pro.KEEP_CONFIRM
                selected == ConfigPlan.Trial -> Strings.Pro.PRIMARY_TRIAL
                subscription -> Strings.Pro.PRIMARY_SUBSCRIBE
                else -> Strings.Pro.PRIMARY_BUY
            },
            primaryEnabled = keep || (view == View.Plans && planAvailable(selected, prices)),
            busy = purchasing,
            closeEnabled = !purchasing && view != View.CancelSubscription,
            closeLabel = Strings.Pro.CLOSE_A11Y,
            plansLabel = Strings.Pro.PLANS_A11Y,
            showRestore = restoreOnPaywall && !switch,
            restoreLabel = Strings.Pro.RESTORE,
            testStoreNote = Strings.Pro.TEST_STORE_NOTE.takeIf { testStore && !keep },
            saleBanner = saleBanner(),
            footnote = Strings.Pro.DISCOUNT_INCLUDED.takeIf { view == View.Plans && selected == ConfigPlan.Lifetime && discountOn(ConfigPlan.Lifetime) != null },
            octoAppLaunch = internal.octoAppLaunch,
            resultKind = result?.kind,
            resultTitle = result?.title,
            resultText = result?.text,
            resultActions = result?.actions.orEmpty(),
            keepRows = keepRows,
            keepUnlockLabel = Strings.Pro.KEEP_UNLOCK.takeIf { keep },
            keepListLabel = Strings.Pro.KEEP_LIST_A11Y,
            showKeepInstead = Strings.Pro.KEEP_INSTEAD.takeIf { keepInstead },
            toast = internal.toast,
            openUrl = internal.openUrl,
        )
    }

    private class Result(val kind: ResultKind, val title: String, val text: String?, val actions: List<ResultAction>)

    private fun phaseOf(view: View): PaywallPhase = when (view) {
        View.Plans -> PaywallPhase.Plans
        View.Purchasing, View.Restoring -> PaywallPhase.Busy
        View.PurchaseSuccess, View.RestoreFound -> if (successIsTrial()) PaywallPhase.SuccessTrial else PaywallPhase.SuccessPro
        View.PurchaseFailed, View.RestoreFailed -> PaywallPhase.Failed
        View.Pending -> PaywallPhase.Pending
        View.NothingFound -> PaywallPhase.NothingFound
        View.Keep -> PaywallPhase.KeepPrinter
        View.CancelSubscription -> PaywallPhase.CancelSubscription
    }

    /** A bought trial, or a restore that found only the trial item. */
    private fun successIsTrial(): Boolean = when (internal.view) {
        View.PurchaseSuccess -> internal.bought == ConfigPlan.Trial
        View.RestoreFound -> proState().tier == ProTier.Trial
        else -> false
    }

    private fun result(view: View, store: String, now: Long): Result? {
        val done = listOf(ResultAction(id = ACTION_DONE, label = Strings.Pro.ACTION_DONE, style = ResultActionStyle.Primary))
        return when (view) {
            View.Plans, View.Purchasing, View.Keep -> null
            View.CancelSubscription -> Result(
                kind = ResultKind.Warning,
                title = Strings.Pro.RESULT_CANCEL_TITLE,
                text = Strings.Pro.resultCancelText(store),
                actions = listOf(
                    ResultAction(
                        id = ACTION_CANCEL_SUBSCRIPTION,
                        label = Strings.Pro.actionCancelSubscription(internal.countdown),
                        style = ResultActionStyle.Primary,
                        enabled = internal.countdown == 0,
                    ),
                ),
            )
            View.Restoring -> Result(kind = ResultKind.Busy, title = Strings.Pro.BUSY_RESTORE, text = null, actions = emptyList())
            View.PurchaseSuccess, View.RestoreFound -> if (successIsTrial()) {
                val end = proState().trialEndsAt ?: (now + Entitlements.TRIAL_MS)
                Result(kind = ResultKind.Ok, title = Strings.Pro.RESULT_TRIAL_TITLE, text = Strings.Pro.resultTrialText(endsAt = formatEnd(end, now)), actions = done)
            } else {
                val plan = if (view == View.PurchaseSuccess) internal.bought?.proPlan else proState().plan
                val subscription = plan == ProPlan.Monthly || plan == ProPlan.Yearly
                Result(
                    kind = ResultKind.Ok,
                    title = if (subscription) Strings.Pro.RESULT_PRO_ACTIVE_TITLE else Strings.Pro.RESULT_PRO_TITLE,
                    text = Strings.Pro.RESULT_PRO_TEXT + if (subscription) Strings.Pro.resultProManage(store) else "",
                    actions = done,
                )
            }
            View.PurchaseFailed -> Result(
                kind = ResultKind.Error,
                title = Strings.Pro.RESULT_FAILED_TITLE,
                text = Strings.Pro.resultFailedText(store),
                actions = listOf(
                    ResultAction(id = ACTION_TRY_AGAIN, label = Strings.Pro.ACTION_TRY_AGAIN, style = ResultActionStyle.Primary),
                    ResultAction(id = ACTION_CLOSE, label = Strings.Pro.ACTION_CLOSE, style = ResultActionStyle.Quiet),
                ),
            )
            View.RestoreFailed -> Result(
                kind = ResultKind.Error,
                title = Strings.Pro.RESULT_RESTORE_FAILED_TITLE,
                text = Strings.Pro.resultRestoreFailedText(store),
                actions = listOf(
                    ResultAction(id = ACTION_TRY_AGAIN, label = Strings.Pro.ACTION_TRY_AGAIN, style = ResultActionStyle.Primary),
                    ResultAction(id = ACTION_CLOSE, label = Strings.Pro.ACTION_CLOSE, style = ResultActionStyle.Quiet),
                ),
            )
            View.Pending -> Result(
                kind = ResultKind.Info,
                title = Strings.Pro.RESULT_PENDING_TITLE,
                text = Strings.Pro.resultPendingText(store),
                actions = listOf(ResultAction(id = ACTION_OK, label = Strings.Pro.ACTION_OK, style = ResultActionStyle.Primary)),
            )
            View.NothingFound -> Result(
                kind = ResultKind.Info,
                title = Strings.Pro.RESULT_NOTHING_TITLE,
                text = Strings.Pro.resultNothingText(if (storeKind == StoreKind.AppStore) Strings.Pro.ACCOUNT_APPLE else Strings.Pro.ACCOUNT_GOOGLE),
                actions = listOf(
                    ResultAction(id = ACTION_OK, label = Strings.Pro.ACTION_OK, style = ResultActionStyle.Primary),
                    ResultAction(id = ACTION_SEE_PRO, label = Strings.Pro.ACTION_SEE_PRO, style = ResultActionStyle.Quiet),
                ),
            )
        }
    }

    /** "27 Nov, 09:14" in the device's locale and 12 / 24 h setting. */
    private fun formatEnd(end: Long, now: Long): String {
        val date = dateFormatter.formatDate(end, withYear = dateFormatter.localYear(end) != dateFormatter.localYear(now))
        return "$date, ${dateFormatter.formatTime(end)}"
    }

    private class Feature(val id: String, val title: String, val subtitle: String, val icon: String)

    private companion object {
        const val TAG = "PaywallViewModel"
        const val OCTOAPP_PURCHASE_URL = "https://app.octoapp.eu/become-supporter"
        const val ACTION_DONE = "done"
        const val ACTION_TRY_AGAIN = "tryAgain"
        const val ACTION_CLOSE = "close"
        const val ACTION_OK = "ok"
        const val ACTION_SEE_PRO = "seePro"
        const val ACTION_CANCEL_SUBSCRIPTION = "cancelSubscription"

        /** AC26: how long the cancel-your-subscription button stays locked. */
        const val CANCEL_COUNTDOWN_S = 5

        /** How long the system purchase flow may stay silent before the paywall gives up and shows "didn't go through" (the store never answered). */
        const val STORE_TIMEOUT_MS = 120_000L

        /** How long the paywall waits for the tier after the store reported success, then it shows "pending" (the tier may still arrive and turns it into success). */
        const val TIER_TIMEOUT_MS = 15_000L

        /** Result screens a late tier flip still turns into success. */
        val LATE_VIEWS = setOf(View.PurchaseFailed, View.Pending)

        /** The request the keep sheet's "Unlock Pro" makes itself (never equal to a gate's id). */
        const val LOCAL_REQUEST_ID = -2

        val FEATURES = listOf(
            Feature("advanced", Strings.Pro.FEATURE_ADVANCED, Strings.Pro.FEATURE_ADVANCED_SUB, "M4 6h9M17 6h3M15 4v4M4 12h3M11 12h9M9 10v4M4 18h11M19 18h1M17 16v4"),
            Feature("duplicate", Strings.Pro.FEATURE_DUPLICATE, Strings.Pro.FEATURE_DUPLICATE_SUB, "M8 8h11v11H8zM5 16V5h11"),
            Feature("multicolor", Strings.Pro.FEATURE_MULTICOLOR, Strings.Pro.FEATURE_MULTICOLOR_SUB, "M12 3a9 9 0 1 0 0 18c1.1 0 1.6-.8 1.6-1.6 0-.9-.6-1.3-.6-2.1 0-.9.7-1.5 1.6-1.5H17a4 4 0 0 0 4-4C21 6.9 17 3 12 3ZM7.5 12h.01M9.5 7.5h.01M14.5 7.5h.01"),
            Feature("printers", Strings.Pro.FEATURE_PRINTERS, Strings.Pro.FEATURE_PRINTERS_SUB, "M4 3h16v18H4zM4 7h16M10 7h4v3l-2 2-2-2zM7.5 17h9"),
            Feature("calibration", Strings.Pro.FEATURE_CALIBRATION, Strings.Pro.FEATURE_CALIBRATION_SUB, "M12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10Z"),
        )

        val DEBUG_IDS = mapOf(
            ConfigPlan.Trial to "debug_trial",
            ConfigPlan.Monthly to "debug_monthly",
            ConfigPlan.Yearly to "debug_yearly",
            ConfigPlan.Lifetime to "debug_lifetime",
            ConfigPlan.LifetimeUpgrade to "debug_lifetime_upgrade",
        )
        /** Debug token `paywallSale`: the Lifetime row sells this product (AC27). */
        const val DEBUG_SALE_ID = DebugSale.PRODUCT_ID
        val DEBUG_PRICES = mapOf(
            DEBUG_SALE_ID to "€34.99",
            "debug_trial" to "0",
            "debug_monthly" to "€2.99",
            "debug_yearly" to "€19.99",
            "debug_lifetime" to "€49.99",
            "debug_lifetime_upgrade" to "€34.99",
            "pro_lifetime_octoapp_10" to "€44.99",
            "pro_lifetime_octoapp_30" to "€34.99",
        )
        val DEBUG_MICROS = mapOf(
            "pro_lifetime_octoapp_10" to 44_990_000L,
            "pro_lifetime_octoapp_30" to 34_990_000L,
            DEBUG_SALE_ID to 34_990_000L,
            "debug_lifetime" to 49_990_000L,
            "debug_lifetime_upgrade" to 34_990_000L,
        )
    }
}
