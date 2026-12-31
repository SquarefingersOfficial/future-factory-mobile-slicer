package de.crysxd.pocketknife.ui.editor

import de.crysxd.pocketknife.ui.theme.appPalette
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.core.WindowLayout
import de.crysxd.pocketknife.feature.editor.NavBarState
import de.crysxd.pocketknife.feature.editor.NavChipState
import de.crysxd.pocketknife.feature.editor.Tab
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.accentGlow
import de.crysxd.pocketknife.ui.theme.tabletBarWidth

/** Height of the chip row; the open chips are inset by the tray's padding so the row never changes size (chip-navigation AC4). */
internal val NavBarHeight = 50.dp
private val TrayPadding = 3.dp
private val ClosedWeights = floatArrayOf(1.3f, 1.15f, 0.85f)
private val OpenWeights = floatArrayOf(1.15f, 1.05f, 0.8f)

/**
 * Chip navigation (chip-navigation AC1 to AC4, AC8, AC10, AC11): the three setup chips at the bottom of the editor or of the sidebar.
 * Stateless: renders [NavBarState], forwards the tap. Mirror: iosApp/Editor/EditorNavBar.swift
 */
@Composable
internal fun NavBar(bar: NavBarState, layout: WindowLayout, onTap: (Tab) -> Unit, modifier: Modifier = Modifier, inSidebar: Boolean = false) {
    val open = bar.open
    // Theme colours: the app follows Material You where available, fixed colours clashed with it.
    val tray by animateColorAsState(if (open) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent, tween(280), label = "tray")
    val chipHeight by animateDpAsState(if (open) NavBarHeight - TrayPadding * 2 else NavBarHeight, tween(280), label = "chip-height")
    val pad by animateDpAsState(if (open) TrayPadding else 0.dp, tween(280), label = "tray-pad")
    val selectedIndex = bar.chips.indexOfFirst { it.selected }
    val weights = bar.chips.indices.map { index ->
        animateFloatAsState((if (open) OpenWeights else ClosedWeights)[index], tween(280), label = "weight").value
    }
    BoxWithConstraints(
        modifier = modifier
            // In the sidebar the row fills it; on the canvas tablets cap it like the bottom cards.
            .then(if (inSidebar) Modifier else Modifier.tabletBarWidth(layout = layout))
            .fillMaxWidth()
            .height(NavBarHeight)
            .background(tray, RoundedCornerShape(26.dp))
            .padding(pad),
    ) {
        // chip-navigation AC4: one highlight behind the open chip that slides to the next one on a switch (same maths as the weighted row).
        val spacing = 6.dp
        val free = maxWidth - spacing * (bar.chips.size - 1)
        val total = weights.sum().coerceAtLeast(0.01f)
        val targetX = (0 until selectedIndex.coerceAtLeast(0)).fold(0.dp) { x, i -> x + free * (weights[i] / total) + spacing }
        val targetWidth = if (selectedIndex >= 0) free * (weights[selectedIndex] / total) else 0.dp
        val slide = spring<Dp>(dampingRatio = 0.82f, stiffness = 420f)
        val x by animateDpAsState(targetX, slide, label = "highlight-x")
        val width by animateDpAsState(targetWidth, slide, label = "highlight-width")
        val highlight by animateFloatAsState(if (open && selectedIndex >= 0) 1f else 0f, tween(200), label = "highlight")
        if (highlight > 0f) {
            Box(
                Modifier
                    .offset(x = x)
                    .width(width)
                    .height(chipHeight)
                    .alpha(highlight)
                    .shadow(4.dp, RoundedCornerShape(25.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(25.dp)),
            )
        }
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            bar.chips.forEachIndexed { index, chip ->
                NavChip(chip = chip, open = open, height = chipHeight, inSidebar = inSidebar, onClick = { onTap(chip.tab) }, modifier = Modifier.weight(weights[index]))
            }
        }
    }
}

@Composable
private fun NavChip(chip: NavChipState, open: Boolean, height: androidx.compose.ui.unit.Dp, inSidebar: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val cta = chip.accent && !chip.selected
    val container by animateColorAsState(
        when {
            cta -> colors.primary
            open -> Color.Transparent // the open chip's white comes from the sliding highlight in NavBar
            else -> colors.surfaceContainerLowest // the Objects button's fill
        },
        tween(280),
        label = "chip-color",
    )
    val text = when {
        cta -> colors.onPrimary
        open && !chip.selected -> colors.onSurfaceVariant
        else -> colors.onSurface
    }
    // The sidebar row is narrower than a phone: less room around the texts, and a smaller no-printer call to action, so they truncate later.
    val compact = inSidebar && chip.accent
    val valueSize = if (compact) 12.sp else 13.sp
    val kickerSize = if (compact) 10.sp else 11.sp
    val shadow = when {
        cta -> Modifier.accentGlow(color = colors.primary)
        // A dimmed chip on the flat sidebar draws no shadow (the alpha layer would cut it into a box).
        open || (inSidebar && !chip.enabled) -> Modifier
        else -> Modifier.shadow(2.dp, RoundedCornerShape(25.dp))
    }
    // AC4: no ripple while the tray is shown (it drew over the sliding highlight). AC8: a dimmed chip is still tappable.
    Surface(
        shape = RoundedCornerShape(25.dp),
        color = container,
        contentColor = text,
        modifier = modifier
            .height(height)
            .alpha(if (chip.enabled) 1f else 0.5f)
            .then(shadow)
            .semantics(mergeDescendants = true) {
                contentDescription = chip.a11y
                selected = chip.selected
                role = Role.Tab
            }
            .clip(RoundedCornerShape(25.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = if (open) null else LocalIndication.current,
                onClick = onClick,
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (compact) 6.dp else if (inSidebar) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else if (inSidebar) 6.dp else 8.dp),
        ) {
            if (chip.accent) {
                Box(
                    Modifier.size(if (compact) 20.dp else 26.dp).background(if (cta) colors.onPrimary.copy(alpha = 0.22f) else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.plus, contentDescription = null, modifier = Modifier.size(16.dp), tint = if (cta) colors.onPrimary else colors.primary)
                }
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    chip.color?.let { argb ->
                        Box(Modifier.size(10.dp).background(Color(argb), CircleShape).border(BorderStroke(1.dp, appPalette.hairline(0.15f)), CircleShape))
                    }
                    if (chip.value.isNotEmpty()) Text(chip.value, fontSize = valueSize, lineHeight = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // project-changes AC12: the project has changes that are not saved into the profile.
                    if (chip.dot) Box(Modifier.size(6.dp).background(colors.primary, CircleShape))
                    // AC2: the filament slots' colour dots (overlapping) and "+N", before the materials.
                    if (chip.slotDots.isNotEmpty()) {
                        Box(Modifier.size(width = (10 + 7 * (chip.slotDots.size - 1)).dp, height = 10.dp)) {
                            chip.slotDots.forEachIndexed { i, argb ->
                                Box(Modifier.offset(x = (7 * i).dp).size(10.dp).background(Color(argb), CircleShape).border(1.dp, appPalette.card, CircleShape))
                            }
                        }
                        chip.more?.let { Text(it, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, color = colors.onSurfaceVariant) }
                    }
                    Text(
                        chip.kicker,
                        fontSize = kickerSize,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (cta) colors.onPrimary.copy(alpha = 0.85f) else colors.onSurfaceVariant,
                        lineHeight = 14.sp,
                    )
                }
            }
        }
    }
}
