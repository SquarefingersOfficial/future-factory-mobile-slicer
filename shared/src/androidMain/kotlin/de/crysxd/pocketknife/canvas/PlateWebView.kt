package de.crysxd.pocketknife.canvas

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.net.Uri
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import androidx.webkit.WebViewAssetLoader
import io.github.aakira.napier.Napier
import java.io.File

/**
 * Hosts the three.js plate canvas (web/dist bundled as assets/web). Created by the Compose UI, driven by
 * [CanvasState] from the view model; events go back through [onEvent] on the main thread.
 *
 * URLs (one origin, so fetch() needs no CORS):
 *   https://appassets.androidplatform.net/assets/web/…  bundled page
 *   https://appassets.androidplatform.net/files/…       Context.filesDir
 *   https://appassets.androidplatform.net/cache/…       Context.cacheDir
 */
@SuppressLint("SetJavaScriptEnabled")
class PlateWebView(
    context: Context,
    private val onEvent: (CanvasEvent) -> Unit,
) {
    private val filesDir = context.filesDir
    private val cacheDir = context.cacheDir
    private var ready = false
    private var pending: CanvasState? = null
    private var rendered: CanvasState? = null
    private var thumbnailsSent: Int? = null
    private var flushScheduled = false
    private var destroyed = false
    private var viewDestroyed = false
    private val hullSync = HullSync()
    private val paintSync = PaintRenderSync()
    private val consoleLog = CanvasLog()

    private val assetLoader = WebViewAssetLoader.Builder()
        .setDomain(HOST)
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .addPathHandler("/files/", DirectoryPathHandler(filesDir))
        .addPathHandler("/cache/", DirectoryPathHandler(cacheDir))
        .addPathHandler("/paint/") { path -> PaintBlobs.take(path.toIntOrNull() ?: -1)?.let { WebResourceResponse("application/octet-stream", null, java.io.ByteArrayInputStream(it)) } }
        .build()

    val view: WebView = WebView(context).apply {
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) WebView.setWebContentsDebuggingEnabled(true)
        // AndroidView defaults to WRAP_CONTENT, which leaves WebView blank
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        setBackgroundColor(Color.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = WebView.OVER_SCROLL_NEVER
        addJavascriptInterface(
            object {
                @JavascriptInterface
                fun postMessage(message: String) {
                    // Brush steps go straight to the paint engine on this (binder) thread: no main thread hop on the way in.
                    if (PaintFastPath.offer(message)) return
                    post { handle(message) }
                }
            },
            "PocketKnifeAndroid",
        )
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                assetLoader.shouldInterceptRequest(request.url).also {
                    if (it == null && !request.isFavicon()) Napier.w(tag = TAG, message = "Canvas request not served: ${request.url.path}")
                }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isFavicon()) return
                Napier.w(tag = TAG, message = "Canvas load error ${error.errorCode} for ${request.url.path} (main frame=${request.isForMainFrame}): ${error.description}")
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                Napier.e(tag = TAG, message = "Canvas render process gone (crashed=${detail.didCrash()})")
                return false
            }
        }
        PaintFastPath.pageSink = { script -> post { if (!destroyed && ready) evaluateJavascript(script, null) } }
        Napier.i(tag = TAG, message = "Canvas WebView created (smooth edges: ${CanvasOptions.smoothEdges})")
        // The page reads its options from the URL once, so they are fixed for the life of this WebView.
        loadUrl("https://$HOST/assets/web/index.html${CanvasOptions.query()}")
    }

    /** One scene push per main-loop turn with the latest state (several state changes per tap; same as the iOS host). */
    fun render(state: CanvasState) {
        if (destroyed) return
        pending = state
        if (flushScheduled) return
        flushScheduled = true
        view.post {
            flushScheduled = false
            flush()
        }
    }

    /** Requests a PNG of the current view; arrives as [CanvasEvent.Snapshot]. */
    fun snapshot() {
        flush() // a scene push still waiting for the next turn goes first, so the thumbnail shows the latest plate
        if (ready) view.evaluateJavascript(PlateScript.SNAPSHOT, null)
    }

    /**
     * Gives the WebGL context back first ([PlateScript.TEARDOWN]), then destroys the WebView once that ran (or after
     * [TEARDOWN_TIMEOUT_MS] if the page does not answer). Destroying right away left the GPU teardown of a context with millions
     * of toolpath vertices to the driver while the next WebView set up its own: crash POCKETKNIFE-ANDROID-4 on Adreno.
     */
    fun destroy() {
        if (destroyed) return
        destroyed = true
        ready = false
        pending = null
        PaintFastPath.pageSink = null
        val finish = Runnable { finishDestroy(teardownDone = false) }
        view.postDelayed(finish, TEARDOWN_TIMEOUT_MS)
        view.evaluateJavascript(PlateScript.TEARDOWN) {
            view.removeCallbacks(finish)
            finishDestroy(teardownDone = true)
        }
    }

    private fun finishDestroy(teardownDone: Boolean) {
        if (viewDestroyed) return
        viewDestroyed = true
        view.stopLoading()
        view.loadUrl("about:blank")
        view.destroy()
        Napier.i(tag = TAG, message = "Canvas WebView destroyed (GPU teardown ${if (teardownDone) "done" else "timed out"})")
    }

    private fun handle(message: String) {
        if (consoleLog.handle(message)) return
        if (destroyed) return
        val event = PlateScript.parseEvent(message) ?: return
        if (event == CanvasEvent.Ready) {
            Napier.i(tag = TAG, message = "Canvas page ready")
            ready = true
            rendered = null
            hullSync.reset()
            paintSync.reset()
            flush()
        }
        onEvent(event)
    }

    private fun flush() {
        val full = pending ?: return
        if (!ready) return
        // Engine renders go to the page once and in order, outside the scene (it would carry them again on every change).
        for (script in paintSync.pending(full)) view.evaluateJavascript(script, null)
        val state = full.copy(paintRenders = emptyList())
        if (state == rendered) return
        val previous = rendered
        rendered = state
        if (previous != null && isSelectionOnlyChange(previous = previous, next = state)) {
            view.evaluateJavascript(PlateScript.setSelection(state), null)
            return
        }
        for (script in hullSync.pending(state = state, fileUrl = ::fileUrl)) view.evaluateJavascript(script, null)
        view.evaluateJavascript(PlateScript.setScene(state, ::fileUrl), null)
        // G-code thumbnails (gcode-thumbnails.md AC4): after the scene, so they show the plate of this state
        state.thumbnailRequest?.takeIf { it.id != thumbnailsSent }?.let {
            thumbnailsSent = it.id
            view.evaluateJavascript(PlateScript.thumbnails(it), null)
        }
    }

    private fun WebResourceRequest.isFavicon() = url.path == "/favicon.ico"

    private fun fileUrl(path: String): String {
        val (prefix, root) = when {
            path.startsWith(filesDir.absolutePath + "/") -> "files" to filesDir.absolutePath
            path.startsWith(cacheDir.absolutePath + "/") -> "cache" to cacheDir.absolutePath
            else -> error("Canvas can only show app files: $path")
        }
        return "https://$HOST/$prefix" + Uri.encode(path.removePrefix(root), "/")
    }

    /** Serves files below [root]; WebViewAssetLoader's InternalStoragePathHandler rejects cacheDir itself. */
    private class DirectoryPathHandler(private val root: File) : WebViewAssetLoader.PathHandler {
        private val canonicalRoot = root.canonicalPath + File.separator

        override fun handle(path: String): WebResourceResponse? {
            val file = File(root, path)
            if (!file.canonicalPath.startsWith(canonicalRoot) || !file.isFile) return null
            val mimeType = if (file.extension.lowercase() == "gcode") "text/plain" else "application/octet-stream"
            return WebResourceResponse(mimeType, null, file.inputStream())
        }
    }

    private companion object {
        const val TAG = "PlateWebView"
        const val HOST = "appassets.androidplatform.net"
        const val TEARDOWN_TIMEOUT_MS = 500L
    }
}
