package de.crysxd.pocketknife.feature.prints

import io.github.aakira.napier.Napier
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.ViewModel
import de.crysxd.pocketknife.core.SearchWords
import de.crysxd.pocketknife.core.matchesAllWords
import de.crysxd.pocketknife.feature.catalog.AddModelRow
import de.crysxd.pocketknife.feature.catalog.AddVendorGroup
import de.crysxd.pocketknife.feature.catalog.CUSTOM_VENDOR
import de.crysxd.pocketknife.feature.catalog.CatalogAddState
import de.crysxd.pocketknife.feature.catalog.CatalogNav
import de.crysxd.pocketknife.feature.catalog.customLast
import de.crysxd.pocketknife.feature.catalog.headerRowId
import de.crysxd.pocketknife.feature.project.Carry
import de.crysxd.pocketknife.feature.project.ChangesUpdate
import de.crysxd.pocketknife.feature.project.discardPromptOf
import de.crysxd.pocketknife.feature.project.ProjectOnly
import de.crysxd.pocketknife.feature.project.SwitchAction
import de.crysxd.pocketknife.feature.project.ChangeGroup
import de.crysxd.pocketknife.feature.project.SwitchPromptAction
import de.crysxd.pocketknife.feature.project.SwitchPromptState
import de.crysxd.pocketknife.feature.project.ToastState
import de.crysxd.pocketknife.feature.printers.PrinterRowCards
import de.crysxd.pocketknife.feature.printers.PrintersViewModel
import de.crysxd.pocketknife.profiles.ProfileRef
import de.crysxd.pocketknife.profiles.firstValue
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.library.PresetTable
import de.crysxd.pocketknife.profiles.shortProfileName
import de.crysxd.pocketknife.profiles.shortUserProfileName
import de.crysxd.pocketknife.profiles.store.DeletedProfile
import de.crysxd.pocketknife.profiles.store.PrintProfileRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.ProfileSummary
import de.crysxd.pocketknife.settings.editor.ApplyChanges
import de.crysxd.pocketknife.settings.editor.ChangeKind
import de.crysxd.pocketknife.settings.editor.ChangeList
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import de.crysxd.pocketknife.settings.print.PrintEditSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Print profile list, row menu, add flow and the print profile editor host. The project
 * editor owns one, tells it the project's printer and print profile ([setPrinter], [setSelected]) and forwards [PrintEvent]s; Swift reaches
 * the print profile repository only through this class (plain functions + [state]). Same shape as `FilamentsViewModel`.
 *
 * The sheet lists the user's print profiles (plus the project's profile while it is a library preset that was not added). The library is
 * reached through the add flow ("+"): the shared catalog list (feature/catalog) of the library profiles compatible with the printer, grouped
 * by layer height (group = layer height, chip = "0.20 mm", ascending), plus a Custom section with one entry. Subtitles ("0.20 mm · 15 % ·
 * 2 walls") come from the build time summary columns of the preset table; nothing is resolved lazily.
 */
class PrintsViewModel internal constructor(
    private val repository: PrintProfileRepository,
    private val printers: PrinterRepository,
    private val log: (String) -> Unit = { Napier.i(tag = "PrintsViewModel", message = it) },
    private val undoMillis: Long = UNDO_MILLIS,
) : ViewModel() {
    /** Set by the owner; called on the main scope. */
    internal var onEvent: suspend (PrintEvent) -> Boolean = { true }

    /**
     * Set by the owner: the saved values of the project's profile of this kind (id null) or of profile [id] resolved for the project (what the
     * sheet of project-changes AC9 compares against); null = unknown.
     */
    internal var savedOf: suspend (id: String?) -> Map<String, String>? = { null }

    private class Entry(
        /** Row id: the user profile id, else the `lib:` ref. */
        val id: String,
        val libRef: LibraryRef?,
        val user: ProfileSummary?,
        /** Display name: without the "@printer" suffix unless that would make two rows look the same. */
        var name: String,
        val fullName: String,
        val layerHeight: Double?,
        val infill: String,
        val walls: Int?,
        val search: String,
        /** The project's profile that is gone and runs on its snapshot ("Project only" row). */
        val projectOnly: Boolean = false,
    ) {
        /** The `lib:` ref this row stands for (also when a user profile replaces the preset). */
        val presetRef: String? = libRef?.let { ProfileRef.formatPreset(it) }
        val custom: Boolean get() = user?.isCustom == true
        val subtitle: String get() = Strings.Prints.subtitle(layerHeight = layerHeight, infill = infill, walls = walls)
    }

    private sealed interface Confirm {
        val id: String

        data class Reset(override val id: String) : Confirm

    }

    /** AC9: the row the user tapped while the project's profile has changes (and whether the editor opens on it afterwards, AC6). */
    /** [discard] = the menu's "Discard changes" (project-changes AC8): the same sheet with the changes, answered Discard or Cancel only. */
    private class PendingSwitch(val id: String, val editAfter: Boolean, val groups: List<ChangeGroup> = emptyList(), val discard: Boolean = false)

    private data class AddFlow(val nav: CatalogNav = CatalogNav(), val creating: Boolean = false)

    private data class Internal(
        val loaded: Boolean = false,
        val entries: List<Entry> = emptyList(),
        val selectedId: String? = null,
        /** Compatible library print profiles (add flow), sorted by layer height then name. */
        val catalog: List<Entry> = emptyList(),
        val table: PresetTable? = null,
        val add: AddFlow? = null,
        val confirm: Confirm? = null,
        val toast: ToastState? = null,
        val editor: SettingsEditor? = null,
        val creating: Boolean = false,
        /** The project's changes to its print profile (owner pushes them, [setChanges]). */
        val changes: Map<String, String> = emptyMap(),
        val switchPending: PendingSwitch? = null,
        /** The project's print profile while it only lives in the project (owner pushes it, [setProjectOnly]). */
        val projectOnly: ProjectOnly? = null,
        /** The project's printer's cards (nozzle-and-plate AC1), pushed by the Printer side; null = hidden. */
        val cards: PrinterRowCards? = null,
    )

    private var internal = Internal()
    private val mutableState = MutableStateFlow(render(internal))
    val state: StateFlow<PrintsState> = mutableState

    private val printerId = MutableStateFlow<String?>(null)
    private var toastCounter = 0
    private var pendingUndo: DeletedProfile? = null
    private var cardsHost: PrintersViewModel? = null

    /**
     * The deleted profile was the project's and the project moved to this fallback: Undo makes the restored profile the project's again,
     * but only while the project still sits on the fallback (a pick in the meantime clears it).
     */
    private var undoFallbackId: String? = null
    private var opening = false

    /** The printer the project uses; the list shows the profiles compatible with it (null = the active printer). */
    fun setPrinter(id: String?) {
        printerId.value = id
    }

    /** The project's print profile (`lib:` ref or user profile id); null = the last used profile (no project). */
    fun setSelected(id: String?) {
        update { it.copy(selectedId = id) }
    }

    /** The project's print profile runs on its snapshot because the saved profile is gone (null = it does not): the list shows a "Project only" row for it. */
    fun setProjectOnly(value: ProjectOnly?) {
        if (internal.projectOnly == value) return
        update { it.copy(projectOnly = value) }
    }

    // ---- list intents ----------------------------------------------------------------------------

    /** The project's changes to its print profile; the owner calls it whenever they change. */
    fun setChanges(values: Map<String, String>) = update { it.copy(changes = values) }

    /** AC3: the profile becomes the project's (and the last used) one; the sheet stays open. Changes ask first (project-changes AC9). */
    fun onPrintProfilePicked(id: String) {
        Napier.i(tag = TAG, message = "onPrintProfilePicked(id=$id)")
        pick(id = id, editAfter = false)
    }

    private fun pick(id: String, editAfter: Boolean) {
        val entry = findEntry(id) ?: return
        // The project already runs on it: nothing to switch (it is no stored profile, `markUsed` would fail).
        if (entry.projectOnly) return
        undoFallbackId = null
        if (internal.changes.isNotEmpty() && !isSelected(entry, internal)) {
            scope.launch { val pending = pendingOf(id = id, editAfter = editAfter); update { it.copy(switchPending = pending) } }
            return
        }
        scope.launch { switchTo(id = id, carry = Carry.Discard, editAfter = editAfter) }
    }

    private suspend fun switchTo(id: String, carry: Carry, editAfter: Boolean) {
        update { it.copy(selectedId = id) }
        repository.markUsed(id).onFailure { fail(it) }
        onEvent(PrintEvent.Selected(id = id, carry = carry))
        if (editAfter) findEntry(id)?.let { startEdit(it) }
    }

    /** AC9: Transfer / Discard / Save first / Cancel of "Unsaved changes to <name>". */
    fun onSwitchPromptPicked(action: SwitchAction) {
        Napier.i(tag = TAG, message = "onSwitchPromptPicked(action=$action)")
        val pending = internal.switchPending ?: return
        update { it.copy(switchPending = null) }
        if (pending.discard) {
            if (action == SwitchAction.Discard) scope.launch { onEvent(PrintEvent.Edited(id = pending.id, replacesRef = null, update = ChangesUpdate.Clear)) }
            return
        }
        scope.launch {
            when (action) {
                SwitchAction.Cancel -> Unit
                SwitchAction.Transfer -> switchTo(id = pending.id, carry = Carry.Transfer, editAfter = pending.editAfter)
                SwitchAction.Discard -> switchTo(id = pending.id, carry = Carry.Discard, editAfter = pending.editAfter)
                SwitchAction.SaveFirst -> {
                    val current = sheetEntries(internal).firstOrNull { isSelected(it, internal) } ?: return@launch
                    if (saveChanges(current)) switchTo(id = pending.id, carry = Carry.Discard, editAfter = pending.editAfter)
                }
            }
        }
    }

    // ---- add flow --------------------------------------------------------------------------------

    /** "+" (and the empty state button): opens the add flow, full screen. */
    /** Pro gating and badges (AC5, AC6); set by the owner, null = nothing is gated. */
    var pro: de.crysxd.pocketknife.feature.pro.ProAccess? = null
        set(value) {
            field = value
            value?.let { access -> scope.launch { access.state.map { it.showBadges }.distinctUntilChanged().collect { update { it } } } }
        }

    /** Set by the owner (editor): opens the profile import flow (AC10).  */
    var importEntry: de.crysxd.pocketknife.feature.profileimport.ProfileImportEntry? = null

    /** "+" menu "Import from Orca or Bambu Studio". */
fun onImportClicked() {
        Napier.i(tag = TAG, message = "onImportClicked")
        importEntry?.onChooseFile()
    }

    /** Empty state button "Import from Orca": the help screen. */
fun onImportHelpClicked() {
        Napier.i(tag = TAG, message = "onImportHelpClicked")
        importEntry?.onHowToExport()
    }

    /** Host: switch to the Printer tab and open Add printer (print settings need a printer first). */
    var onAddPrinter: (() -> Unit)? = null

    fun onAddClicked() {
        Napier.i(tag = TAG, message = "onAddClicked")
        if (noPrinter()) {
            onAddPrinter?.invoke()
            return
        }
        if (internal.add != null || internal.editor != null || opening) return
        update { it.copy(add = AddFlow()) }
    }

    /** Search: every word must occur in the profile name; back to the top. */
    fun onSearchChanged(query: String) = updateAdd { it.copy(nav = it.nav.search(query)) }

    /** A chip was tapped: select it and jump to the layer height's first row ([groupId] empty = "All" = top). The UI scrolls, then calls [onAddScrolled]. */
    fun onLayerHeightPicked(groupId: String) {
        Napier.i(tag = TAG, message = "onLayerHeightPicked(groupId=$groupId)")
        updateAdd { flow -> flow.copy(nav = flow.nav.pickVendor(groupId, addGroups(internal, flow))) }
    }

    /** The UI finished the jump named by `CatalogAddState.scrollToRowId`. */
    fun onAddScrolled() = updateAdd { it.copy(nav = it.nav.scrolled()) }

    /** Scroll report: ids of the rows at the top of the list; the topmost decides which chip is selected. Ignored while a jump is pending. */
    fun onRowsInView(rowIds: List<String>) {
        val flow = internal.add ?: return
        val next = flow.nav.inView(rowIds, addGroups(internal, flow))
        if (next != flow.nav) updateAdd { it.copy(nav = next) }
    }

    /** The top "Custom" row: jumps to the Custom section at the end of the list. */
    fun onCustomClicked() {
        Napier.i(tag = TAG, message = "onCustomClicked")
        val flow = internal.add ?: return
        if (!flow.creating) onLayerHeightPicked(CUSTOM_VENDOR)
    }

    /** A row of the add list was tapped: a library profile is added, the Custom entry creates a custom profile and opens the editor. */
    fun onAddRowPicked(rowId: String) {
        Napier.i(tag = TAG, message = "onAddRowPicked(rowId=$rowId)")
        if (rowId == CUSTOM_ROW_ID) onAddCustomPicked() else onAddProfilePicked(rowId)
    }

    /** Adds the library profile to the user's list and makes it the project's profile; the flow closes. */
    fun onAddProfilePicked(rowId: String) {
        Napier.i(tag = TAG, message = "onAddProfilePicked(rowId=$rowId)")
        val flow = internal.add ?: return
        if (flow.creating) return
        val ref = internal.catalog.firstOrNull { it.id == rowId }?.libRef ?: return
        update { it.copy(add = flow.copy(creating = true)) }
        scope.launch {
            repository.createFromLibrary(ref).fold(
                onSuccess = { created ->
                    update { it.copy(add = null) }
                    selectNew(created.id)
                    showToast(Strings.Prints.added(shortUserProfileName(created.name, created.base)), undo = false)
                },
                onFailure = {
                    update { s -> s.copy(add = s.add?.copy(creating = false)) }
                    fail(it)
                },
            )
        }
    }

    /**
     * The Custom entry: "My profile" with the values of the printer's "0.20mm Standard" library profile (else its default print profile);
     * the flow closes and the editor opens on it ("Create").
     */
    fun onAddCustomPicked() {
        Napier.i(tag = TAG, message = "onAddCustomPicked")
        val flow = internal.add ?: return
        if (flow.creating || internal.editor != null || opening) return
        opening = true // before the launch: a second tap must not create a second profile
        update { it.copy(add = flow.copy(creating = true)) }
        scope.launch {
            val seed = internal.catalog.firstOrNull { it.libRef != null && shortProfileName(it.fullName) == STANDARD_NAME }?.libRef
                ?: effectivePrinterId()?.let { printers.defaultPrintOf(it) }
            repository.createCustomFrom(seed = seed, name = Strings.Prints.CUSTOM_NAME).fold(
                onSuccess = {
                    update { s -> s.copy(add = null) }
                    openCreateEditor(summary = it)
                },
                onFailure = {
                    opening = false
                    update { s -> s.copy(add = s.add?.copy(creating = false)) }
                    fail(it)
                },
            )
        }
    }

    fun onAddCancelled() {
        Napier.i(tag = TAG, message = "onAddCancelled")
        if (internal.add?.creating == true) return
        update { it.copy(add = null) }
    }

    private fun updateAdd(block: (AddFlow) -> AddFlow) {
        val flow = internal.add ?: return
        update { it.copy(add = block(flow)) }
    }

    private suspend fun select(id: String) {
        Napier.i(tag = TAG, message = "Print profile selected for the project: $id")
        repository.markUsed(id).onFailure { fail(it); return }
        update { it.copy(selectedId = id) }
        onEvent(PrintEvent.Selected(id))
    }

    /**
     * A just added / created profile becomes the project's: while the project's current profile has changes the same prompt as a row tap
     * asks first (project-changes AC9; Cancel keeps the new profile in the list, the project stays on its profile).
     */
    private suspend fun selectNew(id: String) {
        if (internal.changes.isNotEmpty() && id != internal.selectedId) {
            val pending = pendingOf(id = id, editAfter = false)
            update { it.copy(switchPending = pending) }
            return
        }
        select(id)
    }

    /** Opens the editor on the project's profile; another row becomes the project's profile first (project-changes AC6, AC9). */
    fun onEditClicked(id: String) {
        Napier.i(tag = TAG, message = "onEditClicked(id=$id)")
        val entry = findEntry(id) ?: return
        if (internal.editor != null || opening) return
        if (!isSelected(entry, internal)) {
            pick(id = id, editAfter = true)
            return
        }
        startEdit(entry)
    }

    /**
     * Opens the editor on the project's current print profile as a direct-section launch: only the page [section] (a print schema tab id) is shown,
     * as its own sheet over wherever the user is (multi-color spec AC46: "All prime tower settings"). Same session, rows and change tracking as the
     * Process tab editor; Done / Cancel close it and nothing else changes. Nothing happens while an editor is open or the profile is unknown.
     */
    fun openProjectEditorAt(section: String) {
        Napier.i(tag = TAG, message = "openProjectEditorAt")
        val entry = sheetEntries(internal).firstOrNull { isSelected(it, internal) } ?: return
        startEdit(entry, section)
    }

    /** The editor on the project's profile: starts at the saved profile + the project's changes, Done hands the changes to the project. [section]: page to open as the root (direct-section launch). */
    private fun startEdit(entry: Entry, section: String? = null) {
        if (internal.editor != null || opening) return
        opening = true
        scope.launch {
            val apply: ApplyChanges = { values -> onEvent(PrintEvent.Edited(id = entry.id, replacesRef = null, update = ChangesUpdate.Set(values))) }
            val session = try {
                val user = entry.user
                val ref = entry.libRef
                val only = internal.projectOnly.takeIf { entry.projectOnly }
                when {
                    only != null -> PrintEditSession.openSnapshot(
                        repository = repository,
                        name = entry.name,
                        values = only.values,
                        nozzleDiameter = nozzleDiameter(),
                        projectChanges = internal.changes,
                        apply = apply,
                        printerFacts = printerFacts(),
                    )
                    user != null -> PrintEditSession.open(
                        repository = repository,
                        summary = user,
                        nozzleDiameter = nozzleDiameter(),
                        projectChanges = internal.changes,
                        apply = apply,
                        printerFacts = printerFacts(),
                    )
                    ref != null -> PrintEditSession.openLibrary(
                        repository = repository,
                        ref = ref,
                        nozzleDiameter = nozzleDiameter(),
                        projectChanges = internal.changes,
                        apply = apply,
                        printerFacts = printerFacts(),
                    )
                    else -> null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                fail(e)
                null
            } finally {
                opening = false
            }
            if (session == null) return@launch
            val editor = SettingsEditor(scope = scope, schema = session.schema, session = session)
            pro?.let { editor.gateAdvanced(it) }
            update { it.copy(editor = editor, creating = false) }
            section?.let { editor.onOpenedDirect(it) }
            editor.state.first { it.closed }
            update { it.copy(editor = null, creating = false) }
        }
    }

    /** A row menu item was picked (the items are `PrintProfileRow.menuItems`). */
    fun onMenuActionPicked(id: String, action: PrintMenuAction) {
        Napier.i(tag = TAG, message = "onMenuActionPicked(id=$id, action=$action)")
        val entry = findEntry(id) ?: return
        if (entry.projectOnly) {
            when (action) {
                PrintMenuAction.Save -> scope.launch { saveProjectOnly(entry) }
                PrintMenuAction.DiscardChanges -> if (modified(entry)) scope.launch { val pending = discardPendingOf(id); update { it.copy(switchPending = pending) } }
                else -> Unit
            }
            return
        }
        when (action) {
            PrintMenuAction.Duplicate -> duplicate(entry)
            PrintMenuAction.ResetToLibrary -> {
                val user = entry.user ?: return
                if (!user.isCustom && user.overrideCount > 0) update { it.copy(confirm = Confirm.Reset(id)) }
            }
            PrintMenuAction.Delete -> if (entry.user != null) delete(entry)
            PrintMenuAction.Save -> if (modified(entry)) scope.launch { saveChanges(entry) }
            PrintMenuAction.SaveAsNew -> if (modified(entry)) scope.launch { saveAsNew(entry) }
            PrintMenuAction.DiscardChanges -> if (modified(entry)) scope.launch { val pending = discardPendingOf(id); update { it.copy(switchPending = pending) } }
        }
    }

    fun onConfirmDismissed() {
        Napier.i(tag = TAG, message = "onConfirmDismissed")
        update { it.copy(confirm = null) }
    }

    fun onConfirm() {
        Napier.i(tag = TAG, message = "onConfirm")
        val confirm = internal.confirm ?: return
        update { it.copy(confirm = null) }
        scope.launch {
            when (confirm) {
                is Confirm.Reset -> repository.resetToLibrary(confirm.id).fold(
                    onSuccess = {
                        showToast(Strings.Prints.RESET_DONE, undo = false)
                        // AC11: the project's changes of this profile go with it.
                        onEvent(PrintEvent.Edited(id = confirm.id, replacesRef = null, update = ChangesUpdate.Clear))
                    },
                    onFailure = { fail(it) },
                )
            }
        }
    }

    /** AC5: brings the deleted profile back at its old position; only while the toast is up. */
    fun onUndoDelete() {
        Napier.i(tag = TAG, message = "onUndoDelete")
        val deleted = pendingUndo ?: return
        val undoSelects = undoFallbackId != null && undoFallbackId == internal.selectedId
        undoFallbackId = null
        pendingUndo = null
        update { it.copy(toast = null) }
        scope.launch {
            repository.restore(deleted).fold(
                onSuccess = { restored ->
                    // The project moved to the default profile when it was deleted: it goes back to the restored one (its changes stayed dropped).
                    if (undoSelects) selectNew(restored.id)
                },
                onFailure = { fail(it) },
            )
        }
    }

    fun onToastDismissed() {
        Napier.i(tag = TAG, message = "onToastDismissed")
        pendingUndo = null
        update { it.copy(toast = null) }
    }

    // ---- nozzle and bed surface cards (nozzle-and-plate spec AC1 to AC7, AC12) ----------

    /**
     * Owner wiring: the cards under the title are the Printer tab's cards of the project's printer ([printersViewModel] is the single source,
     * so a pick on either side shows on both); picks go to it too.
     */
    internal fun showCardsOf(printersViewModel: PrintersViewModel) {
        cardsHost = printersViewModel
        scope.launch {
            printersViewModel.state.map { it.projectCards }.distinctUntilChanged().collect { cards -> update { it.copy(cards = cards) } }
        }
    }

    /** AC2: the printer is re-based onto size [sizeId] at once (no confirm, no toast); the project follows (AC3). A failure toasts (AC7). */
    fun onNozzleCardPicked(sizeId: String) {
        Napier.i(tag = TAG, message = "onNozzleCardPicked(sizeId=$sizeId)")
        cardsHost?.pickProjectNozzle(sizeId = sizeId, onFailed = { showToast(Strings.Prints.NOZZLE_FAILED, undo = false) })
    }

    /** AC12: the project's plate type and the printer's default plate. */
    fun onPlateCardPicked(plateId: String) {
        Napier.i(tag = TAG, message = "onPlateCardPicked(plateId=$plateId)")
        cardsHost?.pickProjectPlate(plateId = plateId)
    }

    // ---- actions ---------------------------------------------------------------------------------

    private fun modified(entry: Entry) = isSelected(entry, internal) && internal.changes.isNotEmpty()

    /**
     * AC8 Save: writes the project's changes into the profile and clears them here. A library profile that was not added is added with
     * the changes and the project switches to it. True when it went through.
     */
    private suspend fun saveChanges(entry: Entry): Boolean {
        Napier.i(tag = TAG, message = "Saving project changes into print profile ${entry.id}")
        // "Save first" on a project only profile: it becomes a profile with the changes in it, the switch to the tapped row follows.
        if (entry.projectOnly) return createFromProjectOnly(entry, withChanges = true) != null
        val user = entry.user
        val target = user ?: repository.createFromLibrary(entry.libRef ?: return false).getOrElse {
            fail(it)
            return false
        }
        repository.update(id = target.id, change = ProfileChange.values(internal.changes)).onFailure {
            // The profile we just added for the save must not stay behind.
            if (user == null) repository.delete(target.id)
            fail(it)
            return false
        }
        val name = repository.profiles.value.firstOrNull { it.id == target.id }?.name ?: target.name
        if (user == null) {
            repository.markUsed(target.id)
            update { it.copy(selectedId = target.id) }
        }
        showToast(Strings.Changes.saved(if (target.isCustom) name else shortUserProfileName(name, target.base)), undo = false)
        onEvent(PrintEvent.Edited(id = target.id, replacesRef = if (user == null) entry.presetRef else null, update = ChangesUpdate.Clear))
        return true
    }

    /** The profile of a "Project only" print profile: a custom profile from the snapshot (plus the project's changes with [withChanges]), named like the project's one. */
    private suspend fun createFromProjectOnly(entry: Entry, withChanges: Boolean): ProfileSummary? {
        val only = internal.projectOnly?.takeIf { it.id == entry.id } ?: return null
        val values = if (withChanges) only.values + internal.changes else only.values
        val created = repository.createFromSnapshot(name = entry.name, values = values).getOrElse {
            fail(it)
            return null
        }
        showToast(Strings.Changes.saved(created.name), undo = false)
        return created
    }

    /** "Project only" Save: the snapshot becomes a print profile and the project moves to it, its changes stay on top (project-changes AC17). */
    private suspend fun saveProjectOnly(entry: Entry) {
        Napier.i(tag = TAG, message = "Saving project-only print profile as a profile (${entry.id})")
        val created = createFromProjectOnly(entry, withChanges = false) ?: return
        repository.markUsed(created.id).onFailure { fail(it) }
        update { it.copy(selectedId = created.id, projectOnly = null) }
        onEvent(PrintEvent.ProjectOnlySaved(oldId = entry.id, id = created.id))
    }

    /** AC8 Save as new…: a custom copy "<name> copy" with profile + changes; the project switches to it and its changes are cleared. */
    private suspend fun saveAsNew(entry: Entry) {
        Napier.i(tag = TAG, message = "Saving project changes as a new print profile (from ${entry.id})")
        val created = (entry.user?.let { repository.duplicateAsCustom(it.id) } ?: entry.libRef?.let { repository.duplicatePresetAsCustom(it) } ?: return)
            .getOrElse {
                fail(it)
                return
            }
        repository.update(id = created.id, change = ProfileChange.values(internal.changes)).onFailure {
            repository.delete(created.id)
            fail(it)
            return
        }
        val name = repository.profiles.value.firstOrNull { it.id == created.id }?.name ?: created.name
        update { it.copy(selectedId = created.id) }
        repository.markUsed(created.id).onFailure { fail(it) }
        showToast(Strings.Changes.savedAsNew(name), undo = false)
        onEvent(PrintEvent.Selected(id = created.id, carry = Carry.Discard))
    }

    private fun duplicate(entry: Entry) {
        scope.launch {
            val created = entry.user?.let { repository.duplicateAsCustom(it.id) } ?: entry.libRef?.let { repository.duplicatePresetAsCustom(it) } ?: return@launch
            created.fold(
                onSuccess = { showToast(Strings.Prints.DUPLICATED, undo = false) },
                onFailure = { fail(it) },
            )
        }
    }

    private fun delete(entry: Entry) {
        val user = entry.user ?: return
        scope.launch {
            val wasSelected = isSelected(entry, internal)
            repository.deleteWithUndo(user.id).fold(
                onSuccess = { deleted ->
                    if (wasSelected) {
                        // AC5: the printer's default library profile takes over.
                        val default = ProfileRef.formatPreset(effectivePrinterId()?.let { printers.defaultPrintOf(it) } ?: Library.SEED_PRINT)
                        repository.markUsed(default)
                        update { it.copy(selectedId = default) }
                    }
                    pendingUndo = deleted
                    undoFallbackId = if (wasSelected) internal.selectedId else null
                    showToast(Strings.Prints.deleted(user.name), undo = true)
                    onEvent(PrintEvent.Deleted(user.id))
                },
                onFailure = { fail(it) },
            )
        }
    }

    /** The editor on a just created custom profile ("Create", project-changes AC7): it stores the profile, which then becomes the project's. */
    private suspend fun openCreateEditor(summary: ProfileSummary) {
        // `opening` is already set by the intent (before the profile was created); cleared here in every case.
        val session = try {
            PrintEditSession.open(repository = repository, summary = summary, nozzleDiameter = nozzleDiameter(), creating = true, printerFacts = printerFacts())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Opening failed: the profile the intent just created must not stay behind.
            repository.delete(summary.id).onFailure { Napier.w(tag = TAG, message = "Deleting profile after undo window failed", throwable = it) }
            fail(e)
            return
        } finally {
            opening = false
        }
        val editor = SettingsEditor(scope = scope, schema = session.schema, session = session)
        pro?.let { editor.gateAdvanced(it) }
        update { it.copy(editor = editor, creating = true) }
        scope.launch {
            editor.state.first { it.closed }
            val saved = session.saved
            update { it.copy(editor = null, creating = false) }
            if (saved) {
                // A just created custom profile becomes the project's profile, like a just added printer.
                selectNew(summary.id)
                val name = repository.profiles.value.firstOrNull { it.id == summary.id }?.name ?: summary.name
                showToast(Strings.Prints.added(name), undo = false)
            } else {
                // Cancel on a just created profile leaves nothing behind.
                repository.delete(summary.id).onFailure { Napier.w(tag = TAG, message = "Deleting profile after undo window failed", throwable = it) }
            }
        }
    }

    /** Nozzle of the project's printer (else the active printer): the base of the mm / % switch and the layer height warning. */
    private suspend fun nozzleDiameter(): Double? =
        effectivePrinterId()?.let { printers.resolve(it).getOrNull() }?.values?.get("nozzle_diameter")?.firstValue()?.toDoubleOrNull()

    /** Printer values the print editor's rules read (Orca asks the edited printer for the G-code flavor and junction deviation). */
    private suspend fun printerFacts(): Map<String, String> {
        val values = effectivePrinterId()?.let { printers.resolve(it).getOrNull() }?.values ?: return emptyMap()
        return listOf("gcode_flavor", "machine_max_junction_deviation", "printer_model", "wipe_tower_type").mapNotNull { key ->
            values[key]?.firstValue()?.let { key to it }
        }.toMap()
    }

    private fun fail(error: Throwable) {
        if (error is CancellationException) throw error
        Napier.w(tag = TAG, message = "Operation failed", throwable = error)
        showToast(Strings.Prints.FAILED, undo = false)
    }

    private fun showToast(message: String, undo: Boolean) {
        val id = ++toastCounter
        if (!undo) pendingUndo = null
        update { it.copy(toast = ToastState(message = message, actionLabel = Strings.Prints.UNDO.takeIf { undo }, id = id)) }
        if (undo) {
            scope.launch {
                delay(undoMillis)
                if (internal.toast?.id == id) onToastDismissed()
            }
        }
    }

    // ---- list building ---------------------------------------------------------------------------

    /** The project's printer; the active printer when there is none, or when the project's printer is gone ("Project only": no library to check against). */
    /** No printer set at all (neither this project's nor an active one). */
    private fun noPrinter(): Boolean = printerId.value == null && printers.activeId.value == null

    private fun effectivePrinterId(): String? = printerId.value?.takeIf { id -> printers.profiles.value.any { it.id == id } } ?: printers.activeId.value

    /** User profiles that are custom or based on a compatible preset (sheet), and the compatible library profiles (add flow). */
    private suspend fun rebuild() {
        val printer = effectivePrinterId()
        val table = repository.presetTable().getOrNull()
        val compat = printer?.let { repository.compatibleLibraryRefs(it).getOrNull() }.orEmpty()
        val compatSet = compat.toSet()
        // Custom profiles are checked against their own compatible_printers / condition.
        val customOk = printer?.let { repository.compatibleCustomIds(it).getOrNull() }
        val entries = ArrayList<Entry>()
        for (user in repository.profiles.value) {
            if (user.base != null && !user.missingFromLibrary && user.base !in compatSet) continue
            if (user.base == null && customOk != null && user.id !in customOk) continue
            entries += userEntry(user = user, table = table)
        }
        val catalog = compat.map { libraryEntry(ref = it, table = table) }.toMutableList()
        // Presets that differ only in the part after " @" keep the suffix.
        catalog.groupBy { it.name.lowercase() }.values.filter { it.size > 1 }.flatten().forEach { it.name = it.fullName }
        catalog.sortWith(compareBy({ it.layerHeight ?: Double.MAX_VALUE }, { it.name.lowercase() }, { it.name }))
        update {
            it.copy(
                loaded = true,
                entries = entries,
                catalog = catalog,
                table = table,
            )
        }
    }

    private suspend fun userEntry(user: ProfileSummary, table: PresetTable?): Entry {
        val values = repository.resolve(user.id).getOrNull()?.values.orEmpty()
        val record = user.base?.let { table?.indexOf(it) }
        fun summary(field: String) = record?.let { table?.summary(it, field) }.orEmpty()
        val name = if (user.isCustom) user.name else shortUserProfileName(user.name, user.base)
        return Entry(
            id = user.id,
            libRef = user.base,
            user = user,
            name = name,
            fullName = user.name,
            layerHeight = (values["layer_height"]?.firstValue() ?: summary("layer_height")).toDoubleOrNull(),
            infill = infillOf(values["sparse_infill_density"] ?: summary("sparse_infill_density")),
            walls = (values["wall_loops"]?.firstValue() ?: summary("wall_loops")).toIntOrNull(),
            search = user.name.lowercase(),
        )
    }

    private fun libraryEntry(ref: LibraryRef, table: PresetTable?): Entry {
        val record = table?.indexOf(ref)
        fun summary(field: String) = record?.let { table?.summary(it, field) }.orEmpty()
        return Entry(
            id = ProfileRef.formatPreset(ref),
            libRef = ref,
            user = null,
            name = shortProfileName(ref.name),
            fullName = ref.name,
            layerHeight = summary("layer_height").toDoubleOrNull(),
            infill = infillOf(summary("sparse_infill_density")),
            walls = summary("wall_loops").toIntOrNull(),
            search = ref.name.lowercase(),
        )
    }

    /** Subtitle of the project's row with the project's changes on top of the saved values (project-changes AC8). */
    private fun effectiveSubtitle(e: Entry, changes: Map<String, String>): String = Strings.Prints.subtitle(
        layerHeight = changes["layer_height"]?.firstValue()?.toDoubleOrNull() ?: e.layerHeight,
        infill = changes["sparse_infill_density"]?.let { infillOf(it) } ?: e.infill,
        walls = changes["wall_loops"]?.firstValue()?.toIntOrNull() ?: e.walls,
    )

    /** "15%" -> "15" (the string carries the % sign; the subtitle adds "% infill"). */
    private fun infillOf(raw: String): String = raw.trim().removeSuffix("%").trim()

    /** The sheet's rows: the user's profiles, plus the project's profile while it is a library preset that was not added (always visible). */
    private fun sheetEntries(s: Internal): List<Entry> {
        if (!s.loaded) return s.entries
        val selected = s.selectedId ?: repository.activeId.value
        val only = s.projectOnly
        // The project's profile is gone: its snapshot is the first row ("Project only").
        if (only != null && only.id == selected) return listOf(projectOnlyEntry(only)) + s.entries
        val ref = selected?.let { ProfileRef.parsePreset(it) }?.takeIf { it.kind == LibraryKind.Process } ?: return s.entries
        if (s.entries.any { it.id == selected }) return s.entries
        // A user copy of the same preset shows the same short name: the not added row keeps its full name then.
        val library = libraryEntry(ref = ref, table = s.table)
        if (s.entries.any { it.name.equals(library.name, ignoreCase = true) }) library.name = library.fullName
        return s.entries + library
    }

    private fun projectOnlyEntry(only: ProjectOnly): Entry {
        val values = only.values
        val name = if (ProfileRef.parsePreset(only.id) != null) shortProfileName(only.name) else only.name
        return Entry(
            id = only.id,
            libRef = null,
            user = null,
            name = name,
            fullName = only.name,
            layerHeight = values["layer_height"]?.firstValue()?.toDoubleOrNull(),
            infill = infillOf(values["sparse_infill_density"].orEmpty()),
            walls = values["wall_loops"]?.firstValue()?.toIntOrNull(),
            search = name.lowercase(),
            projectOnly = true,
        )
    }

    private fun findEntry(id: String): Entry? = sheetEntries(internal).firstOrNull { it.id == id }

    // ---- rendering -------------------------------------------------------------------------------

    private fun update(block: (Internal) -> Internal) {
        internal = block(internal)
        mutableState.value = render(internal)
    }

    private fun isSelected(entry: Entry, s: Internal): Boolean {
        val selected = s.selectedId ?: repository.activeId.value ?: return false
        return entry.id == selected
    }

    private fun render(s: Internal): PrintsState {
        val entries = sheetEntries(s)
        val (userEntries, systemEntries) = entries.partition { isUserPreset(it) }
        val userRows = userEntries.map { row(it, s) }
        val systemRows = systemEntries.map { row(it, s) }
        val rows = userRows + systemRows
        val sections = listOfNotNull(
            PrintSection(id = "user", title = Strings.Prints.SECTION_USER, rows = userRows).takeIf { userRows.isNotEmpty() },
            PrintSection(id = "system", title = Strings.Prints.SECTION_SYSTEM, rows = systemRows).takeIf { systemRows.isNotEmpty() },
        )
        return PrintsState(
            loaded = s.loaded,
            title = Strings.Prints.SHEET_TITLE,
            addA11y = Strings.Prints.ADD_A11Y,
            addMenu = de.crysxd.pocketknife.feature.profileimport.AddMenuState.of(addLabel = Strings.ProfileImport.ADD_PRINT),
            rows = rows,
            sections = sections,
            empty = if (s.loaded && rows.isEmpty()) {
                if (noPrinter()) {
                    de.crysxd.pocketknife.feature.sheet.SheetEmptyState(
                        title = Strings.Prints.EMPTY_NO_PRINTER_TITLE,
                        message = Strings.Prints.EMPTY_NO_PRINTER_MESSAGE,
                        primaryLabel = Strings.Printers.EMPTY_BUTTON,
                        secondaryLabel = Strings.ProfileImport.EMPTY_BUTTON,
                    )
                } else {
                    de.crysxd.pocketknife.feature.sheet.SheetEmptyState(
                        title = Strings.Prints.EMPTY_TITLE,
                        message = null,
                        primaryLabel = Strings.Prints.EMPTY_BUTTON,
                        secondaryLabel = Strings.ProfileImport.EMPTY_BUTTON,
                    )
                }
            } else {
                null
            },
            toast = s.toast,
            cards = s.cards,
            confirm = s.confirm?.let { confirmOf(it, s) },
            add = s.add?.let { renderAdd(it, s) },
            editor = s.editor,
            switchPrompt = s.switchPending?.let { switchPromptOf(it, s) },
        )
    }

    /** Library profiles by layer height (ascending, unknown last) only rows matching the search. */
    private fun addGroups(s: Internal, flow: AddFlow): List<AddVendorGroup> {
        val query = flow.nav.query
        fun group(id: String, title: String, models: List<AddModelRow>) =
            AddVendorGroup(id = id, title = title, header = title, headerId = headerRowId(id), models = models)
        val words = SearchWords(query)
        val library = s.catalog.filter { words.matches(it.search) }
            .groupBy { it.layerHeight }
            .toList()
            .sortedBy { it.first ?: Double.MAX_VALUE }
            .map { (height, rows) ->
                val title = height?.let { Strings.Prints.layerHeight(it) } ?: Strings.Prints.OTHER
                group(title, title, rows.map { AddModelRow(id = it.id, title = it.name, subtitle = it.subtitle) })
            }
        // No Custom entry in the add flow; a custom profile comes from Duplicate / Save as new.
        return library
    }

    private fun renderAdd(flow: AddFlow, s: Internal): CatalogAddState {
        val loading = !s.loaded
        val groups = if (loading) emptyList() else addGroups(s, flow)
        val failed = s.loaded && s.table == null
        return CatalogAddState(
            title = Strings.Prints.ADD_TITLE,
            query = flow.nav.query,
            searchPlaceholder = Strings.Prints.SEARCH_PLACEHOLDER,
            vendorChips = if (!loading && !failed) flow.nav.chips(groups, Strings.Prints.CHIP_ALL) else emptyList(),
            scrollToRowId = flow.nav.scrollTo,
            groups = groups,
            customTitle = Strings.Prints.CUSTOM_TITLE,
            customSubtitle = Strings.Prints.CUSTOM_SUBTITLE,
            showCustomRow = false,
            loading = loading,
            error = Strings.Prints.LIBRARY_FAILED.takeIf { failed },
            noResults = Strings.Prints.NO_RESULTS.takeIf { !loading && !failed && groups.isEmpty() },
            clearSearchLabel = Strings.Prints.CLEAR_SEARCH,
            cancelLabel = Strings.Prints.CANCEL,
            creating = flow.creating,
        )
    }

    /**
     * Orca's "User presets": custom, project only, or a library based profile the user made their own (saved changes, renamed, a duplicate).
     * "System presets" = library profiles as the library has them (also the project's library preset that was not added).
     */
    private fun isUserPreset(e: Entry): Boolean {
        if (e.projectOnly || e.custom) return true
        val user = e.user ?: return false
        val base = user.base ?: return true
        return user.overrideCount > 0 || user.name != base.name
    }

    private fun row(e: Entry, s: Internal): PrintProfileRow {
        val user = e.user
        val edited = user != null && !user.isCustom && user.overrideCount > 0
        val modified = isSelected(e, s) && s.changes.isNotEmpty()
        val tag = when {
            e.projectOnly -> PrintTag.ProjectOnly
            modified -> PrintTag.Edited
            e.custom -> PrintTag.Custom
            else -> PrintTag.Library
        }
        return PrintProfileRow(
            id = e.id,
            name = e.name,
            subtitle = if (modified) effectiveSubtitle(e, s.changes) else e.subtitle,
            tag = tag,
            tagLabel = when (tag) {
                PrintTag.Custom -> null // no tag on custom profiles
                PrintTag.Edited -> Strings.Changes.MODIFIED
                PrintTag.ProjectOnly -> Strings.Changes.PROJECT_ONLY
                PrintTag.Library -> null // the "System presets" section says it
            },
            selected = isSelected(e, s),
            editA11y = Strings.Prints.editA11y(e.name),
            menuA11y = Strings.Prints.menuA11y(e.name),
            modified = modified,
            menuItems = menuItems(e, edited, modified),
        )
    }

    private fun menuItems(e: Entry, edited: Boolean, modified: Boolean): List<PrintMenuItem> {
        val items = mutableListOf<PrintMenuItem>()
        if (e.projectOnly) {
            // Only Save (the snapshot becomes a print profile) and the project's own changes; Duplicate / Reset / Delete have nothing to act on.
            items += PrintMenuItem(PrintMenuAction.Save, Strings.Changes.MENU_SAVE, enabled = true, destructive = false, hint = null)
            if (modified) items += PrintMenuItem(PrintMenuAction.DiscardChanges, Strings.Changes.MENU_DISCARD, enabled = true, destructive = true, hint = null)
            return items
        }
        if (modified) {
            items += PrintMenuItem(PrintMenuAction.Save, Strings.Changes.MENU_SAVE, enabled = true, destructive = false, hint = null)
            items += PrintMenuItem(PrintMenuAction.SaveAsNew, Strings.Changes.MENU_SAVE_AS_NEW, enabled = true, destructive = false, hint = null)
            items += PrintMenuItem(PrintMenuAction.DiscardChanges, Strings.Changes.MENU_DISCARD, enabled = true, destructive = true, hint = null)
        }
        items += PrintMenuItem(PrintMenuAction.Duplicate, Strings.Prints.MENU_DUPLICATE, enabled = true, destructive = false, hint = null)
        if (edited) items += PrintMenuItem(PrintMenuAction.ResetToLibrary, Strings.Prints.MENU_RESET, enabled = true, destructive = false, hint = null)
        items += PrintMenuItem(
            action = PrintMenuAction.Delete,
            label = Strings.Prints.MENU_DELETE,
            enabled = e.user != null,
            destructive = true,
            hint = Strings.Prints.DELETE_LIBRARY_HINT.takeIf { e.user == null },
        )
        return items
    }

    private fun confirmOf(c: Confirm, s: Internal): PrintConfirmState? {
        val entry = sheetEntries(s).firstOrNull { it.id == c.id } ?: return null
        val user = entry.user
        user ?: return null
        return when (c) {
            is Confirm.Reset -> PrintConfirmState(
                profileId = c.id,
                title = Strings.Prints.resetTitle(entry.name),
                message = listOfNotNull(
                    Strings.Prints.resetMessage(user.overrideCount),
                    Strings.Changes.resetProjectNote(s.changes.size).takeIf { isSelected(entry, s) && s.changes.isNotEmpty() },
                ).joinToString(separator = " "),
                confirm = Strings.Prints.RESET_CONFIRM,
                cancel = Strings.Prints.KEEP,
                destructive = true,
            )
        }
    }

    private suspend fun pendingOf(id: String, editAfter: Boolean): PendingSwitch = PendingSwitch(
        id = id,
        editAfter = editAfter,
        groups = ChangeList.sections(
            kind = ChangeKind.Print,
            changes = internal.changes,
            saved = savedOf(null).orEmpty(),
            newSaved = savedOf(id),
            newName = findEntry(id)?.name.orEmpty(),
        ),
    )

    private suspend fun discardPendingOf(id: String): PendingSwitch = PendingSwitch(
        id = id,
        editAfter = false,
        discard = true,
        groups = ChangeList.sections(
            kind = ChangeKind.Print,
            changes = internal.changes,
            saved = savedOf(null).orEmpty(),
            newSaved = null,
            newName = "",
        ),
    )

    private fun switchPromptOf(pending: PendingSwitch, s: Internal): SwitchPromptState {
        val name = sheetEntries(s).firstOrNull { isSelected(it, s) }?.name.orEmpty()
        if (pending.discard) return discardPromptOf(count = s.changes.size, name = name, groups = pending.groups)
        return SwitchPromptState(
            title = Strings.Changes.switchTitle(name),
            message = Strings.Changes.SWITCH_MESSAGE,
            groups = pending.groups,
            canDismiss = true,
            actions = listOf(
                SwitchPromptAction(SwitchAction.Transfer, Strings.Changes.TRANSFER, destructive = false),
                SwitchPromptAction(SwitchAction.SaveFirst, Strings.Changes.SAVE_FIRST, destructive = false),
                SwitchPromptAction(SwitchAction.Discard, Strings.Changes.DISCARD, destructive = true),
                SwitchPromptAction(SwitchAction.Cancel, Strings.Changes.CANCEL, destructive = false),
            ),
        )
    }

    init {
        scope.launch {
            repository.load()
            printers.load()
            combine(repository.profiles, printerId, printers.profiles) { _, _, _ -> }.collectLatest { rebuild() }
        }
    }

    private companion object {
        const val TAG = "PrintsViewModel"
        const val CUSTOM_ROW_ID = "custom:profile"
        const val STANDARD_NAME = "0.20mm Standard"
        const val UNDO_MILLIS = 5000L
    }
}
