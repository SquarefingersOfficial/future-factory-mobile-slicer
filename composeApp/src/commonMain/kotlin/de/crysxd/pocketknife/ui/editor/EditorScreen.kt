package de.crysxd.pocketknife.ui.editor

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import de.crysxd.pocketknife.ui.theme.AccentButton
import de.crysxd.pocketknife.feature.editor.ResultWarningState
import de.crysxd.pocketknife.feature.editor.AddButtonState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import de.crysxd.pocketknife.core.ChipCardLayout
import de.crysxd.pocketknife.ui.common.ToastArea
import de.crysxd.pocketknife.ui.common.besideSidebar
import de.crysxd.pocketknife.core.LayerSliderLayout
import de.crysxd.pocketknife.core.WindowLayout
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.key
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import de.crysxd.pocketknife.feature.editor.StepButtonState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.animation.EnterExitState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import de.crysxd.pocketknife.core.CornerFit
import de.crysxd.pocketknife.core.CornerLayout
import de.crysxd.pocketknife.core.TabletLayout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.editor.EditorState
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.editor.EmptyPlateState
import de.crysxd.pocketknife.feature.editor.PreviewState
import de.crysxd.pocketknife.feature.editor.ProgressState
import de.crysxd.pocketknife.feature.editor.RowIcon
import de.crysxd.pocketknife.feature.editor.SheetRow
import de.crysxd.pocketknife.feature.editor.SheetState
import de.crysxd.pocketknife.ui.projects.AnimatedBlockingLoader
import de.crysxd.pocketknife.ui.projects.RenameDialog
import de.crysxd.pocketknife.ui.projects.AnimatedUndoToast
import androidx.compose.foundation.layout.offset
import de.crysxd.pocketknife.ui.projects.ToastDismissButton
import de.crysxd.pocketknife.ui.filaments.FilamentsHost
import de.crysxd.pocketknife.ui.printers.ModalEditorSheet
import de.crysxd.pocketknife.ui.prints.PrintsHost
import de.crysxd.pocketknife.ui.printers.PrintersHost
import de.crysxd.pocketknife.ui.settings.Amber
import de.crysxd.pocketknife.ui.settings.AmberAction
import de.crysxd.pocketknife.ui.settings.AmberContainer
import de.crysxd.pocketknife.ui.theme.CubeIcon
import androidx.compose.runtime.collectAsState
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.Shapes
import de.crysxd.pocketknife.ui.theme.currentWindowSizeDp
import de.crysxd.pocketknife.ui.theme.sheetMaxWidthFor
import de.crysxd.pocketknife.ui.theme.tabletBarWidth
import kotlin.math.roundToInt

/** Editor (slice-loop spec). Stateless: renders [EditorState], forwards intents. Mirror: iosApp/Editor/EditorScreen.swift */
@Composable
fun EditorScreen(
    state: EditorState,
    viewModel: EditorViewModel,
) {
    val haptics = LocalHapticFeedback.current
    val printers by viewModel.printers.state.collectAsState()
    val filaments by viewModel.filaments.state.collectAsState()
    val prints by viewModel.prints.state.collectAsState()
    val sidebarSize by viewModel.sidebarSize.state.collectAsState()
    // tablet-layout AC31: the sidebar or the paint panel in its place; the same area as the bottom cards'.
    val sidePanel = if (state.paint != null) state.layout == WindowLayout.Expanded else state.sidebar?.visible == true && state.layOnFace == null
    ToastArea.Report(start = if (sidePanel) (sidebarSize.footprint - 16).dp else 0.dp)
    // tablet-layout AC1: report the window layout on first composition and on every change; the editor renders by state.layout.
    val (windowWidth, windowHeight) = currentWindowSizeDp()
    LaunchedEffect(windowWidth, windowHeight) { viewModel.onWindowSizeChanged(widthDp = windowWidth, heightDp = windowHeight) }
    val initialHaptic = remember { state.successHaptic }
    LaunchedEffect(state.successHaptic) {
        if (state.successHaptic != initialHaptic) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
    }
    FilePickerEffect(open = state.filePicker, onPicked = viewModel::onFilePicked, onCancelled = viewModel::onFilePickCancelled)
    OpenUrlEffect(url = state.openUrl, onOpened = viewModel::onUrlOpened)
    ReviewEffect(request = state.requestReview, onHandled = viewModel::onReviewRequestHandled)
    ShareEffect(share = state.share, onDismissed = viewModel::onShareDismissed)
    NotificationPermissionEffect(request = state.notificationPermissionRequest, onResult = viewModel::onNotificationPermissionResult)
    KeyShortcutsEffect(shortcuts = state.shortcuts, onShortcut = viewModel::onShortcut)
    // System back = visible back button (projects AC17); the explainer sheet handles its own back.
    // While the Arrange sheet or lay on face is open, back steps out of it first (arrange-objects AC8, AC21).
    val arrangeOpen = state.arrange != null || state.layOnFace != null || state.paint != null
    BackEffect(
        enabled = state.notificationExplainer == null,
        onBack = if (arrangeOpen) viewModel::onArrangeBack else viewModel::onBackClicked,
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        PlateCanvas(state = state.canvas, onEvent = viewModel::onCanvasEvent, modifier = Modifier.fillMaxSize())
        CanvasContextMenu(menu = state.contextMenu, onPicked = viewModel::onContextMenuItemPicked, onDismiss = viewModel::onContextMenuDismissed)

        val sidebar = state.sidebar
        if (sidebar == null) {
            // Chip navigation AC5: canvas -> sheet panel -> top bar -> chip row.
            val density = androidx.compose.ui.platform.LocalDensity.current
            val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val rowBottom = maxOf(18.dp, navInset)
            val imeHeight = with(density) { WindowInsets.ime.getBottom(density).toDp() }
            val chipsVisible = state.layOnFace == null && state.paint == null
            if (chipsVisible) {
                EditorSheet(
                    sheet = state.sheet,
                    printers = printers,
                    printersViewModel = viewModel.printers,
                    filaments = filaments,
                    filamentsViewModel = viewModel.filaments,
                    prints = prints,
                    printsViewModel = viewModel.prints,
                    layout = state.layout,
                    topInset = with(density) { WindowInsets.statusBars.getTop(density).toDp() } + 8.dp + 44.dp + 12.dp,
                    // 14 above the chip row; with the keyboard up (filament search) the sheet ends at the keyboard.
                    bottomInset = if (imeHeight > 0.dp) imeHeight else rowBottom + NavBarHeight + 14.dp,
                )
                // Cards sit 12 above the chip row (AC7).
                Box(Modifier.fillMaxSize().padding(bottom = rowBottom + NavBarHeight)) { Overlays(state = state, viewModel = viewModel) }
                state.navBar?.let { bar ->
                    NavBar(
                        bar = bar,
                        layout = state.layout,
                        onTap = viewModel::onTabClicked,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = rowBottom).padding(horizontal = 12.dp),
                    )
                }
            }
        } else {
            // Split view (tablet-layout AC6): the canvas fills the window; the overlays sit right of the sidebar.
            // Chip navigation AC14: with the sidebar hidden the setup chips sit at the bottom, the cards above them (as on the phone).
            val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val rowBottom = maxOf(18.dp, navInset)
            // tablet-layout AC23: the corner and the cards are measured, the arithmetic of keeping them apart is Kotlin's (CornerLayout).
            val density = androidx.compose.ui.platform.LocalDensity.current
            var cornerSize by remember { mutableStateOf(DpSize.Zero) }
            var cardSize by remember { mutableStateOf(DpSize.Zero) }
            var cardBottom by remember { mutableStateOf(0.dp) }
            val cornerBase = navInset + CornerLayout.MARGIN.dp
            val noFit = CornerFit(shift = 0.0, cornerBottom = cornerBase.value.toDouble())
            val windowHeightDp = windowHeight.dp
            val navFit = if (state.actionInCorner && !sidebar.visible && state.navBar != null) {
                CornerLayout.fit(
                    areaStart = 0.0,
                    areaEnd = windowWidth.toDouble(),
                    itemWidth = minOf(if (state.sheetFloats) ChipCardLayout.WIDTH else TabletLayout.barMaxWidth, windowWidth - 24).toDouble(),
                    itemBottom = rowBottom.value.toDouble(),
                    itemHeight = NavBarHeight.value.toDouble(),
                    cornerWidth = cornerSize.width.value.toDouble(),
                    cornerHeight = cornerSize.height.value.toDouble(),
                    cornerBottom = noFit.cornerBottom,
                )
            } else {
                noFit
            }
            val cardFit = if (state.actionInCorner) {
                CornerLayout.fit(
                    // The overlay column starts 16 before the sidebar's footprint ends.
                    areaStart = if (sidebar.visible) (sidebarSize.footprint - 16).toDouble() else 0.0,
                    areaEnd = windowWidth.toDouble(),
                    itemWidth = cardSize.width.value.toDouble(),
                    itemBottom = cardBottom.value.toDouble(),
                    itemHeight = cardSize.height.value.toDouble(),
                    cornerWidth = cornerSize.width.value.toDouble(),
                    cornerHeight = cornerSize.height.value.toDouble(),
                    cornerBottom = navFit.cornerBottom,
                )
            } else {
                noFit
            }
            // Nothing may trail behind the pointer while the sidebar is dragged.
            val follow: AnimationSpec<Dp> = if (sidebarSize.dragging) snap() else tween(260)
            val navShift by animateDpAsState(navFit.shift.dp, follow, label = "nav-shift")
            val cardShift by animateDpAsState(cardFit.shift.dp, follow, label = "card-shift")
            val cornerBottom by animateDpAsState(cardFit.cornerBottom.dp, follow, label = "corner-bottom")
            if (state.layOnFace == null && state.paint == null) {
                Box(Modifier.fillMaxSize().padding(bottom = if (sidebar.visible) 0.dp else rowBottom + NavBarHeight)) {
                    Overlays(
                        state = state,
                        viewModel = viewModel,
                        cardShift = cardShift,
                        sidebarFootprint = sidebarSize.footprint,
                        onCards = { size, bottomPx ->
                            with(density) {
                                cardSize = DpSize(size.width.toDp(), size.height.toDp())
                                cardBottom = windowHeightDp - bottomPx.toDp()
                            }
                        },
                    )
                }
            }
            // Chip navigation AC14: sidebar hidden = an open chip's content in a card around the chips.
            if (state.layOnFace == null && state.paint == null) {
                ChipCard(
                    sheet = state.sheet.takeIf { state.sheetFloats },
                    printers = printers,
                    filaments = filaments,
                    prints = prints,
                    viewModel = viewModel,
                    rowBottom = rowBottom,
                    modifier = Modifier.align(Alignment.BottomCenter).offset(x = -navShift),
                )
            }
            AnimatedVisibility(
                visible = !sidebar.visible && state.navBar != null,
                enter = fadeIn(tween(200, delayMillis = 100)),
                exit = fadeOut(tween(120)),
                modifier = Modifier.align(Alignment.BottomCenter).offset(x = -navShift).padding(bottom = rowBottom).padding(horizontal = 12.dp),
            ) {
                state.navBar?.let { bar -> NavBar(bar = bar, layout = state.layout, onTap = viewModel::onTabClicked) }
            }
            // tablet-layout AC22: the Slice button, hint, warning and progress card; 16 from the window's edges.
            CornerAction(
                state = state,
                viewModel = viewModel,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = CornerLayout.MARGIN.dp, bottom = cornerBottom)
                    .onSizeChanged { size -> with(density) { cornerSize = DpSize(size.width.toDp(), size.height.toDp()) } },
            )
            AnimatedVisibility(
                visible = sidebar.visible,
                enter = slideInHorizontally(tween(260)) { -it } + fadeIn(tween(200)),
                exit = slideOutHorizontally(tween(220)) { -it } + fadeOut(tween(160)),
                modifier = Modifier.align(Alignment.CenterStart),
            ) {
                // tablet-layout AC25: the handle sits beside the right edge, outside the sidebar.
                Box(Modifier.fillMaxHeight().width((WindowLayout.SIDEBAR_INSET + sidebarSize.width).dp + SidebarResizeHandleWidth)) {
                    EditorSidebar(
                        state = state,
                        sidebar = sidebar,
                        printers = printers,
                        filaments = filaments,
                        prints = prints,
                        viewModel = viewModel,
                        width = sidebarSize.width.dp,
                    )
                    SidebarResizeHandle(
                        state = sidebarSize,
                        viewModel = viewModel.sidebarSize,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }

        state.layOnFace?.let { layOnFace -> LayOnFaceOverlay(state = layOnFace, viewModel = viewModel, layout = state.layout) }
        state.paint?.let { paint -> PaintOverlay(state = paint, viewModel = viewModel, layout = state.layout, sidebar = sidebarSize) }

        AnimatedBlockingLoader(state = state.blockingLoader)

        AddSourceSheet(
            state = state.addSourceSheet,
            onToggleDontShow = viewModel::onAddSourceDontShowToggled,
            onContinue = viewModel::onAddSourceContinueClicked,
            onDismiss = viewModel::onAddSourceDismissed,
        )
        de.crysxd.pocketknife.ui.common.ZipPickerSheet(
            state = state.zipPicker,
            onEntryToggled = viewModel::onZipEntryToggled,
            onFolderExpandToggled = viewModel::onZipFolderExpandToggled,
            onSelectAllToggled = viewModel::onZipSelectAllToggled,
            onImport = viewModel::onZipImportClicked,
            onDismiss = viewModel::onZipPickerDismissed,
        )
        AddModelSheet(
            state = state.addSheet,
            onSourcePicked = viewModel::onAddSourcePicked,
            onModelPicked = viewModel::onHandyModelPicked,
            onDismiss = viewModel::onAddSheetDismissed,
        )
        NotificationExplainerSheet(
            state = state.notificationExplainer,
            onAllow = viewModel::onNotificationExplainerAllowClicked,
            onDismiss = viewModel::onNotificationExplainerDismissed,
        )

        PrintersHost(state = printers, viewModel = viewModel.printers)
        FilamentsHost(state = filaments, viewModel = viewModel.filaments)
        PrintsHost(state = prints, viewModel = viewModel.prints)

        // Model settings (arrange-objects AC24): the settings editor over the per-object rows; keeps the last editor while it slides out.
        // Plate settings (multi-plate AC34) uses the same full screen editor.
        var lastModelSettings by remember { mutableStateOf(state.modelSettings ?: state.plateSettings) }
        val shownSettings = state.modelSettings ?: state.plateSettings
        if (shownSettings != null) lastModelSettings = shownSettings
        AnimatedVisibility(
            visible = shownSettings != null,
            enter = slideInVertically(tween(300)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(250)) { it } + fadeOut(tween(200)),
        ) {
            lastModelSettings?.let { ModalEditorSheet(editor = it) }
        }

        AnimatedUndoToast(
            toast = state.toast,
            fromTop = true,
            onAction = viewModel::onToastActionClicked,
            onExpired = viewModel::onToastExpired,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .besideSidebar()
                .padding(top = if (state.sidebar != null) 64.dp else 114.dp, start = 16.dp, end = 16.dp), // below top bar + cube row (one row in the split view)
        )

        state.changesPrompt?.let { prompt ->
            de.crysxd.pocketknife.ui.settings.ChangesSheet(prompt = prompt, onPicked = viewModel::onChangesPromptPicked)
        }

        state.renameDialog?.let { dialog ->
            RenameDialog(
                dialog = dialog,
                onTextChanged = viewModel::onRenameTextChanged,
                onConfirm = viewModel::onRenameConfirmed,
                onDismiss = viewModel::onRenameDismissed,
            )
        }

        state.objects?.let { objects -> ObjectsSheet(state = objects, add = state.addButton, viewModel = viewModel) }

        state.platesOverview?.let { overview -> PlatesOverviewSheet(overview = overview, viewModel = viewModel) }
        state.plateDelete?.let { dialog -> PlateDeleteDialog(dialog = dialog, viewModel = viewModel) }

        state.gcodeError?.let { error ->
            GcodeErrorSheet(state = error, onEdit = viewModel::onGcodeErrorEditClicked, onClose = viewModel::onGcodeErrorDismissed)
        }

        state.cantSlice?.let { sheet -> CantSliceSheet(state = sheet, viewModel = viewModel) }
        state.sliceGate?.let { gate -> SliceGateSheet(state = gate, viewModel = viewModel) }
        state.matchFilaments?.let { match -> MatchFilamentsSheet(state = match, viewModel = viewModel) }
        state.preview?.takeIf { it.detailsOpen }?.details?.let { details -> ResultDetailsSheet(details = details, viewModel = viewModel) }
        state.preview?.layerItems?.sheet?.let { sheet -> LayerItemSheet(state = sheet, viewModel = viewModel) }

        state.outsideBedDialog?.let { dialog -> OutsideBedDialog(dialog = dialog, viewModel = viewModel) }

        state.dialog?.let { dialog ->
            AlertDialog(
                onDismissRequest = viewModel::onDialogDismissed,
                confirmButton = { PillTextButton(onClick = viewModel::onDialogDismissed) { Text(dialog.button) } },
                title = { Text(dialog.title) },
                text = { Text(dialog.message) },
            )
        }
    }
}

/** Fades a block out under a covering panel (alpha only: a touch-blocking input here took the taps meant for the sheet behind it). */
private fun Modifier.fadeOut(alpha: Float): Modifier = graphicsLayer { this.alpha = alpha }

/** The cube button (36) with the views row's padding around it. */
private val CubeSlotWidth = 60.dp

@Composable
private fun Overlays(
    state: EditorState,
    viewModel: EditorViewModel,
    /** tablet-layout AC23: how far the bottom cards move left to keep clear of the Slice button. */
    cardShift: Dp = 0.dp,
    /** tablet-layout AC25: what the sidebar covers, at its current width. */
    sidebarFootprint: Int = 0,
    /** Size (px) and lower edge (window px) of the bottom cards. */
    onCards: (size: IntSize, bottomPx: Float) -> Unit = { _, _ -> },
) {
    val sidebar = state.sidebar
    // Split view: the overlays start right of the sidebar (its footprint minus the 16 dp these rows already pad) or at the left edge when hidden.
    // Showing and hiding animates, a change of width (dragged) applies at once.
    val sidebarShown by animateFloatAsState(targetValue = if (sidebar?.visible == true) 1f else 0f, animationSpec = tween(260), label = "sidebar-pad")
    val sidebarPad = ((sidebarFootprint - 16) * sidebarShown).coerceAtLeast(0f).dp
    // Chip navigation AC5 / AC6: a sheet covers the screen (not in the split view): More / Undo, the views row, the layer slider and the cards fade out.
    val covers = sidebar == null && state.sheet != null
    val coverAlpha by animateFloatAsState(targetValue = if (covers) 0f else 1f, animationSpec = tween(250), label = "cover-alpha")
    val fade = Modifier.fadeOut(alpha = coverAlpha)
    // Faded out completely: the blocks leave the composition, so the sheet behind them gets every touch.
    val shown = coverAlpha > 0f
    // Chip navigation AC14: only the bottom cards make room for the card around the chips.
    val cardsAlpha by animateFloatAsState(targetValue = if (covers || state.sheetFloats) 0f else 1f, animationSpec = tween(200), label = "cards-alpha")
    // The open sheet in the top bar (AC6); null = closed or split view.
    val sheetTab = if (covers) state.sheet?.tab else null
    Box(Modifier.fillMaxSize().statusBarsPadding().padding(start = sidebarPad)) {
        Column(Modifier.fillMaxSize()) {
            val viewsScroll = rememberScrollState()
            // Views closed (e.g. one picked while scrolled right): back to the start of the row.
            LaunchedEffect(state.views.open) { if (!state.views.open) viewsScroll.animateScrollTo(0) }
            val viewsInline = sidebar != null // split view: the cube button in the top row, between the leading and trailing buttons
            // The padding is inside the scroll so the buttons keep their shadow and scroll to the edge.
            val viewsRow: @Composable (Modifier) -> Unit = { outer ->
                Row(
                    modifier = outer
                        .then(if (viewsInline) Modifier.fadedEdges(16.dp) else Modifier) // next to the buttons: no hard cut where views scroll away
                        .horizontalScroll(viewsScroll)
                        .padding(start = 16.dp, end = if (viewsInline) 8.dp else 16.dp, top = 4.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ViewsMenu(state = state, viewModel = viewModel)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                var lastBack by remember { mutableStateOf(state.backButton) }
                if (state.backButton != null) lastBack = state.backButton
                AnimatedVisibility(visible = state.backButton != null, enter = fadeIn() + scaleIn(initialScale = 0.6f), exit = fadeOut() + scaleOut(targetScale = 0.6f)) {
                    lastBack?.let { back ->
                        CircleButton(
                            icon = Icons.back,
                            contentDescription = back.accessibilityLabel,
                            enabled = true,
                            onClick = viewModel::onBackClicked,
                            // A sheet is open: a bare icon on the panel, like the other sheets' header buttons (chip-navigation AC6).
                            plain = sheetTab != null,
                        )
                    }
                }
                if (sidebar != null && !sidebar.visible) {
                    if (state.backButton != null) Spacer(Modifier.width(8.dp))
                    CircleButton(icon = Icons.sidebar, contentDescription = sidebar.toggleAccessibilityLabel, enabled = true, onClick = viewModel::onSidebarToggleClicked)
                }
                if (viewsInline) {
                    // Multi-plate AC1: the split view's plate dropdown, first in the row; the cube button follows.
                    if (state.plateSwitcher != null) {
                        // What the row needs behind the pill: the cube button and the trailing buttons.
                        val reserved = CubeSlotWidth + (if (state.projectMenu != null) 52.dp else 0.dp) + (if (state.arrangeAll.inTopBar) 52.dp else 0.dp) + (if (state.undo.visible) 44.dp else 0.dp)
                        PlateDropdown(
                            state = state,
                            viewModel = viewModel,
                            modifier = Modifier
                                .padding(start = if (sidebar?.visible == true) 0.dp else 8.dp)
                                .layout { measurable, constraints ->
                                    val max = minOf((if (state.views.open) 160.dp else 280.dp).roundToPx(), // open camera views need the room
                                        constraints.maxWidth - reserved.roundToPx()).coerceAtLeast(0)
                                    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = max))
                                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                                },
                        )
                    }
                    viewsRow(Modifier.weight(1f))
                } else {
                    // Chip navigation AC6: with a sheet open its title takes the dropdown's place (cross-fade).
                    Crossfade(targetState = sheetTab, modifier = Modifier.weight(1f), label = "top-title") { tab ->
                        Box(Modifier.fillMaxWidth().height(44.dp).padding(start = 8.dp, end = 8.dp), contentAlignment = Alignment.CenterStart) {
                            if (tab != null) {
                                SheetTopTitle(tab = tab, viewModel = viewModel)
                            } else if (state.plateSwitcher != null) {
                                // Multi-plate AC1: the plate dropdown next to Back; may grow into all the free width (long names), the buttons stay on the right.
                                PlateDropdown(state = state, viewModel = viewModel)
                            }
                        }
                    }
                }
                // AC6: the sheet's own buttons take the place of More / Undo (cross-fade).
                // End-aligned, no size animation: the "+" sits where Undo sat instead of starting at the old (wider) row's left edge.
                androidx.compose.animation.AnimatedContent(
                    targetState = sheetTab,
                    contentAlignment = Alignment.CenterEnd,
                    transitionSpec = {
                        (fadeIn(tween(200)) togetherWith fadeOut(tween(200))).using(androidx.compose.animation.SizeTransform(clip = false) { _, _ -> androidx.compose.animation.core.snap() })
                    },
                    label = "top-buttons",
                ) { tab ->
                if (tab != null) SheetTopButtons(tab = tab, viewModel = viewModel) else Row(verticalAlignment = Alignment.CenterVertically) {
                state.projectMenu?.let { menu -> MoreMenu(menu = menu, onProjectAction = viewModel::onProjectMenuAction, onTool = viewModel::onMoreToolPicked, layout = state.layout) }
                if (state.projectMenu != null) Spacer(Modifier.width(8.dp))
                // tablet-layout AC30
                if (state.arrangeAll.inTopBar) {
                    CircleButton(
                        icon = Icons.arrangeAll,
                        contentDescription = state.arrangeAll.accessibilityLabel,
                        enabled = state.arrangeAll.canArrange,
                        onClick = viewModel::onArrangeAll,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                if (state.undo.visible) {
                    CircleButton(
                        icon = Icons.undo,
                        contentDescription = state.undo.accessibilityLabel,
                        enabled = state.undo.enabled,
                        onClick = viewModel::onUndo,
                    )
                }
                }
                }
            }
            // Split view: the cube button sits in the top row after the plate dropdown (the back button lives in the sidebar).
            if (!viewsInline && shown) viewsRow(Modifier.fillMaxWidth().then(fade))
            // Free space between the cube row and bottom cards: the layer slider is centred in it.
            var sliderAreaHeight by remember { mutableStateOf(0.dp) }
            val sliderDensity = androidx.compose.ui.platform.LocalDensity.current
            Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { sliderAreaHeight = with(sliderDensity) { it.height.toDp() } }.then(fade)) {
                val sliderPreview = state.preview?.takeIf { !it.loading && it.layerCount > 1 }
                var lastSliderPreview by remember { mutableStateOf(sliderPreview) }
                if (sliderPreview != null) lastSliderPreview = sliderPreview
                if (shown) androidx.compose.animation.AnimatedVisibility(
                    visible = sliderPreview != null,
                    // Purely horizontal, after the bottom cards settled.
                    enter = slideInHorizontally(tween(durationMillis = 380, delayMillis = 250)) { it } + fadeIn(tween(250, delayMillis = 250)),
                    exit = slideOutHorizontally(tween(220)) { it } + fadeOut(tween(220)),
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
                ) {
                    lastSliderPreview?.let { preview ->
                        LayerSlider(
                            preview = preview,
                            onLayerChanged = viewModel::onLayerChanged,
                            onLayerStepped = viewModel::onLayerStepped,
                            viewModel = viewModel,
                            split = sidebar != null,
                            freeHeight = sliderAreaHeight,
                            modifier = Modifier,
                        )
                    }
                }
            }
            if (cardsAlpha > 0f) Column(
                modifier = Modifier
                    .offset(x = -cardShift)
                    .fillMaxWidth()
                    .wrapContentWidth(Alignment.CenterHorizontally)
                    .then(Modifier.fadeOut(alpha = cardsAlpha))
                    .then(if (sidebar != null) Modifier.widthIn(max = LayerSliderLayout.cardsMaxWidth(preview = state.preview != null).dp) else Modifier.tabletBarWidth(layout = state.layout)) // cards as wide as the tab bar (split view: Arrange card 480)
                    .fillMaxWidth()
                    .padding(
                        start = 12.dp,
                        end = 12.dp,
                        top = 20.dp,
                        // AC7, AC14: 12 above the chip row (the cards' own spacing), 20 from the screen edge without one below the cards.
                        bottom = if (state.navBar != null && sidebar?.visible != true) 12.dp else 20.dp,
                    )
                    .onGloballyPositioned { onCards(it.size, it.boundsInWindow().bottom) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.hint?.takeIf { sidebar == null }?.let { hint ->
                    Surface(shape = Shapes.row, color = MaterialTheme.colorScheme.errorContainer) {
                        Text(
                            hint,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                state.warning?.takeIf { sidebar == null }?.let { warning ->
                    PlateWarning(state = state, warning = warning, viewModel = viewModel)
                }
                // Keeps the sheet's last content while it animates away.
                var lastArrange by remember { mutableStateOf(state.arrange) }
                if (state.arrange != null) lastArrange = state.arrange
                // Slice button → progress card → legend + preview card morph into each other.
                AnimatedContent(
                    targetState = state,
                    contentKey = { it.bottomStage() },
                    contentAlignment = Alignment.BottomCenter,
                    transitionSpec = {
                        // Sequential, not a crossfade: the leaving stage scales/slides away (opaque), then the new one scales/slides
                        // in. No smooth fade: a translucent card shows its Android shadow as a grey block and an alpha layer
                        // clips the shadow. The `snap` fades only switch visibility at the right moment (alpha 0 or 1, never between).
                        (
                            (fadeIn(snap(delayMillis = STAGE_OUT_MS)) +
                                scaleIn(tween(300, delayMillis = STAGE_OUT_MS), initialScale = 0.9f) +
                                slideInVertically(tween(300, delayMillis = STAGE_OUT_MS)) { it / 4 }) togetherWith
                                (fadeOut(snap(delayMillis = STAGE_OUT_MS)) +
                                    scaleOut(tween(STAGE_OUT_MS), targetScale = 0.85f) +
                                    slideOutVertically(tween(STAGE_OUT_MS)) { it / 3 }) using
                                SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 0.85f, stiffness = 500f) }
                        ).apply { targetContentZIndex = 1f }
                    },
                    label = "bottom-stage",
                ) { shown ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // The Arrange sheet takes the Slice button's place (arrange-objects AC7).
                        if (shown.arrange != null) {
                            lastArrange?.let { ArrangeSheet(state = it, viewModel = viewModel) }
                        }
                        // Multi-color AC17: the prime tower panel takes the Slice button's place while the tower is selected.
                        var lastTower by remember { mutableStateOf(shown.tower) }
                        if (shown.tower != null) lastTower = shown.tower
                        if (shown.tower != null) lastTower?.let { TowerPanel(state = state.tower ?: it, viewModel = viewModel) }
                        // Empty plate (empty-plate AC1): the card sits where the Slice button sits; Kotlin hides the button meanwhile.
                        // Slides up / down like the editor sheets; keeps the last card while it leaves.
                        var lastEmptyPlate by remember { mutableStateOf(shown.emptyPlate) }
                        if (shown.emptyPlate != null) lastEmptyPlate = shown.emptyPlate
                        AnimatedVisibility(
                            visible = shown.emptyPlate != null,
                            enter = slideInVertically(tween(300)) { it } + fadeIn(tween(200)),
                            exit = slideOutVertically(tween(250)) { it } + fadeOut(tween(200)),
                        ) {
                            lastEmptyPlate?.let { EmptyPlateCard(state = it, add = state.addButton, onAdd = viewModel::onAddClicked) }
                        }
                        // Multi-color AC10: on phones the Objects bar takes the Slice button's place and carries Slice itself.
                        shown.objectsBar?.takeIf { sidebar?.visible != true }?.let { bar ->
                            ObjectsBar(bar = bar, slice = shown.sliceButton, viewModel = viewModel)
                        }
                        shown.sliceButton?.takeIf { shown.arrange == null && shown.objectsBar == null && shown.tower == null && sidebar == null }?.let { button ->
                            if (button.split) {
                                SplitSliceButton(button = button, viewModel = viewModel, fullWidth = false)
                            } else {
                                AccentButton(
                                    onClick = viewModel::onSliceClicked,
                                    enabled = button.enabled,
                                    modifier = Modifier.height(52.dp),
                                    contentPadding = PaddingValues(horizontal = 32.dp),
                                ) {
                                    Text(button.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        // Live values from the current state, the shown snapshot only decides the stage.
                        if (shown.progress != null && sidebar == null) state.progress?.let { ProgressCard(it, onCancel = viewModel::onCancelClicked) }
                        if (shown.preview != null) {
                            state.preview?.let { preview ->
                                // Fixed height so the legend appearing never moves the layout (layer slider stays put).
                                Box(Modifier.fillMaxWidth().height(32.dp)) {
                                    androidx.compose.animation.AnimatedVisibility(visible = preview.legend.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
                                        Legend(preview, onColorMode = viewModel::onColorModeSelected)
                                    }
                                }
                                PreviewCard(
                                    preview = preview,
                                    onMoveChanged = viewModel::onMoveChanged,
                                    onMoveStepped = viewModel::onMoveStepped,
                                    onPrint = viewModel::onPrintClicked,
                                    onSliceAgain = viewModel::onSliceAgainClicked,
                                    onDetails = viewModel::onResultDetailsClicked,
                                    onAllPlates = viewModel::onPlatesOverviewClicked,
                                    onWarning = viewModel::onResultWarningClicked,
                                    warningMenu = { w -> if (w.id == "support") state.enableSupportChoice?.let { EnableSupportMenu(choice = it, viewModel = viewModel) } },
                                    showSummary = sidebar?.visible != true, // hidden sidebar: the phone card (AC16)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Cube button + camera view chips that slide in one after another. */
@Composable
private fun ViewsMenu(state: EditorState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    val views = state.views
    Surface(
        onClick = viewModel::onViewsToggled,
        shape = RoundedCornerShape(8.dp),
        color = if (views.open) colors.primaryContainer else colors.surfaceContainerLow,
        shadowElevation = 2.dp,
        modifier = Modifier.size(width = 36.dp, height = 32.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            CubeIcon(color = if (views.open) colors.primary else colors.onSurface, accent = colors.primary)
        }
    }
    var lastOptions by remember { mutableStateOf(views.options) }
    if (views.options.isNotEmpty()) lastOptions = views.options
    lastOptions.forEachIndexed { index, option ->
        androidx.compose.animation.AnimatedVisibility(
            visible = views.open,
            enter = fadeIn(tween(220, delayMillis = index * 35)) +
                slideInHorizontally(tween(220, delayMillis = index * 35)) { -it / 4 } +
                scaleIn(tween(220, delayMillis = index * 35), initialScale = 0.9f),
            exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.9f),
        ) {
            Surface(
                onClick = { viewModel.onViewPicked(option.view) },
                shape = RoundedCornerShape(6.dp),
                color = colors.surfaceContainerLow,
                shadowElevation = 2.dp,
            ) {
                Row(
                    modifier = Modifier.height(28.dp).padding(start = 8.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    CubeIcon(color = colors.onSurface, accent = colors.primary, face = option.face, hidden = option.hiddenFace, size = 16.dp)
                    Text(option.label, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun CircleButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    /** No fill and no shadow (over an open sheet); the fill fades. */
    plain: Boolean = false,
) {
    // The disc (fill + shadow) fades as one layer behind the icon; animating the fill and the shadow separately left a grey ring behind.
    val discAlpha by androidx.compose.animation.core.animateFloatAsState(targetValue = if (plain) 0f else 1f, animationSpec = tween(200), label = "circle-disc")
    val fill = MaterialTheme.colorScheme.surfaceContainerLow
    Box(Modifier.size(44.dp)) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = discAlpha }
                .shadow(elevation = 3.dp, shape = CircleShape)
                .background(fill, CircleShape),
        )
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = CircleShape,
            color = androidx.compose.ui.graphics.Color.Transparent,
            modifier = Modifier.matchParentSize(),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
                )
            }
        }
    }
}

/** Which bottom element is shown: Slice button, progress card or preview card (animation key only). */
private fun EditorState.bottomStage(): Int = when {
    arrange != null -> 3
    tower != null -> 4
    preview != null -> 2
    progress != null -> 1
    else -> 0
}

/** Feature types in the preview: horizontally scrolling chips above the preview card. */
@Composable
private fun Legend(preview: PreviewState, onColorMode: (byFilament: Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Multi-color AC29: the colour mode dropdown leads the row (only for results that used more than one filament).
        preview.layerItems?.colorMode?.let { ColorModeDropdown(state = it, onSelect = onColorMode) }
        preview.legend.forEach { item ->
            Surface(shape = Shapes.pill, color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 2.dp) {
                Row(
                    modifier = Modifier.height(32.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(10.dp).background(Color(item.color), CircleShape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
                    Text(item.label, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun LayerSlider(
    preview: PreviewState,
    onLayerChanged: (Int) -> Unit,
    onLayerStepped: (Int) -> Unit,
    viewModel: EditorViewModel,
    split: Boolean,
    freeHeight: Dp,
    modifier: Modifier,
) {
    val items = preview.layerItems
    val density = androidx.compose.ui.platform.LocalDensity.current
    var outerTop by remember { mutableStateOf(0f) }
    var trackTop by remember { mutableStateOf(0f) }
    // tablet-layout AC28: Kotlin's track for the free height; the card's other parts are what it measures beyond the track.
    var cardOther by remember { mutableStateOf(0.dp) }
    val track = LayerSliderLayout.track(split = split, freeHeight = freeHeight.value.toDouble(), otherHeight = cardOther.value.toDouble()).toFloat()
    // Thumb centre of a layer on the track (Material's thumb is 20 dp wide: its centre stays 10 dp inside each end).
    fun thumbY(layer: Int): Float {
        val fraction = if (preview.layerCount > 1) (layer - 1f) / (preview.layerCount - 1f) else 0f
        return 10f + (track - 20f) * (1f - fraction)
    }
    Box(modifier.onGloballyPositioned { outerTop = it.positionInWindow().y }) {
        Surface(modifier = Modifier.padding(start = 44.dp).width(56.dp).onSizeChanged { cardOther = with(density) { it.height.toDp() } - track.dp }, shape = Shapes.card, color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 3.dp) {
            Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StepButton(Icons.chevronUp, preview.layerUp, size = 40) { onLayerStepped(+1) }
                Text(preview.layerLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Box(Modifier.onGloballyPositioned { trackTop = it.positionInWindow().y }) {
                    Slider(
                        value = preview.layer.toFloat(),
                        onValueChange = { onLayerChanged(it.roundToInt()) },
                        valueRange = 1f..preview.layerCount.toFloat(),
                        modifier = Modifier
                            .vertical()
                            .width(track.dp)
                            .height(44.dp),
                    )
                    // Multi-color AC34: markers on the track.
                    items?.markers?.forEach { marker ->
                        LayerMarker(
                            type = marker.type,
                            label = marker.accessibilityLabel,
                            onClick = { viewModel.onLayerMarkerTapped(marker.id) },
                            modifier = Modifier.align(Alignment.TopCenter).offset(y = (thumbY(marker.layer) - 11f).dp),
                        )
                    }
                }
                Text(preview.layerCountLabel, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                StepButton(Icons.chevronDown, preview.layerDown, size = 40) { onLayerStepped(-1) }
            }
        }
        // Multi-color AC30: "+" at the current layer, left of the slider card.
        if (items != null) {
            val top = with(density) { (trackTop - outerTop).toDp() } + thumbY(preview.layer).dp - 18.dp
            LayerAddButton(label = items.addLabel, menu = items.menu, viewModel = viewModel, modifier = Modifier.offset(y = top))
        }
    }
}

/**
 * Round step button. Tap = one step; holding repeats, getting faster (layers have thousands of moves).
 */
@Composable
private fun StepButton(
    icon: ImageVector,
    state: StepButtonState,
    size: Int,
    onStep: () -> Unit,
) {
    val currentOnStep by rememberUpdatedState(onStep)
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(size.dp)
            .background(colors.secondaryContainer.copy(alpha = if (state.enabled) 1f else 0.4f), CircleShape)
            .semantics { contentDescription = state.accessibilityLabel; role = Role.Button }
            .holdToRepeat(enabled = state.enabled) { currentOnStep() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.onSecondaryContainer.copy(alpha = if (state.enabled) 1f else 0.4f))
    }
}

/** Rotates a horizontal component by -90° (bottom = start) and swaps its measured size. */
private fun Modifier.vertical(): Modifier = this
    .layout { measurable, constraints ->
        val placeable = measurable.measure(
            Constraints(
                minWidth = constraints.minHeight,
                maxWidth = constraints.maxHeight,
                minHeight = constraints.minWidth,
                maxHeight = constraints.maxWidth,
            ),
        )
        layout(placeable.height, placeable.width) {
            placeable.placeWithLayer(
                x = -(placeable.width - placeable.height) / 2,
                y = (placeable.width - placeable.height) / 2,
            ) { rotationZ = -90f }
        }
    }

/** Duration of the leaving bottom stage; the entering one starts after it. */
private const val STAGE_OUT_MS = 150

@Composable
private fun EmptyPlateCard(state: EmptyPlateState, add: AddButtonState, onAdd: () -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = Shapes.card, color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 4.dp) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(state.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Text(
                    state.message,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            AddModelButton(state = add, onClick = onAdd)
        }
    }
}

@Composable
internal fun ProgressCard(
    progress: ProgressState,
    onCancel: () -> Unit,
    /** In the sidebar: tinted, no shadow, so it stands apart from the list above. */
    tinted: Boolean = false,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = Shapes.card,
        color = if (tinted) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f) else MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = if (tinted) 0.dp else 4.dp,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(progress.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(progress.stage, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(onClick = onCancel) { Text(progress.cancelLabel) }
            }
            SliceProgressBar(fraction = progress.fraction)
            if (progress.rows.isNotEmpty()) SliceAllRows(rows = progress.rows)
        }
    }
}

/**
 * Slicing progress: eases between Orca's (jumpy) percentages and keeps a highlight sweeping over the filled part
 * so it visibly works while Orca sits on one value. Indeterminate (null) = sweep over the whole track.
 */
@Composable
private fun SliceProgressBar(fraction: Float?) {
    val animated by animateFloatAsState(targetValue = fraction ?: 1f, animationSpec = tween(durationMillis = 600), label = "progress")
    val sweep by rememberInfiniteTransition(label = "sweep").animateFloat(
        initialValue = -0.3f,
        targetValue = 1.3f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1400, easing = LinearEasing)),
        label = "sweep",
    )
    val track = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
    val fill = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(color = track, cornerRadius = radius)
        val width = size.width * animated.coerceIn(0f, 1f)
        if (width <= 0f) return@Canvas
        clipRect(right = width) {
            drawRoundRect(color = fill, size = Size(width, size.height), cornerRadius = radius)
            val center = width * sweep
            val half = size.width * 0.15f
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.White.copy(alpha = 0f), Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0f)),
                    startX = center - half,
                    endX = center + half,
                ),
            )
        }
    }
}

/** Printers AC24: the printer changed after slicing; the toolpaths are dimmed and export is off until sliced again. */
@Composable
internal fun StaleBanner(stale: de.crysxd.pocketknife.feature.editor.StaleState, onSliceAgain: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(AmberContainer, RoundedCornerShape(16.dp))
            .padding(start = 14.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stale.message, fontSize = 13.sp, color = Amber, modifier = Modifier.weight(1f))
        PillTextButton(onClick = onSliceAgain, color = Amber, containerColor = AmberAction) { Text(stale.actionLabel, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun PreviewCard(
    preview: PreviewState,
    onMoveChanged: (Int) -> Unit,
    onMoveStepped: (Int) -> Unit,
    onPrint: () -> Unit,
    onSliceAgain: () -> Unit,
    onDetails: () -> Unit,
    onAllPlates: () -> Unit,
    onWarning: (String) -> Unit,
    /** Painting AC28: the Enable support choice drops down from the result warning's button. */
    warningMenu: @Composable (ResultWarningState) -> Unit = {},
    /** False in the split view: stats, stale banner and Print live in the sidebar, the card only holds the move slider. */
    showSummary: Boolean = true,
) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = Shapes.card, color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 4.dp) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Printers AC24: the printer changed after slicing; the toolpaths are dimmed and export is off until sliced again.
            if (showSummary) preview.stale?.let { stale -> StaleBanner(stale = stale, onSliceAgain = onSliceAgain) }
            // Multi-color AC23a, AC26: warnings of the result.
            if (showSummary) preview.warnings.forEach { warning -> ResultWarningBanner(warning = warning, onClick = { onWarning(warning.id) }, menu = { warningMenu(warning) }) }
            if (preview.loading) {
                Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(preview.loadingLabel, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StepButton(Icons.chevronLeft, preview.movePrevious, size = 36) { onMoveStepped(-1) }
                    Slider(
                        value = preview.move.toFloat(),
                        onValueChange = { onMoveChanged(it.roundToInt()) },
                        valueRange = 0f..preview.moveCount.coerceAtLeast(1).toFloat(),
                        enabled = preview.moveCount > 0,
                        modifier = Modifier.weight(1f),
                    )
                    StepButton(Icons.chevronRight, preview.moveNext, size = 36) { onMoveStepped(+1) }
                    Text(preview.moveLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 54.dp))
                }
            }
            if (showSummary) Row(verticalAlignment = Alignment.CenterVertically) {
                // Multi-color AC25: the stats open the per slot sheet.
                val detailsModifier = if (preview.details != null) {
                    Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = preview.details!!.accessibilityLabel, onClick = onDetails)
                } else {
                    Modifier.weight(1f)
                }
                Row(detailsModifier, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(preview.time, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(preview.material, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        preview.allPlatesLink?.let { link -> AllPlatesLink(text = link, onClick = onAllPlates) }
                    }
                    if (preview.details != null) Icon(Icons.chevronRight, contentDescription = null, modifier = Modifier.padding(start = 6.dp).size(16.dp))
                }
                AccentButton(onClick = onPrint, enabled = preview.printEnabled, modifier = Modifier.height(48.dp), contentPadding = PaddingValues(horizontal = 26.dp)) {
                    Icon(Icons.print, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(preview.printLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/**
 * "…" bottom sheet: Project section (Duplicate / Export 3MF / Rename project, projects AC21) and Tools section (phones: Arrange all; Select all, Delete all).
 * Mirror: the `moreMenuSheet` in iosApp/Editor/EditorScreen.swift
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun MoreMenu(
    menu: de.crysxd.pocketknife.feature.editor.ProjectMenuState,
    onProjectAction: (de.crysxd.pocketknife.feature.project.ProjectAction) -> Unit,
    onTool: (de.crysxd.pocketknife.feature.editor.MoreTool) -> Unit,
    layout: de.crysxd.pocketknife.core.WindowLayout,
) {
    var open by remember { mutableStateOf(false) }
    var anchorBottom by remember { mutableStateOf(0) }
    Box(Modifier.onGloballyPositioned { anchorBottom = it.boundsInWindow().bottom.toInt() }) {
        CircleButton(
            icon = Icons.more,
            contentDescription = menu.accessibilityLabel,
            enabled = true,
            onClick = { open = true },
        )
        if (open && menu.popover) {
            AnchoredPopover(onDismiss = { open = false }, anchorBottom = anchorBottom, width = 300.dp, corner = 16.dp) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    MoreMenuContent(
                        menu = menu,
                        onProjectAction = onProjectAction,
                        onTool = onTool,
                        pick = { action ->
                            open = false
                            action()
                        },
                    )
                }
            }
        }
    }
    if (!open || menu.popover) return
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun pick(action: () -> Unit) {
        scope.launch {
            sheetState.hide()
            open = false
            action()
        }
    }
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = { open = false },
        sheetState = sheetState,
        sheetMaxWidth = sheetMaxWidthFor(layout = layout),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 12.dp)) {
            MoreMenuContent(menu = menu, onProjectAction = onProjectAction, onTool = onTool, pick = ::pick)
        }
    }
}

/** Project and Tools rows: the same in the sheet and in the popover. [pick] closes the menu, then runs the action. */
@Composable
private fun ColumnScope.MoreMenuContent(
    menu: de.crysxd.pocketknife.feature.editor.ProjectMenuState,
    onProjectAction: (de.crysxd.pocketknife.feature.project.ProjectAction) -> Unit,
    onTool: (de.crysxd.pocketknife.feature.editor.MoreTool) -> Unit,
    pick: (() -> Unit) -> Unit,
) {
    MoreSectionTitle(menu.projectTitle)
    menu.items.forEach { item ->
        MoreRow(
            icon = when (item.action) {
                de.crysxd.pocketknife.feature.project.ProjectAction.Rename -> Icons.pencil
                de.crysxd.pocketknife.feature.project.ProjectAction.Duplicate -> Icons.duplicate
                else -> Icons.share
            },
            label = item.label,
            enabled = item.enabled,
            onClick = { pick { onProjectAction(item.action) } },
        )
    }
    if (menu.tools.isNotEmpty()) {
        MoreSectionTitle(menu.toolsTitle)
        menu.tools.forEach { tool ->
            MoreRow(
                icon = when (tool.tool) {
                    de.crysxd.pocketknife.feature.editor.MoreTool.ArrangeAll -> Icons.arrangeAll
                    de.crysxd.pocketknife.feature.editor.MoreTool.SelectAll -> Icons.check
                    de.crysxd.pocketknife.feature.editor.MoreTool.DeleteAll -> Icons.trash
                },
                label = tool.label,
                enabled = tool.enabled,
                destructive = tool.destructive,
                onClick = { pick { onTool(tool.tool) } },
            )
        }
    }
}

@Composable
private fun MoreSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun MoreRow(icon: ImageVector, label: String, enabled: Boolean, destructive: Boolean = false, onClick: () -> Unit) {
    val color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Surface(onClick = onClick, enabled = enabled, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.heightIn(min = 52.dp).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = color.copy(alpha = if (enabled) 1f else 0.38f),
            )
            Text(
                label,
                fontSize = 17.sp,
                color = color.copy(alpha = if (enabled) 1f else 0.38f),
            )
        }
    }
}

/** Fades the content out over [width] at the left and right edge (scrolling rows that end mid-screen). */
private fun Modifier.fadedEdges(width: androidx.compose.ui.unit.Dp): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = (width.toPx() / size.width).coerceIn(0f, 0.5f)
        drawRect(
            brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                0f to androidx.compose.ui.graphics.Color.Transparent,
                fade to androidx.compose.ui.graphics.Color.Black,
                1f - fade to androidx.compose.ui.graphics.Color.Black,
                1f to androidx.compose.ui.graphics.Color.Transparent,
            ),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
    }


/** Non-blocking warning above the Slice button (arrange-objects AC27); painting AC28: with an Enable support button whose choice drops down. */
@Composable
internal fun PlateWarning(state: EditorState, warning: String, viewModel: EditorViewModel) {
    Surface(shape = Shapes.row, color = AmberContainer) {
        Row(
            Modifier.padding(start = 14.dp, top = 8.dp, end = if (state.warningActionLabel != null) 6.dp else 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                warning,
                modifier = Modifier.weight(1f, fill = false),
                color = Amber,
                fontSize = 13.sp,
                textAlign = if (state.warningActionLabel != null) TextAlign.Start else TextAlign.Center,
            )
            state.warningActionLabel?.let { label ->
                Box {
                    PillTextButton(onClick = viewModel::onEnableSupportWarningClicked, color = Amber, containerColor = AmberAction) { Text(label, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                    state.enableSupportChoice?.let { EnableSupportMenu(choice = it, viewModel = viewModel) }
                }
            }
        }
    }
}
