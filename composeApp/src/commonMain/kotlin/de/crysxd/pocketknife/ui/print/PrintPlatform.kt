package de.crysxd.pocketknife.ui.print

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import de.crysxd.pocketknife.feature.print.HandoffRequest
import de.crysxd.pocketknife.feature.print.LaunchTarget

/**
 * Hands [request] to OctoApp (OctoApp handoff contract section 4) once per request id and reports the outcome:
 * [onStarted] / [onFailed] for the launch, [onResult] with the result (JSON of the contract fields) and [onCancelled] for `RESULT_CANCELED`.
 */
@Composable
expect fun OctoAppHandoffEffect(
    request: HandoffRequest?,
    onStarted: (id: Long) -> Unit,
    onFailed: (id: Long, message: String) -> Unit,
    onResult: (raw: String) -> Unit,
    onCancelled: () -> Unit,
)

/** Opens OctoApp or its store page while [target] is non-null; answers with [onLaunched]. */
@Composable
expect fun OctoAppLaunchEffect(target: LaunchTarget?, onLaunched: () -> Unit)

/** The OctoApp icon (promo, update and no-printers cards). */
@Composable
expect fun OctoAppIconImage(modifier: Modifier = Modifier)
