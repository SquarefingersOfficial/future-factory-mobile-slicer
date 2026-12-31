package de.crysxd.pocketknife.canvas

import de.crysxd.pocketknife.core.logging.Logging

/**
 * What the next [PlateWebView] is created with (App settings "Smooth edges"). The page reads it once from the URL
 * ([query]) because antialiasing is a WebGL context attribute; a change applies the next time a project is opened. Process-wide on
 * purpose, so the platform WebView hosts need no extra constructor argument: set from the preferences at app start (AppGraph) and by the
 * settings toggle.
 */
object CanvasOptions {
    /** Multisampled edges (default). Off drops the multisampling on screens with a device pixel ratio of 2 or more. */
    var smoothEdges: Boolean = true

    /** `?aa=0&debug=1` for the page URL; empty when smooth edges are on and this is no debug build. */
    fun query(debugBuild: Boolean = Logging.debugBuild): String {
        val params = listOfNotNull("aa=0".takeIf { !smoothEdges }, "debug=1".takeIf { debugBuild })
        return if (params.isEmpty()) "" else "?" + params.joinToString("&")
    }
}
