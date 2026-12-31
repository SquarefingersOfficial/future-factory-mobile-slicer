package de.crysxd.pocketknife.ui.editor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.IntOffset
import de.crysxd.pocketknife.ui.theme.appPalette
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.Spacer
import de.crysxd.pocketknife.feature.editor.PreviewState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.core.WindowLayout
import de.crysxd.pocketknife.feature.editor.EditorState
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.editor.AddButtonState
import de.crysxd.pocketknife.feature.editor.ObjectListState
import de.crysxd.pocketknife.feature.editor.SidebarState
import de.crysxd.pocketknife.feature.filaments.FilamentsState
import de.crysxd.pocketknife.feature.printers.PrintersState
import de.crysxd.pocketknife.feature.prints.PrintsState
import de.crysxd.pocketknife.ui.theme.AccentButton
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.Shapes

/**
 * Sidebar of the split view (tablet-layout AC6 to AC12, Expanded only): back row + hide button, tab content or Models list,
 * Print in the preview, and the setup chips. Stateless. Mirror: iosApp/Editor/EditorSidebar.swift
 */
@Composable
internal fun EditorSidebar(
    state: EditorState,
    sidebar: SidebarState,
    printers: PrintersState,
    filaments: FilamentsState,
    prints: PrintsState,
    viewModel: EditorViewModel,
    /** tablet-layout AC25: dragged by its handle. */
    width: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .fillMaxHeight()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = WindowLayout.SIDEBAR_INSET.dp, top = 16.dp, bottom = 16.dp)
            .width(width),
        shape = Shapes.sheet,
        color = colors.surfaceContainerLow,
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clickable(role = Role.Button, onClick = viewModel::onBackClicked)
                        .padding(start = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.chevronLeft, contentDescription = null, tint = colors.primary, modifier = Modifier.size(24.dp))
                    Text(sidebar.backLabel, color = colors.primary, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
                Surface(
                    onClick = viewModel::onSidebarToggleClicked,
                    shape = CircleShape,
                    color = colors.surfaceContainerHigh,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.sidebar, contentDescription = sidebar.toggleAccessibilityLabel, modifier = Modifier.size(20.dp))
                    }
                }
            }
            // Edit -> slicing -> preview cross-fades; a chip's content is a panel that rises from the chips over what was there and sinks
            // back when it closes; another chip's content fades in on the open panel (chip-navigation AC19). Updates within one phase
            // (progress, selection) render in place. Each side renders the state it was keyed with, so the outgoing one stays intact.
            AnimatedContent(
                targetState = state,
                contentKey = { it.sidebarContentKind() },
                transitionSpec = {
                    when {
                        targetState.sheet != null && initialState.sheet != null ->
                            (fadeIn(tween(220)) togetherWith ExitTransition.KeepUntilTransitionsFinished).apply { targetContentZIndex = 1f }
                        targetState.sheet != null ->
                            (slideInVertically(PanelSpring) { it } togetherWith ExitTransition.KeepUntilTransitionsFinished).apply { targetContentZIndex = 1f }
                        initialState.sheet != null ->
                            (EnterTransition.None togetherWith slideOutVertically(PanelSpring) { it }).apply { targetContentZIndex = 0f }
                        else -> fadeIn(tween(260, delayMillis = 60)) togetherWith fadeOut(tween(160))
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "sidebar-content",
            ) { s ->
                Box(
                    Modifier.fillMaxSize().then(
                        if (s.sheet != null) Modifier.padding(top = 4.dp).background(appPalette.sidebarPanel, PanelShape).padding(top = 4.dp) else Modifier,
                    ),
                ) {
                    val sheet = s.sheet
                    val sidebarState = s.sidebar
                    when {
                        sheet != null -> ChipContent(tab = sheet.tab, printers = printers, filaments = filaments, prints = prints, viewModel = viewModel)
                        sidebarState?.objects != null -> SidebarObjects(objects = sidebarState.objects!!, add = state.addButton, viewModel = viewModel)
                        s.preview != null -> PreviewStats(title = sidebarState?.previewTitle, preview = s.preview!!, onSliceAgain = viewModel::onSliceAgainClicked, onWarning = viewModel::onResultWarningClicked, warningMenu = { w -> if (w.id == "support") s.enableSupportChoice?.let { EnableSupportMenu(choice = it, viewModel = viewModel) } }, onAllPlates = viewModel::onPlatesOverviewClicked)
                    }
                }
            }
            // The panel reaches down behind the chips.
            val panel by animateFloatAsState(if (state.sheet != null) 1f else 0f, tween(200), label = "sidebar-panel")
            Column(Modifier.background(appPalette.sidebarPanel.copy(alpha = panel))) {
            // tablet-layout AC24: Print / Export stay with the stats; the Slice button is in the canvas' corner (AC22).
            AnimatedContent(
                targetState = state,
                contentKey = { it.preview != null },
                transitionSpec = {
                    (fadeIn(tween(240)) + scaleIn(initialScale = 0.92f, transformOrigin = TransformOrigin(0.5f, 1f))) togetherWith fadeOut(tween(140)) using
                        SizeTransform(clip = false)
                },
                label = "sidebar-action",
            ) { s ->
                s.preview?.let { preview ->
                    AccentButton(
                        onClick = viewModel::onPrintClicked,
                        enabled = preview.printEnabled,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(52.dp),
                        contentPadding = PaddingValues(horizontal = 26.dp),
                    ) {
                        Icon(Icons.print, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(preview.printLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            // Chip navigation AC11: the setup chips, 12 from the sidebar's sides and bottom.
            state.navBar?.let { bar ->
                NavBar(
                    bar = bar,
                    layout = state.layout,
                    onTap = viewModel::onTabClicked,
                    inSidebar = true,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
                )
            }
            }
        }
    }
}

private val PanelShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
internal val PanelSpring = spring<IntOffset>(dampingRatio = 0.9f, stiffness = 300f, visibilityThreshold = IntOffset.VisibilityThreshold)

/** Which sidebar content is shown (animation key only). */
private fun EditorState.sidebarContentKind(): String = sheet?.tab?.name ?: when {
    sidebar?.objects != null -> "models"
    preview != null -> "preview"
    else -> "none"
}

/** AC14: stale banner (with its Slice again action) above the two stats tiles. */
@Composable
private fun PreviewStats(title: String?, preview: PreviewState, onSliceAgain: () -> Unit, onWarning: (String) -> Unit, warningMenu: @Composable (de.crysxd.pocketknife.feature.editor.ResultWarningState) -> Unit, onAllPlates: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
    title?.let { SidebarSectionTitle(it) }
    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        preview.stale?.let { stale -> StaleBanner(stale = stale, onSliceAgain = onSliceAgain) }
        preview.warnings.forEach { warning -> ResultWarningBanner(warning = warning, onClick = { onWarning(warning.id) }, menu = { warningMenu(warning) }) }
        if (preview.loading) return@Column
        Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(preview.timeCaption to preview.time, preview.materialCaption to preview.material).forEach { (caption, value) ->
                Column(
                    Modifier.weight(1f).fillMaxHeight().background(colors.surfaceContainerLowest, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(caption, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 1)
                    Text(value, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                }
            }
        }
        preview.allPlatesLink?.let { link -> AllPlatesLink(text = link, onClick = onAllPlates, modifier = Modifier.padding(horizontal = 4.dp)) }
        preview.details?.let { details ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(details.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(details.changes, fontSize = 13.sp, color = colors.onSurfaceVariant)
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { ResultRows(details) }
        }
    }
    }
}

/** Multi-color AC10: the object card in the sidebar (replaces the Models list): title + Select, rows, footer in select mode. */
@Composable
private fun SidebarObjects(objects: ObjectListState, add: AddButtonState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        // The title sits where the other sections have theirs; the subtitle hangs below it.
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 8.dp)) {
                Text(objects.title, style = MaterialTheme.typography.headlineSmall)
                Text(objects.subtitle, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 1)
            }
            Box(Modifier.height(48.dp), contentAlignment = Alignment.Center) {
                de.crysxd.pocketknife.ui.theme.PillTextButton(onClick = viewModel::onObjectSelectModeToggled) {
                    Text(objects.selectLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        val scroll = rememberScrollState()
        Column(Modifier.weight(1f).fillMaxWidth().fadeUnderTitle { scroll.value > 0 }.verticalScroll(scroll).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            objects.emptyLabel?.let { Text(it, fontSize = 15.sp, color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, top = 4.dp)) }
            if (objects.rows.isNotEmpty()) ObjectRows(state = objects, viewModel = viewModel)
            if (objects.rows.isNotEmpty()) Text(objects.note, fontSize = 13.sp, color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp))
        }
        ObjectsFooter(state = objects, viewModel = viewModel, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        // Multi-plate AC32: Add model at the bottom of the card (select mode has its own footer).
        if (objects.footer == null) AddModelButton(state = add, onClick = viewModel::onAddClicked, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
}

/** Title in the tab-title style, as the Printer / Filaments / Process tabs (SheetTitleRow paddings, height of its "+" button). */
@Composable
private fun SidebarSectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 4.dp, bottom = 12.dp).heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically),
    )
}
