package de.crysxd.pocketknife.ui.print

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.core.content.FileProvider
import de.crysxd.pocketknife.feature.print.AndroidOctoApp
import de.crysxd.pocketknife.feature.print.HandoffRequest
import de.crysxd.pocketknife.feature.print.LaunchTarget
import io.github.aakira.napier.Napier
import org.json.JSONObject
import java.io.File

@Composable
actual fun OctoAppHandoffEffect(
    request: HandoffRequest?,
    onStarted: (id: Long) -> Unit,
    onFailed: (id: Long, message: String) -> Unit,
    onResult: (raw: String) -> Unit,
    onCancelled: () -> Unit,
) {
    val context = LocalContext.current
    val currentOnResult by rememberUpdatedState(onResult)
    val currentOnCancelled by rememberUpdatedState(onCancelled)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val extras = result.data?.extras
        val id = extras?.get(AndroidOctoApp.EXTRA_PREFIX + "ID")?.toString()
        Napier.i(tag = "OctoAppHandoff", message = "OctoApp returned resultCode=${result.resultCode}, handoff id=${id ?: "none"}, result=${extras?.get(AndroidOctoApp.EXTRA_PREFIX + "RESULT")}")
        if (result.resultCode == Activity.RESULT_OK && id != null) {
            // The contract fields as JSON: the shared parser handles it like the iOS return URL.
            val json = JSONObject()
                .put("v", 1)
                .put("id", id)
                .put("result", extras.get(AndroidOctoApp.EXTRA_PREFIX + "RESULT")?.toString().orEmpty())
                .put("printer", extras.get(AndroidOctoApp.EXTRA_PREFIX + "PRINTER")?.toString().orEmpty())
            extras.get(AndroidOctoApp.EXTRA_PREFIX + "MESSAGE")?.toString()?.let { json.put("message", it) }
            currentOnResult(json.toString())
        } else {
            currentOnCancelled()
        }
    }
    LaunchedEffect(request?.id) {
        request ?: return@LaunchedEffect
        try {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", File(request.filePath))
            val intent = Intent(AndroidOctoApp.ACTION_PRINT)
                .setPackage(AndroidOctoApp.PACKAGE)
                .setDataAndType(uri, request.mimeType)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .putExtra(AndroidOctoApp.EXTRA_PREFIX + "V", 1)
                .putExtra(AndroidOctoApp.EXTRA_PREFIX + "ID", request.handoffId)
                .putExtra(AndroidOctoApp.EXTRA_PREFIX + "PRINTER", request.printerId)
                .putExtra(AndroidOctoApp.EXTRA_PREFIX + "ACTION", request.action)
                .putExtra(AndroidOctoApp.EXTRA_PREFIX + "NAME", request.fileName)
                .putExtra(AndroidOctoApp.EXTRA_PREFIX + "TIME", request.timeSeconds)
                .putExtra(AndroidOctoApp.EXTRA_PREFIX + "GRAMS", request.grams)
            // Optional plate picture (contract section 4, `thumb`): extra + ClipData so the read grant covers it as well
            request.thumbnailPath?.let { path ->
                val thumbnail = FileProvider.getUriForFile(context, context.packageName + ".files", File(path))
                intent.putExtra(AndroidOctoApp.EXTRA_PREFIX + "THUMBNAIL", thumbnail)
                intent.clipData = android.content.ClipData.newRawUri(null, uri).apply { addItem(android.content.ClipData.Item(thumbnail)) }
            }
            Napier.i(tag = "OctoAppHandoff", message = "Starting OctoApp for handoff ${request.handoffId} (${request.action}, ${request.mimeType})")
            launcher.launch(intent)
            onStarted(request.id)
        } catch (e: Exception) {
            Napier.w(tag = "OctoAppHandoff", message = "Starting OctoApp failed", throwable = e)
            onFailed(request.id, e.message.orEmpty())
        }
    }
}

@Composable
actual fun OctoAppLaunchEffect(target: LaunchTarget?, onLaunched: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(target) {
        target ?: return@LaunchedEffect
        val intent = when (target) {
            LaunchTarget.OpenOctoApp -> context.packageManager.getLaunchIntentForPackage(AndroidOctoApp.PACKAGE)
            is LaunchTarget.Store -> Intent(Intent.ACTION_VIEW, Uri.parse(target.url))
        }
        runCatching { if (intent != null) context.startActivity(intent) }
            .onSuccess { Napier.i(tag = "OctoAppHandoff", message = "Launched $target") }
            .onFailure { Napier.w(tag = "OctoAppHandoff", message = "Launching $target failed", throwable = it) }
        onLaunched()
    }
}

@Composable
actual fun OctoAppIconImage(modifier: Modifier) {
    Image(
        painter = painterResource(de.crysxd.pocketknife.R.drawable.octoapp_icon),
        contentDescription = null,
        modifier = modifier,
    )
}
