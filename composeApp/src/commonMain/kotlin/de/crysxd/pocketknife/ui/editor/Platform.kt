package de.crysxd.pocketknife.ui.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import de.crysxd.pocketknife.canvas.CanvasEvent
import de.crysxd.pocketknife.canvas.CanvasState
import de.crysxd.pocketknife.feature.editor.EditorAction
import de.crysxd.pocketknife.feature.editor.ShareState
import de.crysxd.pocketknife.feature.editor.ShortcutState

/** The three.js plate canvas in a platform WebView (shared PlateWebView). */
@Composable
expect fun PlateCanvas(
    state: CanvasState,
    onEvent: (CanvasEvent) -> Unit,
    modifier: Modifier = Modifier,
)

/** Shows the system STL / 3MF picker while [open]; answers with exactly one callback. */
@Composable
expect fun FilePickerEffect(
    open: Boolean,
    onPicked: (source: String, fileName: String) -> Unit,
    onCancelled: () -> Unit,
    /** Profile import: any file type (the importer rejects what it cannot read) instead of the STL / 3MF types. */
    anyFileType: Boolean = false,
    /** Profile import (AC13): when set, the picker allows several files and answers with this instead of [onPicked]. */
    onPickedMany: ((sources: List<String>, fileNames: List<String>) -> Unit)? = null,
)

/** Shows the system share sheet while [share] is non-null. */
@Composable
expect fun ShareEffect(
    share: ShareState?,
    onDismissed: () -> Unit,
)

/**
 * Store review AC9: while [request], asks the Play In-App Review API for the review card on the current activity once, then answers with
 * [onHandled] (the flag clears). Errors are logged and ignored.
 */
@Composable
expect fun ReviewEffect(request: Boolean, onHandled: () -> Unit)

/** Opens [url] in the browser while non-null; answers with [onOpened] (App settings: GitLab link, license project pages). */
@Composable
expect fun OpenUrlEffect(url: String?, onOpened: () -> Unit)

/**
 * Bug report AC9 / AC10: launches the mail app with recipient, subject, text and the zip (`ACTION_SEND` `message/rfc822`, FileProvider URI), or the
 * system chooser when no mail app resolves, then calls [onLaunched] (the sheet closes).
 */
@Composable
expect fun MailEffect(request: de.crysxd.pocketknife.feature.report.SendRequest.Mail?, onLaunched: () -> Unit)

/** Shows the system notification permission prompt while [request]; answers once (background slicing AC1). */
@Composable
expect fun NotificationPermissionEffect(
    request: Boolean,
    onResult: (granted: Boolean) -> Unit,
)

/** The app icon as an image (notification illustration in the explainer sheet). */
@Composable
expect fun AppIconImage(modifier: Modifier = Modifier)

/** The bundled thumbnail of [model] (add sheet). */
@Composable
expect fun HandyModelImage(model: de.crysxd.pocketknife.feature.models.HandyModel, modifier: Modifier = Modifier)

/** System back (Android back gesture) while [enabled]. */
@Composable
expect fun BackEffect(
    enabled: Boolean,
    onBack: () -> Unit,
)

/** Decodes the project thumbnail at [path] (PNG); null while loading, missing or unreadable. */
@Composable
expect fun rememberThumbnail(path: String?, version: Int = 0): androidx.compose.ui.graphics.ImageBitmap?

/**
 * The editor's keyboard shortcuts (mac spec AC14): while composed, a key whose entry is enabled calls [onShortcut], which answers whether it
 * took the key.
 */
@Composable
expect fun KeyShortcutsEffect(
    shortcuts: List<ShortcutState>,
    onShortcut: (EditorAction) -> Boolean,
)

/** The mouse pointer over a handle that changes a width. */
expect val ResizeWidthPointerIcon: PointerIcon
