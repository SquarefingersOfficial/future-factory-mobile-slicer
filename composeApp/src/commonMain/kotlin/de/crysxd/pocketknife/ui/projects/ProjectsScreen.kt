package de.crysxd.pocketknife.ui.projects

import de.crysxd.pocketknife.ui.theme.appPalette
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.core.BlockingLoaderState
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.WindowLayout
import de.crysxd.pocketknife.feature.project.MenuItemState
import de.crysxd.pocketknife.feature.project.ProjectAction
import de.crysxd.pocketknife.feature.project.ProjectCardState
import de.crysxd.pocketknife.feature.project.ProjectSelectionState
import de.crysxd.pocketknife.feature.project.ProjectsState
import de.crysxd.pocketknife.feature.project.ProjectsViewModel
import de.crysxd.pocketknife.feature.project.RenameDialogState
import de.crysxd.pocketknife.feature.project.ToastState
import de.crysxd.pocketknife.ui.editor.BackEffect
import de.crysxd.pocketknife.ui.editor.FilePickerEffect
import de.crysxd.pocketknife.ui.editor.ReviewEffect
import de.crysxd.pocketknife.ui.editor.ShareEffect
import de.crysxd.pocketknife.ui.editor.rememberThumbnail
import de.crysxd.pocketknife.ui.pro.SaleBannerCard
import de.crysxd.pocketknife.ui.theme.AccentButton
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.PillTextButton
import de.crysxd.pocketknife.ui.theme.Shapes
import de.crysxd.pocketknife.ui.theme.currentWindowLayout
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.delay

/** Entering and leaving selection mode: the old controls fade out as the new ones fade in. */
private fun selectionFade(): ContentTransform = ContentTransform(fadeIn(tween(220)), fadeOut(tween(150)), sizeTransform = SizeTransform(clip = false))

/** Projects (projects spec). Stateless: renders [ProjectsState], forwards intents. Mirror: iosApp/Projects/ProjectsScreen.swift */
@Composable
fun ProjectsScreen(
    state: ProjectsState,
    viewModel: ProjectsViewModel,
    /** Project whose editor is loading: its card shows a spinner. */
    openingId: String? = null,
) {
    FilePickerEffect(open = state.filePicker, onPicked = viewModel::onFilePicked, onCancelled = viewModel::onFilePickCancelled)
    ShareEffect(share = state.share, onDismissed = viewModel::onShareDismissed)
    ReviewEffect(request = state.requestReview, onHandled = viewModel::onReviewRequestHandled)
    BackEffect(enabled = state.selection != null, onBack = viewModel::onSelectionCancelled)

    // Medium + Expanded (tablet-layout AC18): adaptive grid, header in one row, actions in the header instead of the bottom bar.
    val tablet = currentWindowLayout() != WindowLayout.Compact
    val sidePadding = if (tablet) 40.dp else 16.dp
    val gap = if (tablet) 20.dp else 12.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            if (tablet) {
                TabletHeader(state = state, viewModel = viewModel)
            } else {
                Header(state = state, viewModel = viewModel)
                if (state.searchVisible) {
                    SearchField(
                        query = state.searchQuery,
                        placeholder = state.searchPlaceholder,
                        onChanged = viewModel::onSearchChanged,
                    )
                }
            }
            if (state.searchVisible) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = sidePadding),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedContent(
                        targetState = state.selection?.selectAllLabel,
                        transitionSpec = { selectionFade() },
                        contentKey = { it != null },
                        contentAlignment = Alignment.CenterStart,
                        label = "selectAll",
                    ) { selectAllLabel ->
                        if (selectAllLabel != null) {
                            PillTextButton(onClick = viewModel::onSelectAllClicked) {
                                Text(selectAllLabel, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            }
                        } else {
                            Text(state.countLabel, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AnimatedContent(targetState = state.selectLabel, transitionSpec = { selectionFade() }, label = "select") { label ->
                            if (label != null) {
                                PillTextButton(onClick = viewModel::onSelectClicked) {
                                    Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                        if (state.sortVisible) {
                            PillTextButton(onClick = viewModel::onSortClicked) {
                                Text(state.sortLabel, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.size(4.dp))
                                Icon(Icons.sort, contentDescription = null, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
            AnimatedContent(
                targetState = state.saleBanner,
                transitionSpec = { selectionFade() },
                contentKey = { it != null },
                label = "saleBanner",
            ) { banner ->
                if (banner != null) {
                    SaleBannerCard(
                        state = banner,
                        onClick = viewModel::onSaleBannerClicked,
                        onDismiss = viewModel::onSaleBannerDismissed,
                        modifier = Modifier.padding(horizontal = sidePadding, vertical = 6.dp),
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (state.cards.isNotEmpty()) {
                    LazyVerticalGrid(
                        columns = if (tablet) GridCells.Adaptive(200.dp) else GridCells.Fixed(2),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = sidePadding, end = sidePadding, top = 4.dp, bottom = 120.dp),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        items(state.cards, key = { it.id }) { card ->
                            ProjectCard(card = card, viewModel = viewModel, opening = card.id == openingId, modifier = Modifier.animateItem())
                        }
                    }
                }
                state.emptyTitle?.let { title ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 32.dp)
                            .padding(bottom = 100.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(title, fontSize = if (state.emptyMessage != null) 20.sp else 15.sp, fontWeight = if (state.emptyMessage != null) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center)
                        state.emptyMessage?.let {
                            Text(it, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }

        if (!tablet) {
            BottomBar(state = state, viewModel = viewModel, modifier = Modifier.align(Alignment.BottomCenter))
        }

        AnimatedUndoToast(
            toast = state.toast,
            fromTop = false,
            onAction = viewModel::onUndoClicked,
            onExpired = viewModel::onToastExpired,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 100.dp, start = 16.dp, end = 16.dp),
        )

        AnimatedBlockingLoader(state = state.blockingLoader)

        de.crysxd.pocketknife.ui.common.ZipPickerSheet(
            state = state.zipPicker,
            onEntryToggled = viewModel::onZipEntryToggled,
            onFolderExpandToggled = viewModel::onZipFolderExpandToggled,
            onSelectAllToggled = viewModel::onZipSelectAllToggled,
            onImport = viewModel::onZipImportClicked,
            onDismiss = viewModel::onZipPickerDismissed,
        )

        state.renameDialog?.let { dialog ->
            RenameDialog(
                dialog = dialog,
                onTextChanged = viewModel::onRenameTextChanged,
                onConfirm = viewModel::onRenameConfirmed,
                onDismiss = viewModel::onRenameDismissed,
            )
        }

        state.dialog?.let { dialog ->
            AlertDialog(
                onDismissRequest = viewModel::onDialogDismissed,
                confirmButton = { PillTextButton(onClick = viewModel::onDialogDismissed) { Text(dialog.button) } },
                title = { Text(dialog.title) },
                text = { Text(dialog.message) },
            )
        }

        state.confirmDelete?.let { dialog ->
            AlertDialog(
                onDismissRequest = viewModel::onDeleteSelectedDismissed,
                confirmButton = {
                    Button(
                        onClick = viewModel::onDeleteSelectedConfirmed,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                    ) { Text(dialog.confirmLabel) }
                },
                dismissButton = { PillTextButton(onClick = viewModel::onDeleteSelectedDismissed) { Text(dialog.cancelLabel) } },
                title = { Text(dialog.title) },
                text = { Text(dialog.message) },
            )
        }

        state.stoppedDialog?.let { dialog ->
            AlertDialog(
                onDismissRequest = viewModel::onStoppedDialogDismissed,
                confirmButton = { PillTextButton(onClick = viewModel::onStoppedDialogOpenClicked) { Text(dialog.openLabel) } },
                dismissButton = { PillTextButton(onClick = viewModel::onStoppedDialogDismissed) { Text(dialog.okLabel) } },
                title = { Text(dialog.title) },
                text = { Text(dialog.message) },
            )
        }
    }
}

@Composable
private fun Header(state: ProjectsState, viewModel: ProjectsViewModel) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // "Select projects" is wider than the phone title size allows next to Cancel.
        AnimatedContent(
            targetState = state.title to (state.selection != null),
            transitionSpec = { selectionFade() },
            contentAlignment = Alignment.CenterStart,
            label = "title",
        ) { (title, selecting) ->
            Text(title, style = MaterialTheme.typography.headlineSmall.copy(fontSize = if (selecting) 28.sp else 34.sp), fontWeight = FontWeight.Bold, maxLines = 1)
        }
        Spacer(Modifier.weight(1f))
        AnimatedContent(
            targetState = state.selection,
            transitionSpec = { selectionFade() },
            contentKey = { it != null },
            contentAlignment = Alignment.CenterEnd,
            label = "headerAction",
        ) { selection ->
            if (selection != null) {
                PillTextButton(onClick = viewModel::onSelectionCancelled) { Text(selection.cancelLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            } else {
                // App settings button (App settings AC1).
                Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable(onClick = viewModel::onSettingsClicked).semantics { contentDescription = state.settingsLabel },
                    contentAlignment = Alignment.Center,
                ) { Icon(remember(state.settingsIconPath) { Icons.fromPath(state.settingsIconPath) }, contentDescription = null, modifier = Modifier.size(24.dp)) }
            }
        }
    }
}

/** Tablet header (AC18): title left; search, Open file, settings, New project right, in one row. */
@Composable
private fun TabletHeader(state: ProjectsState, viewModel: ProjectsViewModel) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(88.dp)
            .padding(start = 40.dp, end = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(state.title, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 34.sp), fontWeight = FontWeight.Bold)
        // The search field takes the free width (up to 280 dp) so the row never overflows on 800 to 900 dp windows.
        if (state.searchVisible) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                SearchField(
                    query = state.searchQuery,
                    placeholder = state.searchPlaceholder,
                    onChanged = viewModel::onSearchChanged,
                    inHeader = true,
                )
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        AnimatedContent(
            targetState = state.selection,
            transitionSpec = { selectionFade() },
            contentKey = { it != null },
            contentAlignment = Alignment.CenterEnd,
            label = "headerActions",
        ) { selection ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (selection != null) {
                PillTextButton(onClick = viewModel::onSelectionCancelled) { Text(selection.cancelLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                DeleteSelectedButton(selection = selection, onClick = viewModel::onDeleteSelectedClicked, modifier = Modifier.height(48.dp))
            } else {
                PillTextButton(onClick = viewModel::onOpenFileClicked, enabled = state.blockingLoader == null) {
                    Icon(Icons.download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(state.openFileLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable(onClick = viewModel::onSettingsClicked).semantics { contentDescription = state.settingsLabel },
                    contentAlignment = Alignment.Center,
                ) { Icon(remember(state.settingsIconPath) { Icons.fromPath(state.settingsIconPath) }, contentDescription = null, modifier = Modifier.size(24.dp)) }
                Button(
                    onClick = viewModel::onNewProjectClicked,
                    modifier = Modifier.height(48.dp),
                ) {
                    Icon(Icons.plus, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(state.newProjectLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, placeholder: String, onChanged: (String) -> Unit, inHeader: Boolean = false) {
    Row(
        modifier = (if (inHeader) Modifier.widthIn(max = 280.dp).fillMaxWidth().height(48.dp) else Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(56.dp))
            .clip(Shapes.pill)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.search, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(placeholder, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = query,
                onValueChange = onChanged,
                singleLine = true,
                textStyle = TextStyle(fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = placeholder },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectCard(card: ProjectCardState, viewModel: ProjectsViewModel, opening: Boolean, modifier: Modifier = Modifier) {
    var menuOpen by remember { mutableStateOf(false) }
    val borderWidth by animateDpAsState(if (card.selected == true) 3.dp else 0.dp, label = "selectionBorder")
    Box(modifier) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = 2.dp,
            border = when {
                borderWidth > 0.dp -> BorderStroke(borderWidth, MaterialTheme.colorScheme.primary)
                // The shadow does not show on the dark page.
                appPalette.dark -> BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
                else -> null
            },
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(
                    enabled = true,
                    // While selecting every card toggles, also the ones that can't be opened.
                    onClick = { if (card.openEnabled || card.selected != null) viewModel.onCardClicked(card.id) },
                    onLongClick = { viewModel.onCardLongPressed(card.id) },
                )
                .then(card.selected?.let { Modifier.semantics { toggleableState = ToggleableState(it) } } ?: Modifier),
        ) {
            Column {
                Box {
                    Thumbnail(path = card.thumbnailPath, version = card.thumbnailVersion)
                    val overlay by androidx.compose.animation.core.animateFloatAsState(if (opening) 1f else 0f, label = "opening")
                    if (overlay > 0f) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .graphicsLayer { alpha = overlay }
                                .background(Color.Black.copy(alpha = 0.35f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp, color = Color.White)
                        }
                    }
                }
                Column(
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(card.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (card.date.isNotEmpty()) Text(card.date, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    if (card.meta.isNotEmpty() || card.filamentColors.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            card.filamentColors.forEach { color ->
                                Box(
                                    Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(Color(color.toInt()))
                                        .border(1.dp, appPalette.hairline(lightAlpha = 0.28f), CircleShape),
                                )
                            }
                            Text(card.meta, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        AnimatedContent(
            targetState = card.selected,
            transitionSpec = { (fadeIn(tween(200)) + scaleIn(initialScale = 0.6f)) togetherWith (fadeOut(tween(150)) + scaleOut(targetScale = 0.6f)) using SizeTransform(clip = false) },
            contentKey = { it != null },
            contentAlignment = Alignment.TopEnd,
            modifier = Modifier.align(Alignment.TopEnd),
            label = "cardCorner",
        ) { selected ->
            if (selected != null) {
                SelectionCheck(selected = selected, modifier = Modifier.padding(10.dp))
            } else {
                Box(
                    modifier = Modifier
                        .padding(4.dp)
                        .size(44.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClickLabel = card.menuAccessibilityLabel,
                        ) { menuOpen = true }
                        .semantics { contentDescription = card.menuAccessibilityLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 2.dp, modifier = Modifier.size(30.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.more, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        card.menu.forEach { item ->
                            MenuRow(
                                item = item,
                                onClick = {
                                    menuOpen = false
                                    viewModel.onCardMenuAction(card.id, item.action)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionCheck(selected: Boolean, modifier: Modifier) {
    val fill by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else appPalette.card.copy(alpha = 0.7f), label = "checkFill")
    val ring by animateColorAsState(if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, label = "checkRing")
    val tick by animateFloatAsState(if (selected) 1f else 0f, label = "checkTick")
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(fill)
            .border(2.dp, ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.check,
            contentDescription = null,
            modifier = Modifier.size(16.dp).graphicsLayer {
                scaleX = tick
                scaleY = tick
                alpha = tick
            },
            tint = MaterialTheme.colorScheme.onPrimary,
        )
    }
}

@Composable
private fun MenuRow(item: MenuItemState, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = { Text(item.label, color = color) },
        enabled = item.enabled,
        onClick = onClick,
        trailingIcon = { Icon(menuIcon(item.action), contentDescription = null, modifier = Modifier.size(18.dp), tint = color) },
    )
}

private fun menuIcon(action: ProjectAction): ImageVector = when (action) {
    ProjectAction.Open -> Icons.chevronRight
    ProjectAction.Rename -> Icons.pencil
    ProjectAction.Duplicate -> Icons.duplicate
    ProjectAction.Share, ProjectAction.Export -> Icons.share
    ProjectAction.Delete -> Icons.trash
    ProjectAction.Select -> Icons.check
}

@Composable
private fun Thumbnail(path: String?, version: Int) {
    val bitmap = rememberThumbnail(path, version)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            // Phones: fixed 104 dp. Tablets (tablet-layout AC18): wider cards keep the phone card's framing instead of zooming in.
            .then(if (currentWindowLayout() != WindowLayout.Compact) Modifier.aspectRatio(174f / 104f) else Modifier.height(104.dp))
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            PlaceholderBed()
        }
    }
}

/** Empty bed seen from a 3/4 angle. */
@Composable
private fun PlaceholderBed() {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        fun p(x: Float, y: Float) = Offset(x * w, y * h)
        val top = Path().apply {
            moveTo(p(0.5f, 0.22f).x, p(0.5f, 0.22f).y)
            lineTo(p(0.88f, 0.5f).x, p(0.88f, 0.5f).y)
            lineTo(p(0.5f, 0.78f).x, p(0.5f, 0.78f).y)
            lineTo(p(0.12f, 0.5f).x, p(0.12f, 0.5f).y)
            close()
        }
        val side = Path().apply {
            moveTo(p(0.12f, 0.5f).x, p(0.12f, 0.5f).y)
            lineTo(p(0.5f, 0.78f).x, p(0.5f, 0.78f).y)
            lineTo(p(0.88f, 0.5f).x, p(0.88f, 0.5f).y)
            lineTo(p(0.88f, 0.55f).x, p(0.88f, 0.55f).y)
            lineTo(p(0.5f, 0.83f).x, p(0.5f, 0.83f).y)
            lineTo(p(0.12f, 0.55f).x, p(0.12f, 0.55f).y)
            close()
        }
        drawPath(side, Color(0xFF17181B))
        drawPath(top, Color(0xFF2C2E33))
    }
}

@Composable
private fun BottomBar(state: ProjectsState, viewModel: ProjectsViewModel, modifier: Modifier) {
    // Padding sits inside the content so the button glow isn't cut off while the two bars slide.
    AnimatedContent(
        targetState = state.selection,
        transitionSpec = {
            (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 2 }) togetherWith
                (fadeOut(tween(150)) + slideOutVertically(tween(150)) { it / 2 }) using SizeTransform(clip = false)
        },
        contentKey = { it != null },
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier.fillMaxWidth(),
        label = "bottomBar",
    ) { selection ->
        if (selection != null) {
            DeleteSelectedButton(
                selection = selection,
                onClick = viewModel::onDeleteSelectedClicked,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 32.dp)
                    .fillMaxWidth()
                    .height(52.dp),
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    onClick = viewModel::onOpenFileClicked,
                    enabled = state.blockingLoader == null,
                    shape = Shapes.pill,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shadowElevation = 4.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .height(52.dp)
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(state.openFileLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                AccentButton(
                    onClick = viewModel::onNewProjectClicked,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                ) {
                    Icon(Icons.plus, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(state.newProjectLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun DeleteSelectedButton(selection: ProjectSelectionState, onClick: () -> Unit, modifier: Modifier) {
    AccentButton(
        onClick = onClick,
        enabled = selection.deleteEnabled,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
        modifier = modifier,
    ) {
        Icon(Icons.trash, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text(selection.deleteLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** [UndoToast] that slides + fades in and out; keeps the last toast on screen while it animates away. */
@Composable
internal fun AnimatedUndoToast(
    toast: ToastState?,
    fromTop: Boolean,
    onAction: () -> Unit,
    onExpired: () -> Unit,
    modifier: Modifier = Modifier,
    /** False: the toast never calls [onExpired] itself; the owner dismisses it (filament toast: its own 5 s timer). */
    expires: Boolean = true,
) {
    var last by remember { mutableStateOf(toast) }
    if (toast != null && toast != last) last = toast
    val shown = last
    AnimatedVisibility(
        visible = toast != null,
        enter = fadeIn() + slideInVertically { if (fromTop) -it else it },
        exit = fadeOut() + slideOutVertically { if (fromTop) -it else it },
        modifier = modifier,
    ) {
        if (shown != null) UndoToast(toast = shown, onAction = onAction, onExpired = onExpired, expires = expires)
    }
}

/** Blocking loader: light dim + centered message card (spinner, title, subtitle). Null [state] hides it; the card keeps its last text while fading out. */
@Composable
internal fun AnimatedBlockingLoader(state: BlockingLoaderState?) {
    var last by remember { mutableStateOf(state) }
    if (state != null) last = state
    val shown = state ?: last
    AnimatedVisibility(visible = state != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
        if (shown != null) BlockingLoader(state = shown)
    }
}

/**
 * Toast: its background fills left to right over `durationMs` (countdown) and it dismisses itself at the end (AC13).
 * Restarts when the toast id changes. Animator scale 0 (reduce motion): no fill, plain timer.
 */
@Composable
internal fun UndoToast(toast: ToastState, onAction: () -> Unit, onExpired: () -> Unit, modifier: Modifier = Modifier, expires: Boolean = true) {
    var fill by remember(toast.id) { mutableFloatStateOf(0f) }
    LaunchedEffect(toast.id) {
        if ((coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f) {
            delay(toast.durationMs)
        } else {
            // Own frame loop (not tween): the countdown must not stretch with the animator duration scale.
            var start = -1L
            do {
                val now = withFrameNanos { it }
                if (start < 0) start = now
                fill = ((now - start) / 1_000_000f / toast.durationMs).coerceIn(0f, 1f)
            } while (fill < 1f)
        }
        if (expires) onExpired()
    }
    val progressColor = appPalette.toastProgress
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = appPalette.toast,
        contentColor = appPalette.onToast,
        shadowElevation = 6.dp,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .drawBehind { drawRect(color = progressColor, size = Size(width = size.width * fill, height = size.height)) }
                .padding(start = 16.dp, end = if (toast.actionLabel != null) 8.dp else 16.dp)
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(toast.message, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            toast.actionLabel?.let { label ->
                PillTextButton(onClick = onAction, color = appPalette.toastAction) { Text(label, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

/** The X on every toast: dismisses it like its timer would. */
@Composable
internal fun ToastDismissButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = Strings.TOAST_DISMISS_A11Y, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.close, contentDescription = Strings.TOAST_DISMISS_A11Y, modifier = Modifier.size(16.dp))
    }
}

@Composable
internal fun BlockingLoader(state: BlockingLoaderState) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.25f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        var appeared by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { appeared = true }
        val scale by animateFloatAsState(targetValue = if (appeared) 1f else 0.96f, animationSpec = tween(200))
        Row(
            modifier = Modifier
                .widthIn(max = 280.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .shadow(elevation = 16.dp, shape = RoundedCornerShape(20.dp), ambientColor = Color.Black.copy(alpha = 0.2f), spotColor = Color.Black.copy(alpha = 0.2f))
                .background(appPalette.card, RoundedCornerShape(20.dp))
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = listOfNotNull(state.title, state.subtitle).joinToString(", ")
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp, color = MaterialTheme.colorScheme.primary)
            Crossfade(targetState = state, animationSpec = tween(200), label = "loaderText") { text ->
                Column(modifier = Modifier.clearAndSetSemantics {}) {
                    Text(
                        text = text.title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = appPalette.loaderInk,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                    text.subtitle?.let { subtitle ->
                        Text(text = subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Rename dialog (AC10): field prefilled; Save disabled while blank. The text lives in Kotlin. */
@Composable
internal fun RenameDialog(
    dialog: RenameDialogState,
    onTextChanged: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    // Selection state is a pure UI concern: select all once when the dialog appears.
    var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(dialog.text, androidx.compose.ui.text.TextRange(0, dialog.text.length))) }
    if (field.text != dialog.text) field = field.copy(text = dialog.text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(dialog.title) },
        text = {
            OutlinedTextField(
                value = field,
                onValueChange = {
                    field = it
                    onTextChanged(it.text)
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (dialog.saveEnabled) onConfirm() }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { PillTextButton(onClick = onConfirm, enabled = dialog.saveEnabled) { Text(dialog.saveLabel) } },
        dismissButton = { PillTextButton(onClick = onDismiss) { Text(dialog.cancelLabel) } },
    )
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
