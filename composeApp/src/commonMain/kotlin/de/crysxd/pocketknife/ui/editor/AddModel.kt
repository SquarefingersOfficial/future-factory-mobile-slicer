package de.crysxd.pocketknife.ui.editor

import de.crysxd.pocketknife.ui.theme.appPalette
import de.crysxd.pocketknife.ui.theme.AccentButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.editor.AddButtonState
import de.crysxd.pocketknife.feature.editor.AddSource
import de.crysxd.pocketknife.feature.editor.AddSourceSheetState
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.PillTextButton
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The filled "Add model" button (multi-plate AC32: bottom of the Objects sheet / card and the empty-plate card); opens the add sheet. */
@Composable
internal fun AddModelButton(state: AddButtonState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AccentButton(
        onClick = onClick,
        enabled = state.enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp).semantics { contentDescription = state.accessibilityLabel },
        contentPadding = PaddingValues(horizontal = 32.dp),
    ) {
        Icon(Icons.plus, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(state.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Explanation sheet of an add source (spec add-model AC3 to AC6). Main button → [onContinue]; Not now, swipe down,
 * back and tap outside → [onDismiss].
 */
@Composable
internal fun AddSourceSheet(
    state: AddSourceSheetState?,
    onToggleDontShow: () -> Unit,
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
) {
    var last by remember { mutableStateOf(state) }
    if (state != null) last = state
    BackEffect(enabled = state != null, onBack = onDismiss)

    AnimatedVisibility(visible = state != null, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.3f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(visible = state != null, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            last?.let { SheetContent(state = it, onToggleDontShow = onToggleDontShow, onContinue = onContinue, onDismiss = onDismiss) }
        }
    }
}

@Composable
private fun SheetContent(state: AddSourceSheetState, onToggleDontShow: () -> Unit, onContinue: () -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val dismissPx = with(density) { 120.dp.toPx() }
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    Column(
        modifier = Modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .offset { IntOffset(0, drag.value.roundToInt()) }
            .shadow(8.dp, shape)
            .background(colors.surfaceContainer, shape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {} // swallow taps
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { delta -> scope.launch { drag.snapTo((drag.value + delta).coerceAtLeast(0f)) } },
                onDragStopped = { velocity -> if (drag.value > dismissPx || velocity > 1500f) onDismiss() else drag.animateTo(0f) },
            )
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).height(20.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = 32.dp, height = 4.dp).background(colors.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp)))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(colors.primaryContainer, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                Icon(state.source.icon(), contentDescription = null, tint = colors.primary, modifier = Modifier.size(24.dp))
            }
            Text(state.title, fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = colors.onSurface)
        }
        Text(state.message, fontSize = 15.sp, lineHeight = 22.sp, color = colors.onSurfaceVariant)
        Column(Modifier.fillMaxWidth().background(appPalette.card, RoundedCornerShape(16.dp))) {
            state.steps.forEachIndexed { i, step ->
                if (i > 0) HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant)
                Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(28.dp).background(colors.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                        Text(step.number, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colors.primary)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(step.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colors.onSurface)
                        Text(step.detail, fontSize = 13.sp, lineHeight = 17.sp, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .toggleable(value = state.dontShowChecked, role = Role.Checkbox, onValueChange = { onToggleDontShow() }),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = state.dontShowChecked, onCheckedChange = null, modifier = Modifier.padding(start = 4.dp, end = 12.dp))
            Text(state.dontShowLabel, fontSize = 15.sp, color = colors.onSurface)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AccentButton(
                onClick = onContinue,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) {
                Text(state.continueLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            PillTextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(44.dp)) {
                Text(state.notNowLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
            }
        }
    }
}

internal fun AddSource.icon(): ImageVector = when (this) {
    AddSource.File -> Icons.folder
    AddSource.Paste -> Icons.clipboard
    else -> Icons.globe
}
