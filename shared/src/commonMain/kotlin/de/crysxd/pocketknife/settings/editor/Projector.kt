package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.project.SwitchAction
import de.crysxd.pocketknife.feature.project.SwitchPromptAction
import de.crysxd.pocketknife.feature.project.SwitchPromptState
import de.crysxd.pocketknife.settings.gcode.GcodeText
import de.crysxd.pocketknife.settings.schema.Auto
import de.crysxd.pocketknife.settings.schema.ColourHex
import de.crysxd.pocketknife.settings.schema.DraftReader
import de.crysxd.pocketknife.settings.schema.Field
import de.crysxd.pocketknife.settings.schema.FloatOrPercent
import de.crysxd.pocketknife.settings.schema.InfoGroups
import de.crysxd.pocketknife.settings.schema.Kind
import de.crysxd.pocketknife.settings.schema.SectionIcons
import de.crysxd.pocketknife.settings.schema.SummaryScope
import de.crysxd.pocketknife.settings.schema.Tab
import de.crysxd.pocketknife.settings.schema.Value
import de.crysxd.pocketknife.settings.schema.innermost
import de.crysxd.pocketknife.settings.schema.View

private const val PREVIEW_LINES = 3
private const val PERCENT_MIN = 10.0
private const val PERCENT_MAX = 500.0

/** Pure `(EditorModel) -> EditState`. Rows are built only for the sections in view; the menu needs counts only. */
internal class Projector(private val ctx: EditContext) {
    private val fmt = ctx.formatting

    private class Pass(
        val m: EditorModel,
        val reader: DraftReader,
        /** Fields with an unsaved change (accent). */
        val unsaved: Set<String>,
        /** Fields that differ from the library (subtle). */
        val library: Set<String>,
        val warnings: Map<String, String>,
        val visibleByCondition: Set<String>,
    )

    fun project(m: EditorModel): EditState {
        val reader = ctx.reader(m.draft)
        val visibleByCondition = HashSet<String>()
        val warnings = HashMap<String, String>()
        for (f in ctx.schema.fields) {
            if (!ctx.conditionVisible(f, reader)) continue
            visibleByCondition += f.id
            f.rules.firstNotNullOfOrNull { it.check(reader) }?.let { warnings[f.id] = it }
        }
        val pass = Pass(m = m, reader = reader, unsaved = ctx.unsavedIds(m), library = ctx.libraryIds(m.draft, m.mixed), warnings = warnings, visibleByCondition = visibleByCondition)

        val visibleTabs = ctx.schema.tabs.filter { tab -> tab.fields.any { ctx.inMode(it, m.mode) && it.id in visibleByCondition } }
        val menuTabs = ctx.schema.tabs.filter { it in visibleTabs || it.advancedOnlyListed }
        val menu = menuTabs.map { summary(pass, it) }
        val schemaPages = ctx.pages
        val openTab = (m.nav as? Nav.Section)?.let { ctx.schema.tabsById[it.id] }

        val sections = when {
            !schemaPages -> visibleTabs.map { section(pass, it) }
            openTab != null -> listOf(section(pass, openTab))
            else -> emptyList()
        }

        val jumpItems = when {
            !ctx.schema.schema.jumpMenu -> emptyList()
            !schemaPages -> menu.filter { item -> sections.any { it.id == item.id } }.map { JumpItem(id = it.id, title = it.title, detail = detail(it.settingCount, it.unsavedCount, it.libraryCount), unsavedCount = it.unsavedCount) }
            openTab != null -> openTab.groups.mapNotNull { g ->
                // A title-less group in front of titled ones (the print profile's name row) is no jump target and never the label.
                if (g.title == null && openTab.groups.any { it.title != null }) return@mapNotNull null
                val rows = g.fields.filter { it.id in visibleByCondition && ctx.inMode(it, m.mode) }
                if (rows.isEmpty()) {
                    null
                } else {
                    val changed = g.fields.count { it.id in pass.unsaved }
                    val fromLibrary = g.fields.count { it.id in pass.library }
                    JumpItem(id = g.id, title = g.title ?: openTab.title, detail = detail(rows.size, changed, fromLibrary), unsavedCount = changed)
                }
            }
            else -> emptyList()
        }
        val jumpLabel = jumpItems.firstOrNull { it.id == m.groupInView }?.title ?: jumpItems.firstOrNull()?.title
            ?: if (schemaPages) openTab?.title else sections.firstOrNull()?.title

        val dirty = ctx.dirty(m)
        return EditState(
            title = ctx.session.title,
            caption = ctx.session.caption,
            note = ctx.session.overrideTexts?.note,
            mode = m.mode,
            showModeToggle = ctx.schema.hasAdvanced,
            advancedBadge = ctx.proBadge,
            navigation = if (schemaPages) EditNavigation.Pages else EditNavigation.Scroll,
            menu = menu,
            sections = sections,
            onMenu = schemaPages && m.nav == Nav.Menu && !m.wide,
            direct = m.direct,
            openSectionId = openTab?.id,
            showToolbar = openTab?.plain != true,
            wide = m.wide,
            jumpItems = jumpItems,
            showJumpMenu = jumpItems.size >= 2,
            jumpLabel = jumpLabel,
            canResetAll = pass.library.isNotEmpty(),
            dirty = dirty,
            canSave = ctx.canSave(m),
            primaryLabel = ctx.session.primaryLabel,
            saving = m.saving,
            closed = m.closed,
            prompt = m.prompt?.let { prompt(pass, it) },
            picker = m.picker?.let { picker(pass, it) },
            help = m.help?.let { help(it) },
            gcode = m.gcode?.let { gcode(it) },
            search = m.search?.let { search(pass, it) },
            scrollToRowId = m.scrollTo,
            flashRowId = m.flash,
            debugAutoScroll = m.debugScroll,
            labels = when {
                ctx.session.overrideTexts != null -> EditLabels.Default.copy(resetAll = ctx.session.overrideTexts!!.resetAllLabel)
                ctx.schema.schema.kind == Kind.Printer -> EditLabels.Default.copy(resetAll = Strings.EDIT_RESET_ALL_PRINTER)
                else -> EditLabels.Default
            },
        )
    }

    private fun detail(count: Int, unsaved: Int, library: Int): String = Strings.dotted(
        Strings.editSettingCount(count),
        Strings.editChangedCount(unsaved).takeIf { unsaved > 0 },
    )

    private fun summary(pass: Pass, tab: Tab): SectionSummary {
        val mode = if (tab.advancedOnlyListed) EditMode.Advanced else pass.m.mode
        val count = tab.fields.count { it.id in pass.visibleByCondition && ctx.inMode(it, mode) }
        // Hidden rows keep their values: their changes still count.
        val unsaved = tab.fields.count { it.id in pass.unsaved }
        val library = tab.fields.count { it.id in pass.library }
        val warnings = tab.rules.count { it.check(pass.reader) != null } + tab.fields.count { it.id in pass.warnings }
        return SectionSummary(
            id = tab.id,
            title = tab.title,
            icon = tab.icon?.name,
            iconPath = tab.icon?.let { SectionIcons.paths[it] },
            settingCount = count,
            unsavedCount = unsaved,
            libraryCount = library,
            warningCount = warnings,
            summary = tabSummary(pass, tab, count),
            changedBadge = if (unsaved > 0) Strings.editChangedCount(unsaved) else null,
            warningBadge = if (warnings > 0) Strings.editWarningCount(warnings) else null,
        )
    }

    /** The schema's one-line summary of the current values (Pages menu), else "N settings". */
    private fun tabSummary(pass: Pass, tab: Tab, count: Int): String {
        val build = tab.summary ?: return Strings.editSettingCount(count)
        val advanced = pass.m.mode == EditMode.Advanced
        val text = Strings.keepUnits(build(SummaryScope(reader = pass.reader, fmt = fmt, advanced = advanced)))
        val advancedOnly = tab.advancedOnlyListed && !advanced && tab.fields.none { it.id in pass.visibleByCondition && ctx.inMode(it, EditMode.Simple) }
        return if (advancedOnly) Strings.dotted(text, Strings.EDIT_ADVANCED_ONLY) else text
    }

    private fun section(pass: Pass, tab: Tab): EditSection {
        val groups = tab.groups.mapNotNull { g ->
            val rows = g.fields
                .filter { it.id in pass.visibleByCondition && ctx.inMode(it, pass.m.mode) }
                .map { row(pass, it) }
            if (rows.isEmpty()) null else EditGroup(id = g.id, title = g.title, rows = rows, canReset = g.fields.any { it.id in pass.library })
        }
        return EditSection(
            id = tab.id,
            title = tab.title,
            groups = groups,
            warning = tab.rules.firstNotNullOfOrNull { it.check(pass.reader) },
            canReset = tab.fields.any { it.id in pass.library },
            advancedOnlyNote = if (groups.isEmpty() && pass.m.mode == EditMode.Simple && tab.advancedOnlyListed) Strings.editAdvancedOnlyNote(tab.title) else null,
        )
    }

    private fun row(pass: Pass, f: Field): EditRow {
        val m = pass.m
        val proLocked = ctx.proLocked(f)
        val enabled = ctx.enabled(f, pass.reader) && !proLocked
        val readOnlyCondition = ctx.readOnlyByCondition(f, pass.reader)
        val decoded = ctx.decode(f, m.draft)
        val opaque = decoded is Value.Opaque
        val input = m.inputs[f.id]
        var value = ""
        var unit = ""
        var error: String? = null
        var checked = false
        var unitSwitch: UnitSwitch? = null
        var auto = false
        var swatch: String? = null
        var areas: List<AreaRow> = emptyList()
        var preview: List<String> = emptyList()
        var more: String? = null
        var options: List<PickerOption> = emptyList()
        var selectedOption: String? = null
        var searchable = false
        var kind = RowKind.Text
        var readOnly = readOnlyCondition || opaque || proLocked

        when (f) {
            is Field.Number -> {
                kind = RowKind.Number
                unit = fmt.unitOf(f, decoded!!)
                auto = (f.codec as? Auto)?.isAuto(decoded) == true
                if (opaque) {
                    value = fmt.describe(f, decoded)
                    unit = ""
                } else if (input != null) {
                    value = input
                    error = (ctx.validation.number(f, input, decoded) as? Checked.Bad)?.error
                } else {
                    value = if (auto) Strings.EDIT_AUTO else fmt.number(v = numberOf(decoded), decimals = f.decimals)
                }
                if (f.codec.innermost() is FloatOrPercent && !opaque) {
                    val percent = (decoded as Value.Measure).percent
                    unitSwitch = UnitSwitch(
                        options = listOf(f.unit.orEmpty(), "%"),
                        index = if (percent) 1 else 0,
                        enabled = enabled && !readOnly && input == null && pass.reader.ratioBase(f.key!!) != null,
                    )
                }
            }
            is Field.Toggle -> {
                kind = RowKind.Toggle
                checked = (decoded as? Value.Flag)?.on == true
                value = if (opaque) fmt.describe(f, decoded) else if (checked) Strings.EDIT_ON else Strings.EDIT_OFF
            }
            is Field.Pick -> {
                kind = RowKind.Pick
                value = fmt.describe(f, decoded!!)
                options = optionsOf(f)
                selectedOption = (decoded as? Value.Choice)?.id?.takeIf { id -> f.options.any { it.id == id } }
                searchable = f.searchable
            }
            is Field.Text -> {
                kind = RowKind.Text
                if (f.key == null) {
                    value = input ?: m.name
                    if (input != null) error = Strings.EDIT_ERR_NAME
                } else {
                    value = (decoded as? Value.Text)?.s ?: fmt.describe(f, decoded!!)
                }
            }
            is Field.Gcode -> {
                kind = RowKind.Gcode
                val text = (decoded as? Value.Text)?.s.orEmpty()
                val count = GcodeText.lineCount(text)
                preview = GcodeText.preview(text, PREVIEW_LINES)
                more = if (count > PREVIEW_LINES) Strings.editMoreLines(count - PREVIEW_LINES) else null
                value = Strings.editLines(count)
            }
            is Field.Areas -> {
                kind = RowKind.Areas
                val rects = (decoded as? Value.Rects)?.list
                if (rects == null) {
                    value = fmt.describe(f, decoded!!)
                } else {
                    value = fmt.areasSummary(rects.size)
                    areas = rects.mapIndexed { i, r -> areaRow(m, f, i, r) }
                }
            }
            is Field.ReadOnly -> {
                kind = RowKind.ReadOnly
                value = f.format(pass.reader)
                readOnly = true
            }
            is Field.Colour -> {
                kind = RowKind.Colour
                val hex = (decoded as? Value.Text)?.s.orEmpty().ifEmpty { f.fallback?.invoke(pass.reader).orEmpty() }
                swatch = hex.takeIf { ColourHex.isHex(it) }
                value = input ?: if (opaque) fmt.describe(f, decoded) else hex
                if (input != null) error = Strings.EDIT_ERR_COLOUR
            }
        }
        // Model settings of several objects: an untouched row whose objects differ shows "Mixed" in its neutral visual (toggle off, no
        // swatch, no selected option, no unit switch).
        // Plate settings: a row that still has the process value reads "Same as process" (the control keeps its effective value).
        val unsetText = ctx.session.overrideTexts?.unsetValue
        if (unsetText != null && (f is Field.Pick || f is Field.Toggle) && f.id !in pass.library && input == null) {
            value = unsetText
        }
        if (f.key != null && f.key in m.mixed && input == null) {
            value = Strings.Arrange.MIXED
            unit = ""
            checked = false
            auto = false
            swatch = null
            selectedOption = null
            unitSwitch = null
            error = null
        }
        return EditRow(
            id = f.id,
            label = f.label,
            kind = kind,
            value = value,
            unit = unit,
            hint = if (proLocked) Strings.Pro.READ_ONLY_HINT else if (enabled && !readOnlyCondition) null else f.disabledHint,
            unsaved = f.id in pass.unsaved,
            fromLibrary = f.id in pass.library,
            markerA11y = when {
                f.id in pass.unsaved -> Strings.editUnsavedA11y(f.label)
                f.id in pass.library -> ctx.session.overrideTexts?.overriddenA11y?.invoke(f.label) ?: Strings.editLibraryA11y(f.label)
                else -> null
            },
            error = error,
            warning = pass.warnings[f.id],
            enabled = enabled,
            readOnly = readOnly,
            hasHelp = f.help != null,
            checked = checked,
            unitSwitch = unitSwitch,
            auto = auto,
            swatchHex = swatch,
            areas = areas,
            gcodePreview = preview,
            gcodeMoreLines = more,
            options = options,
            selectedOptionId = selectedOption,
            searchable = searchable,
            autoCapable = f is Field.Number && f.codec is Auto,
            proBadge = ctx.proBadge.takeIf { proLocked },
        )
    }

    /** One list instance per Pick field, so unchanged rows compare equal by reference first. */
    private val optionCache = HashMap<String, List<PickerOption>>()

    private fun optionsOf(f: Field.Pick): List<PickerOption> =
        optionCache.getOrPut(f.id) { f.options.map { PickerOption(id = it.id, label = it.label, description = it.description, enabled = it.enabled) } }

    private fun numberOf(v: Value): Double = when (v) {
        is Value.Num -> v.v
        is Value.Measure -> v.v
        else -> 0.0
    }

    private fun areaRow(m: EditorModel, f: Field.Areas, index: Int, r: de.crysxd.pocketknife.settings.schema.Rect): AreaRow {
        fun cell(c: AreaCell, v: Double): String = m.areaInputs[AreaCellKey(rowId = f.id, index = index, cell = c)] ?: fmt.number(v = v, decimals = 2)
        var error: String? = null
        var errorCell: String? = null
        for (c in AreaCell.entries) {
            val typed = m.areaInputs[AreaCellKey(rowId = f.id, index = index, cell = c)] ?: continue
            val e = ctx.validation.areaCellError(cell = c, text = typed) ?: continue
            error = e
            errorCell = c.name.lowercase()
            break
        }
        return AreaRow(index = index, x = cell(AreaCell.X, r.x), y = cell(AreaCell.Y, r.y), w = cell(AreaCell.W, r.w), d = cell(AreaCell.D, r.d), error = error, errorCell = errorCell)
    }

    private fun picker(pass: Pass, rowId: String): PickerState? {
        val f = ctx.schema.fieldsById[rowId] as? Field.Pick ?: return null
        val selected = (ctx.decode(f, pass.m.draft) as? Value.Choice)?.id
        val library = ctx.base?.let { (ctx.decode(f, it) as? Value.Choice)?.id }
        val query = pass.m.pickerQuery.trim()
        return PickerState(
            rowId = rowId,
            title = f.label,
            options = if (query.isEmpty()) optionsOf(f) else optionsOf(f).filter { it.label.contains(query, ignoreCase = true) || it.description?.contains(query, ignoreCase = true) == true },
            selectedId = selected,
            libraryId = library,
            searchable = f.searchable,
            query = pass.m.pickerQuery,
        )
    }

    // ---- G-code editor ----

    private fun gcode(g: GcodeSession): GcodeEditorState? {
        val f = ctx.schema.fieldsById[g.rowId] as? Field.Gcode ?: return null
        return GcodeEditorState(
            title = f.label,
            initialText = g.loaded,
            revision = g.revision,
            cursor = g.cursor,
            lineCount = Strings.editLines(g.lines),
            chips = f.placeholders.map { GcodeChip(label = it.label, insert = it.insert) },
            infoOpen = g.infoOpen,
            infoGroups = if (!g.infoOpen) emptyList() else InfoGroups.groups(f.infoGroupsId).map { grp ->
                InfoGroup(title = grp.title, items = grp.items.map { GcodeChip(label = it.label, insert = it.insert) })
            },
            canSave = g.canSave,
        )
    }

    // ---- help (print-settings AC15) ----

    private fun path(f: Field): String = Strings.editPath(section = ctx.schema.tabOf(f).title, group = ctx.schema.groupOf(f).title)

    private fun help(rowId: String): HelpState? {
        val f = ctx.schema.fieldsById[rowId] ?: return null
        val help = f.help ?: return null
        return HelpState(title = f.label, path = path(f), text = help.text, rangeLine = rangeLine(f, help.defaultRaw))
    }

    /** "Range 0.05 to 1 mm. Default 0.2 mm." (numbers), "Options: A, B. Default A." (picks), "Default On." (toggles). */
    private fun rangeLine(f: Field, defaultRaw: String?): String? {
        val default = defaultRaw?.let { raw -> f.codec?.decode(raw)?.let { fmt.describe(f, it) } }
        val parts = mutableListOf<String>()
        when (f) {
            is Field.Number -> {
                val unit = f.unit.orEmpty()
                fun n(v: Double) = fmt.number(v = v, decimals = f.decimals)
                val min = f.min
                val max = f.max
                val percent = f.codec.innermost() is FloatOrPercent
                when {
                    min != null && max != null && percent -> parts += Strings.editHelpRangePercent(
                        min = n(min),
                        max = fmt.withUnit(text = n(max), unit = unit),
                        percentMin = fmt.number(v = PERCENT_MIN, decimals = 0),
                        percentMax = fmt.withUnit(text = fmt.number(v = PERCENT_MAX, decimals = 0), unit = "%"),
                    )
                    min != null && max != null -> parts += Strings.editHelpRange(min = n(min), max = fmt.withUnit(text = n(max), unit = unit))
                    min != null -> parts += Strings.editHelpMinimum(fmt.withUnit(text = n(min), unit = unit))
                    max != null -> parts += Strings.editHelpMaximum(fmt.withUnit(text = n(max), unit = unit))
                }
                default?.let { parts += Strings.editHelpDefault(it) }
            }
            is Field.Pick -> {
                parts += Strings.editHelpOptions(f.options.map { it.label })
                default?.let { parts += Strings.editHelpDefault(it) }
            }
            is Field.Toggle -> default?.let { parts += Strings.editHelpDefault(it) }
            else -> Unit
        }
        return parts.joinToString(separator = " ").ifEmpty { null }
    }

    // ---- search (AC17 to AC20) ----

    private fun search(pass: Pass, s: SearchSession): SearchState {
        val index = ctx.schema.searchIndex
        val query = s.query.trim()
        // Rows hidden by a condition (Orca `toggle_line`) are not searchable.
        val hits = index.search(query).filter { it.entry.field.id in pass.visibleByCondition }
        val results = hits.map { h ->
            val f = h.entry.field
            val decoded = ctx.decode(f, pass.m.draft)
            SearchResult(
                rowId = f.id,
                label = f.label,
                matches = h.labelMatches.toList(),
                path = Strings.editPath(section = h.entry.section, group = h.entry.group),
                value = if (f is Field.ReadOnly) f.format(pass.reader) else decoded?.let { fmt.describe(f, it) }.orEmpty(),
                snippet = h.snippet?.text,
                snippetMatches = h.snippet?.matches?.toList().orEmpty(),
                advancedOnly = f.view == View.Advanced && pass.m.mode == EditMode.Simple,
                proBadge = ctx.proBadge.takeIf { f.view == View.Advanced && pass.m.mode == EditMode.Simple },
            )
        }
        return SearchState(
            query = s.query,
            results = results,
            count = if (results.isEmpty()) "" else Strings.editResultCount(results.size),
            hint = Strings.editSearchHint(index.size),
            emptyText = if (query.isNotEmpty() && results.isEmpty()) Strings.editSearchEmpty(query) else "",
        )
    }

    private fun prompt(pass: Pass, p: Prompt): EditPrompt = when (p) {
        Prompt.DiscardGcode -> EditPrompt(
            kind = PromptKind.DiscardGcode,
            title = Strings.EDIT_DISCARD_GCODE_TITLE,
            message = Strings.EDIT_DISCARD_GCODE_MESSAGE,
            confirm = Strings.EDIT_DISCARD,
            cancel = Strings.EDIT_KEEP_EDITING,
            destructive = true,
        )
        Prompt.Discard -> EditPrompt(
            kind = PromptKind.Discard,
            title = Strings.EDIT_DISCARD_TITLE,
            message = Strings.EDIT_DISCARD_MESSAGE,
            confirm = Strings.EDIT_DISCARD,
            cancel = Strings.EDIT_KEEP_EDITING,
            destructive = true,
        )
        Prompt.FixInvalid -> EditPrompt(
            kind = PromptKind.FixInvalid,
            title = Strings.EDIT_FIX_TITLE,
            message = Strings.EDIT_FIX_MESSAGE,
            confirm = Strings.EDIT_FIX,
            cancel = Strings.EDIT_DISCARD_CHANGES,
            destructive = false,
        )
        is Prompt.UndoField -> {
            val f = ctx.schema.fieldsById.getValue(p.rowId)
            val saved = ctx.decode(f, ctx.saved)
            EditPrompt(
                kind = PromptKind.UndoField,
                title = Strings.editUndoFieldTitle(f.label),
                message = Strings.editUndoFieldMessage(saved = saved?.let { fmt.describe(f, it) }.orEmpty()),
                confirm = Strings.EDIT_UNDO,
                cancel = Strings.EDIT_KEEP_MINE,
                destructive = false,
            )
        }
        is Prompt.ResetField -> {
            val f = ctx.schema.fieldsById.getValue(p.rowId)
            val library = ctx.base?.let { ctx.decode(f, it) }
            val yours = ctx.decode(f, pass.m.draft)
            EditPrompt(
                kind = PromptKind.ResetField,
                title = if (f is Field.Gcode) Strings.editResetGcodeTitle(f.label) else Strings.editResetFieldTitle(f.label),
                message = Strings.editLibraryYours(
                    library = library?.let { fmt.describe(f, it) }.orEmpty(),
                    yours = yours?.let { fmt.describe(f, it) }.orEmpty(),
                ),
                confirm = Strings.EDIT_RESET,
                cancel = Strings.EDIT_KEEP_MINE,
                destructive = true,
            )
        }
        is Prompt.ResetSection -> {
            val tab = ctx.schema.tabsById.getValue(p.tabId)
            resetSheet(pass, kind = PromptKind.ResetSection, title = { Strings.editResetValuesTitle(it, tab.title) }, fields = tab.fields)
        }
        is Prompt.ResetGroup -> {
            val tab = ctx.schema.tabs.first { t -> t.groups.any { it.id == p.groupId } }
            val group = tab.groups.first { it.id == p.groupId }
            val name = listOfNotNull(tab.title, group.title).joinToString(" › ")
            resetSheet(pass, kind = PromptKind.ResetSection, title = { Strings.editResetValuesTitle(it, name) }, fields = group.fields)
        }
        Prompt.ResetAll -> {
            // The same changes sheet in every editor (whole-profile reset included).
            val texts = ctx.session.overrideTexts
            if (texts != null) {
                resetSheet(pass, kind = PromptKind.ResetAll, title = { texts.resetAllTitle }, fields = ctx.schema.fields, message = texts.resetAllMessage)
            } else {
                resetSheet(pass, kind = PromptKind.ResetAll, title = { Strings.editResetAllTitle(pass.m.name) }, fields = ctx.schema.fields, message = { Strings.editResetAllMessage(it) })
            }
        }
        is Prompt.SaveFailed -> EditPrompt(
            kind = PromptKind.SaveFailed,
            title = Strings.EDIT_SAVE_FAILED_TITLE,
            message = p.message.ifBlank { Strings.EDIT_SAVE_FAILED_MESSAGE },
            confirm = Strings.EDIT_TRY_AGAIN,
            cancel = Strings.EDIT_KEEP_EDITING,
            destructive = false,
        )
    }

    /** The changes sheet of a multi-value reset: the [fields] that differ from the base, "yours → after reset" (same list as the transfer / discard sheets). */
    private fun resetSheet(
        pass: Pass,
        kind: PromptKind,
        title: (count: Int) -> String,
        fields: List<Field>,
        message: ((count: Int) -> String)? = null,
    ): EditPrompt {
        val changed = fields.filter { it.id in pass.library }
        val groups = ChangeList.resets(schema = ctx.schema, fields = changed, draft = pass.m.draft, base = ctx.base.orEmpty(), fmt = fmt, mixed = pass.m.mixed)
        val text = (message ?: Strings::editResetSectionMessage).invoke(changed.size)
        val heading = title(changed.size)
        return EditPrompt(
            kind = kind,
            title = heading,
            message = text,
            confirm = Strings.EDIT_RESET,
            cancel = Strings.CANCEL,
            destructive = true,
            sheet = SwitchPromptState(
                title = heading,
                message = text,
                groups = groups,
                canDismiss = true,
                actions = listOf(
                    SwitchPromptAction(SwitchAction.Discard, Strings.EDIT_RESET, destructive = true),
                    SwitchPromptAction(SwitchAction.Cancel, Strings.CANCEL, destructive = false),
                ),
            ),
        )
    }
}
