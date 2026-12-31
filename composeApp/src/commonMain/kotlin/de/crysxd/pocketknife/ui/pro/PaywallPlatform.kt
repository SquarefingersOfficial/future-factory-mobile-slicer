package de.crysxd.pocketknife.ui.pro

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The round photo of the paywall (bundled). */
@Composable
expect fun ProPhotoImage(modifier: Modifier = Modifier)

/** Cross-app spec P7: opens OctoApp's store page or purchase screen while [launch] is non-null, then answers with [onLaunched]. */
@Composable
expect fun OctoAppLinkEffect(launch: de.crysxd.pocketknife.feature.pro.OctoAppLaunch?, onLaunched: () -> Unit)
