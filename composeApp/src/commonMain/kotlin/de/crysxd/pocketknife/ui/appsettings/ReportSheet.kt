package de.crysxd.pocketknife.ui.appsettings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.report.AttachRow
import de.crysxd.pocketknife.feature.report.ReportSheetState
import de.crysxd.pocketknife.feature.settings.AppSettingsViewModel
import de.crysxd.pocketknife.ui.projects.AnimatedUndoToast
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Bug report / feedback sheet (bug-reports spec). Stateless: renders [ReportSheetState], forwards intents
 * of `AppSettingsViewModel.reportSheet`. Phone = tall sheet from 40 dp, tablet = centered 540 dp panel. Mirror: iosApp/Settings/ReportSheet.swift
 */
@Composable
internal fun BoxScope.ReportSheet(state: ReportSheetState?, viewModel: AppSettingsViewModel, tablet: Boolean) {
    val report = viewModel.reportSheet
    // Keep the last state while the sheet slides out.
    val shown = remember { arrayOfNulls<ReportSheetState>(1) }
    if (state != null) shown[0] = state
    AnimatedVisibility(visible = state != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.matchParentSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { if (tablet) viewModel.reportSheet?.onCancelClicked() },
        )
    }
    AnimatedVisibility(
        visible = state != null,
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
        modifier = if (tablet) Modifier.align(Alignment.Center) else Modifier.align(Alignment.BottomCenter).fillMaxSize().padding(top = 40.dp),
    ) {
        val s = state ?: shown[0] ?: return@AnimatedVisibility
        val intents = report
        val shape = if (tablet) RoundedCornerShape(28.dp) else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        val frame = if (tablet) {
            Modifier.width(540.dp).heightIn(max = 680.dp).fillMaxSize().padding(vertical = 24.dp).shadow(24.dp, shape)
        } else {
            Modifier.fillMaxSize()
        }
        SheetBody(state = s, intents = intents, frame = frame.clip(shape), tablet = tablet)
    }
    AnimatedUndoToast(
        toast = state?.toast,
        fromTop = false,
        onAction = {},
        onExpired = { viewModel.reportSheet?.onToastDismissed() },
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 40.dp, start = 16.dp, end = 16.dp),
    )
}

@Composable
private fun SheetBody(state: ReportSheetState, intents: de.crysxd.pocketknife.feature.report.ReportSheetViewModel?, frame: Modifier, tablet: Boolean) {
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(
        frame
            .offset { IntOffset(0, drag.value.roundToInt()) }
            .background(MaterialTheme.colorScheme.surface)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .then(if (tablet) Modifier else Modifier.imePadding()),
    ) {
        // Grabber and header carry the swipe-down: it closes only while the text is empty (AC5), otherwise it bounces back.
        Column(
            Modifier.pointerInput(Unit) {
                detectVerticalDragGestures(
                    onVerticalDrag = { _, delta -> scope.launch { drag.snapTo((drag.value + delta).coerceAtLeast(0f)) } },
                    onDragEnd = {
                        scope.launch {
                            val allowed = drag.value > 120f && intents?.onDismissRequested() == true
                            if (!allowed) drag.animateTo(0f)
                        }
                    },
                    onDragCancel = { scope.launch { drag.animateTo(0f) } },
                )
            },
        ) {
            if (!tablet) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp).size(width = 32.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)))
            }
            Header(state = state, intents = intents)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            TextArea(state = state, onChange = { intents?.onTextChanged(it) }, focus = focus)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                state.uploadExplainer?.let {
                    Text(it, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
                }
                Text(state.attachLabel, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp))
                Card {
                    state.rows.forEachIndexed { index, row ->
                        AttachRowView(row = row, enabled = !state.building, onToggle = { intents?.onAttachToggled(row.kind, it) })
                        if (index < state.rows.lastIndex) HairlineDivider()
                    }
                }
                Text(state.note, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Header(state: ReportSheetState, intents: de.crysxd.pocketknife.feature.report.ReportSheetViewModel?) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            PillTextButton(onClick = { intents?.onCancelClicked() }, enabled = !state.building) { Text(state.cancelLabel, fontWeight = FontWeight.SemiBold) }
        }
        Text(state.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (state.building) {
                CircularProgressIndicator(Modifier.padding(end = 16.dp).size(22.dp), strokeWidth = 2.5.dp)
            } else {
                // Long-press is the hidden support escape hatch (AC14): no visual hint.
                PillTextButton(
                    onClick = { intents?.onSendClicked() },
                    enabled = state.sendEnabled,
                    onLongClick = { intents?.onSendLongPressed() },
                ) { Text(state.sendLabel, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun TextArea(state: ReportSheetState, onChange: (String) -> Unit, focus: FocusRequester) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 180.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        BasicTextField(
            value = state.text,
            onValueChange = onChange,
            enabled = !state.building,
            textStyle = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth().heightIn(min = 152.dp).focusRequester(focus),
        )
        if (state.text.isEmpty()) {
            Text(state.placeholder, fontSize = 16.sp, lineHeight = 23.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AttachRowView(row: AttachRow, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(row.label, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            row.subtitle?.let { Text(it, fontSize = 13.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        // Locked row (bug logs): dimmed, taps ignored.
        Switch(checked = row.checked, onCheckedChange = if (row.locked || !enabled) null else onToggle, enabled = !row.locked && enabled, modifier = Modifier.alpha(if (row.locked) 0.5f else 1f))
    }
}
