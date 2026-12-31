package de.crysxd.pocketknife.ui.editor

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.ui.theme.PillTextButton

/**
 * Container of the editor's bottom sheets (Arrange sheet, prime tower panel): rounded card, animated height, scrolls above 560 dp.
 * One place so the sheets cannot drift apart. Mirror: iosApp/Editor/SheetChrome.swift
 */
@Composable
internal fun SheetCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(30.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier
                .animateContentSize(animationSpec = spring(dampingRatio = 0.9f, stiffness = 380f))
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

/** Header of a sheet: a white title card (tappable when [onCardClick] is set), [trailing] and the Done pill; hairline below. */
@Composable
internal fun SheetHeader(
    doneLabel: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    onCardClick: (() -> Unit)? = null,
    cardDescription: String? = null,
    trailing: @Composable () -> Unit = {},
    cardContent: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier.padding(start = 2.dp, end = 2.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f)) {
            val cardModifier = Modifier
                .fillMaxWidth()
                .semantics { cardDescription?.let { contentDescription = it } }
            val inner: @Composable () -> Unit = {
                Row(
                    modifier = Modifier.heightIn(min = 52.dp).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    content = cardContent,
                )
            }
            if (onCardClick != null) {
                Surface(
                    onClick = onCardClick,
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceContainerLowest,
                    shadowElevation = 1.dp,
                    modifier = cardModifier,
                    content = inner,
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceContainerLowest,
                    shadowElevation = 1.dp,
                    modifier = cardModifier,
                    content = inner,
                )
            }
        }
        trailing()
        // Same size as every other Done pill (the taller one here looked off); the touch target stays 48 dp.
        PillTextButton(onClick = onDone) { Text(doneLabel) }
    }
    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp), color = colors.outlineVariant)
}
