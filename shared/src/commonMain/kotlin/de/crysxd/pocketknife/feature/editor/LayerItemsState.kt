package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.feature.project.LayerItemType

/**
 * Preview: colour switch and per-layer items (multi-color spec AC29 to AC36), render-ready.
 * [colorMode] is null on single filament results (the switch is hidden).
 */
data class LayerItemsState(
    val colorMode: ColorModeState?,
    /** Markers on the layer slider, by layer. */
    val markers: List<LayerMarkerState>,
    /** The "+" at the thumb: accessibility label "Add at layer 150". */
    val addLabel: String,
    /** The add menu, null while closed. Dismiss -> onLayerAddDismissed. */
    val menu: LayerAddMenuState?,
    /** The item sheet, null while closed. Dismiss -> onLayerItemDone. */
    val sheet: LayerItemSheetState?,
)

/**
 * "Color by filament / Color by feature" (AC29): a dropdown chip, the first element of the legend row; its menu lists [filamentLabel] and
 * [featureLabel], a pick -> onColorModeSelected(byFilament).
 */
data class ColorModeState(
    val byFilament: Boolean,
    /** What the chip shows: the current mode's label. */
    val currentLabel: String,
    val filamentLabel: String,
    val featureLabel: String,
    val accessibilityLabel: String,
)

data class LayerMarkerState(
    val id: String,
    /** 1-based layer the slider shows the marker at. */
    val layer: Int,
    val type: LayerItemType,
    /** "Pause at layer 80". */
    val accessibilityLabel: String,
)

/** "At layer 150 · 30.10 mm" and the three actions (AC30). */
data class LayerAddMenuState(
    val title: String,
    val items: List<LayerAddItemState>,
)

data class LayerAddItemState(
    val type: LayerItemType,
    val label: String,
    val enabled: Boolean,
    /** Why it is disabled ("Objects on this plate already use different filaments"), null otherwise. */
    val hint: String?,
)

/**
 * Item sheet (AC32 to AC34): a selector card (type dot, type name, "2 of 3 · 5 items in this file", chevron) with its item list, Done, a Layer
 * stepper with the trash button, type segments, slot picker or G-code field. Edits are drafts; Done or dismiss -> onLayerItemDone applies them.
 */
data class LayerItemSheetState(
    /** Selector card: the current item's type name ("Custom G-code"), its dot colour / icon come from [type]. */
    val selectorName: String,
    /** "2 of 3 · 5 items in this file". */
    val selectorSubtitle: String,
    /** The selector's list (menu), grouped by type, empty groups left out; a row pick -> onLayerItemPicked(id). */
    val listA11y: String,
    val listGroups: List<LayerItemGroupState>,
    val type: LayerItemType,
    val typeLabel: String,
    val types: List<LayerTypeOptionState>,
    /** "Layer" row: title, the Z as subtitle, the stepper value ("160") between the buttons. */
    val layerTitle: String,
    val layerValue: String,
    val zText: String,
    val canLayerDown: Boolean,
    val canLayerUp: Boolean,
    val layerDownA11y: String,
    val layerUpA11y: String,
    /** Red trash button at the end of the Layer row. */
    val deleteA11y: String,
    val doneLabel: String,
    /** [LayerItemType.FilamentChange]: one row per slot. */
    val slots: List<LayerSlotOptionState>,
    val slotsTitle: String,
    /** [LayerItemType.Custom]: the text of the monospace field. */
    val gcode: String,
    val gcodeTitle: String,
    /** "Runs once when layer 160 starts." / the pause text / the filament change text. */
    val note: String,
    /** Red note when the type cannot be used on this plate (filament change on a multi-color plate). */
    val error: String?,
)

data class LayerItemGroupState(
    val title: String,
    val rows: List<LayerItemRowState>,
)

data class LayerItemRowState(
    val id: String,
    val type: LayerItemType,
    /** "Layer 160". */
    val label: String,
    /** "32.1 mm". */
    val z: String,
    val selected: Boolean,
)

data class LayerTypeOptionState(
    val type: LayerItemType,
    val label: String,
    val enabled: Boolean,
)

data class LayerSlotOptionState(
    /** 0-based slot index, what [EditorViewModel.onLayerItemSlotSelected] takes. */
    val slot: Int,
    val number: String,
    val name: String,
    val color: Long,
    val selected: Boolean,
)
