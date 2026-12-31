package de.crysxd.pocketknife.ui.editor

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.editor.ExplainerIcon
import de.crysxd.pocketknife.feature.editor.NotificationExplainerState
import de.crysxd.pocketknife.ui.theme.Icons
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * "Slice in the background" explainer before the system notification prompt (spec background-slicing AC1).
 * Phone: bottom sheet. Tablet: width capped, exact layout later.
 * Allow → [onAllow]; Not now, swipe down, back and tap outside → [onDismiss].
 */
@Composable
fun NotificationExplainerSheet(
    state: NotificationExplainerState?,
    onAllow: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Keep the last content while the exit animation runs.
    var last by remember { mutableStateOf(state) }
    if (state != null) last = state
    BackEffect(enabled = state != null, onBack = onDismiss)

    AnimatedVisibility(visible = state != null, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.32f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = state != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            last?.let { content -> SheetContent(state = content, onAllow = onAllow, onDismiss = onDismiss) }
        }
    }
}

@Composable
private fun SheetContent(state: NotificationExplainerState, onAllow: () -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val dismissPx = with(density) { 120.dp.toPx() }

    Column(
        modifier = Modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .offset { IntOffset(0, drag.value.roundToInt()) }
            .shadow(24.dp, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(colors.surfaceContainer, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {} // swallow taps
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { delta -> scope.launch { drag.snapTo((drag.value + delta).coerceAtLeast(0f)) } },
                onDragStopped = { velocity ->
                    if (drag.value > dismissPx || velocity > 1500f) onDismiss() else drag.animateTo(0f)
                },
            )
            .navigationBarsPadding()
            .padding(start = 28.dp, end = 28.dp, top = 12.dp, bottom = 30.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .size(width = 36.dp, height = 5.dp)
                .background(Color.Black.copy(alpha = 0.18f), RoundedCornerShape(3.dp)),
        )
        Illustration(state)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(state.title, style = MaterialTheme.typography.headlineSmall, color = colors.onSurface)
            Text(state.message, fontSize = 15.sp, lineHeight = 22.sp, color = colors.onSurfaceVariant)
        }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            state.bullets.forEach { bullet ->
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        Modifier.size(36.dp).background(colors.surfaceContainerHighest, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(bullet.icon.vector(), contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(bullet.title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                        Text(bullet.text, fontSize = 13.sp, lineHeight = 17.sp, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Spacer(Modifier.height(0.dp))
            AccentButton(
                onClick = onAllow,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) {
                Text(state.allowLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            PillTextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(44.dp)) {
                Text(state.notNowLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
            }
            Text(
                state.footnote,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Dark lock screen with the notification the user will get. */
@Composable
private fun Illustration(state: NotificationExplainerState) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(128.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF3A3D44), Color(0xFF17181B)))),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(start = 34.dp, end = 34.dp, top = 18.dp)
                .fillMaxWidth()
                .height(44.dp)
                .background(Color.White.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
        )
        Row(
            modifier = Modifier
                .padding(top = 16.dp)
                .fillMaxWidth(0.82f)
                .shadow(12.dp, RoundedCornerShape(18.dp))
                .background(Color.White.copy(alpha = 0.92f), RoundedCornerShape(18.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconImage(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row {
                    Text(state.previewApp, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF6C6C70), modifier = Modifier.weight(1f))
                    Text(state.previewTime, fontSize = 12.sp, lineHeight = 15.sp, color = Color(0xFF6C6C70))
                }
                Text(state.previewTitle, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1C1C1E))
                Text(state.previewText, fontSize = 12.5.sp, lineHeight = 16.sp, color = Color(0xFF3C3C43), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun ExplainerIcon.vector(): ImageVector = when (this) {
    ExplainerIcon.Phone -> Icons.phone
    ExplainerIcon.Bell -> Icons.bell
    ExplainerIcon.Shield -> Icons.shield
}
