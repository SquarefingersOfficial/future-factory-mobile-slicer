package de.crysxd.pocketknife.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.crysxd.pocketknife.feature.editor.CubeFace

/**
 * Isometric cube from the design (camera views). [face] is highlighted: filled with [accent], or dashed when
 * [hidden] (face on the far side). No face = plain outline (the cube button).
 */
@Composable
fun CubeIcon(
    color: Color,
    accent: Color,
    modifier: Modifier = Modifier,
    face: CubeFace? = null,
    hidden: Boolean = false,
    size: Dp = 20.dp,
) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 24f
        fun p(x: Float, y: Float) = Offset(x * s, y * s)
        fun poly(points: List<Offset>) = Path().apply {
            moveTo(points[0].x, points[0].y)
            points.drop(1).forEach { lineTo(it.x, it.y) }
            close()
        }
        val top = poly(listOf(p(12f, 3f), p(20f, 7.5f), p(12f, 12f), p(4f, 7.5f)))
        val left = poly(listOf(p(4f, 7.5f), p(12f, 12f), p(12f, 21f), p(4f, 16.5f)))
        val right = poly(listOf(p(12f, 12f), p(20f, 7.5f), p(20f, 16.5f), p(12f, 21f)))
        val highlighted = when (face) {
            CubeFace.Top -> top
            CubeFace.Left -> left
            CubeFace.Right -> right
            null -> null
        }
        if (highlighted != null && !hidden) drawPath(highlighted, accent)
        val stroke = Stroke(width = 1.6f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        listOf(top, left, right).forEach { drawPath(it, color, style = stroke) }
        if (highlighted != null && hidden) {
            drawPath(
                highlighted,
                accent,
                style = Stroke(width = 1.6f * s, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.5f * s, 2f * s)), join = StrokeJoin.Round),
            )
        }
    }
}
