package de.crysxd.pocketknife.ui.appsettings

import de.crysxd.pocketknife.ui.theme.AccentButton
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import de.crysxd.pocketknife.ui.theme.ProBadge
import de.crysxd.pocketknife.ui.theme.ProBadgeCorner
import de.crysxd.pocketknife.ui.theme.ProBadgeSize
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.settings.AppSettingsPage
import de.crysxd.pocketknife.feature.settings.AppSettingsState
import de.crysxd.pocketknife.feature.settings.AppSettingsViewModel
import de.crysxd.pocketknife.feature.settings.ExportRow
import de.crysxd.pocketknife.feature.settings.SettingsFooter
import de.crysxd.pocketknife.feature.settings.SettingsRow
import de.crysxd.pocketknife.feature.settings.SettingsRowId
import de.crysxd.pocketknife.feature.settings.SettingsRowKind
import de.crysxd.pocketknife.feature.report.SendRequest
import de.crysxd.pocketknife.ui.editor.BackEffect
import de.crysxd.pocketknife.ui.editor.MailEffect
import de.crysxd.pocketknife.ui.editor.OpenUrlEffect
import de.crysxd.pocketknife.ui.editor.ShareEffect
import de.crysxd.pocketknife.ui.projects.AnimatedBlockingLoader
import de.crysxd.pocketknife.ui.projects.AnimatedUndoToast
import de.crysxd.pocketknife.feature.pro.ProRowAction
import de.crysxd.pocketknife.feature.pro.ProRowState
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.ProHeart
import de.crysxd.pocketknife.ui.theme.Ubuntu
import de.crysxd.pocketknife.ui.theme.currentWindowLayout

private val PanelWidth = 560.dp

/**
 * App settings (app-settings spec). Stateless: renders [AppSettingsState], forwards
 * intents. Phone = full screen, tablet = centered 560 dp panel over a dimmed Projects (scrim tap closes). Mirror: iosApp/Settings/AppSettingsScreen.swift
 */
@Composable
fun AppSettingsHost(
    state: AppSettingsState,
    viewModel: AppSettingsViewModel,
    progress: Float,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val tablet = currentWindowLayout() != de.crysxd.pocketknife.core.WindowLayout.Compact
    BackEffect(enabled = active, onBack = viewModel::onBackClicked)
    ShareEffect(share = state.share, onDismissed = viewModel::onShareDismissed)
    OpenUrlEffect(url = state.openUrl, onOpened = viewModel::onUrlOpened)
    val report = viewModel.reportSheet
    if (report != null) {
        MailEffect(request = state.reportSheet?.send as? SendRequest.Mail, onLaunched = report::onMailLaunched)
        ShareEffect(share = state.reportSheet?.share, onDismissed = report::onShareDismissed)
    }
    Box(modifier.fillMaxSize()) {
        if (tablet) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = progress }
                    .background(Color.Black.copy(alpha = 0.35f))
                    .clickable(enabled = active, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = viewModel::onCloseClicked),
            )
        }
        val frame = if (tablet) {
            Modifier
                .align(Alignment.Center)
                .widthIn(max = PanelWidth)
                .fillMaxWidth()
                .heightIn(max = 740.dp)
                .fillMaxHeight(0.92f)
                .shadow(24.dp, RoundedCornerShape(28.dp))
                .clip(RoundedCornerShape(28.dp))
        } else {
            Modifier.fillMaxSize()
        }
        // Driven by the progress App.kt animates (same push as the editor): phone slides in from the right,
        // tablet fades + scales the panel.
        Box(
            frame.graphicsLayer {
                if (tablet) {
                    alpha = progress
                    val scale = 0.95f + 0.05f * progress
                    scaleX = scale
                    scaleY = scale
                } else {
                    translationX = size.width * (1f - progress)
                }
            },
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                Column(Modifier.fillMaxSize().then(if (tablet) Modifier else Modifier.statusBarsPadding())) {
                    BackBar(onBack = viewModel::onBackClicked)
                    PageContent(state = state, viewModel = viewModel)
                }
                AnimatedUndoToast(
                    toast = state.toast,
                    fromTop = false,
                    onAction = {},
                    onExpired = viewModel::onToastExpired,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 40.dp, start = 16.dp, end = 16.dp),
                )
            }
        }
        ExportSheet(state = state, viewModel = viewModel, tablet = tablet)
        state.deleteDialog?.let { dialog ->
            AlertDialog(
                onDismissRequest = viewModel::onDeleteAllCancelled,
                title = { Text(dialog.title) },
                text = { Text(dialog.message) },
                confirmButton = { PillTextButton(onClick = viewModel::onDeleteAllConfirmed, color = MaterialTheme.colorScheme.primary) { Text(dialog.dialogConfirmLabel, fontWeight = FontWeight.SemiBold) } },
                dismissButton = { PillTextButton(onClick = viewModel::onDeleteAllCancelled) { Text(dialog.cancelLabel) } },
            )
        }
        ReportSheet(state = state.reportSheet, viewModel = viewModel, tablet = tablet)
        AnimatedBlockingLoader(state = state.blockingLoader)
    }
}

/** Push (deeper page in from the right, old one shifts left and fades) and the reverse on back; direction = page depth. */
@Composable
private fun PageContent(state: AppSettingsState, viewModel: AppSettingsViewModel) {
    // The leaving page keeps rendering the state it last had (its data is null in the new state).
    val snapshots = remember { HashMap<AppSettingsPage, AppSettingsState>() }
    snapshots[state.page] = state
    val spec = tween<androidx.compose.ui.unit.IntOffset>(durationMillis = 320, easing = FastOutSlowInEasing)
    val fadeSpec = tween<Float>(durationMillis = 320, easing = FastOutSlowInEasing)
    AnimatedContent(
        targetState = state.page,
        transitionSpec = {
            val forward = targetState.ordinal > initialState.ordinal
            if (forward) {
                (slideInHorizontally(animationSpec = spec) { it } togetherWith
                    (slideOutHorizontally(animationSpec = spec) { -it / 4 } + fadeOut(animationSpec = fadeSpec)))
                    .apply { targetContentZIndex = 1f }
            } else {
                (slideInHorizontally(animationSpec = spec) { -it / 4 } + fadeIn(animationSpec = fadeSpec) togetherWith
                    slideOutHorizontally(animationSpec = spec) { it })
                    .apply { targetContentZIndex = -1f }
            }
        },
        label = "settingsPage",
    ) { page ->
        val pageState = if (page == state.page) state else snapshots[page] ?: state
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            when (page) {
                AppSettingsPage.Main -> MainPage(pageState, viewModel)
                AppSettingsPage.Licenses -> LicensesPage(pageState, viewModel)
                AppSettingsPage.License -> LicensePage(pageState, viewModel)
            }
        }
    }
}

@Composable
private fun BackBar(onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.arrowLeft, contentDescription = "Back", modifier = Modifier.size(24.dp)) }
    }
}

@Composable
private fun Title(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.headlineSmall.copy(fontSize = 28.sp),
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun MainPage(state: AppSettingsState, vm: AppSettingsViewModel) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item { Title(state.title) }
        state.proRow?.let { row -> item { ProCard(row = row, onClick = vm::onProRowClicked) } }
        items(state.groups, key = { it.label }) { group ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(group.label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp))
                Card {
                    group.rows.forEachIndexed { index, row ->
                        SettingsRowView(row = row, vm = vm)
                        if (index < group.rows.lastIndex) HairlineDivider()
                    }
                }
            }
        }
        item { Footer(footer = state.footer, onPrivacy = vm::onPrivacyClicked, onTerms = vm::onTermsClicked, onLicenses = vm::onLicensesClicked) }
    }
}

/** "Pocket Knife Pro" (AC16): the heart disc, the title and the tier line; a chevron when a tap does something. */
@Composable
private fun ProCard(row: ProRowState, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tappable = row.action != ProRowAction.None
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surfaceContainerLowest)
            .then(if (tappable) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(colors.tertiaryContainer), contentAlignment = Alignment.Center) {
            Icon(ProHeart, contentDescription = null, tint = colors.tertiary, modifier = Modifier.size(26.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(row.title, style = MaterialTheme.typography.titleMedium.copy(fontFamily = Ubuntu, fontWeight = FontWeight.Bold, fontSize = 18.sp))
            Text(row.subtitle, fontSize = 13.sp, lineHeight = 17.sp, color = colors.onSurfaceVariant)
        }
        if (tappable) Icon(Icons.chevronRight, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
internal fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)) { content() }
}

@Composable
internal fun HairlineDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)

@Composable
private fun SettingsRowView(row: SettingsRow, vm: AppSettingsViewModel) {
    val onClick = {
        when (row.id) {
            SettingsRowId.ImportProfiles -> vm.onImportProfilesClicked()
            SettingsRowId.ExportProfiles -> vm.onExportClicked()
            SettingsRowId.DeleteAllProfiles -> vm.onDeleteAllClicked()
            SettingsRowId.Faq -> vm.onFaqClicked()
            SettingsRowId.BugReport -> vm.onBugReportClicked()
            SettingsRowId.Feedback -> vm.onFeedbackClicked()
            SettingsRowId.RateApp -> vm.onRateAppClicked()
            SettingsRowId.RestorePurchase -> vm.onRestoreClicked()
            SettingsRowId.ManageSubscription -> vm.onManageSubscriptionClicked()
            SettingsRowId.SwitchToLifetime -> vm.onSwitchToLifetimeClicked()
            else -> Unit
        }
    }
    val toggle = { on: Boolean ->
        when (row.id) {
            SettingsRowId.AnimatePreview -> vm.onAnimatePreviewToggled(on)
            SettingsRowId.BackgroundSlicing -> vm.onBackgroundSlicingToggled(on)
            SettingsRowId.AllowMixedTemperatures -> vm.onAllowMixedTemperaturesToggled(on)
            SettingsRowId.CrashReporting -> vm.onCrashReportingToggled(on)
            SettingsRowId.SmoothEdges -> vm.onSmoothEdgesToggled(on)
            else -> Unit
        }
    }
    val tint = MaterialTheme.colorScheme.primary
    val tile = MaterialTheme.colorScheme.surfaceContainerHighest
    var menuOpen by remember { mutableStateOf(false) }
    val rowClick = if (row.kind == SettingsRowKind.Choice) ({ menuOpen = true }) else onClick
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .alpha(if (row.enabled) 1f else 0.4f)
            .then(if (row.kind == SettingsRowKind.Toggle) Modifier else Modifier.clickable(enabled = row.enabled, role = Role.Button, onClick = rowClick))
            .padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(tile), contentAlignment = Alignment.Center) {
            Icon(rememberPathIcon(row.iconPath), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(row.label, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                row.badge?.let { ProBadge(label = it, size = ProBadgeSize.Large) }
            }
            row.subtitle?.let { Text(it, fontSize = 13.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        when (row.kind) {
            SettingsRowKind.Toggle -> Switch(checked = row.checked, onCheckedChange = toggle)
            SettingsRowKind.Link -> Icon(Icons.chevronRight, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            SettingsRowKind.ExternalLink -> Icon(Icons.externalLink, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            SettingsRowKind.Choice -> Box {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(row.value.orEmpty(), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(Icons.chevronDown, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    row.options.forEachIndexed { index, option ->
                        DropdownMenuItem(
                            text = { Text(option) },
                            leadingIcon = {
                                if (index == row.selectedIndex) Icon(Icons.check, contentDescription = null, modifier = Modifier.size(18.dp)) else Box(Modifier.size(18.dp))
                            },
                            onClick = {
                                menuOpen = false
                                if (row.id == SettingsRowId.Appearance) vm.onAppearanceSelected(index)
                                if (row.id == SettingsRowId.PreviewDetail) vm.onPreviewDetailSelected(index)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberPathIcon(path: String) = remember(path) { Icons.fromPath(path) }

private fun bolded(text: String, parts: List<String>, style: SpanStyle): AnnotatedString = buildAnnotatedString {
    var rest = text
    while (rest.isNotEmpty()) {
        val hit = parts.mapNotNull { p -> rest.indexOf(p).takeIf { it >= 0 }?.let { it to p } }.minByOrNull { it.first }
        if (hit == null) {
            append(rest)
            break
        }
        append(rest.substring(0, hit.first))
        withStyle(style) { append(hit.second) }
        rest = rest.substring(hit.first + hit.second.length)
    }
}

@Composable
private fun Footer(footer: SettingsFooter, onPrivacy: () -> Unit, onTerms: () -> Unit, onLicenses: () -> Unit) {
    val bold = SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(bolded(footer.versionLine, footer.boldParts, bold), fontSize = 15.sp, lineHeight = 22.sp, color = muted, textAlign = TextAlign.Center)
        Text(bolded(footer.madeLine, footer.boldParts, bold), fontSize = 15.sp, lineHeight = 22.sp, color = muted, textAlign = TextAlign.Center)
        footer.engineLine?.let { Text(it, fontSize = 15.sp, lineHeight = 22.sp, color = muted, textAlign = TextAlign.Center) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            FooterLink(label = footer.privacyLabel, onClick = onPrivacy)
            Text(footer.linkSeparator, fontSize = 15.sp, lineHeight = 22.sp, color = muted)
            FooterLink(label = footer.termsLabel, onClick = onTerms)
            Text(footer.linkSeparator, fontSize = 15.sp, lineHeight = 22.sp, color = muted)
            FooterLink(label = footer.licensesLabel, onClick = onLicenses)
        }
    }
}

@Composable
private fun FooterLink(label: String, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        color = MaterialTheme.colorScheme.primary,
        textDecoration = TextDecoration.Underline,
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
    )
}

@Composable
private fun LicensesPage(state: AppSettingsState, vm: AppSettingsViewModel) {
    val page = state.licenses ?: return
    val linkColor = MaterialTheme.colorScheme.primary
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { Title(state.title) }
        item {
            val at = page.lead.indexOf(page.linkText)
            val text = buildAnnotatedString {
                append(page.lead.substring(0, at))
                withLink(LinkAnnotation.Clickable(tag = "source", styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))) { vm.onSourceLinkClicked() }) {
                    append(page.linkText)
                }
                append(page.lead.substring(at + page.linkText.length))
            }
            Text(text, fontSize = 15.sp, lineHeight = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
        }
        item {
            Card {
                page.rows.forEachIndexed { index, row ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { vm.onLicenseClicked(row.id) }.padding(start = 16.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(row.name, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            Text(row.license, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.chevronRight, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (index < page.rows.lastIndex) HairlineDivider()
                }
            }
        }
    }
}

@Composable
private fun LicensePage(state: AppSettingsState, vm: AppSettingsViewModel) {
    val detail = state.license ?: return
    androidx.compose.foundation.text.selection.SelectionContainer {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Title(state.title) }
            detail.url?.let { url ->
                item {
                    Text(
                        "${detail.urlLabel}: $url",
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.primary,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable(role = Role.Button, onClick = vm::onLicenseUrlClicked).padding(horizontal = 4.dp),
                    )
                }
            }
            items(detail.paragraphs.size) { index ->
                Text(detail.paragraphs[index], fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
    }
}

@Composable
private fun BoxScope.ExportSheet(state: AppSettingsState, viewModel: AppSettingsViewModel, tablet: Boolean) {
    val sheet = state.exportSheet
    AnimatedVisibility(visible = sheet != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.matchParentSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = viewModel::onExportDismissed),
        )
    }
    AnimatedVisibility(
        visible = sheet != null,
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
        modifier = Modifier.align(if (tablet) Alignment.Center else Alignment.BottomCenter),
    ) {
        val s = sheet ?: return@AnimatedVisibility
        val shape = if (tablet) RoundedCornerShape(28.dp) else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        Column(
            Modifier
                .then(if (tablet) Modifier.width(440.dp) else Modifier.fillMaxWidth())
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp).size(width = 32.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)))
            Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(s.title, style = MaterialTheme.typography.titleLarge)
                PillTextButton(onClick = viewModel::onExportDismissed) { Text(s.cancelLabel, fontWeight = FontWeight.SemiBold) }
            }
            Text(s.lead, fontSize = 15.sp, lineHeight = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            Card {
                s.rows.forEachIndexed { index, row ->
                    ExportRowView(row = row, onClick = { viewModel.onExportRowToggled(row.kind) })
                    if (index < s.rows.lastIndex) HairlineDivider()
                }
            }
            Text(s.footnote, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AccentButton(
                onClick = viewModel::onExportConfirmed,
                enabled = s.exportEnabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(),
            ) { Text(s.exportLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun ExportRowView(row: ExportRow, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Checkbox, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val box = Modifier.size(22.dp).clip(RoundedCornerShape(3.dp))
        Box(
            if (row.checked) box.background(MaterialTheme.colorScheme.primary) else box.border(2.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(3.dp)),
            contentAlignment = Alignment.Center,
        ) { if (row.checked) Icon(Icons.check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(row.label, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(row.subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
