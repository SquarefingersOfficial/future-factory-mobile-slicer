package de.crysxd.pocketknife.ui.pro

import de.crysxd.pocketknife.ui.theme.appPalette
import androidx.compose.foundation.layout.Spacer
import de.crysxd.pocketknife.ui.theme.AccentButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Brush
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.pro.DiscountBoxState
import de.crysxd.pocketknife.feature.pro.FeatureRow
import de.crysxd.pocketknife.feature.pro.PillStyle
import de.crysxd.pocketknife.feature.pro.PaywallPhase
import de.crysxd.pocketknife.feature.pro.PaywallState
import de.crysxd.pocketknife.feature.pro.PaywallViewModel
import de.crysxd.pocketknife.feature.pro.PlanRow
import de.crysxd.pocketknife.feature.pro.ResultActionStyle
import de.crysxd.pocketknife.feature.pro.ResultKind
import de.crysxd.pocketknife.ui.editor.BackEffect
import de.crysxd.pocketknife.ui.settings.SettingsIcons
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.PillTextButton
import de.crysxd.pocketknife.ui.theme.ProHeart
import de.crysxd.pocketknife.ui.theme.Ubuntu
import de.crysxd.pocketknife.ui.theme.currentWindowLayout

private val PanelWidth = 520.dp

/**
 * App-level host of the paywall (pro spec AC10 to AC15): a dimmed scrim and a bottom sheet on phones, a centered 520 dp panel on
 * tablets. Above every screen, so any gate can open it. Stateless; all state is [state]. Mirror: iosApp/Pro/PaywallSheet.swift
 */
@Composable
fun PaywallHost(state: PaywallState, viewModel: PaywallViewModel, modifier: Modifier = Modifier) {
    // The last visible state stays on screen while the sheet slides away.
    var last by remember { mutableStateOf(state) }
    if (state.visible) last = state
    // Back goes to the view model also on the cancel-your-subscription screen (AC26), which ignores it: the sheet must not close there.
    BackEffect(enabled = state.visible, onBack = viewModel::onCloseClicked)
    // AC26: the store's subscription management after a switch to lifetime.
    de.crysxd.pocketknife.ui.editor.OpenUrlEffect(url = state.openUrl, onOpened = viewModel::onUrlOpened)
    // Cross-app spec P7: OctoApp's store page / purchase screen from the discount box.
    OctoAppLinkEffect(launch = state.octoAppLaunch, onLaunched = viewModel::onOctoAppLaunched)
    // The paywall can open from a screen with a focused text field (e.g. a gated settings field): hide the keyboard and drop focus.
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(state.visible) {
        if (state.visible) {
            keyboard?.hide()
            focusManager.clearFocus(force = true)
        }
    }
    val tablet = currentWindowLayout() != de.crysxd.pocketknife.core.WindowLayout.Compact
    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(visible = state.visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.matchParentSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.32f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = viewModel::onCloseClicked),
            )
        }
        AnimatedVisibility(
            visible = state.visible,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier.align(if (tablet) Alignment.Center else Alignment.BottomCenter),
        ) {
            PaywallSheet(state = last, viewModel = viewModel, tablet = tablet)
        }
        // "Keeping <name>" (AC17 / AC18): shown after the sheet closed, above every screen.
        de.crysxd.pocketknife.ui.projects.AnimatedUndoToast(
            toast = state.toast,
            fromTop = true,
            onAction = {},
            onExpired = viewModel::onToastShown,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 64.dp, start = 16.dp, end = 16.dp),
        )
    }
}

@Composable
private fun PaywallSheet(state: PaywallState, viewModel: PaywallViewModel, tablet: Boolean) {
    val colors = MaterialTheme.colorScheme
    val showsResult = state.showsResult
    val compact = showsResult || state.showsKeep
    val shape = if (tablet) RoundedCornerShape(28.dp) else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val size = when {
        tablet -> Modifier.width(PanelWidth).then(if (compact) Modifier.heightIn(min = 460.dp) else Modifier.height(740.dp))
        compact -> Modifier.fillMaxWidth().heightIn(min = 470.dp)
        else -> Modifier.fillMaxWidth().fillMaxHeight().statusBarsPadding().padding(top = 40.dp)
    }
    Column(
        size
            .then(if (tablet) Modifier.shadow(24.dp, shape) else Modifier)
            .clip(shape)
            .background(colors.surface)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        // Compact sheets keep their minimum height with the actions at the bottom, no gap under Done.
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(Modifier.weight(1f, fill = !compact)) {
        if (!tablet) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).size(width = 32.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(colors.onSurfaceVariant.copy(alpha = 0.4f)))
        }
        // A result screen with its own Close / Done drops the X (redundant).
        if (!state.showsCloseButton) Spacer(Modifier.height(20.dp))
        if (state.showsCloseButton) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
            Box(
                Modifier
                    .size(44.dp)
                    .alpha(if (state.closeEnabled) 1f else 0.4f)
                    .clip(CircleShape)
                    .background(colors.surfaceContainerHighest)
                    .clickable(enabled = state.closeEnabled, role = Role.Button, onClick = viewModel::onCloseClicked)
                    .semantics { contentDescription = state.closeLabel },
                contentAlignment = Alignment.Center,
            ) { Icon(SettingsIcons.close, contentDescription = null, modifier = Modifier.size(20.dp)) }
        }
        val scroll = rememberScrollState()
        Box(Modifier.weight(1f, fill = !compact)) {
            Column(
                Modifier
                    .verticalScroll(scroll)
                    .padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when {
                    showsResult -> Result(state)
                    state.showsKeep -> Keep(state, viewModel)
                    else -> Plans(state, viewModel)
                }
            }
            // Shadow edges under the close bar and above the footer while content runs under them (scrolling looked clipped).
            ScrollEdgeShadow(visible = scroll.canScrollBackward, top = true, modifier = Modifier.align(Alignment.TopCenter))
            ScrollEdgeShadow(visible = scroll.canScrollForward, top = false, modifier = Modifier.align(Alignment.BottomCenter))
        }
      }
        Footer(state = state, viewModel = viewModel, tablet = tablet)
    }
}

@Composable
private fun ScrollEdgeShadow(visible: Boolean, top: Boolean, modifier: Modifier) {
    val alpha by animateFloatAsState(targetValue = if (visible) 1f else 0f, label = "paywall-edge")
    val dark = Color.Black.copy(alpha = 0.12f)
    Box(
        modifier
            .fillMaxWidth()
            .height(10.dp)
            .alpha(alpha)
            .background(Brush.verticalGradient(if (top) listOf(dark, Color.Transparent) else listOf(Color.Transparent, dark))),
    )
}

@Composable
private fun Plans(state: PaywallState, viewModel: PaywallViewModel) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.padding(top = 2.dp).size(116.dp)) {
            ProPhotoImage(
                Modifier
                    .size(116.dp)
                    .shadow(6.dp, CircleShape)
                    .border(3.dp, Color.White, CircleShape)
                    .clip(CircleShape),
            )
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 2.dp)
                    .size(34.dp)
                    .border(3.dp, colors.surface, CircleShape)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(ProHeart, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp)) }
        }
        state.kicker?.let {
            Text(
                it,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.tertiaryContainer).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        Text(
            state.title,
            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Ubuntu, fontWeight = FontWeight.Bold, fontSize = 26.sp),
            modifier = Modifier.padding(top = 4.dp),
            textAlign = TextAlign.Center,
        )
        Text(state.intro, fontSize = 15.sp, lineHeight = 22.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 330.dp))
    }
    state.saleBanner?.let { SaleBannerCard(state = it, onClick = viewModel::onSaleBannerClicked) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainerLowest).semantics { contentDescription = state.plansLabel }) {
        state.plans.forEachIndexed { index, plan ->
            PlanRowView(plan = plan, enabled = !state.busy, onClick = { viewModel.onPlanSelected(plan.id) })
            plan.discountBox?.let { DiscountBoxView(box = it, selected = plan.selected, onGet = viewModel::onGetOctoAppClicked) }
            if (index < state.plans.lastIndex) HairlineDivider()
        }
    }
    state.pricesUnavailable?.let { Text(it, fontSize = 13.sp, color = colors.error, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainerLowest)) {
        state.features.forEachIndexed { index, feature ->
            FeatureRowView(feature)
            if (index < state.features.lastIndex) HairlineDivider()
        }
    }
    Text(state.note, fontSize = 13.sp, lineHeight = 19.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 4.dp))
}

/** AC17: "Which printer do you keep?", one radio row per printer model. */
@Composable
private fun Keep(state: PaywallState, viewModel: PaywallViewModel) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(state.title, style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Ubuntu, fontWeight = FontWeight.Bold, fontSize = 26.sp))
        Text(state.intro, fontSize = 15.sp, lineHeight = 22.sp, color = colors.onSurfaceVariant)
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainerLowest).semantics { contentDescription = state.keepListLabel }) {
        state.keepRows.forEachIndexed { index, row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.RadioButton) { viewModel.onKeepRowSelected(row.id) }
                    .heightIn(min = 60.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    Modifier.size(22.dp).border(2.dp, if (row.selected) colors.primary else colors.outline, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (row.selected) Box(Modifier.size(10.dp).clip(CircleShape).background(colors.primary)) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(row.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    row.subtitle?.let { Text(it, fontSize = 13.sp, color = colors.onSurfaceVariant) }
                }
            }
            if (index < state.keepRows.lastIndex) HairlineDivider()
        }
    }
}

@Composable
private fun HairlineDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)

@Composable
private fun rememberPath(path: String) = remember(path) { Icons.fromPath(path) }

@Composable
private fun PlanRowView(plan: PlanRow, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (plan.selected) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f) else Color.Transparent)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(22.dp).border(2.dp, if (plan.selected) colors.primary else colors.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (plan.selected) Box(Modifier.size(10.dp).clip(CircleShape).background(colors.primary)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(plan.name, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                plan.tag?.let {
                    if (plan.highlight) {
                        // AC28: the sale tag, white on the sale accent.
                        Text(it, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.clip(RoundedCornerShape(50)).background(SaleAccent).padding(horizontal = 8.dp, vertical = 2.dp))
                    } else {
                        Text(it, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.24f)).padding(horizontal = 8.dp, vertical = 2.dp))
                    }
                }
            }
            Text(plan.subtitle, fontSize = 13.sp, lineHeight = 17.sp, color = colors.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            // AC26: the full Lifetime price, crossed out above the subscriber price.
            plan.originalPrice?.let { original ->
                Text(
                    original,
                    fontSize = 13.sp,
                    color = colors.onSurfaceVariant,
                    textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough,
                    modifier = Modifier.semantics { contentDescription = plan.originalPriceA11y ?: original },
                )
            }
            if (plan.highlight) {
                Text(plan.price, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = appPalette.saleInk)
            } else {
                Text(plan.price, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Cross-app spec P6: the discount box under the Lifetime row, same background as the row, indented to its text. */
@Composable
private fun DiscountBoxView(box: DiscountBoxState, selected: Boolean, onGet: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (selected) colors.tertiaryContainer.copy(alpha = 0.45f) else Color.Transparent)
            .padding(start = 52.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(box.kicker.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.66.sp, color = appPalette.saleInk, modifier = Modifier.padding(bottom = 2.dp))
        box.rows.forEach { row ->
            if (row.orBefore) {
                Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider(Modifier.weight(1f), color = colors.outlineVariant, thickness = 0.5.dp)
                    Text("or", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant)
                    HorizontalDivider(Modifier.weight(1f), color = colors.outlineVariant, thickness = 0.5.dp)
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val applied = row.pillStyle == PillStyle.Applied
                Text(
                    row.pill,
                    modifier = Modifier.width(48.dp).clip(RoundedCornerShape(50)).background(if (applied) SaleAccent else colors.surfaceContainerHighest).padding(vertical = 4.dp),
                    textAlign = TextAlign.Center,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (applied) Color.White else colors.onSurfaceVariant,
                    textDecoration = if (row.pillStyle == PillStyle.NotAdded) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(row.title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(row.subtitle, fontSize = 13.sp, lineHeight = 17.sp, color = colors.onSurfaceVariant)
                }
                if (row.showsGet) {
                    Box(
                        Modifier
                            .defaultMinSize(minWidth = 60.dp)
                            .height(32.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.dp, appPalette.saleInk.copy(alpha = 0.3f), RoundedCornerShape(16.dp))
                            .clickable(role = Role.Button) { onGet(row.id) }
                            .padding(horizontal = 14.dp)
                            .semantics { contentDescription = row.getA11y },
                        contentAlignment = Alignment.Center,
                    ) { Text(row.getLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = appPalette.saleInk) }
                }
            }
        }
    }
}

@Composable
private fun FeatureRowView(feature: FeatureRow) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(if (feature.highlighted) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f) else Color.Transparent).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(if (feature.highlighted) appPalette.card else colors.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) { Icon(rememberPath(feature.iconPath), contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(feature.title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(feature.subtitle, fontSize = 13.sp, lineHeight = 17.sp, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun Result(state: PaywallState) {
    val colors = MaterialTheme.colorScheme
    val kind = state.resultKind ?: ResultKind.Ok
    Column(Modifier.fillMaxWidth().padding(top = 18.dp, start = 8.dp, end = 8.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.size(76.dp).clip(CircleShape).background(
                when (kind) {
                    ResultKind.Ok, ResultKind.Warning -> MaterialTheme.colorScheme.tertiaryContainer
                    ResultKind.Error -> colors.errorContainer
                    ResultKind.Info, ResultKind.Busy -> colors.surfaceContainerHighest
                },
            ),
            contentAlignment = Alignment.Center,
        ) {
            when (kind) {
                ResultKind.Ok -> Icon(ProHeart, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(40.dp))
                ResultKind.Error -> Text("!", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = colors.error)
                ResultKind.Info -> Text("?", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = colors.primary)
                ResultKind.Busy -> CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 3.dp)
                ResultKind.Warning -> Text("!", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
        }
        Text(
            state.resultTitle.orEmpty(),
            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Ubuntu, fontWeight = FontWeight.Bold, fontSize = 26.sp),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
        state.resultText?.let { Text(it, fontSize = 15.sp, lineHeight = 22.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 330.dp)) }
    }
}

@Composable
private fun Footer(state: PaywallState, viewModel: PaywallViewModel, tablet: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().then(if (tablet) Modifier else Modifier.navigationBarsPadding()).padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = if (tablet) 20.dp else 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.showsResult) {
            state.resultActions.forEach { action ->
                if (action.style == ResultActionStyle.Primary) {
                    PrimaryButton(label = action.label, enabled = action.enabled, busy = false, onClick = { viewModel.onResultAction(action.id) })
                } else {
                    PillTextButton(onClick = { viewModel.onResultAction(action.id) }) { Text(action.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        } else if (state.showsKeep) {
            PrimaryButton(label = state.primaryLabel, enabled = true, busy = false, onClick = viewModel::onKeepConfirmed)
            state.keepUnlockLabel?.let { label ->
                PillTextButton(onClick = viewModel::onKeepUnlockClicked) { Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            }
        } else {
            state.testStoreNote?.let { note ->
                Text(
                    text = note,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            PrimaryButton(label = state.primaryLabel, enabled = state.primaryEnabled, busy = state.busy, onClick = viewModel::onPrimaryClicked)
            state.footnote?.let { Text(it, fontSize = 12.sp, lineHeight = 17.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center) }
            state.showKeepInstead?.let { label ->
                PillTextButton(onClick = viewModel::onKeepInsteadClicked, enabled = !state.busy) { Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            }
            if (state.showRestore) {
                PillTextButton(onClick = viewModel::onRestoreClicked, enabled = !state.busy) { Text(state.restoreLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun PrimaryButton(label: String, enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    AccentButton(
        onClick = onClick,
        enabled = enabled && !busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        colors = ButtonDefaults.buttonColors(disabledContainerColor = if (busy) colors.primary.copy(alpha = 0.7f) else colors.onSurface.copy(alpha = 0.12f), disabledContentColor = if (busy) colors.onPrimary else colors.onSurface.copy(alpha = 0.38f)),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = colors.onPrimary) else {
            // Subscribe / Buy / Start free trial cross-fade when the plan changes.
            Crossfade(targetState = label, label = "primaryLabel") { text -> Text(text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}
