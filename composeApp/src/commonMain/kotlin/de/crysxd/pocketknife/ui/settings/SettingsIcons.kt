package de.crysxd.pocketknife.ui.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Line icons of the settings editor (24 dp, 2 dp stroke, like `ui/theme/Icons`). Section icons are keyed by `SectionIcon` name. */
internal object SettingsIcons {
    val close = icon {
        moveTo(6f, 6f); lineTo(18f, 18f)
        moveTo(18f, 6f); lineTo(6f, 18f)
    }

    val info = icon {
        moveTo(21f, 12f)
        arcTo(9f, 9f, 0f, false, true, 3f, 12f)
        arcTo(9f, 9f, 0f, false, true, 21f, 12f)
        moveTo(12f, 11f); lineTo(12f, 16.5f)
        moveTo(12f, 7.6f); lineTo(12.01f, 7.6f)
    }

    val listLines = icon {
        moveTo(4f, 7f); lineTo(20f, 7f)
        moveTo(4f, 12f); lineTo(14f, 12f)
        moveTo(4f, 17f); lineTo(10f, 17f)
    }

    val chevronDown = icon { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) }
    val chevronRight = icon { moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f) }
    val upDown = icon {
        moveTo(8f, 10f); lineTo(12f, 6f); lineTo(16f, 10f)
        moveTo(8f, 14f); lineTo(12f, 18f); lineTo(16f, 14f)
    }
    /** Reset arrow: a counterclockwise arc with the arrow head top left (like iOS `arrow.counterclockwise`). */
    val reset = icon {
        moveTo(3f, 12f)
        arcTo(9f, 9f, 0f, true, false, 12f, 3f)
        arcTo(9.75f, 9.75f, 0f, false, false, 5.26f, 5.74f)
        lineTo(3f, 8f)
        moveTo(3f, 3f); lineTo(3f, 8f); lineTo(8f, 8f)
    }
    val minus = icon { moveTo(5f, 12f); lineTo(19f, 12f) }
    val check = icon { moveTo(5f, 12.5f); lineTo(10f, 17f); lineTo(19f, 7.5f) }

    private val sections: Map<String, ImageVector> = mapOf(
        "Bed" to icon {
            moveTo(4f, 5f); lineTo(20f, 5f); lineTo(20f, 19f); lineTo(4f, 19f); close()
            moveTo(4f, 10f); lineTo(20f, 10f)
        },
        "Motion" to icon {
            moveTo(4f, 12f); lineTo(14f, 12f)
            moveTo(10f, 7f); lineTo(15f, 12f); lineTo(10f, 17f)
            moveTo(19f, 6f); lineTo(19f, 18f)
        },
        "Extruder" to icon {
            moveTo(8f, 4f); lineTo(16f, 4f); lineTo(16f, 12f); lineTo(12f, 18f); lineTo(8f, 12f); close()
            moveTo(12f, 18f); lineTo(12f, 21f)
        },
        "Temperature" to icon {
            moveTo(10f, 14f); lineTo(10f, 5f)
            arcTo(2f, 2f, 0f, false, true, 14f, 5f); lineTo(14f, 14f)
            arcTo(4f, 4f, 0f, true, true, 10f, 14f)
        },
        "Quality" to icon {
            moveTo(5f, 8f); lineTo(19f, 8f)
            moveTo(5f, 12f); lineTo(19f, 12f)
            moveTo(5f, 16f); lineTo(19f, 16f)
        },
        "Strength" to icon {
            moveTo(4f, 4f); lineTo(20f, 4f); lineTo(20f, 20f); lineTo(4f, 20f); close()
            moveTo(12f, 4f); lineTo(12f, 20f)
            moveTo(4f, 12f); lineTo(20f, 12f)
        },
        "Support" to icon {
            moveTo(5f, 20f); lineTo(5f, 10f)
            arcTo(7f, 7f, 0f, false, true, 19f, 10f); lineTo(19f, 20f)
            moveTo(9f, 20f); lineTo(9f, 12f)
            arcTo(3f, 3f, 0f, false, true, 15f, 12f); lineTo(15f, 20f)
        },
        "Speed" to icon {
            moveTo(4f, 17f)
            arcTo(8f, 8f, 0f, true, true, 20f, 17f)
            moveTo(12f, 13f); lineTo(16f, 8f)
        },
        "Gcode" to icon {
            moveTo(8f, 8f); lineTo(4f, 12f); lineTo(8f, 16f)
            moveTo(16f, 8f); lineTo(20f, 12f); lineTo(16f, 16f)
            moveTo(13f, 6f); lineTo(11f, 18f)
        },
        "Notes" to icon {
            moveTo(6f, 4f); lineTo(18f, 4f); lineTo(18f, 20f); lineTo(6f, 20f); close()
            moveTo(9f, 9f); lineTo(15f, 9f)
            moveTo(9f, 13f); lineTo(15f, 13f)
        },
        "Info" to icon {
            moveTo(21f, 12f)
            arcTo(9f, 9f, 0f, false, true, 3f, 12f)
            arcTo(9f, 9f, 0f, false, true, 21f, 12f)
            moveTo(12f, 11f); lineTo(12f, 16.5f)
            moveTo(12f, 7.6f); lineTo(12.01f, 7.6f)
        },
    )

    private val dots = icon {
        moveTo(5f, 12f); lineTo(5.01f, 12f)
        moveTo(12f, 12f); lineTo(12.01f, 12f)
        moveTo(19f, 12f); lineTo(19.01f, 12f)
    }

    fun section(name: String?): ImageVector = sections[name] ?: dots

    private val fromPathCache = HashMap<String, ImageVector>()

    /** Icon from SVG path data (`SectionSummary.iconPath`: 24 x 24 viewBox, 1.9 stroke, round). */
    fun fromPath(data: String): ImageVector = fromPathCache.getOrPut(data) {
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(data),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
    }

    private fun icon(block: PathBuilder.() -> Unit): ImageVector = ImageVector.Builder(
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = block,
    ).build()
}
