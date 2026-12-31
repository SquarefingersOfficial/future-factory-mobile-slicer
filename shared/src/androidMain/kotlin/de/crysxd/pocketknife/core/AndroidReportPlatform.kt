package de.crysxd.pocketknife.core

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.StatFs
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** `ACTION_SEND` `message/rfc822` resolves (AC9); needs the `<queries>` entry in the app manifest. No upload fallback on Android: the chooser takes over (AC10). */
class AndroidMailCapability(private val context: Context) : MailCapability {
    override fun canSendMail(): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_SEND).setType("message/rfc822")
        context.packageManager.queryIntentActivities(intent, 0).isNotEmpty()
    }.getOrDefault(false)

    override val uploadWhenNoMail: Boolean = false
}

/** One streamed POST with `HttpURLConnection` (AC12). Blocking. */
class AndroidHttpUpload : HttpUpload {
    override fun post(url: String, file: String): Result<Unit> = runCatching {
        val source = File(file)
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("Content-Type", "application/zip")
            connection.setFixedLengthStreamingMode(source.length())
            source.inputStream().use { input -> connection.outputStream.use { output -> input.copyTo(output) } }
            val code = connection.responseCode
            check(code in 200..299) { "upload answered HTTP $code" }
        } finally {
            connection.disconnect()
        }
    }

    override fun get(url: String): Result<String> = runCatching {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "PocketKnife")
            val code = connection.responseCode
            check(code in 200..299) { "GET answered HTTP $code" }
            connection.inputStream.use { it.readBytes().decodeToString() }
        } finally {
            connection.disconnect()
        }
    }
}

class AndroidDeviceInfo(private val context: Context) : DeviceInfo {
    override val platformName = "Android"
    override val model: String = listOf(Build.MANUFACTURER, Build.MODEL).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "unknown" }
    override val appBuild: String = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toString() }.getOrDefault("0")
    override val locale: String get() = Locale.getDefault().toLanguageTag()
    override val isTablet: Boolean get() = context.resources.configuration.smallestScreenWidthDp >= WindowLayout.MEDIUM_MIN_WIDTH

    override fun freeStorageBytes(): Long = runCatching { StatFs(context.filesDir.absolutePath).availableBytes }.getOrDefault(-1L)

    override fun totalMemoryBytes(): Long = runCatching {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        info.totalMem
    }.getOrDefault(-1L)
}
