package de.crysxd.pocketknife.feature.report

import de.crysxd.pocketknife.core.DateFormatter
import de.crysxd.pocketknife.core.DeviceInfo
import de.crysxd.pocketknife.core.HttpUpload
import de.crysxd.pocketknife.core.MailCapability
import de.crysxd.pocketknife.core.Platform
import de.crysxd.pocketknife.background.BackgroundSlicing
import de.crysxd.pocketknife.engine.NativeBridge
import de.crysxd.pocketknife.feature.print.OctoAppBridge
import de.crysxd.pocketknife.profiles.library.LibraryAssets
import io.github.aakira.napier.Antilog
import io.github.aakira.napier.LogLevel

internal class FakeMail(var available: Boolean = true, override val uploadWhenNoMail: Boolean = false) : MailCapability {
    override fun canSendMail() = available
}

internal class FakeUpload(var failure: Throwable? = null) : HttpUpload {
    val posts = mutableListOf<Pair<String, String>>()
    var sizes = mutableListOf<Long>()
    override fun post(url: String, file: String): Result<Unit> {
        posts += url to file
        sizes += de.crysxd.pocketknife.core.Files.size(file)
        return failure?.let { Result.failure(it) } ?: Result.success(Unit)
    }

    override fun get(url: String): Result<String> = error("unused")
}

internal class FakeDevice(override val platformName: String = "Android") : DeviceInfo {
    override val model = "Pixel Test"
    override val appBuild = "42"
    override val locale = "en-US"
    override val isTablet = false
    override fun freeStorageBytes() = 5L * 1024 * 1024 * 1024
    override fun totalMemoryBytes() = 8L * 1024 * 1024 * 1024
}

/** Only name, appVersion, filesDir and cacheDir are used by the report code. */
internal class FakePlatform(override val filesDir: String, override val cacheDir: String, override val name: String = "Android 16") : Platform {
    override val appVersion = "1.2.3"
    override val dateFormatter: DateFormatter get() = error("unused")
    override val nativeBridge: NativeBridge get() = error("unused")
    override val libraryAssets: LibraryAssets get() = error("unused")
    override val backgroundSlicing: BackgroundSlicing get() = error("unused")
    override val octoApp: OctoAppBridge get() = error("unused")
    override val mail: MailCapability get() = error("unused")
    override val upload: HttpUpload get() = error("unused")
    override val deviceInfo: DeviceInfo get() = error("unused")
    override val purchaseStore: de.crysxd.pocketknife.feature.pro.PurchaseStore get() = error("unused")
    override fun importFile(source: String, destination: String) = error("unused")
    override fun copyBundledModel(name: String, destination: String) = error("unused")
}

/** Collects every Napier line (AC16). */
internal class CollectingAntilog : Antilog() {
    val lines = mutableListOf<String>()
    override fun performLog(priority: LogLevel, tag: String?, throwable: Throwable?, message: String?) {
        lines += "$tag: $message ${throwable?.message.orEmpty()}"
    }
}

/** The log file and the zip are written off the main thread: wait (real time) until the sheet stops building. */
internal fun ReportSheetViewModel.awaitIdle() = kotlinx.coroutines.runBlocking {
    kotlinx.coroutines.withTimeout(10_000) {
        while (state.value.building) kotlinx.coroutines.delay(5)
    }
}
