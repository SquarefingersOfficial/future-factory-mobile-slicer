package de.crysxd.pocketknife.feature.editor

/**
 * Objects bar above the tab bar on phones (multi-color AC10): "Objects" + "N parts" + up to three slot dots; tapping it opens the Objects
 * sheet ([EditorViewModel.onObjectsClicked]). Null while nothing is on the plate, in the preview and while slicing.
 */
data class ObjectsBarState(
    val label: String,
    /** "5 parts". */
    val sub: String,
    /** Colours (0xAARRGGBB) of the first used slots, at most 3. */
    val dots: List<Long>,
    val accessibilityLabel: String,
)

/**
 * The Objects card (multi-color AC11, AC13): the content of the Objects sheet on phones and of the sidebar's object card on tablets.
 * Render-ready: the UIs draw [rows] as given and forward taps.
 */
data class ObjectListState(
    val title: String,
    /** "3 objects · 5 parts". */
    val subtitle: String,
    /** "Select" / "Cancel" (select mode, AC13). */
    val selectLabel: String,
    val selecting: Boolean,
    val rows: List<ObjectRowState>,
    /** Select mode: "Set filament" footer with the settings and delete buttons, null otherwise. */
    val footer: ObjectsFooterState?,
    /** The hint under the card. */
    val note: String,
    /** The slot picker (AC12), null = closed; anchored to the swatch of [SlotPickerState.anchor] or to the footer button. */
    val picker: SlotPickerState?,
    /** False while slicing: the list stays visible but does nothing (arrange-objects AC13). */
    val enabled: Boolean = true,
    val doneLabel: String = "",
    /** "No models yet" while the plate is empty (tablet card). */
    val emptyLabel: String? = null,
)

/** An object row (level 0) or a part row (level 1). */
data class ObjectRowState(
    /** Stable key: the object id, or "<object id>/<part id>". */
    val key: String,
    val objectId: String,
    val partId: String?,
    val name: String,
    /** "Slot 2 · Generic PLA" or "3 parts". */
    val sub: String,
    /** One colour = plain swatch, several = split swatch (AC11). */
    val swatchColors: List<Long>,
    /** Slot number inside the swatch; empty for a split swatch. */
    val swatchNumber: String,
    val swatchA11y: String,
    val level: Int,
    /** Object with several parts: shows the caret. */
    val expandable: Boolean,
    val expanded: Boolean,
    val caretA11y: String,
    val selected: Boolean,
    /** Select mode: ticked. */
    val checked: Boolean,
    val checkA11y: String,
    /** "×12" on the row of a clone group (instances.md AC9), null = none. */
    val countLabel: String? = null,
    /** A clone row under its group row: selects that clone; the swatch only shows the group's slot (slots are set on the group row). */
    val clone: Boolean = false,
)

data class ObjectsFooterState(
    /** "Set filament" (also with nothing ticked, then disabled). */
    val label: String,
    val enabled: Boolean,
    /** Edit settings (gear) button: ticked rows are whole objects only (AC13b). */
    val settingsEnabled: Boolean = false,
    /** Delete (trash) button: ticked rows are whole objects only (AC13a). */
    val deleteEnabled: Boolean = false,
    /** Cut (scissors) button (multi-plate AC17): ticked rows (a ticked part = its object) go to the project clipboard. */
    val cutEnabled: Boolean = false,
    /** "Cut 2 objects". */
    val cutA11y: String = "",
    /** "Edit settings of 2 objects". */
    val settingsA11y: String = "",
    /** "Delete 2 objects". */
    val deleteA11y: String = "",
)

/** Slot picker menu (multi-color AC12): one row per filled slot + "Manage filaments". */
data class SlotPickerState(
    /** [ObjectRowState.key] of the swatch it opens from, [FOOTER_ANCHOR] for the footer button, [ARRANGE_ANCHOR] for the Arrange sheet's Filament tile. */
    val anchor: String,
    /** "Dragon.3mf · all parts", "Body", "2 selected". */
    val target: String,
    val rows: List<SlotPickerRow>,
    val manageLabel: String,
) {
    companion object {
        const val FOOTER_ANCHOR = "footer"
        const val ARRANGE_ANCHOR = "arrange"
    }
}

data class SlotPickerRow(
    /** 0-based slot index, what [EditorViewModel.onSlotPicked] takes. */
    val slot: Int,
    val number: String,
    val name: String,
    val color: Long,
    /** The target already has this slot (a part, or a multi-part object whose parts all use it). */
    val current: Boolean,
    /** "Pro" for free users on slots other than 1, null otherwise. */
    val badge: String?,
)
