package de.crysxd.pocketknife.feature.prints

import de.crysxd.pocketknife.feature.catalog.CatalogAddState
import de.crysxd.pocketknife.feature.project.Carry
import de.crysxd.pocketknife.feature.project.ChangesUpdate
import de.crysxd.pocketknife.feature.project.SwitchPromptState
import de.crysxd.pocketknife.feature.project.ToastState
import de.crysxd.pocketknife.settings.editor.SettingsEditor

/**
 * Render-ready state of the print profile list, its menus and the print profile editor host.
 * Owned by the project editor's Settings sheet. [editor] is non-null while the editor sheet is open: the UIs render `editor.state`
 * and call its intents.
 */
data class PrintsState(
    /** False until the stores are read (no empty state before that). */
    val loaded: Boolean,
    val title: String,
    val addA11y: String,
    /** AC10: the "+" menu (add first, then the profile import). */
    val addMenu: de.crysxd.pocketknife.feature.profileimport.AddMenuState,
    /** The user's print profiles (plus the project's profile while it is a library preset that was not added), in list order. */
    val rows: List<PrintProfileRow>,
    /**
     * The same rows in sections (like Orca): "User presets" (custom, saved changes, project only) then "System presets"
     * (unchanged library profiles). Empty sections are left out.
     */
    val sections: List<PrintSection>,
    /** Truly nothing to show (no user entry and no project entry), null otherwise. */
    val empty: de.crysxd.pocketknife.feature.sheet.SheetEmptyState?,
    val toast: ToastState?,
    /** Reset to library confirmation. */
    val confirm: PrintConfirmState?,
    /** Non-null while the add flow (full screen) is open: the shared catalog list, library profiles by layer height + the Custom section. */
    val add: CatalogAddState?,
    /** Non-null while the editor sheet is open. */
    val editor: SettingsEditor?,
    /**
     * Nozzle and Bed surface cards under the title (nozzle-and-plate spec AC1): the project's printer's cards, the same as the Printer tab
     * shows (`onNozzleCardPicked` / `onPlateCardPicked`); null = hidden (custom or "Project only" printer, the library unavailable).
     */
    val cards: de.crysxd.pocketknife.feature.printers.PrinterRowCards? = null,
    /** AC9: "Unsaved changes to <name>" with Transfer / Save first / Discard / Cancel (`onSwitchPromptPicked`), null = none. */
    val switchPrompt: SwitchPromptState?,
)


/** [Edited] = the project has changes for this profile ("Modified"); [ProjectOnly] = the profile is gone and only lives in this project. */
enum class PrintTag { Library, Custom, Edited, ProjectOnly }

data class PrintProfileRow(
    /** A user profile id, or `lib:process/<vendor>/<name>` for the project's library profile that was not added. */
    val id: String,
    val name: String,
    /** "0.20 mm · 15 % · 2 walls". */
    val subtitle: String,
    val tag: PrintTag,
    /** "Library" / "Modified" / "Project only"; null = no tag (custom profiles). */
    val tagLabel: String?,
    val selected: Boolean,
    /** The pencil shows on the selected row only; = [selected]. */
    val canEdit: Boolean = selected,
    /** The project has changes for this profile (the row is the project's profile): "Modified" tag, Save / Save as new / Discard in the menu. */
    val modified: Boolean,
    val editA11y: String,
    val menuA11y: String,
    /** Row menu (iOS context menu, Android "..." menu), complete and synchronous: Duplicate, Reset to library (edited library only), Delete. */
    val menuItems: List<PrintMenuItem>,
)

enum class PrintMenuAction { Save, SaveAsNew, DiscardChanges, Duplicate, ResetToLibrary, Delete }

data class PrintMenuItem(
    val action: PrintMenuAction,
    val label: String,
    val enabled: Boolean,
    val destructive: Boolean,
    /** Why a disabled item is disabled (iOS shows it as hint), null otherwise. */
    val hint: String?,
)

data class PrintConfirmState(
    val profileId: String,
    val title: String,
    val message: String,
    val confirm: String,
    val cancel: String,
    val destructive: Boolean,
)

/** What the project editor has to react to (Kotlin to Kotlin, not Swift facing). */
sealed interface PrintEvent {
    /** The user picked a print profile: it is the project's profile now. */
    data class Selected(val id: String, val carry: Carry = Carry.Discard) : PrintEvent

    /**
     * A profile's values changed (editor save, reset to library). [replacesRef] = the `lib:` ref the profile was created from, when the
     * user edited a library profile that had no user file yet: a project that used the preset moves to the new profile.
     */
    data class Edited(val id: String, val replacesRef: String?, val update: ChangesUpdate = ChangesUpdate.Keep) : PrintEvent

    /** The "Project only" profile [oldId] was saved as profile [id]: the project moves to it and keeps its changes. */
    data class ProjectOnlySaved(val oldId: String, val id: String) : PrintEvent

    /** Deleted; the project switches to the printer's default library profile when it used it. */
    data class Deleted(val id: String) : PrintEvent
}

/** A titled block of rows in the sheet list ("User presets" / "System presets"). */
data class PrintSection(
    val id: String,
    val title: String,
    val rows: List<PrintProfileRow>,
)
