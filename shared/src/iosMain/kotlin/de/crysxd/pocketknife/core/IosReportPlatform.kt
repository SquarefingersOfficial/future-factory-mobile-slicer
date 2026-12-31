package de.crysxd.pocketknife.core

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.Foundation.NSBundle
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSystemFreeSize
import platform.Foundation.NSHTTPCookieAcceptPolicy
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setHTTPShouldHandleCookies
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSLocale
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSNumber
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSError
import platform.Foundation.setHTTPMethod
import platform.Foundation.uploadTaskWithRequest
import platform.Foundation.localeIdentifier
import platform.Foundation.setValue
import platform.Foundation.preferredLanguages
import platform.Foundation.currentLocale
import platform.MessageUI.MFMailComposeViewController
import platform.UIKit.UIDevice
import platform.UIKit.UIUserInterfaceIdiomPad
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.posix.uname
import platform.posix.utsname

/** `MFMailComposeViewController.canSendMail()`; without an account the report goes through the upload and `mailto:` (AC12). */
class IosMailCapability : MailCapability {
    override fun canSendMail(): Boolean = MFMailComposeViewController.canSendMail()

    override val uploadWhenNoMail: Boolean = true
}

/** One POST with `NSURLSession`, waiting for the answer (AC12). Blocking, call from IO. */
class IosHttpUpload : HttpUpload {
    @OptIn(ExperimentalForeignApi::class)
    override fun post(url: String, file: String): Result<Unit> = runCatching {
        val target = NSURL(string = url)
        val request = NSMutableURLRequest(uRL = target)
        request.setHTTPMethod("POST")
        request.setValue("application/zip", forHTTPHeaderField = "Content-Type")
        val configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration
        configuration.timeoutIntervalForRequest = 60.0
        val session = NSURLSession.sessionWithConfiguration(configuration)
        val done = dispatch_semaphore_create(0)
        var failure: String? = null
        val task = session.uploadTaskWithRequest(request, fromFile = NSURL.fileURLWithPath(file)) { _, response, error ->
            val code = (response as? NSHTTPURLResponse)?.statusCode?.toInt()
            failure = when {
                error != null -> error.localizedDescription
                code == null || code !in 200..299 -> "upload answered HTTP $code"
                else -> null
            }
            dispatch_semaphore_signal(done)
        }
        task.resume()
        dispatch_semaphore_wait(done, DISPATCH_TIME_FOREVER)
        session.finishTasksAndInvalidate()
        failure?.let { error(it) }
    }

    /** Plain GET (Pro app config, AC24): ephemeral session (no cookie storage, no cache), generic user agent. Blocking, call from IO. */
    override fun get(url: String): Result<String> = runCatching {
        val request = NSMutableURLRequest(uRL = NSURL(string = url))
        request.setHTTPMethod("GET")
        request.setHTTPShouldHandleCookies(false)
        request.setValue("PocketKnife", forHTTPHeaderField = "User-Agent")
        // URLSession adds the device language by default; the config request carries nothing about the user (privacy page). An empty value is sent as is.
        request.setValue("", forHTTPHeaderField = "Accept-Language")
        val configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration
        configuration.timeoutIntervalForRequest = 20.0
        configuration.HTTPShouldSetCookies = false
        configuration.HTTPCookieAcceptPolicy = NSHTTPCookieAcceptPolicy.NSHTTPCookieAcceptPolicyNever
        val session = NSURLSession.sessionWithConfiguration(configuration)
        val done = dispatch_semaphore_create(0)
        var failure: String? = null
        var body: String? = null
        val task = session.dataTaskWithRequest(request) { data, response, error ->
            val code = (response as? NSHTTPURLResponse)?.statusCode?.toInt()
            when {
                error != null -> failure = error.localizedDescription
                code == null || code !in 200..299 -> failure = "GET answered HTTP $code"
                else -> body = data?.let { NSString.create(data = it, encoding = NSUTF8StringEncoding)?.toString() }
            }
            dispatch_semaphore_signal(done)
        }
        task.resume()
        dispatch_semaphore_wait(done, DISPATCH_TIME_FOREVER)
        session.finishTasksAndInvalidate()
        failure?.let { error(it) }
        body ?: error("GET answered no text")
    }
}

@OptIn(ExperimentalForeignApi::class)
class IosDeviceInfo : DeviceInfo {
    override val platformName = "iOS"

    override val model: String = run {
        // The simulator reports the host's arch; its model id is in the environment.
        (NSProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"] as? String)?.let { return@run "$it (simulator)" }
        memScoped {
            val info = alloc<utsname>()
            uname(info.ptr)
            info.machine.toKString()
        }.ifBlank { UIDevice.currentDevice.model }
    }

    override val appBuild: String = (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion") as? String).orEmpty().ifEmpty { "1" }

    override val locale: String get() = (NSLocale.preferredLanguages.firstOrNull() as? String) ?: NSLocale.currentLocale.localeIdentifier

    override val isTablet: Boolean get() = UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPad

    override fun freeStorageBytes(): Long =
        (NSFileManager.defaultManager.attributesOfFileSystemForPath(NSHomeDirectory(), error = null)?.get(NSFileSystemFreeSize) as? NSNumber)?.longLongValue ?: -1L

    override fun totalMemoryBytes(): Long = NSProcessInfo.processInfo.physicalMemory.toLong()
}
