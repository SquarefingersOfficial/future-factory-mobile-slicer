package de.crysxd.pocketknife.ui.printers

import de.crysxd.pocketknife.ui.theme.appPalette
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.printers.PrinterRowCards
import de.crysxd.pocketknife.feature.printers.RowCard
import de.crysxd.pocketknife.ui.settings.SettingsIcons

/**
 * Nozzle and Bed surface cards under the selected library printer's row (nozzle-and-plate AC8, AC9): two equal
 * white cards on the row's tint, native dropdown menus with a check on the selected option. A card without options is read only (no chevron).
 * Mirror: iosApp/Printers/PrinterCardsView.swift
 */
@Composable
internal fun PrinterCardsRow(
    cards: PrinterRowCards,
    onNozzle: (String) -> Unit,
    onPlate: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 12.dp),
) {
    Row(
        Modifier.fillMaxWidth().padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PrinterCard(card = cards.nozzle, onPick = onNozzle, modifier = Modifier.weight(1f)) { NozzleIllustration(look = cards.nozzle.look, size = cards.nozzle.size) }
        PrinterCard(card = cards.plate, onPick = onPlate, modifier = Modifier.weight(1f)) { PlateIllustration(look = cards.plate.look) }
    }
}

@Composable
private fun PrinterCard(
    card: RowCard,
    onPick: (String) -> Unit,
    modifier: Modifier,
    illustration: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    val choice = card.options.isNotEmpty()
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .shadow(elevation = 1.dp, shape = shape)
                .clip(shape)
                .background(appPalette.card)
                .then(if (choice && card.enabled) Modifier.clickable(role = Role.Button) { open = true } else Modifier)
                .padding(start = 8.dp, end = 22.dp, top = 6.dp, bottom = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(Modifier.alpha(if (card.enabled) 1f else 0.5f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                illustration()
                // Value and subtitle 1 px apart; tight line heights instead of the theme's body line height.
                Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(card.value, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(card.subtitle, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (choice) {
                Icon(
                    SettingsIcons.upDown,
                    contentDescription = null,
                    tint = colors.onSurface,
                    modifier = Modifier.align(Alignment.CenterEnd).offset(x = 12.dp).size(15.dp).alpha(0.45f),
                )
            }
        }
        // The popup is a native widget (open / closed is its own transient state); the options are `card.options`.
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            card.options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    leadingIcon = {
                        if (option.selected) Icon(SettingsIcons.check, contentDescription = null, modifier = Modifier.size(18.dp)) else Box(Modifier.size(18.dp))
                    },
                    onClick = {
                        open = false
                        onPick(option.id)
                    },
                )
            }
        }
    }
}

private fun polygon(k: Float, vararg points: Pair<Float, Float>): Path = Path().apply {
    moveTo(points[0].first * k, points[0].second * k)
    points.drop(1).forEach { lineTo(it.first * k, it.second * k) }
    close()
}

/** Nozzle: brass or steel colours, the tip's width scales with [size] (mm). Drawn on a 30 x 34 grid. */
@Composable
private fun NozzleIllustration(look: String, size: Float) {
    val steel = look == "steel"
    val c1 = if (steel) Color(0xFF7C8591) else Color(0xFFE8A33D)
    val c2 = if (steel) Color(0xFF5A626D) else Color(0xFFC98722)
    Canvas(Modifier.size(width = 30.dp, height = 34.dp)) {
        val k = this.size.width / 30f
        val w = 1f + size * 4f
        drawPath(polygon(k, 7f to 2f, 23f to 2f, 23f to 11f, 7f to 11f), c1)
        drawPath(polygon(k, 5f to 11f, 25f to 11f, 25f to 17f, 5f to 17f), c2)
        drawPath(polygon(k, 8f to 17f, 22f to 17f, 18f to 27f, 12f to 27f), c1)
        drawPath(polygon(k, (15f - w) to 27f, (15f + w) to 27f, (15f + 0.6f * w) to 30f, (15f - 0.6f * w) to 30f), c2)
        drawCircle(Color(0xFFC2410C), radius = (0.6f + size * 2.2f) * k, center = Offset(15f * k, 32.3f * k))
    }
}

/** Bed plate: isometric plate, top colour and texture strokes follow the look. Drawn on a 30 x 30 grid. */
@Composable
private fun PlateIllustration(look: String) {
    val top = when (look) {
        "textured" -> Color(0xFF5B5F68)
        "cool" -> Color(0xFF3B4A63)
        else -> Color(0xFF6E7480)
    }
    Canvas(Modifier.size(30.dp)) {
        val k = this.size.width / 30f
        drawPath(polygon(k, 3f to 18f, 15f to 11f, 27f to 18f, 15f to 25f), top)
        drawPath(polygon(k, 3f to 18f, 15f to 11f, 27f to 18f, 15f to 25f), Color.Black.copy(alpha = 0.25f), style = Stroke(width = 0.8f * k))
        drawPath(polygon(k, 3f to 18f, 3f to 21f, 15f to 28f, 15f to 25f), Color(0xFF3A3D44))
        drawPath(polygon(k, 27f to 18f, 27f to 21f, 15f to 28f, 15f to 25f), Color(0xFF2C2E33))
        if (look == "textured") textureStrokes(k)
    }
}

private fun DrawScope.textureStrokes(k: Float) {
    val color = Color.White.copy(alpha = 0.35f)
    listOf(8f to 17f, 12f to 15f, 16f to 13f, 11f to 19f, 15f to 17f, 19f to 15f, 14f to 21f, 18f to 19f).forEach { (x, y) ->
        drawLine(color, start = Offset(x * k, y * k), end = Offset((x + 2f) * k, (y + 1f) * k), strokeWidth = 0.8f * k)
    }
}
