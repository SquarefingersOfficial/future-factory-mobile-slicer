package de.crysxd.pocketknife.feature.filaments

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
import de.crysxd.pocketknife.core.platformCurrencySymbol
import de.crysxd.pocketknife.feature.project.Carry
import de.crysxd.pocketknife.feature.project.ChangesUpdate
import de.crysxd.pocketknife.feature.project.FlushSettings
import de.crysxd.pocketknife.feature.project.discardPromptOf
import de.crysxd.pocketknife.feature.project.ProjectOnly
import de.crysxd.pocketknife.feature.project.SwitchAction
import de.crysxd.pocketknife.feature.project.ChangeGroup
import de.crysxd.pocketknife.feature.project.SwitchPromptAction
import de.crysxd.pocketknife.feature.project.SwitchPromptState
import de.crysxd.pocketknife.feature.project.ToastState
import de.crysxd.pocketknife.profiles.FilamentColors
import de.crysxd.pocketknife.profiles.ProfileRef
import de.crysxd.pocketknife.profiles.firstValue
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.library.PresetTable
import de.crysxd.pocketknife.profiles.library.ValueSerializer
import de.crysxd.pocketknife.profiles.shortProfileName
import de.crysxd.pocketknife.profiles.shortUserProfileName
import de.crysxd.pocketknife.profiles.store.DeletedProfile
import de.crysxd.pocketknife.profiles.store.FilamentRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.ProfileSummary
import de.crysxd.pocketknife.settings.editor.ApplyChanges
import de.crysxd.pocketknife.settings.editor.ChangeKind
import de.crysxd.pocketknife.settings.editor.ChangeList
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import de.crysxd.pocketknife.settings.filament.FilamentEditSession
import de.crysxd.pocketknife.settings.filament.FilamentSchema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlin.time.TimeSource

/**
 * Filament list, row menu and the filament editor host. The project editor owns one,
 * tells it the project's printer and filament ([setPrinter], [setSelected]) and forwards [FilamentEvent]s; Swift reaches the filament
 * repository only through this class (plain functions + [state]).
 *
 * The sheet lists the user's filaments (plus the project's filament while it is a library preset that was not added). The library is
 * reached through the add flow ("+"): the shared catalog list (feature/catalog) of the library filaments compatible with the printer,
 * built from the build time summary columns (name, vendor, type, nozzle temperature), and a Custom section with one entry per material
 * type. The bed temperature of the printer's plate of a library row of the sheet is resolved in the background (few rows) and cached.
 */
class FilamentsViewModel internal constructor(
    private val repository: FilamentRepository,
    private val printers: PrinterRepository,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val log: (String) -> Unit = { Napier.i(tag = "FilamentsViewModel", message = it) },
    private val currency: String = platformCurrencySymbol(),
    private val undoMillis: Long = UNDO_MILLIS,
    /** The list is on screen; bed temperatures are only resolved while it is (see [setVisible]). */
    startVisible: Boolean = true,
) : ViewModel() {
    /** Set by the owner; called on the main scope. */
    internal var onEvent: suspend (FilamentEvent) -> Boolean = { true }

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
        /** Display name: without the "@printer" suffix unless that would make two rows of a vendor look the same. */
        var name: String,
        val fullName: String,
        val vendor: String,
        val type: String,
        val colour: Long,
        val nozzle: String,
        /** User entries: from their values. Library entries: from the lazy cache. */
        val bed: String?,
        val search: String,
        /** The project's filament that is gone and runs on its snapshot ("Project only" row). */
        val projectOnly: Boolean = false,
    ) {
        /** The `lib:` ref this row stands for (also when a user profile replaces the preset). */
        val presetRef: String? = libRef?.let { ProfileRef.formatPreset(it) }
        val custom: Boolean get() = user?.isCustom == true
    }

    private sealed interface Confirm {
        val id: String

        data class Reset(override val id: String) : Confirm
    }

    /** AC9: the row the user tapped while the project's filament has changes (and whether the editor opens on it afterwards, AC6). */
    /** [discard] = the menu's "Discard changes" (project-changes AC8): the same sheet with the changes, answered Discard or Cancel only. */
    private class PendingSwitch(val id: String, val editAfter: Boolean, val groups: List<ChangeGroup> = emptyList(), val discard: Boolean = false)

    private data class AddFlow(val nav: CatalogNav = CatalogNav(), val creating: Boolean = false)

    private data class Internal(
        val loaded: Boolean = false,
        val entries: List<Entry> = emptyList(),
        val plateId: String = FilamentSchema.DEFAULT_PLATE,
        val bedCache: Map<Pair<String, LibraryRef>, String> = emptyMap(),
        val selectedId: String? = null,
        /** Compatible library filaments (add flow), sorted by vendor then name. */
        val catalog: List<Entry> = emptyList(),
        /** One Custom entry per material type. */
        val customTypes: List<Entry> = emptyList(),
        val table: PresetTable? = null,
        val add: AddFlow? = null,
        val resolving: Boolean = false,
        val confirm: Confirm? = null,
        val toast: ToastState? = null,
        val editor: SettingsEditor? = null,
        val creating: Boolean = false,
        /** The project's changes to the active slot's filament (owner pushes them, [setChanges]). */
        val changes: Map<String, String> = emptyMap(),
        val switchPending: PendingSwitch? = null,
        /** The project's filament while it only lives in the project (owner pushes it, [setProjectOnly]). */
        val projectOnly: ProjectOnly? = null,
        /** AC1b: the search field is open; its text ("" = every row); the material type chip (null = All). */
        val searchOpen: Boolean = false,
        val query: String = "",
        val typeChip: String? = null,
        /** Multi-color: the project's slots (editor pushes them, [setSlots]); null = no project. */
        val slots: FilamentSlots? = null,
        /** AC2: "Add color" was tapped, the next pick fills a new slot. */
        val newSlotPending: Boolean = false,
        /** The slot whose colour menu is open (the active row's colour button). */
        val menuSlot: Int? = null,
        /** Slot whose Remove waits for a replacement (the picker is open). */
        val removeSlot: Int? = null,
        /** Multi color settings tab selected (AC46); only counts while there are several slots. */
        val settingsSelected: Boolean = false,
        /** What the editor says about the tower and the flushing volumes ([setMultiColor]). */
        val multiColor: MultiColorData? = null,
        /** Flushing: the nozzle whose matrix is shown (0-based), the cell being edited (from, to, typed text). */
        val flushNozzle: Int = 0,
        val flushEdit: FlushEditDraft? = null,
        /** The "Flushing volumes" sheet is open (only with Auto off). */
        val flushSheetOpen: Boolean = false,
    )

    private data class FlushEditDraft(val from: Int, val to: Int, val text: String)

    private var internal = Internal()
    private val mutableState = MutableStateFlow(render(internal))
    val state: StateFlow<FilamentsState> = mutableState

    private val printerId = MutableStateFlow<String?>(null)
    private val projectPlate = MutableStateFlow<String?>(null)
    private var toastCounter = 0
    private var pendingUndo: DeletedProfile? = null

    /** The toast on screen is the slot removal's (its Undo restores the slot, not a deleted profile). */
    private var slotUndo = false

    /**
     * The deleted profile was the project's and the project moved to this fallback: Undo makes the restored profile the project's again,
     * but only while the project still sits on the fallback (a pick in the meantime clears it).
     */
    private var undoFallbackId: String? = null
    private var resolveJob: Job? = null
    private var opening = false
    private var visible = startVisible

    /** The Filaments sheet is shown / hidden: the lazy bed temperature resolve (the expensive part) runs only while it is shown; results stay cached. */
    fun setVisible(shown: Boolean) {
        if (visible == shown) return
        visible = shown
        if (shown) restartResolve() else resolveJob?.cancel().also {
            // AC2: an empty new slot is dropped when the tab closes.
            update { it.copy(resolving = false, searchOpen = false, query = "", typeChip = null, newSlotPending = false, menuSlot = null, removeSlot = null) }
        }
    }

    // ---- multi-color slots (multi-color spec AC1-AC7) ---------------------------------------------------------------

    /** The project's slots; the owner calls it whenever they change. */
    fun setSlots(value: FilamentSlots?) {
        if (internal.slots == value) return
        update { s ->
            val count = value?.slots?.size ?: 0
            s.copy(
                slots = value,
                newSlotPending = s.newSlotPending && value != null && count < value.maxSlots && s.slots?.slots?.size == count,
                menuSlot = s.menuSlot?.takeIf { it < count },
                removeSlot = s.removeSlot?.takeIf { it < count && s.slots?.slots?.size == count },
                settingsSelected = s.settingsSelected && count > 1,
                flushEdit = s.flushEdit?.takeIf { s.slots?.slots?.size == count },
                flushSheetOpen = s.flushSheetOpen && s.slots?.slots?.size == count,
            )
        }
    }

    // ---- multi color settings tab (multi-color spec AC46 to AC52) ----------------------------------------------------

    /** Tower and flushing data for the settings tab; the editor calls it whenever they change. */
    fun setMultiColor(value: MultiColorData?) {
        if (internal.multiColor == value) return
        update { it.copy(multiColor = value, flushSheetOpen = it.flushSheetOpen && value?.flush?.isAuto != true) }
    }

    /** The "Multi color settings" tab: its content replaces the slot's list (a pending empty slot is dropped). */
    fun onSettingsTabTapped() {
        Napier.i(tag = TAG, message = "onSettingsTabTapped")
        if ((internal.slots?.slots?.size ?: 0) < 2) return
        update { it.copy(settingsSelected = true, newSlotPending = false, menuSlot = null, removeSlot = null, flushEdit = null, flushSheetOpen = false) }
    }

    fun onSettingsTowerSwitchToggled() {
        Napier.i(tag = TAG, message = "onSettingsTowerSwitchToggled")
        scope.launch { onEvent(FilamentEvent.TowerSwitch) }
    }

    fun onSettingsTowerWallTypeSelected(id: String) {
        Napier.i(tag = TAG, message = "onSettingsTowerWallTypeSelected(id=$id)")
        scope.launch { onEvent(FilamentEvent.TowerWallType(id)) }
    }

    fun onSettingsTowerWidthStepped(direction: Int) {
        Napier.i(tag = TAG, message = "onSettingsTowerWidthStepped(direction=$direction)")
        scope.launch { onEvent(FilamentEvent.TowerWidth(direction)) }
    }

    fun onSettingsTowerBrimStepped(direction: Int) {
        Napier.i(tag = TAG, message = "onSettingsTowerBrimStepped(direction=$direction)")
        scope.launch { onEvent(FilamentEvent.TowerBrim(direction)) }
    }

    /** "All prime tower settings": the print settings page with the tower keys (the sheet closes behind it). */
    fun onSettingsTowerAllSettingsClicked() {
        Napier.i(tag = TAG, message = "onSettingsTowerAllSettingsClicked")
        scope.launch { onEvent(FilamentEvent.TowerAllSettings) }
    }

    /** "Auto from colors": on = the engine's colour based matrix again (edits are dropped), off = the current values stay as they are. */
    fun onFlushAutoChanged(on: Boolean) {
        Napier.i(tag = TAG, message = "onFlushAutoChanged(on=$on)")
        if (on) update { it.copy(flushSheetOpen = false, flushEdit = null) }
        scope.launch { onEvent(FilamentEvent.FlushAuto(on)) }
    }

    /** The "Flushing volumes" row: opens the matrix sheet (only offered with Auto off). */
    fun onFlushTableClicked() {
        Napier.i(tag = TAG, message = "onFlushTableClicked")
        val flush = internal.multiColor?.flush ?: return
        if (flush.isAuto || !settingsShown(internal)) return
        update { it.copy(flushSheetOpen = true, flushEdit = null) }
    }

    /** Done / swipe down in the matrix sheet. */
    fun onFlushTableDismissed() {
        Napier.i(tag = TAG, message = "onFlushTableDismissed")
        update { it.copy(flushSheetOpen = false, flushEdit = null) }
    }

    /** "Reset to auto" in the matrix sheet: Auto on (edits dropped) and the sheet closes. */
    fun onFlushResetClicked() {
        Napier.i(tag = TAG, message = "onFlushResetClicked")
        onFlushAutoChanged(on = true)
    }

    /** Multiplier stepper of the shown nozzle ([direction] +1 / -1, 0.1 steps, 0 to 3 like Orca). */
    fun onFlushMultiplierStepped(direction: Int) {
        Napier.i(tag = TAG, message = "onFlushMultiplierStepped(direction=$direction)")
        val data = internal.multiColor?.flush ?: return
        val nozzle = internal.flushNozzle.coerceIn(0, (data.nozzles - 1).coerceAtLeast(0))
        val current = data.multiplier.getOrElse(nozzle) { 1.0 }
        val next = (kotlin.math.round((current + direction * MULTIPLIER_STEP) * 10) / 10.0).coerceIn(MULTIPLIER_MIN, MULTIPLIER_MAX)
        if (next == current) return
        scope.launch { onEvent(FilamentEvent.FlushMultiplier(nozzle = nozzle, value = next)) }
    }

    fun onFlushNozzlePicked(index: Int) {
        Napier.i(tag = TAG, message = "onFlushNozzlePicked(index=$index)")
        val nozzles = internal.multiColor?.flush?.nozzles ?: return
        if (index !in 0 until nozzles) return
        update { it.copy(flushNozzle = index, flushEdit = null) }
    }

    /** A value of the matrix: opens its number field (the diagonal has none). */
    fun onFlushCellTapped(from: Int, to: Int) {
        Napier.i(tag = TAG, message = "onFlushCellTapped")
        val data = internal.multiColor?.flush ?: return
        val n = data.n
        if (from == to || from !in 0 until n || to !in 0 until n || data.matrix.size != n * n * data.nozzles) return
        val nozzle = internal.flushNozzle.coerceIn(0, data.nozzles - 1)
        val shown = FlushSettings.display(data.matrix[nozzle * n * n + from * n + to], data.multiplier.getOrElse(nozzle) { 1.0 })
        update { it.copy(flushEdit = FlushEditDraft(from = from, to = to, text = shown.toString())) }
    }

    fun onFlushEditChanged(text: String) {
        Napier.i(tag = TAG, message = "onFlushEditChanged")
        val edit = internal.flushEdit ?: return
        update { it.copy(flushEdit = edit.copy(text = text.filter { c -> c.isDigit() }.take(6))) }
    }

    /** Save: the value goes into the project's matrix and Auto turns off (AC49). */
    fun onFlushEditSaved() {
        Napier.i(tag = TAG, message = "onFlushEditSaved")
        val edit = internal.flushEdit ?: return
        val data = internal.multiColor?.flush ?: return
        val nozzle = internal.flushNozzle.coerceIn(0, data.nozzles - 1)
        val value = edit.text.toDoubleOrNull()?.takeIf { it in 0.0..data.maxVolume } ?: return
        val raw = FlushSettings.raw(display = value, multiplier = data.multiplier.getOrElse(nozzle) { 1.0 })
        update { it.copy(flushEdit = null) }
        scope.launch { onEvent(FilamentEvent.FlushCell(nozzle = nozzle, from = edit.from, to = edit.to, raw = raw)) }
    }

    fun onFlushEditCancelled() {
        Napier.i(tag = TAG, message = "onFlushEditCancelled")
        update { it.copy(flushEdit = null) }
    }

    /** A tab: another slot becomes the active one (and drops a pending new slot). Tapping the active tab does nothing (no tab menu). */
    fun onSlotPillTapped(index: Int) {
        Napier.i(tag = TAG, message = "onSlotPillTapped(index=$index)")
        val slots = internal.slots ?: return
        if (index !in slots.slots.indices) return
        if (index == slots.active && !internal.newSlotPending && !internal.settingsSelected) return
        update { it.copy(newSlotPending = false, settingsSelected = false, flushEdit = null, flushSheetOpen = false) }
        scope.launch { onEvent(FilamentEvent.SlotSelected(index)) }
    }

    /** "Add color" (Pro): the next pick from the list fills a new slot. */
    fun onAddSlotClicked() {
        Napier.i(tag = TAG, message = "onAddSlotClicked")
        val slots = internal.slots ?: return
        if (!slots.canAdd || slots.fixed) return
        val open = { update { it.copy(newSlotPending = true, menuSlot = null, settingsSelected = false, flushEdit = null, flushSheetOpen = false) } }
        pro?.gate?.request(feature = de.crysxd.pocketknife.feature.pro.ProFeature.MultiColor, onGranted = open) ?: open()
    }

    /** A colour of the open menu: the display colour of that slot only. */
    fun onSlotColorPicked(argb: Long) {
        Napier.i(tag = TAG, message = "onSlotColorPicked")
        val index = internal.menuSlot ?: return
        update { it.copy(menuSlot = null) }
        scope.launch { onEvent(FilamentEvent.SlotColor(index = index, argb = argb)) }
    }

    /** "Use filament color" of the open menu: the slot shows its filament's colour again. */
    fun onSlotColorReset() {
        Napier.i(tag = TAG, message = "onSlotColorReset")
        val index = internal.menuSlot ?: return
        update { it.copy(menuSlot = null) }
        scope.launch { onEvent(FilamentEvent.SlotColorReset(index = index)) }
    }

    fun onSlotMenuDismissed() {
        Napier.i(tag = TAG, message = "onSlotMenuDismissed")
        update { it.copy(menuSlot = null) }
    }

    /** The active row's colour button: a menu with the colours (and "Use filament color" while the slot has its own). */
    fun onActiveSlotColorClicked() {
        Napier.i(tag = TAG, message = "onActiveSlotColorClicked")
        val slots = internal.slots ?: return
        if (internal.newSlotPending) return
        update { it.copy(menuSlot = slots.active) }
    }

    fun onActiveSlotMoved(delta: Int) {
        Napier.i(tag = TAG, message = "onActiveSlotMoved(delta=$delta)")
        val slots = internal.slots ?: return
        if (internal.newSlotPending) return
        moveSlot(index = slots.active, delta = delta)
    }

    fun onActiveSlotRemoveClicked() {
        Napier.i(tag = TAG, message = "onActiveSlotRemoveClicked")
        val slots = internal.slots ?: return
        if (internal.newSlotPending) {
            // An empty new slot has nothing to move: it goes away at once and the previously active slot is shown again.
            update { it.copy(newSlotPending = false) }
            return
        }
        val slot = slots.slots.getOrNull(slots.active) ?: return
        if (slots.fixed || slots.slots.size < 2) return
        if (slot.used) {
            // AC6: a used slot asks where its parts go.
            update { it.copy(removeSlot = slots.active, menuSlot = null) }
        } else {
            removeSlotNow(index = slots.active, replacement = null)
        }
    }

    /** AC6: [replacement] (0-based slot) takes over what printed with the slot being removed. */
    fun onSlotRemoveReplacementPicked(replacement: Int) {
        Napier.i(tag = TAG, message = "onSlotRemoveReplacementPicked(replacement=$replacement)")
        val index = internal.removeSlot ?: return
        update { it.copy(removeSlot = null) }
        val count = internal.slots?.slots?.size ?: return
        if (replacement == index || replacement !in 0 until count) return
        removeSlotNow(index = index, replacement = replacement)
    }

    /** AC6: the picker was dismissed (Cancel, tap outside): nothing is removed. */
    fun onSlotRemovePickerDismissed() {
        Napier.i(tag = TAG, message = "onSlotRemovePickerDismissed")
        update { it.copy(removeSlot = null) }
    }

    private fun moveSlot(index: Int, delta: Int) {
        val slots = internal.slots ?: return
        if (slots.fixed || index + delta !in slots.slots.indices) return
        scope.launch { onEvent(FilamentEvent.SlotMoved(index = index, delta = delta)) }
    }

    /** AC6: removes the slot at once (no confirmation); the toast offers Undo ([onUndoDelete] routes it to [FilamentEvent.SlotRemoveUndone]). */
    private fun removeSlotNow(index: Int, replacement: Int?) {
        val slots = internal.slots ?: return
        if (slots.fixed || slots.slots.size < 2 || index !in slots.slots.indices) return
        scope.launch {
            if (onEvent(FilamentEvent.SlotRemoved(index = index, replacement = replacement ?: 0))) {
                showToast(
                    if (replacement == null) Strings.MultiColor.toastRemovedUnused(index + 1) else Strings.MultiColor.toastRemoved(n = index + 1, replacement = replacement + 1),
                    undo = true,
                )
                slotUndo = true
            }
        }
    }

    /** AC1b: the search button next to "+" opens the field; tapping it again closes it and clears the text. */
    fun onSearchClicked() {
        Napier.i(tag = TAG, message = "onSearchClicked")
        update { it.copy(searchOpen = !it.searchOpen, query = "") }
    }

    /** AC1b: filters the sheet's rows (every word in name, vendor or type); cleared when the sheet closes. */
    fun onSheetSearchChanged(query: String) = update { it.copy(query = query) }

    /** AC1b: material type chip ("" = All); cleared when the sheet closes. */
    fun onTypeChipPicked(id: String) {
        Napier.i(tag = TAG, message = "onTypeChipPicked(id=$id)")
        update { it.copy(typeChip = id.ifEmpty { null }) }
    }

    /** The printer the project uses; the list shows the filaments compatible with it (null = the active printer). */
    fun setPrinter(id: String?) {
        printerId.value = id
    }

    /** The project's plate type (nozzle-and-plate AC16): bed temperatures follow it, else the printer's default plate; null = none. */
    fun setPlate(plate: String?) {
        projectPlate.value = plate
    }

    /** The project's filament (`lib:` ref or user profile id); null = the last used filament (no project). */
    fun setSelected(id: String?) {
        update { it.copy(selectedId = id) }
        restartResolve()
    }

    /** The project's filament runs on its snapshot because the saved filament is gone (null = it does not): the list shows a "Project only" row for it. */
    fun setProjectOnly(value: ProjectOnly?) {
        if (internal.projectOnly == value) return
        update { it.copy(projectOnly = value) }
        restartResolve()
    }

    // ---- list intents ----------------------------------------------------------------------------

    /** The project's changes to the active slot's filament; the owner calls it whenever they change. */
    fun setChanges(values: Map<String, String>) = update { it.copy(changes = values) }

    /** AC3: the filament becomes the project's (and the last used) one; the sheet stays open. Changes ask first (project-changes AC9). */
    fun onFilamentPicked(id: String) {
        Napier.i(tag = TAG, message = "onFilamentPicked(id=$id)")
        pick(id = id, editAfter = false)
    }

    private fun pick(id: String, editAfter: Boolean) {
        val entry = findEntry(id) ?: return
        // The project already runs on it: nothing to switch (it is no stored profile, `markUsed` would fail).
        if (entry.projectOnly) return
        undoFallbackId = null
        if (internal.newSlotPending) {
            // AC2: the pick fills the new slot (project changes stay with slot 1, no switch prompt).
            update { it.copy(newSlotPending = false) }
            scope.launch {
                repository.markUsed(id).onFailure { fail(it) }
                // No toast when a slot gets its filament: the tab shows it.
                onEvent(FilamentEvent.SlotAdded(id))
            }
            return
        }
        if (internal.changes.isNotEmpty() && !isSelected(entry, internal)) {
            scope.launch { val pending = pendingOf(id = id, editAfter = editAfter); update { it.copy(switchPending = pending) } }
            return
        }
        scope.launch { switchTo(id = id, carry = Carry.Discard, editAfter = editAfter) }
    }

    private suspend fun switchTo(id: String, carry: Carry, editAfter: Boolean) {
        update { it.copy(selectedId = id) }
        repository.markUsed(id).onFailure { fail(it) }
        // No toast for a changed slot filament: the row check and the tab already show it.
        onEvent(FilamentEvent.Selected(id = id, carry = carry))
        if (editAfter) findEntry(id)?.let { startEdit(it) }
    }

    /** AC9: Transfer / Discard / Save first / Cancel of "Unsaved changes to <name>". */
    fun onSwitchPromptPicked(action: SwitchAction) {
        Napier.i(tag = TAG, message = "onSwitchPromptPicked(action=$action)")
        val pending = internal.switchPending ?: return
        update { it.copy(switchPending = null) }
        if (pending.discard) {
            if (action == SwitchAction.Discard) scope.launch { onEvent(FilamentEvent.Edited(id = pending.id, replacesRef = null, update = ChangesUpdate.Clear)) }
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

    fun onAddClicked() {
        Napier.i(tag = TAG, message = "onAddClicked")
        if (internal.add != null || internal.editor != null || opening) return
        update { it.copy(add = AddFlow()) }
    }

    /** Search: matches every word in name, vendor and type; back to the top. */
    fun onSearchChanged(query: String) = updateAdd { it.copy(nav = it.nav.search(query)) }

    /** A chip was tapped: select it and jump to the vendor's first row ([vendorId] empty = "All" = top). The UI scrolls, then calls [onAddScrolled]. */
    fun onVendorPicked(vendorId: String) {
        Napier.i(tag = TAG, message = "onVendorPicked(vendorId=$vendorId)")
        updateAdd { flow -> flow.copy(nav = flow.nav.pickVendor(vendorId, addGroups(internal, flow))) }
    }

    /** The UI finished the jump named by `CatalogAddState.scrollToRowId`. */
    fun onAddScrolled() = updateAdd { it.copy(nav = it.nav.scrolled()) }

    /** Scroll report: ids of the rows at the top of the list; the topmost decides which chip is selected. Ignored while a jump is pending. */
    fun onRowsInView(rowIds: List<String>) {
        val flow = internal.add ?: return
        val next = flow.nav.inView(rowIds, addGroups(internal, flow))
        if (next != flow.nav) updateAdd { it.copy(nav = next) }
    }

    /** The top "Custom" row: one custom type is picked directly, several open the Custom sheet ([onCustomPickerDismissed] closes it). */
    fun onCustomClicked() {
        Napier.i(tag = TAG, message = "onCustomClicked")
        val flow = internal.add ?: return
        if (flow.creating) return
        val options = customOptions(internal)
        when {
            options.size == 1 -> onAddRowPicked(options.single().id)
            options.size > 1 -> updateAdd { it.copy(nav = it.nav.openCustomPicker()) }
        }
    }

    fun onCustomPickerDismissed() {
        Napier.i(tag = TAG, message = "onCustomPickerDismissed")
        updateAdd { it.copy(nav = it.nav.closeCustomPicker()) }
    }

    private fun customOptions(s: Internal) = s.customTypes.map { e ->
        AddModelRow(id = e.id, title = e.name, subtitle = Strings.Filaments.customSubtitle(type = e.type, nozzle = e.nozzle))
    }

    /** A row of the add list was tapped: a library filament is added, a Custom entry creates a custom filament and opens the editor. */
    fun onAddRowPicked(rowId: String) {
        Napier.i(tag = TAG, message = "onAddRowPicked(rowId=$rowId)")
        updateAdd { it.copy(nav = it.nav.closeCustomPicker()) }
        if (rowId.startsWith(CUSTOM_ROW_PREFIX)) onAddCustomTypePicked(rowId.removePrefix(CUSTOM_ROW_PREFIX)) else onAddFilamentPicked(rowId)
    }

    /** Adds the library filament to the user's list and makes it the project's filament (like adding a printer); the flow closes. */
    fun onAddFilamentPicked(rowId: String) {
        Napier.i(tag = TAG, message = "onAddFilamentPicked(rowId=$rowId)")
        val flow = internal.add ?: return
        if (flow.creating) return
        val ref = internal.catalog.firstOrNull { it.id == rowId }?.libRef ?: return
        update { it.copy(add = flow.copy(creating = true)) }
        scope.launch {
            repository.createFromLibrary(ref).fold(
                onSuccess = { created ->
                    update { it.copy(add = null) }
                    selectNew(created.id)
                    showToast(Strings.Filaments.added(shortUserProfileName(created.name, created.base)), undo = false)
                },
                onFailure = {
                    update { s -> s.copy(add = s.add?.copy(creating = false)) }
                    fail(it)
                },
            )
        }
    }

    /** A Custom entry: a custom filament with the default values of [type] ("My PETG"); the flow closes and the editor opens on it ("Create"). */
    fun onAddCustomTypePicked(type: String) {
        Napier.i(tag = TAG, message = "onAddCustomTypePicked(type=$type)")
        val flow = internal.add ?: return
        if (flow.creating || internal.editor != null || opening) return
        if (internal.customTypes.none { it.type == type }) return
        opening = true // before the launch: a second tap must not create a second profile
        update { it.copy(add = flow.copy(creating = true)) }
        scope.launch {
            repository.createCustomOfType(type).fold(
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
        Napier.i(tag = TAG, message = "Filament selected for the project: $id")
        repository.markUsed(id).onFailure { fail(it); return }
        if (internal.newSlotPending) {
            // AC2: a filament added through "+" fills the new slot as well.
            update { it.copy(newSlotPending = false) }
            onEvent(FilamentEvent.SlotAdded(id))
            return
        }
        update { it.copy(selectedId = id) }
        onEvent(FilamentEvent.Selected(id = id, keepSheet = true))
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

    /** AC10: opens the editor on the project's filament; another row becomes the project's filament first (project-changes AC6, AC9). */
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

    /** The editor on the project's filament: starts at the saved profile + the project's changes, Done hands the changes to the project. */
    private fun startEdit(entry: Entry) {
        if (internal.editor != null || opening) return
        opening = true
        scope.launch {
            val slots = internal.slots
            val slotIndex = slots?.active ?: 0
            val changes = internal.changes
            // The editor shows the slot's own colour, not the one of the filament behind it.
            val ownColor = slots?.slots?.getOrNull(slotIndex)?.takeIf { it.color != (FilamentColors.explicit(changes) ?: it.filamentColor) }?.color
            val shown = if (ownColor != null) changes + (COLOUR_KEY to FilamentColors.hex(ownColor)) else changes
            val apply: ApplyChanges = { values ->
                val picked = FilamentColors.explicit(values)
                val recolored = slots != null && picked != FilamentColors.explicit(shown)
                // The slot's own colour is no project change.
                val stored = if (recolored && slotIndex == 0) values else values - COLOUR_KEY + changes.filterKeys { it == COLOUR_KEY }
                onEvent(
                    FilamentEvent.Edited(
                        id = entry.id,
                        replacesRef = null,
                        update = ChangesUpdate.Set(if (slots == null) values else stored),
                        slotColor = if (recolored) SlotColorEdit(index = slotIndex, argb = picked) else null,
                    ),
                )
            }
            val session = try {
                val user = entry.user
                val ref = entry.libRef
                val only = internal.projectOnly.takeIf { entry.projectOnly }
                when {
                    only != null -> FilamentEditSession.openSnapshot(
                        repository = repository,
                        name = entry.name,
                        values = only.values,
                        activePlate = plateName(),
                        currency = currency,
                        projectChanges = shown,
                        apply = apply,
                    )
                    user != null -> FilamentEditSession.open(
                        repository = repository,
                        summary = user,
                        activePlate = plateName(),
                        currency = currency,
                        projectChanges = shown,
                        apply = apply,
                    )
                    ref != null -> FilamentEditSession.openLibrary(
                        repository = repository,
                        ref = ref,
                        activePlate = plateName(),
                        currency = currency,
                        projectChanges = shown,
                        apply = apply,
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
            update { it.copy(editor = editor, creating = false) }
            editor.state.first { it.closed }
            update { it.copy(editor = null, creating = false) }
        }
    }

    /** A row menu item was picked (the items are `FilamentRow.menuItems`). */
    fun onMenuActionPicked(id: String, action: FilamentMenuAction) {
        Napier.i(tag = TAG, message = "onMenuActionPicked(id=$id, action=$action)")
        val entry = findEntry(id) ?: return
        if (entry.projectOnly) {
            when (action) {
                FilamentMenuAction.Save -> scope.launch { saveProjectOnly(entry) }
                FilamentMenuAction.DiscardChanges -> if (modified(entry)) scope.launch { val pending = discardPendingOf(id); update { it.copy(switchPending = pending) } }
                else -> Unit
            }
            return
        }
        when (action) {
            FilamentMenuAction.Duplicate -> duplicate(entry)
            FilamentMenuAction.ResetToLibrary -> {
                val user = entry.user ?: return
                if (!user.isCustom && user.overrideCount > 0) update { it.copy(confirm = Confirm.Reset(id)) }
            }
            FilamentMenuAction.Delete -> if (entry.user != null) delete(entry)
            FilamentMenuAction.Save -> if (modified(entry)) scope.launch { saveChanges(entry) }
            FilamentMenuAction.SaveAsNew -> if (modified(entry)) scope.launch { saveAsNew(entry) }
            FilamentMenuAction.DiscardChanges -> if (modified(entry)) scope.launch { val pending = discardPendingOf(id); update { it.copy(switchPending = pending) } }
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
                        showToast(Strings.Filaments.RESET_DONE, undo = false)
                        // AC11: the project's changes of this filament go with it.
                        onEvent(FilamentEvent.Edited(id = confirm.id, replacesRef = null, update = ChangesUpdate.Clear))
                    },
                    onFailure = { fail(it) },
                )
            }
        }
    }

    /** AC5: brings the deleted filament back at its old position; only while the toast is up. */
    fun onUndoDelete() {
        Napier.i(tag = TAG, message = "onUndoDelete")
        if (slotUndo) {
            slotUndo = false
            update { it.copy(toast = null) }
            scope.launch { onEvent(FilamentEvent.SlotRemoveUndone) }
            return
        }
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
        slotUndo = false
        update { it.copy(toast = null) }
    }

    // ---- actions ---------------------------------------------------------------------------------

    private fun modified(entry: Entry) = isSelected(entry, internal) && internal.changes.isNotEmpty()

    /**
     * AC8 Save: writes the project's changes into the filament and clears them here. A library filament that was not added is added with
     * the changes and the project switches to it. True when it went through.
     */
    private suspend fun saveChanges(entry: Entry): Boolean {
        Napier.i(tag = TAG, message = "Saving project changes into filament ${entry.id}")
        // "Save first" on a project only filament: it becomes a profile with the changes in it, the switch to the tapped row follows.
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
        onEvent(FilamentEvent.Edited(id = target.id, replacesRef = if (user == null) entry.presetRef else null, update = ChangesUpdate.Clear))
        return true
    }

    /** The profile of a "Project only" filament: a custom filament from the snapshot (plus the project's changes with [withChanges]), named like the project's one. */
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

    /** "Project only" Save: the snapshot becomes a filament and the project moves to it, its changes stay on top (project-changes AC17). */
    private suspend fun saveProjectOnly(entry: Entry) {
        Napier.i(tag = TAG, message = "Saving project-only filament as a profile (${entry.id})")
        val created = createFromProjectOnly(entry, withChanges = false) ?: return
        repository.markUsed(created.id).onFailure { fail(it) }
        update { it.copy(selectedId = created.id, projectOnly = null) }
        onEvent(FilamentEvent.ProjectOnlySaved(oldId = entry.id, id = created.id))
    }

    /** AC8 Save as new…: a custom copy "<name> copy" with profile + changes; the project switches to it and its changes are cleared. */
    private suspend fun saveAsNew(entry: Entry) {
        Napier.i(tag = TAG, message = "Saving project changes as a new filament (from ${entry.id})")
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
        onEvent(FilamentEvent.Selected(id = created.id, carry = Carry.Discard))
    }

    private fun duplicate(entry: Entry) {
        scope.launch {
            val created = entry.user?.let { repository.duplicateAsCustom(it.id) } ?: entry.libRef?.let { repository.duplicatePresetAsCustom(it) } ?: return@launch
            created.fold(
                onSuccess = { showToast(Strings.Filaments.DUPLICATED, undo = false) },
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
                        // AC6: Generic PLA is always there and compatible with every printer.
                        val seed = ProfileRef.formatPreset(Library.SEED_FILAMENT)
                        repository.markUsed(seed)
                        update { it.copy(selectedId = seed) }
                    }
                    pendingUndo = deleted
                    undoFallbackId = if (wasSelected) internal.selectedId else null
                    showToast(Strings.Filaments.deleted(user.name), undo = true)
                    onEvent(FilamentEvent.Deleted(user.id))
                },
                onFailure = { fail(it) },
            )
        }
    }

    /** The editor on a just created custom filament ("Create", project-changes AC7): it stores the filament, which then becomes the project's. */
    private suspend fun openCreateEditor(summary: ProfileSummary) {
        // `opening` is already set by the intent (before the profile was created); cleared here in every case.
        val session = try {
            FilamentEditSession.open(repository = repository, summary = summary, activePlate = plateName(), currency = currency, creating = true)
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
        update { it.copy(editor = editor, creating = true) }
        scope.launch {
            editor.state.first { it.closed }
            val saved = session.saved
            update { it.copy(editor = null, creating = false) }
            if (saved) {
                // A just created custom filament becomes the project's filament, like a just added printer.
                selectNew(summary.id)
                val name = repository.profiles.value.firstOrNull { it.id == summary.id }?.name ?: summary.name
                showToast(Strings.Filaments.added(name), undo = false)
            } else {
                // Cancel on a just created filament leaves nothing behind.
                repository.delete(summary.id).onFailure { Napier.w(tag = TAG, message = "Deleting profile after undo window failed", throwable = it) }
            }
        }
    }

    private fun fail(error: Throwable) {
        if (error is CancellationException) throw error
        Napier.w(tag = TAG, message = "Operation failed", throwable = error)
        showToast(Strings.Filaments.FAILED, undo = false)
    }

    private fun showToast(message: String, undo: Boolean) {
        val id = ++toastCounter
        slotUndo = false
        if (!undo) pendingUndo = null
        update { it.copy(toast = ToastState(message = message, actionLabel = Strings.Filaments.UNDO.takeIf { undo }, id = id)) }
        if (undo) {
            scope.launch {
                delay(undoMillis)
                if (internal.toast?.id == id) onToastDismissed()
            }
        }
    }

    // ---- list building ---------------------------------------------------------------------------

    private fun plateName(): String? = projectPlate.value ?: effectivePrinterId()?.let { id -> printers.profiles.value.firstOrNull { it.id == id }?.defaultPlate }

    /** The project's printer; the active printer when there is none, or when the project's printer is gone ("Project only": no library to check against). */
    private fun effectivePrinterId(): String? = printerId.value?.takeIf { id -> printers.profiles.value.any { it.id == id } } ?: printers.activeId.value

    /** User profiles that are custom or based on a compatible preset (sheet), and the compatible library filaments + Custom types (add flow). */
    private suspend fun rebuild() {
        val printer = effectivePrinterId()
        val plate = FilamentSchema.plateOf(plateName())
        val table = repository.presetTable().getOrNull()
        val compat = printer?.let { repository.compatibleLibraryRefs(it).getOrNull() }.orEmpty()
        val compatSet = compat.toSet()
        // Custom profiles are checked against their own compatible_printers / condition.
        val customOk = printer?.let { repository.compatibleCustomIds(it).getOrNull() }
        val entries = ArrayList<Entry>()
        for (user in repository.profiles.value) {
            if (user.base != null && !user.missingFromLibrary && user.base !in compatSet) continue
            if (user.base == null && customOk != null && user.id !in customOk) continue
            entries += userEntry(user = user, table = table, plateKey = plate.otherKey)
        }
        val catalog = compat.map { libraryEntry(ref = it, table = table) }.toMutableList()
        // Orca has several presets that differ only in the part after " @" ("Bambu PLA Basic @BBL P2S" and "... @System"): keep the suffix for those.
        catalog.groupBy { it.vendor to it.name.lowercase() }.values.filter { it.size > 1 }.flatten().forEach { it.name = it.fullName }
        catalog.sortWith(compareBy({ it.vendor.lowercase() }, { it.name.lowercase() }, { it.name }))
        val customTypes = repository.customTypes().map { custom ->
            Entry(
                id = CUSTOM_ROW_PREFIX + custom.type,
                libRef = null,
                user = null,
                name = Strings.Filaments.customName(custom.type),
                fullName = Strings.Filaments.customName(custom.type),
                vendor = CUSTOM_VENDOR,
                type = custom.type,
                colour = colourOf(explicit = null, type = custom.type),
                nozzle = custom.nozzle,
                bed = null,
                search = "custom ${custom.type}".lowercase(),
            )
        }
        update { it.copy(loaded = true, entries = entries, catalog = catalog, customTypes = customTypes, table = table, plateId = plate.id) }
        restartResolve()
    }

    private suspend fun userEntry(user: ProfileSummary, table: PresetTable?, plateKey: String): Entry {
        val values = repository.resolve(user.id).getOrNull()?.values.orEmpty()
        val record = user.base?.let { table?.indexOf(it) }
        fun summary(field: String) = record?.let { table?.summary(it, field) }.orEmpty()
        val type = text(values["filament_type"]) ?: summary("filament_type")
        val vendor = vendorOf(text(values["filament_vendor"]) ?: summary("filament_vendor"))
        val name = if (user.isCustom) user.name else shortUserProfileName(user.name, user.base)
        val nozzle = values["nozzle_temperature"]?.firstValue() ?: summary("nozzle_temperature")
        return Entry(
            id = user.id,
            libRef = user.base,
            user = user,
            name = name,
            fullName = user.name,
            vendor = vendor,
            type = type,
            colour = colourOf(explicit = FilamentColors.explicit(values) ?: explicitSummary(summary("default_filament_colour")), type = type),
            nozzle = nozzle,
            bed = values[plateKey]?.firstValue()?.takeIf { it.isNotEmpty() },
            search = "${user.name} $vendor $type".lowercase(),
        )
    }

    private fun libraryEntry(ref: LibraryRef, table: PresetTable?): Entry {
        val record = table?.indexOf(ref)
        fun summary(field: String) = record?.let { table?.summary(it, field) }.orEmpty()
        val type = summary("filament_type")
        val vendor = vendorOf(summary("filament_vendor"))
        val name = shortProfileName(ref.name)
        return Entry(
            id = ProfileRef.formatPreset(ref),
            libRef = ref,
            user = null,
            name = name,
            fullName = ref.name,
            vendor = vendor,
            type = type,
            colour = colourOf(explicit = explicitSummary(summary("default_filament_colour")), type = type),
            nozzle = summary("nozzle_temperature"),
            bed = null,
            search = "${ref.name} $vendor $type".lowercase(),
        )
    }

    /** First element of an Orca `Strings` value, unescaped (the draft / preset form is the escaped raw). */
    private fun text(raw: String?): String? = raw?.let { ValueSerializer.unescapeStrings(it).firstOrNull() }

    private fun vendorOf(raw: String): String = raw.trim().let { if (it.isEmpty() || it == "(Undefined)") Strings.Filaments.UNKNOWN_VENDOR else it }

    private fun explicitSummary(raw: String): Long? = FilamentColors.explicit(mapOf("default_filament_colour" to raw))

    private fun colourOf(explicit: Long?, type: String): Long = explicit ?: FilamentColors.of(mapOf("filament_type" to type))

    /** The sheet's rows: the user's filaments, plus the project's filament while it is a library preset that was not added (always visible). */
    private fun sheetEntries(s: Internal): List<Entry> {
        if (!s.loaded) return s.entries
        val selected = s.selectedId ?: repository.activeId.value
        val only = s.projectOnly
        // The project's filament is gone: its snapshot is the first row ("Project only").
        if (only != null && only.id == selected) return listOf(projectOnlyEntry(only)) + s.entries
        val ref = selected?.let { ProfileRef.parsePreset(it) }?.takeIf { it.kind == LibraryKind.Filament } ?: return s.entries
        if (s.entries.any { it.id == selected }) return s.entries
        // A user copy of the same preset shows the same short name: the not added row keeps its full name then.
        val library = libraryEntry(ref = ref, table = s.table)
        if (s.entries.any { it.name.equals(library.name, ignoreCase = true) }) library.name = library.fullName
        return s.entries + library
    }

    private fun projectOnlyEntry(only: ProjectOnly): Entry {
        val values = only.values
        val type = text(values["filament_type"]).orEmpty()
        val name = if (ProfileRef.parsePreset(only.id) != null) shortProfileName(only.name) else only.name
        return Entry(
            id = only.id,
            libRef = null,
            user = null,
            name = name,
            fullName = only.name,
            vendor = vendorOf(text(values["filament_vendor"]).orEmpty()),
            type = type,
            colour = colourOf(explicit = FilamentColors.explicit(values), type = type),
            nozzle = values["nozzle_temperature"]?.firstValue().orEmpty(),
            bed = values[FilamentSchema.plateOf(plateName()).otherKey]?.firstValue()?.takeIf { it.isNotEmpty() },
            search = name.lowercase(),
            projectOnly = true,
        )
    }

    private fun findEntry(id: String): Entry? = sheetEntries(internal).firstOrNull { it.id == id }

    // ---- lazy bed temperatures ---------------------------------------------------------------------

    /** Resolves the plate's bed temperature of the sheet's library row (at most the project's filament), in batches; re-emits per batch. */
    private fun restartResolve() {
        resolveJob?.cancel()
        if (!visible) return
        val s = internal
        val order = sheetEntries(s).filter { it.user == null && it.libRef != null && (s.plateId to it.libRef) !in s.bedCache }
        if (order.isEmpty()) {
            if (s.resolving) update { it.copy(resolving = false) }
            return
        }
        if (!s.resolving) update { it.copy(resolving = true) }
        val plate = s.plateId
        val key = FilamentSchema.plateOf(plate).otherKey
        resolveJob = scope.launch {
            val started = timeSource.markNow()
            for (batch in order.chunked(BATCH)) {
                val found = HashMap<Pair<String, LibraryRef>, String>()
                for (entry in batch) {
                    ensureActive()
                    val ref = entry.libRef ?: continue
                    found[plate to ref] = repository.libraryValues(ref).getOrNull()?.get(key)?.firstValue().orEmpty()
                }
                update { it.copy(bedCache = it.bedCache + found) }
                yield()
            }
            update { it.copy(resolving = false) }
            log("PK_TIMING filamentListResolved ${started.elapsedNow().inWholeMilliseconds} (${order.size} rows)")
        }
    }

    // ---- rendering -------------------------------------------------------------------------------

    private fun update(block: (Internal) -> Internal) {
        internal = block(internal)
        mutableState.value = render(internal)
    }

    private fun isSelected(entry: Entry, s: Internal): Boolean {
        val selected = s.selectedId ?: repository.activeId.value ?: return false
        return entry.id == selected
    }

    /** The list pieces both the Filaments tab and the paint workspace's Add slot sheet show (rows, sections, search, type chips, empty state). */
    private class ListPieces(
        val rows: List<FilamentRow>,
        val sections: List<FilamentSection>,
        val typeChips: List<FilamentTypeChip>,
        val search: de.crysxd.pocketknife.feature.sheet.SheetSearchState?,
        val empty: de.crysxd.pocketknife.feature.sheet.SheetEmptyState?,
        val searchPossible: Boolean,
    )

    /**
     * [query] / [typeChip] (null = All) filter the rows (every word in name, vendor or type). [searchOpen] = the search field shows; [settings] =
     * the Multi color settings tab replaces the list (no chips, no search).
     */
    private fun pieces(s: Internal, query: String, typeChip: String?, searchOpen: Boolean, settings: Boolean, badgesAlways: Boolean = false): ListPieces {
        val all = sheetEntries(s)
        // Chips: the material types in the list, most rows first (PLA-CF counts as PLA); only when there are two or more.
        val types = all.groupingBy { baseType(it.type) }.eachCount().filterKeys { it.isNotEmpty() }
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }
        val chip = typeChip?.takeIf { it in types && types.size > 1 }
        val words = SearchWords(query)
        val entries = all.filter { words.matches(it.search) && (chip == null || baseType(it.type) == chip) }
        val (userEntries, systemEntries) = entries.partition { isUserPreset(it) }
        val userRows = userEntries.map { row(it, s, badgesAlways) }
        val systemRows = systemEntries.map { row(it, s, badgesAlways) }
        val rows = userRows + systemRows
        val sections = listOfNotNull(
            FilamentSection(id = "user", title = Strings.Filaments.SECTION_USER, rows = userRows).takeIf { userRows.isNotEmpty() },
            FilamentSection(id = "system", title = Strings.Filaments.SECTION_SYSTEM, rows = systemRows).takeIf { systemRows.isNotEmpty() },
        )
        return ListPieces(
            rows = rows,
            sections = sections,
            typeChips = if (s.loaded && types.size > 1 && !settings) {
                listOf(FilamentTypeChip(id = "", label = Strings.Filaments.CHIP_ALL, selected = chip == null)) +
                    types.map { FilamentTypeChip(id = it, label = it, selected = it == chip) }
            } else {
                emptyList()
            },
            search = if (s.loaded && searchOpen && all.isNotEmpty() && !settings) {
                de.crysxd.pocketknife.feature.sheet.SheetSearchState(
                    query = query,
                    placeholder = Strings.Filaments.SEARCH_PLACEHOLDER,
                    noResults = Strings.Filaments.NO_RESULTS.takeIf { rows.isEmpty() },
                    clearLabel = Strings.Filaments.CLEAR_SEARCH,
                    hideKeyboardLabel = Strings.Filaments.SEARCH_HIDE_KEYBOARD,
                )
            } else {
                null
            },
            empty = if (s.loaded && all.isEmpty()) {
                de.crysxd.pocketknife.feature.sheet.SheetEmptyState(
                    title = Strings.Filaments.EMPTY_TITLE,
                    message = Strings.Filaments.EMPTY_MESSAGE,
                    primaryLabel = Strings.Filaments.EMPTY_BUTTON,
                    secondaryLabel = Strings.ProfileImport.EMPTY_BUTTON,
                )
            } else {
                null
            },
            searchPossible = all.isNotEmpty(),
        )
    }

    /**
     * The filament list for another sheet (color-painting AC9, the paint workspace's Add slot sheet): the Filaments tab's rows, sections, search
     * field (always open) and type chips, filtered by [query] / [typeChip]. Rows carry the slot badges ("In slot N", also with one slot).
     */
    fun listPieces(query: String, typeChip: String?): FilamentListPieces {
        val p = pieces(s = internal, query = query, typeChip = typeChip, searchOpen = true, settings = false, badgesAlways = true)
        return FilamentListPieces(search = p.search, typeChips = p.typeChips, sections = p.sections, empty = p.empty)
    }

    private fun render(s: Internal): FilamentsState {
        val p = pieces(s = s, query = s.query, typeChip = s.typeChip, searchOpen = s.searchOpen, settings = settingsShown(s))
        return FilamentsState(
            loaded = s.loaded,
            title = if (s.slots != null) trayTitle(s) else Strings.Filaments.SHEET_TITLE,
            addA11y = Strings.Filaments.ADD_A11Y,
            addMenu = de.crysxd.pocketknife.feature.profileimport.AddMenuState.of(addLabel = Strings.ProfileImport.ADD_FILAMENT),
            rows = p.rows,
            sections = p.sections,
            // Search only when there is something to search; the empty state stands for "nothing at all", not "nothing matches".
            searchA11y = Strings.Filaments.SEARCH_A11Y,
            searchOpen = s.searchOpen && p.searchPossible,
            typeChips = p.typeChips,
            search = p.search,
            empty = p.empty,
            resolving = s.resolving,
            resolvingText = Strings.Filaments.LOADING,
            toast = s.toast,
            confirm = s.confirm?.let { confirmOf(it, s) },
            add = s.add?.let { renderAdd(it, s) },
            editor = s.editor,
            switchPrompt = s.switchPending?.let { switchPromptOf(it, s) },
            tray = trayOf(s),
            settings = settingsOf(s),
        )
    }

    private fun trayTitle(s: Internal): String =
        if ((s.slots?.slots?.size ?: 0) + (if (s.newSlotPending) 1 else 0) > 1) Strings.MultiColor.TITLE_MANY else Strings.MultiColor.TITLE_ONE

    /** The slot tray (FilamentKit `tray`): pills, "Add color", the active slot's row, the pill menu and the remove confirmation. */
    private fun trayOf(s: Internal): SlotTrayState? {
        val raw = s.slots ?: return null
        // Slot names come as profile names ("Generic PLA @System"): the tray shows the short form.
        val info = raw.copy(slots = raw.slots.map { it.copy(name = shortProfileName(it.name)) })
        val slots = info.slots
        val pending = s.newSlotPending
        val total = slots.size + if (pending) 1 else 0
        val many = total > 1
        val activeIndex = if (pending) slots.size else info.active
        // The settings tab (AC46) is selected: no slot tab is active, the panel shows the settings.
        val settingsOn = settingsShown(s)
        val pills = slots.mapIndexed { i, slot ->
            val active = i == activeIndex && !settingsOn
            SlotPill(
                index = i,
                number = if (many) "${i + 1}" else "",
                name = slot.name.takeIf { active || !many },
                color = slot.color,
                active = active,
                tint = tintOf(slot.color).takeIf { active }, // one slot looks like several (tab strip + tinted panel)
                empty = false,
                a11y = Strings.MultiColor.pillA11y(n = i + 1, name = slot.name),
            )
        } + listOfNotNull(
            SlotPill(
                index = slots.size,
                number = "$total",
                name = Strings.MultiColor.PICK_FILAMENT,
                color = 0,
                active = true,
                tint = PENDING_TINT,
                empty = true,
                a11y = Strings.MultiColor.pillA11y(n = total, name = null),
            ).takeIf { pending },
        )
        val activeRow = if (many && !settingsOn) {
            val canMove = !info.fixed && !pending
            ActiveSlotRow(
                title = Strings.MultiColor.slotTitle(activeIndex + 1),
                color = if (pending) 0 else slots[activeIndex].color,
                canMoveLeft = canMove && activeIndex > 0,
                canMoveRight = canMove && activeIndex < slots.size - 1,
                canRemove = !info.fixed && (pending || slots.size > 1),
                colorA11y = Strings.MultiColor.COLOR_A11Y,
                moveLeftA11y = Strings.MultiColor.MOVE_LEFT_A11Y,
                moveRightA11y = Strings.MultiColor.MOVE_RIGHT_A11Y,
                removeA11y = Strings.MultiColor.REMOVE_SLOT,
            )
        } else {
            null
        }
        val menuIndex = s.menuSlot?.takeIf { it in slots.indices }
        val menu = menuIndex?.let { i ->
            val slot = slots[i]
            SlotMenuState(
                index = i,
                title = Strings.MultiColor.menuTitle(n = i + 1, name = slot.name),
                colors = SLOT_PALETTE.mapIndexed { n, argb -> SlotColorOption(argb = argb, selected = argb == slot.color, a11y = Strings.MultiColor.COLOR_NAMES[n]) },
                resetLabel = Strings.MultiColor.USE_FILAMENT_COLOR.takeIf { slot.color != slot.filamentColor },
            )
        }
        val removeIndex = s.removeSlot?.takeIf { it in slots.indices && !info.fixed }
        val removePicker = removeIndex?.let { i ->
            SlotRemovePickerState(
                title = Strings.MultiColor.removePickerTitle(i + 1),
                rows = slots.mapIndexedNotNull { n, slot ->
                    if (n == i) null else SlotRemoveRow(slot = n, number = "${n + 1}", name = slot.name, color = slot.color)
                },
                cancelLabel = Strings.MultiColor.CANCEL,
            )
        }
        return SlotTrayState(
            pills = pills,
            addLabel = Strings.MultiColor.ADD_COLOR.takeIf { info.canAdd && !info.fixed && slots.size < info.maxSlots },
            addA11y = Strings.MultiColor.ADD_A11Y,
            addBadge = pro?.badge(),
            active = activeRow,
            menu = menu,
            removePicker = removePicker,
            // One slot uses the same tab strip + tinted panel as several (one layout, no switch when a colour is added).
            listTint = if (pending || settingsOn) PENDING_TINT else tintOf(slots[activeIndex].color),
            tabs = true,
            panelSquareStart = activeIndex == 0 && !settingsOn,
            settingsTab = SettingsTabState(
                label = Strings.MultiColor.SETTINGS_TAB,
                a11y = Strings.MultiColor.SETTINGS_TAB_A11Y,
                active = settingsOn,
                tint = PENDING_TINT.takeIf { settingsOn },
            ).takeIf { slots.size > 1 },
        )
    }

    /** The settings tab is the selected one: several slots, no pending new slot. */
    private fun settingsShown(s: Internal): Boolean = s.settingsSelected && (s.slots?.slots?.size ?: 0) > 1 && !s.newSlotPending

    private fun settingsOf(s: Internal): MultiColorSettingsState? {
        if (!settingsShown(s)) return null
        val data = s.multiColor
        return MultiColorSettingsState(
            tower = data?.tower?.let { TowerSection(sectionTitle = Strings.MultiColor.SETTINGS_TOWER, panel = it) },
            flush = flushSectionOf(s),
        )
    }

    private fun flushSectionOf(s: Internal): FlushSection? {
        val data = s.multiColor?.flush ?: return null
        val slots = s.slots?.slots ?: return null
        val n = data.n
        if (n != slots.size) return null
        val nozzle = s.flushNozzle.coerceIn(0, (data.nozzles - 1).coerceAtLeast(0))
        val multiplier = data.multiplier.getOrElse(nozzle) { 1.0 }
        val ready = data.matrix.size == n * n * data.nozzles
        val base = nozzle * n * n
        val rows = if (!ready) emptyList() else List(n) { from ->
            FlushRow(
                cells = List(n) { to ->
                    val raw = data.matrix[base + from * n + to]
                    val text = if (from == to) "-" else FlushSettings.display(raw, multiplier).toString()
                    val auto = data.autoMatrix?.takeIf { it.size == data.matrix.size }?.get(base + from * n + to)
                    FlushCell(
                        text = text,
                        diagonal = from == to,
                        edited = from != to && !data.isAuto && auto != null && FlushSettings.display(auto, multiplier) != FlushSettings.display(raw, multiplier),
                        a11y = if (from == to) "" else Strings.MultiColor.flushCellA11y(from = from + 1, to = to + 1, text = text),
                    )
                },
            )
        }
        val edit = s.flushEdit?.takeIf { ready && it.from < n && it.to < n }?.let { draft ->
            val value = draft.text.toDoubleOrNull()
            FlushEditState(
                title = Strings.MultiColor.flushEditTitle(from = draft.from + 1, to = draft.to + 1),
                text = draft.text,
                range = Strings.MultiColor.flushRange(data.maxVolume.toInt()),
                valid = value != null && value in 0.0..data.maxVolume,
                saveLabel = Strings.MultiColor.FLUSH_SAVE,
                cancelLabel = Strings.MultiColor.FLUSH_CANCEL,
            )
        }
        // With Auto on the values have no effect (the multiplier does): no row, no sheet.
        val tableRow = if (data.isAuto) null else FlushTableRow(
            title = Strings.MultiColor.FLUSH_MATRIX_TITLE,
            value = if (flushEdited(data)) Strings.MultiColor.FLUSH_EDITED else Strings.MultiColor.flushTableValue(n),
            a11y = Strings.MultiColor.FLUSH_MATRIX_TITLE,
        )
        val sheet = if (!s.flushSheetOpen || data.isAuto) null else FlushSheetState(
            title = Strings.MultiColor.FLUSH_MATRIX_TITLE,
            doneLabel = Strings.MultiColor.FLUSH_DONE,
            resetLabel = Strings.MultiColor.FLUSH_RESET,
            nozzles = if (data.nozzles > 1) List(data.nozzles) { FlushNozzle(index = it, label = Strings.MultiColor.flushNozzle(it, data.nozzles), selected = it == nozzle) } else emptyList(),
            corner = Strings.MultiColor.FLUSH_CORNER,
            unitNote = Strings.MultiColor.FLUSH_UNIT_NOTE,
            slots = slots.mapIndexed { i, slot ->
                FlushHeader(number = "${i + 1}", color = slot.color, a11y = Strings.MultiColor.flushHeaderA11y(n = i + 1, name = shortProfileName(slot.name)))
            },
            rows = rows,
            loading = !ready,
            loadingText = Strings.MultiColor.FLUSH_LOADING,
            edit = edit,
        )
        return FlushSection(
            sectionTitle = Strings.MultiColor.SETTINGS_FLUSH,
            autoLabel = Strings.MultiColor.FLUSH_AUTO,
            autoHint = if (data.isAuto) Strings.MultiColor.FLUSH_AUTO_ON_HINT else Strings.MultiColor.FLUSH_AUTO_OFF_HINT,
            isAuto = data.isAuto,
            multiplierTitle = Strings.MultiColor.FLUSH_MULTIPLIER,
            multiplierValue = Strings.MultiColor.flushMultiplier(multiplier),
            canLower = multiplier - MULTIPLIER_STEP >= MULTIPLIER_MIN - 1e-9,
            canHigher = multiplier + MULTIPLIER_STEP <= MULTIPLIER_MAX + 1e-9,
            lowerA11y = Strings.MultiColor.FLUSH_LOWER_A11Y,
            higherA11y = Strings.MultiColor.FLUSH_HIGHER_A11Y,
            loading = !ready,
            tableRow = tableRow,
            sheet = sheet,
        )
    }

    /** Any value (of any nozzle) differs from the colour based one, as shown. */
    private fun flushEdited(data: FlushData): Boolean {
        val auto = data.autoMatrix?.takeIf { it.size == data.matrix.size } ?: return false
        val per = data.n * data.n
        return data.matrix.indices.any { i ->
            val multiplier = data.multiplier.getOrElse(i / per) { 1.0 }
            FlushSettings.display(auto[i], multiplier) != FlushSettings.display(data.matrix[i], multiplier)
        }
    }

    /** Row badges, capped so the row keeps its width (12 slots of one filament): at most [MAX_ROW_BADGES], the active one kept. */
    private fun shownBadges(all: List<SlotBadge>): Pair<List<SlotBadge>, String?> {
        if (all.size <= MAX_ROW_BADGES) return all to null
        val active = all.firstOrNull { it.active }
        val head = all.take(MAX_ROW_BADGES)
        val shown = if (active == null || active in head) head else all.take(MAX_ROW_BADGES - 1) + active
        return shown to Strings.MultiColor.moreBadges(all.size - shown.size)
    }

    /** Row badges: the numbers of the slots that use the filament (only with several slots). */
    private fun slotBadgesOf(e: Entry, s: Internal, always: Boolean = false): List<SlotBadge> {
        val info = s.slots?.takeIf { always || it.slots.size > 1 } ?: return emptyList()
        return info.slots.mapIndexedNotNull { i, slot ->
            if (slot.filamentId != e.id && (e.presetRef == null || slot.filamentId != e.presetRef)) return@mapIndexedNotNull null
            SlotBadge(number = "${i + 1}", color = slot.color, active = i == info.active && !s.newSlotPending, a11y = Strings.MultiColor.badgeA11y(i + 1))
        }
    }

    /** Library filaments by vendor ("(Unknown)" and Custom last), only rows matching the search. */
    private fun addGroups(s: Internal, flow: AddFlow): List<AddVendorGroup> {
        val query = flow.nav.query
        fun group(id: String, title: String, entries: List<Entry>, subtitle: (Entry) -> String) = AddVendorGroup(
            id = id,
            title = title,
            header = title.uppercase(),
            headerId = headerRowId(id),
            models = entries.map { AddModelRow(id = it.id, title = it.name, subtitle = subtitle(it)) },
        )
        val words = SearchWords(query)
        val library = s.catalog.filter { words.matches(it.search) }
            .groupBy { it.vendor }
            .toList()
            .sortedWith(compareBy({ it.first == Strings.Filaments.UNKNOWN_VENDOR }, { it.first.lowercase() }))
            .map { (vendor, rows) -> group(vendor, vendor, rows) { Strings.Filaments.libraryRowSubtitle(type = it.type, nozzle = it.nozzle) } }
        val custom = s.customTypes.filter { words.matches(it.search) }
            .takeIf { it.isNotEmpty() }
            ?.let { group(CUSTOM_VENDOR, Strings.Filaments.CUSTOM_TITLE, it) { e -> Strings.Filaments.customSubtitle(type = e.type, nozzle = e.nozzle) } }
        return (library + listOfNotNull(custom)).customLast()
    }

    private fun renderAdd(flow: AddFlow, s: Internal): CatalogAddState {
        val loading = !s.loaded
        val groups = if (loading) emptyList() else addGroups(s, flow)
        val failed = s.loaded && s.table == null
        return CatalogAddState(
            title = Strings.Filaments.ADD_TITLE,
            query = flow.nav.query,
            searchPlaceholder = Strings.Filaments.SEARCH_PLACEHOLDER,
            vendorChips = if (!loading && !failed) flow.nav.chips(groups, Strings.Filaments.CHIP_ALL) else emptyList(),
            scrollToRowId = flow.nav.scrollTo,
            groups = groups,
            customTitle = Strings.Filaments.CUSTOM_TITLE,
            customSubtitle = Strings.Filaments.CUSTOM_SUBTITLE,
            customPicker = flow.nav.customPicker(title = Strings.Filaments.CUSTOM_TITLE, options = customOptions(s)).takeIf { !flow.creating },
            loading = loading,
            error = Strings.Filaments.LIBRARY_FAILED.takeIf { failed },
            noResults = Strings.Filaments.NO_RESULTS.takeIf { !loading && !failed && groups.isEmpty() },
            clearSearchLabel = Strings.Filaments.CLEAR_SEARCH,
            cancelLabel = Strings.Filaments.CANCEL,
            creating = flow.creating,
        )
    }

    /**
     * Orca's "User presets": custom, project only, or a library based profile the user made their own (saved changes, renamed, a duplicate).
     * "System presets" = library profiles as the library has them (also the project's library preset that was not added).
     */
    /** "PLA-CF" -> "PLA" (filaments.md type chip match). */
    private fun baseType(type: String): String = type.trim().substringBefore('-').uppercase()

    private fun isUserPreset(e: Entry): Boolean {
        if (e.projectOnly || e.custom) return true
        val user = e.user ?: return false
        val base = user.base ?: return true
        return user.overrideCount > 0 || user.name != base.name
    }

    private fun row(e: Entry, s: Internal, badgesAlways: Boolean = false): FilamentRow {
        val user = e.user
        val edited = user != null && !user.isCustom && user.overrideCount > 0
        val modified = isSelected(e, s) && s.changes.isNotEmpty()
        val tag = when {
            e.projectOnly -> FilamentTag.ProjectOnly
            modified -> FilamentTag.Edited
            e.custom -> FilamentTag.Custom
            else -> FilamentTag.Library
        }
        val savedBed = e.bed ?: e.libRef?.takeIf { user == null }?.let { s.bedCache[s.plateId to it] }?.takeIf { it.isNotEmpty() }
        // The project's row shows the project's changes on top of the saved values (project-changes AC8).
        val bed = if (modified) s.changes[FilamentSchema.plateOf(s.plateId).otherKey]?.firstValue()?.takeIf { it.isNotEmpty() } ?: savedBed else savedBed
        val nozzle = if (modified) s.changes["nozzle_temperature"]?.firstValue()?.takeIf { it.isNotEmpty() } ?: e.nozzle else e.nozzle
        val colour = if (modified) FilamentColors.explicit(s.changes) ?: e.colour else e.colour
        return FilamentRow(
            id = e.id,
            name = e.name,
            subtitle = Strings.Filaments.subtitle(type = e.type, nozzle = nozzle, bed = bed),
            colourHex = hex(colour),
            tag = tag,
            tagLabel = when (tag) {
                FilamentTag.Custom -> null // no tag on custom filaments
                FilamentTag.Edited -> Strings.Changes.MODIFIED
                FilamentTag.ProjectOnly -> Strings.Changes.PROJECT_ONLY
                FilamentTag.Library -> null // the "System presets" section says it
            },
            selected = isSelected(e, s) && !s.newSlotPending,
            editA11y = Strings.Filaments.editA11y(e.name),
            menuA11y = Strings.Filaments.menuA11y(e.name),
            modified = modified,
            menuItems = menuItems(e, edited, modified),
            slotBadges = shownBadges(slotBadgesOf(e, s, badgesAlways)).first,
            slotBadgesMore = shownBadges(slotBadgesOf(e, s, badgesAlways)).second,
        )
    }

    private fun menuItems(e: Entry, edited: Boolean, modified: Boolean): List<FilamentMenuItem> {
        val items = mutableListOf<FilamentMenuItem>()
        if (e.projectOnly) {
            // Only Save (the snapshot becomes a filament) and the project's own changes; Duplicate / Reset / Delete have nothing to act on.
            items += FilamentMenuItem(FilamentMenuAction.Save, Strings.Changes.MENU_SAVE, enabled = true, destructive = false, hint = null)
            if (modified) items += FilamentMenuItem(FilamentMenuAction.DiscardChanges, Strings.Changes.MENU_DISCARD, enabled = true, destructive = true, hint = null)
            return items
        }
        if (modified) {
            items += FilamentMenuItem(FilamentMenuAction.Save, Strings.Changes.MENU_SAVE, enabled = true, destructive = false, hint = null)
            items += FilamentMenuItem(FilamentMenuAction.SaveAsNew, Strings.Changes.MENU_SAVE_AS_NEW, enabled = true, destructive = false, hint = null)
            items += FilamentMenuItem(FilamentMenuAction.DiscardChanges, Strings.Changes.MENU_DISCARD, enabled = true, destructive = true, hint = null)
        }
        items += FilamentMenuItem(FilamentMenuAction.Duplicate, Strings.Filaments.MENU_DUPLICATE, enabled = true, destructive = false, hint = null)
        if (edited) items += FilamentMenuItem(FilamentMenuAction.ResetToLibrary, Strings.Filaments.MENU_RESET, enabled = true, destructive = false, hint = null)
        items += FilamentMenuItem(
            action = FilamentMenuAction.Delete,
            label = Strings.Filaments.MENU_DELETE,
            enabled = e.user != null,
            destructive = true,
            hint = Strings.Filaments.DELETE_LIBRARY_HINT.takeIf { e.user == null },
        )
        return items
    }

    private fun confirmOf(c: Confirm, s: Internal): FilamentConfirmState? {
        val entry = sheetEntries(s).firstOrNull { it.id == c.id } ?: return null
        val user = entry.user ?: return null
        return when (c) {
            is Confirm.Reset -> FilamentConfirmState(
                filamentId = c.id,
                title = Strings.Filaments.resetTitle(entry.name),
                message = listOfNotNull(
                    Strings.Filaments.resetMessage(user.overrideCount),
                    Strings.Changes.resetProjectNote(s.changes.size).takeIf { isSelected(entry, s) && s.changes.isNotEmpty() },
                ).joinToString(separator = " "),
                confirm = Strings.Filaments.RESET_CONFIRM,
                cancel = Strings.Filaments.KEEP,
                destructive = true,
            )
        }
    }

    private suspend fun pendingOf(id: String, editAfter: Boolean): PendingSwitch = PendingSwitch(
        id = id,
        editAfter = editAfter,
        groups = ChangeList.sections(
            kind = ChangeKind.Filament,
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
            kind = ChangeKind.Filament,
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

    private fun hex(colour: Long): String = "#" + (colour and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

    init {
        scope.launch {
            repository.load()
            printers.load()
            combine(repository.profiles, printerId, printers.profiles, projectPlate) { _, _, _, _ -> }.collectLatest { rebuild() }
        }
    }

    private companion object {
        const val MAX_ROW_BADGES = 3
        const val COLOUR_KEY = "default_filament_colour"
        const val TAG = "FilamentsViewModel"
        const val BATCH = 16
        const val CUSTOM_ROW_PREFIX = "custom:"
        const val UNDO_MILLIS = 5000L
    }
}

/** The slot colour menu (FilamentKit order): orange, red, yellow, green, blue, purple, white, black. */
internal val SLOT_PALETTE = listOf(0xFFC2410C, 0xFFE5484D, 0xFFFFD60A, 0xFF5CC27A, 0xFF3D8BFF, 0xFF8E6CEF, 0xFFF2F2F0, 0xFF3A3D44)

/** Tint of the panel while a new slot waits for its filament (no colour yet). */
internal const val PENDING_TINT = 0x33888888L

/** Tint of very light slot colours (see [tintOf]): a mid grey, so it is a shade darker than the light sheet and a shade lighter than the dark one. */
internal const val LIGHT_TINT = 0x40909090L
private const val LIGHT_TINT_LUMA = 215.0

/** Tint of very dark slot colours: a darker grey than [LIGHT_TINT] that still shows on the dark sheet. */
internal const val DARK_TINT = 0x615A5A5AL
private const val DARK_TINT_LUMA = 65.0

/** Flushing multiplier range and step (Orca's flushing dialog: 0 to 3). */
internal const val MULTIPLIER_MIN = 0.0
internal const val MULTIPLIER_MAX = 3.0
internal const val MULTIPLIER_STEP = 0.1

/** FilamentKit `tintOf`: the slot colour at alpha 0.2 (yellow 0.28), as 0xAARRGGBB; very light colours get [LIGHT_TINT], very dark ones [DARK_TINT]. */
internal fun tintOf(argb: Long): Long {
    val rgb = argb and 0xFFFFFF
    // A very light colour tinted at any strength is the light sheet's background again, a very dark one the dark sheet's: the tab and
    // the panel vanish. Those get a neutral grey that shows in light and dark.
    val r = (rgb shr 16) and 0xFF
    val g = (rgb shr 8) and 0xFF
    val b = rgb and 0xFF
    val luma = 0.2126 * r + 0.7152 * g + 0.0722 * b
    if (luma > LIGHT_TINT_LUMA) return LIGHT_TINT
    if (luma < DARK_TINT_LUMA) return DARK_TINT
    val alpha = when (rgb) {
        0xFFD60AL -> 0.28
        else -> 0.2
    }
    return ((alpha * 255).toLong() shl 24) or rgb
}

