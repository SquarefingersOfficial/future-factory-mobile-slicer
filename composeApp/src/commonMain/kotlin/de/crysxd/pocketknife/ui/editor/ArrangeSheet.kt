package de.crysxd.pocketknife.ui.editor

import de.crysxd.pocketknife.ui.theme.appPalette
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.arrange.ArrangeFieldState
import de.crysxd.pocketknife.feature.arrange.ArrangePanel
import de.crysxd.pocketknife.feature.arrange.ArrangeState
import de.crysxd.pocketknife.feature.arrange.ArrangeTool
import de.crysxd.pocketknife.feature.arrange.NudgeDirection
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.ui.theme.Icons
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TOOLS_PER_ROW = de.crysxd.pocketknife.feature.arrange.ArrangeRenderer.TOOLS_PER_ROW

/** The sheet slides in for 450 ms and animates its height for about as long: measure the viewport it covers after that. */
private const val COVERAGE_SETTLE_MS = 550L

/**
 * The Arrange sheet (arrange-objects spec). Stateless: renders [ArrangeState],
 * forwards intents. Mirror: iosApp/Editor/ArrangeSheet.swift
 */
@Composable
internal fun ArrangeSheet(
    state: ArrangeState,
    viewModel: EditorViewModel,
    modifier: Modifier = Modifier,
) {
    // The panels' state is null outside their panel: keep the last one so the leaving panel fades out with its content.
    var lastMove by remember { mutableStateOf(state.move) }
    var lastRotate by remember { mutableStateOf(state.rotate) }
    var lastScale by remember { mutableStateOf(state.scale) }
    var lastCopy by remember { mutableStateOf(state.copyPanel) }
    state.move?.let { lastMove = it }
    state.rotate?.let { lastRotate = it }
    state.scale?.let { lastScale = it }
    state.copyPanel?.let { lastCopy = it }
    // Which part of the viewport the sheet covers (from its top edge to the screen bottom): the canvas centres the model in the rest.
    // Read once the height has settled (the sheet animates its height and slides in), Kotlin debounces further.
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var heightPx by remember { mutableIntStateOf(0) }
    val reportCoverage by rememberUpdatedState(viewModel::onArrangeSheetCoverage)
    LaunchedEffect(heightPx) {
        delay(COVERAGE_SETTLE_MS)
        val sheet = coordinates?.takeIf { it.isAttached } ?: return@LaunchedEffect
        val root = sheet.findRootCoordinates().size.height
        if (root > 0) reportCoverage(((root - sheet.positionInRoot().y) / root).toDouble())
    }
    SheetCard(
        modifier = modifier
            .onGloballyPositioned { coordinates = it }
            .onSizeChanged { heightPx = it.height },
    ) {
        Header(state = state, viewModel = viewModel)
        // Tools <-> panels: the contents cross-fade while the sheet height animates (SheetCard); no jump.
        AnimatedContent(
            targetState = state.panel,
            transitionSpec = {
                (fadeIn(tween(180, delayMillis = 70)) togetherWith fadeOut(tween(110))) using SizeTransform(clip = false) { _, _ -> snap() }
            },
            label = "arrange-panel",
        ) { panel ->
            when (panel) {
                ArrangePanel.Tools -> Tools(state = state, viewModel = viewModel)
                ArrangePanel.Move -> (state.move ?: lastMove)?.let { Panel(state, viewModel) { MovePanel(state, it, viewModel) } }
                ArrangePanel.Rotate -> (state.rotate ?: lastRotate)?.let { Panel(state, viewModel) { RotatePanel(state, it, viewModel) } }
                ArrangePanel.Scale -> (state.scale ?: lastScale)?.let { Panel(state, viewModel) { ScalePanel(state, it, viewModel) } }
                ArrangePanel.Copy -> (state.copyPanel ?: lastCopy)?.let { Panel(state, viewModel) { CopyPanel(state, it, viewModel) } }
            }
        }
    }
    state.fieldDialog?.let { dialog ->
        NumberFieldDialog(
            dialog = dialog,
            onTextChanged = viewModel::onFieldTextChanged,
            onConfirm = viewModel::onFieldConfirmed,
            onDismiss = viewModel::onFieldDismissed,
        )
    }
}

@Composable
private fun Header(state: ArrangeState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    SheetHeader(
        doneLabel = state.doneLabel,
        onDone = viewModel::onArrangeDone,
        onCardClick = viewModel::onObjectsClicked,
        cardDescription = state.labels.menuA11y,
        trailing = { state.cloneMenu?.let { CloneMenuButton(it, viewModel) } },
    ) {
        // No colour square: the Filament tile below shows the filament.
        MiddleEllipsisText(text = state.title, modifier = Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(
            state.countLabel,
            fontSize = 13.sp,
            fontWeight = if (state.countAccent) FontWeight.Bold else FontWeight.Medium,
            color = if (state.countAccent) colors.primary else colors.onSurfaceVariant,
            maxLines = 1,
        )
        Icon(Icons.chevronUpDown, contentDescription = null, modifier = Modifier.size(14.dp), tint = colors.outline)
    }
}

/** "×12" pill of a clone group (instances.md AC9). */
@Composable
internal fun CountPill(label: String) {
    val colors = MaterialTheme.colorScheme
    Text(
        label,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = colors.primary,
        modifier = Modifier.background(colors.primary.copy(alpha = 0.1f), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** "…" next to the title of a selected clone (instances.md AC10): Make independent, Delete all clones, Delete this clone. */
@Composable
private fun CloneMenuButton(menu: de.crysxd.pocketknife.feature.arrange.CloneMenuState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { open = true },
            shape = CircleShape,
            color = colors.surfaceContainerHighest,
            modifier = Modifier.size(44.dp).semantics { contentDescription = menu.accessibilityLabel },
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.more, contentDescription = null, modifier = Modifier.size(20.dp)) }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(menu.header, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            DropdownMenuItem(
                text = {
                    Column {
                        Text(menu.makeIndependentLabel, fontSize = 16.sp)
                        Text(menu.makeIndependentSub, fontSize = 12.sp, color = colors.onSurfaceVariant)
                    }
                },
                leadingIcon = { Icon(Icons.unlink, contentDescription = null, modifier = Modifier.size(20.dp)) },
                onClick = {
                    open = false
                    viewModel.onMakeIndependent()
                },
            )
            DropdownMenuItem(
                text = { Text(menu.deleteAllLabel, fontSize = 16.sp) },
                leadingIcon = { Icon(Icons.trash, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp)) },
                onClick = {
                    open = false
                    viewModel.onDeleteAllClones()
                },
            )
            DropdownMenuItem(
                text = { Text(menu.deleteOthersLabel, fontSize = 16.sp) },
                leadingIcon = { Icon(Icons.trash, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp)) },
                onClick = {
                    open = false
                    viewModel.onDeleteOtherClones()
                },
            )
            DropdownMenuItem(
                text = { Text(menu.deleteThisLabel, fontSize = 16.sp) },
                leadingIcon = { Icon(Icons.trash, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp)) },
                onClick = {
                    open = false
                    viewModel.onDeleteThisClone()
                },
            )
        }
    }
}

/** One line, "abc...xyz.stl": keeps the end (extension). */
@Composable
internal fun MiddleEllipsisText(
    text: String,
    modifier: Modifier = Modifier,
    fontSize: androidx.compose.ui.unit.TextUnit,
    fontWeight: FontWeight? = null,
) {
    Text(text = middleTruncated(text), modifier = modifier, fontSize = fontSize, fontWeight = fontWeight, maxLines = 1, overflow = TextOverflow.Clip)
}

private fun middleTruncated(text: String, max: Int = 26): String =
    if (text.length <= max) text else text.take(max - 9) + "..." + text.takeLast(6)

@Composable
private fun Tools(state: ArrangeState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Filament (multi-plate AC33) and Settings (AC10) tiles side by side.
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                InfoTile(onClick = viewModel::onArrangeFilamentClicked, enabled = state.filament.enabled, a11y = state.filament.accessibilityLabel, label = state.filament.label, value = state.filament.value) {
                    SlotSwatch(colors = state.filament.colors, number = "", size = 20)
                }
                state.filament.picker?.let { SlotPickerMenu(picker = it, viewModel = viewModel) }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                InfoTile(onClick = viewModel::onModelSettingsOpened, enabled = true, a11y = null, label = state.labels.settingsLabel, value = state.settingsSummary) {
                    Icon(Icons.sliders, contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.primary)
                }
            }
        }
        state.toolRows.forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { ToolTile(it.tool, it.label, it.enabled, it.destructive, it.badge, it.dotLabel.takeIf { _ -> it.dot }, viewModel) }
                // Short rows keep the tile width of a full row.
                repeat(TOOLS_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        // instances.md AC5 / AC6: why Copy is disabled.
        state.toolNote?.let { note ->
            Row(modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.info, contentDescription = null, modifier = Modifier.size(16.dp).padding(top = 1.dp), tint = if (note.error) colors.error else colors.onSurfaceVariant)
                Text(note.text, fontSize = 13.sp, lineHeight = 18.sp, color = if (note.error) colors.error else colors.onSurfaceVariant)
            }
        }
    }
}

/** A label + value tile with a leading [icon] and a chevron (Filament / Settings, AC33 / AC10). */
@Composable
private fun InfoTile(onClick: () -> Unit, enabled: Boolean, a11y: String?, label: String, value: String, icon: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceContainerLowest,
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxSize().let { if (a11y != null) it.semantics { contentDescription = a11y } else it },
    ) {
        Row(
            modifier = Modifier.heightIn(min = 52.dp).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            icon()
            // Always two value lines high so the Filament and Settings tiles match, text centred vertically:
            // an invisible two-line copy reserves the height, the real text sits centred over it. Tight line heights: the theme's body
            // line height made the tiles much taller than the tool tiles.
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                Column(Modifier.alpha(0f)) {
                    Text(label, fontSize = 11.sp, lineHeight = 13.sp)
                    Text(value, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, minLines = 2, maxLines = 2)
                }
                Column {
                    Text(label, fontSize = 11.sp, lineHeight = 13.sp, color = colors.onSurfaceVariant)
                    Text(value, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Icon(Icons.chevronRight, contentDescription = null, modifier = Modifier.size(12.dp), tint = colors.outline)
        }
    }
}

@Composable
private fun RowScope.ToolTile(tool: ArrangeTool, label: String, enabled: Boolean, destructive: Boolean, badge: String?, dotLabel: String?, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    val icon = when (tool) {
        ArrangeTool.Move -> Icons.move
        ArrangeTool.Rotate -> Icons.rotateLeft
        ArrangeTool.LayOnFace -> Icons.layOnFace
        ArrangeTool.Paint -> Icons.brush
        ArrangeTool.Scale -> Icons.scale
        ArrangeTool.Copy -> Icons.duplicate
        ArrangeTool.Cut -> Icons.scissors
        ArrangeTool.Delete -> Icons.trash
    }
    val tint = colors.primary
    // The Pro badge hangs off the tile's top right corner (AC5), so it sits outside the clipped Surface.
    Box(Modifier.weight(1f).fillMaxHeight()) {
        Surface(
            onClick = { viewModel.onToolPicked(tool) },
            enabled = enabled,
            shape = RoundedCornerShape(14.dp),
            color = colors.surfaceContainerLowest,
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier.heightIn(min = 64.dp).padding(horizontal = 4.dp, vertical = 8.dp).alpha(if (enabled) 1f else 0.38f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp), tint = tint)
                Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = Color.Unspecified)
            }
        }
        // Painting AC3: small green dot while the object has paint.
        dotLabel?.let { a11y ->
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 7.dp, end = 9.dp)
                    .size(9.dp)
                    .background(Color(0xFF16A34A), CircleShape)
                    .border(1.5.dp, appPalette.card, CircleShape)
                    .semantics { contentDescription = a11y },
            )
        }
        badge?.let { ProBadgeCorner(label = it, modifier = Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-8).dp)) }
    }
}

/** "‹ Tools" + title, then the panel body. */
@Composable
private fun Panel(state: ArrangeState, viewModel: EditorViewModel, body: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 40.dp), contentAlignment = Alignment.Center) {
            Text(state.panelTitle, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            PillTextButton(
                onClick = viewModel::onBackToTools,
                modifier = Modifier.align(Alignment.CenterStart).heightIn(min = 40.dp),
                contentPadding = PaddingValues(end = 8.dp),
            ) {
                Icon(Icons.arrowLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(2.dp))
                Text(state.backToToolsLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
            }
        }
        body()
    }
}

@Composable
private fun MovePanel(state: ArrangeState, move: de.crysxd.pocketknife.feature.arrange.MovePanelState, viewModel: EditorViewModel) {
    val labels = state.labels
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Spacer(Modifier.size(48.dp))
                Pad(Icons.arrowUp, labels.nudgeUpA11y) { viewModel.onNudge(NudgeDirection.Up) }
                Spacer(Modifier.size(48.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pad(Icons.arrowLeft, labels.nudgeLeftA11y) { viewModel.onNudge(NudgeDirection.Left) }
                Pad(Icons.target, move.centerLabel, tint = MaterialTheme.colorScheme.primary, repeat = false) { viewModel.onCenter() }
                Pad(Icons.arrowRight, labels.nudgeRightA11y) { viewModel.onNudge(NudgeDirection.Right) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Spacer(Modifier.size(48.dp))
                Pad(Icons.arrowDown, labels.nudgeDownA11y) { viewModel.onNudge(NudgeDirection.Down) }
                Spacer(Modifier.size(48.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldBox(move.xField, viewModel)
            FieldBox(move.yField, viewModel)
            ActButton(move.stepLabel, modifier = Modifier.fillMaxWidth(), onClick = viewModel::onStepCycle)
        }
    }
}

@Composable
private fun RotatePanel(state: ArrangeState, rotate: de.crysxd.pocketknife.feature.arrange.RotatePanelState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    val active = rotate.axes.firstOrNull { it.active }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(20.dp))
                .border(1.dp, colors.outline, RoundedCornerShape(20.dp)),
        ) {
            rotate.axes.forEachIndexed { index, axis ->
                if (index > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(colors.outline))
                Surface(
                    onClick = { viewModel.onAxisPicked(axis.axis) },
                    shape = RoundedCornerShape(0.dp),
                    color = if (axis.active) colors.surfaceContainerLowest else Color.Transparent,
                    shadowElevation = if (axis.active) 1.dp else 0.dp,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    Box(Modifier.heightIn(min = 36.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "${axis.label} · ${axis.angleLabel}",
                            fontSize = 13.sp,
                            fontWeight = if (axis.active) FontWeight.Bold else FontWeight.Medium,
                            color = if (axis.accent) colors.primary else colors.onSurface,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pad(Icons.rotateLeft, state.labels.rotateLeftA11y) { viewModel.onRotate(+1) }
            Surface(
                onClick = { viewModel.onFieldEditStarted(rotate.valueField.field) },
                shape = RoundedCornerShape(12.dp),
                color = colors.surfaceContainerLowest,
                modifier = Modifier.weight(1f).semantics { contentDescription = rotate.valueField.a11y },
            ) {
                Row(
                    Modifier.heightIn(min = 44.dp).padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                ) {
                    Text(active?.hint.orEmpty(), fontSize = 12.sp, color = colors.onSurfaceVariant)
                    Text(rotate.valueField.value, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Pad(Icons.rotateRight, state.labels.rotateRightA11y) { viewModel.onRotate(-1) }
            ActButton(rotate.stepLabel, modifier = Modifier.widthIn(min = 64.dp), onClick = viewModel::onRotateStepCycle)
        }
        ActButton(rotate.resetLabel, enabled = rotate.resetEnabled, modifier = Modifier.fillMaxWidth(), onClick = viewModel::onResetRotation)
    }
}

@Composable
private fun ScalePanel(state: ArrangeState, scale: de.crysxd.pocketknife.feature.arrange.ScalePanelState, viewModel: EditorViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!scale.locked) {
            // Per-axis percent fields get the full width (three fields beside the - / + / step controls wrapped at large text).
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                scale.axisFields.forEach { FieldBox(it, viewModel, modifier = Modifier.weight(1f), compact = true) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pad(Icons.minus, state.labels.scaleDownA11y) { viewModel.onScaleStep(-1) }
            if (scale.locked) FieldBox(scale.uniformField, viewModel, modifier = Modifier.weight(1f), center = true) else Spacer(Modifier.weight(1f))
            Pad(Icons.plus, state.labels.scaleUpA11y) { viewModel.onScaleStep(+1) }
            ActButton(scale.stepLabel, modifier = Modifier.widthIn(min = 64.dp), onClick = viewModel::onScaleStepCycle)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            scale.sizeFields.forEach { FieldBox(it, viewModel, modifier = Modifier.weight(1f), compact = true) }
        }
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(scale.lockLabel, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Switch(checked = scale.locked, onCheckedChange = { viewModel.onLockToggled() })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ActButton(scale.fitLabel, modifier = Modifier.weight(1f), onClick = viewModel::onScaleToFit)
            ActButton(scale.resetLabel, enabled = scale.resetEnabled, modifier = Modifier.weight(1f), onClick = viewModel::onResetScale)
        }
    }
}

@Composable
private fun CopyPanel(state: ArrangeState, duplicate: de.crysxd.pocketknife.feature.arrange.CopyPanelState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(state.labels.copiesLabel, fontSize = 15.sp)
                // "Calculating copies…" with a spinner cross-fades into the count when it is worked out.
                AnimatedContent(
                    targetState = Triple(duplicate.hint, duplicate.hintError, duplicate.hintBusy),
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) using SizeTransform(clip = false) },
                    label = "copiesHint",
                ) { (hint, error, busy) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (busy) CircularProgressIndicator(modifier = Modifier.size(10.dp), strokeWidth = 1.5.dp, color = colors.onSurfaceVariant)
                        Text(hint, fontSize = 12.sp, color = if (error) colors.error else colors.onSurfaceVariant)
                    }
                }
            }
            Row(
                modifier = Modifier.heightIn(min = 44.dp).background(colors.surfaceContainerLowest, RoundedCornerShape(10.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StepperButton("−", state.labels.fewerCopiesA11y, duplicate.minusEnabled) { viewModel.onCopiesStep(-1) }
                Text(duplicate.copiesLabel, modifier = Modifier.widthIn(min = 32.dp), textAlign = TextAlign.Center, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                StepperButton("+", state.labels.moreCopiesA11y, duplicate.plusEnabled) { viewModel.onCopiesStep(+1) }
            }
        }
        // instances.md AC2: "Link copies" on adds clones, off independent copies.
        Row(
            modifier = Modifier.heightIn(min = 52.dp).padding(bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(duplicate.linkLabel, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(duplicate.linkSub, fontSize = 12.sp, lineHeight = 16.sp, color = colors.onSurfaceVariant)
            }
            Switch(
                checked = duplicate.linked,
                onCheckedChange = viewModel::onLinkCopiesChanged,
                modifier = Modifier.semantics { contentDescription = duplicate.linkLabel },
            )
        }
        // AC4: "Arrange after copy" runs Arrange all after Add.
        Row(
            modifier = Modifier.heightIn(min = 52.dp).padding(bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(duplicate.arrangeLabel, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(duplicate.arrangeSub, fontSize = 12.sp, lineHeight = 16.sp, color = colors.onSurfaceVariant)
            }
            Switch(
                checked = duplicate.arrangeAfter,
                onCheckedChange = viewModel::onArrangeAfterCopyChanged,
                modifier = Modifier.semantics { contentDescription = duplicate.arrangeLabel },
            )
        }
        // AC3: Fill bed (tonal) next to Add (filled).
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = viewModel::onFillBed,
                enabled = duplicate.fillEnabled,
                shape = CircleShape,
                color = colors.primaryContainer,
                contentColor = if (duplicate.fillEnabled || duplicate.fillBusy) colors.primary else colors.outline,
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    if (duplicate.fillBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.primary)
                    } else {
                        Icon(Icons.fillBed, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(duplicate.fillLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            Surface(
                onClick = viewModel::onAddCopies,
                enabled = duplicate.addEnabled,
                shape = CircleShape,
                color = if (duplicate.addEnabled) colors.primary else colors.primary.copy(alpha = 0.4f),
                contentColor = colors.onPrimary,
                modifier = Modifier.weight(1f),
            ) {
                Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                    Text(duplicate.addLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun StepperButton(symbol: String, a11y: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = Color.Transparent,
        modifier = Modifier.size(44.dp).semantics { contentDescription = a11y },
    ) {
        Box(contentAlignment = Alignment.Center) { Text(symbol, fontSize = 20.sp, modifier = Modifier.alpha(if (enabled) 1f else 0.38f)) }
    }
}

/** Round 48 dp pad button; [repeat]: holding repeats like the preview step buttons. */
@Composable
private fun Pad(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    repeat: Boolean = true,
    onStep: () -> Unit,
) {
    val currentOnStep by rememberUpdatedState(onStep)
    Box(
        modifier = Modifier
            .size(48.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
            .semantics { this.contentDescription = contentDescription; role = Role.Button }
            .holdToRepeat(repeat = repeat) { currentOnStep() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = tint)
    }
}

/** Tap = one step; holding repeats, getting faster (nudge, rotate, preview steps). */
internal fun Modifier.holdToRepeat(
    enabled: Boolean = true,
    repeat: Boolean = true,
    onStep: () -> Unit,
): Modifier = pointerInput(enabled, repeat) {
    coroutineScope {
        awaitEachGesture {
            awaitFirstDown()
            if (!enabled) return@awaitEachGesture
            onStep()
            val job = if (repeat) {
                launch {
                    delay(400)
                    var interval = 120L
                    while (true) {
                        onStep()
                        delay(interval)
                        interval = (interval * 0.85).toLong().coerceAtLeast(16)
                    }
                }
            } else {
                null
            }
            waitForUpOrCancellation()
            job?.cancel()
        }
    }
}

/** Tonal 44 dp button. */
@Composable
private fun ActButton(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = modifier,
    ) {
        Box(Modifier.heightIn(min = 44.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.alpha(if (enabled) 1f else 0.38f))
        }
    }
}

/** White tappable value box; opens the numeric field dialog. */
@Composable
private fun FieldBox(
    field: ArrangeFieldState,
    viewModel: EditorViewModel,
    modifier: Modifier = Modifier,
    center: Boolean = false,
    compact: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { viewModel.onFieldEditStarted(field.field) },
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceContainerLowest,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = field.a11y },
    ) {
        Row(
            modifier = Modifier.heightIn(min = 44.dp).padding(horizontal = if (compact) 6.dp else 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (center) Arrangement.Center else Arrangement.SpaceBetween,
        ) {
            if (field.label.isNotEmpty()) {
                Text(field.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant)
                if (compact) Spacer(Modifier.width(4.dp))
            }
            Text(
                field.value,
                fontSize = if (center) 16.sp else 14.sp,
                fontWeight = if (center) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = if (compact) TextAlign.End else TextAlign.Start,
                maxLines = 1,
                softWrap = false,
                modifier = if (compact) Modifier.weight(1f, fill = false) else Modifier,
            )
        }
    }
}
