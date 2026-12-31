package de.crysxd.pocketknife.ui.editor

import de.crysxd.pocketknife.ui.theme.appPalette
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.editor.CantSliceState
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.editor.ResultDetailsState
import de.crysxd.pocketknife.feature.editor.ResultWarningState
import de.crysxd.pocketknife.feature.editor.SliceGateState
import de.crysxd.pocketknife.ui.settings.Amber
import de.crysxd.pocketknife.ui.settings.AmberAction
import de.crysxd.pocketknife.ui.settings.AmberContainer
import de.crysxd.pocketknife.ui.theme.AccentButton
import de.crysxd.pocketknife.ui.theme.PillTextButton


/**
 * "Can't slice this plate" (multi-color AC19 to AC23): the problems as red cards with their action; "Ready to slice" + Slice once all are fixed.
 * Mirror: iosApp/Editor/SliceChecksViews.swift
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CantSliceSheet(state: CantSliceState, viewModel: EditorViewModel) {
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = viewModel::onCantSliceDismissed,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(state.title, style = MaterialTheme.typography.headlineSmall)
            Text(state.lead, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                state.cards.forEach { card ->
                    Column(
                        Modifier.fillMaxWidth().background(appPalette.errorContainer, RoundedCornerShape(16.dp)).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(card.text, fontSize = 14.sp, color = appPalette.errorInk, lineHeight = 20.sp)
                        card.hint?.let { Text(it, fontSize = 13.sp, color = appPalette.destructive) }
                        card.actionLabel?.let { label ->
                            PillTextButton(onClick = { viewModel.onCantSliceActionClicked(card.id) }, color = appPalette.errorInk) {
                                Text(label, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            state.sliceLabel?.let { label ->
                AccentButton(onClick = viewModel::onCantSliceSliceClicked, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text(label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            PillTextButton(onClick = viewModel::onCantSliceDismissed, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Text(state.doneLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** "Slice in one color?" (multi-color AC44) for free users: the used slots and what happens to them, the trial and the one-color slice. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SliceGateSheet(state: SliceGateState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = viewModel::onSliceGateDismissed,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(state.title, style = MaterialTheme.typography.headlineSmall)
            Text(state.text, fontSize = 15.sp, color = colors.onSurfaceVariant)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainerLowest)) {
                state.rows.forEachIndexed { index, row ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SlotSwatch(colors = listOf(row.color), number = row.number, size = 28)
                        Text(row.name, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1)
                        Text(row.note, fontSize = 13.sp, color = colors.onSurfaceVariant)
                    }
                    if (index != state.rows.lastIndex) Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.outlineVariant))
                }
            }
            AccentButton(onClick = viewModel::onSliceGateTrialClicked, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(state.trialLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            PillTextButton(onClick = viewModel::onSliceGateOneColorClicked, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Text(state.oneColorLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Amber warning of the result with its action (AC23a, AC26). */
@Composable
internal fun ResultWarningBanner(warning: ResultWarningState, onClick: () -> Unit, menu: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().background(AmberContainer, RoundedCornerShape(16.dp)).padding(start = 14.dp, top = 10.dp, end = 6.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(warning.text, fontSize = 13.sp, color = Amber, lineHeight = 18.sp, modifier = Modifier.padding(end = 8.dp))
        warning.actionLabel?.let { label ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box {
                    PillTextButton(onClick = onClick, color = Amber, containerColor = AmberAction) { Text(label, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                    menu()
                }
            }
        }
    }
}

/** The per slot rows and the waste row of a multi-color result (AC25): used by the phone's sheet and the tablet's sidebar. */
@Composable
internal fun ResultRows(details: ResultDetailsState) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainerLowest)) {
        details.rows.forEachIndexed { index, row ->
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SlotSwatch(colors = listOf(row.color), number = row.number, size = 30)
                Column(Modifier.weight(1f)) {
                    Text(row.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    Text(row.length, fontSize = 13.sp, color = colors.onSurfaceVariant)
                }
                Text(row.grams, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            if (index != details.rows.lastIndex || details.waste != null) Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.outlineVariant))
        }
        details.waste?.let { waste ->
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(waste.title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(waste.detail, fontSize = 13.sp, color = colors.onSurfaceVariant)
                }
                Text(waste.total, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
            }
        }
    }
}

/** Phone: the filaments of the result in a sheet (opened by the stats in the preview card). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ResultDetailsSheet(details: ResultDetailsState, viewModel: EditorViewModel) {
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = viewModel::onResultDetailsDismissed,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(details.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                Text(details.changes, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) { ResultRows(details) }
            PillTextButton(onClick = viewModel::onResultDetailsDismissed, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Text(details.doneLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
