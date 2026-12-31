package de.crysxd.pocketknife.feature.print

import de.crysxd.pocketknife.feature.pro.RawOwner
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What the platform sees of OctoApp (OctoApp handoff contract section 7). No logic: the platform fills these three facts, [OctoAppReading]
 * decides what they mean.
 */
class RawOctoApp(
    /** Android: package `de.crysxd.octoapp` visible; iOS: `canOpenURL("octoapp://")`. */
    val installed: Boolean,
    /** Android: provider authority and the `POCKETKNIFE_PRINT` action resolve; iOS: `canOpenURL("octoapp-print://")`. */
    val supported: Boolean,
    /** The printer list document (section 2); null when missing, the call threw or timed out. */
    val document: String?,
)

/** Platform side of the hand-off (Android: `shared` androidMain + the Activity Result sender in composeApp; iOS: iosMain + `UIApplication.open`). */
interface OctoAppBridge {
    /** Reads availability and printer list without network (section 3). Blocking, call from IO; enforces its own 2 s timeout. */
    fun read(): RawOctoApp

    /** Directory the sent files are copied into (`cache/octoapp` on Android, `<group container>/PocketKnifeHandoff` on iOS); resolved at runtime, never persisted. */
    fun handoffDir(): String

    /** App start: removes what an earlier send left (Android: everything in [handoffDir]; iOS: folders older than 24 h, OctoApp deletes the rest). Blocking. */
    fun cleanupHandoffDir()

    /** iOS only: the result OctoApp left in the App Group (`pocketknife.result.v1`), removed when read. Android: null. Blocking. */
    fun takeStoredResult(): String?

    /**
     * The other app's owner status (contract section 10): installed (package visible / `canOpenURL`) and its status document, null without one
     * (older OctoApp, call threw, timed out). Blocking, call from IO; enforces its own 2 s timeout.
     */
    fun readOwner(): RawOwner

    /** Publishes PocketKnife's own owner status document for OctoApp (Android: file behind the provider; iOS: App Group key). Blocking. */
    fun writeOwnerStatus(document: String)

    /** Store page of OctoApp for the platform (section 7). */
    val storeUrl: String

    companion object {
        const val PLAY_STORE_URL = "https://play.google.com/store/apps/details?id=de.crysxd.octoapp"

        /** App Store listing of OctoApp (Apple ID 1658133862, bundle de.crysxd.octoapp; checked via iTunes lookup 2026-12-08). */
        const val APP_STORE_URL = "https://apps.apple.com/app/id1658133862"
    }
}

/** Nothing installed / no platform support (tests, previews). */
object NoOctoApp : OctoAppBridge {
    override fun read() = RawOctoApp(installed = false, supported = false, document = null)
    override fun handoffDir() = ""
    override fun cleanupHandoffDir() = Unit
    override fun takeStoredResult(): String? = null
    override fun readOwner() = RawOwner(installed = false, document = null)
    override fun writeOwnerStatus(document: String) = Unit
    override val storeUrl = OctoAppBridge.PLAY_STORE_URL
}

data class Volume(val x: Double, val y: Double, val z: Double)

/** One printer of OctoApp's list (section 2). Only the fields of the contract; readers ignore the rest. */
data class OctoAppPrinter(
    val id: String,
    val name: String,
    /** `octoprint`, `moonraker`, `bambu`, `centauri`, `centauri2` (or a newer one). */
    val host: String,
    /** `klipper`, `marlin`, `bambu`, `centauri`, null = unknown. */
    val family: String?,
    val model: String?,
    val volume: Volume?,
    /** The volume is OctoPrint's untouched 200 x 200 x 200 default profile. */
    val volumeIsDefault: Boolean,
)

/** What the Print sheet shows of OctoApp (section 7 table). */
sealed interface OctoAppAvailability {
    data object NotInstalled : OctoAppAvailability
    data object UpdateNeeded : OctoAppAvailability
    data object NoPrinters : OctoAppAvailability
    data class Ready(val printers: List<OctoAppPrinter>) : OctoAppAvailability
}

object OctoAppReading {
    const val SUPPORTED_VERSION = 1

    /** Minimum OctoApp version shown on the update card: 3.2.34, the first OctoApp release whose release builds trust PocketKnife's Play / upload certs (handoff contract since 3.2.25). */
    const val MIN_VERSION = "3.2.34"

    private val json = Json { ignoreUnknownKeys = true; isLenient = false }

    @Serializable
    private class VolumeDoc(val x: Double? = null, val y: Double? = null, val z: Double? = null)

    @Serializable
    private class PrinterDoc(
        val id: String,
        val name: String = "",
        val host: String = "",
        val family: String? = null,
        val model: String? = null,
        val volume: VolumeDoc? = null,
        val volumeIsDefault: Boolean = false,
    )

    @Serializable
    private class Doc(val v: Int = 0, val printers: List<PrinterDoc> = emptyList())

    fun interpret(raw: RawOctoApp): OctoAppAvailability {
        if (!raw.installed) return OctoAppAvailability.NotInstalled
        if (!raw.supported) return OctoAppAvailability.UpdateNeeded
        val text = raw.document ?: return OctoAppAvailability.UpdateNeeded
        val doc = runCatching { json.decodeFromString(Doc.serializer(), text) }.getOrNull() ?: return OctoAppAvailability.UpdateNeeded
        if (doc.v != SUPPORTED_VERSION) return OctoAppAvailability.UpdateNeeded
        val printers = doc.printers.map { p ->
            val volume = p.volume?.let { v -> if (v.x != null && v.y != null && v.z != null) Volume(v.x, v.y, v.z) else null }
            OctoAppPrinter(
                id = p.id,
                name = p.name,
                host = p.host,
                family = p.family,
                model = p.model,
                volume = volume,
                volumeIsDefault = p.volumeIsDefault,
            )
        }
        return if (printers.isEmpty()) OctoAppAvailability.NoPrinters else OctoAppAvailability.Ready(printers)
    }
}
