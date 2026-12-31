package de.crysxd.pocketknife.ui.pro

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource

@Composable
actual fun ProPhotoImage(modifier: Modifier) {
    Image(
        painter = painterResource(de.crysxd.pocketknife.R.drawable.pro_paywall_photo),
        contentDescription = de.crysxd.pocketknife.core.Strings.Pro.PHOTO_A11Y,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}

@Composable
actual fun OctoAppLinkEffect(launch: de.crysxd.pocketknife.feature.pro.OctoAppLaunch?, onLaunched: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(launch) {
        launch ?: return@LaunchedEffect
        val view = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(launch.url))
        // The purchase screen link goes to OctoApp itself (package set); without a handler fall back to the plain link.
        val result = runCatching {
            if (launch.preferOctoApp) {
                try {
                    context.startActivity(android.content.Intent(view).setPackage(de.crysxd.pocketknife.feature.print.AndroidOctoApp.PACKAGE))
                } catch (e: android.content.ActivityNotFoundException) {
                    context.startActivity(view)
                }
            } else {
                context.startActivity(view)
            }
        }
        result.onFailure { io.github.aakira.napier.Napier.w(tag = "PaywallSheet", message = "Opening OctoApp link failed", throwable = it) }
        onLaunched()
    }
}
