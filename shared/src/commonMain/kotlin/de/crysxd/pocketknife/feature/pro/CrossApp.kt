package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.feature.print.OctoAppBridge
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Cross-app discount spec X1: what the other app (OctoApp) means for the Lifetime price. */
enum class CrossAppTier { None, Installed, Lifetime }

/** What the platform saw of the other app: [installed] (package visible / `canOpenURL`) and its owner status document, null when there is none. */
class RawOwner(val installed: Boolean, val document: String?)

/** The owner status document (OctoApp handoff contract section 10), both directions. */
object OwnerStatus {
    const val SUPPORTED_VERSION = 1

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        encodeDefaults = true
    }

    @Serializable
    private class Doc(val v: Int = 0, val lifetime: Boolean = false, val updatedAt: Long = 0)

    /** The writer's document. Nothing else goes in (no product ids, tokens, purchase dates). */
    fun document(lifetime: Boolean, now: Long): String =
        json.encodeToString(Doc.serializer(), Doc(v = SUPPORTED_VERSION, lifetime = lifetime, updatedAt = now))

    /** The `lifetime` flag of [text]; null = no status (missing, unreadable, unknown `v`). */
    fun parse(text: String?): Boolean? {
        if (text.isNullOrBlank()) return null
        val doc = runCatching { json.decodeFromString(Doc.serializer(), text) }.getOrNull() ?: return null
        return doc.lifetime.takeIf { doc.v == SUPPORTED_VERSION }
    }

    /** X1: not detected = None; detected with `lifetime: true` = Lifetime; detected otherwise = Installed. */
    fun tierOf(raw: RawOwner): CrossAppTier = when {
        !raw.installed -> CrossAppTier.None
        parse(raw.document) == true -> CrossAppTier.Lifetime
        else -> CrossAppTier.Installed
    }
}

/** The discount tier the paywall needs; [refresh] re-reads the other app (X2). */
interface CrossAppSource {
    val tier: StateFlow<CrossAppTier>

    /** True once the first read finished (P9: the discount box waits for it, no flicker). */
    val read: StateFlow<Boolean>
    fun refresh()
}

/** No other app (tests, previews). */
object NoCrossApp : CrossAppSource {
    override val tier: StateFlow<CrossAppTier> = MutableStateFlow(CrossAppTier.None)
    override val read: StateFlow<Boolean> = MutableStateFlow(true)
    override fun refresh() = Unit
}

/** X1, X2, X6: reads the other app off the caller's thread, publishes the tier, logs when it changes. */
class CrossAppDiscount(
    private val bridge: OctoAppBridge,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
) : CrossAppSource {
    private val mutableTier = MutableStateFlow(CrossAppTier.None)
    override val tier: StateFlow<CrossAppTier> = mutableTier
    private val mutableRead = MutableStateFlow(false)
    override val read: StateFlow<Boolean> = mutableRead
    private var job: Job? = null

    /** Paywall open and app foreground. A read that is still running is not started twice. */
    override fun refresh() {
        if (job?.isActive == true) return
        job = scope.launch {
            val raw = withContext(ioDispatcher) {
                runCatching { bridge.readOwner() }.onFailure { Napier.w(tag = TAG, message = "cross-app status read failed", throwable = it) }.getOrNull()
            }
            val next = raw?.let { OwnerStatus.tierOf(it) } ?: CrossAppTier.None
            if (raw != null && raw.installed && !raw.document.isNullOrBlank() && OwnerStatus.parse(raw.document) == null) {
                Napier.w(tag = TAG, message = "cross-app status unreadable or from a newer version")
            }
            if (next != mutableTier.value) {
                Napier.i(tag = TAG, message = "cross-app discount: $next")
                mutableTier.value = next
            }
            mutableRead.value = true
        }
    }

    private companion object {
        const val TAG = "CrossAppDiscount"
    }
}

/** X3, P5: writes PocketKnife's own owner status at app start and whenever it changes (also back to false). */
class OwnerStatusPublisher(
    private val bridge: OctoAppBridge,
    private val state: StateFlow<ProState>,
    private val clock: () -> Long,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
) {
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            // P5: Pro with plan Lifetime (store or cache). Trial, subscriptions, the beta unlock and PK_PRO_UNLOCKED builds have no plan: false.
            state.map { it.tier == ProTier.Pro && it.plan == ProPlan.Lifetime }.distinctUntilChanged().collect { lifetime ->
                Napier.i(tag = TAG, message = "owner status: lifetime=$lifetime")
                withContext(ioDispatcher) {
                    runCatching { bridge.writeOwnerStatus(OwnerStatus.document(lifetime = lifetime, now = clock())) }
                        .onFailure { Napier.w(tag = TAG, message = "owner status write failed", throwable = it) }
                }
            }
        }
    }

    private companion object {
        const val TAG = "OwnerStatusPublisher"
    }
}

/**
 * X4: which Lifetime product the paywall sells. Candidates in tie order: a running sale's product, the discount product of the current tier,
 * the plan's own product. The cheapest by micros wins among the ones the store sells with a known price; a tie goes by that order.
 */
object LifetimeChoice {
    enum class Kind { Sale, Discount, Own }

    class Pick(val id: String, val kind: Kind)

    /**
     * [priced] = the store sells the product and reports its price. When nothing can be compared (no micros), the sale product keeps selling
     * as before; with only the sale lacking its amount and no discount product comparable, the sale stays too.
     */
    fun choose(own: String?, sale: String?, discount: String?, priced: (String) -> Boolean, micros: (String) -> Long?): Pick? {
        val candidates = listOfNotNull(
            sale?.let { it to Kind.Sale },
            discount?.let { it to Kind.Discount },
            own?.let { it to Kind.Own },
        ).distinctBy { it.first }
        val known = candidates.filter { (id, _) -> priced(id) && (micros(id) ?: 0L) > 0 }
        val discountKnown = known.any { it.second == Kind.Discount }
        val saleBlind = sale != null && known.none { it.second == Kind.Sale }
        if (known.isEmpty() || (saleBlind && !discountKnown)) {
            return (sale?.let { Pick(it, Kind.Sale) }) ?: own?.let { Pick(it, Kind.Own) }
        }
        val best = known.minByOrNull { (id, _) -> micros(id) ?: Long.MAX_VALUE } ?: return null
        return Pick(best.first, best.second)
    }
}
