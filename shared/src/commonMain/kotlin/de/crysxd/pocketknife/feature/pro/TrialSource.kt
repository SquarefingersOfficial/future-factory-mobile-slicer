package de.crysxd.pocketknife.feature.pro

/**
 * AC2: where the trial start comes from. A strategy instead of `if (platform == ...)`; [platformTrialSource] picks it per platform.
 */
interface TrialSource {
    /** The trial start (epoch ms) given what the store reported (null = no answer yet) and the cached start; null = never used. */
    fun startedAt(store: List<StoreEntitlement>?, trialProductId: String?, cached: Long?): Long?

    /** Android: the app starts the trial itself ([Entitlements.startLocalTrial]). iOS: the user "buys" the zero-price trial item. */
    val startsLocally: Boolean
}

/** iOS: the store's zero-price trial item carries the start date; the cache only bridges offline starts. */
class StoreTrialSource : TrialSource {
    override val startsLocally = false

    override fun startedAt(store: List<StoreEntitlement>?, trialProductId: String?, cached: Long?): Long? {
        // AC3: a store answer wins over the cache (also when it says "no trial item").
        if (store == null) return cached
        return store.firstOrNull { it.productId == trialProductId }?.purchasedAt
    }
}

/** Android: the start date lives in [ProPrefs] only (reinstall resets it; accepted). */
class LocalTrialSource : TrialSource {
    override val startsLocally = true

    override fun startedAt(store: List<StoreEntitlement>?, trialProductId: String?, cached: Long?): Long? = cached
}

fun platformTrialSource(): TrialSource = if (platformTrialFromStore()) StoreTrialSource() else LocalTrialSource()
