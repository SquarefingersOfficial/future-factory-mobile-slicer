package de.crysxd.pocketknife.ui.pro

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import de.crysxd.pocketknife.feature.pro.SaleBannerState
import de.crysxd.pocketknife.ui.settings.SettingsIcons
import de.crysxd.pocketknife.ui.theme.Ubuntu

/** The sale accent (pro spec AC28): the same orange on both platforms, also used by the sale row's tag and price. */
val SaleAccent = Color(0xFFC2410C)

/**
 * The sale card (pro spec AC28), shared by the paywall and the project list: orange gradient, white text, title and "ENDS IN" on the first
 * line, the headline and the four countdown tiles on the second. [SaleBannerState.dismissLabel] non-null = the project list's white X,
 * answered with [onDismiss].
 */
@Composable
fun SaleBannerCard(state: SaleBannerState, onClick: () -> Unit, modifier: Modifier = Modifier, onDismiss: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = 6.dp, shape = shape, ambientColor = SaleAccent.copy(alpha = 0.2f), spotColor = SaleAccent.copy(alpha = 0.2f))
            .clip(shape)
            .background(Brush.linearGradient(colors = listOf(Color(0xFFB93C0A), Color(0xFFD9520F)), start = Offset.Zero, end = Offset.Infinite))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 14.dp, top = 10.dp, bottom = 12.dp, end = if (onDismiss != null) 4.dp else 14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(state.title, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.66.sp, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                state.countdownLabel?.let {
                    Text(it, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.66.sp, color = Color.White.copy(alpha = 0.85f), maxLines = 1)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    state.text,
                    fontFamily = Ubuntu,
                    fontSize = 19.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                state.countdownTiles?.let { tiles ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.clearAndSetSemantics { contentDescription = state.countdownA11y.orEmpty() },
                    ) {
                        tiles.forEach { tile ->
                            Row(
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(Color(0x33501600)).padding(horizontal = 6.dp, vertical = 3.dp),
                            ) {
                                Text(tile.number, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.alignByBaseline())
                                Text(tile.unit, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.padding(start = 1.dp).alignByBaseline())
                            }
                        }
                    }
                }
            }
        }
        if (onDismiss != null) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .semantics { contentDescription = state.dismissLabel.orEmpty() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(SettingsIcons.close, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
    }
}
