package de.crysxd.pocketknife.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.editor.PrimeTowerState
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.PillTextButton

/**
 * The prime tower panel (multi-color AC17, AC18): takes the Slice button's place while the tower is selected.
 * Stateless: renders [PrimeTowerState], forwards intents. Mirror: iosApp/Editor/TowerPanel.swift
 */
@Composable
internal fun TowerPanel(
    state: PrimeTowerState,
    viewModel: EditorViewModel,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    SheetCard(modifier = modifier.semantics { contentDescription = state.accessibilityLabel }) {
        // Header and error banner share one slot so a hidden banner leaves no extra gap.
        Column {
        // Same header as the Arrange sheet (shared SheetHeader).
        SheetHeader(doneLabel = state.doneLabel, onDone = viewModel::onTowerDone) {
            Icon(
                Icons.layers,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = animateColorAsState(if (state.error) colors.error else colors.primary, tween(TOWER_ANIM_MS)).value,
            )
            Column(Modifier.weight(1f)) {
                Text(state.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(state.subtitle, fontSize = 13.sp, color = animateColorAsState(if (state.error) colors.error else colors.onSurfaceVariant, tween(TOWER_ANIM_MS)).value, maxLines = 1)
            }
        }
        // Keep the last text while the banner animates out.
        var shownError by remember { mutableStateOf(state.errorText) }
        state.errorText?.let { shownError = it }
        AnimatedVisibility(visible = state.errorText != null, enter = towerEnter, exit = towerExit) {
            val text = shownError ?: return@AnimatedVisibility
            // The banner and its action are one animated view; the button sits inside the red area, right aligned.
            Surface(modifier = Modifier.padding(top = 8.dp), shape = RoundedCornerShape(14.dp), color = colors.errorContainer) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(text, modifier = Modifier.padding(end = 6.dp), color = colors.onErrorContainer, fontSize = 14.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        PillTextButton(
                            onClick = viewModel::onTowerPlaceAutomatically,
                            modifier = Modifier.heightIn(min = 44.dp),
                            color = colors.error,
                        ) {
                            Text(state.placeLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        }
        Surface(shape = RoundedCornerShape(14.dp), color = colors.surfaceContainerLowest, shadowElevation = 1.dp) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(state.title, fontSize = 15.sp)
                        Text(state.switchHint, fontSize = 12.sp, color = colors.onSurfaceVariant)
                    }
                    Switch(
                        checked = state.on,
                        onCheckedChange = { viewModel.onTowerSwitchToggled() },
                        modifier = Modifier.semantics { contentDescription = state.title },
                    )
                }
                HorizontalDivider(color = colors.outlineVariant)
                TowerWallRow(state = state, onSelected = viewModel::onTowerWallTypeSelected)
                HorizontalDivider(color = colors.outlineVariant)
                AnimatedVisibility(visible = state.widthShown, enter = towerEnter, exit = towerExit) {
                    Column {
                        Stepper(
                            title = state.widthTitle,
                            value = state.widthValue,
                            minusLabel = state.narrowerA11y,
                            plusLabel = state.widerA11y,
                            canMinus = state.canNarrower,
                            canPlus = state.canWider,
                            onMinus = { viewModel.onTowerWidthStepped(-1) },
                            onPlus = { viewModel.onTowerWidthStepped(1) },
                        )
                        HorizontalDivider(color = colors.outlineVariant)
                    }
                }
                Stepper(
                    title = state.brimTitle,
                    value = state.brimValue,
                    minusLabel = state.smallerA11y,
                    plusLabel = state.biggerA11y,
                    canMinus = state.canSmaller,
                    canPlus = state.canBigger,
                    onMinus = { viewModel.onTowerBrimStepped(-1) },
                    onPlus = { viewModel.onTowerBrimStepped(1) },
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            PillTextButton(onClick = viewModel::onTowerAllSettingsClicked, modifier = Modifier.heightIn(min = 44.dp)) {
                Text(state.allSettingsLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Icon(Icons.chevronRight, contentDescription = null, modifier = Modifier.padding(start = 4.dp).size(14.dp))
            }
        }
    }
}

/** "Wall type" row (Rib / Rectangle / Cone): the value opens a dropdown. Shared with the Multi color settings tab. */
@Composable
internal fun TowerWallRow(
    state: PrimeTowerState,
    onSelected: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(state.wallTitle, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Box {
            PillTextButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = state.wallA11y }) {
                Text(state.wallValue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Icon(Icons.chevronRight, contentDescription = null, modifier = Modifier.padding(start = 4.dp).size(14.dp))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                state.wallOptions.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label, fontSize = 16.sp, fontWeight = if (option.selected) FontWeight.SemiBold else FontWeight.Normal) },
                        onClick = {
                            open = false
                            onSelected(option.id)
                        },
                    )
                }
            }
        }
    }
}

private const val TOWER_ANIM_MS = 250
internal val towerEnter = expandVertically(tween(TOWER_ANIM_MS)) + fadeIn(tween(TOWER_ANIM_MS))
internal val towerExit = shrinkVertically(tween(TOWER_ANIM_MS)) + fadeOut(tween(TOWER_ANIM_MS))

@Composable
internal fun Stepper(
    title: String,
    value: String,
    minusLabel: String,
    plusLabel: String,
    canMinus: Boolean,
    canPlus: Boolean,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, fontSize = 15.sp, modifier = Modifier.weight(1f))
        PillTextButton(onClick = onMinus, enabled = canMinus, modifier = Modifier.semantics { contentDescription = minusLabel }) {
            Text("−", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(
            value,
            modifier = Modifier.widthIn(min = 56.dp),
            textAlign = TextAlign.Center,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        PillTextButton(onClick = onPlus, enabled = canPlus, modifier = Modifier.semantics { contentDescription = plusLabel }) {
            Text("+", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
