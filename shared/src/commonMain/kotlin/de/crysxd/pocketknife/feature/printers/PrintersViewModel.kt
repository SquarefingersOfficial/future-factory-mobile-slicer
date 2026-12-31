package de.crysxd.pocketknife.feature.printers

import io.github.aakira.napier.Napier
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.SearchWords
import de.crysxd.pocketknife.core.matchesAllWords
import de.crysxd.pocketknife.core.ViewModel
import de.crysxd.pocketknife.feature.catalog.AddChip
import de.crysxd.pocketknife.feature.catalog.AddModelRow
import de.crysxd.pocketknife.feature.catalog.AddVendorGroup
import de.crysxd.pocketknife.feature.catalog.CUSTOM_VENDOR
import de.crysxd.pocketknife.feature.catalog.CatalogNav
import de.crysxd.pocketknife.feature.catalog.headerRowId
import de.crysxd.pocketknife.feature.catalog.customLast
import de.crysxd.pocketknife.feature.editor.ButtonState
import de.crysxd.pocketknife.feature.project.Carry
import de.crysxd.pocketknife.feature.project.ChangesUpdate
import de.crysxd.pocketknife.feature.project.discardPromptOf
import de.crysxd.pocketknife.feature.project.ProjectOnly
import de.crysxd.pocketknife.feature.project.SwitchAction
import de.crysxd.pocketknife.feature.project.ChangeGroup
import de.crysxd.pocketknife.feature.project.SwitchPromptAction
import de.crysxd.pocketknife.feature.project.SwitchPromptState
import de.crysxd.pocketknife.feature.project.ToastState
import de.crysxd.pocketknife.feature.pro.ProFeature
import de.crysxd.pocketknife.profiles.PrinterGeometry
import de.crysxd.pocketknife.profiles.NozzleChoices
import de.crysxd.pocketknife.settings.filament.FilamentSchema
import de.crysxd.pocketknife.profiles.NozzleSwitch
import de.crysxd.pocketknife.feature.project.ProjectPlateType
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.library.PrinterIndex
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.NameRules
import de.crysxd.pocketknife.profiles.store.ProfileSummary
import de.crysxd.pocketknife.settings.editor.ApplyChanges
import de.crysxd.pocketknife.settings.editor.ChangeKind
import de.crysxd.pocketknife.settings.editor.ChangeList
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import de.crysxd.pocketknife.settings.printer.PrinterEditSession
import de.crysxd.pocketknife.settings.printer.PrinterSchema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.roundToInt
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Printer list, row menu, add flow and the printer editor host. The project editor owns
 * one and forwards [PrinterEvent]s; Swift reaches the printer repository only through this class (plain functions + [state]).
 * The library index is read lazily (first menu, add flow or editor) and kept while the view model lives.
 */
class PrintersViewModel internal constructor(
    private val repository: PrinterRepository,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val log: (String) -> Unit = { Napier.i(tag = "PrintersViewModel", message = it) },
) : ViewModel() {
    /** Pro gating and badges (AC5, AC6); set by the owner, null = nothing is gated. */
    var pro: de.crysxd.pocketknife.feature.pro.ProAccess? = null
        set(value) {
            field = value
            value?.let { access -> scope.launch { access.state.map { it.showBadges to it.lockedPrinterIds }.distinctUntilChanged().collect { update { it } } } }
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

    /** Set by the owner; called on the main scope. */
    internal var onEvent: suspend (PrinterEvent) -> Boolean = { true }

    /** Set by the owner: the nozzle switch with the print profiles, so the editor's re-base also adds the profiles of the new variant (nozzle-and-plate AC4). */
    internal var nozzleSwitch: NozzleSwitch = NozzleSwitch(printers = repository, prints = null)

    /** The project's plate type (null = none); the Bed surface card shows it (nozzle-and-plate AC11). */
    fun setPlate(plate: String?) {
        update { it.copy(projectPlate = plate) }
    }

    /** A printer was added (library or generic): its compatible library print profiles are added before it is selected. */
    internal var onPrinterCreated: suspend (id: String) -> Unit = {}

    /**
     * Set by the owner: the saved values of the project's profile of this kind (id null) or of profile [id] resolved for the project (what the
     * sheet of project-changes AC9 compares against); null = unknown.
     */
    internal var savedOf: suspend (id: String?) -> Map<String, String>? = { null }

    private class Model(val vendor: PrinterIndex.VendorEntry, val entry: PrinterIndex.ModelEntry, val key: String)

    private data class AddFlow(
        val step: AddStep,
        /** Search, chip and jump state of step 1's catalog list. */
        val nav: CatalogNav = CatalogNav(),
        val model: Model? = null,
        /** Index in `model.entry.variants`. */
        val variant: Int = 0,
        val plate: String? = null,
        /** Started with "Add with other nozzle": no way back to step 1. */
        val fromModel: Boolean = false,
        val creating: Boolean = false,
        val startedAt: TimeMark? = null,
    )

    private data class Internal(
        val loaded: Boolean = false,
        val summaries: List<ProfileSummary> = emptyList(),
        val subtitles: Map<String, RowSubtitle> = emptyMap(),
        /** Subtitle of the project's printer with the project's changes on top (project-changes AC8); null until computed. */
        val changedSubtitle: RowSubtitle? = null,
        /** The project's plate type (owner pushes it, [setPlate]). */
        val projectPlate: String? = null,
        /** Data of the selected library printer's cards (nozzle-and-plate AC8); null = no cards (not read yet, custom, no library). */
        val cardInfo: CardInfo? = null,
        /** A nozzle re-base from the card runs (AC9); the card is disabled. */
        val nozzleBusy: Boolean = false,
        /** The size picked on the card, shown at once until the re-base is done; null = none pending. */
        val nozzlePicked: String? = null,
        val selectedId: String? = null,
        val confirm: Confirm? = null,
        val add: AddFlow? = null,
        val editor: SettingsEditor? = null,
        val toast: ToastState? = null,
        val indexLoading: Boolean = false,
        /** The project's changes to its printer (owner pushes them, [setChanges]). */
        val changes: Map<String, String> = emptyMap(),
        val switchPending: PendingSwitch? = null,
        /** The project's printer while it only lives in the project (owner pushes it, [setProjectOnly]). */
        val projectOnly: ProjectOnly? = null,
    )

    /** Row subtitle: [full] "0.4 nozzle · 350 × 350 × 340 mm", [bed] without the nozzle (the selected row with cards). */
    private class RowSubtitle(val full: String, val bed: String)

    /** What the cards need of the selected library printer: the model's nozzle sizes and the plates it offers (empty = no choice). */
    private class CardInfo(val printerId: String, val choices: NozzleChoices, val plates: List<String>)

    private sealed interface Confirm {
        val id: String

        data class Delete(override val id: String) : Confirm

        data class Reset(override val id: String) : Confirm
    }

    /** AC9: the row the user tapped while the project's printer has changes (and whether the editor opens on it afterwards, AC6). */
    /** [discard] = the menu's "Discard changes" (project-changes AC8): the same sheet with the changes, answered Discard or Cancel only. */
    private class PendingSwitch(
        val id: String,
        val editAfter: Boolean,
        val creating: Boolean = false,
        val groups: List<ChangeGroup> = emptyList(),
        val discard: Boolean = false,
    )

    private var internal = Internal()
    private val mutableState = MutableStateFlow(render(internal))
    val state: StateFlow<PrintersState> = mutableState

    private var toastCounter = 0
    private var index: PrinterIndex? = null
    private var catalog: List<Model> = emptyList()
    private var indexFailed = false

    /** An editor is being opened (two quick taps must not open two). */
    private var opening = false
    private val indexLock = Mutex()
    private var editorSession: PrinterEditSession? = null
    private var editorFromError = false
    private var timingLogged = false
    private var searchTexts: Map<String, String> = emptyMap()

    /** The printer the project uses (shown with the check); the owner calls it whenever the project's printer changes. */
    fun setSelected(id: String?) {
        update { it.copy(selectedId = id, cardInfo = it.cardInfo?.takeIf { info -> info.printerId == id }, nozzleBusy = it.nozzleBusy && it.selectedId == id) }
        refreshChangedSubtitle()
        refreshCards()
    }

    /** The project's printer runs on its snapshot because the saved printer is gone (null = it does not): the list shows a "Project only" row for it. */
    fun setProjectOnly(value: ProjectOnly?) {
        if (internal.projectOnly == value) return
        update { it.copy(projectOnly = value) }
    }

    /** The project's printer when it is the "Project only" one (shown as the first row). */
    private fun projectOnlyRow(s: Internal): ProjectOnly? = s.projectOnly?.takeIf { it.id == s.selectedId }

    // ---- list intents ----------------------------------------------------------------------------

    /** The project's changes to its printer; the owner calls it whenever they change. */
    fun setChanges(values: Map<String, String>) {
        update { it.copy(changes = values) }
        refreshChangedSubtitle()
    }

    private fun refreshChangedSubtitle() {
        val id = internal.selectedId
        val changes = internal.changes
        if (id == null || changes.isEmpty()) {
            update { it.copy(changedSubtitle = null) }
            return
        }
        scope.launch {
            val summary = internal.summaries.firstOrNull { it.id == id } ?: return@launch
            val subtitle = subtitleOf(summary, repository.resolve(id).getOrNull()?.values.orEmpty() + changes)
            update { if (it.selectedId == id && it.changes == changes) it.copy(changedSubtitle = subtitle) else it }
        }
    }

    /** AC1: becomes the project's and the active printer. Changes ask first (project-changes AC9). */
    fun onPrinterPicked(id: String) {
        Napier.i(tag = TAG, message = "onPrinterPicked(id=$id)")
        pick(id = id, editAfter = false)
    }

    /** AC18: the printer's model is not the kept one. */
    private fun isLocked(id: String): Boolean = pro?.state?.value?.isPrinterLocked(id) == true

    /**
     * AC18: a locked printer can't be selected, edited, duplicated or given another nozzle; the tap asks the paywall ("More printers are Pro",
     * with "Keep this printer instead" while the one switch is unused). Pro / Trial afterwards picks it. True = the paywall was asked.
     */
    private fun askLocked(id: String): Boolean {
        val access = pro ?: return false
        if (!isLocked(id)) return false
        Napier.i(tag = TAG, message = "locked printer tapped: paywall")
        access.gate.request(feature = ProFeature.MultiplePrinters, printerId = id) { pick(id = id, editAfter = false) }
        return true
    }

    private fun pick(id: String, editAfter: Boolean) {
        if (internal.summaries.none { it.id == id }) return
        if (askLocked(id)) return
        if (internal.changes.isNotEmpty() && id != internal.selectedId) {
            scope.launch { val pending = pendingOf(id = id, editAfter = editAfter); update { it.copy(switchPending = pending) } }
            return
        }
        scope.launch { switchTo(id = id, carry = Carry.Discard, editAfter = editAfter) }
    }

    private suspend fun switchTo(id: String, carry: Carry, editAfter: Boolean, creating: Boolean = false) {
        select(id = id, carry = carry)
        if (editAfter) openEditor(id = id, gcodeKey = null, creating = creating)
    }

    /** AC9: Transfer / Discard / Save first / Cancel of "Unsaved changes to <name>". */
    fun onSwitchPromptPicked(action: SwitchAction) {
        Napier.i(tag = TAG, message = "onSwitchPromptPicked(action=$action)")
        val pending = internal.switchPending ?: return
        update { it.copy(switchPending = null) }
        if (pending.discard) {
            if (action == SwitchAction.Discard) scope.launch { onEvent(PrinterEvent.Edited(id = pending.id, fromGcodeError = false, update = ChangesUpdate.Clear)) }
            return
        }
        scope.launch {
            when (action) {
                SwitchAction.Cancel -> Unit
                SwitchAction.Transfer -> switchTo(id = pending.id, carry = Carry.Transfer, editAfter = pending.editAfter, creating = pending.creating)
                SwitchAction.Discard -> switchTo(id = pending.id, carry = Carry.Discard, editAfter = pending.editAfter, creating = pending.creating)
                SwitchAction.SaveFirst -> {
                    val current = internal.selectedId?.let { id -> internal.summaries.firstOrNull { it.id == id } } ?: return@launch
                    if (saveChanges(current)) switchTo(id = pending.id, carry = Carry.Discard, editAfter = pending.editAfter, creating = pending.creating)
                }
            }
        }
    }

    /** A row menu item was picked (the items are `PrinterRowState.menuItems`). */
    fun onMenuActionPicked(id: String, action: PrinterMenuAction) {
        Napier.i(tag = TAG, message = "onMenuActionPicked(id=$id, action=$action)")
        projectOnlyRow(internal)?.takeIf { it.id == id }?.let { only ->
            when (action) {
                PrinterMenuAction.Save -> scope.launch { saveProjectOnly(only) }
                PrinterMenuAction.DiscardChanges -> if (modified(id)) scope.launch { val pending = discardPendingOf(id); update { it.copy(switchPending = pending) } }
                else -> Unit
            }
            return
        }
        if (internal.summaries.none { it.id == id }) return
        // AC18: a locked printer can be deleted (no data trap) but not changed.
        if (action != PrinterMenuAction.Delete && askLocked(id)) return
        when (action) {
            PrinterMenuAction.Duplicate -> onDuplicate(id)
            PrinterMenuAction.AddOtherNozzle -> onAddOtherNozzle(id)
            PrinterMenuAction.ResetToLibrary -> onResetToLibraryRequested(id)
            PrinterMenuAction.Delete -> onDeleteRequested(id)
            PrinterMenuAction.Save -> if (modified(id)) scope.launch { internal.summaries.firstOrNull { it.id == id }?.let { saveChanges(it) } }
            PrinterMenuAction.SaveAsNew -> if (modified(id)) scope.launch { internal.summaries.firstOrNull { it.id == id }?.let { saveAsNew(it) } }
            PrinterMenuAction.DiscardChanges -> if (modified(id)) scope.launch { val pending = discardPendingOf(id); update { it.copy(switchPending = pending) } }
        }
    }

    /** AC4. */
    fun onDuplicate(id: String) {
        Napier.i(tag = TAG, message = "onDuplicate(id=$id)")
        if (askLocked(id)) return
        scope.launch {
            repository.duplicate(id).fold(
                onSuccess = { copy ->
                    selectNew(copy.id, editAfter = false)
                    showToast(Strings.Printers.duplicated(copy.name))
                },
                onFailure = { fail(it) },
            )
        }
    }

    fun onResetToLibraryRequested(id: String) {
        Napier.i(tag = TAG, message = "onResetToLibraryRequested(id=$id)")
        val summary = internal.summaries.firstOrNull { it.id == id } ?: return
        if (summary.isCustom || summary.overrideCount == 0) return
        update { it.copy(confirm = Confirm.Reset(id)) }
    }

    fun onDeleteRequested(id: String) {
        Napier.i(tag = TAG, message = "onDeleteRequested(id=$id)")
        if (internal.summaries.size < 2 || internal.summaries.none { it.id == id }) return
        update { it.copy(confirm = Confirm.Delete(id)) }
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
                is Confirm.Delete -> deletePrinter(confirm.id)
                is Confirm.Reset -> repository.resetToLibrary(confirm.id).fold(
                    onSuccess = {
                        showToast(Strings.Printers.RESET_DONE)
                        // AC11: the project's changes of this printer go with it.
                        onEvent(PrinterEvent.Edited(id = confirm.id, fromGcodeError = false, update = ChangesUpdate.Clear))
                    },
                    onFailure = { fail(it) },
                )
            }
        }
    }

    fun onToastShown() {
        Napier.i(tag = TAG, message = "onToastShown")
        update { it.copy(toast = null) }
    }

    // ---- editor ----------------------------------------------------------------------------------

    /** Opens the editor sheet (AC2, AC12 to AC20). */
    fun onEditClicked(id: String) {
        Napier.i(tag = TAG, message = "onEditClicked(id=$id)")
        if (internal.editor != null || opening) return
        if (askLocked(id)) return
        projectOnlyRow(internal)?.takeIf { it.id == id }?.let { only ->
            scope.launch { openSnapshotEditor(only) }
            return
        }
        if (internal.summaries.none { it.id == id }) return
        // AC6: another printer becomes the project's printer first (AC9 asks when the current one has changes).
        if (id != internal.selectedId) {
            pick(id = id, editAfter = true)
            return
        }
        scope.launch { openEditor(id = id, gcodeKey = null) }
    }

    /** AC26: opens the editor on [id] with the G-code field of [configKey] open; false when the key is not a printer G-code field. */
    fun onEditGcodeClicked(id: String, configKey: String) {
        Napier.i(tag = TAG, message = "onEditGcodeClicked(id=$id, configKey=$configKey)")
        // AC20: a project on a locked printer slices; its G-code error opens the editor anyway.
        if (PrinterSchema.gcodeKeys[configKey] == null) return
        scope.launch { openEditor(id = id, gcodeKey = configKey) }
    }

    /** Whether the key of an engine G-code error belongs to a printer G-code field (AC26). */
    fun isPrinterGcodeKey(configKey: String): Boolean = PrinterSchema.gcodeKeys[configKey] != null

    /**
     * [creating] = the editor of a just created Generic printer: Done stores the profile (project-changes AC7), the project has no
     * changes yet and is not asked; the project then re-reads the printer.
     */
    private suspend fun openEditor(id: String, gcodeKey: String?, creating: Boolean = false) {
        val summary = internal.summaries.firstOrNull { it.id == id } ?: return
        if (internal.editor != null || opening) return
        opening = true
        val session = try {
            val apply: ApplyChanges = { values -> onEvent(PrinterEvent.Edited(id = id, fromGcodeError = editorFromError, update = ChangesUpdate.Set(values))) }
            PrinterEditSession.open(
                repository = repository,
                summary = summary,
                projectChanges = if (id == internal.selectedId && !creating) internal.changes else emptyMap(),
                apply = if (creating) null else apply,
            )
        } finally {
            opening = false
        }
        val editor = SettingsEditor(scope = scope, schema = session.schema, session = session)
        editorSession = session
        editorFromError = gcodeKey != null
        update { it.copy(editor = editor) }
        gcodeKey?.let { key ->
            PrinterSchema.gcodeKeys[key]?.let { row ->
                editor.onModeChanged(simple = false)
                editor.onJump(id = row)
                editor.onGcodeEditRequested(rowId = row)
            }
        }
        scope.launch {
            editor.state.first { it.closed }
            val saved = creating && session.saved
            editorSession = null
            update { it.copy(editor = null) }
            // The created printer was stored: the project (already on it) takes the new values.
            if (saved) onEvent(PrinterEvent.Edited(id = id, fromGcodeError = false, update = ChangesUpdate.Keep))
        }
    }

    /** The editor on the snapshot of the project only printer: starts at the snapshot + the project's changes, Done hands the changes to the project. */
    private suspend fun openSnapshotEditor(only: ProjectOnly) {
        if (internal.editor != null || opening) return
        opening = true
        val session = try {
            val apply: ApplyChanges = { values -> onEvent(PrinterEvent.Edited(id = only.id, fromGcodeError = false, update = ChangesUpdate.Set(values))) }
            PrinterEditSession.openSnapshot(repository = repository, name = only.name, values = only.values, projectChanges = internal.changes, apply = apply)
        } finally {
            opening = false
        }
        val editor = SettingsEditor(scope = scope, schema = session.schema, session = session)
        editorSession = session
        editorFromError = false
        update { it.copy(editor = editor) }
        scope.launch {
            editor.state.first { it.closed }
            editorSession = null
            update { it.copy(editor = null) }
        }
    }

    // ---- add flow --------------------------------------------------------------------------------

    /** AC2 "+", AC25 chip: step 1. */
    fun onAddClicked() {
        Napier.i(tag = TAG, message = "onAddClicked")
        val access = pro
        // AC10a: a second printer model is Pro (Add with other nozzle and Duplicate go around this intent and stay free).
        if (access != null && !access.state.value.canAddPrinter) {
            access.gate.request(ProFeature.MultiplePrinters) { openAddFlow() }
            return
        }
        openAddFlow()
    }

    private fun openAddFlow() {
        if (internal.add != null) return
        if (index == null) indexFailed = false // a failed library read is retried when the flow is opened again
        update { it.copy(add = AddFlow(step = AddStep.Choose, startedAt = timeSource.markNow())) }
        scope.launch {
            ensureIndex()
            update { it }
        }
    }

    /** AC10: step 2 for the model of [id]. */
    fun onAddOtherNozzle(id: String) {
        Napier.i(tag = TAG, message = "onAddOtherNozzle(id=$id)")
        if (askLocked(id)) return
        val summary = internal.summaries.firstOrNull { it.id == id } ?: return
        val base = summary.base ?: return
        scope.launch {
            ensureIndex()
            val model = catalog.firstOrNull { m -> m.vendor.name == base.vendor && m.entry.variants.any { it.name == base.name } } ?: return@launch
            val variant = model.entry.variants.indexOfFirst { it.name == base.name }.coerceAtLeast(0)
            if (model.entry.variants.size < 2) return@launch
            update {
                it.copy(
                    add = AddFlow(step = AddStep.Nozzle, model = model, variant = variant, plate = null, fromModel = true),
                )
            }
        }
    }

    /** The list changes under the scroll position: back to the top ("All"), the UI scrolls there and acknowledges. */
    fun onSearchChanged(query: String) = updateAdd { it.copy(nav = it.nav.search(query)) }

    /** A chip was tapped: select it and jump to the vendor's first row ([vendorId] empty = "All" = top). The UI scrolls, then calls [onAddScrolled]. */
    fun onVendorPicked(vendorId: String) {
        Napier.i(tag = TAG, message = "onVendorPicked(vendorId=$vendorId)")
        updateAdd { flow -> flow.copy(nav = flow.nav.pickVendor(vendorId, groupsOf(flow))) }
    }

    /** The UI finished the jump named by `PrinterAddState.scrollToRowId`. */
    fun onAddScrolled() = updateAdd { it.copy(nav = it.nav.scrolled()) }

    /**
     * Scroll report: ids of the rows currently visible at the top of step 1's list (generic row [GENERIC_ROW_ID], vendor headers
     * `PrinterAddState` group `headerId`, model ids). The topmost one decides which chip is selected. Ignored while a jump is pending.
     */
    fun onRowsInView(rowIds: List<String>) {
        val flow = internal.add ?: return
        if (flow.step != AddStep.Choose) return
        val next = flow.nav.inView(rowIds, groupsOf(flow))
        if (next != flow.nav) updateAdd { it.copy(nav = next) }
    }

    /**
     * The top "Custom" row: one generic printer preset is picked directly, several open the Custom sheet ([onCustomPickerDismissed] closes it).
     * Without a library: creates the generic printer.
     */
    fun onCustomClicked() {
        Napier.i(tag = TAG, message = "onCustomClicked")
        val flow = internal.add ?: return
        if (flow.step != AddStep.Choose || flow.creating) return
        val options = customOptions(flow)
        when {
            options == null -> onGenericPicked()
            options.size == 1 -> onModelPicked(options.single().id)
            options.size > 1 -> updateAdd { it.copy(nav = it.nav.openCustomPicker()) }
        }
    }

    fun onCustomPickerDismissed() {
        Napier.i(tag = TAG, message = "onCustomPickerDismissed")
        updateAdd { it.copy(nav = it.nav.closeCustomPicker()) }
    }

    /** The Custom section's rows whatever the search says; null = the library has no Custom section. */
    private fun customOptions(flow: AddFlow): List<AddModelRow>? =
        groupsOf(flow.copy(nav = CatalogNav())).firstOrNull { it.id == CUSTOM_VENDOR }?.models

    fun onModelPicked(modelId: String) {
        Napier.i(tag = TAG, message = "onModelPicked(modelId=$modelId)")
        val model = catalog.firstOrNull { it.key == modelId } ?: return
        val flow = internal.add ?: return
        if (flow.step != AddStep.Choose) return
        val variant = defaultVariant(model)
        // Keeps query and vendor in view: step 1 must look the same when the user comes back.
        val next = flow.copy(step = AddStep.Nozzle, model = model, variant = variant, nav = flow.nav.scrolled().closeCustomPicker())
        update { it.copy(add = next) }
        advance()
    }

    /** AC11: generic printer, then the editor opens on it. */
    fun onGenericPicked() {
        Napier.i(tag = TAG, message = "onGenericPicked")
        val flow = internal.add ?: return
        if (flow.step != AddStep.Choose || flow.creating) return
        update { it.copy(add = flow.copy(creating = true)) }
        scope.launch {
            repository.createCustom().fold(
                onSuccess = { created ->
                    onPrinterCreated(created.id)
                    update { it.copy(add = null) }
                    showToast(Strings.Printers.added(created.name))
                    if (!selectNew(created.id, editAfter = true, creating = true)) return@fold
                    openEditor(id = created.id, gcodeKey = null, creating = true)
                },
                onFailure = { fail(it) },
            )
        }
    }

    fun onNozzlePicked(optionId: String) {
        Napier.i(tag = TAG, message = "onNozzlePicked(optionId=$optionId)")
        val flow = internal.add ?: return
        val variant = optionId.toIntOrNull() ?: return
        if (flow.step != AddStep.Nozzle || flow.model == null || variant !in flow.model.entry.variants.indices) return
        update { it.copy(add = flow.copy(variant = variant, plate = null)) }
    }

    fun onPlatePicked(optionId: String) {
        Napier.i(tag = TAG, message = "onPlatePicked(optionId=$optionId)")
        val flow = internal.add ?: return
        if (flow.step != AddStep.Plate) return
        if (optionId !in platesOf(flow).orEmpty()) return
        update { it.copy(add = flow.copy(plate = optionId)) }
    }

    /** Footer button: "Next" (nozzle step with a plate step after it) or "Add printer". */
    fun onAddNext() {
        Napier.i(tag = TAG, message = "onAddNext")
        val flow = internal.add ?: return
        when (flow.step) {
            AddStep.Choose -> Unit
            AddStep.Nozzle -> if (platesOf(flow) != null) update { it.copy(add = flow.copy(step = AddStep.Plate, plate = flow.plate ?: defaultPlateOf(flow))) } else createFromFlow(flow)
            AddStep.Plate -> createFromFlow(flow)
        }
    }

    fun onAddBack() {
        Napier.i(tag = TAG, message = "onAddBack")
        val flow = internal.add ?: return
        if (flow.creating) return
        val previous = when (flow.step) {
            AddStep.Choose -> return
            AddStep.Plate -> if (flow.model != null && flow.model.entry.variants.size > 1) AddStep.Nozzle else if (flow.fromModel) return else AddStep.Choose
            AddStep.Nozzle -> if (flow.fromModel) return else AddStep.Choose
        }
        update { it.copy(add = if (previous == AddStep.Choose) flow.copy(step = AddStep.Choose, model = null, plate = null) else flow.copy(step = previous)) }
    }

    fun onAddCancelled() {
        Napier.i(tag = TAG, message = "onAddCancelled")
        if (internal.add?.creating == true) return
        update { it.copy(add = null) }
    }

    // ---- internals -------------------------------------------------------------------------------

    private fun defaultVariant(model: Model): Int {
        val variants = model.entry.variants
        return variants.indexOfFirst { it.nozzle == "0.4" }.takeIf { it >= 0 } ?: 0
    }

    /** After a model pick: the first step that needs a choice, or create at once when there is none. */
    private fun advance() {
        val flow = internal.add ?: return
        val model = flow.model ?: return
        when {
            model.entry.variants.size > 1 -> Unit
            platesOf(flow) != null -> update { it.copy(add = flow.copy(step = AddStep.Plate, plate = defaultPlateOf(flow))) }
            else -> createFromFlow(flow)
        }
    }

    /** Selectable plates of the chosen variant (library minus unsupported), null when there is no choice. */
    private fun platesOf(flow: AddFlow): List<String>? {
        val variant = flow.model?.entry?.variants?.getOrNull(flow.variant) ?: return null
        return variant.plates.takeIf { variant.multiPlate && it.size > 1 }
    }

    private fun defaultPlateOf(flow: AddFlow): String? {
        val variant = flow.model?.entry?.variants?.getOrNull(flow.variant) ?: return null
        return variant.defaultPlate.ifEmpty { null }?.takeIf { it in variant.plates } ?: variant.plates.firstOrNull()
    }

    private fun createFromFlow(flow: AddFlow) {
        val model = flow.model ?: return
        val variant = model.entry.variants.getOrNull(flow.variant) ?: return
        if (flow.creating) return
        update { it.copy(add = flow.copy(creating = true)) }
        val ref = LibraryRef(kind = LibraryKind.Machine, vendor = model.vendor.name, name = variant.name)
        scope.launch {
            repository.createFromLibrary(ref = ref, defaultPlate = flow.plate ?: defaultPlateOf(flow)).fold(
                onSuccess = { created ->
                    onPrinterCreated(created.id)
                    update { it.copy(add = null) }
                    selectNew(created.id, editAfter = false)
                    showToast(Strings.Printers.added(created.name))
                },
                onFailure = {
                    update { s -> s.copy(add = s.add?.copy(creating = false)) }
                    fail(it)
                },
            )
        }
    }

    private suspend fun select(id: String, carry: Carry = Carry.Discard) {
        Napier.i(tag = TAG, message = "Printer selected for the project: $id")
        repository.setActive(id).onFailure { fail(it); return }
        update { it.copy(selectedId = id) }
        onEvent(PrinterEvent.Selected(id = id, carry = carry))
    }

    /**
     * A just added / duplicated printer becomes the project's: while the project's printer has changes the same prompt as a row tap asks
     * first (project-changes AC9; the editor of a Generic printer then opens after the answer). False = the prompt is up, nothing switched.
     */
    private suspend fun selectNew(id: String, editAfter: Boolean, creating: Boolean = false): Boolean {
        if (internal.changes.isNotEmpty() && id != internal.selectedId) {
            val pending = pendingOf(id = id, editAfter = editAfter, creating = creating)
            update { it.copy(switchPending = pending) }
            return false
        }
        select(id)
        return true
    }

    private fun modified(id: String) = id == internal.selectedId && internal.changes.isNotEmpty()

    /** The profile change that writes project [changes] into a printer: a custom printer's nozzle has its own field. */
    private fun profileChange(summary: ProfileSummary, changes: Map<String, String>): ProfileChange {
        val custom = summary.isCustom
        return ProfileChange(
            name = null,
            defaultPlate = null,
            nozzle = if (custom) changes[PrinterSchema.NOZZLE_KEY]?.substringBefore(',')?.trim() else null,
            setValues = changes - if (custom) emptySet() else setOf(PrinterSchema.NOZZLE_KEY),
            resetKeys = emptySet(),
        )
    }

    /** The printer of a "Project only" printer: a custom printer from the snapshot (plus the project's changes with [withChanges]), named like the project's one. */
    private suspend fun createFromProjectOnly(only: ProjectOnly, withChanges: Boolean): ProfileSummary? {
        val values = if (withChanges) only.values + internal.changes else only.values
        val created = repository.createFromSnapshot(name = only.name, values = values).getOrElse {
            fail(it)
            return null
        }
        showToast(Strings.Changes.saved(created.name))
        return created
    }

    /** "Project only" Save: the snapshot becomes a printer and the project moves to it, its changes stay on top (project-changes AC17). */
    private suspend fun saveProjectOnly(only: ProjectOnly) {
        Napier.i(tag = TAG, message = "Saving project-only printer as a profile (${only.id})")
        val created = createFromProjectOnly(only, withChanges = false) ?: return
        repository.setActive(created.id).onFailure { fail(it) }
        update { it.copy(selectedId = created.id, projectOnly = null) }
        onPrinterCreated(created.id)
        onEvent(PrinterEvent.ProjectOnlySaved(oldId = only.id, id = created.id))
    }

    /** AC8 Save: writes the project's changes into the printer and clears them here. True when it went through. */
    private suspend fun saveChanges(summary: ProfileSummary): Boolean {
        Napier.i(tag = TAG, message = "Saving project changes into printer ${summary.id}")
        repository.update(id = summary.id, change = profileChange(summary, internal.changes)).onFailure {
            fail(it)
            return false
        }
        showToast(Strings.Changes.saved(summary.name))
        onEvent(PrinterEvent.Edited(id = summary.id, fromGcodeError = false, update = ChangesUpdate.Clear))
        return true
    }

    /** AC8 Save as new…: a copy "<name> copy" with profile + changes; the project switches to it and its changes are cleared. */
    private suspend fun saveAsNew(summary: ProfileSummary) {
        Napier.i(tag = TAG, message = "Saving project changes as a new printer (from ${summary.id})")
        val copy = repository.duplicate(summary.id).getOrElse {
            fail(it)
            return
        }
        repository.update(id = copy.id, change = profileChange(copy, internal.changes)).onFailure {
            repository.delete(copy.id)
            fail(it)
            return
        }
        showToast(Strings.Changes.savedAsNew(copy.name))
        select(id = copy.id, carry = Carry.Discard)
    }

    private suspend fun deletePrinter(id: String) {
        val name = internal.summaries.firstOrNull { it.id == id }?.name.orEmpty()
        val wasSelected = internal.selectedId == id
        repository.delete(id).fold(
            onSuccess = {
                val replacement = repository.activeId.value
                if (wasSelected) update { it.copy(selectedId = replacement) }
                showToast(Strings.Printers.deleted(name))
                onEvent(PrinterEvent.Removed(id = id, replacementId = replacement))
            },
            onFailure = { fail(it) },
        )
    }

    private fun fail(error: Throwable) {
        if (error is CancellationException) throw error
        Napier.w(tag = TAG, message = "Operation failed", throwable = error)
        showToast(Strings.Printers.FAILED)
    }

    private fun showToast(message: String) = update { it.copy(toast = ToastState(message = message, actionLabel = null, id = ++toastCounter)) }

    private suspend fun ensureIndex(): PrinterIndex? = indexLock.withLock {
        index?.let { return it }
        if (indexFailed) return null
        val started = timeSource.markNow()
        val loaded = repository.library().getOrNull()
        log("PK_TIMING printerIndexLoad ${started.elapsedNow().inWholeMilliseconds}")
        if (loaded == null) {
            indexFailed = true
        } else {
            index = loaded
            catalog = loaded.vendors.flatMap { v ->
                v.models.map { m -> Model(vendor = v, entry = m, key = "${v.name}|${m.name}") }
            }
            searchTexts = catalog.associate { it.key to "${it.vendor.display} ${it.entry.name}".lowercase() }
        }
        return loaded
    }

    private fun update(block: (Internal) -> Internal) {
        internal = block(internal)
        val rendered = render(internal)
        mutableState.value = rendered
        val add = rendered.add
        val started = internal.add?.startedAt
        if (!timingLogged && add != null && !add.loading && started != null && add.step == AddStep.Choose) {
            timingLogged = true
            log("PK_TIMING printerAddOpen ${started.elapsedNow().inWholeMilliseconds}")
        }
    }

    private fun updateAdd(block: (AddFlow) -> AddFlow) {
        val flow = internal.add ?: return
        update { it.copy(add = block(flow)) }
    }

    // ---- rendering -------------------------------------------------------------------------------

    private fun render(s: Internal): PrintersState {
        val only = projectOnlyRow(s)
        val onlyRow = only?.let {
            val modified = s.changes.isNotEmpty()
            PrinterRowState(
                id = it.id,
                title = it.name,
                subtitle = subtitleOfValues(declared = null, values = it.values + s.changes).full,
                selected = true,
                modifiedTag = null,
                modified = modified,
                canEdit = true,
                projectOnlyTag = Strings.Changes.PROJECT_ONLY,
                editA11y = "${Strings.Printers.EDIT_A11Y} ${it.name}",
                menuA11y = "${Strings.Printers.MENU_A11Y} ${it.name}",
                menuItems = buildList {
                    add(PrinterMenuItem(PrinterMenuAction.Save, Strings.Changes.MENU_SAVE, enabled = true, destructive = false))
                    if (modified) add(PrinterMenuItem(PrinterMenuAction.DiscardChanges, Strings.Changes.MENU_DISCARD, enabled = true, destructive = true))
                },
            )
        }
        val (userSummaries, systemSummaries) = s.summaries.partition { isUserPreset(it) }
        fun rowOf(p: ProfileSummary) = run {
            val locked = isLocked(p.id)
            val cards = cardsOf(p, s, locked)
            val sub = (if (p.id == s.selectedId && s.changes.isNotEmpty()) s.changedSubtitle else null) ?: s.subtitles[p.id]
            PrinterRowState(
                id = p.id,
                title = p.name,
                // AC8: the nozzle moves into the card.
                subtitle = (if (cards != null) sub?.bed else sub?.full).orEmpty(),
                selected = p.id == s.selectedId,
                cards = cards,
                canEdit = p.id == s.selectedId,
                modifiedTag = Strings.Changes.MODIFIED.takeIf { p.id == s.selectedId && s.changes.isNotEmpty() },
                modified = p.id == s.selectedId && s.changes.isNotEmpty(),
                editA11y = "${Strings.Printers.EDIT_A11Y} ${p.name}",
                menuA11y = "${Strings.Printers.MENU_A11Y} ${p.name}",
                menuItems = menuItems(p, s),
                locked = locked,
                proBadge = if (locked) pro?.badge() else null,
                lockedA11y = Strings.Pro.LOCKED_A11Y.takeIf { locked },
            )
        }
        val userRows = listOfNotNull(onlyRow) + userSummaries.map { rowOf(it) }
        val systemRows = systemSummaries.map { rowOf(it) }
        val rows = userRows + systemRows
        val sections = listOfNotNull(
            PrinterSection(id = "user", title = Strings.Printers.SECTION_USER, rows = userRows).takeIf { userRows.isNotEmpty() },
            PrinterSection(id = "system", title = Strings.Printers.SECTION_SYSTEM, rows = systemRows).takeIf { systemRows.isNotEmpty() },
        )
        return PrintersState(
            loaded = s.loaded,
            title = Strings.Printers.SHEET_TITLE,
            addA11y = Strings.Printers.ADD_A11Y,
            addMenu = de.crysxd.pocketknife.feature.profileimport.AddMenuState.of(
                addLabel = Strings.ProfileImport.ADD_PRINTER,
                // AC5: the badge on Add printer only while a printer model exists (the first one is free).
                addBadge = pro?.badge()?.takeIf { s.summaries.isNotEmpty() },
            ),
            editA11y = Strings.Printers.EDIT_A11Y,
            menuA11y = Strings.Printers.MENU_A11Y,
            rows = rows,
            sections = sections,
            switchPrompt = s.switchPending?.let { switchPromptOf(it, s) },
            empty = if (s.loaded && s.summaries.isEmpty() && only == null) {
                de.crysxd.pocketknife.feature.sheet.SheetEmptyState(
                    title = Strings.Printers.EMPTY_TITLE,
                    message = Strings.Printers.EMPTY_MESSAGE,
                    primaryLabel = Strings.Printers.EMPTY_BUTTON,
                    secondaryLabel = Strings.ProfileImport.EMPTY_BUTTON,
                )
            } else {
                null
            },
            confirm = s.confirm?.let { confirmOf(it, s) },
            add = s.add?.let { renderAdd(it, s) },
            editor = s.editor,
            toast = s.toast,
            projectCards = rows.firstOrNull { it.selected }?.cards,
        )
    }

    // ---- cards on the selected row (nozzle-and-plate spec AC8 to AC10) -----------------

    /** The two cards of the selected library printer's row; null = none (another row, a custom printer, the library is not read yet). */
    private fun cardsOf(p: ProfileSummary, s: Internal, locked: Boolean): PrinterRowCards? {
        if (p.id != s.selectedId || p.isCustom) return null
        val info = s.cardInfo?.takeIf { it.printerId == p.id } ?: return null
        val choices = info.choices
        // AC9: the picked size shows at once; a locked printer (AC18) cannot be changed.
        val sizeId = s.nozzlePicked ?: choices.currentId
        val sizeVariant = choices.options.firstOrNull { it.id == sizeId }?.variant ?: choices.currentVariant
        val canPickSize = choices.options.size > 1 && !locked
        val plate = plateOf(p, s, info)
        val canPickPlate = info.plates.size > 1 && !locked
        return PrinterRowCards(
            nozzle = RowCard(
                value = Strings.Printers.nozzleLabel(sizeId),
                subtitle = sizeVariant.typeLabel(),
                options = if (canPickSize) {
                    choices.options.map { o ->
                        val variant = if (o.id == choices.currentId) choices.currentVariant else o.variant
                        RowCardOption(id = o.id, label = Strings.Printers.nozzleOption(nozzle = o.id, type = variant.typeLabel()), selected = o.id == sizeId)
                    }
                } else {
                    emptyList()
                },
                look = if (sizeVariant.nozzleType.contains("steel")) LOOK_STEEL else LOOK_BRASS,
                enabled = !s.nozzleBusy,
                size = sizeId.toFloatOrNull() ?: 0f,
            ),
            plate = RowCard(
                value = Strings.Printers.plateValue(plate),
                subtitle = Strings.Printers.CARD_BED_SURFACE,
                options = if (canPickPlate) info.plates.map { RowCardOption(id = it, label = Strings.Printers.plateValue(it), selected = it == plate) } else emptyList(),
                look = plateLook(plate),
                enabled = true,
            ),
        )
    }

    /** AC11: the project's plate type, else the printer's default, else the library variant's (also for a printer without a choice). */
    private fun plateOf(p: ProfileSummary, s: Internal, info: CardInfo): String {
        val variant = info.choices.currentVariant
        val own = variant.defaultPlate.ifEmpty { null } ?: variant.plates.firstOrNull()
        // Same order as the slice config, so the card never names another plate than the G-code uses.
        val effective = ProjectPlateType.effective(plateOverride = null, projectPlate = s.projectPlate, printerDefault = p.defaultPlate, offered = info.plates)
        return effective ?: own ?: FilamentSchema.plates.first().id
    }

    private fun plateLook(plate: String): String = when {
        plate.contains("Textured") -> LOOK_TEXTURED
        plate.contains("Cool") -> LOOK_COOL
        else -> LOOK_SMOOTH
    }

    private suspend fun cardInfoOf(id: String): CardInfo? {
        val summary = repository.profiles.value.firstOrNull { it.id == id } ?: return null
        if (summary.isCustom) return null
        val choices = nozzleSwitch.choicesOf(id) ?: return null
        return CardInfo(printerId = id, choices = choices, plates = repository.platesOf(id))
    }

    /** Reads the selected printer's card data (library, so asynchronous) and renders it. */
    private fun refreshCards() {
        val id = internal.selectedId
        scope.launch {
            val info = id?.let { cardInfoOf(it) }
            update { if (it.selectedId == id && !it.nozzleBusy) it.copy(cardInfo = info) else it }
        }
    }

    /**
     * AC9: nozzle pick on the selected row's card = the Process sheet switch (AC2 to AC4, AC6, AC7): the printer is re-based at once, no confirm, no
     * toast; the card shows the picked size at once and is disabled while it runs. The project follows (print profile, filaments, stale result).
     */
    fun onRowNozzlePicked(printerId: String, sizeId: String) {
        Napier.i(tag = TAG, message = "onRowNozzlePicked(sizeId=$sizeId)")
        pickNozzle(printerId = printerId, sizeId = sizeId, onFailed = { showToast(Strings.Prints.NOZZLE_FAILED) })
    }

    private fun pickNozzle(printerId: String, sizeId: String, onFailed: () -> Unit) {
        val info = internal.cardInfo?.takeIf { it.printerId == printerId && printerId == internal.selectedId } ?: return
        if (isLocked(printerId)) return
        // AC6: the selected size, an unknown one and a second pick while the first re-base runs do nothing.
        if (internal.nozzleBusy || sizeId == info.choices.currentId || sizeId !in info.choices.ids || info.choices.options.size < 2) return
        update { it.copy(nozzleBusy = true, nozzlePicked = sizeId) }
        scope.launch {
            val result = nozzleSwitch.switchFollowing(printerId = printerId, sizeId = sizeId) { onEvent(PrinterEvent.NozzleSwitched(printerId = printerId)) }
            result.onFailure { error ->
                if (error is CancellationException) throw error
                // AC7: nothing changed.
                Napier.w(tag = TAG, message = "Changing the nozzle failed", throwable = error)
                update { it.copy(nozzleBusy = false, nozzlePicked = null) }
                onFailed()
                return@launch
            }
            val fresh = cardInfoOf(printerId)
            update { it.copy(cardInfo = if (it.selectedId == printerId) fresh else it.cardInfo, nozzleBusy = false, nozzlePicked = null) }
        }
    }

    /**
     * The Process sheet's Nozzle card (nozzle-and-plate AC2): the same path as the Printer tab's card, for the project's printer; a failure
     * (AC7) is reported to [onFailed] (the Process sheet's toast) instead of this sheet's.
     */
    internal fun pickProjectNozzle(sizeId: String, onFailed: () -> Unit) {
        internal.selectedId?.let { pickNozzle(printerId = it, sizeId = sizeId, onFailed = onFailed) }
    }

    /** The Process sheet's Bed surface card (nozzle-and-plate AC12): the same path as the Printer tab's card, for the project's printer. */
    internal fun pickProjectPlate(plateId: String) {
        internal.selectedId?.let { pickPlate(printerId = it, plateId = plateId) }
    }

    /**
     * AC9 / AC12: plate pick on the card: the project's plate type and the printer's default plate at once (no editor, no Done). Neither marks the
     * printer "Modified" nor is a project change.
     */
    fun onRowPlatePicked(printerId: String, plateId: String) {
        Napier.i(tag = TAG, message = "onRowPlatePicked(plateId=$plateId)")
        pickPlate(printerId = printerId, plateId = plateId)
    }

    private fun pickPlate(printerId: String, plateId: String) {
        val info = internal.cardInfo?.takeIf { it.printerId == printerId && printerId == internal.selectedId } ?: return
        if (isLocked(printerId) || plateId !in info.plates) return
        val summary = internal.summaries.firstOrNull { it.id == printerId } ?: return
        if (plateOf(summary, internal, info) == plateId) return
        scope.launch {
            repository.update(id = printerId, change = ProfileChange.plate(plateId)).onFailure {
                fail(it)
                return@launch
            }
            onEvent(PrinterEvent.PlateChosen(plateId))
            update { it.copy(projectPlate = plateId) }
        }
    }

    /** Orca's "User presets": custom, or a library printer the user made their own (saved changes, renamed, a duplicate). */
    private fun isUserPreset(p: ProfileSummary): Boolean {
        val base = p.base ?: return true
        if (p.overrideCount > 0) return true
        // As added: the model name, or the store's " 2" / " 3" for a second one (Add with other nozzle).
        val model = NameRules.modelName(base.name)
        return p.name != model && !(p.name.startsWith("$model ") && p.name.removePrefix("$model ").all { it.isDigit() })
    }

    private fun menuItems(p: ProfileSummary, s: Internal): List<PrinterMenuItem> {
        val items = mutableListOf<PrinterMenuItem>()
        if (isLocked(p.id)) {
            // AC18: a locked printer can only be deleted from here (settings export still covers it).
            val only = s.summaries.size < 2
            return listOf(
                PrinterMenuItem(PrinterMenuAction.Delete, if (only) Strings.Printers.MENU_DELETE_ONLY else Strings.Printers.MENU_DELETE, enabled = !only, destructive = true),
            )
        }
        if (p.id == s.selectedId && s.changes.isNotEmpty()) {
            items += PrinterMenuItem(PrinterMenuAction.Save, Strings.Changes.MENU_SAVE, enabled = true, destructive = false)
            items += PrinterMenuItem(PrinterMenuAction.SaveAsNew, Strings.Changes.MENU_SAVE_AS_NEW, enabled = true, destructive = false)
            items += PrinterMenuItem(PrinterMenuAction.DiscardChanges, Strings.Changes.MENU_DISCARD, enabled = true, destructive = true)
        }
        items += PrinterMenuItem(PrinterMenuAction.Duplicate, Strings.Printers.MENU_DUPLICATE, enabled = true, destructive = false)
        if (canAddOtherNozzle(p)) {
            items += PrinterMenuItem(PrinterMenuAction.AddOtherNozzle, Strings.Printers.MENU_ADD_OTHER_NOZZLE, enabled = true, destructive = false)
        }
        if (!p.isCustom && p.overrideCount > 0) {
            items += PrinterMenuItem(PrinterMenuAction.ResetToLibrary, Strings.Printers.MENU_RESET, enabled = true, destructive = false)
        }
        val only = s.summaries.size < 2
        items += PrinterMenuItem(
            action = PrinterMenuAction.Delete,
            label = if (only) Strings.Printers.MENU_DELETE_ONLY else Strings.Printers.MENU_DELETE,
            enabled = !only,
            destructive = true,
        )
        return items
    }

    private fun canAddOtherNozzle(p: ProfileSummary): Boolean {
        val base = p.base ?: return false
        return catalog.any { m -> m.vendor.name == base.vendor && m.entry.variants.size > 1 && m.entry.variants.any { it.name == base.name } }
    }

    private fun confirmOf(c: Confirm, s: Internal): PrinterConfirmState? {
        val summary = s.summaries.firstOrNull { it.id == c.id } ?: return null
        return when (c) {
            is Confirm.Delete -> PrinterConfirmState(
                printerId = c.id,
                title = Strings.Printers.deleteTitle(summary.name),
                message = Strings.Printers.DELETE_MESSAGE,
                confirm = Strings.Printers.DELETE_CONFIRM,
                cancel = Strings.Printers.CANCEL,
                destructive = true,
            )
            is Confirm.Reset -> PrinterConfirmState(
                printerId = c.id,
                title = Strings.Printers.resetTitle(summary.name),
                message = listOfNotNull(
                    Strings.Printers.resetMessage(summary.overrideCount),
                    Strings.Changes.resetProjectNote(s.changes.size).takeIf { c.id == s.selectedId && s.changes.isNotEmpty() },
                ).joinToString(separator = " "),
                confirm = Strings.Printers.RESET_CONFIRM,
                cancel = Strings.Printers.KEEP,
                destructive = true,
            )
        }
    }

    private suspend fun pendingOf(id: String, editAfter: Boolean, creating: Boolean = false): PendingSwitch = PendingSwitch(
        id = id,
        editAfter = editAfter,
        creating = creating,
        groups = ChangeList.sections(
            kind = ChangeKind.Printer,
            changes = internal.changes,
            saved = savedOf(null).orEmpty(),
            newSaved = savedOf(id),
            newName = internal.summaries.firstOrNull { it.id == id }?.name.orEmpty(),
        ),
    )

    private suspend fun discardPendingOf(id: String): PendingSwitch = PendingSwitch(
        id = id,
        editAfter = false,
        discard = true,
        groups = ChangeList.sections(
            kind = ChangeKind.Printer,
            changes = internal.changes,
            saved = savedOf(null).orEmpty(),
            newSaved = null,
            newName = "",
        ),
    )

    private fun switchPromptOf(pending: PendingSwitch, s: Internal): SwitchPromptState {
        val name = projectOnlyRow(s)?.name ?: s.summaries.firstOrNull { it.id == s.selectedId }?.name.orEmpty()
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

    private fun renderAdd(flow: AddFlow, s: Internal): PrinterAddState {
        val model = flow.model
        val steps = stepsOf(flow)
        val stepNumber = steps.indexOf(flow.step).coerceAtLeast(0) + 1
        val loading = index == null && !indexFailed
        val title = when (flow.step) {
            AddStep.Choose -> Strings.Printers.ADD_TITLE_CHOOSE
            AddStep.Nozzle -> Strings.Printers.ADD_TITLE_NOZZLE
            AddStep.Plate -> Strings.Printers.ADD_TITLE_PLATE
        }
        val last = flow.step == steps.last()
        val firstStep = flow.step == steps.first()
        // Step 1's data stays rendered on later steps: the list under the pushed pages keeps its scroll position.
        val groups = if (!loading) groupsOf(flow) else emptyList()
        return PrinterAddState(
            step = flow.step,
            stepNumber = stepNumber,
            stepCount = steps.size,
            stepLabel = Strings.Printers.step(stepNumber, steps.size),
            title = title,
            query = flow.nav.query,
            searchPlaceholder = Strings.Printers.SEARCH_PLACEHOLDER,
            vendorChips = if (!loading && !indexFailed) chipsOf(flow, groups) else emptyList(),
            scrollToRowId = flow.nav.scrollTo,
            groups = groups,
            genericTitle = Strings.Printers.GENERIC_TITLE,
            genericSubtitle = Strings.Printers.GENERIC_SUBTITLE,
            customPicker = if (flow.step == AddStep.Choose && !flow.creating) flow.nav.customPicker(title = Strings.Printers.GENERIC_TITLE, options = customOptions(flow).orEmpty()) else null,
            loading = loading,
            error = Strings.Printers.LIBRARY_FAILED.takeIf { indexFailed },
            noResults = Strings.Printers.NO_RESULTS.takeIf { !loading && !indexFailed && groups.isEmpty() },
            clearSearchLabel = Strings.Printers.CLEAR_SEARCH,
            nozzles = if (flow.step == AddStep.Nozzle && model != null) nozzlesOf(flow, model, s) else emptyList(),
            plates = if (flow.step == AddStep.Plate) platesState(flow) else emptyList(),
            primaryButton = if (flow.step == AddStep.Choose) null else ButtonState(label = if (last) Strings.Printers.ADD_BUTTON else Strings.Printers.NEXT, enabled = !flow.creating),
            backVisible = !firstStep,
            backLabel = Strings.Printers.BACK,
            cancelLabel = Strings.Printers.CANCEL,
            creating = flow.creating,
        )
    }

    /** The steps this flow goes through (step 1 is absent after "Add with other nozzle"). */
    private fun stepsOf(flow: AddFlow): List<AddStep> {
        val model = flow.model
        val steps = mutableListOf<AddStep>()
        if (!flow.fromModel) steps += AddStep.Choose
        // Step 1 does not know the model yet: it shows the longest path ("Step 1 of 3"), later steps count what is left.
        if (model == null) return listOf(AddStep.Choose, AddStep.Nozzle, AddStep.Plate)
        if (model.entry.variants.size > 1) steps += AddStep.Nozzle
        if (platesOf(flow) != null) steps += AddStep.Plate
        return steps.ifEmpty { listOf(AddStep.Choose) }
    }

    private fun chipsOf(flow: AddFlow, groups: List<AddVendorGroup>): List<AddChip> = flow.nav.chips(groups, Strings.Printers.CHIP_ALL)

    private fun groupsOf(flow: AddFlow): List<AddVendorGroup> {
        val words = SearchWords(flow.nav.query)
        // One pass over the catalog, not one per vendor.
        val byVendor = catalog.filter { words.matches(searchTexts[it.key].orEmpty()) }.groupBy { it.vendor }
        val out = mutableListOf<AddVendorGroup>()
        for (vendor in index?.vendors.orEmpty()) {
            val models = byVendor[vendor].orEmpty().filter { it.vendor === vendor }
            if (models.isEmpty()) continue
            out += AddVendorGroup(
                id = vendor.name,
                title = vendor.display,
                header = vendor.display.uppercase(),
                headerId = headerRowId(vendor.name),
                models = models.map { AddModelRow(id = it.key, title = it.entry.name, subtitle = Strings.Printers.nozzleSizes(it.entry.variants.map { v -> v.nozzle })) },
            )
        }
        // The Custom vendor is the last section.
        return out.customLast()
    }

    private fun nozzlesOf(flow: AddFlow, model: Model, s: Internal): List<NozzleOption> {
        val taken = s.summaries.mapNotNull { it.base?.name }.toSet()
        return model.entry.variants.mapIndexed { i, v ->
            val hint = v.nozzleHint()
            val added = Strings.Printers.ALREADY_ADDED.takeIf { v.name in taken }
            NozzleOption(
                id = i.toString(),
                label = Strings.Printers.nozzleLabel(v.nozzle),
                hint = hint,
                selected = i == flow.variant,
                alreadyAdded = added,
                detail = Strings.dotted(hint, added).ifEmpty { null },
            )
        }
    }

    private fun platesState(flow: AddFlow): List<PlateOption> {
        val plates = platesOf(flow).orEmpty()
        val default = defaultPlateOf(flow)
        val chosen = flow.plate ?: default
        return plates.map { PlateOption(id = it, label = it, hint = Strings.Printers.PLATE_DEFAULT.takeIf { _ -> it == default }, selected = it == chosen) }
    }

    /** Nozzle + bed of every printer from its resolved config (a suspend read, so it follows the list emission). */
    private suspend fun refreshSubtitles(summaries: List<ProfileSummary>): Map<String, RowSubtitle> = summaries.associate { p ->
        p.id to subtitleOf(p, repository.resolve(p.id).getOrNull()?.values.orEmpty())
    }

    private fun subtitleOf(p: ProfileSummary, values: Map<String, String>): RowSubtitle =
        subtitleOfValues(declared = p.nozzle?.takeIf { p.isCustom && "nozzle_diameter" !in internal.changes }, values = values)

    private fun subtitleOfValues(declared: String?, values: Map<String, String>): RowSubtitle {
        val bed = PrinterGeometry.bed(values)
        val nozzle = declared ?: PrinterGeometry.nozzle(values)
        val width = bed.width.roundToInt()
        val depth = bed.depth.roundToInt()
        val height = bed.height.roundToInt()
        return RowSubtitle(
            full = Strings.Printers.subtitle(nozzle = nozzle, width = width, depth = depth, height = height),
            bed = Strings.Printers.subtitle(nozzle = "", width = width, depth = depth, height = height),
        )
    }

    init {
        scope.launch {
            repository.load()
            repository.profiles.collect { summaries ->
                update { it.copy(loaded = true, summaries = summaries, selectedId = it.selectedId ?: repository.activeId.value) }
                val subtitles = refreshSubtitles(summaries)
                update { it.copy(subtitles = subtitles) }
                refreshCards()
                // The row menus are synchronous: "Add with other nozzle" needs the library catalog, so read it once a library printer exists.
                if (index == null && !indexFailed && summaries.any { !it.isCustom }) {
                    scope.launch {
                        ensureIndex()
                        update { it }
                    }
                }
            }
        }
    }

    override fun close() {
        editorSession = null
        super.close()
    }

    private companion object {
        const val TAG = "PrintersViewModel"
        const val LOOK_BRASS = "brass"
        const val LOOK_STEEL = "steel"
        const val LOOK_TEXTURED = "textured"
        const val LOOK_COOL = "cool"
        const val LOOK_SMOOTH = "smooth"
    }
}
