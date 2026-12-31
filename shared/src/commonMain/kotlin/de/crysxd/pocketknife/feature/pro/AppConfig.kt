package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.HttpUpload
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Instant

const val APP_CONFIG_URL = "https://pocketknife-app.web.app/config/app.json"

/**
 * AC24: the app config (`public/config/app.json` of the web repo; the same JSON is bundled, `shared/app-config.default.json`).
 * Tolerant: unknown fields are ignored, plan names the app does not know are skipped. Room for later sections (feature flags).
 */
@Serializable
data class AppConfig(
    /** Format version. A file newer than [SUPPORTED_VERSION] is ignored (the bundled copy stays). */
    val version: Int = 1,
    val purchase: PurchaseConfig = PurchaseConfig(),
) {
    /**
     * The plan [productId] unlocks on [store] according to this file: current ids, then the sale products (also after their end, so a bought sale
     * product never stops unlocking). [Entitlements] asks the bundled copy first and remembers what it learned (AC24), see [Entitlements].
     */
    fun planOf(store: StoreKind, productId: String): ConfigPlan? {
        val ids = purchase.idsOf(store)
        ConfigPlan.entries.firstOrNull { ids[it.key] == productId }?.let { return it }
        (listOfNotNull(purchase.sale) + purchase.sales).firstOrNull { it.idOf(store) == productId }?.let { sale -> ConfigPlan.of(sale.plan)?.let { return it } }
        // Cross-app discount products unlock exactly what the full Lifetime unlocks (cross-app spec X5).
        if (CrossAppTier.entries.any { crossAppIdOf(store, it) == productId }) return ConfigPlan.Lifetime
        return null
    }

    /** Product id to buy for [plan] on [store] at [now] (the sale product replaces the plan's own while the sale runs). */
    fun productIdOf(store: StoreKind, plan: ConfigPlan, now: Long): String? = saleIdOf(store, plan, now) ?: ownIdOf(store, plan)

    /** The plan's own product id on [store], ignoring any sale (pro spec AC27: what a sale is measured against). */
    fun ownIdOf(store: StoreKind, plan: ConfigPlan): String? = purchase.idsOf(store)[plan.key]

    /** Cross-app spec P1: the discount product of [tier] on [store]; null for [CrossAppTier.None] or a missing section / id. */
    fun crossAppIdOf(store: StoreKind, tier: CrossAppTier): String? {
        val offer = when (tier) {
            CrossAppTier.None -> null
            CrossAppTier.Installed -> purchase.crossApp?.installed
            CrossAppTier.Lifetime -> purchase.crossApp?.lifetime
        }
        return offer?.idOf(store)
    }

    /** The sale product of [plan] on [store] while its sale runs at [now], else null. */
    fun saleIdOf(store: StoreKind, plan: ConfigPlan, now: Long): String? {
        val sale = purchase.sale ?: return null
        return if (ConfigPlan.of(sale.plan) == plan && sale.activeAt(now)) sale.idOf(store) else null
    }

    /** The sale that runs on [store] at [now]: it names a plan the app knows and a product for the store, and its end has not passed (pro spec AC28). */
    fun runningSale(store: StoreKind, now: Long): SaleConfig? {
        val sale = purchase.sale ?: return null
        if (ConfigPlan.of(sale.plan) == null || sale.idOf(store) == null) return null
        return sale.takeIf { it.activeAt(now) }
    }

    /** Every product id the store should be asked prices for. */
    fun productIds(store: StoreKind): List<String> {
        val own = purchase.idsOf(store).filterKeys { ConfigPlan.of(it) != null }.values
        val crossApp = listOfNotNull(purchase.crossApp?.installed?.idOf(store), purchase.crossApp?.lifetime?.idOf(store))
        return (own + listOfNotNull(purchase.sale?.idOf(store)) + crossApp).filter { it.isNotBlank() }.distinct()
    }

    /** Plans in the paywall's order, only the ones the app knows (never empty). */
    fun planOrder(): List<ConfigPlan> =
        purchase.planOrder.mapNotNull { ConfigPlan.of(it) }.filter { it.listed }.distinct().ifEmpty { ConfigPlan.entries.filter { it.listed } }

    /** Tag key of [plan] ("popular", "best_value", "sale") or null. A running sale on the plan shows "sale" unless the file sets a tag. */
    fun tagOf(plan: ConfigPlan, now: Long): String? {
        val sale = purchase.sale
        if (sale != null && ConfigPlan.of(sale.plan) == plan && sale.activeAt(now)) return sale.tag ?: purchase.tags[plan.key] ?: "sale"
        return purchase.tags[plan.key]
    }

    /** Good enough to run the paywall on both stores: monthly, yearly and lifetime ids exist, and the format is not newer than the app. */
    fun isUsable(): Boolean = version in 1..SUPPORTED_VERSION && StoreKind.entries.all { store ->
        val ids = purchase.idsOf(store)
        listOf(ConfigPlan.Monthly, ConfigPlan.Yearly, ConfigPlan.Lifetime).all { !ids[it.key].isNullOrBlank() }
    }

    companion object {
        const val SUPPORTED_VERSION = 1
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun parse(text: String): Result<AppConfig> = runCatching { json.decodeFromString<AppConfig>(text) }

        /** The default that ships inside the app; always usable. */
        fun bundled(): AppConfig = parse(BundledAppConfig.JSON).getOrThrow()
    }
}

/** The plans a config file talks about. [key] is the JSON key. */
enum class ConfigPlan(val key: String) {
    Trial("trial"),
    Monthly("monthly"),
    Yearly("yearly"),
    Lifetime("lifetime"),

    /**
     * AC26: Lifetime at the yearly subscribers' price (a separate one-time product). Never a paywall row of its own: only
     * the "Switch to lifetime" paywall of a yearly subscriber offers it. Optional in the config; without its id the full Lifetime is sold.
     */
    LifetimeUpgrade("lifetimeUpgrade"),
    ;

    /** The Pro plan this unlocks; null for the trial. */
    val proPlan: ProPlan? get() = when (this) {
        Trial -> null
        Monthly -> ProPlan.Monthly
        Yearly -> ProPlan.Yearly
        Lifetime, LifetimeUpgrade -> ProPlan.Lifetime
    }

    /** A plan of the normal paywall list (the subscriber offer is not one). */
    val listed: Boolean get() = this != LifetimeUpgrade

    companion object {
        fun of(key: String): ConfigPlan? = entries.firstOrNull { it.key == key }
    }
}

@Serializable
data class PurchaseConfig(
    val planOrder: List<String> = ConfigPlan.entries.filter { it.listed }.map { it.key },
    /** Plan key -> tag key (`popular`, `best_value`, `sale`); the tag text lives in `Strings.Pro`. */
    val tags: Map<String, String> = emptyMap(),
    /** Plan key -> product id, per platform (iOS also `trial`). */
    val android: Map<String, String> = emptyMap(),
    val ios: Map<String, String> = emptyMap(),
    val sale: SaleConfig? = null,
    /** Past (or planned) sales: their product ids keep unlocking for buyers after the sale left [sale]. Optional; old files have none. */
    val sales: List<SaleConfig> = emptyList(),
    /** Cross-app spec P1: the Lifetime discount products for OctoApp users; optional. */
    val crossApp: CrossAppConfig? = null,
) {
    fun idsOf(store: StoreKind): Map<String, String> = when (store) {
        StoreKind.AppStore -> ios
        StoreKind.GooglePlay -> android
    }
}

/** Cross-app spec P1: one discount product per tier; a missing tier or id = no discount for it. */
@Serializable
data class CrossAppConfig(
    val installed: CrossAppOffer? = null,
    val lifetime: CrossAppOffer? = null,
    /** Cross-app spec P8: per platform, whether the discount box shows to people without OctoApp (App Store guideline 3.2.2(x)); missing = false. */
    val promoteInstall: PromoteInstall? = null,
) {
    /** P8: the box may show with tier [CrossAppTier.None] on [store]. */
    fun promotesInstall(store: StoreKind): Boolean = when (store) {
        StoreKind.AppStore -> promoteInstall?.ios
        StoreKind.GooglePlay -> promoteInstall?.android
    } == true
}

@Serializable
data class PromoteInstall(
    val android: Boolean = false,
    val ios: Boolean = false,
)

@Serializable
data class CrossAppOffer(
    val android: String? = null,
    val ios: String? = null,
    /** Not used by the paywall any more (the row keeps the plan's own tag); kept so existing config files parse. */
    val tag: String? = null,
    /**
     * Cross-app spec P2: the row's subtitle (English only); null or blank = the built-in "Pay once; yours for good". `{percent}` = this
     * tier's computed discount, `{ownerPercent}` = the Lifetime tier's; a placeholder that can't be filled falls back to the built-in text.
     */
    val label: String? = null,
) {
    fun idOf(store: StoreKind): String? = when (store) {
        StoreKind.AppStore -> ios
        StoreKind.GooglePlay -> android
    }?.takeIf { it.isNotBlank() }
}

/** A limited offer: a different product for one plan until [endsAt] (ISO 8601 instant, e.g. `2026-12-31T23:59:59Z`; null = no end). */
@Serializable
data class SaleConfig(
    val plan: String,
    val android: String? = null,
    val ios: String? = null,
    val endsAt: String? = null,
    val tag: String? = null,
    /** AC28: the sale plan's row line ("Introductory offer"); null = "Limited offer". */
    val label: String? = null,
    /** AC28: marketing card on the paywall and the project list; null = none. */
    val banner: SaleBanner? = null,
) {
    /** End of the sale in epoch ms; null = no end (or unreadable, which [activeAt] treats as over). */
    fun endsAtMs(): Long? = endsAt?.let { text -> runCatching { Instant.parse(text).toEpochMilliseconds() }.getOrNull() }

    /** AC28: what a dismissed banner is remembered by: the banner's own id, else the plan and the end. */
    fun bannerKey(): String = banner?.id?.takeIf { it.isNotBlank() } ?: "$plan:$endsAt"

    fun idOf(store: StoreKind): String? = when (store) {
        StoreKind.AppStore -> ios
        StoreKind.GooglePlay -> android
    }?.takeIf { it.isNotBlank() }

    fun activeAt(now: Long): Boolean {
        val end = endsAt ?: return true
        val endMs = runCatching { Instant.parse(end).toEpochMilliseconds() }.getOrNull() ?: return false
        return now < endMs
    }
}

/** AC28: the marketing card of a sale. Copy comes from the config (English only). */
@Serializable
data class SaleBanner(
    val title: String = "",
    val text: String = "",
    /** A live "Ends in ..." line; needs [SaleConfig.endsAt]. */
    val countdown: Boolean = false,
    /** Optional stable key; a banner with a new key shows again after it was dismissed. */
    val id: String? = null,
)

/**
 * Keeps the config current (AC24): the cached copy (or the bundled default) at once, a plain HTTPS GET when the cached copy is older than
 * 24 h. Any error keeps what is there. No identifiers, no cookies; errors are logged without the body.
 */
class AppConfigRepository(
    private val http: HttpUpload,
    private val cacheDir: String,
    private val clock: () -> Long,
    private val ioDispatcher: CoroutineDispatcher,
    private val url: String = APP_CONFIG_URL,
    private val maxAgeMs: Long = DAY_MS,
) {
    private val dir get() = "$cacheDir/config"
    private val configFile get() = "$dir/app.json"
    private val stampFile get() = "$dir/app.json.fetched-at"

    private val mutableConfig = MutableStateFlow(readCached() ?: AppConfig.bundled())
    val config: StateFlow<AppConfig> = mutableConfig

    /** Debug builds only: the PK_DEBUG `paywallSale` sale, kept over later downloads of the file. */
    private var debugSale: SaleConfig? = null

    /** Debug builds only (PK_DEBUG `paywallSale`): runs [sale] as the config's sale until the process ends. */
    fun applyDebugSale(sale: SaleConfig) {
        debugSale = sale
        mutableConfig.value = withDebugSale(mutableConfig.value)
    }

    private fun withDebugSale(config: AppConfig): AppConfig {
        val sale = debugSale ?: return config
        return config.copy(purchase = config.purchase.copy(sale = sale))
    }

    /** True when no fetch happened in the last [maxAgeMs] (or the clock went back). */
    fun isStale(): Boolean {
        val fetchedAt = Files.readText(stampFile)?.trim()?.toLongOrNull() ?: return true
        val age = clock() - fetchedAt
        return age < 0 || age >= maxAgeMs
    }

    /** Fetches when stale. Returns true when a new valid file was stored. Never throws. */
    suspend fun refreshIfStale(): Boolean {
        // Fork Squarefingers : aucun telechargement de reglages distants (prix d'abonnement de l'auteur d'origine).
        // La copie integree suffit, l'app ne contacte aucun serveur pour sa configuration.
        return false
        @Suppress("UNREACHABLE_CODE")
        if (!isStale()) {
            Napier.d(tag = TAG, message = "config is fresh")
            return false
        }
        return withContext(ioDispatcher) { fetch() }
    }

    private fun fetch(): Boolean {
        val body = http.get(url).getOrElse {
            Napier.w(tag = TAG, message = "config fetch failed", throwable = it)
            return false
        }
        val parsed = AppConfig.parse(body).getOrElse {
            Napier.w(tag = TAG, message = "config file is not valid JSON for the app")
            return false
        }
        if (!parsed.isUsable()) {
            Napier.w(tag = TAG, message = "config file is not usable (version ${parsed.version})")
            return false
        }
        runCatching {
            Files.mkdirs(dir)
            Files.writeText(configFile, body)
            Files.writeText(stampFile, clock().toString())
        }.onFailure { Napier.w(tag = TAG, message = "config cache write failed", throwable = it) }
        mutableConfig.value = withDebugSale(parsed)
        Napier.i(tag = TAG, message = "config updated (version ${parsed.version})")
        return true
    }

    private fun readCached(): AppConfig? {
        val text = Files.readText(configFile) ?: return null
        val parsed = AppConfig.parse(text).getOrNull() ?: return null
        return parsed.takeIf { it.isUsable() }
    }

    private companion object {
        const val TAG = "AppConfigRepository"
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
