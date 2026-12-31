package de.crysxd.pocketknife.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.settings.editor.EditLabels
import de.crysxd.pocketknife.settings.editor.SearchResult
import de.crysxd.pocketknife.settings.editor.SearchState
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import de.crysxd.pocketknife.ui.theme.Icons

private val MatchBackground = Color(0xFFFFE066)

/** Tappable stand-in of the search field (menu page, tablet left pane); tapping opens search mode with a focused real field. */
@Composable
internal fun SearchPill(labels: EditLabels, editor: SettingsEditor, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .clickable(role = Role.Button) { editor.onSearchOpened() }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.search, contentDescription = labels.searchA11y, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Text(labels.searchAllSettings, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Focused search field. Local text per the text input contract; `onSearchQueryChanged` on every change. The grey circle
 * clears the query, [onClose] (when given) is the button next to the field that leaves search mode.
 */
@Composable
internal fun SearchField(search: SearchState, labels: EditLabels, editor: SettingsEditor, modifier: Modifier = Modifier, closeButton: Boolean = true, autoFocus: Boolean = true) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var local by remember { mutableStateOf(TextFieldValue(search.query)) }
    // The query can also change without typing (search closed, cleared, set by automation): the field follows, but never echoes the
    // state of a query it sent itself (fast typing would otherwise be reset to an older text).
    var sent by remember { mutableStateOf(search.query) }
    LaunchedEffect(search.query) {
        if (search.query != sent) {
            sent = search.query
            local = TextFieldValue(search.query)
        }
    }
    LaunchedEffect(Unit) { if (autoFocus) focusRequester.requestFocus() }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            BasicTextField(
                value = local,
                onValueChange = { next ->
                    val changed = next.text != local.text
                    local = next
                    if (changed) {
                        sent = next.text
                        editor.onSearchQueryChanged(query = next.text)
                    }
                },
                modifier = Modifier.weight(1f).focusRequester(focusRequester),
                singleLine = true,
                textStyle = TextStyle(fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
            )
            if (local.text.isNotEmpty()) {
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                        .clickable(role = Role.Button) {
                            local = TextFieldValue("")
                            sent = ""
                            editor.onSearchQueryChanged(query = "")
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(SettingsIcons.close, contentDescription = labels.clearSearch, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(14.dp))
                }
            }
        }
        if (closeButton) {
            Icon(
                imageVector = SettingsIcons.close,
                contentDescription = labels.close,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { editor.onSearchClosed() }
                    .padding(10.dp),
            )
        }
    }
}

/** Result list (or the hint / empty text). Tapping a result calls `onSearchResultPicked`. */
@Composable
internal fun SearchResults(search: SearchState, labels: EditLabels, editor: SettingsEditor, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().imePadding()) {
        val query = search.query.trim()
        when {
            query.isEmpty() -> Text(
                text = search.hint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            )
            search.results.isEmpty() -> Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(search.emptyText, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text = labels.clearSearch,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(role = Role.Button) { editor.onSearchQueryChanged(query = "") }
                        .padding(vertical = 8.dp),
                )
            }
            else -> {
                Text(
                    text = search.count,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                LazyColumn(
                    Modifier
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                ) {
                    itemsIndexed(items = search.results, key = { _, it -> it.rowId }, contentType = { _, _ -> "result" }) { index, result ->
                        ResultRow(result = result, labels = labels, editor = editor, last = index == search.results.lastIndex)
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(result: SearchResult, labels: EditLabels, editor: SettingsEditor, last: Boolean) {
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { editor.onSearchResultPicked(result.rowId) }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = highlighted(result.label, result.matches),
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (result.advancedOnly) {
                        Text(
                            text = labels.advancedTag,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                        result.proBadge?.let { de.crysxd.pocketknife.ui.theme.ProBadge(label = it, size = de.crysxd.pocketknife.ui.theme.ProBadgeSize.Small) }
                    }
                }
                Text(
                    text = highlighted(result.path, emptyList()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                result.snippet?.let {
                    Text(
                        text = highlighted(it, result.snippetMatches),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = result.value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)))
    }
}

/** Text with the flat start / end [ranges] drawn on a yellow background (highlight comes from state, no matching here). */
private fun highlighted(text: String, ranges: List<Int>): AnnotatedString = buildAnnotatedString {
    var at = 0
    var i = 0
    while (i + 1 < ranges.size) {
        val start = ranges[i].coerceIn(0, text.length)
        val end = ranges[i + 1].coerceIn(start, text.length)
        if (start >= at) {
            append(text.substring(at, start))
            withStyle(SpanStyle(background = MatchBackground, color = Color(0xFF231917))) { append(text.substring(start, end)) }
            at = end
        }
        i += 2
    }
    append(text.substring(at))
}
