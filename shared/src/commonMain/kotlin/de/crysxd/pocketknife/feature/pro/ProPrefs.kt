package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.core.Files
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Pro facts kept on the device (AC3 cache, trial, keep choice). Blocking and tiny, like `Preferences`; lives in the same folder
 * with `pro-` file names. Ids and dates only, never receipts, tokens or paths.
 */
interface ProPrefs {
    /** Trial start (epoch ms). Android: the local start; iOS: cache of the store's trial item date. Null = never used (AC2). */
    var trialStartedAt: Long?

    /** Last plan the store reported (`ProPlan.name`), null = none. AC3 offline cache. */
    var cachedPlan: String?

    /** End of the cached subscription period (epoch ms), null = no expiry (lifetime) or no plan. */
    var cachedPlanExpiresAt: Long?

    /** When the store last listed the cached plan (epoch ms); bounds how long a subscription without a known end is trusted offline (AC3). */
    var cachedPlanConfirmedAt: Long?

    /** `{productId: ConfigPlan.key}` learned from purchases / entitlements, so a sale product keeps unlocking after the config dropped it (AC24). */
    var productPlans: Map<String, String>

    /** `{printer profile id: root custom printer id}`: a duplicate of a custom printer stays the same model (AC10a, `PrinterModelAliases`). */
    var printerModelAliases: Map<String, String>

    /** The user was entitled at some point (Trial or Pro): a later Free tier is a lapse (AC4, AC19). */
    var everEntitled: Boolean

    /** The kept printer model key (AC17), null = not decided yet. */
    var keptModel: String?

    /** The keep sheet was answered or dismissed (AC17): it never shows again. */
    var keepHandled: Boolean

    /** The one switch of the kept printer was used (AC18). Kept across a later Pro period. */
    var switchUsed: Boolean

    /** `{printerProfileId: epochMs}`, when a printer profile was last used (AC17 "Used 3 days ago"). */
    var printerUsedAt: Map<String, Long>

    /** Sale banner keys the user hid with the X on the project list (AC28). */
    var dismissedSaleBanners: Set<String>
}

class FileProPrefs(private val dir: String) : ProPrefs {
    override var trialStartedAt: Long?
        get() = read("pro-trial-started-at")?.toLongOrNull()
        set(value) = write("pro-trial-started-at", value?.toString())

    override var cachedPlan: String?
        get() = read("pro-cached-plan")
        set(value) = write("pro-cached-plan", value)

    override var cachedPlanExpiresAt: Long?
        get() = read("pro-cached-plan-expires-at")?.toLongOrNull()
        set(value) = write("pro-cached-plan-expires-at", value?.toString())

    override var cachedPlanConfirmedAt: Long?
        get() = read("pro-cached-plan-confirmed-at")?.toLongOrNull()
        set(value) = write("pro-cached-plan-confirmed-at", value?.toString())

    override var productPlans: Map<String, String>
        get() = readMap("pro-product-plans")
        set(value) = writeMap("pro-product-plans", value)

    override var printerModelAliases: Map<String, String>
        get() = readMap("pro-printer-model-aliases")
        set(value) = writeMap("pro-printer-model-aliases", value)

    override var everEntitled: Boolean
        get() = read("pro-ever-entitled") == "1"
        set(value) = write("pro-ever-entitled", if (value) "1" else null)

    override var keptModel: String?
        get() = read("pro-kept-model")
        set(value) = write("pro-kept-model", value)

    override var keepHandled: Boolean
        get() = read("pro-keep-handled") == "1"
        set(value) = write("pro-keep-handled", if (value) "1" else null)

    override var switchUsed: Boolean
        get() = read("pro-switch-used") == "1"
        set(value) = write("pro-switch-used", if (value) "1" else null)

    override var printerUsedAt: Map<String, Long>
        get() = read("pro-printer-used-at")?.let { runCatching { json.decodeFromString(usedAtSerializer, it) }.getOrNull() } ?: emptyMap()
        set(value) = write("pro-printer-used-at", value.takeIf { it.isNotEmpty() }?.let { json.encodeToString(usedAtSerializer, it) })

    override var dismissedSaleBanners: Set<String>
        get() = read("pro-dismissed-sale-banners")?.let { runCatching { json.decodeFromString(keysSerializer, it) }.getOrNull() }?.toSet() ?: emptySet()
        set(value) = write("pro-dismissed-sale-banners", value.takeIf { it.isNotEmpty() }?.let { json.encodeToString(keysSerializer, it.toList()) })

    private fun readMap(name: String): Map<String, String> =
        read(name)?.let { runCatching { json.decodeFromString(stringMapSerializer, it) }.getOrNull() } ?: emptyMap()

    private fun writeMap(name: String, value: Map<String, String>) =
        write(name, value.takeIf { it.isNotEmpty() }?.let { json.encodeToString(stringMapSerializer, it) })

    private fun read(name: String) = Files.readText("$dir/$name")?.trim()?.ifEmpty { null }

    private fun write(name: String, value: String?) {
        if (value != null) {
            Files.mkdirs(dir)
            Files.writeText("$dir/$name", value)
        } else {
            Files.delete("$dir/$name")
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        val stringMapSerializer = MapSerializer(String.serializer(), String.serializer())
        val keysSerializer = ListSerializer(String.serializer())
        val usedAtSerializer = MapSerializer(String.serializer(), Long.serializer())
    }
}

class InMemoryProPrefs : ProPrefs {
    override var trialStartedAt: Long? = null
    override var cachedPlan: String? = null
    override var cachedPlanExpiresAt: Long? = null
    override var cachedPlanConfirmedAt: Long? = null
    override var productPlans: Map<String, String> = emptyMap()
    override var printerModelAliases: Map<String, String> = emptyMap()
    override var everEntitled = false
    override var keptModel: String? = null
    override var keepHandled = false
    override var switchUsed = false
    override var printerUsedAt: Map<String, Long> = emptyMap()
    override var dismissedSaleBanners: Set<String> = emptySet()
}
