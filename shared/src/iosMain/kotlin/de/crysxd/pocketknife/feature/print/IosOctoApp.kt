package de.crysxd.pocketknife.feature.print

import de.crysxd.pocketknife.feature.pro.OwnerStatus
import de.crysxd.pocketknife.feature.pro.RawOwner
import io.github.aakira.napier.Napier
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.Foundation.timeIntervalSinceNow
import platform.UIKit.UIApplication

/** iOS side of the OctoApp hand-off (OctoApp handoff contract sections 3, 5, 7, 8): App Group defaults and container, no logic beyond that. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class IosOctoApp : OctoAppBridge {
    private val defaults: NSUserDefaults? get() = NSUserDefaults(suiteName = GROUP)

    /** Debug binaries: `installed` / `old` / `missing` instead of asking the OS (see [applyOctoAppDebug]). */
    var debugAvailability: String? = null

    override fun read(): RawOctoApp {
        val document = defaults?.stringForKey(PRINTERS_KEY)
        when (debugAvailability) {
            "installed" -> return RawOctoApp(installed = true, supported = true, document = document)
            "old" -> return RawOctoApp(installed = true, supported = false, document = null)
            "missing" -> return RawOctoApp(installed = false, supported = false, document = null)
        }
        val installed = canOpen("octoapp://")
        val supported = canOpen("octoapp-print://")
        Napier.i(tag = TAG, message = "OctoApp read: installed=$installed, supported=$supported, document ${if (document != null) "present" else "missing"}")
        return RawOctoApp(installed = installed, supported = installed && supported, document = document)
    }

    /** Debug binaries: `lifetime` / `free` / `nostatus` = OctoApp's owner status while `installed` is faked (null = ask the OS). */
    var debugOwner: String? = null

    /** Contract section 10: `canOpenURL("octoapp://")` and OctoApp's key in the App Group (a status of an app that is gone never counts). */
    override fun readOwner(): RawOwner {
        debugOwner?.let { debug ->
            if (debugAvailability == "missing") return RawOwner(installed = false, document = null)
            val document = when (debug) {
                "lifetime" -> OwnerStatus.document(lifetime = true, now = 0)
                "free" -> OwnerStatus.document(lifetime = false, now = 0)
                else -> null
            }
            return RawOwner(installed = true, document = document)
        }
        when (debugAvailability) {
            "installed", "old" -> return RawOwner(installed = true, document = null)
            "missing" -> return RawOwner(installed = false, document = null)
        }
        val installed = canOpen("octoapp://")
        return RawOwner(installed = installed, document = if (installed) defaults?.stringForKey(OCTOAPP_OWNER_KEY) else null)
    }

    override fun writeOwnerStatus(document: String) {
        defaults?.setObject(document, forKey = OWNER_KEY) ?: Napier.w(tag = TAG, message = "App Group not available, owner status not written")
    }

    private fun canOpen(url: String): Boolean {
        val target = NSURL(string = url)
        return UIApplication.sharedApplication.canOpenURL(target)
    }

    /** `<group container>/PocketKnifeHandoff`, resolved at runtime (the container path changes between installs); empty when the group is not available. */
    override fun handoffDir(): String {
        val container = NSFileManager.defaultManager.containerURLForSecurityApplicationGroupIdentifier(GROUP)?.path ?: run {
            Napier.w(tag = TAG, message = "App Group container not available, no handoff possible")
            return ""
        }
        val dir = "$container/$FOLDER"
        NSFileManager.defaultManager.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
        return dir
    }

    /** Folders older than 24 h (OctoApp never opened) go; OctoApp deletes the ones it took. */
    override fun cleanupHandoffDir() {
        val dir = handoffDir().ifEmpty { return }
        val manager = NSFileManager.defaultManager
        val names = manager.contentsOfDirectoryAtPath(dir, error = null) ?: return
        for (name in names) {
            val path = "$dir/$name"
            val modified = manager.attributesOfItemAtPath(path, error = null)?.get(NSFileModificationDate) as? NSDate ?: continue
            if (-modified.timeIntervalSinceNow > MAX_AGE_SECONDS) manager.removeItemAtPath(path, error = null)
        }
    }

    override fun takeStoredResult(): String? {
        val store = defaults ?: return null
        val value = store.stringForKey(RESULT_KEY) ?: return null
        Napier.i(tag = TAG, message = "Stored OctoApp result taken")
        store.removeObjectForKey(RESULT_KEY)
        return value
    }

    override val storeUrl: String = OctoAppBridge.APP_STORE_URL

    companion object {
        const val GROUP = "group.de.crysxd.octoapp"
        const val PRINTERS_KEY = "pocketknife.printers.v1"
        const val RESULT_KEY = "pocketknife.result.v1"

        /** PocketKnife's own owner status (written) and OctoApp's (read), contract section 10. */
        const val OWNER_KEY = "pocketknife.owner.v1"
        const val OCTOAPP_OWNER_KEY = "octoapp.owner.v1"
        private const val TAG = "IosOctoApp"
        private const val FOLDER = "PocketKnifeHandoff"
        private const val MAX_AGE_SECONDS = 24 * 3600.0
    }
}

/**
 * Debug binaries only (PK_DEBUG, see core/DebugAutomation.kt): `octoAppSeed:/abs/path.json` writes a printer list into the App Group key,
 * `octoApp:installed|old|missing` fakes the availability (the simulator has no OctoApp), `octoAppOwner:lifetime|free|nostatus` fakes OctoApp's owner status (cross-app discount; tier None = `octoApp:missing`).
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
fun applyOctoAppDebug(bridge: OctoAppBridge, debug: String) {
    val ios = bridge as? IosOctoApp ?: return
    Regex("octoAppSeed:([^,]+)").find(debug)?.groupValues?.get(1)?.let { path ->
        val text = de.crysxd.pocketknife.core.Files.readText(path)
        NSUserDefaults(suiteName = IosOctoApp.GROUP).setObject(text, forKey = IosOctoApp.PRINTERS_KEY)
    }
    Regex("octoApp:(installed|old|missing)").find(debug)?.groupValues?.get(1)?.let { ios.debugAvailability = it }
    Regex("octoAppOwner:(lifetime|free|nostatus)").find(debug)?.groupValues?.get(1)?.let { ios.debugOwner = it }
}
