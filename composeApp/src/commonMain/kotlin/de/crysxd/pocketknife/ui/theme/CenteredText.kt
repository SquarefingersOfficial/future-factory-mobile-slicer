package de.crysxd.pocketknife.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit

/**
 * A short label (slot number) centred in a small circle: line height = font size, trimmed on both sides, so the text box is the
 * glyphs' height and Alignment.Center really centres it (the inherited body line height pushed the digits down in 18 dp badges).
 */
fun centeredLabelStyle(fontSize: TextUnit, fontWeight: FontWeight = FontWeight.Bold): TextStyle = TextStyle(
    fontSize = fontSize,
    fontWeight = fontWeight,
    lineHeight = fontSize,
    lineHeightStyle = LineHeightStyle(alignment = LineHeightStyle.Alignment.Center, trim = LineHeightStyle.Trim.Both),
)
