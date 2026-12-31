package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.core.platformDecimalSeparator
import de.crysxd.pocketknife.feature.pro.ProAccess
import de.crysxd.pocketknife.feature.pro.ProFeature
import de.crysxd.pocketknife.settings.schema.View
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

/**
 * Host of one editing session: `state` + intent functions, a thin wrapper
 * around the pure [Reducer] and [Projector]. Owned by a feature view model; [scope] must be single threaded
 * (the view model's main scope): intents and the save completion update the state without locking.
 * Swift-facing: plain functions with primitive arguments, no generics, no default arguments.
 */
class SettingsEditor internal constructor(
    private val scope: CoroutineScope,
    schema: CompiledSchema,
    session: EditSession,
    decimalSeparator: Char,
) {
    internal constructor(scope: CoroutineScope, schema: CompiledSchema, session: EditSession) :
        this(scope = scope, schema = schema, session = session, decimalSeparator = platformDecimalSeparator())

    private val schema = schema
    private val formatting = Formatting(decimalSeparator)
    private val session: EditSession = session
    private val context = EditContext(schema = schema, session = session, formatting = formatting)
    private val reducer = Reducer(context)
    private val projector = Projector(context)

    private var model: EditorModel = reducer.initial()
    private val mutableState = MutableStateFlow(projector.project(model))
    val state: StateFlow<EditState> = mutableState

    /** AC7: set by [gateAdvanced]; null = Advanced is not gated (printer / filament editors, tests). */
    private var pro: ProAccess? = null

    init {
        Napier.i(tag = TAG, message = "Settings editor opened (${session::class.simpleName}, ${model.draft.size} values)")
    }

    private fun update(timing: String? = null, transform: (EditorModel) -> EditorModel) {
        val started = if (timing != null && EditorTiming.enabled) TimeSource.Monotonic.markNow() else null
        val before = model
        val next = transform(before)
        if (next == before) return
        model = next
        mutableState.value = projector.project(next)
        if (started != null) EditorTiming.report(kind = timing!!, elapsed = started.elapsedNow())
    }

    /**
     * AC5 / AC7: the Advanced segment, Advanced-only search results and the jump to an Advanced-only section go through the Pro gate and show the
     * badge while [pro] says so (Free and Trial). Used by the print profile editor only; the printer and filament editors stay free.
     */
    fun gateAdvanced(pro: ProAccess) {
        this.pro = pro
        applyBadge(pro)
        scope.launch {
            pro.state.collect {
                if (this@SettingsEditor.pro === pro && applyBadge(pro)) mutableState.value = projector.project(model)
            }
        }
    }

    private fun applyBadge(pro: ProAccess): Boolean {
        val badge = pro.badge()
        // AC19: Free after having been entitled can open Advanced, but its rows are read-only.
        val readOnly = pro.state.value.let { it.lapsed && !it.entitled }
        if (context.proBadge == badge && context.proReadOnly == readOnly) return false
        context.proBadge = badge
        context.proReadOnly = readOnly
        mutableState.value = projector.project(model)
        return true
    }

    /** Runs [change] now, or after the paywall granted Pro (Free). */
    private fun whenAdvancedAllowed(needed: Boolean, change: () -> Unit) {
        val gate = pro?.gate
        // AC19: after a lapse Advanced opens (read-only), nothing to ask.
        if (!needed || gate == null || context.proReadOnly) {
            change()
            return
        }
        gate.request(ProFeature.AdvancedPrintSettings) { change() }
    }

    /** AC19: a tap on an Advanced row that is read-only after a lapse asks the paywall (the row changes nothing, Pro makes it editable at once). */
    fun onProLockedTapped(rowId: String) {
        Napier.i(tag = TAG, message = "onProLockedTapped(rowId=$rowId)")
        if (schema.fieldsById[rowId]?.let { context.proLocked(it) } != true) return
        pro?.gate?.request(ProFeature.AdvancedPrintSettings) {}
    }

    fun onModeChanged(simple: Boolean) {
        Napier.i(tag = TAG, message = "onModeChanged(simple=$simple)")
        whenAdvancedAllowed(needed = !simple && model.mode == EditMode.Simple) { update { reducer.modeChanged(it, simple) } }
    }

    fun onTextChanged(rowId: String, text: String) = update(timing = "row") { reducer.textChanged(it, rowId, text) }

    fun onTextCommitted(rowId: String) {
        Napier.i(tag = TAG, message = "onTextCommitted(rowId=$rowId)")
        update { reducer.textCommitted(it, rowId) }
    }

    fun onToggled(rowId: String, on: Boolean) {
        Napier.i(tag = TAG, message = "onToggled(rowId=$rowId, on=$on)")
        update { reducer.toggled(it, rowId, on) }
    }

    fun onPickerOpened(rowId: String) {
        Napier.i(tag = TAG, message = "onPickerOpened(rowId=$rowId)")
        update { reducer.pickerOpened(it, rowId) }
    }

    fun onOptionPicked(optionId: String) {
        Napier.i(tag = TAG, message = "onOptionPicked(optionId=$optionId)")
        update { reducer.optionPicked(it, optionId) }
    }

    /** Native option menu of a non-searchable Pick row (`EditRow.options`): writes the option, no picker state. */
    fun onOptionChosen(rowId: String, optionId: String) {
        Napier.i(tag = TAG, message = "onOptionChosen(rowId=$rowId, optionId=$optionId)")
        update { reducer.optionChosen(it, rowId, optionId) }
    }

    /** Search field of a searchable picker sheet: filters the options in state (label and description, case insensitive). */
    fun onPickerQueryChanged(query: String) = update { reducer.pickerQueryChanged(it, query) }

    fun onPickerDismissed() {
        Napier.i(tag = TAG, message = "onPickerDismissed")
        update { reducer.pickerDismissed(it) }
    }

    /** Marker of a row (`EditRow.marker`): Unsaved = undo to the saved value at once, Library = asks, then resets to the library value. */
    fun onMarkerTapped(rowId: String) {
        Napier.i(tag = TAG, message = "onMarkerTapped(rowId=$rowId)")
        update { reducer.markerTapped(it, rowId) }
    }

    /** Undo of one unsaved change without a prompt (what `onMarkerTapped` does for an unsaved row). */
    fun onUndoField(rowId: String) {
        Napier.i(tag = TAG, message = "onUndoField(rowId=$rowId)")
        update { reducer.undoRequested(it, rowId) }
    }

    fun onResetFieldRequested(rowId: String) {
        Napier.i(tag = TAG, message = "onResetFieldRequested(rowId=$rowId)")
        update { reducer.resetFieldRequested(it, rowId) }
    }

    fun onResetSection(sectionId: String) {
        Napier.i(tag = TAG, message = "onResetSection(sectionId=$sectionId)")
        update { reducer.resetSectionRequested(it, sectionId) }
    }

    /** Reload button of a group header (Scroll editors): asks, then resets that group's fields to the library values. */
    fun onResetGroup(groupId: String) {
        Napier.i(tag = TAG, message = "onResetGroup(groupId=$groupId)")
        update { reducer.resetGroupRequested(it, groupId) }
    }

    fun onResetAll() {
        Napier.i(tag = TAG, message = "onResetAll")
        update { reducer.resetAllRequested(it) }
    }

    fun onAreaAdded(rowId: String) {
        Napier.i(tag = TAG, message = "onAreaAdded(rowId=$rowId)")
        update { reducer.areaAdded(it, rowId) }
    }

    /** [cell] is "x", "y", "w" or "d". */
    fun onAreaCellChanged(rowId: String, index: Int, cell: String, text: String) =
        update { reducer.areaCellChanged(it, rowId, index, cell, text) }

    fun onAreaRemoved(rowId: String, index: Int) {
        Napier.i(tag = TAG, message = "onAreaRemoved(rowId=$rowId, index=$index)")
        update { reducer.areaRemoved(it, rowId, index) }
    }

    fun onAutoCleared(rowId: String) {
        Napier.i(tag = TAG, message = "onAutoCleared(rowId=$rowId)")
        update { reducer.autoCleared(it, rowId) }
    }

    fun onColourPicked(rowId: String, hex: String) {
        Napier.i(tag = TAG, message = "onColourPicked(rowId=$rowId, hex=$hex)")
        update { reducer.colourPicked(it, rowId, hex) }
    }

    /** Direct-section launch: opens [id] as the root page, without a menu behind it (Cancel / Done close the editor). */
    fun onOpenedDirect(id: String) {
        Napier.i(tag = TAG, message = "onOpenedDirect(id=$id)")
        update { reducer.openDirect(it, id) }
    }

    fun onSectionOpened(id: String) {
        Napier.i(tag = TAG, message = "onSectionOpened(id=$id)")
        update { reducer.sectionOpened(it, id) }
    }

    /** Rendering decision only: the UI is wide enough for the two-pane layout (tablet, large window). */
    fun onLayoutChanged(wide: Boolean) = update { reducer.layoutChanged(it, wide) }

    fun onBackToMenu() {
        Napier.i(tag = TAG, message = "onBackToMenu")
        update { reducer.backToMenu(it) }
    }

    fun onJump(id: String) {
        Napier.i(tag = TAG, message = "onJump(id=$id)")
        // A jump to a section without Simple rows switches to Advanced: gated like the segment.
        val switches = reducer.jump(model, id).mode == EditMode.Advanced && model.mode == EditMode.Simple
        whenAdvancedAllowed(needed = switches) { update { reducer.jump(it, id) } }
    }

    /** Topmost group (Pages) or section (Scroll) at the top of the list; the UI calls it only when that changes. */
    fun onGroupInView(id: String) = update { reducer.groupInView(it, id) }

    fun onScrolled() = update { reducer.scrolled(it) }

    /** Debug performance run (`editorAutoScroll`): the UI scrolls programmatically while `EditState.debugAutoScroll` is set. */
    fun onDebugScrollRequested() = update { reducer.debugScrollRequested(it) }

    fun onDebugScrollFinished() = update { reducer.debugScrollFinished(it) }

    fun onCancel() {
        Napier.i(tag = TAG, message = "onCancel")
        update { reducer.cancel(it) }
    }

    fun onClosed() {
        Napier.i(tag = TAG, message = "onClosed")
        update { reducer.closed(it) }
    }

    /** Confirm button of the open prompt; a failed save is retried. */
    fun onPromptConfirmed() {
        Napier.i(tag = TAG, message = "onPromptConfirmed")
        val retry = model.prompt is Prompt.SaveFailed
        update { reducer.promptConfirmed(it) }
        if (retry) onSave()
    }

    /** Cancel button of the open prompt. */
    fun onPromptDismissed() {
        Napier.i(tag = TAG, message = "onPromptDismissed")
        update { reducer.promptDismissed(it) }
    }

    /** Runs [EditSession.save] once; success closes the editor, failure keeps the draft and prompts. */
    fun onSave() {
        Napier.i(tag = TAG, message = "onSave")
        if (!context.canSave(model)) return
        val changes = context.changes(model)
        val name = model.name
        Napier.i(tag = TAG, message = "Saving ${session::class.simpleName}: ${changes.size} changed keys (${changes.keys.take(MAX_LOGGED_KEYS).joinToString()}${if (changes.size > MAX_LOGGED_KEYS) ", ..." else ""})")
        update { reducer.saveStarted(it) }
        scope.launch {
            val result = try {
                session.save(changes = changes, name = name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            result.fold(
                onSuccess = { Napier.i(tag = TAG, message = "Saved ${session::class.simpleName}") },
                onFailure = { Napier.w(tag = TAG, message = "Saving ${session::class.simpleName} failed", throwable = it) },
            )
            update { reducer.saveFinished(it, result) }
        }
    }

    // ---- G-code editor (AC15 to AC17) ----

    fun onGcodeEditRequested(rowId: String) {
        Napier.i(tag = TAG, message = "onGcodeEditRequested(rowId=$rowId)")
        update { reducer.gcodeEditRequested(it, rowId) }
    }

    /** The native text view reports its text on every change (it is not re-fed unless `revision` changes). */
    fun onGcodeChanged(text: String) = update { reducer.gcodeChanged(it, text) }

    /** Chip / info row tapped; [cursor] is the UTF-16 offset in the view's text. */
    fun onGcodeInsert(insert: String, cursor: Int) {
        Napier.i(tag = TAG, message = "onGcodeInsert(cursor=$cursor)")
        update { reducer.gcodeInsert(it, insert, cursor) }
    }

    fun onGcodeInfoToggled() {
        Napier.i(tag = TAG, message = "onGcodeInfoToggled")
        update { reducer.gcodeInfoToggled(it) }
    }

    /** Info sheet closed (Done, swipe, row inserted). Idempotent, unlike [onGcodeInfoToggled]. */
    fun onGcodeInfoDismissed() {
        Napier.i(tag = TAG, message = "onGcodeInfoDismissed")
        update { reducer.gcodeInfoDismissed(it) }
    }

    fun onGcodeSaved() {
        Napier.i(tag = TAG, message = "onGcodeSaved")
        update { reducer.gcodeSaved(it) }
    }

    // ---- help, search, unit switch ----

    fun onHelpOpened(rowId: String) {
        Napier.i(tag = TAG, message = "onHelpOpened(rowId=$rowId)")
        update { reducer.helpOpened(it, rowId) }
    }

    fun onHelpDismissed() {
        Napier.i(tag = TAG, message = "onHelpDismissed")
        update { reducer.helpDismissed(it) }
    }

    fun onSearchOpened() {
        Napier.i(tag = TAG, message = "onSearchOpened")
        update { reducer.searchOpened(it) }
    }

    fun onSearchQueryChanged(query: String) = update(timing = "search") { reducer.searchQueryChanged(it, query) }

    fun onSearchClosed() {
        Napier.i(tag = TAG, message = "onSearchClosed")
        update { reducer.searchClosed(it) }
    }

    fun onSearchResultPicked(rowId: String) {
        Napier.i(tag = TAG, message = "onSearchResultPicked(rowId=$rowId)")
        val advancedOnly = schema.fieldsById[rowId]?.view == View.Advanced && model.mode == EditMode.Simple
        whenAdvancedAllowed(needed = advancedOnly) { update { reducer.searchResultPicked(it, rowId) } }
    }

    fun onUnitSwitched(rowId: String) {
        Napier.i(tag = TAG, message = "onUnitSwitched(rowId=$rowId)")
        update { reducer.unitSwitched(it, rowId) }
    }

    private companion object {
        const val TAG = "SettingsEditor"
        const val MAX_LOGGED_KEYS = 20
    }
}
