package de.crysxd.pocketknife.feature.printers

import de.crysxd.pocketknife.feature.catalog.AddChip
import de.crysxd.pocketknife.feature.catalog.AddVendorGroup
import de.crysxd.pocketknife.feature.catalog.CatalogAddState
import de.crysxd.pocketknife.feature.catalog.CustomPickerState
import de.crysxd.pocketknife.feature.editor.ButtonState
import de.crysxd.pocketknife.feature.project.Carry
import de.crysxd.pocketknife.feature.project.ChangesUpdate
import de.crysxd.pocketknife.feature.project.SwitchPromptState
import de.crysxd.pocketknife.feature.project.ToastState
import de.crysxd.pocketknife.settings.editor.SettingsEditor

/**
 * Render-ready state of the printer list, its menus and the add flow.
 * Owned by the project editor's Printer sheet. [editor] is non-null while the printer editor sheet is open: the UIs render
 * `editor.state` and call its intents.
 */
data class PrintersState(
    /** False until the stores are read (the list is empty-looking before that, no empty state yet). */
    val loaded: Boolean,
    val title: String,
    val addA11y: String,
    /** AC10: the "+" menu (add first, then the profile import). */
    val addMenu: de.crysxd.pocketknife.feature.profileimport.AddMenuState,
    val editA11y: String,
    val menuA11y: String,
    val rows: List<PrinterRowState>,
    /**
     * The same rows in sections (like Orca): "User presets" (custom, project only, library based with saved changes or renamed /
     * duplicated) then "System presets" (library printers as added). Empty sections are left out.
     */
    val sections: List<PrinterSection>,
    /** AC5: no printer at all. */
    val empty: de.crysxd.pocketknife.feature.sheet.SheetEmptyState?,
    val confirm: PrinterConfirmState?,
    /** AC9: "Unsaved changes to <name>" with Transfer / Save first / Discard / Cancel (`onSwitchPromptPicked`), null = none. */
    val switchPrompt: SwitchPromptState?,
    /** Non-null while the add flow sheet is open. */
    val add: PrinterAddState?,
    val editor: SettingsEditor?,
    val toast: ToastState?,
    /**
     * The cards of the project's printer (nozzle-and-plate AC1): the Process sheet shows these under its title, the very same
     * values as the selected row's [PrinterRowState.cards]; null = none (custom or "Project only" printer, library not read yet).
     */
    val projectCards: PrinterRowCards? = null,
)

data class PrinterRowState(
    val id: String,
    val title: String,
    /** "0.4 nozzle · 350 × 350 × 325 mm". */
    val subtitle: String,
    val selected: Boolean,
    /** "Modified" on the project's printer while the project has changes to it (project-changes AC8), else null. */
    val modifiedTag: String?,
    val modified: Boolean,
    /** "Project only" on the project's printer while the saved printer is gone and the project runs on its snapshot, else null (Save is in the menu). */
    val projectOnlyTag: String? = null,
    /** "Edit printer Voron 2.4 350" (accessibility). */
    val editA11y: String,
    val menuA11y: String,
    /** Row menu (iOS context menu, Android "..." menu), complete and synchronous: no round trip when it opens. Delete is always listed. */
    val menuItems: List<PrinterMenuItem>,
    /** AC18: the printer's model is not the kept one (lock icon + [proBadge]); a tap asks the paywall. */
    val locked: Boolean = false,
    /** The Pro badge text next to the name of a locked row (AC18), null otherwise. */
    val proBadge: String? = null,
    /** "Locked, needs Pro" (accessibility), null when not locked. */
    val lockedA11y: String? = null,
    /** Nozzle and Bed surface cards under the selected library printer's row (nozzle-and-plate AC8); null = no card row. */
    val cards: PrinterRowCards? = null,
    /** The edit pencil shows: the selected row only (nozzle-and-plate AC10). */
    val canEdit: Boolean = false,
)

data class PrinterRowCards(val nozzle: RowCard, val plate: RowCard)

/** One card of the row. [options] empty = nothing to choose (one size / one plate): read-only, no chevron, not tappable. */
data class RowCard(
    /** "0.4 mm" / "Textured PEI". */
    val value: String,
    /** "Brass" / "Hardened steel" / "Bed surface". */
    val subtitle: String,
    val options: List<RowCardOption>,
    /** Illustration variant: nozzle "brass" | "steel"; plate "textured" | "smooth" | "cool". */
    val look: String,
    /** False while a nozzle re-base runs. */
    val enabled: Boolean,
    /** Nozzle card: the diameter in mm (the illustration's tip scales with it); 0 for the plate card. */
    val size: Float = 0f,
)

/** A menu option of a card: [id] is the size id ("0.4") or the Orca plate id; [label] "0.4 mm · Brass" / "Textured PEI". */
data class RowCardOption(val id: String, val label: String, val selected: Boolean)

enum class PrinterMenuAction { Save, SaveAsNew, DiscardChanges, Duplicate, AddOtherNozzle, ResetToLibrary, Delete }

data class PrinterMenuItem(val action: PrinterMenuAction, val label: String, val enabled: Boolean, val destructive: Boolean)

/** Delete (AC3) and reset to library (AC13) confirmation. */
data class PrinterConfirmState(
    val printerId: String,
    val title: String,
    val message: String,
    val confirm: String,
    val cancel: String,
    val destructive: Boolean,
)

enum class AddStep { Choose, Nozzle, Plate }

data class NozzleOption(
    val id: String,
    val label: String,
    /** "Standard · Hardened steel", null without anything to say. */
    val hint: String?,
    val selected: Boolean,
    /** "Already added" (AC10), the size stays selectable. */
    val alreadyAdded: String?,
    /** [hint] and [alreadyAdded] joined ("Standard · Brass · Already added"), null when both are null. */
    val detail: String?,
)

data class PlateOption(val id: String, val label: String, val hint: String?, val selected: Boolean)

data class PrinterAddState(
    val step: AddStep,
    val stepNumber: Int,
    val stepCount: Int,
    /** "Step 2 of 3". */
    val stepLabel: String,
    val title: String,
    val query: String,
    val searchPlaceholder: String,
    /** "All" + one per vendor with matches (step 1): a jump bar following the list's scroll position, not a filter. */
    val vendorChips: List<AddChip>,
    /** Row id (a group `headerId` or [GENERIC_ROW_ID]) the list scrolls to (animated), then answers with `onAddScrolled()`. */
    val scrollToRowId: String?,
    /** Step 1, grouped by vendor in library order; only matching models. */
    val groups: List<AddVendorGroup>,
    val genericTitle: String,
    val genericSubtitle: String,
    /** The Custom sheet (several generic presets); null = closed. */
    val customPicker: CustomPickerState? = null,
    /** Step 1: the library is being read (skeleton). */
    val loading: Boolean,
    /** Library failed to load: only the generic printer is offered. */
    val error: String?,
    /** Search without result: message + clear button. */
    val noResults: String?,
    val clearSearchLabel: String,
    val nozzles: List<NozzleOption>,
    val plates: List<PlateOption>,
    /** Null on step 1 (picking a model advances). */
    val primaryButton: ButtonState?,
    val backVisible: Boolean,
    val backLabel: String,
    val cancelLabel: String,
    /** The printer is being created. */
    val creating: Boolean,
) {
    /** Step 1 as the shared catalog list (feature/catalog); the generic printer is its Custom row. */
    fun catalog(): CatalogAddState = CatalogAddState(
        title = title,
        query = query,
        searchPlaceholder = searchPlaceholder,
        vendorChips = vendorChips,
        scrollToRowId = scrollToRowId,
        groups = groups,
        customTitle = genericTitle,
        customSubtitle = genericSubtitle,
        customPicker = customPicker,
        loading = loading,
        error = error,
        noResults = noResults,
        clearSearchLabel = clearSearchLabel,
        cancelLabel = cancelLabel,
        creating = creating,
    )
}

/** What the project editor has to react to (Kotlin to Kotlin, not Swift facing). */
sealed interface PrinterEvent {
    /** The user picked, added or duplicated a printer: it is the active one now. */
    data class Selected(val id: String, val carry: Carry = Carry.Discard) : PrinterEvent

    /**
     * A printer's values changed (reset to library, Save) or the project's changes did (editor Done, Discard changes);
     * [fromGcodeError] = editor opened by the G-code error sheet.
     */
    data class Edited(val id: String, val fromGcodeError: Boolean, val update: ChangesUpdate = ChangesUpdate.Keep) : PrinterEvent

    /** The "Project only" printer [oldId] was saved as printer [id]: the project moves to it and keeps its changes. */
    data class ProjectOnlySaved(val oldId: String, val id: String) : PrinterEvent

    /**
     * The Bed surface card picked a plate (nozzle-and-plate AC12): the project's plate type is [plate] now. The printer's default plate was
     * written already. Never a printer project change.
     */
    data class PlateChosen(val plate: String) : PrinterEvent

    /** The Printer tab's Nozzle card re-based the project's printer onto another size (nozzle-and-plate AC9): the project follows like after a Process sheet switch. */
    data class NozzleSwitched(val printerId: String) : PrinterEvent

    /** Deleted; [replacementId] = the printer that became active (null: no printer left). */
    data class Removed(val id: String, val replacementId: String?) : PrinterEvent
}

/** A titled block of printer rows ("User presets" / "System presets"). */
data class PrinterSection(
    val id: String,
    val title: String,
    val rows: List<PrinterRowState>,
)
