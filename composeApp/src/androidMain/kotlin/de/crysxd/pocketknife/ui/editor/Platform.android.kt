package de.crysxd.pocketknife.ui.editor

import androidx.compose.ui.input.pointer.PointerIcon
import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import de.crysxd.pocketknife.canvas.CanvasEvent
import de.crysxd.pocketknife.canvas.CanvasState
import de.crysxd.pocketknife.canvas.PlateWebView
import de.crysxd.pocketknife.feature.editor.ShareState
import com.google.android.play.core.review.ReviewManagerFactory
import io.github.aakira.napier.Napier
import java.io.File

@Composable
actual fun PlateCanvas(
    state: CanvasState,
    onEvent: (CanvasEvent) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val currentOnEvent by rememberUpdatedState(onEvent)
    val plate = remember { PlateWebView(context = context, onEvent = { currentOnEvent(it) }) }
    AndroidView(factory = { plate.view }, modifier = modifier)
    LaunchedEffect(state) { plate.render(state) }
    // Project thumbnails (AC20): the Kotlin side bumps the counter, the canvas answers with CanvasEvent.Snapshot.
    LaunchedEffect(state.snapshotRequest) { if (state.snapshotRequest > 0) plate.snapshot() }
    DisposableEffect(plate) { onDispose { plate.destroy() } }
}

// STL has no reliable MIME type on Android; providers report any of these.
private val stlMimeTypes = arrayOf(
    "model/stl",
    "model/x.stl-binary",
    "model/x.stl-ascii",
    "application/sla",
    "application/vnd.ms-pki.stl",
    "application/octet-stream",
    // 3MF
    "model/3mf",
    "application/vnd.ms-package.3dmanufacturing-3dmodel+xml",
    // ZIP of models (add-model AC8)
    "application/zip",
    "application/x-zip-compressed",
)

@Composable
actual fun FilePickerEffect(
    open: Boolean,
    onPicked: (source: String, fileName: String) -> Unit,
    onCancelled: () -> Unit,
    anyFileType: Boolean,
    onPickedMany: ((sources: List<String>, fileNames: List<String>) -> Unit)?,
) {
    val context = LocalContext.current
    fun nameOf(uri: Uri): String = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    } ?: uri.lastPathSegment ?: "model.stl"
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        Napier.i(tag = "FilePicker", message = if (uri == null) "File picker cancelled" else "File picked: ${nameOf(uri)}")
        if (uri == null) onCancelled() else onPicked(uri.toString(), nameOf(uri))
    }
    val multiLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        Napier.i(tag = "FilePicker", message = if (uris.isEmpty()) "File picker cancelled" else "${uris.size} files picked")
        if (uris.isEmpty()) onCancelled() else onPickedMany?.invoke(uris.map { it.toString() }, uris.map { nameOf(it) })
    }
    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        if (onPickedMany != null) multiLauncher.launch(arrayOf("*/*")) else launcher.launch(if (anyFileType) arrayOf("*/*") else stlMimeTypes)
    }
}

@Composable
actual fun ShareEffect(
    share: ShareState?,
    onDismissed: () -> Unit,
) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        Napier.i(tag = "ShareSheet", message = "Share sheet closed")
        onDismissed()
    }
    LaunchedEffect(share) {
        share ?: return@LaunchedEffect
        Napier.i(tag = "ShareSheet", message = "Share sheet opened (${share.mimeType})")
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", File(share.path))
        val send = Intent(Intent.ACTION_SEND)
            .setType(share.mimeType)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        launcher.launch(Intent.createChooser(send, share.fileName))
    }
}

@Composable
actual fun MailEffect(request: de.crysxd.pocketknife.feature.report.SendRequest.Mail?, onLaunched: () -> Unit) {
    val context = LocalContext.current
    val currentLaunched by rememberUpdatedState(onLaunched)
    LaunchedEffect(request?.id) {
        request ?: return@LaunchedEffect
        val send = Intent(Intent.ACTION_SEND)
            .setType("message/rfc822")
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(request.to))
            .putExtra(Intent.EXTRA_SUBJECT, request.subject)
            .putExtra(Intent.EXTRA_TEXT, request.body)
        request.zipPath?.let { path ->
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", File(path))
            send.putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val resolves = runCatching { context.packageManager.queryIntentActivities(send, 0).isNotEmpty() }.getOrDefault(false)
        Napier.i(tag = "BugReport", message = if (resolves) "Launching the mail app" else "No mail app resolves, launching the chooser")
        val intent = if (resolves) send else Intent.createChooser(send, request.subject)
        runCatching { context.startActivity(intent) }.onFailure { Napier.w(tag = "BugReport", message = "Launching the mail intent failed", throwable = it) }
        currentLaunched()
    }
}

@Composable
actual fun NotificationPermissionEffect(
    request: Boolean,
    onResult: (granted: Boolean) -> Unit,
) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Napier.i(tag = "NotificationPermission", message = "Notification permission ${if (granted) "granted" else "denied"}")
        onResult(granted)
    }
    LaunchedEffect(request) {
        if (!request) return@LaunchedEffect
        // Kotlin only requests on Android 13+ (canRequestNotificationPermission); answer anyway to never block a slice.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onResult(true)
        }
    }
}

@Composable
actual fun BackEffect(
    enabled: Boolean,
    onBack: () -> Unit,
) {
    androidx.activity.compose.BackHandler(enabled = enabled, onBack = onBack)
}

@Composable
actual fun AppIconImage(modifier: Modifier) {
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(de.crysxd.pocketknife.R.drawable.notification_app_icon),
        contentDescription = null,
        modifier = modifier,
    )
}

@Composable
actual fun HandyModelImage(model: de.crysxd.pocketknife.feature.models.HandyModel, modifier: Modifier) {
    val resource = when (model) {
        de.crysxd.pocketknife.feature.models.HandyModel.Benchy -> de.crysxd.pocketknife.R.drawable.handy_benchy
        de.crysxd.pocketknife.feature.models.HandyModel.VoronCube -> de.crysxd.pocketknife.R.drawable.handy_voron_cube
        de.crysxd.pocketknife.feature.models.HandyModel.FdmTest -> de.crysxd.pocketknife.R.drawable.handy_fdm_test
        de.crysxd.pocketknife.feature.models.HandyModel.OrcaCube -> de.crysxd.pocketknife.R.drawable.handy_orca_cube
        de.crysxd.pocketknife.feature.models.HandyModel.ToleranceTest -> de.crysxd.pocketknife.R.drawable.handy_tolerance_test
        de.crysxd.pocketknife.feature.models.HandyModel.StringHell -> de.crysxd.pocketknife.R.drawable.handy_string_hell
        de.crysxd.pocketknife.feature.models.HandyModel.Cube -> de.crysxd.pocketknife.R.drawable.handy_cube
        de.crysxd.pocketknife.feature.models.HandyModel.Cylinder -> de.crysxd.pocketknife.R.drawable.handy_cylinder
        de.crysxd.pocketknife.feature.models.HandyModel.Cone -> de.crysxd.pocketknife.R.drawable.handy_cone
        de.crysxd.pocketknife.feature.models.HandyModel.Disc -> de.crysxd.pocketknife.R.drawable.handy_disc
        de.crysxd.pocketknife.feature.models.HandyModel.Torus -> de.crysxd.pocketknife.R.drawable.handy_torus
    }
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(resource),
        contentDescription = null,
        modifier = modifier,
    )
}

@Composable
actual fun rememberThumbnail(path: String?, version: Int): androidx.compose.ui.graphics.ImageBitmap? {
    // Keyed on the version too: the thumbnail file is rewritten under the same path.
    val bitmap by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, path, version) {
        value = path?.let { p ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { android.graphics.BitmapFactory.decodeFile(p)?.asImageBitmap() }.getOrNull()
            }
        }
    }
    return bitmap
}

@Composable
actual fun OpenUrlEffect(url: String?, onOpened: () -> Unit) {
    val context = LocalContext.current
    val currentOpened by rememberUpdatedState(onOpened)
    LaunchedEffect(url) {
        if (url == null) return@LaunchedEffect
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .recoverCatching { error ->
                // Store review AC11: no store app handles market://, the Play web page is the fallback.
                val web = playWebUrl(url) ?: throw error
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            .onFailure { Napier.w(tag = "OpenUrl", message = "Opening a link failed", throwable = it) }
        currentOpened()
    }
}

/** `market://details?id=x` as the Play web page, null for any other link. */
private fun playWebUrl(url: String): String? =
    url.takeIf { it.startsWith("market://details?id=") }?.let { "https://play.google.com/store/apps/details?id=" + it.substringAfter("id=") }

@Composable
actual fun ReviewEffect(request: Boolean, onHandled: () -> Unit) {
    val context = LocalContext.current
    val currentHandled by rememberUpdatedState(onHandled)
    LaunchedEffect(request) {
        if (!request) return@LaunchedEffect
        val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()
        if (activity == null) {
            Napier.w(tag = "Review", message = "No activity for the review flow")
        } else {
            launchPlayReview(activity)
        }
        currentHandled()
    }
}

/** Play In-App Review: request the flow, then launch it. Failures (no Play Store, quota, offline) are logged and ignored. */
private fun launchPlayReview(activity: Activity) {
    runCatching {
        val manager = ReviewManagerFactory.create(activity)
        manager.requestReviewFlow().addOnCompleteListener { request ->
            if (!request.isSuccessful) {
                Napier.w(tag = "Review", message = "Review flow request failed", throwable = request.exception)
                return@addOnCompleteListener
            }
            runCatching {
                manager.launchReviewFlow(activity, request.result).addOnCompleteListener { launch ->
                    if (launch.isSuccessful) {
                        Napier.i(tag = "Review", message = "Review flow finished")
                    } else {
                        Napier.w(tag = "Review", message = "Review flow failed", throwable = launch.exception)
                    }
                }
            }.onFailure { Napier.w(tag = "Review", message = "Launching the review flow failed", throwable = it) }
        }
    }.onFailure { Napier.w(tag = "Review", message = "Review flow could not start", throwable = it) }
}

actual val ResizeWidthPointerIcon: PointerIcon = PointerIcon(android.view.PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW)
