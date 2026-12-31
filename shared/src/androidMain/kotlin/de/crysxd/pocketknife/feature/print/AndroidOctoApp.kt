package de.crysxd.pocketknife.feature.print

import de.crysxd.pocketknife.feature.pro.OwnerStatus
import de.crysxd.pocketknife.feature.pro.RawOwner
import io.github.aakira.napier.Napier
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Android side of the OctoApp hand-off (OctoApp handoff contract sections 3, 7, 8). No logic beyond asking the OS. */
class AndroidOctoApp(context: Context) : OctoAppBridge {
    private val appContext = context.applicationContext
    private val executor by lazy { Executors.newCachedThreadPool { Thread(it, "octoapp-read").apply { isDaemon = true } } }

    /** Debug builds: `installed` / `old` / `missing` instead of asking the OS (see [applyOctoAppDebug]). */
    var debugAvailability: String? = null

    /** Debug builds: `lifetime` / `free` / `nostatus` = what OctoApp's owner status says while `installed` is faked (null = ask the OS). */
    var debugOwner: String? = null

    /** Debug builds: the printer list `installed` returns (the emulator has no OctoApp to ask). */
    var debugDocument: String? = null

    override fun read(): RawOctoApp {
        when (debugAvailability) {
            "installed" -> return RawOctoApp(installed = true, supported = true, document = debugDocument)
            "old" -> return RawOctoApp(installed = true, supported = false, document = null)
            "missing" -> return RawOctoApp(installed = false, supported = false, document = null)
        }
        val packages = appContext.packageManager
        val installed = runCatching { packages.getPackageInfo(PACKAGE, 0) }.isSuccess
        if (!installed) {
            Napier.i(tag = TAG, message = "OctoApp not installed")
            return RawOctoApp(installed = false, supported = false, document = null)
        }
        val hasProvider = runCatching { packages.resolveContentProvider(AUTHORITY, 0) != null }.getOrDefault(false)
        val printIntent = Intent(ACTION_PRINT).setPackage(PACKAGE).setType("text/x-gcode")
        val hasActivity = runCatching { packages.resolveActivity(printIntent, 0) != null }.getOrDefault(false)
        if (!hasProvider || !hasActivity) {
            Napier.i(tag = TAG, message = "OctoApp installed but too old (provider=$hasProvider, print activity=$hasActivity)")
            return RawOctoApp(installed = true, supported = false, document = null)
        }
        // The call may start OctoApp's process: off the caller's thread, 2 s at most.
        val future = executor.submit(
            Callable {
                appContext.contentResolver.call(Uri.parse("content://$AUTHORITY"), METHOD, null, null)?.getString("json")
            },
        )
        val document = try {
            future.get(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            future.cancel(true)
            Napier.w(tag = TAG, message = "Reading OctoApp printers failed or timed out", throwable = e)
            null
        }
        Napier.i(tag = TAG, message = "OctoApp printers read (document ${if (document != null) "present" else "missing"})")
        return RawOctoApp(installed = true, supported = true, document = document)
    }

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
        val installed = runCatching { appContext.packageManager.getPackageInfo(PACKAGE, 0) }.isSuccess
        if (!installed) return RawOwner(installed = false, document = null)
        // Older OctoApp throws UnsupportedOperationException, a missing provider returns null: both mean "no status", the app still counts as installed.
        val future = executor.submit(
            Callable {
                appContext.contentResolver.call(Uri.parse("content://$AUTHORITY"), OWNER_METHOD, null, null)?.getString("json")
            },
        )
        val document = try {
            future.get(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            future.cancel(true)
            Napier.w(tag = TAG, message = "Reading the OctoApp owner status failed or timed out", throwable = e)
            null
        }
        return RawOwner(installed = true, document = document)
    }

    /** The document the provider ([OwnerStatusProvider]) serves; written through a temp file so a reader never sees half of it. */
    override fun writeOwnerStatus(document: String) {
        val target = OwnerStatusProvider.file(appContext)
        val temp = File(target.parentFile, target.name + ".tmp")
        temp.writeText(document)
        if (!temp.renameTo(target)) {
            target.writeText(document)
            temp.delete()
        }
    }

    override fun handoffDir(): String = File(appContext.cacheDir, "octoapp").apply { mkdirs() }.absolutePath

    override fun cleanupHandoffDir() {
        File(appContext.cacheDir, "octoapp").deleteRecursively()
    }

    override fun takeStoredResult(): String? = null

    override val storeUrl: String = OctoAppBridge.PLAY_STORE_URL

    companion object {
        const val PACKAGE = "de.crysxd.octoapp"
        const val AUTHORITY = "de.crysxd.octoapp.pocketknife"
        const val ACTION_PRINT = "de.crysxd.octoapp.action.POCKETKNIFE_PRINT"
        const val EXTRA_PREFIX = "de.crysxd.octoapp.extra."
        private const val TAG = "AndroidOctoApp"
        private const val METHOD = "printers"
        private const val OWNER_METHOD = "owner"
        private const val TIMEOUT_MS = 2000L
    }
}

/**
 * Debug builds only (`pk_debug` extra, see core/DebugAutomation.kt): `octoAppSeed:/abs/path.json` is the printer list OctoApp would return,
 * `octoApp:installed|old|missing` fakes the availability (the emulator has no OctoApp), `octoAppOwner:lifetime|free|nostatus` fakes OctoApp's owner status (cross-app discount; tier None = `octoApp:missing`). Same tokens as iOS.
 */
fun applyOctoAppDebug(bridge: OctoAppBridge, debug: String) {
    val android = bridge as? AndroidOctoApp ?: return
    Regex("octoAppSeed:([^,]+)").find(debug)?.groupValues?.get(1)?.let { path ->
        android.debugDocument = de.crysxd.pocketknife.core.Files.readText(path.removePrefix("file://"))
    }
    Regex("octoApp:(installed|old|missing)").find(debug)?.groupValues?.get(1)?.let { android.debugAvailability = it }
    Regex("octoAppOwner:(lifetime|free|nostatus)").find(debug)?.groupValues?.get(1)?.let { android.debugOwner = it }
}
