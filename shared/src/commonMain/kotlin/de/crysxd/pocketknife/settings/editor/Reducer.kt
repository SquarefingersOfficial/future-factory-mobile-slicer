package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.settings.gcode.GcodeText
import de.crysxd.pocketknife.settings.schema.Auto
import de.crysxd.pocketknife.settings.schema.Field
import de.crysxd.pocketknife.settings.schema.FloatOrPercent
import de.crysxd.pocketknife.settings.schema.Rect
import de.crysxd.pocketknife.settings.schema.Value
import de.crysxd.pocketknife.settings.schema.View
import de.crysxd.pocketknife.settings.schema.innermost
import kotlin.math.pow
import kotlin.math.round

private const val NEW_AREA_SIZE = 20.0
private const val PERCENT_MIN = 10.0
private const val PERCENT_MAX = 500.0

/**
 * Pure intent handling: `(EditorModel, intent) -> EditorModel`. No coroutines, no state; [SettingsEditor] owns
 * the flow and the save effect. Intents on rows that are not editable are ignored.
 */
internal class Reducer(private val ctx: EditContext) {
    fun initial(): EditorModel = EditorModel(
        draft = ctx.current,
        mixed = ctx.session.mixedKeys,
        name = ctx.session.name,
        inputs = emptyMap(),
        areaInputs = emptyMap(),
        mode = EditMode.Simple,
        nav = if (ctx.pages) Nav.Menu else Nav.All,
        prompt = null,
        picker = null,
        help = null,
        gcode = null,
        search = null,
        scrollTo = null,
        flash = null,
        saving = false,
        closed = false,
    )

    private fun field(rowId: String): Field? = ctx.schema.fieldsById[rowId]

    private fun EditorModel.write(field: Field, value: Value): EditorModel {
        val key = field.key ?: return this
        val codec = field.codec ?: return this
        return copy(draft = draft + (key to codec.encode(value = value, previousRaw = draft[key])), inputs = inputs - field.id, mixed = mixed - key)
    }

    // ---- values ----

    fun modeChanged(m: EditorModel, simple: Boolean): EditorModel =
        m.copy(mode = if (simple) EditMode.Simple else EditMode.Advanced)

    private fun nameCheck(text: String): Checked =
        if (ctx.session.blankNameAllowed && text.isBlank()) Checked.Ok(Value.Text(text)) else ctx.validation.name(text)

    /** Number, Text and Colour rows: valid input goes to the draft at once, invalid stays in the input buffer (AC5). */
    fun textChanged(m: EditorModel, rowId: String, text: String): EditorModel {
        val f = field(rowId) ?: return m
        if (!ctx.editable(f, m.draft)) return m
        return when (f) {
            is Field.Number -> when (val r = ctx.validation.number(f, text, f.codec.decode(m.draft[f.key]))) {
                is Checked.Ok -> m.write(f, r.value)
                is Checked.Bad -> m.copy(inputs = m.inputs + (rowId to text))
            }
            is Field.Text -> when (val r = if (f.key == null) nameCheck(text) else Checked.Ok(Value.Text(text))) {
                is Checked.Ok -> if (f.key == null) m.copy(name = text.take(ctx.session.nameMaxLength ?: Int.MAX_VALUE), inputs = m.inputs - rowId) else m.write(f, r.value)
                is Checked.Bad -> m.copy(inputs = m.inputs + (rowId to text))
            }
            is Field.Colour -> when (val r = ctx.validation.colour(text)) {
                is Checked.Ok -> m.write(f, r.value)
                is Checked.Bad -> m.copy(inputs = m.inputs + (rowId to text))
            }
            else -> m
        }
    }

    /** Focus left / Done. Valid text is already in the draft (the UI re-seeds from the formatted row value). */
    fun textCommitted(m: EditorModel, rowId: String): EditorModel {
        val text = m.inputs[rowId] ?: return m
        val f = field(rowId) ?: return m
        val valid = when (f) {
            is Field.Number -> ctx.validation.number(f, text, f.codec.decode(m.draft[f.key])) is Checked.Ok
            is Field.Colour -> ctx.validation.colour(text) is Checked.Ok
            is Field.Text -> f.key != null || nameCheck(text) is Checked.Ok
            else -> true
        }
        return if (valid) m.copy(inputs = m.inputs - rowId) else m
    }

    fun colourPicked(m: EditorModel, rowId: String, hex: String): EditorModel = textChanged(m, rowId, hex)

    fun toggled(m: EditorModel, rowId: String, on: Boolean): EditorModel {
        val f = field(rowId) as? Field.Toggle ?: return m
        return if (ctx.editable(f, m.draft)) m.write(f, Value.Flag(on)) else m
    }

    /** "Use default": stores the Auto sentinel again. */
    fun autoCleared(m: EditorModel, rowId: String): EditorModel {
        val f = field(rowId) as? Field.Number ?: return m
        val auto = f.codec as? Auto ?: return m
        return if (ctx.editable(f, m.draft)) m.write(f, auto.autoValue()) else m
    }

    // ---- picker ----

    fun pickerOpened(m: EditorModel, rowId: String): EditorModel {
        val f = field(rowId) as? Field.Pick ?: return m
        return if (ctx.editable(f, m.draft)) m.copy(picker = rowId, pickerQuery = "") else m
    }

    fun optionPicked(m: EditorModel, optionId: String): EditorModel {
        val f = m.picker?.let { field(it) } as? Field.Pick ?: return m
        if (f.options.none { it.id == optionId && it.enabled }) return m
        return m.write(f, Value.Choice(optionId)).copy(picker = null, pickerQuery = "")
    }

    fun pickerDismissed(m: EditorModel): EditorModel = m.copy(picker = null, pickerQuery = "")

    fun pickerQueryChanged(m: EditorModel, query: String): EditorModel = if (m.picker == null) m else m.copy(pickerQuery = query)

    // ---- areas ----

    private fun rectsOf(m: EditorModel, f: Field.Areas): List<Rect>? = (f.codec.decode(m.draft[f.key]) as? Value.Rects)?.list

    fun areaAdded(m: EditorModel, rowId: String): EditorModel {
        val f = field(rowId) as? Field.Areas ?: return m
        if (!ctx.editable(f, m.draft)) return m
        val rects = rectsOf(m, f) ?: return m
        return m.write(f, Value.Rects(rects + Rect(x = 0.0, y = 0.0, w = NEW_AREA_SIZE, d = NEW_AREA_SIZE)))
    }

    fun areaCellChanged(m: EditorModel, rowId: String, index: Int, cell: String, text: String): EditorModel {
        val f = field(rowId) as? Field.Areas ?: return m
        val which = AreaCell.parse(cell) ?: return m
        if (!ctx.editable(f, m.draft)) return m
        val rects = rectsOf(m, f) ?: return m
        val rect = rects.getOrNull(index) ?: return m
        val key = AreaCellKey(rowId = rowId, index = index, cell = which)
        val n = ctx.validation.areaCell(cell = which, text = text)
            ?: return m.copy(areaInputs = m.areaInputs + (key to text))
        val next = when (which) {
            AreaCell.X -> rect.copy(x = n)
            AreaCell.Y -> rect.copy(y = n)
            AreaCell.W -> rect.copy(w = n)
            AreaCell.D -> rect.copy(d = n)
        }
        val written = m.write(f, Value.Rects(rects.toMutableList().also { it[index] = next }))
        return written.copy(areaInputs = written.areaInputs - key)
    }

    fun areaRemoved(m: EditorModel, rowId: String, index: Int): EditorModel {
        val f = field(rowId) as? Field.Areas ?: return m
        if (!ctx.editable(f, m.draft)) return m
        val rects = rectsOf(m, f) ?: return m
        if (index !in rects.indices) return m
        val buffers = m.areaInputs.entries.mapNotNull { (k, v) ->
            when {
                k.rowId != rowId || k.index < index -> k to v
                k.index == index -> null
                else -> k.copy(index = k.index - 1) to v
            }
        }.toMap()
        return m.write(f, Value.Rects(rects.filterIndexed { i, _ -> i != index })).copy(areaInputs = buffers)
    }

    // ---- reset ----

    fun resetFieldRequested(m: EditorModel, rowId: String): EditorModel {
        val f = field(rowId) ?: return m
        return if (ctx.differsFromLibrary(f, m.draft, m.mixed)) m.copy(prompt = Prompt.ResetField(rowId)) else m
    }

    /** Accent marker tap: back to the saved value, no confirmation (an undo of unsaved input). */
    fun undoRequested(m: EditorModel, rowId: String): EditorModel {
        val f = field(rowId) ?: return m
        if (!ctx.unsaved(f, m)) return m
        // Model settings of several objects: undoing a touched mixed row makes it "Mixed" again.
        if (ctx.touchedMixed(f.key, m)) return clearInputs(m.copy(draft = ctx.undoField(m.draft, f), mixed = m.mixed + f.key!!), setOf(rowId))
        return clearInputs(m.copy(draft = ctx.undoField(m.draft, f)), setOf(rowId))
    }

    /** One tap target per row: unsaved = undo now, else differs from the library = the library prompt. */
    fun markerTapped(m: EditorModel, rowId: String): EditorModel {
        val f = field(rowId) ?: return m
        // Unsaved = confirm the undo (the accent dot confirms too), else the library prompt.
        return if (ctx.unsaved(f, m)) m.copy(prompt = Prompt.UndoField(rowId)) else resetFieldRequested(m, rowId)
    }

    private fun clearInputs(m: EditorModel, ids: Set<String>) = m.copy(
        inputs = m.inputs.filterKeys { it !in ids },
        areaInputs = m.areaInputs.filterKeys { it.rowId !in ids },
    )

    fun resetSectionRequested(m: EditorModel, tabId: String): EditorModel {
        val tab = ctx.schema.tabsById[tabId] ?: return m
        return if (tab.fields.any { ctx.differsFromLibrary(it, m.draft, m.mixed) }) m.copy(prompt = Prompt.ResetSection(tabId)) else m
    }

    fun resetGroupRequested(m: EditorModel, groupId: String): EditorModel {
        val group = ctx.schema.tabs.firstNotNullOfOrNull { t -> t.groups.firstOrNull { it.id == groupId } } ?: return m
        return if (group.fields.any { ctx.differsFromLibrary(it, m.draft, m.mixed) }) m.copy(prompt = Prompt.ResetGroup(groupId)) else m
    }

    fun resetAllRequested(m: EditorModel): EditorModel =
        if (ctx.schema.fields.any { ctx.differsFromLibrary(it, m.draft, m.mixed) }) m.copy(prompt = Prompt.ResetAll) else m

    private fun resetFields(m: EditorModel, fields: List<Field>): EditorModel {
        var draft = m.draft
        var mixed = m.mixed
        for (f in fields) {
            if (!ctx.differsFromLibrary(f, draft, mixed)) continue
            draft = ctx.resetField(draft, f)
            f.key?.let { mixed = mixed - it }
        }
        return clearInputs(m.copy(draft = draft, mixed = mixed), fields.mapTo(HashSet()) { it.id })
    }

    // ---- prompts, lifecycle ----

    fun promptConfirmed(m: EditorModel): EditorModel {
        val cleared = m.copy(prompt = null)
        return when (val p = m.prompt) {
            null -> m
            Prompt.Discard -> cleared.copy(closed = true)
            Prompt.DiscardGcode -> cleared.copy(gcode = null)
            Prompt.FixInvalid -> showFirstInvalid(cleared)
            is Prompt.UndoField -> undoRequested(cleared, p.rowId)
            is Prompt.ResetField -> field(p.rowId)?.let { resetFields(cleared, listOf(it)) } ?: cleared
            is Prompt.ResetSection -> ctx.schema.tabsById[p.tabId]?.let { resetFields(cleared, it.fields) } ?: cleared
            is Prompt.ResetGroup -> ctx.schema.tabs.firstNotNullOfOrNull { t -> t.groups.firstOrNull { it.id == p.groupId } }
                ?.let { resetFields(cleared, it.fields) } ?: cleared
            Prompt.ResetAll -> resetFields(cleared, ctx.schema.fields)
            is Prompt.SaveFailed -> cleared // the host retries the save
        }
    }

    fun promptDismissed(m: EditorModel): EditorModel = when (m.prompt) {
        null -> m
        Prompt.FixInvalid -> m.copy(prompt = null, closed = true) // "Discard changes"
        else -> m.copy(prompt = null)
    }

    private fun showFirstInvalid(m: EditorModel): EditorModel {
        val invalid = HashSet<String>().apply {
            addAll(m.inputs.keys)
            m.areaInputs.keys.forEach { add(it.rowId) }
        }
        val f = ctx.schema.fields.firstOrNull { it.id in invalid } ?: return m
        return m.copy(
            mode = if (f.view == View.Advanced) EditMode.Advanced else m.mode,
            nav = if (ctx.pages) Nav.Section(ctx.schema.tabOf(f).id) else m.nav,
            scrollTo = f.id,
        )
    }

    /** Cancel / back / swipe-down: invalid input asks Fix or Discard (AC7), unsaved changes ask Discard (AC13). */
    fun cancel(m: EditorModel): EditorModel = when {
        m.saving || m.closed -> m
        m.gcode != null -> if (m.gcode.canSave) m.copy(prompt = Prompt.DiscardGcode) else m.copy(gcode = null)
        m.hasInvalidInput -> m.copy(prompt = Prompt.FixInvalid)
        ctx.dirty(m) -> m.copy(prompt = Prompt.Discard)
        else -> m.copy(closed = true)
    }

    /** The UI is gone (sheet dismissed): the draft is dropped. */
    fun closed(m: EditorModel): EditorModel = m.copy(closed = true)

    fun saveStarted(m: EditorModel): EditorModel = if (ctx.canSave(m)) m.copy(saving = true) else m

    fun saveFinished(m: EditorModel, result: Result<Unit>): EditorModel =
        if (result.isSuccess) {
            m.copy(saving = false, closed = true)
        } else {
            val message = result.exceptionOrNull()?.message
            m.copy(saving = false, prompt = Prompt.SaveFailed(message.orEmpty()))
        }

    // ---- navigation (Pages) and jump ----

    /** Scroll `jump` to a section that has no Simple row (advancedOnlyListed) switches to Advanced first; Pages never do (AC1). */
    private fun needsAdvanced(m: EditorModel, tabId: String): Boolean {
        val tab = ctx.schema.tabsById[tabId] ?: return false
        val reader = ctx.reader(m.draft)
        return m.mode == EditMode.Simple && tab.advancedOnlyListed && tab.fields.none { ctx.visible(it, reader, EditMode.Simple) }
    }

    /** Direct-section launch: [id] is the root page and stays (no way back to the menu). Unknown ids leave the menu. */
    fun openDirect(m: EditorModel, id: String): EditorModel =
        if (!ctx.pages || id !in ctx.schema.tabsById) m else m.copy(nav = Nav.Section(id), direct = true, wide = false, search = null)

    fun sectionOpened(m: EditorModel, id: String): EditorModel {
        if (id !in ctx.schema.tabsById) return m
        if (m.hasInvalidInput) return m.copy(prompt = Prompt.FixInvalid)
        return m.copy(
            nav = Nav.Section(id),
            // Opening a section while search is open (tablet left pane) closes the search.
            search = null,
            // Advanced-only sections open in Simple too and show an explanation (settings-editor AC1).
            scrollTo = null,
            groupInView = null,
        )
    }

    /** The UI picked the two-pane layout (or left it): Pages schemas never show the menu page while wide, a section is open instead. */
    fun layoutChanged(m: EditorModel, wide: Boolean): EditorModel {
        if (m.wide == wide || m.direct) return m
        val next = m.copy(wide = wide)
        return if (wide && ctx.pages && m.nav == Nav.Menu) next.copy(nav = Nav.Section(ctx.schema.tabs.first().id)) else next
    }

    /** Writes [optionId] into the Pick row [rowId] without opening the picker (native menu / dialog of the UI). */
    fun optionChosen(m: EditorModel, rowId: String, optionId: String): EditorModel {
        val f = field(rowId) as? Field.Pick ?: return m
        if (f.options.none { it.id == optionId && it.enabled } || !ctx.editable(f, m.draft)) return m
        return m.write(f, Value.Choice(optionId))
    }

    fun backToMenu(m: EditorModel): EditorModel {
        if (!ctx.pages || m.wide || m.direct) return m
        return if (m.hasInvalidInput) m.copy(prompt = Prompt.FixInvalid) else m.copy(nav = Nav.Menu)
    }

    /** Scroll schemas: [id] is a section; Pages schemas: a group of the open section. */
    fun jump(m: EditorModel, id: String): EditorModel {
        if (!ctx.pages) {
            if (id !in ctx.schema.tabsById) return m
            return m.copy(mode = if (needsAdvanced(m, id)) EditMode.Advanced else m.mode, scrollTo = id)
        }
        val known = ctx.schema.tabs.any { t -> t.groups.any { it.id == id } }
        return if (known) m.copy(scrollTo = id) else m
    }

    /** The UI reports the topmost group (Pages) / section (Scroll) while scrolling; only changes are stored. */
    fun groupInView(m: EditorModel, id: String): EditorModel = if (m.groupInView == id) m else m.copy(groupInView = id)

    /** The UI scrolled: clears the request and the flash (the UI runs its own 2 s fade once it saw `flashRowId`). */
    fun scrolled(m: EditorModel): EditorModel = m.copy(scrollTo = null, flash = null)

    /** Debug performance run: asks the UI for a programmatic auto-scroll (`EditState.debugAutoScroll`). */
    fun debugScrollRequested(m: EditorModel): EditorModel = m.copy(debugScroll = true)

    fun debugScrollFinished(m: EditorModel): EditorModel = m.copy(debugScroll = false)

    // ---- G-code editor (AC15 to AC17) ----

    fun gcodeEditRequested(m: EditorModel, rowId: String): EditorModel {
        val f = field(rowId) as? Field.Gcode ?: return m
        if (!ctx.editable(f, m.draft)) return m
        val text = (ctx.decode(f, m.draft) as? Value.Text)?.s.orEmpty()
        return m.copy(
            gcode = GcodeSession(
                rowId = rowId,
                original = text,
                loaded = text,
                text = text,
                lines = GcodeText.lineCount(text),
                revision = 0,
                cursor = 0,
                infoOpen = false,
            ),
        )
    }

    /** The native view reports its text; the view is not re-fed (revision stays). */
    fun gcodeChanged(m: EditorModel, text: String): EditorModel {
        val g = m.gcode ?: return m
        if (g.text == text) return m
        return m.copy(gcode = g.copy(text = text, lines = GcodeText.lineCount(text)))
    }

    /** Chip or info row tapped: Kotlin computes text + cursor, bumps the revision so the view reloads. */
    fun gcodeInsert(m: EditorModel, insert: String, cursor: Int): EditorModel {
        val g = m.gcode ?: return m
        val r = GcodeText.insert(text = g.text, insert = insert, cursor = cursor)
        return m.copy(
            gcode = g.copy(
                text = r.text,
                loaded = r.text,
                lines = GcodeText.lineCount(r.text),
                revision = g.revision + 1,
                cursor = r.cursor,
            ),
        )
    }

    fun gcodeInfoToggled(m: EditorModel): EditorModel {
        val g = m.gcode ?: return m
        return m.copy(gcode = g.copy(infoOpen = !g.infoOpen))
    }

    /** Closes the info sheet; idempotent, so a platform dismiss callback that fires after the sheet already closed cannot re-open it. */
    fun gcodeInfoDismissed(m: EditorModel): EditorModel {
        val g = m.gcode ?: return m
        return if (g.infoOpen) m.copy(gcode = g.copy(infoOpen = false)) else m
    }

    /** Writes the text into the editor draft (not the profile) and closes the G-code editor. */
    fun gcodeSaved(m: EditorModel): EditorModel {
        val g = m.gcode ?: return m
        if (!g.canSave) return m
        val f = field(g.rowId) as? Field.Gcode ?: return m.copy(gcode = null)
        return m.write(f, Value.Text(g.text)).copy(gcode = null)
    }

    // ---- help ----

    fun helpOpened(m: EditorModel, rowId: String): EditorModel =
        if (field(rowId)?.help != null) m.copy(help = rowId) else m

    fun helpDismissed(m: EditorModel): EditorModel = m.copy(help = null)

    // ---- search (AC17 to AC20) ----

    /** Phone: opens search mode with the empty-query hint. Wide: only focuses the field (UI), search mode starts with the first letter. */
    fun searchOpened(m: EditorModel): EditorModel = if (m.search == null && !m.wide && !m.direct) m.copy(search = SearchSession(query = "")) else m

    /** Wide: a non-empty query starts search mode, an empty one leaves it (the open section shows again). */
    fun searchQueryChanged(m: EditorModel, query: String): EditorModel = when {
        m.wide && query.isEmpty() -> m.copy(search = null)
        m.search == null && !m.wide -> m
        else -> m.copy(search = SearchSession(query = query))
    }

    fun searchClosed(m: EditorModel): EditorModel = m.copy(search = null)

    /**
     * Closes search, opens the result's section (Pages), switches to Advanced when the row needs it and asks the UI to
     * scroll and flash. A row hidden by a condition (included in search, as Orca shows it) cannot render: the UI is sent
     * to its group instead and nothing flashes. Pending invalid input blocks leaving the open section (Fix prompt).
     */
    fun searchResultPicked(m: EditorModel, rowId: String): EditorModel {
        val f = field(rowId) ?: return m
        if (f.key == null) return m
        val tab = ctx.schema.tabOf(f)
        if (ctx.pages && m.nav != Nav.Section(tab.id) && m.hasInvalidInput) return m.copy(prompt = Prompt.FixInvalid)
        val shown = ctx.conditionVisible(f, ctx.reader(m.draft))
        return m.copy(
            search = null,
            nav = if (ctx.pages) Nav.Section(tab.id) else m.nav,
            mode = if (f.view == View.Advanced) EditMode.Advanced else m.mode,
            scrollTo = if (shown) f.id else ctx.schema.groupOf(f).id,
            flash = if (shown) f.id else null,
        )
    }

    // ---- mm / % switch (print-settings AC13) ----

    /**
     * FloatOrPercent row: converts with `DraftReader.ratioBase` (draft first, then facts), rounds to the field's decimals,
     * clamps into the range of the new unit (mm: field min / max, %: 10 to 500) and stores it in the new unit. Ignored
     * without a base, while the row has pending invalid input (the switch is disabled then) and on rows that are not editable.
     */
    fun unitSwitched(m: EditorModel, rowId: String): EditorModel {
        val f = field(rowId) as? Field.Number ?: return m
        if (f.codec.innermost() !is FloatOrPercent || !ctx.editable(f, m.draft) || rowId in m.inputs) return m
        val current = f.codec.decode(m.draft[f.key]) as? Value.Measure ?: return m
        val base = ctx.reader(m.draft).ratioBase(f.key!!) ?: return m
        val toPercent = !current.percent
        val converted = if (toPercent) current.v / base * 100.0 else current.v / 100.0 * base
        val factor = 10.0.pow(f.decimals)
        val rounded = round(converted * factor) / factor
        val min = if (toPercent) PERCENT_MIN else f.min
        val max = if (toPercent) PERCENT_MAX else f.max
        val clamped = rounded.coerceAtLeast(min ?: rounded).coerceAtMost(max ?: rounded)
        return m.write(f, Value.Measure(v = clamped, percent = toPercent))
    }
}
