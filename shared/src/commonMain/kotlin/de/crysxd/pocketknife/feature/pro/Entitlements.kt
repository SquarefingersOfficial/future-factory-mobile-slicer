package de.crysxd.pocketknife.feature.pro

import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Prices the store reported (AC12: not loaded = "Price unavailable"). Keys are product ids. */
data class PriceState(
    val loaded: Boolean,
    val failed: Boolean,
    val prices: Map<String, String>,
    /** Product id -> price in micros, only where the store said (AC26 discount). */
    val micros: Map<String, Long> = emptyMap(),
)

/** Result of the last [Entitlements.purchase]; [seq] changes on every result so equal results still re-emit. [plan] null = unknown product. */
data class PurchaseOutcome(val seq: Int, val plan: ConfigPlan?, val result: PurchaseResult)

/** Result of the last [Entitlements.restore]. */
data class RestoreOutcome(val seq: Int, val result: RestoreResult)

/**
 * Owns the app-wide [ProState] (pro spec AC1 to AC4, AC10a, AC17, AC18, AC21).
 *
 * Threading: every change runs on [scope], which must be serial (production: `Dispatchers.Default.limitedParallelism(1)`; tests: Unconfined).
 * [state] can be read from anywhere. The store, the printer list and the config are inputs; the clock is injected.
 *
 * Nothing here is called by the app yet; [onAppStarted] / [onAppForegrounded] are the hooks the app host calls.
 */
class Entitlements(
    private val store: PurchaseStore,
    private val appConfig: AppConfigRepository,
    private val prefs: ProPrefs,
    private val trial: TrialSource,
    private val printers: PrinterSource,
    private val clock: () -> Long,
    private val scope: CoroutineScope,
    private val storeKind: StoreKind = platformStoreKind(),
    private val unlocked: Boolean = BuildFlags.proUnlocked && platformAllowsBetaUnlock(),
    private val bundled: AppConfig = AppConfig.bundled(),
) {
    private var storeSnapshot: List<StoreEntitlement>? = null

    /** When the store sent [storeSnapshot] (epoch ms). */
    private var storeSnapshotAt = 0L
    private var debug: DebugTier? = null
    private var trialJob: Job? = null
    private var outcomeSeq = 0
    private var lastTier: ProTier? = null

    /** Until when a lapse found by [refresh] counts as "at the next app foreground" (AC17); see [keepPromptDue]. */
    private var keepArmedUntil = 0L

    private val mutableState = MutableStateFlow(compute(resolve()))
    val state: StateFlow<ProState> = mutableState

    private val mutableKeepDue = MutableStateFlow(false)

    /**
     * AC17: the keep sheet is due. Turns true when the keep choice is open ([ProState.needsKeepChoice]) and the app was just started or came back
     * to the foreground ([onAppStarted] / [onAppForegrounded], a short window for the store's answer); false again once the choice is made.
     * A lapse that happens while the app is in use waits for the next foreground.
     */
    val keepPromptDue: StateFlow<Boolean> = mutableKeepDue

    private val mutablePrices = MutableStateFlow(PriceState(loaded = false, failed = false, prices = emptyMap()))
    val prices: StateFlow<PriceState> = mutablePrices

    private val mutablePurchase = MutableStateFlow<PurchaseOutcome?>(null)
    val purchaseOutcome: StateFlow<PurchaseOutcome?> = mutablePurchase

    private val mutableRestore = MutableStateFlow<RestoreOutcome?>(null)
    val restoreOutcome: StateFlow<RestoreOutcome?> = mutableRestore

    init {
        Napier.i(tag = TAG, message = "beta unlock: ${if (unlocked) "on" else "off"} (compiled in: ${BuildFlags.proUnlocked})")
        lastTier = mutableState.value.tier
        store.setListener(StoreListener())
        scope.launch {
            printers.printers.collect { refresh() }
        }
        scope.launch {
            printers.activeId.collect { refresh() }
        }
        scope.launch {
            appConfig.config.collect { refresh() }
        }
        scheduleTrialEnd(mutableState.value)
    }

    /** The printer models, most recently used first (keep sheet rows, AC17). Empty while the printer list is unknown. */
    fun printerModels(): List<PrinterModel> = models() ?: emptyList()

    // region app hooks

    /** App start (AC3, AC24): re-checks the store, refreshes the config when stale and asks for prices. */
    fun onAppStarted() {
        Napier.i(tag = TAG, message = "onAppStarted")
        scope.launch {
            armKeepPrompt()
            refresh()
            store.refreshEntitlements()
            appConfig.refreshIfStale()
            loadProducts()
        }
    }

    /** App back in the foreground (AC3): the clock may have ended the trial, the store may know more. */
    fun onAppForegrounded() {
        Napier.i(tag = TAG, message = "onAppForegrounded")
        scope.launch {
            armKeepPrompt()
            refresh()
            store.refreshEntitlements()
        }
    }

    private fun armKeepPrompt() {
        keepArmedUntil = clock() + KEEP_PROMPT_WINDOW_MS
    }

    // endregion

    // region purchases (used by the paywall)

    /** Asks the store for prices of every product of the config; the answer lands in [prices]. */
    fun loadProducts() {
        store.loadProducts(appConfig.config.value.productIds(storeKind))
    }

    /**
     * Buys [plan] (AC13), selling [productId] when the paywall chose one (sale, discount; else the config's current product). The trial on a platform with a local trial (Android) starts at once; on iOS it is the zero-price store item.
     * The result lands in [purchaseOutcome]; a bought plan also shows up in [state] through the store's entitlement update.
     */
    fun purchase(plan: ConfigPlan, productId: String? = null) {
        Napier.i(tag = TAG, message = "purchase(plan=${plan.key})")
        scope.launch {
            if (plan == ConfigPlan.Trial && trial.startsLocally) {
                val started = startLocalTrialNow()
                publishPurchase(plan, if (started) PurchaseResult.Success else PurchaseResult.Failed)
                return@launch
            }
            // [productId]: the product the paywall showed (cross-app spec X4 may pick a discount product); it must belong to the plan.
            val id = productId?.takeIf { planOf(it) == plan } ?: appConfig.config.value.productIdOf(storeKind, plan, clock())
            if (id == null) {
                Napier.w(tag = TAG, message = "no product id for plan ${plan.key}")
                publishPurchase(plan, PurchaseResult.Failed)
                return@launch
            }
            store.purchase(id)
        }
    }

    /** Asks the store to re-sync (AC14); the result lands in [restoreOutcome]. */
    fun restore() {
        Napier.i(tag = TAG, message = "restore")
        store.restore()
    }

    /** AC2 Android: starts the local trial. False when the trial was used before, the platform uses the store item, or Pro is active. */
    private fun startLocalTrialNow(): Boolean {
        if (!trial.startsLocally || prefs.trialStartedAt != null || state.value.tier == ProTier.Pro) return false
        prefs.trialStartedAt = clock()
        Napier.i(tag = TAG, message = "trial started")
        refresh()
        return true
    }

    // endregion

    // region printer limit (AC10a, AC17, AC18)

    /** Records that printer profile [id] was just used (selected, opened in a project). Feeds "most recently used" (AC17). */
    fun recordPrinterUsed(id: String) {
        Napier.d(tag = TAG, message = "recordPrinterUsed")
        scope.launch {
            prefs.printerUsedAt = prefs.printerUsedAt + (id to clock())
            refresh()
        }
    }

    /** AC17: "Keep this printer". */
    fun onKeepConfirmed(modelKey: String) {
        Napier.i(tag = TAG, message = "onKeepConfirmed")
        scope.launch {
            if (models()?.any { it.key == modelKey } != true) return@launch
            Napier.i(tag = TAG, message = "keep choice made")
            prefs.keptModel = modelKey
            prefs.keepHandled = true
            refresh()
        }
    }

    /** AC17: the keep sheet closed without a choice, the most recently used model stays. */
    fun onKeepDismissed() {
        Napier.i(tag = TAG, message = "onKeepDismissed")
        scope.launch {
            val recent = models()?.firstOrNull() ?: return@launch
            prefs.keptModel = prefs.keptModel?.takeIf { key -> models()?.any { it.key == key } == true } ?: recent.key
            prefs.keepHandled = true
            refresh()
        }
    }

    /** AC18: "Keep this printer instead", once; ignored when no switch is possible (see [ProState.canSwitchKeptPrinter]). */
    fun onKeptPrinterSwitched(modelKey: String) {
        Napier.i(tag = TAG, message = "onKeptPrinterSwitched")
        scope.launch {
            val s = mutableState.value
            if (!s.canSwitchKeptPrinter || modelKey == s.keptPrinterModel || models()?.any { it.key == modelKey } != true) return@launch
            prefs.keptModel = modelKey
            prefs.switchUsed = true
            Napier.i(tag = TAG, message = "kept printer switched, switch used")
            refresh()
        }
    }

    fun isPrinterLocked(profileId: String): Boolean = mutableState.value.isPrinterLocked(profileId)

    /** The model [profileId] belongs to (AC18: the locked row that was tapped), null = unknown printer. */
    fun modelOf(profileId: String): PrinterModel? = models()?.firstOrNull { profileId in it.printerIds }

    // endregion

    // region debug

    /**
     * Debug builds: `pro`, `prosub` (yearly subscription), `trial`, `triallast` (last 24 h), `free`, `lapsed` (keep sheet due) or `ended` (lapsed, keep choice made) among the comma separated PK_DEBUG tokens forces that tier (screenshots).
     * Nothing is persisted for the forced tier. No such token = no change.
     */
    fun applyDebugTokens(commands: String?) {
        val token = debugTierOf(commands) ?: return
        Napier.i(tag = TAG, message = "debug tier ${token.name.lowercase()}")
        scope.launch {
            debug = token
            // A forced lapse shows the keep sheet right away (screenshots; the app's foreground hook is not called for forced tiers).
            if (token == DebugTier.Lapsed) keepArmedUntil = Long.MAX_VALUE
            refresh()
        }
    }

    /**
     * Debug builds (`seedPrinters`): sets "last used" of printers [ids] to [daysAgo] days back, so the keep sheet shows "Used 3 days ago" etc.
     * Also clears the keep choice so `lapsed` shows the sheet and `ended` the locked list.
     */
    fun debugSeedUsage(ids: List<String>, daysAgo: List<Int>) {
        scope.launch {
            val now = clock()
            prefs.printerUsedAt = ids.zip(daysAgo).associate { (id, days) -> id to now - days * DAY_MS - HOUR_MS }
            prefs.keptModel = null
            prefs.keepHandled = false
            prefs.switchUsed = false
            refresh()
        }
    }

    // endregion

    private fun debugTierOf(commands: String?): DebugTier? = commands?.split(',')?.map { it.trim() }?.firstNotNullOfOrNull { DebugTier.of(it) }

    private enum class DebugTier {
        Pro,
        ProSub,

        /** Lifetime while the old subscription still renews (AC26: App settings asks to cancel it). */
        ProSwitched,
        Trial,
        TrialLast,
        Free,
        Lapsed,

        /** Lapsed with the keep choice already made (the locked list, no sheet). */
        Ended,
        ;

        companion object {
            fun of(token: String): DebugTier? = entries.firstOrNull { it.name.equals(token, ignoreCase = true) }
        }
    }

    /** What the tier computation decided; [persist] false for forced tiers and unlocked builds. */
    private class Resolved(
        val tier: ProTier,
        val plan: ProPlan?,
        val trialEndsAt: Long?,
        val trialAvailable: Boolean,
        val everEntitled: Boolean,
        val persist: Boolean,
        val subscriptionRenews: Boolean = false,
    )

    private fun models(): List<PrinterModel>? {
        val list = printers.printers.value ?: return null
        return PrinterModels.group(printers = list, usedAt = prefs.printerUsedAt, activeId = printers.activeId.value)
    }

    private fun config(): AppConfig = appConfig.config.value

    /**
     * AC24: the plan a store product unlocks. The bundled ids are authoritative (a downloaded file can not remap them, so it can not turn the
     * iOS trial item or a cheap product into Lifetime); then what an earlier entitlement taught the app ([ProPrefs.productPlans], a sale product
     * keeps unlocking after the config dropped it); then the downloaded file, which may only add ids. Remaining risk: a tampered file can
     * name an unknown id the account really owns; the app has no other product to be fooled with.
     */
    private fun planOf(productId: String): ConfigPlan? =
        bundled.planOf(storeKind, productId)
            ?: prefs.productPlans[productId]?.let { ConfigPlan.of(it) }
            ?: config().planOf(storeKind, productId)

    /** The trial item (iOS) comes from the bundled config; a downloaded file only fills in when the bundled one has none. */
    private fun trialProductId(): String? = bundled.purchase.idsOf(storeKind)["trial"] ?: config().purchase.idsOf(storeKind)["trial"]

    /** The best Pro plan the store lists (the store lists only valid entitlements, billing grace included) and its period end. */
    private fun bestPlan(snapshot: List<StoreEntitlement>): Pair<ProPlan, Long?>? =
        snapshot.mapNotNull { e -> planOf(e.productId)?.proPlan?.let { it to e.expiresAt } }.maxByOrNull { it.first.ordinal }

    /** AC26: a monthly / yearly subscription on the account will charge again. */
    private fun subscriptionRenews(snapshot: List<StoreEntitlement>): Boolean = snapshot.any { e ->
        val plan = planOf(e.productId)?.proPlan
        e.renews && (plan == ProPlan.Monthly || plan == ProPlan.Yearly)
    }

    /** AC3: may the cached plan count while the store has not answered? Lifetime always; a subscription until its end plus grace, or 7 days after the store last listed it. */
    private fun cachedPlanTrusted(plan: ProPlan, now: Long): Boolean {
        if (plan == ProPlan.Lifetime) return true
        val end = prefs.cachedPlanExpiresAt
        if (end != null) return now < end + OFFLINE_GRACE_MS
        val confirmed = prefs.cachedPlanConfirmedAt ?: return false
        return now - confirmed < SUBSCRIPTION_OFFLINE_MAX_MS
    }

    /** Remembers which plan each owned product unlocks when only the config knows it (a sale product), see [planOf]. */
    private fun learnProductPlans(snapshot: List<StoreEntitlement>) {
        val known = prefs.productPlans
        val learned = snapshot.mapNotNull { e ->
            if (e.productId in known || bundled.planOf(storeKind, e.productId) != null) return@mapNotNull null
            config().planOf(storeKind, e.productId)?.takeIf { it.proPlan != null }?.let { e.productId to it.key }
        }
        if (learned.isNotEmpty()) prefs.productPlans = known + learned
    }

    private fun resolve(): Resolved {
        val now = clock()
        debug?.let { forced ->
            return when (forced) {
                DebugTier.Pro -> Resolved(ProTier.Pro, ProPlan.Lifetime, null, trialAvailable = false, everEntitled = true, persist = false)
                DebugTier.ProSub -> Resolved(ProTier.Pro, ProPlan.Yearly, null, trialAvailable = false, everEntitled = true, persist = false)
                DebugTier.ProSwitched ->
                    Resolved(ProTier.Pro, ProPlan.Lifetime, null, trialAvailable = false, everEntitled = true, persist = false, subscriptionRenews = true)
                DebugTier.TrialLast -> Resolved(ProTier.Trial, null, now + 5 * HOUR_MS, trialAvailable = false, everEntitled = true, persist = false)
                DebugTier.Trial -> Resolved(ProTier.Trial, null, now + 2 * DAY_MS + 5 * HOUR_MS, trialAvailable = false, everEntitled = true, persist = false)
                DebugTier.Free -> Resolved(ProTier.Free, null, null, trialAvailable = true, everEntitled = false, persist = false)
                DebugTier.Lapsed, DebugTier.Ended -> Resolved(ProTier.Free, null, null, trialAvailable = false, everEntitled = true, persist = false)
            }
        }
        if (unlocked) return Resolved(ProTier.Pro, null, null, trialAvailable = false, everEntitled = prefs.everEntitled, persist = false)

        val snapshot = storeSnapshot
        val plan: ProPlan? = if (snapshot != null) {
            // The store lists only what is valid now (refunds, ended subscriptions gone, billing grace still in): no expiry check of our own.
            bestPlan(snapshot)?.first
        } else {
            // AC3: before the store answers, the cached plan counts, within the limits of [cachedPlanTrusted].
            prefs.cachedPlan?.let { name -> ProPlan.entries.firstOrNull { it.name == name } }?.takeIf { cachedPlanTrusted(it, now) }
        }
        val trialStart = trial.startedAt(snapshot, trialProductId(), prefs.trialStartedAt)
        val trialEnd = trialStart?.plus(TRIAL_MS)
        val trialRunning = trialStart != null && now >= trialStart && now < trialEnd!!
        val renews = snapshot != null && subscriptionRenews(snapshot)
        return when {
            plan != null ->
                Resolved(ProTier.Pro, plan, null, trialAvailable = trialStart == null, everEntitled = true, persist = true, subscriptionRenews = renews)
            trialRunning -> Resolved(ProTier.Trial, null, trialEnd, trialAvailable = false, everEntitled = true, persist = true)
            else -> Resolved(ProTier.Free, null, null, trialAvailable = trialStart == null, everEntitled = prefs.everEntitled, persist = true)
        }
    }

    private fun compute(r: Resolved): ProState {
        val entitled = r.tier != ProTier.Free
        val limit = PrinterLimit.evaluate(
            entitled = entitled,
            everEntitled = r.everEntitled,
            models = models(),
            kept = prefs.keptModel,
            keepHandled = prefs.keepHandled || debug == DebugTier.Ended,
            switchUsed = prefs.switchUsed,
        )
        return ProState(
            tier = r.tier,
            plan = r.plan,
            trialEndsAt = r.trialEndsAt,
            showBadges = r.tier != ProTier.Pro,
            trialAvailable = r.trialAvailable,
            lapsed = !entitled && r.everEntitled,
            keptPrinterModel = limit.kept,
            canSwitchKeptPrinter = limit.canSwitch,
            needsKeepChoice = limit.needsKeepChoice,
            canAddPrinter = limit.canAdd,
            lockedPrinterIds = limit.lockedIds,
            subscriptionRenews = r.subscriptionRenews,
        )
    }

    private fun refresh() {
        reconcileKeptModel()
        val resolved = resolve()
        if (resolved.persist) persist(resolved)
        val next = compute(resolved)
        mutableState.value = next
        if (!next.needsKeepChoice) mutableKeepDue.value = false else if (clock() <= keepArmedUntil) mutableKeepDue.value = true
        val before = lastTier
        if (before != next.tier) {
            lastTier = next.tier
            Napier.i(tag = TAG, message = "tier ${before?.name} -> ${next.tier.name}${if (next.lapsed) " (lapsed)" else ""}")
        }
        scheduleTrialEnd(next)
    }

    private fun persist(r: Resolved) {
        val snapshot = storeSnapshot
        if (snapshot != null) {
            learnProductPlans(snapshot)
            val best = bestPlan(snapshot)
            val name = best?.first?.name
            if (prefs.cachedPlan != name) prefs.cachedPlan = name
            if (prefs.cachedPlanExpiresAt != best?.second) prefs.cachedPlanExpiresAt = best?.second
            // The store just listed this plan: the offline limit of a subscription counts from now (AC3).
            val confirmedAt = if (best != null) storeSnapshotAt else null
            if (prefs.cachedPlanConfirmedAt != confirmedAt) prefs.cachedPlanConfirmedAt = confirmedAt
            val start = trial.startedAt(snapshot, trialProductId(), prefs.trialStartedAt)
            if (!trial.startsLocally && prefs.trialStartedAt != start) prefs.trialStartedAt = start
        }
        if (r.tier != ProTier.Free && !prefs.everEntitled) prefs.everEntitled = true
    }

    /** The kept printer was deleted (or only one model is left): the most recently used remaining model is kept, the switch stays unused. */
    private fun reconcileKeptModel() {
        val kept = prefs.keptModel ?: return
        val models = models() ?: return
        if (models.any { it.key == kept }) return
        prefs.keptModel = models.firstOrNull()?.key
        Napier.i(tag = TAG, message = "kept printer model is gone; ${if (models.isEmpty()) "cleared" else "most recently used model kept"}")
    }

    private fun scheduleTrialEnd(s: ProState) {
        trialJob?.cancel()
        trialJob = null
        val end = s.trialEndsAt?.takeIf { s.tier == ProTier.Trial && debug == null } ?: return
        trialJob = scope.launch {
            delay((end - clock()).coerceAtLeast(0) + 1)
            refresh()
        }
    }

    private fun publishPurchase(plan: ConfigPlan?, result: PurchaseResult) {
        Napier.i(tag = TAG, message = "purchase result plan=${plan?.key} result=${result.name}")
        mutablePurchase.value = PurchaseOutcome(seq = ++outcomeSeq, plan = plan, result = result)
    }

    private inner class StoreListener : PurchaseStoreListener {
        override fun onProducts(products: List<StoreProduct>) {
            Napier.d(tag = TAG, message = "onProducts(${products.size})")
            scope.launch {
                mutablePrices.value = PriceState(
                    loaded = true,
                    failed = false,
                    prices = products.associate { it.productId to it.price },
                    micros = products.filter { it.priceMicros > 0 }.associate { it.productId to it.priceMicros },
                )
            }
        }

        override fun onProductsFailed() {
            scope.launch {
                Napier.w(tag = TAG, message = "store could not load products")
                mutablePrices.value = PriceState(loaded = false, failed = true, prices = emptyMap())
            }
        }

        override fun onEntitlements(entitlements: List<StoreEntitlement>) {
            Napier.d(tag = TAG, message = "onEntitlements(${entitlements.size})")
            scope.launch {
                storeSnapshot = entitlements
                storeSnapshotAt = clock()
                refresh()
            }
        }

        override fun onPurchaseResult(productId: String, result: PurchaseResult) {
            Napier.d(tag = TAG, message = "onPurchaseResult(${result.name})")
            scope.launch { publishPurchase(planOf(productId), result) }
        }

        override fun onRestoreResult(result: RestoreResult) {
            scope.launch {
                // The adapters send the entitlements first (see [PurchaseStoreListener.onRestoreResult]): Found only counts when that gave Pro or a
                // running trial (an expired iOS trial item, a product the app does not know or a pending purchase is "nothing found").
                val effective = if (result == RestoreResult.Found && !mutableState.value.entitled) RestoreResult.NothingFound else result
                Napier.i(tag = TAG, message = "restore result ${result.name}${if (effective != result) " -> ${effective.name}" else ""}")
                mutableRestore.value = RestoreOutcome(seq = ++outcomeSeq, result = effective)
            }
        }
    }

    companion object {
        private const val TAG = "Entitlements"

        /** True when [commands] (the PK_DEBUG value) has a Pro tier token, so the host only builds [Entitlements] when needed. */
        fun hasDebugToken(commands: String?): Boolean = commands?.split(',')?.map { it.trim() }?.any { DebugTier.of(it) != null } == true

        const val HOUR_MS = 60L * 60 * 1000
        const val DAY_MS = 24 * HOUR_MS

        /** AC1: the trial runs 72 hours from its start. */
        const val TRIAL_MS = 72 * HOUR_MS

        /** AC3: how long a cached subscription is trusted past its end while the store has not answered. */
        const val OFFLINE_GRACE_MS = 3 * DAY_MS

        /** AC3: a cached subscription without a known end (Android) is trusted at most this long after the store last listed it. */
        const val SUBSCRIPTION_OFFLINE_MAX_MS = 7 * DAY_MS

        /** AC17: a lapse found within this long after a start / foreground counts as "at the next foreground" (the store answers a moment later). */
        const val KEEP_PROMPT_WINDOW_MS = 20_000L
    }
}
