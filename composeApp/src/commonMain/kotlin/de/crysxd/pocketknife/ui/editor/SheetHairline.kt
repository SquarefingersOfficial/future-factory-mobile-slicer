package de.crysxd.pocketknife.ui.editor

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/**
 * Hairline under a sheet title that fades in once the list has scrolled under the title edge; it masks the hard clip of the rows.
 * [bleed] widens it over the sheet's horizontal padding so it spans the full sheet width.
 */
@Composable
internal fun SheetHairline(visible: Boolean, bleed: androidx.compose.ui.unit.Dp = 0.dp) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, animationSpec = tween(200), label = "sheetHairline")
    Box(
        Modifier
            .layout { measurable, constraints ->
                val extra = bleed.roundToPx()
                val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth + 2 * extra, 0.5.dp.roundToPx().coerceAtLeast(1)))
                layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
            }
            .alpha(alpha)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}
