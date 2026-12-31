package de.crysxd.pocketknife.ui.printers

import de.crysxd.pocketknife.ui.theme.AccentButton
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.filterNotNull
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.togetherWith
import de.crysxd.pocketknife.feature.printers.AddStep
import de.crysxd.pocketknife.ui.catalog.CatalogAddActions
import de.crysxd.pocketknife.ui.catalog.CatalogAddList
import de.crysxd.pocketknife.feature.printers.PrinterAddState
import de.crysxd.pocketknife.feature.printers.PrintersViewModel
import de.crysxd.pocketknife.ui.editor.BackEffect
import de.crysxd.pocketknife.ui.settings.SettingsIcons
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.Ubuntu

/**
 * Add flow, full-screen (printers.md AC7 to AC11): header (Cancel or Back, step label), step 1 search + vendor chips + one scrolling list
 * (generic row first, plain vendor headers; the chips follow the scroll position and jump on tap), step 2 nozzle, step 3 plate, footer button. Stateless.
 * Mirror: iosApp/Printers/PrinterAddView.swift
 */
@Composable
fun PrinterAddScreen(add: PrinterAddState, viewModel: PrintersViewModel) {
    val colors = MaterialTheme.colorScheme
    BackEffect(enabled = true) { if (add.backVisible) viewModel.onAddBack() else viewModel.onAddCancelled() }
    Box(Modifier.fillMaxSize().background(colors.surface), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.fillMaxSize().statusBarsPadding().widthIn(max = 720.dp)) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (add.backVisible) {
                    HeaderButton(label = add.backLabel, icon = Icons.back) { viewModel.onAddBack() }
                } else {
                    HeaderButton(label = add.cancelLabel, icon = SettingsIcons.close) { viewModel.onAddCancelled() }
                }
                Box(Modifier.weight(1f))
                Text(add.stepLabel, fontSize = 14.sp, color = colors.onSurfaceVariant, modifier = Modifier.padding(end = 12.dp))
            }
            // Title and step content push forward / back when the step changes; the leaving step keeps its last state.
            val frozen = remember { HashMap<AddStep, PrinterAddState>() }
            frozen[add.step] = add
            // Hoisted: AnimatedContent drops step 1 from the composition after the transition, its scroll position must survive.
            val listState = rememberLazyListState()
            val chipsState = rememberLazyListState()
            AnimatedContent(
                targetState = add.step,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.TopStart,
                transitionSpec = {
                    val sign = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                    // Horizontal only: no size animation (the footer button appears with the step and resizes the area).
                    (slideInHorizontally(tween(300)) { it * sign } + fadeIn(tween(300))) togetherWith
                        (slideOutHorizontally(tween(300)) { -it / 3 * sign } + fadeOut(tween(200))) using
                        SizeTransform(clip = false) { _, _ -> snap() }
                },
                label = "add-step",
            ) { step ->
                val shown = if (step == add.step) add else frozen[step] ?: add
                Column(Modifier.fillMaxSize()) {
                    Text(
                        shown.title,
                        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Ubuntu, fontWeight = FontWeight.Bold, fontSize = 28.sp),
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                    )
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (step) {
                            AddStep.Choose -> CatalogAddList(
                                add = shown.catalog(),
                                actions = CatalogAddActions(
                                    onSearch = viewModel::onSearchChanged,
                                    onVendor = viewModel::onVendorPicked,
                                    onScrolled = viewModel::onAddScrolled,
                                    onRowsInView = viewModel::onRowsInView,
                                    onCustom = viewModel::onCustomClicked,
                                    onRowPicked = viewModel::onModelPicked,
                                    onCustomPickerDismissed = viewModel::onCustomPickerDismissed,
                                ),
                                listState = listState,
                                chipsState = chipsState,
                            )
                            AddStep.Nozzle -> OptionsList(
                                options = shown.nozzles.map { Option(it.id, it.label, it.detail, it.selected) },
                                onPick = viewModel::onNozzlePicked,
                            )
                            AddStep.Plate -> OptionsList(
                                options = shown.plates.map { Option(it.id, it.label, it.hint, it.selected) },
                                onPick = viewModel::onPlatePicked,
                            )
                            else -> Unit
                        }
                    }
                }
            }
            add.primaryButton?.let { button ->
                AccentButton(
                    onClick = viewModel::onAddNext,
                    enabled = button.enabled && !add.creating,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp).height(52.dp),
                ) {
                    Text(button.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun HeaderButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    PillTextButton(onClick = onClick) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Text(label, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
    }
}

private data class Option(val id: String, val label: String, val hint: String?, val selected: Boolean)

@Composable
private fun OptionsList(options: List<Option>, onPick: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)) {
        itemsIndexed(options) { index, option ->
            val first = index == 0
            val last = index == options.lastIndex
            val shape = RoundedCornerShape(
                topStart = if (first) 16.dp else 0.dp,
                topEnd = if (first) 16.dp else 0.dp,
                bottomStart = if (last) 16.dp else 0.dp,
                bottomEnd = if (last) 16.dp else 0.dp,
            )
            Column(Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainerLowest)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .clickable(role = Role.RadioButton) { onPick(option.id) }
                        .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(option.label, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        option.hint?.let { Text(it, fontSize = 13.sp, color = colors.onSurfaceVariant) }
                    }
                    RadioButton(selected = option.selected, onClick = null, modifier = Modifier.padding(end = 8.dp))
                }
                if (!last) Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.outlineVariant))
            }
        }
    }
}
