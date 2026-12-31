package de.crysxd.pocketknife.ui.editor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.editor.EditorState
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.ui.theme.AccentButton
import de.crysxd.pocketknife.ui.theme.Shapes

/**
 * The split view's hint, warning, Slice button or progress card in the canvas' lower right corner (tablet-layout AC22). Stateless.
 * Mirror: iosApp/Editor/CornerAction.swift
 */
@Composable
internal fun CornerAction(state: EditorState, viewModel: EditorViewModel, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = state,
        contentKey = { it.cornerKind() },
        contentAlignment = Alignment.BottomEnd,
        transitionSpec = {
            (fadeIn(tween(240)) + scaleIn(initialScale = 0.92f, transformOrigin = TransformOrigin(1f, 1f))) togetherWith fadeOut(tween(140)) using
                SizeTransform(clip = false)
        },
        modifier = modifier,
        label = "corner-action",
    ) { s ->
        if (!s.actionInCorner) return@AnimatedContent
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            s.hint?.let { hint ->
                Surface(shape = Shapes.row, color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.widthIn(max = 360.dp)) {
                    Text(
                        hint,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontSize = 13.sp,
                        textAlign = TextAlign.End,
                    )
                }
            }
            s.warning?.let { warning -> Column(Modifier.widthIn(max = 360.dp)) { PlateWarning(state = s, warning = warning, viewModel = viewModel) } }
            s.sliceButton?.takeIf { it.split }?.let { SplitSliceButton(button = it, viewModel = viewModel, fullWidth = false) }
            s.sliceButton?.takeIf { !it.split }?.let { button ->
                AccentButton(
                    onClick = viewModel::onSliceClicked,
                    enabled = button.enabled,
                    modifier = Modifier.height(52.dp),
                    contentPadding = PaddingValues(horizontal = 32.dp),
                ) {
                    Text(button.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            // Live values from the current state: the snapshot only decides which piece shows.
            if (s.progress != null) state.progress?.let { Column(Modifier.width(320.dp)) { ProgressCard(it, onCancel = viewModel::onCancelClicked) } }
        }
    }
}

/** Which corner content is shown (animation key only). */
private fun EditorState.cornerKind(): String = when {
    !actionInCorner -> "none"
    progress != null -> "progress"
    sliceButton != null -> "slice"
    else -> listOfNotNull(hint, warning).joinToString()
}
