package de.crysxd.pocketknife.core

import de.crysxd.pocketknife.background.BackgroundSlicing
import de.crysxd.pocketknife.engine.NativeBridge
import de.crysxd.pocketknife.profiles.library.LibraryAssets

/** Everything platform specific the shared code needs. Implemented by AndroidPlatform / IosPlatform. */
interface Platform {
    /** Human readable, e.g. "Android 16" or "iOS 26.2". */
    val name: String

    /** The app's version as the store shows it (Android `versionName`, iOS `CFBundleShortVersionString`). */
    val appVersion: String

    /** Persistent app-private directory (absolute path). */
    val filesDir: String

    /** Cache directory, may be cleared by the OS (absolute path). */
    val cacheDir: String

    /** Device locale / 12-24 h aware dates for the Projects list. */
    val dateFormatter: DateFormatter

    val nativeBridge: NativeBridge

    /** The bundled profile library (Android assets `library`, iOS bundle folder `library`). Blocking reads, call from IO. */
    val libraryAssets: LibraryAssets

    /** Keeps slices running in the background (iOS continued-processing task, Android foreground service). */
    val backgroundSlicing: BackgroundSlicing

    /** The OctoApp hand-off: reads OctoApp's printer list, owns the sent-file folder. */
    val octoApp: de.crysxd.pocketknife.feature.print.OctoAppBridge

    /** Bug reports and feedback: mail capability, dropbox upload, device facts. */
    val mail: MailCapability
    val upload: HttpUpload
    val deviceInfo: DeviceInfo

    /** The store layer of Pro purchases: iOS = the StoreKit 2 Swift adapter handed in at start, Android = Play Billing. */
    val purchaseStore: de.crysxd.pocketknife.feature.pro.PurchaseStore

    /**
     * Copies a file the user picked ([source]: Android content:// URI, iOS file URL, or absolute path) to
     * [destination]. Blocking; throws on failure.
     */
    fun importFile(source: String, destination: String)

    /**
     * Copies the file `models/<name>` bundled with the app (Android assets, iOS bundle folder) to [destination]. Blocking; throws on
     * failure.
     */
    fun copyBundledModel(name: String, destination: String)
}

/** Local-time date helpers backed by the OS (locale, time zone, 12/24 h setting). */
interface DateFormatter {
    /** Day number in the device time zone; consecutive days differ by 1. */
    fun localDay(epochMs: Long): Long

    fun localYear(epochMs: Long): Int

    /** "14:20" or "2:20 PM" following the device settings. */
    fun formatTime(epochMs: Long): String

    /** "9 Nov" or, with [withYear], "9 Nov 2025" in the device locale. */
    fun formatDate(epochMs: Long, withYear: Boolean): String
}
