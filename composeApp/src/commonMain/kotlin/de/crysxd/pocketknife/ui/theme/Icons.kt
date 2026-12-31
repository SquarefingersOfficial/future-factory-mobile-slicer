package de.crysxd.pocketknife.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Line icons (24 dp, 2 dp stroke), drawn in code to avoid the material-icons artifact. */
object Icons {
    val plus = icon {
        moveTo(12f, 5f); lineTo(12f, 19f)
        moveTo(5f, 12f); lineTo(19f, 12f)
    }

    val close = icon {
        moveTo(6f, 6f); lineTo(18f, 18f)
        moveTo(18f, 6f); lineTo(6f, 18f)
    }

    val back = icon {
        moveTo(19f, 12f); lineTo(5f, 12f)
        moveTo(11f, 6f); lineTo(5f, 12f); lineTo(11f, 18f)
    }

    val chevronUp = icon { moveTo(6f, 15f); lineTo(12f, 9f); lineTo(18f, 15f) }
    val chevronDown = icon { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) }
    val chevronLeft = icon { moveTo(15f, 6f); lineTo(9f, 12f); lineTo(15f, 18f) }
    val chevronRight = icon { moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f) }

    val layers = icon {
        moveTo(12f, 4f); lineTo(20f, 8.5f); lineTo(12f, 13f); lineTo(4f, 8.5f); close()
        moveTo(4f, 12.5f); lineTo(12f, 17f); lineTo(20f, 12.5f)
        moveTo(4f, 16.5f); lineTo(12f, 21f); lineTo(20f, 16.5f)
    }

    val printer = icon {
        moveTo(5f, 4f); lineTo(19f, 4f); lineTo(19f, 20f); lineTo(5f, 20f); close()
        moveTo(5f, 8f); lineTo(19f, 8f)
        moveTo(12f, 10.5f); lineTo(12f, 15f)
        moveTo(9.5f, 12.5f); lineTo(12f, 15f); lineTo(14.5f, 12.5f)
    }

    val sliders = icon {
        moveTo(4f, 8f); lineTo(20f, 8f)
        moveTo(4f, 16f); lineTo(20f, 16f)
        moveTo(9f, 6f); lineTo(9f, 10f)
        moveTo(15f, 14f); lineTo(15f, 18f)
    }

    /** Two arrows chasing each other: "switched" (filament switch toast). */
    val swap = icon {
        moveTo(17f, 1f); lineTo(21f, 5f); lineTo(17f, 9f)
        moveTo(3f, 11f); lineTo(3f, 9f)
        arcTo(4f, 4f, 0f, false, true, 7f, 5f); lineTo(21f, 5f)
        moveTo(7f, 23f); lineTo(3f, 19f); lineTo(7f, 15f)
        moveTo(21f, 13f); lineTo(21f, 15f)
        arcTo(4f, 4f, 0f, false, true, 17f, 19f); lineTo(3f, 19f)
    }

    val pause = icon {
        moveTo(9f, 5f); lineTo(9f, 19f)
        moveTo(15f, 5f); lineTo(15f, 19f)
    }

    /** `</>` of the custom G-code item. */
    val code = icon {
        moveTo(8f, 7f); lineTo(3f, 12f); lineTo(8f, 17f)
        moveTo(16f, 7f); lineTo(21f, 12f); lineTo(16f, 17f)
        moveTo(14f, 4f); lineTo(10f, 20f)
    }

    val check = icon {
        moveTo(5f, 12.5f); lineTo(10f, 17f); lineTo(19f, 7.5f)
    }

    val print = icon {
        moveTo(12f, 4f); lineTo(12f, 15f)
        moveTo(7.5f, 10.5f); lineTo(12f, 15f); lineTo(16.5f, 10.5f)
        moveTo(5f, 19f); lineTo(19f, 19f)
    }

    /** Explainer bullets (design: "Slice in the background"). */
    val phone = icon {
        moveTo(9f, 2f); lineTo(15f, 2f)
        arcTo(3f, 3f, 0f, false, true, 18f, 5f); lineTo(18f, 19f)
        arcTo(3f, 3f, 0f, false, true, 15f, 22f); lineTo(9f, 22f)
        arcTo(3f, 3f, 0f, false, true, 6f, 19f); lineTo(6f, 5f)
        arcTo(3f, 3f, 0f, false, true, 9f, 2f); close()
        moveTo(11f, 18f); lineTo(13f, 18f)
    }

    val bell = icon {
        moveTo(6f, 8f)
        arcTo(6f, 6f, 0f, false, true, 18f, 8f)
        curveTo(18f, 15f, 21f, 17f, 21f, 17f); lineTo(3f, 17f)
        curveTo(3f, 17f, 6f, 15f, 6f, 8f)
        moveTo(10.3f, 21f); curveTo(11f, 22.3f, 13f, 22.3f, 13.7f, 21f)
    }

    val shield = icon {
        moveTo(12f, 22f); curveTo(12f, 22f, 20f, 18f, 20f, 12f); lineTo(20f, 5f); lineTo(12f, 2f); lineTo(4f, 5f); lineTo(4f, 12f)
        curveTo(4f, 18f, 12f, 22f, 12f, 22f); close()
    }

    val search = icon {
        moveTo(18f, 11f)
        arcTo(7f, 7f, 0f, false, true, 4f, 11f)
        arcTo(7f, 7f, 0f, false, true, 18f, 11f)
        moveTo(20f, 20f); lineTo(16f, 16f)
    }

    val sort = icon {
        moveTo(7f, 9f); lineTo(12f, 4f); lineTo(17f, 9f)
        moveTo(7f, 15f); lineTo(12f, 20f); lineTo(17f, 15f)
    }

    /** Three dots (zero-length round-capped strokes). */
    val more = icon {
        moveTo(5f, 12f); lineTo(5.01f, 12f)
        moveTo(12f, 12f); lineTo(12.01f, 12f)
        moveTo(19f, 12f); lineTo(19.01f, 12f)
    }

    val download = icon {
        moveTo(12f, 3f); lineTo(12f, 15f)
        moveTo(7f, 10f); lineTo(12f, 15f); lineTo(17f, 10f)
        moveTo(4f, 19f); lineTo(20f, 19f)
    }

    val pencil = icon {
        moveTo(4f, 20f); lineTo(8f, 20f); lineTo(19f, 9f); lineTo(15f, 5f); lineTo(4f, 16f); close()
    }

    val duplicate = icon {
        moveTo(10f, 8f); lineTo(18f, 8f); lineTo(20f, 10f); lineTo(20f, 18f); lineTo(18f, 20f); lineTo(10f, 20f); lineTo(8f, 18f); lineTo(8f, 10f); close()
        moveTo(16f, 8f); lineTo(16f, 5f); lineTo(15f, 4f); lineTo(5f, 4f); lineTo(4f, 5f); lineTo(4f, 15f); lineTo(5f, 16f); lineTo(8f, 16f)
    }

    val share = icon {
        moveTo(12f, 15f); lineTo(12f, 3f)
        moveTo(7f, 8f); lineTo(12f, 3f); lineTo(17f, 8f)
        moveTo(5f, 13f); lineTo(5f, 20f); lineTo(19f, 20f); lineTo(19f, 13f)
    }

    /** Circle with "!" (note under the Arrange tools, instances.md AC5 / AC6). */
    val info = icon {
        moveTo(12f, 3f); arcTo(9f, 9f, 0f, true, true, 11.99f, 3f); close()
        moveTo(12f, 8f); lineTo(12f, 13f)
        moveTo(12f, 16.5f); lineTo(12.01f, 16.5f)
    }

    /** Make independent (instances.md AC10): broken link. */
    val unlink = icon {
        moveTo(9f, 15f); lineTo(15f, 9f)
        moveTo(10.5f, 6.5f); lineTo(12f, 5f); arcTo(4.2f, 4.2f, 0f, false, true, 18f, 11f); lineTo(16.5f, 12.5f)
        moveTo(13.5f, 17.5f); lineTo(12f, 19f); arcTo(4.2f, 4.2f, 0f, false, true, 6f, 13f); lineTo(7.5f, 11.5f)
        moveTo(4f, 4f); lineTo(6f, 6f)
        moveTo(18f, 18f); lineTo(20f, 20f)
    }

    /** Fill bed (instances.md): 3 x 3 grid of small squares. */
    val fillBed = icon {
        for (y in listOf(4f, 10f, 16f)) for (x in listOf(4f, 10f, 16f)) {
            moveTo(x, y); lineTo(x + 4f, y); lineTo(x + 4f, y + 4f); lineTo(x, y + 4f); close()
        }
    }

    val trash = icon {
        moveTo(4f, 7f); lineTo(20f, 7f)
        moveTo(10f, 11f); lineTo(10f, 17f)
        moveTo(14f, 11f); lineTo(14f, 17f)
        moveTo(6f, 7f); lineTo(7f, 20f); lineTo(17f, 20f); lineTo(18f, 7f)
        moveTo(9f, 7f); lineTo(9f, 4f); lineTo(15f, 4f); lineTo(15f, 7f)
    }

    /** Arrange all: four rounded squares. */
    val arrangeAll = svg(square(3, 3), square(14, 3), square(3, 14), square(14, 14))
    val move = svg("M12 3v18M3 12h18", "m9 6 3-3 3 3M9 18l3 3 3-3M6 9l-3 3 3 3M18 9l3 3-3 3")
    val rotateLeft = svg("M3 12a9 9 0 1 0 3-6.7", "M3 4v5h5")
    val rotateRight = svg("M21 12a9 9 0 1 1-3-6.7", "M21 4v5h-5")
    val brush = svg("m9.06 11.9 8.07-8.06a2.85 2.85 0 1 1 4.03 4.03l-8.06 8.08", "M7.07 14.94c-1.66 0-3 1.35-3 3.02 0 1.33-2.5 1.52-2 2.02 1.08 1.1 2.49 2.02 4 2.02 2.2 0 4-1.8 4-4.04a3.01 3.01 0 0 0-3-3.02z")
    val layOnFace = svg("M3 17 12 21l9-4", "M3 12 12 16l9-4-9-4z")
    val scale = svg("M15 3h6v6M9 21H3v-6M21 3l-7 7M3 21l7-7")
    val undo = svg("M9 14 4 9l5-5", "M4 9h10.5a5.5 5.5 0 0 1 0 11H11")
    val target = svg("M12 5a7 7 0 1 0 0 14 7 7 0 0 0 0-14z", "M12 11.2v1.6", "M12 2v3M12 19v3M2 12h3M19 12h3")
    val minus = svg("M5 12h14")
    val arrowUp = svg("M12 19V5", "m5 12 7-7 7 7")
    val arrowDown = svg("M12 5v14", "m19 12-7 7-7-7")
    val arrowLeft = svg("M19 12H5", "m12 19-7-7 7-7")
    val arrowRight = svg("M5 12h14", "m12 5 7 7-7 7")
    val chevronUpDown = svg("m7 9 5-5 5 5", "m7 15 5 5 5-5")
    val file = svg("M6 3h8l4 4v14H6zM13 3v5h5M9 13h6M9 17h4")
    val warning = svg("M12 3 2 21h20zM12 10v4M12 18h.01")
    val externalLink = svg("M7 17 17 7M9 7h8v8")
    val folder = svg("M4 6a2 2 0 0 1 2-2h4l2 2h6a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2z")
    val globe = svg("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18ZM3.6 9h16.8M3.6 15h16.8M12 3c2.5 2.5 3.8 5.5 3.8 9s-1.3 6.5-3.8 9c-2.5-2.5-3.8-5.5-3.8-9S9.5 5.5 12 3Z")
    /** Lucide "scissors" (ISC). */
    val scissors = svg("M9 6a3 3 0 1 0-6 0 3 3 0 0 0 6 0Z", "M9 18a3 3 0 1 0-6 0 3 3 0 0 0 6 0Z", "M20 4 8.12 15.88", "M14.47 14.48 20 20", "M8.12 8.12 12 12")
    /** Lucide "clipboard" (ISC). */
    val clipboard = svg("M9 2h6a1 1 0 0 1 1 1v2a1 1 0 0 1-1 1H9a1 1 0 0 1-1-1V3a1 1 0 0 1 1-1Z", "M16 4h2a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h2")
    val sliceOne = svg("M12 3 3 8l9 5 9-5-9-5ZM3 13l9 5 9-5")
    val sliceAll = svg("M12 2 4 6l8 4 8-4-8-4ZM4 11l8 4 8-4M4 16l8 4 8-4")
    /** Padlock, closed / open (multi-plate lock). */
    val lock = svg("M6 11h12v9H6zM8 11V8a4 4 0 0 1 8 0v3")
    val lockOpen = svg("M6 11h12v9H6zM8 11V8a4 4 0 0 1 7.5-1.9")
    /** List of lines (overview of all plates). */
    val list = svg("M4 6h16M4 12h16M4 18h10")
    val sidebar = svg("M5 4h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z", "M9 4v16")
    /** Paint workspace tools (paint icons): brush and paint bucket. */
    val paintBrush = svg("M18.5 2.5l3 3-9.5 9.5-4 1 1-4 9.5-9.5ZM4 21c2.5 0 4.5-1.3 4.5-3.5 0-1-.8-1.8-1.8-1.8-1.6 0-2.7 1.6-2.7 3.3 0 .8-.3 1.5 0 2Z")
    val paintBucket = svg("m5 11 7-7 7 7-7 7-7-7ZM5 11h14M20 15s1.5 2 1.5 3a1.5 1.5 0 0 1-3 0c0-1 1.5-3 1.5-3Z")
    val hand = svg("M9 11V5a2 2 0 0 1 4 0v6", "M13 10V8a2 2 0 0 1 4 0v5a7 7 0 0 1-7 7h-1a6 6 0 0 1-5-3l-2-4a2 2 0 0 1 3-2l2 2")

    private fun square(x: Int, y: Int) = "M${x + 1.5} ${y}h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1-1.5 1.5h-4A1.5 1.5 0 0 1 $x ${y + 7 - 1.5}v-4A1.5 1.5 0 0 1 ${x + 1.5} ${y}z"

    /** Icon from SVG path data (24 viewBox). */
    /** Icon from SVG path data handed over by a view model (24 viewBox, stroke). */
    fun fromPath(vararg paths: String): ImageVector = svg(*paths)

    private fun svg(vararg paths: String): ImageVector = ImageVector.Builder(
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        paths.forEach { d ->
            addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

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
