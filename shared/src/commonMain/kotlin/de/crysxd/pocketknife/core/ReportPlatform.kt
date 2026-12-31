package de.crysxd.pocketknife.core

/** What the platform can do for bug reports and feedback. Kotlin decides the path; the platform only answers. */
interface MailCapability {
    /** Android: an `ACTION_SEND` `message/rfc822` handler exists. iOS: `MFMailComposeViewController.canSendMail()`. */
    fun canSendMail(): Boolean

    /**
     * True when "no mail app" means the zip cannot be attached (iOS without an account): the report goes through the dropbox upload and
     * `mailto:` (AC12). False on Android, where the system chooser takes over (AC10).
     */
    val uploadWhenNoMail: Boolean
}

/** Plain HTTP, one request, no SDK. Blocking; call from IO. */
interface HttpUpload {
    /** POST of a file (bug report dropbox, AC12). */
    fun post(url: String, file: String): Result<Unit>

    /** Plain GET of a small text file (Pro app config, AC24): generic user agent, no cookies, no identifiers. Failure = no answer or not HTTP 2xx. */
    fun get(url: String): Result<String>
}

/** Facts for `device.txt` and the mail footer. Blocking reads, call from IO. */
interface DeviceInfo {
    /** "Android" / "iOS" (subject line; never "iPadOS"). */
    val platformName: String

    /** Marketing or hardware model, e.g. "Google Pixel 9" / "iPhone17,1". */
    val model: String

    /** Build number as the store shows it (Android `versionCode`, iOS `CFBundleVersion`). */
    val appBuild: String

    /** BCP 47 tag of the device language, e.g. "en-US". */
    val locale: String

    /** The tablet layout is active (smallest width at least 600). */
    val isTablet: Boolean

    /** Free space of the app's data volume in bytes, -1 unknown. */
    fun freeStorageBytes(): Long

    /** Physical memory in bytes, -1 unknown. */
    fun totalMemoryBytes(): Long
}

/** Where crash files live, in one place: crash reporting writes them, [de.crysxd.pocketknife.feature.report.CreateBugReport] reads them. Survives restarts (files, not cache). */
object ReportFiles {
    fun crashDir(filesDir: String) = "$filesDir/crash"
    fun lastCrash(filesDir: String) = "${crashDir(filesDir)}/last-crash.txt"
    fun lastAnr(filesDir: String) = "${crashDir(filesDir)}/last-anr.txt"

    /** Zip and helper files of the report in progress; cleared at app start. */
    fun reportsDir(cacheDir: String) = "$cacheDir/reports"
    const val ZIP_NAME = "data.zip"
}
