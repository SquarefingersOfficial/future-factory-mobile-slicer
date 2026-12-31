package de.crysxd.pocketknife.ui.print

import de.crysxd.pocketknife.ui.theme.appPalette
import de.crysxd.pocketknife.ui.common.besideSidebar
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.print.LaunchTarget
import de.crysxd.pocketknife.feature.print.PrintSheetContent
import de.crysxd.pocketknife.feature.print.PrintSheetState
import de.crysxd.pocketknife.feature.print.PrintSheetViewModel
import de.crysxd.pocketknife.feature.print.PrinterRow
import de.crysxd.pocketknife.feature.print.Promo
import de.crysxd.pocketknife.feature.print.StaleWarning
import de.crysxd.pocketknife.feature.print.TagKind
import de.crysxd.pocketknife.ui.editor.BackEffect
import de.crysxd.pocketknife.ui.editor.ShareEffect
import de.crysxd.pocketknife.ui.projects.AnimatedUndoToast
import de.crysxd.pocketknife.ui.theme.Icons
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * App-level host of the Print sheet: the sheet, the mismatch dialog, the result toast and the
 * platform effects (share sheet, hand-off to OctoApp, launching OctoApp / its store). State is Kotlin's.
 * Mirror: iosApp/iosApp/Print/PrintHandoffSheet.swift.
 */
@Composable
fun PrintHost(state: PrintSheetState, viewModel: PrintSheetViewModel, modifier: Modifier = Modifier) {
    Box(modifier) {
        PrintSheet(state = state, viewModel = viewModel)
        state.mismatch?.let { dialog ->
            AlertDialog(
                onDismissRequest = viewModel::onMismatchCancelled,
                title = null,
                text = { Text(dialog.message) },
                confirmButton = { PillTextButton(onClick = viewModel::onMismatchConfirmed) { Text(dialog.confirmLabel) } },
                dismissButton = { PillTextButton(onClick = viewModel::onMismatchCancelled) { Text(dialog.cancelLabel) } },
            )
        }
        AnimatedUndoToast(
            toast = state.toast,
            fromTop = true,
            onAction = viewModel::onToastActionClicked,
            onExpired = viewModel::onToastExpired,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .besideSidebar()
                .padding(top = 114.dp, start = 16.dp, end = 16.dp),
        )
    }
    ShareEffect(share = state.share, onDismissed = viewModel::onShareDismissed)
    OctoAppHandoffEffect(
        request = state.handoff,
        onStarted = viewModel::onHandoffStarted,
        onFailed = viewModel::onHandoffFailed,
        onResult = viewModel::onOctoAppResult,
        onCancelled = viewModel::onOctoAppCancelled,
    )
    OctoAppLaunchEffect(target = state.launch, onLaunched = viewModel::onLaunched)
}

@Composable
private fun PrintSheet(state: PrintSheetState, viewModel: PrintSheetViewModel) {
    // Keep the last content while the exit animation runs.
    var last by remember { mutableStateOf(state) }
    if (state.visible) last = state
    // AC20: Android back closes the sheet (the mismatch dialog handles its own back first).
    BackEffect(enabled = state.visible && state.mismatch == null, onBack = viewModel::onDismissed)

    AnimatedVisibility(visible = state.visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.25f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = viewModel::onDismissed),
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = state.visible,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            SheetContent(state = last, viewModel = viewModel)
        }
    }
}

@Composable
private fun SheetContent(state: PrintSheetState, viewModel: PrintSheetViewModel) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val dismissPx = with(density) { 120.dp.toPx() }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .heightIn(max = maxHeight * 0.92f)
                .offset { IntOffset(0, drag.value.roundToInt()) }
                .shadow(24.dp, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(colors.surface, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {} // swallow taps
                .navigationBarsPadding(),
        ) {
            // The grabber area drags the whole sheet down.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta -> scope.launch { drag.snapTo((drag.value + delta).coerceAtLeast(0f)) } },
                        onDragStopped = { velocity ->
                            if (drag.value > dismissPx || velocity > 1500f) viewModel.onDismissed() else drag.animateTo(0f)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(width = 32.dp, height = 4.dp).alpha(0.4f).background(colors.onSurfaceVariant, RoundedCornerShape(2.dp)))
            }
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Header(state = state, onClose = viewModel::onDismissed)
                state.stale?.let { StaleBanner(warning = it, onSliceAgain = viewModel::onSliceAgainClicked) }
                when (val content = state.content) {
                    is PrintSheetContent.Loading -> LoadingRow(content = content, visible = state.loading)
                    is PrintSheetContent.Printers -> PrintersContent(state = state, content = content, viewModel = viewModel)
                    is PrintSheetContent.NoPrinters -> InfoCard {
                        OctoAppIconImage(Modifier.size(56.dp).clip(RoundedCornerShape(15.dp)))
                        Text(content.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = colors.onSurface)
                        Text(content.message, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
                        TonalButton(label = content.openLabel, onClick = viewModel::onOpenOctoAppClicked)
                        // Share stays available in every state (AC18).
                    }
                    is PrintSheetContent.UpdateNeeded -> Card {
                        ActionRow(
                            leading = { OctoAppIconImage(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))) },
                            title = content.title,
                            subtitle = content.message,
                            trailing = { Icon(Icons.externalLink, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp)) },
                            onClick = viewModel::onUpdateOctoAppClicked,
                        )
                    }
                    is PrintSheetContent.NotInstalled -> content.promo?.let { PromoCard(promo = it, onGet = viewModel::onGetOctoAppClicked, onDismiss = viewModel::onPromoDismissed) }
                }
                if (state.content !is PrintSheetContent.Printers && state.content !is PrintSheetContent.Loading) {
                    Card {
                        ActionRow(
                            leading = {
                                Box(Modifier.size(36.dp).background(colors.surfaceContainerHighest, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.share, contentDescription = null, tint = colors.onSurface, modifier = Modifier.size(20.dp))
                                }
                            },
                            title = state.shareLabel,
                            subtitle = state.shareHint,
                            onClick = viewModel::onShareClicked,
                            enabled = state.shareEnabled,
                        )
                    }
                    (state.content as? PrintSheetContent.NotInstalled)?.reopenLabel?.let { label ->
                        PillTextButton(onClick = viewModel::onPromoReopened, color = colors.onSurfaceVariant, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                            Text(label, fontSize = 14.sp, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(state: PrintSheetState, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).background(colors.surfaceContainerHighest, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Icon(Icons.file, contentDescription = null, tint = colors.primary, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(state.title, style = MaterialTheme.typography.titleMedium.copy(fontFamily = MaterialTheme.typography.headlineSmall.fontFamily, fontWeight = FontWeight.Bold), fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurface)
            Text(state.subtitle, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(colors.surfaceContainerHighest)
                .clickable(onClick = onClose)
                .semantics { contentDescription = state.closeLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.close, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun StaleBanner(warning: StaleWarning, onSliceAgain: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(appPalette.warningContainer, RoundedCornerShape(16.dp))
            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.warning, contentDescription = null, tint = appPalette.warningInk, modifier = Modifier.size(18.dp))
        Text(warning.message, fontSize = 14.sp, lineHeight = 19.sp, color = appPalette.warningInk, modifier = Modifier.weight(1f))
        Box(
            Modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(18.dp)).background(appPalette.tint).clickable(onClick = onSliceAgain).padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(warning.actionLabel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = appPalette.warningInk)
        }
    }
}

@Composable
private fun LoadingRow(content: PrintSheetContent.Loading, visible: Boolean) {
    if (!visible) return
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(content.message, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PrintersContent(state: PrintSheetState, content: PrintSheetContent.Printers, viewModel: PrintSheetViewModel) {
    val colors = MaterialTheme.colorScheme
    val stale = state.stale != null
    Column(Modifier.alpha(if (stale) 0.45f else 1f)) {
        Text(
            content.header,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = colors.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        Card {
            content.rows.forEachIndexed { index, row ->
                PrinterRowView(row = row, enabled = !stale, onClick = { viewModel.onPrinterClicked(row.id) })
                if (index < content.rows.lastIndex) Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.outlineVariant))
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton(label = content.uploadAndPrintLabel, enabled = content.actionsEnabled, tonal = false, height = 52.dp, onClick = viewModel::onUploadAndPrintClicked)
        PillButton(label = content.uploadOnlyLabel, enabled = content.actionsEnabled, tonal = true, height = 48.dp, onClick = viewModel::onUploadOnlyClicked)
        PillTextButton(
            onClick = viewModel::onShareClicked,
            enabled = state.shareEnabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
        ) {
            Icon(Icons.share, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("  " + state.shareLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PrinterRowView(row: PrinterRow, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (row.dimmed) 0.5f else 1f)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier
                .padding(top = 1.dp)
                .size(22.dp)
                .border(2.dp, if (row.selected) colors.primary else colors.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (row.selected) Box(Modifier.size(10.dp).background(colors.primary, CircleShape))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(row.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = colors.onSurface)
            Text(row.detail, fontSize = 13.sp, lineHeight = 17.sp, color = colors.onSurfaceVariant)
            row.tag?.let { tag ->
                val (background, content) = when (row.tagKind) {
                    TagKind.Accent -> colors.surfaceContainerHighest to colors.primary
                    TagKind.Neutral -> colors.surfaceContainerHighest to colors.onSurfaceVariant
                    TagKind.Warning -> appPalette.warningContainer to appPalette.warningInk
                }
                Text(tag, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = content, modifier = Modifier.background(background, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp))
            }
        }
    }
}

@Composable
private fun PromoCard(promo: Promo, onGet: () -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box {
        InfoCard {
            OctoAppIconImage(Modifier.size(56.dp).clip(RoundedCornerShape(15.dp)))
            Text(promo.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = colors.onSurface)
            Text(promo.message, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
            PillButton(label = promo.buttonLabel, enabled = true, tonal = false, height = 52.dp, onClick = onGet)
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(32.dp)
                .clip(CircleShape)
                .background(colors.surfaceContainerHighest)
                .clickable(onClick = onDismiss)
                .semantics { contentDescription = promo.dismissLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.close, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)) { content() }
}

@Composable
private fun InfoCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun ActionRow(
    leading: @Composable () -> Unit,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    trailing: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = colors.onSurface)
            Text(subtitle, fontSize = 13.sp, lineHeight = 17.sp, color = colors.onSurfaceVariant)
        }
        trailing()
    }
}

@Composable
private fun PillButton(label: String, enabled: Boolean, tonal: Boolean, height: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val background = when {
        !enabled -> colors.surfaceContainerHighest
        tonal -> colors.surfaceContainerHighest
        else -> colors.primary
    }
    val content = when {
        !enabled -> colors.onSurfaceVariant
        tonal -> colors.primary
        else -> colors.onPrimary
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(percent = 50))
            .background(background)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = if (height >= 52.dp) 17.sp else 16.sp, fontWeight = FontWeight.SemiBold, color = content)
    }
}

@Composable
private fun TonalButton(label: String, onClick: () -> Unit) = PillButton(label = label, enabled = true, tonal = true, height = 48.dp, onClick = onClick)
