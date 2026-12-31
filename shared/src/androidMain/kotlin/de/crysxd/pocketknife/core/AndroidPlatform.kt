package de.crysxd.pocketknife.core

import android.content.Context
import android.net.Uri
import android.os.Build
import de.crysxd.pocketknife.background.AndroidBackgroundSlicing
import de.crysxd.pocketknife.background.BackgroundSlicing
import de.crysxd.pocketknife.engine.NativeBridge
import de.crysxd.pocketknife.engine.NativeEngine
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.io.FileInputStream

class AndroidPlatform(context: Context) : Platform {
    private val appContext = context.applicationContext
    override val name: String = "Android ${Build.VERSION.RELEASE}"
    override val appVersion: String = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty().ifEmpty { "1.0" }
    override val filesDir: String = context.filesDir.absolutePath
    override val cacheDir: String = context.cacheDir.absolutePath
    override val dateFormatter: DateFormatter = AndroidDateFormatter(appContext)
    override val nativeBridge: NativeBridge get() = NativeEngine
    override val libraryAssets: de.crysxd.pocketknife.profiles.library.LibraryAssets by lazy { AndroidLibraryAssets(appContext.assets) }
    override val backgroundSlicing: BackgroundSlicing by lazy { AndroidBackgroundSlicing(appContext) }
    override val octoApp: de.crysxd.pocketknife.feature.print.OctoAppBridge by lazy { de.crysxd.pocketknife.feature.print.AndroidOctoApp(appContext) }

    override val mail: MailCapability by lazy { AndroidMailCapability(appContext) }
    override val upload: HttpUpload by lazy { AndroidHttpUpload() }
    override val deviceInfo: DeviceInfo by lazy { AndroidDeviceInfo(appContext) }

    /** The Activity a Play purchase sheet launches from; `MainActivity` sets it in onResume and clears it in onPause (weak reference). */
    val activityHolder = de.crysxd.pocketknife.feature.pro.ActivityHolder()

    // Play Billing. Lazy and not connected until the first call.
    override val purchaseStore: de.crysxd.pocketknife.feature.pro.PurchaseStore by lazy {
        de.crysxd.pocketknife.feature.pro.PlayBillingStore(context = appContext, activities = activityHolder)
    }

    override fun importFile(source: String, destination: String) {
        val input = if (source.startsWith("/")) {
            FileInputStream(source)
        } else {
            appContext.contentResolver.openInputStream(Uri.parse(source)) ?: error("Can't open $source")
        }
        File(destination).parentFile?.mkdirs()
        input.use { from -> File(destination).outputStream().use { to -> from.copyTo(to) } }
    }

    override fun copyBundledModel(name: String, destination: String) {
        File(destination).parentFile?.mkdirs()
        appContext.assets.open("models/$name").use { from -> File(destination).outputStream().use { to -> from.copyTo(to) } }
    }
}

class AndroidDateFormatter(private val context: Context) : DateFormatter {
    private fun zoned(epochMs: Long) = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())

    override fun localDay(epochMs: Long): Long = zoned(epochMs).toLocalDate().toEpochDay()

    override fun localYear(epochMs: Long): Int = zoned(epochMs).year

    override fun formatTime(epochMs: Long): String {
        val pattern = if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
        return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(zoned(epochMs))
    }

    override fun formatDate(epochMs: Long, withYear: Boolean): String {
        val skeleton = if (withYear) "dMMMy" else "dMMM"
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton)
        return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(zoned(epochMs))
    }
}
