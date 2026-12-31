package de.crysxd.pocketknife.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.editor.AddMenuItemState
import de.crysxd.pocketknife.feature.editor.AddModelItemState
import de.crysxd.pocketknife.feature.editor.AddSheetState
import de.crysxd.pocketknife.feature.editor.AddSource
import de.crysxd.pocketknife.feature.models.HandyModel
import de.crysxd.pocketknife.ui.theme.currentWindowLayout
import de.crysxd.pocketknife.ui.theme.sheetMaxWidthFor

/**
 * The sheet of the "+" button (built-in models spec AC1 to AC3): the sources as rows, then the built-in test models and shapes as grids of
 * tiles. Opens half height, drags up to full. Stateless; swipe down, back and tap outside = [onDismiss].
 * Mirror: iosApp/Editor/AddModelSheet.swift
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddModelSheet(
    state: AddSheetState?,
    onSourcePicked: (AddSource) -> Unit,
    onModelPicked: (HandyModel) -> Unit,
    onDismiss: () -> Unit,
) {
    if (state == null) return
    val colors = MaterialTheme.colorScheme
    val gridState = rememberLazyGridState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        sheetMaxWidth = sheetMaxWidthFor(layout = currentWindowLayout()),
        containerColor = colors.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Text(state.title, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            SheetHairline(visible = gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0)
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 104.dp),
                modifier = Modifier.fillMaxWidth(),
                state = gridState,
                contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { Sources(sources = state.sources, onPicked = onSourcePicked) }
                state.sections.forEach { section ->
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            section.title,
                            Modifier.padding(start = 8.dp, top = 12.dp),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    items(section.items, key = { it.model }) { item -> Tile(item = item, onClick = { onModelPicked(item.model) }) }
                }
            }
        }
    }
}

@Composable
private fun Sources(sources: List<AddMenuItemState>, onPicked: (AddSource) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth()) {
            sources.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 50.dp), color = colors.outlineVariant)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { onPicked(item.source) }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(item.source.icon(), contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                    Spacer(Modifier.width(14.dp))
                    Text(item.label, fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable
private fun Tile(item: AddModelItemState, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = item.accessibilityLabel },
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceContainerHigh,
    ) {
        Column(
            Modifier.padding(8.dp).clearAndSetSemantics { },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HandyModelImage(model = item.model, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
            val size = item.size
            if (size == null) {
                // Room for two lines, so the tiles of a row are equally tall.
                Box(contentAlignment = Alignment.Center) {
                    TileName("", minLines = 2)
                    TileName(item.label)
                }
            } else {
                TileName(item.label)
                Text(size, fontSize = 12.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun TileName(text: String, minLines: Int = 1) {
    Text(
        text,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        minLines = minLines,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}
