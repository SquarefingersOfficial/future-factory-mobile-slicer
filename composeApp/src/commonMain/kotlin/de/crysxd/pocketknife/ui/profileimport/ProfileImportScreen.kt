package de.crysxd.pocketknife.ui.profileimport

import de.crysxd.pocketknife.ui.theme.AccentButton
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.profileimport.ImportGroupState
import de.crysxd.pocketknife.feature.profileimport.ImportPhase
import de.crysxd.pocketknife.feature.profileimport.ImportRowState
import de.crysxd.pocketknife.feature.profileimport.ImportSkippedState
import de.crysxd.pocketknife.feature.profileimport.ProfileImportState
import de.crysxd.pocketknife.feature.profileimport.ProfileImportViewModel
import de.crysxd.pocketknife.ui.editor.BackEffect
import de.crysxd.pocketknife.ui.editor.FilePickerEffect
import de.crysxd.pocketknife.ui.printers.WideModal
import de.crysxd.pocketknife.ui.settings.SegmentedControl
import de.crysxd.pocketknife.ui.settings.SettingsIcons
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.Ubuntu

/**
 * App-level host of the profile import flow: the system file picker and the full-screen page (centred modal on wide windows, like the
 * Add printer / Add filament flows). Stateless; all state is [state]. Mirror: iosApp/ProfileImport/ProfileImportHost.swift
 */
@Composable
fun ProfileImportHost(state: ProfileImportState, viewModel: ProfileImportViewModel, modifier: Modifier = Modifier) {
    FilePickerEffect(
        open = state.filePicker,
        onPicked = viewModel::onFilePicked,
        onCancelled = viewModel::onFilePickCancelled,
        anyFileType = true,
        onPickedMany = viewModel::onFilesPicked,
    )
    Box(modifier.fillMaxSize()) {
        // Keep the last state while the page slides out.
        var last by remember { mutableStateOf(state) }
        if (state.visible) last = state
        AnimatedVisibility(
            visible = state.visible,
            enter = slideInVertically(tween(300)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(250)) { it } + fadeOut(tween(200)),
        ) {
            WideModal { ProfileImportScreen(state = last, viewModel = viewModel) }
        }
    }
}

@Composable
fun ProfileImportScreen(state: ProfileImportState, viewModel: ProfileImportViewModel) {
    val colors = MaterialTheme.colorScheme
    // Back is Cancel; ignored while importing (the view model ignores it).
    BackEffect(enabled = true, onBack = viewModel::onCancel)
    Box(Modifier.fillMaxSize().background(colors.surface), contentAlignment = Alignment.TopCenter) {
        // Each page of the Kotlin stack (state.pages) slides in like a push; Choosing and Importing are one page, so the list stays put.
        AnimatedContent(
            targetState = state,
            contentKey = { it.pages.lastOrNull()?.index ?: -1 },
            transitionSpec = {
                (slideInHorizontally(tween(300)) { it } + fadeIn(tween(300))) togetherWith
                    (slideOutHorizontally(tween(300)) { -it / 3 } + fadeOut(tween(200)))
            },
            label = "importPage",
        ) { state ->
        Column(Modifier.fillMaxSize().statusBarsPadding().widthIn(max = 720.dp)) {
            when (state.phase) {
                ImportPhase.Done -> Message(
                    icon = true,
                    title = state.doneTitle,
                    message = state.doneMessage,
                    primary = state.doneLabel,
                    onPrimary = viewModel::onDone,
                )
                ImportPhase.Failed -> Message(
                    icon = false,
                    title = state.errorTitle,
                    message = state.errorMessage,
                    primary = state.okLabel,
                    onPrimary = viewModel::onDone,
                    secondary = state.howToExportLabel,
                    onSecondary = viewModel::onHowToExport,
                )
                else -> {
                    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        PillTextButton(onClick = viewModel::onCancel, enabled = state.cancelEnabled) {
                            Icon(SettingsIcons.close, contentDescription = null, modifier = Modifier.size(20.dp))
                            Text(state.cancelLabel, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                    Text(
                        state.title,
                        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Ubuntu, fontWeight = FontWeight.Bold, fontSize = 28.sp),
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                    )
                    when (state.phase) {
                        ImportPhase.Help -> Help(state = state, viewModel = viewModel)
                        ImportPhase.Reading -> Reading(state)
                        else -> Choosing(state = state, viewModel = viewModel)
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun FileRow(state: ProfileImportState, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surfaceContainerLowest)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(colors.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.download, contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.onPrimaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(state.fileName, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(state.fileSubtitle, fontSize = 13.sp, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun Reading(state: ProfileImportState) {
    FileRow(state)
    Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.TopCenter) {
        CircularProgressIndicator(Modifier.size(40.dp))
    }
}

@Composable
private fun ColumnScope.Choosing(state: ProfileImportState, viewModel: ProfileImportViewModel) {
    val colors = MaterialTheme.colorScheme
    FileRow(state)
    // Dimmed while the store runs.
    LazyColumn(
        Modifier.weight(1f).fillMaxWidth().alpha(if (state.busy) 0.5f else 1f),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
    ) {
        items(state.groups) { group -> Group(group = group, viewModel = viewModel) }
        state.skipped?.let { skipped -> item { Skipped(skipped = skipped, onToggle = viewModel::onSkippedToggled) } }
    }
    AccentButton(
        onClick = viewModel::onImportClicked,
        enabled = state.importEnabled,
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp).height(52.dp),
    ) {
        if (state.busy) CircularProgressIndicator(Modifier.size(20.dp).padding(end = 0.dp), strokeWidth = 2.dp, color = colors.onPrimary)
        Text(state.importLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = if (state.busy) 10.dp else 0.dp))
    }
}

@Composable
private fun Group(group: ImportGroupState, viewModel: ProfileImportViewModel) {
    val colors = MaterialTheme.colorScheme
    Text(
        group.title,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = colors.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 6.dp),
    )
    group.rows.forEachIndexed { index, row ->
        val first = index == 0
        val last = index == group.rows.lastIndex
        val shape = RoundedCornerShape(
            topStart = if (first) 16.dp else 0.dp,
            topEnd = if (first) 16.dp else 0.dp,
            bottomStart = if (last) 16.dp else 0.dp,
            bottomEnd = if (last) 16.dp else 0.dp,
        )
        Column(Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainerLowest)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = row.enabled, role = Role.Checkbox) { viewModel.onToggle(row.id) }
                    .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
                    .alpha(if (row.enabled || row.warning) 1f else 0.6f),
                verticalAlignment = Alignment.Top,
            ) {
                Checkbox(checked = row.checked, onCheckedChange = null, enabled = row.enabled, modifier = Modifier.padding(start = 8.dp, end = 12.dp, top = 6.dp))
                Column(Modifier.weight(1f).padding(top = 4.dp)) {
                    Text(row.title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    if (row.detail.isNotEmpty()) Text(row.detail, fontSize = 13.sp, color = colors.onSurfaceVariant)
                    row.basedOn?.let { Text(it, fontSize = 13.sp, color = colors.onSurfaceVariant) }
                    row.statusText?.let {
                        Text(it, fontSize = 13.sp, color = if (row.warning) colors.error else colors.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                    }
                    row.conflict?.let { conflict ->
                        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            SegmentedControl(
                                options = listOf(conflict.keepLabel, conflict.replaceLabel),
                                selected = if (conflict.replaceSelected) 1 else 0,
                                enabled = row.enabled,
                                onSelect = { viewModel.onConflictChosen(id = row.id, replace = it == 1) },
                            )
                        }
                        Text(conflict.note, fontSize = 13.sp, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            if (!last) Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.outlineVariant))
        }
    }
}

@Composable
private fun Skipped(skipped: ImportSkippedState, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 20.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainerLowest)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(skipped.title, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Icon(
                if (skipped.expanded) SettingsIcons.chevronDown else SettingsIcons.chevronRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = colors.onSurfaceVariant,
            )
        }
        if (skipped.expanded) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
                skipped.keys.forEach { Text(it, fontSize = 13.sp, fontFamily = FontFamily.Monospace, color = colors.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun ColumnScope.Help(state: ProfileImportState, viewModel: ProfileImportViewModel) {
    val colors = MaterialTheme.colorScheme
    val help = state.help
    Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(help.intro, fontSize = 15.sp, color = colors.onSurfaceVariant)
        help.steps.forEachIndexed { index, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(colors.primaryContainer), contentAlignment = Alignment.Center) {
                    Text("${index + 1}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colors.onPrimaryContainer)
                }
                Column {
                    Text(step.title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Text(step.detail, fontSize = 14.sp, color = colors.onSurfaceVariant)
                }
            }
        }
        Text(help.bambuNote, fontSize = 13.sp, color = colors.onSurfaceVariant)
    }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AccentButton(onClick = viewModel::onChooseFile, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(help.chooseFileLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        PillTextButton(onClick = viewModel::onCancel, modifier = Modifier.fillMaxWidth()) {
            Text(help.closeLabel, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ColumnScope.Message(
    icon: Boolean,
    title: String,
    message: String,
    primary: String,
    onPrimary: () -> Unit,
    secondary: String? = null,
    onSecondary: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(if (icon) colors.primaryContainer else colors.errorContainer), contentAlignment = Alignment.Center) {
            Icon(
                if (icon) Icons.check else SettingsIcons.info,
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                tint = if (icon) colors.onPrimaryContainer else colors.error,
            )
        }
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 20.dp))
        Text(message, fontSize = 15.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
    }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AccentButton(onClick = onPrimary, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(primary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        secondary?.let {
            PillTextButton(onClick = onSecondary, modifier = Modifier.fillMaxWidth()) { Text(it, fontWeight = FontWeight.SemiBold) }
        }
    }
}
