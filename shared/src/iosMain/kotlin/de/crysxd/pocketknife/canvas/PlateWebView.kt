package de.crysxd.pocketknife.canvas

import io.github.aakira.napier.Napier
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectZero
import platform.Foundation.NSBundle
import platform.Foundation.NSCharacterSet
import platform.Foundation.NSData
import platform.Foundation.create
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.URLPathAllowedCharacterSet
import platform.Foundation.NSSelectorFromString
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.stringByAddingPercentEncodingWithAllowedCharacters
import platform.UIKit.UIColor
import platform.UIKit.UIGestureRecognizer
import platform.UIKit.UIGestureRecognizerDelegateProtocol
import platform.UIKit.UIGestureRecognizerStateBegan
import platform.UIKit.UIGestureRecognizerStateChanged
import platform.UIKit.UIPanGestureRecognizer
import platform.UIKit.UIPinchGestureRecognizer
import platform.UIKit.UIScrollTypeMaskContinuous
import platform.UIKit.UIScrollTypeMaskDiscrete
import platform.UIKit.UIScrollViewContentInsetAdjustmentBehavior
import platform.UIKit.UIView
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKURLSchemeHandlerProtocol
import platform.WebKit.WKURLSchemeTaskProtocol
import platform.WebKit.WKUserContentController
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.darwin.NSObject
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_async
import platform.darwin.dispatch_time
import platform.darwin.dispatch_get_main_queue

/**
 * Hosts the three.js plate canvas (web/dist bundled as "web" folder). Created by SwiftUI's PlateCanvas
 * (UIViewRepresentable), driven by CanvasState from the view model; events go back through [onEvent].
 *
 * URLs share one origin so fetch() needs no CORS:
 *   pk://app/web/…        app bundle "web" folder
 *   pk://app/file/<path>  absolute file path (app container)
 */
@OptIn(ExperimentalForeignApi::class)
class PlateWebView(
    private val onEvent: (CanvasEvent) -> Unit,
) {
    private var ready = false
    private var pending: CanvasState? = null
    private var rendered: CanvasState? = null
    private var thumbnailsSent: Int? = null
    private var flushScheduled = false
    private val hullSync = HullSync()
    private val paintSync = PaintRenderSync()
    private val consoleLog = CanvasLog()
    private val messageHandler = MessageHandler { handle(it) }

    private val webView: WKWebView = run {
        val configuration = WKWebViewConfiguration().apply {
            setURLSchemeHandler(SchemeHandler(), forURLScheme = SCHEME)
            userContentController.addScriptMessageHandler(messageHandler, name = "pk")
        }
        WKWebView(frame = CGRectZero.readValue(), configuration = configuration).apply {
            setOpaque(false)
            backgroundColor = UIColor.clearColor
            scrollView.backgroundColor = UIColor.clearColor
            scrollView.scrollEnabled = false
            scrollView.bounces = false
            // Full-screen canvas: no safe-area insets and no iOS 26 scroll edge effect (blurred band behind the tab bar).
            scrollView.contentInsetAdjustmentBehavior = UIScrollViewContentInsetAdjustmentBehavior.UIScrollViewContentInsetAdjustmentNever
            scrollView.topEdgeEffect.hidden = true
            scrollView.bottomEdgeEffect.hidden = true
            scrollView.leftEdgeEffect.hidden = true
            scrollView.rightEdgeEffect.hidden = true
            setInspectable(true)
            // The page reads its options from the URL once, so they are fixed for the life of this WebView.
            loadRequest(NSURLRequest(uRL = NSURL(string = "$ORIGIN/web/index.html${CanvasOptions.query()}")))
            Napier.i(tag = TAG, message = "Canvas WebView created (smooth edges: ${CanvasOptions.smoothEdges})")
        }
    }

    init {
        PaintFastPath.pageSink = { script ->
            dispatch_async(dispatch_get_main_queue()) { if (ready) webView.evaluateJavaScript(script, completionHandler = null) }
        }
    }

    /** Kept here: gesture recognizers hold their target and delegate weakly. */
    private val scrollGestures = ScrollAndPinchGestures(host = webView) { script -> if (ready) webView.evaluateJavaScript(script, completionHandler = null) }

    val view: UIView get() = webView

    /**
     * One scene push per main-loop turn with the latest state: a tap changes the state several times in a row (undo flag, plate,
     * animation), the canvas only needs the last one (less work per tap, no frame without the animation).
     */
    fun render(state: CanvasState) {
        pending = state
        debugStroke(state)
        if (flushScheduled) return
        flushScheduled = true
        dispatch_async(dispatch_get_main_queue()) {
            flushScheduled = false
            flush()
        }
    }

    /** Requests a PNG of the current view; arrives as [CanvasEvent.Snapshot]. */
    fun snapshot() {
        flush() // a scene push still waiting for the next turn goes first, so the thumbnail shows the latest plate
        if (ready) webView.evaluateJavaScript(PlateScript.SNAPSHOT, completionHandler = null)
    }

    /** Gives the WebGL context back ([PlateScript.TEARDOWN], same as Android) and breaks the WKUserContentController → handler
     *  retain cycle. Call when the view goes away. */
    fun destroy() {
        Napier.i(tag = TAG, message = "Canvas WebView destroyed")
        PaintFastPath.pageSink = null
        ready = false
        webView.evaluateJavaScript(PlateScript.TEARDOWN, completionHandler = null)
        webView.configuration.userContentController.removeScriptMessageHandlerForName("pk")
    }

    @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
    private fun handle(message: String) {
        if (PaintFastPath.offer(message)) return // a brush step goes straight to the paint engine
        if (consoleLog.handle(message)) return
        val event = PlateScript.parseEvent(message) ?: return
        if (event == CanvasEvent.Ready) {
            Napier.i(tag = TAG, message = "Canvas page ready")
            ready = true
            rendered = null
            hullSync.reset()
            paintSync.reset()
            flush()
            debugConsoleCheck()
            if (kotlin.native.Platform.isDebugBinary) NSProcessInfo.processInfo.environment["PK_PAGE_JS"]?.toString()?.let { webView.evaluateJavaScript(it, completionHandler = null) }
        }
        onEvent(event)
    }

    private var debugStroked = false

    /**
     * Debug binary + env `PK_PAINT_STROKE` (a JSON array of [x, y] CSS points, e.g. `[[150,300],[200,320]]`): paints one stroke once the paint workspace is
     * ready (the simulator has no touch injection; Android uses devtools `pk.paintDebug.stroke`).
     */
    @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
    private fun debugStroke(state: CanvasState) {
        if (debugStroked || !kotlin.native.Platform.isDebugBinary || state.paint?.ready != true) return
        NSProcessInfo.processInfo.environment["PK_PAINT_JS"]?.toString()?.let { js ->
            debugStroked = true
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW, 2_500_000_000L), dispatch_get_main_queue()) { webView.evaluateJavaScript(js, completionHandler = null) }
            return
        }
        val points = NSProcessInfo.processInfo.environment["PK_PAINT_STROKE"]?.toString() ?: return
        debugStroked = true
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, 2_500_000_000L), dispatch_get_main_queue()) {
            webView.evaluateJavaScript("window.pk.paintDebug.stroke($points)", completionHandler = null)
        }
    }

    /** Debug binary + env `PK_DEBUG` containing `canvasLog`: throws JS errors / warns once so the `Canvas` log path can be checked (no devtools on the simulator). */
    @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
    private fun debugConsoleCheck() {
        if (!kotlin.native.Platform.isDebugBinary) return
        if (NSProcessInfo.processInfo.environment["PK_DEBUG"]?.toString()?.contains("canvasLog") != true) return
        webView.evaluateJavaScript(
            "console.warn('canvas warn test'); setTimeout(() => { throw new Error('canvas boom') }, 0); " +
                "Promise.reject(new Error('canvas rejection')); setTimeout(() => { for (let i = 0; i < 200; i++) console.error('flood ' + i) }, 300)",
            completionHandler = null,
        )
    }

    private fun flush() {
        val full = pending ?: return
        if (!ready) return
        // Engine renders go to the page once and in order, outside the scene (it would carry them again on every change).
        val timed = full.paint?.ready == false || full.paintRenders.any { it.data.length > 100_000 }
        val flushStart = kotlin.time.TimeSource.Monotonic.markNow()
        for (script in paintSync.pending(full)) {
            if (timed) Napier.i(tag = TAG, message = "PK_TIMING paintPhase host paintApply script ${script.length} chars at=${kotlin.time.Clock.System.now().toEpochMilliseconds() % 100000}")
            webView.evaluateJavaScript(script, completionHandler = null)
        }
        val state = full.copy(paintRenders = emptyList())
        if (state == rendered) return
        val previous = rendered
        rendered = state
        if (previous != null && isSelectionOnlyChange(previous = previous, next = state)) {
            webView.evaluateJavaScript(PlateScript.setSelection(state), completionHandler = null)
            return
        }
        for (script in hullSync.pending(state = state, fileUrl = ::fileUrl)) webView.evaluateJavaScript(script, completionHandler = null)
        val scene = PlateScript.setScene(state, ::fileUrl)
        if (flushStart.elapsedNow().inWholeMilliseconds > 8) Napier.i(tag = TAG, message = "PK_TIMING hostFlush ${flushStart.elapsedNow().inWholeMilliseconds} ms (scene ${scene.length} chars, paint=${state.paint != null})")
        if (timed) Napier.i(tag = TAG, message = "PK_TIMING paintPhase host setScene ready=${state.paint?.ready} ${scene.length} chars, built in ${flushStart.elapsedNow().inWholeMilliseconds} ms at=${kotlin.time.Clock.System.now().toEpochMilliseconds() % 100000}")
        webView.evaluateJavaScript(scene, completionHandler = null)
        // G-code thumbnails (gcode-thumbnails.md AC4): after the scene, so they show the plate of this state
        state.thumbnailRequest?.takeIf { it.id != thumbnailsSent }?.let {
            thumbnailsSent = it.id
            webView.evaluateJavaScript(PlateScript.thumbnails(it), completionHandler = null)
        }
    }

    @Suppress("CAST_NEVER_SUCCEEDS")
    private fun fileUrl(path: String): String {
        val encoded = (path as NSString).stringByAddingPercentEncodingWithAllowedCharacters(NSCharacterSet.URLPathAllowedCharacterSet) ?: path
        return "$ORIGIN/file$encoded"
    }

    private class MessageHandler(
        private val onMessage: (String) -> Unit,
    ) : NSObject(), WKScriptMessageHandlerProtocol {
        override fun userContentController(userContentController: WKUserContentController, didReceiveScriptMessage: WKScriptMessage) {
            (didReceiveScriptMessage.body as? String)?.let(onMessage)
        }
    }

    /**
     * Mouse wheel, trackpad scroll and trackpad pinch (mac spec AC3, AC6): with the web view's own scrolling off, WebKit hands none of
     * them to the page. A wheel scrolls in steps and zooms; a trackpad scrolls continuously and moves the view. Fingers on the screen
     * never get here, the page handles those itself.
     */
    @OptIn(BetaInteropApi::class)
    private class ScrollAndPinchGestures(
        private val host: UIView,
        private val run: (String) -> Unit,
    ) : NSObject(), UIGestureRecognizerDelegateProtocol {

        /** Values at the last step. The recognizers' own values are never reset: on a Mac a pinch keeps its scale, whatever is written to it. */
        private var lastWheelY = 0.0
        private var lastPanX = 0.0
        private var lastPanY = 0.0
        private var lastScale = 1.0
        private var pinching = false

        init {
            val wheel = UIPanGestureRecognizer(target = this, action = NSSelectorFromString("onWheel:")).apply {
                allowedScrollTypesMask = UIScrollTypeMaskDiscrete
                allowedTouchTypes = emptyList<Any>()
                delegate = this@ScrollAndPinchGestures
            }
            val scroll = UIPanGestureRecognizer(target = this, action = NSSelectorFromString("onScroll:")).apply {
                allowedScrollTypesMask = UIScrollTypeMaskContinuous
                allowedTouchTypes = emptyList<Any>()
                delegate = this@ScrollAndPinchGestures
            }
            val pinch = UIPinchGestureRecognizer(target = this, action = NSSelectorFromString("onPinch:")).apply {
                allowedTouchTypes = emptyList<Any>()
                delegate = this@ScrollAndPinchGestures
            }
            host.addGestureRecognizer(wheel)
            host.addGestureRecognizer(scroll)
            host.addGestureRecognizer(pinch)
        }

        @ObjCAction
        fun onWheel(gesture: UIPanGestureRecognizer) {
            if (gesture.state == UIGestureRecognizerStateBegan) lastWheelY = 0.0
            else if (gesture.state != UIGestureRecognizerStateChanged) return
            val total = gesture.translationInView(host).useContents { y }
            val dy = total - lastWheelY
            lastWheelY = total
            gesture.locationInView(host).useContents { run(PlateScript.wheeled(deltaY = -dy, x = x, y = y)) }
        }

        @ObjCAction
        fun onScroll(gesture: UIPanGestureRecognizer) {
            if (gesture.state == UIGestureRecognizerStateBegan) {
                lastPanX = 0.0
                lastPanY = 0.0
            } else if (gesture.state != UIGestureRecognizerStateChanged) {
                return
            }
            val (totalX, totalY) = gesture.translationInView(host).useContents { x to y }
            val dx = totalX - lastPanX
            val dy = totalY - lastPanY
            lastPanX = totalX
            lastPanY = totalY
            // While two fingers pinch, their drift does not move the view; measured on all the same, so nothing jumps afterwards.
            if (pinching) return
            gesture.locationInView(host).useContents { run(PlateScript.panned(dx = dx, dy = dy, x = x, y = y)) }
        }

        @ObjCAction
        fun onPinch(gesture: UIPinchGestureRecognizer) {
            pinching = gesture.state == UIGestureRecognizerStateBegan || gesture.state == UIGestureRecognizerStateChanged
            if (gesture.state == UIGestureRecognizerStateBegan) lastScale = 1.0
            else if (gesture.state != UIGestureRecognizerStateChanged) return
            val total = gesture.scale
            if (total <= 0.0) return
            val factor = total / lastScale
            lastScale = total
            gesture.locationInView(host).useContents { run(PlateScript.pinched(factor = factor, x = x, y = y)) }
        }

        @ObjCSignatureOverride
        override fun gestureRecognizer(gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWithGestureRecognizer: UIGestureRecognizer): Boolean = true
    }

    private class SchemeHandler : NSObject(), WKURLSchemeHandlerProtocol {

        @ObjCSignatureOverride
        override fun webView(webView: WKWebView, startURLSchemeTask: WKURLSchemeTaskProtocol) {
            val url = startURLSchemeTask.request.URL
            val path = url?.path.orEmpty()
            val filePath = when {
                path.startsWith("/web/") -> NSBundle.mainBundle.resourcePath + path
                path.startsWith("/file/") -> path.removePrefix("/file")
                else -> null
            }
            val blob = if (path.startsWith("/paint/")) PaintBlobs.take(path.removePrefix("/paint/").toIntOrNull() ?: -1) else null
            val data = if (blob != null) blob.usePinned { NSData.create(bytes = it.addressOf(0), length = blob.size.toULong()) } else filePath?.let { NSData.dataWithContentsOfFile(it) }
            if (url == null || data == null) {
                Napier.w(tag = TAG, message = "Canvas request not served: $path")
                startURLSchemeTask.didFailWithError(NSError(domain = "PocketKnife", code = 404, userInfo = null))
                return
            }
            val response = NSHTTPURLResponse(
                uRL = url,
                statusCode = 200,
                HTTPVersion = "HTTP/1.1",
                headerFields = mapOf<Any?, Any?>(
                    "Content-Type" to mimeType(path),
                    "Content-Length" to data.length.toString(),
                ),
            )
            startURLSchemeTask.didReceiveResponse(response)
            startURLSchemeTask.didReceiveData(data)
            startURLSchemeTask.didFinish()
        }

        @ObjCSignatureOverride
        override fun webView(webView: WKWebView, stopURLSchemeTask: WKURLSchemeTaskProtocol) = Unit

        private fun mimeType(path: String) = when (path.substringAfterLast('.').lowercase()) {
            "html" -> "text/html"
            "js" -> "text/javascript"
            "css" -> "text/css"
            "json" -> "application/json"
            "gcode" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    private companion object {
        const val TAG = "PlateWebView"
        const val SCHEME = "pk"
        const val ORIGIN = "$SCHEME://app"
    }
}
