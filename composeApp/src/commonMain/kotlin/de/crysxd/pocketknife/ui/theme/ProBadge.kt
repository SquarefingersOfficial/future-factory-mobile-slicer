package de.crysxd.pocketknife.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Text sizes of the Pro badge (inline row text 12, search results and segmented control 10 / 11). */
enum class ProBadgeSize(internal val text: Float, internal val heart: Float) {
    /** Search result tag, segmented control. */
    Small(text = 10f, heart = 10f),

    /** After a row label. */
    Row(text = 11f, heart = 11f),

    /** Menu items, tool tiles, settings rows. */
    Large(text = 12f, heart = 12f),
}


internal val ProHeart: ImageVector = ImageVector.Builder(
    name = "ProHeart",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).addPath(
    pathData = addPathNodes("M12 20.5s-7.5-4.6-9.3-9.2C1.5 8 3.6 4.5 7 4.5c2 0 3.6 1.1 5 2.9 1.4-1.8 3-2.9 5-2.9 3.4 0 5.5 3.5 4.3 6.8-1.8 4.6-9.3 9.2-9.3 9.2Z"),
    fill = SolidColor(Color.Black), // tinted with colorScheme.tertiary where drawn
).build()

/**
 * The Pro badge (pro spec AC5): a see-through yellow pill with a yellow heart and the word Pro. [label] comes from the
 * state (`Strings.Pro.BADGE`); callers draw it only when the state carries one.
 */
@Composable
fun ProBadge(label: String, modifier: Modifier = Modifier, size: ProBadgeSize = ProBadgeSize.Large) {
    Row(
        modifier = modifier
            .semantics { contentDescription = label }
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .padding(start = 5.dp, end = 7.dp, top = 1.dp, bottom = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(imageVector = ProHeart, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(size.heart.dp))
        Text(
            text = label,
            style = TextStyle(fontSize = size.text.sp, lineHeight = (size.text + 4f).sp, fontWeight = FontWeight.Bold, letterSpacing = 0.01.sp, color = MaterialTheme.colorScheme.onTertiaryContainer),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** The badge on a white base with a soft shadow, hanging off the top right corner of a tool tile. */
@Composable
fun ProBadgeCorner(label: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.shadow(elevation = 2.dp, shape = RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(appPalette.card)) {
        ProBadge(label = label, size = ProBadgeSize.Large)
    }
}
