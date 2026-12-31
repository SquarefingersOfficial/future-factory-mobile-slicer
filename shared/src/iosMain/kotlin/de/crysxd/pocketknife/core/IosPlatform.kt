package de.crysxd.pocketknife.core

import de.crysxd.pocketknife.AppGraph
import kotlinx.coroutines.launch
import de.crysxd.pocketknife.background.BackgroundSlicing
import de.crysxd.pocketknife.background.IosBackgroundSlicing
import de.crysxd.pocketknife.engine.IosNativeBridge
import de.crysxd.pocketknife.engine.NativeBridge
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import de.crysxd.pocketknife.core.runDebugCommands
import de.crysxd.pocketknife.profiles.runEngineDeviceCheck
import de.crysxd.pocketknife.profiles.runLibraryDeviceCheck
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import platform.Foundation.localTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSError
import platform.Foundation.NSFileCoordinator
import platform.Foundation.NSFileCoordinatorReadingWithoutChanges
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIDevice

class IosPlatform(override val purchaseStore: de.crysxd.pocketknife.feature.pro.PurchaseStore) : Platform {
    override val name: String = "${UIDevice.currentDevice.systemName} ${UIDevice.currentDevice.systemVersion}"
    override val appVersion: String = (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String).orEmpty().ifEmpty { "1.0" }
    override val filesDir: String = directory(NSApplicationSupportDirectory)
    override val cacheDir: String = directory(NSCachesDirectory)
    override val dateFormatter: DateFormatter = IosDateFormatter()
    override val nativeBridge: NativeBridge by lazy { IosNativeBridge() }
    override val libraryAssets: de.crysxd.pocketknife.profiles.library.LibraryAssets by lazy { IosLibraryAssets() }
    override val backgroundSlicing: BackgroundSlicing by lazy { IosBackgroundSlicing() }
    override val octoApp: de.crysxd.pocketknife.feature.print.OctoAppBridge by lazy { de.crysxd.pocketknife.feature.print.IosOctoApp() }

    override val mail: MailCapability by lazy { IosMailCapability() }
    override val upload: HttpUpload by lazy { IosHttpUpload() }
    override val deviceInfo: DeviceInfo by lazy { IosDeviceInfo() }

    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    override fun importFile(source: String, destination: String) {
        val url = if (source.startsWith("/")) NSURL.fileURLWithPath(source) else NSURL(string = source)
        // Files from the document picker are security scoped.
        val scoped = url.startAccessingSecurityScopedResource()
        try {
            val manager = NSFileManager.defaultManager
            manager.removeItemAtPath(destination, error = null)
            // A coordinated read makes file providers (SMB shares, third-party apps, iCloud) materialize the file first;
            // a plain copy of their placeholder fails.
            var copyError: String? = null
            memScoped {
                val coordinationError = alloc<ObjCObjectVar<NSError?>>()
                NSFileCoordinator(filePresenter = null).coordinateReadingItemAtURL(
                    url = url,
                    options = NSFileCoordinatorReadingWithoutChanges,
                    error = coordinationError.ptr,
                ) { readUrl ->
                    memScoped {
                        val error = alloc<ObjCObjectVar<NSError?>>()
                        val ok = readUrl != null && manager.copyItemAtURL(readUrl, toURL = NSURL.fileURLWithPath(destination), error = error.ptr)
                        if (!ok) copyError = "Copy failed: ${error.value?.localizedDescription}"
                    }
                }
                coordinationError.value?.let { copyError = "File coordination failed: ${it.localizedDescription}" }
            }
            copyError?.let { error(it) }
        } finally {
            if (scoped) url.stopAccessingSecurityScopedResource()
        }
    }

    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    override fun copyBundledModel(name: String, destination: String) {
        val manager = NSFileManager.defaultManager
        manager.removeItemAtPath(destination, error = null)
        memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            val ok = manager.copyItemAtPath(NSBundle.mainBundle.resourcePath + "/models/" + name, toPath = destination, error = error.ptr)
            if (!ok) error("Copy of $name failed: ${error.value?.localizedDescription}")
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun directory(type: ULong): String {
        val path = NSSearchPathForDirectoriesInDomains(type, NSUserDomainMask, true).first() as String
        NSFileManager.defaultManager.createDirectoryAtPath(path, withIntermediateDirectories = true, attributes = null, error = null)
        return path
    }
}

class IosDateFormatter : DateFormatter {
    private fun date(epochMs: Long) = NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0)

    override fun localDay(epochMs: Long): Long {
        // Days since the epoch in the device time zone: consecutive local days differ by 1.
        val offset = platform.Foundation.NSTimeZone.localTimeZone.secondsFromGMTForDate(date(epochMs))
        return (epochMs / 1000 + offset).floorDiv(86_400L)
    }

    override fun localYear(epochMs: Long): Int = NSCalendar.currentCalendar.component(NSCalendarUnitYear, fromDate = date(epochMs)).toInt()

    override fun formatTime(epochMs: Long): String = format(epochMs = epochMs, template = "jm")

    override fun formatDate(epochMs: Long, withYear: Boolean): String = format(epochMs = epochMs, template = if (withYear) "dMMMy" else "dMMM")

    private fun format(epochMs: Long, template: String): String {
        val formatter = NSDateFormatter()
        formatter.locale = NSLocale.currentLocale
        formatter.dateFormat = NSDateFormatter.dateFormatFromTemplate(template, options = 0u, locale = NSLocale.currentLocale) ?: template
        return formatter.stringFromDate(date(epochMs))
    }
}

@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
/** Swift entry point: `let graph = IosPlatformKt.createAppGraph(purchaseStore: StoreKitPurchaseStore())`; Swift owns the StoreKit 2 adapter. */
fun createAppGraph(purchaseStore: de.crysxd.pocketknife.feature.pro.PurchaseStore): AppGraph = AppGraph(platform = IosPlatform(purchaseStore = purchaseStore)).also { graph ->
    val debug = platform.Foundation.NSProcessInfo.processInfo.environment["PK_DEBUG"].toString()
    if (kotlin.native.Platform.isDebugBinary && debug.contains("libraryCheck")) runLibraryDeviceCheck(graph)
    if (kotlin.native.Platform.isDebugBinary && debug.contains("engineCheck")) runEngineDeviceCheck(graph)
    if (kotlin.native.Platform.isDebugBinary) de.crysxd.pocketknife.feature.print.applyOctoAppDebug(graph.platform.octoApp, debug)
    if (kotlin.native.Platform.isDebugBinary) graph.applyProDebug(debug)
    // Store review AC5: debug binaries never ask for a review.
    graph.reviewPrompter.debugBuild = kotlin.native.Platform.isDebugBinary
    // Pro (AC3, AC24): store re-check and config refresh at app start; the foreground hook is RootView's scenePhase.
    graph.onAppStarted()
}

/** Swift entry point for the editor ([projectId] null = new project; [onClose] = AppViewModel.onEditorClosed); applies PK_DEBUG commands (see DebugAutomation, debug builds only). */
@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
fun createEditorViewModel(graph: AppGraph, projectId: String?, onClose: () -> Unit, onLoaded: () -> Unit, onOpenSettings: () -> Unit) = graph.editorViewModel(projectId = projectId, onClose = onClose, onLoaded = onLoaded, onOpenSettings = onOpenSettings).also { vm ->
    if (kotlin.native.Platform.isDebugBinary) {
        vm.runDebugCommands(platform.Foundation.NSProcessInfo.processInfo.environment["PK_DEBUG"] as? String)
    }
}

/** Swift entry point for App settings ([onClose] = AppViewModel.onSettingsClosed). */
fun createAppSettingsViewModel(graph: AppGraph, onClose: () -> Unit) = graph.appSettingsViewModel(onClose = onClose)

/** Debug builds (PK_DEBUG `settingsSeed`): a custom printer, filament and print profile so the export / delete rows of App settings can be shown. */
@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
fun debugSeedProfiles(graph: AppGraph) {
    if (!kotlin.native.Platform.isDebugBinary) return
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
        graph.printerRepository.createCustom()
        graph.filamentRepository.createCustom()
        graph.printProfileRepository.createCustom()
    }
}
