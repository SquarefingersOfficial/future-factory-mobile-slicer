package de.crysxd.pocketknife.ui.settings

import io.github.aakira.napier.Napier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import de.crysxd.pocketknife.settings.editor.SearchState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.settings.editor.EditMode
import de.crysxd.pocketknife.settings.editor.EditList
import de.crysxd.pocketknife.settings.editor.EditListItemKind
import de.crysxd.pocketknife.settings.editor.EditNavigation
import de.crysxd.pocketknife.settings.editor.EditState
import de.crysxd.pocketknife.settings.editor.SectionSummary
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import de.crysxd.pocketknife.ui.editor.BackEffect
import de.crysxd.pocketknife.ui.theme.PillTextButton
import de.crysxd.pocketknife.ui.theme.Shapes
import de.crysxd.pocketknife.ui.theme.Ubuntu

/** Width from which Pages editors use the two-pane layout (print-settings AC21); rendering decision only. */
private val WideMin = 700.dp

/**
 * Renders one [EditState] and forwards user intents to [editor]. Stateless apart from the
 * text input contract (focused fields keep local text) and scroll positions. Layouts: phone (menu page / section page /
 * search page), tablet two-pane (Pages editors on wide windows), full screen G-code editor on top.
 */
@Composable
fun SettingsEditorScreen(
    state: EditState,
    editor: SettingsEditor,
    modifier: Modifier = Modifier,
) {
    val pages = state.navigation == EditNavigation.Pages
    val onSectionPage = pages && !state.onMenu
    BackEffect(enabled = true) {
        when {
            state.gcode != null -> editor.onCancel()
            state.search != null && !state.wide -> editor.onSearchClosed()
            state.search != null -> editor.onSearchClosed()
            onSectionPage && !state.wide && !state.direct -> editor.onBackToMenu()
            else -> editor.onCancel()
        }
    }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        val wide = maxWidth >= WideMin
        LaunchedEffect(wide) { editor.onLayoutChanged(wide = wide) }
        val twoPane = wide && pages && !state.direct
        // Screen key: a change slides the page (UI-only animation); the leaving page keeps its last state.
        val navKey = when {
            twoPane -> "two"
            state.search != null -> "search"
            state.onMenu -> "menu"
            else -> "section:${state.sections.firstOrNull()?.id}"
        }
        val depth = when (navKey) { "search" -> 2; "menu" -> 0; else -> 1 }
        val frozen = remember { HashMap<String, EditState>() }
        frozen[navKey] = state
        // No status-bar padding here: section pages tint the status-bar strip with their top bar (padding inside the tint).
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            AnimatedContent(
                targetState = navKey,
                transitionSpec = {
                    // Search is a state change of the same screen, not a page: crossfade, never a slide.
                    if (targetState == "search" || initialState == "search") return@AnimatedContent fadeIn(tween(220)) togetherWith fadeOut(tween(180))
                    val forward = depthOf(targetState) >= depthOf(initialState)
                    val sign = if (forward) 1 else -1
                    (slideInHorizontally(tween(300)) { it * sign } + fadeIn(tween(300))) togetherWith
                        (slideOutHorizontally(tween(300)) { -it / 3 * sign } + fadeOut(tween(200)))
                },
                label = "editor-page",
            ) { key ->
                val s = if (key == navKey) state else frozen[key] ?: state
                when {
                    key == "two" -> Box(Modifier.statusBarsPadding()) { TwoPane(state = s, editor = editor) }
                    key == "search" && s.search != null -> Box(Modifier.statusBarsPadding()) { SearchPage(search = s.search!!, state = s, editor = editor) }
                    else -> Column(Modifier.fillMaxSize().widthIn(max = 720.dp)) {
                        val listState = rememberLazyListState()
                        // Header, title and toolbar are one top-bar surface: no hairline, tinted once rows scroll under it
                        // (Material top app bar on scroll; same idea as the iOS safeAreaBar).
                        val scrolled by remember(listState) { derivedStateOf { listState.canScrollBackward } }
                        val topColor by animateColorAsState(
                            targetValue = if (!s.onMenu && scrolled) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent,
                            label = "editor-top-bar",
                        )
                        // The tint also covers the status-bar strip: background first, then the status-bar padding inside it.
                        Column(Modifier.fillMaxWidth().background(topColor).statusBarsPadding()) {
                            HeaderBar(state = s, editor = editor, onSectionPage = onSectionPage && !s.onMenu)
                            TitleBlock(
                                title = if (!s.onMenu && pages) s.sections.firstOrNull()?.title ?: s.title else s.title,
                                caption = if (!s.onMenu && pages) s.title else s.caption,
                                note = s.note,
                            ) {
                                PageTrailing(state = s, editor = editor, pages = pages)
                            }
                            if (!s.onMenu && s.showToolbar && (s.jumpItems.isNotEmpty() || pages)) {
                                StickyBar(state = s, editor = editor, listState = listState, searchButton = false, hairline = false)
                            }
                        }
                        if (s.onMenu) {
                            MenuPage(state = s, editor = editor)
                        } else {
                            EditorLazyList(state = s, editor = editor, listState = listState)
                        }
                    }
                }
            }
        }
        state.gcode?.let { GcodeEditor(gcode = it, labels = state.labels, editor = editor) }
    }
    Dialogs(state = state, editor = editor)
}

private fun depthOf(key: String): Int = when (key) { "search" -> 2; "menu" -> 0; else -> 1 }

/** Back / close, Save. [centerTitle] (tablet) puts the profile title between them. */
@Composable
private fun HeaderBar(state: EditState, editor: SettingsEditor, onSectionPage: Boolean, centerTitle: Boolean = false) {
    val labels = state.labels
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        val backToMenu = onSectionPage && !state.wide && !state.direct
        val closeIcon = !backToMenu
        Icon(
            imageVector = if (closeIcon) SettingsIcons.close else de.crysxd.pocketknife.ui.theme.Icons.back,
            contentDescription = if (backToMenu) labels.backA11y else labels.cancel,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(50))
                .clickable(role = Role.Button) { if (backToMenu) editor.onBackToMenu() else editor.onCancel() }
                .padding(8.dp),
        )
        if (centerTitle) {
            Text(
                text = state.title,
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = Ubuntu, fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
        } else {
            Box(Modifier.weight(1f))
        }
        // Section pages: search next to Save; the toolbar row below keeps jump + mode only.
        if (onSectionPage && state.showToolbar && !state.wide && !state.direct) {
            Icon(
                imageVector = de.crysxd.pocketknife.ui.theme.Icons.search,
                contentDescription = state.labels.searchOpenA11y,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { editor.onSearchOpened() }
                    .padding(8.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        SaveButton(state = state, editor = editor)
    }
}

@Composable
private fun SaveButton(state: EditState, editor: SettingsEditor) {
    val labels = state.labels
    val saveEnabled = state.canSave
    PillTextButton(onClick = editor::onSave, enabled = saveEnabled) {
        Text(text = if (state.saving) labels.saving else state.primaryLabel, fontWeight = FontWeight.Bold)
    }
}

/** Title row end: Pages editors show the reset button of the open section; the mode switch when there is no sticky bar. */
@Composable
private fun PageTrailing(state: EditState, editor: SettingsEditor, pages: Boolean, wide: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (pages && state.sections.firstOrNull()?.canReset == true) {
            state.sections.first().let { section -> ResetIcon(label = state.labels.resetSection, onClick = { editor.onResetSection(section.id) }) }
        }
        if (!wide && state.showModeToggle && state.showToolbar && state.jumpItems.isEmpty() && !pages && !state.onMenu) ModeToggle(state = state, editor = editor)
    }
}

@Composable
private fun TitleBlock(title: String, caption: String, note: String? = null, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Ubuntu, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (note != null) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Box(Modifier.padding(start = 12.dp)) { trailing() }
    }
}

/** Phone search mode: the focused field with its close button (leaves search), then hint / results. No Cancel / Save. */
@Composable
private fun SearchPage(search: SearchState, state: EditState, editor: SettingsEditor) {
    Column(Modifier.fillMaxSize().widthIn(max = 720.dp)) {
        SearchField(search = search, labels = state.labels, editor = editor, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp))
        SearchResults(search = search, labels = state.labels, editor = editor)
    }
}

/** Tablet (Pages editors): top bar, 320 dp left pane (search, section list, Reset whole profile), right pane = open section or results. */
@Composable
private fun TwoPane(state: EditState, editor: SettingsEditor) {
    Column(Modifier.fillMaxSize()) {
        HeaderBar(state = state, editor = editor, onSectionPage = false, centerTitle = true)
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .width(320.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
            ) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    // Tablet: always a field; search mode starts with the first letter.
                    SearchField(
                        search = state.search ?: SearchState(query = "", results = emptyList(), count = "", hint = "", emptyText = ""),
                        labels = state.labels,
                        editor = editor,
                        closeButton = false,
                        autoFocus = false,
                    )
                }
                MenuCard(state = state, editor = editor, selectedId = state.openSectionId)
                if (state.canResetAll) ResetButton(text = state.labels.resetAll, onClick = { editor.onResetAll() }, modifier = Modifier.padding(start = 12.dp, top = 8.dp))
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                val search = state.search
                if (search != null) {
                    SearchResults(search = search, labels = state.labels, editor = editor)
                } else {
                    TitleBlock(title = state.sections.firstOrNull()?.title ?: state.title, caption = state.caption) { PageTrailing(state = state, editor = editor, pages = true, wide = true) }
                    val listState = rememberLazyListState()
                    if (state.showToolbar) StickyBar(state = state, editor = editor, listState = listState, searchButton = false)
                    EditorLazyList(state = state, editor = editor, listState = listState)
                }
            }
        }
    }
}

/** Jump menu + mode switch, sticky above the list (print-settings AC10). */
@Composable
private fun StickyBar(
    state: EditState,
    editor: SettingsEditor,
    listState: LazyListState,
    searchButton: Boolean = state.navigation == EditNavigation.Pages,
    /** Off when the bar is part of the top-bar surface (phone pages); the tablet pane keeps it. */
    hairline: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    // Jump dropdown only with >= 2 targets (state) and while the list actually scrolls (layout fact).
    val canScroll by remember(listState) { derivedStateOf { listState.canScrollForward || listState.canScrollBackward } }
    val showJump = state.showJumpMenu && canScroll
    // Large text: the mode switch moves to its own row so the jump label keeps its width.
    val stacked = isLargeText()
    Column(Modifier.fillMaxWidth()) {
        Row(
            // Fixed height = the jump dropdown's, so the row (and the list below) does not move when the dropdown appears.
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = if (stacked && state.showModeToggle) 0.dp else 8.dp).heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (showJump) Box(Modifier.weight(1f)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { open = true }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(SettingsIcons.listLines, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurface)
                    // The label rolls with the scroll direction when the group in view changes: a later group
                    // comes in from below, an earlier one from above. Order = position in jumpItems.
                    val order = state.jumpItems.map { it.title }
                    androidx.compose.animation.AnimatedContent(
                        targetState = state.jumpLabel ?: state.labels.jumpHeader,
                        transitionSpec = {
                            val down = order.indexOf(targetState) >= order.indexOf(initialState)
                            val enter = androidx.compose.animation.slideInVertically(tween(250)) { h -> if (down) h else -h } +
                                androidx.compose.animation.fadeIn(tween(250))
                            val exit = androidx.compose.animation.slideOutVertically(tween(250)) { h -> if (down) -h else h } +
                                androidx.compose.animation.fadeOut(tween(250))
                            (enter togetherWith exit).using(androidx.compose.animation.SizeTransform(clip = true))
                        },
                        // Fills the dropdown: constant size, so only the roll animates (no width animation).
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                        label = "jump-label",
                    ) { label ->
                        // Label and chevron roll together; full width so every label has the same size.
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(SettingsIcons.chevronDown, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    Text(
                        text = state.labels.jumpHeader,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    state.jumpItems.forEach { item ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(item.title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium))
                                    Text(item.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            leadingIcon = {
                                if (item.title == state.jumpLabel) Icon(SettingsIcons.check, contentDescription = null, modifier = Modifier.size(18.dp))
                                else Box(Modifier.size(18.dp))
                            },
                            onClick = {
                                open = false
                                editor.onJump(item.id)
                            },
                        )
                    }
                }
            }
            // Simple | Advanced always on the right, with or without the jump dropdown.
            if (!showJump) Spacer(Modifier.weight(1f))
            if (state.showModeToggle && !stacked) ModeToggle(state = state, editor = editor)
            if (searchButton) {
                Icon(
                    imageVector = de.crysxd.pocketknife.ui.theme.Icons.search,
                    contentDescription = state.labels.searchOpenA11y,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        .clickable(role = Role.Button) { editor.onSearchOpened() }
                        .padding(10.dp),
                )
            }
        }
        if (state.showModeToggle && stacked) ModeToggle(state = state, editor = editor, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        if (hairline) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = de.crysxd.pocketknife.ui.theme.ToolbarHairlineAlpha)))
        }
    }
}

@Composable
private fun ModeToggle(state: EditState, editor: SettingsEditor, modifier: Modifier = Modifier) {
    SegmentedControl(
        options = listOf(state.labels.simple, state.labels.advanced),
        selected = if (state.mode == EditMode.Simple) 0 else 1,
        modifier = modifier,
        badges = listOf(null, state.advancedBadge),
        onSelect = { editor.onModeChanged(simple = it == 0) },
    )
}

@Composable
private fun EditorLazyList(state: EditState, editor: SettingsEditor, listState: LazyListState) {
    val model = remember(state.sections, state.flashRowId, state.labels) { EditList.from(state) }
    val pages = state.navigation == EditNavigation.Pages

    // Pages: a new section page starts at the top.
    val sectionId = if (pages) state.sections.firstOrNull()?.id else null
    LaunchedEffect(sectionId) { if (sectionId != null) listState.scrollToItem(0) }
    // Report the topmost group only when it changes (never per frame).
    LaunchedEffect(listState, model) {
        snapshotFlow { model.groupAt(listState.firstVisibleItemIndex) }
            .distinctUntilChanged()
            .collect { id -> if (id != null) editor.onGroupInView(id = id) }
    }
    // A page that opens with a scroll target (search result) stays invisible until it has jumped there, then fades in: no
    // visible build-up and scroll. Jumps on an open page keep the animated scroll.
    var revealed by remember { mutableStateOf(state.scrollToRowId == null) }
    val listAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(220),
        label = "editor-list-reveal",
    )
    ScrollEffect(
        scrollToRowId = state.scrollToRowId,
        model = model,
        listState = listState,
        instant = !revealed,
        onScrolled = {
            revealed = true
            editor.onScrolled()
        },
    )

    if (state.debugAutoScroll) DebugAutoScroll(listState = listState, onFinished = editor::onDebugScrollFinished)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().imePadding().graphicsLayer { alpha = listAlpha },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 8.dp, bottom = 24.dp),
    ) {
        for (block in model.blocks) {
            block.header?.let { header ->
                // Not sticky: the header scrolls away, the jump dropdown shows the group in view.
                item(key = header.key, contentType = "header") {
                    SectionHeader(
                        title = header.title,
                        resetLabel = state.labels.resetSection,
                        onReset = header.resetGroupId?.let { id -> { editor.onResetGroup(id) } },
                    )
                }
            }
            items(items = block.items, key = { it.key }, contentType = { it.contentType }) { entry ->
                Box(Modifier.animateItem()) {
                when (entry.kind) {
                    EditListItemKind.Line -> SettingsRow(
                        row = checkNotNull(entry.row),
                        first = entry.first,
                        last = entry.last,
                        flash = entry.flash,
                        labels = state.labels,
                        editor = editor,
                    )
                    EditListItemKind.Banner -> Banner(text = entry.text)
                    EditListItemKind.Note -> NoteText(text = entry.text)
                }
                }
            }
        }
    }
}

/**
 * Debug performance run (`editorAutoScroll`): scrolls the whole list down and back up, one
 * 48 px step per frame, so `dumpsys gfxinfo` sees a steady scroll without touch injection.
 */
@Composable
private fun DebugAutoScroll(listState: LazyListState, onFinished: () -> Unit) {
    LaunchedEffect(Unit) {
        Napier.i(tag = "SettingsEditorScreen", message = "PK_TIMING editorScroll start")
        var frames = 0
        suspend fun run(direction: Float) {
            while (frames < 6000) {
                androidx.compose.runtime.withFrameNanos { }
                frames++
                if (listState.scrollBy(direction * 48f) == 0f) break
            }
        }
        run(1f)
        run(-1f)
        Napier.i(tag = "SettingsEditorScreen", message = "PK_TIMING editorScroll frames=$frames")
        onFinished()
    }
}

@Composable
private fun ScrollEffect(scrollToRowId: String?, model: EditList, listState: LazyListState, instant: Boolean, onScrolled: () -> Unit) {
    LaunchedEffect(scrollToRowId) {
        val id = scrollToRowId ?: return@LaunchedEffect
        // A header scrolls to the top; a row lands one item lower so its sticky header does not cover it.
        val index = model.scrollIndexOf(id)
        if (index != null) {
            if (instant) listState.scrollToItem(index = index) else listState.animateScrollToItem(index = index)
        }
        onScrolled()
    }
}

@Composable
private fun SectionHeader(title: String, resetLabel: String, onReset: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 0.dp)
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (onReset != null) ResetIcon(label = resetLabel, onClick = onReset)
    }
}

/** Reset icon button that resets a section to the default values (asks first). */
@Composable
private fun ResetIcon(label: String, onClick: () -> Unit) {
    Icon(
        imageVector = SettingsIcons.reset,
        contentDescription = label,
        tint = MaterialTheme.colorScheme.error,
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(10.dp),
    )
}

/** Explanation on a page without rows (advanced-only section in Simple). */
@Composable
private fun NoteText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
    )
}

@Composable
private fun Banner(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = Amber,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(AmberContainer)
            .padding(16.dp),
    )
}

@Composable
private fun ResetButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    PillTextButton(onClick = onClick, modifier = modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text(text = text, fontWeight = FontWeight.Bold)
    }
}

/** Pages navigation, menu page: search field, one card with a row per section, then "Reset whole profile". */
@Composable
private fun MenuPage(state: EditState, editor: SettingsEditor) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
        item(key = "menu:search", contentType = "search") {
            // More room under the search field before the section card.
            SearchPill(labels = state.labels, editor = editor, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp))
        }
        item(key = "menu:card", contentType = "menu") { MenuCard(state = state, editor = editor, selectedId = null) }
        if (state.canResetAll) {
            item(key = "menu:reset", contentType = "reset") {
                Box(Modifier.padding(start = 12.dp, top = 12.dp)) {
                    ResetButton(text = state.labels.resetAll, onClick = { editor.onResetAll() })
                }
            }
        }
    }
}

@Composable
private fun MenuCard(state: EditState, editor: SettingsEditor, selectedId: String?) {
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        state.menu.forEachIndexed { index, summary ->
            MenuRow(summary = summary, selected = summary.id == selectedId, onClick = { editor.onSectionOpened(summary.id) })
            if (index != state.menu.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
        }
    }
}

@Composable
private fun MenuRow(summary: SectionSummary, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (selected) Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(summary.iconPath?.let(SettingsIcons::fromPath) ?: SettingsIcons.section(summary.icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(summary.title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
                summary.warningBadge?.let { Badge(text = it, background = AmberContainer, content = Amber) }
                summary.changedBadge?.let { Badge(text = it, background = MaterialTheme.colorScheme.errorContainer, content = MaterialTheme.colorScheme.onErrorContainer) }
            }
            Text(summary.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(SettingsIcons.chevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Badge(text: String, background: androidx.compose.ui.graphics.Color, content: androidx.compose.ui.graphics.Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
        color = content,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(background).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}
