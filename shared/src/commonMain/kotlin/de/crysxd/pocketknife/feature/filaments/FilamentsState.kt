package de.crysxd.pocketknife.feature.filaments

import de.crysxd.pocketknife.feature.catalog.CatalogAddState
import de.crysxd.pocketknife.feature.project.Carry
import de.crysxd.pocketknife.feature.project.ChangesUpdate
import de.crysxd.pocketknife.feature.project.SwitchPromptState
import de.crysxd.pocketknife.feature.project.ToastState
import de.crysxd.pocketknife.settings.editor.SettingsEditor

/**
 * Render-ready state of the filament list, its menus and the filament editor host.
 * Owned by the project editor's Filaments sheet. [editor] is non-null while the editor sheet is open: the UIs render `editor.state`
 * and call its intents.
 */
data class FilamentsState(
    /** False until the stores are read (no empty state before that). */
    val loaded: Boolean,
    val title: String,
    val addA11y: String,
    /** AC10: the "+" menu (add first, then the profile import). */
    val addMenu: de.crysxd.pocketknife.feature.profileimport.AddMenuState,
    /** The user's filaments (plus the project's filament while it is a library preset that was not added), in list order. */
    val rows: List<FilamentRow>,
    /**
     * The same rows in sections (like Orca): "User presets" (custom, saved changes, project only) then "System presets"
     * (unchanged library profiles). Empty sections are left out.
     */
    val sections: List<FilamentSection>,
    /** AC1b: the search button next to "+" (`onSearchClicked`), shown while [search] can open (there are rows). */
    val searchA11y: String,
    val searchOpen: Boolean,
    /** AC1b: search field under the title (filters [rows] / [sections]); non-null only while open. */
    val search: de.crysxd.pocketknife.feature.sheet.SheetSearchState?,
    /** AC1b: material type chips above the list ("All" first, `onTypeChipPicked`); empty when the list has fewer than two types. */
    val typeChips: List<FilamentTypeChip>,
    /** Truly nothing to show (no user entry and no project entry), null otherwise. */
    val empty: de.crysxd.pocketknife.feature.sheet.SheetEmptyState?,
    /** Bed temperatures are still being resolved in the background (rows show a dash for them). */
    val resolving: Boolean,
    val resolvingText: String,
    val toast: ToastState?,
    /** Reset to library confirmation. */
    val confirm: FilamentConfirmState?,
    /** Non-null while the add flow (full screen) is open: the shared catalog list, library filaments by vendor + the Custom section. */
    val add: CatalogAddState?,
    /** Non-null while the editor sheet is open. */
    val editor: SettingsEditor?,
    /** AC9: "Unsaved changes to <name>" with Transfer / Save first / Discard / Cancel (`onSwitchPromptPicked`), null = none. */
    val switchPrompt: SwitchPromptState?,
    /** Multi-color slot tray (multi-color spec AC1-AC7); null = none (no project yet). */
    val tray: SlotTrayState? = null,
    /** Multi color settings tab (AC46 to AC52): non-null while that tab is selected; the list, chips and search are not shown then. */
    val settings: MultiColorSettingsState? = null,
)

/** [Edited] = the project has changes for this filament ("Modified"); [ProjectOnly] = the filament is gone and only lives in this project. */
enum class FilamentTag { Library, Custom, Edited, ProjectOnly }

data class FilamentRow(
    /** A user profile id, or `lib:filament/<vendor>/<name>` for the project's library filament that was not added. */
    val id: String,
    val name: String,
    /** "PLA · 220 °C · 60 °C"; the bed temperature of the printer's plate is a dash until resolved. */
    val subtitle: String,
    /** "#RRGGBB": the filament's own colour, else the colour of its type. */
    val colourHex: String,
    val tag: FilamentTag,
    /** "Library" / "Modified"; null = no tag (custom filaments). */
    val tagLabel: String?,
    val selected: Boolean,
    /** The pencil shows on the selected row only; = [selected]. */
    val canEdit: Boolean = selected,
    /** The project has changes for this filament (the row is the project's filament): "Modified" tag, Save / Save as new / Discard in the menu. */
    val modified: Boolean,
    val editA11y: String,
    val menuA11y: String,
    /** Row menu (iOS context menu, Android "..." menu), complete and synchronous: Duplicate, Reset to library (edited library only), Delete. */
    val menuItems: List<FilamentMenuItem>,
    /** Multi-color: the numbers of the slots that use this filament (with more than one slot). */
    val slotBadges: List<SlotBadge> = emptyList(),
    /** "+9" after the badges when more slots use this filament than [slotBadges] shows (at most 3, the active slot always among them); null otherwise. */
    val slotBadgesMore: String? = null,
) {
    /** The selection check sits on the swatch (left): dark check on light colours, white on dark ones. */
    val checkDark: Boolean get() = isLightColour(colourHex)
}

/** Relative luminance of "#RRGGBB" above 0.5 (unparsable = light). */
internal fun isLightColour(hex: String): Boolean {
    val v = hex.removePrefix("#").take(6).toIntOrNull(16) ?: return true
    val r = (v shr 16 and 0xFF) / 255.0
    val g = (v shr 8 and 0xFF) / 255.0
    val b = (v and 0xFF) / 255.0
    return 0.299 * r + 0.587 * g + 0.114 * b > 0.6
}

/** Luminance of an 0xAARRGGBB colour above 0.6 (text on it is dark). */
fun isLightArgb(argb: Long): Boolean = isLightColour("#" + (argb and 0xFFFFFF).toString(16).padStart(6, '0'))

enum class FilamentMenuAction { Save, SaveAsNew, DiscardChanges, Duplicate, ResetToLibrary, Delete }

data class FilamentMenuItem(
    val action: FilamentMenuAction,
    val label: String,
    val enabled: Boolean,
    val destructive: Boolean,
    /** Why a disabled item is disabled (iOS shows it as hint), null otherwise. */
    val hint: String?,
)

data class FilamentConfirmState(
    val filamentId: String,
    val title: String,
    val message: String,
    val confirm: String,
    val cancel: String,
    val destructive: Boolean,
)

/** What the project editor has to react to (Kotlin to Kotlin, not Swift facing). */
sealed interface FilamentEvent {
    /**
     * The user picked a filament: it is the project's filament now. A pick from the list closes the sheet; [keepSheet] = it was just added
     * (add flow, a created custom filament, Undo of a delete): the sheet stays open and shows it, like a just added printer.
     */
    data class Selected(val id: String, val carry: Carry = Carry.Discard, val keepSheet: Boolean = false) : FilamentEvent

    /**
     * A filament's values changed (editor save, reset to library). [replacesRef] = the `lib:` ref the profile was created from, when the
     * user edited a library filament that had no user file yet: a project that used the preset moves to the new profile.
     * [slotColor] = the colour was changed in the editor: the slot it was opened for takes it.
     */
    data class Edited(
        val id: String,
        val replacesRef: String?,
        val update: ChangesUpdate = ChangesUpdate.Keep,
        val slotColor: SlotColorEdit? = null,
    ) : FilamentEvent

    /** The "Project only" filament [oldId] was saved as profile [id]: the project moves to it and keeps its changes. */
    data class ProjectOnlySaved(val oldId: String, val id: String) : FilamentEvent

    /** Deleted; the project switches to Generic PLA when it used it. */
    data class Deleted(val id: String) : FilamentEvent

    /** Multi-color: the tray's slot [index] became the active one. */
    data class SlotSelected(val index: Int) : FilamentEvent

    /** A new slot was filled with filament [id] (AC2). */
    data class SlotAdded(val id: String) : FilamentEvent

    /** Slot [index] goes; what printed with it (parts, filament-change items) moves to slot [replacement] (0-based, before the shift; AC6). */
    data class SlotRemoved(val index: Int, val replacement: Int = 0) : FilamentEvent

    /** The Undo of the "Slot N removed" toast: the slot comes back exactly as it was (AC6). */
    data object SlotRemoveUndone : FilamentEvent

    data class SlotMoved(val index: Int, val delta: Int) : FilamentEvent

    /** Display colour of slot [index] (0xAARRGGBB, AC4). */
    data class SlotColor(val index: Int, val argb: Long) : FilamentEvent

    /** Slot [index] goes back to its filament's colour. */
    data class SlotColorReset(val index: Int) : FilamentEvent

    /** Multi color settings tab (AC46 to AC52): the prime tower controls, same as the canvas panel's. */
    data object TowerSwitch : FilamentEvent

    data class TowerWallType(val id: String) : FilamentEvent

    data class TowerWidth(val direction: Int) : FilamentEvent

    data class TowerBrim(val direction: Int) : FilamentEvent

    data object TowerAllSettings : FilamentEvent

    /** Flushing: Auto from colors on / off. */
    data class FlushAuto(val on: Boolean) : FilamentEvent

    /** `flush_multiplier` of [nozzle]. */
    data class FlushMultiplier(val nozzle: Int, val value: Double) : FilamentEvent

    /** One matrix cell of [nozzle] (raw value, row = from slot, column = to slot, 0-based); turns Auto off. */
    data class FlushCell(val nozzle: Int, val from: Int, val to: Int, val raw: Double) : FilamentEvent
}

/** The project's slots as the editor tells the Filaments tab ([FilamentsViewModel.setSlots]). */
data class FilamentSlots(
    val slots: List<FilamentSlot>,
    val active: Int,
    val maxSlots: Int,
    /** Tool changer: one slot per tool, no add / move / remove (AC7). */
    val fixed: Boolean,
    val canAdd: Boolean,
)

/** A colour picked in the filament editor for slot [index]; [argb] null = back to the saved filament's colour. */
data class SlotColorEdit(val index: Int, val argb: Long?)

data class FilamentSlot(
    val filamentId: String,
    val name: String,
    val color: Long,
    /** Display names of the objects / parts that print with this slot. */
    val users: List<String>,
    /** Something prints with the slot: an object / part, or a filament-change item (Remove then asks for a replacement, AC6). */
    val used: Boolean = users.isNotEmpty(),
    /** Colour of the slot's filament; [color] differs from it while the slot has its own colour ("Use filament color" resets it). */
    val filamentColor: Long = color,
)

/** Multi-color slot tray above the list (FilamentKit `tray`, AC1-AC7). Null = no tray (no project yet). */
data class SlotTrayState(
    val pills: List<SlotPill>,
    /** "Add color"; null = hidden (24 slots, tool changer, no project). */
    val addLabel: String?,
    val addA11y: String,
    /** "Pro" badge on Add color for free users. */
    val addBadge: String?,
    /** "Slot N" row with its buttons; null with one slot. */
    val active: ActiveSlotRow?,
    val menu: SlotMenuState?,
    /** "Replace slot N with" picker opened by Remove on a used slot (AC6); null = closed. */
    val removePicker: SlotRemovePickerState? = null,
    /**
     * Tint (0xAARRGGBB, alpha included) of the list panel and the active tab: the active slot's colour, also with one slot
     * (FilamentKit `tintOf`); null only while there is no slot to tint.
     */
    val listTint: Long?,
    /** The pills are a folder-tab strip merging into the tinted panel (also with one slot, one layout for both). */
    val tabs: Boolean = false,
    /** The active tab is the first one: the panel's top-left corner is square. */
    val panelSquareStart: Boolean = false,
    /** The "Multi color settings" tab last in the strip, after the slot tabs and "Add color" (AC46); null with one slot. */
    val settingsTab: SettingsTabState? = null,
)

data class SlotPill(
    val index: Int,
    /** "1", "2", ... with several slots; "" with one. */
    val number: String,
    /** Shown on the active pill (and the only one): the short filament name, or "Pick a filament" for an empty new slot. */
    val name: String?,
    val color: Long,
    val active: Boolean,
    /** Background of the active tab (0xAARRGGBB, same tint as the panel); null = transparent. */
    val tint: Long? = null,
    /** The new slot that waits for a filament (dashed). */
    val empty: Boolean,
    val a11y: String,
)

data class ActiveSlotRow(
    val title: String,
    val color: Long,
    val canMoveLeft: Boolean,
    val canMoveRight: Boolean,
    val canRemove: Boolean,
    val colorA11y: String,
    val moveLeftA11y: String,
    val moveRightA11y: String,
    val removeA11y: String,
)

data class SlotMenuState(
    /** The slot the menu is for (anchor of the popup). */
    val index: Int,
    val title: String,
    val colors: List<SlotColorOption>,
    /** "Use filament color": shown only while the slot has its own colour (`onSlotColorReset`); null = hidden. */
    val resetLabel: String? = null,
)

/** The picker of Remove on a used slot: the other filled slots, [cancelLabel] closes it without removing. */
data class SlotRemovePickerState(
    /** "Replace slot 3 with". */
    val title: String,
    val rows: List<SlotRemoveRow>,
    val cancelLabel: String,
)

data class SlotRemoveRow(
    /** 0-based slot index, what `onSlotRemoveReplacementPicked` takes. */
    val slot: Int,
    val number: String,
    val name: String,
    val color: Long,
)

data class SlotColorOption(val argb: Long, val selected: Boolean, val a11y: String)

/** Slot number badge on a list row (one filament may sit in several slots). */
data class SlotBadge(val number: String, val color: Long, val active: Boolean, val a11y: String)

/** A titled block of rows in the sheet list ("User presets" / "System presets"). */
data class FilamentSection(
    val id: String,
    val title: String,
    val rows: List<FilamentRow>,
)

/** A material type chip of the sheet ([id] "" = All). */
data class FilamentTypeChip(val id: String, val label: String, val selected: Boolean)

/** The Filaments tab's list pieces for another sheet ([FilamentsViewModel.listPieces], color-painting AC9). */
data class FilamentListPieces(
    val search: de.crysxd.pocketknife.feature.sheet.SheetSearchState?,
    val typeChips: List<FilamentTypeChip>,
    val sections: List<FilamentSection>,
    val empty: de.crysxd.pocketknife.feature.sheet.SheetEmptyState?,
)
