package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.SearchWords
import de.crysxd.pocketknife.core.matchesAllWords
import de.crysxd.pocketknife.profiles.FilamentChoice
import de.crysxd.pocketknife.profiles.FilamentChoices
import de.crysxd.pocketknife.profiles.MatchKind
import kotlin.math.sqrt

/** A slot of the project (one that exists or one the import creates): the filament profile ref, its short name and the display colour. */
data class SlotOption(
    val ref: String,
    val name: String,
    /** 0xAARRGGBB */
    val color: Long,
    /** How the profile was found (AC39): by preset name / Orca id the row shows "Matched", by type "Same material"; null = the fallback, no tag. */
    val matchKind: MatchKind? = null,
)

/**
 * "Match filaments" of a multi-filament 3MF (multi-color AC38 to AC41): which project slot each file filament goes to, before anything is
 * imported. Pure data; [render] makes the sheet state, [finish] the slots + objects to store.
 */
data class ImportMatch(
    val fileName: String,
    val info: ThreeMfInfo,
    /** File filament indices (0-based) the parts use, ascending: one row each. */
    val used: List<Int>,
    /** Names of the parts / objects using each row's filament. */
    val users: List<List<String>>,
    val partCount: Int,
    /** The project's slots first, then the ones this import creates. */
    val slots: List<SlotOption>,
    /** How many of [slots] the project already has. */
    val baseCount: Int,
    /** Per row: index into [slots]. */
    val targets: List<Int>,
    /** Per row: how the row's current filament relates to the file's (the tag): the automatic match's kind, after a pick [kindOf]; null = no tag. */
    val kinds: List<MatchKind?>,
    val maxSlots: Int,
    /** Rows (0-based) that found no free slot and share the last one (AC40). */
    val overflowRows: List<Int>,
    /** The row whose filament picker is open. */
    val pickerRow: Int? = null,
    /** Search text of the open picker. */
    val pickerQuery: String = "",
    /** The filaments the picker offers. */
    val choices: FilamentChoices = FilamentChoices(),
    /** Some object carries colour paint (the sheet's note, color-painting AC26). */
    val colorPaint: Boolean = false,
) {
    /** "Same as slot N" (merge): the row goes to [slot]. */
    fun withPick(row: Int, slot: Int): ImportMatch =
        copy(targets = targets.mapIndexed { i, t -> if (i == row) slot else t }, kinds = kinds.mapIndexed { i, k -> if (i == row) kindOfRef(row, slots[slot].ref, slots[slot].name) else k }, pickerRow = null, pickerQuery = "")

    /**
     * How a filament relates to [row]'s file filament (AC39), for the tag after a pick and the picker's badges: same short preset name =
     * [MatchKind.Name], same material type = [MatchKind.Type], else null. A ref the picker does not list (a project slot's custom profile) only
     * compares by name.
     */
    private fun kindOfRef(row: Int, ref: String, name: String): MatchKind? {
        val choice = choices.yours.firstOrNull { it.ref == ref } ?: choices.library.firstOrNull { it.ref == ref }
        return kindOf(row, name = choice?.fullName ?: name, type = choice?.type.orEmpty())
    }

    private fun kindOf(row: Int, name: String, type: String): MatchKind? {
        val file = info.filaments.getOrNull(used[row]) ?: return null
        return when {
            file.name.isNotBlank() && shortPresetName(file.name).equals(shortPresetName(name), ignoreCase = true) -> MatchKind.Name
            file.type.isNotBlank() && file.type.equals(type, ignoreCase = true) -> MatchKind.Type
            else -> null
        }
    }

    /** The slot is used by no other row and was created by this import: the row's filament can change in place. */
    private fun ownsSlot(row: Int): Boolean = targets[row] >= baseCount && targets.indices.none { it != row && targets[it] == targets[row] }

    private fun rowColor(row: Int): Long =
        info.filaments.getOrNull(used[row])?.color ?: UNKNOWN_COLORS[used[row] % UNKNOWN_COLORS.size]

    /**
     * Picking a filament for [row] (AC39): only this row's profile changes. A slot the row owns changes in place; a slot it shares with other
     * rows or that belongs to the project gives the row a slot of its own (file colour) while there is room, else nothing changes.
     */
    fun withFilament(row: Int, choice: FilamentChoice): ImportMatch {
        val picked = SlotOption(ref = choice.ref, name = choice.name, color = rowColor(row))
        val closed = copy(pickerRow = null, pickerQuery = "")
        val kindsCleared = kinds.mapIndexed { i, k -> if (i == row) kindOf(row, name = choice.fullName, type = choice.type) else k }
        if (ownsSlot(row)) {
            val t = targets[row]
            return closed.copy(slots = slots.mapIndexed { i, s -> if (i == t) s.copy(ref = picked.ref, name = picked.name) else s }, kinds = kindsCleared, overflowRows = overflowRows - row)
        }
        val orphan = slots.indices.firstOrNull { it >= baseCount && it !in targets }
        val target = when {
            orphan != null -> orphan
            slots.size < maxSlots -> slots.size
            else -> return closed
        }
        val nextSlots = if (target < slots.size) slots.mapIndexed { i, s -> if (i == target) picked else s } else slots + picked
        return closed.copy(slots = nextSlots, targets = targets.mapIndexed { i, t -> if (i == row) target else t }, kinds = kindsCleared, overflowRows = overflowRows - row)
    }

    /** What to store: slots to append to the project's (only the created ones some row still uses) and [objects] with their final slots. */
    class Result(val newSlots: List<SlotOption>, val objects: List<NewObject>)

    fun finish(objects: List<NewObject>): Result {
        val usedTargets = targets.toSet()
        val keep = slots.indices.filter { it < baseCount || it in usedTargets }
        val finalIndex = keep.withIndex().associate { (position, old) -> old to position }
        fun slotOf(fileIndex: Int): Int = used.indexOf(fileIndex).takeIf { it >= 0 }?.let { finalIndex[targets[it]] } ?: 0
        return Result(
            newSlots = keep.filter { it >= baseCount }.map { slots[it] },
            objects = objects.map { o ->
                o.copy(
                    filamentSlot = if (o.parts.isEmpty()) slotOf(o.filamentSlot) else 0,
                    parts = o.parts.map { it.copy(filamentSlot = slotOf(it.filamentSlot)) },
                )
            },
        )
    }

    /**
     * The colour paint's state map (color-painting AC25): index = state of the file (its 1-based filament number, 0 = the part's own filament),
     * value = the project slot's state (1-based). Rows the file's paint uses go where their row goes; state 0 stays.
     */
    fun paintStateMap(): List<Int> {
        val usedTargets = targets.toSet()
        val keep = slots.indices.filter { it < baseCount || it in usedTargets }
        val finalIndex = keep.withIndex().associate { (position, old) -> old to position }
        return List(PAINT_STATES + 1) { state ->
            if (state == 0) 0 else (used.indexOf(state - 1).takeIf { it >= 0 }?.let { finalIndex[targets[it]] } ?: 0) + 1
        }
    }

    private fun tagOf(kind: MatchKind?): String? = when (kind) {
        MatchKind.Name, MatchKind.Id -> Strings.MultiColor.MATCH_MATCHED
        MatchKind.Type -> Strings.MultiColor.MATCH_SAME_MATERIAL
        null -> null
    }

    /** [pro] = the picker shows no "Pro" badge (free users get it on slots other than 1). */
    fun render(pro: Boolean): MatchFilamentsState {
        val notes = buildList {
            if (overflowRows.isNotEmpty()) add(MatchNoteState(text = Strings.MultiColor.matchOverflow(count = used.size, max = maxSlots, first = overflowRows.min() + 1), warning = true))
            if (colorPaint) add(MatchNoteState(text = if (pro) Strings.MultiColor.MATCH_NOTE_PAINT_PRO else Strings.MultiColor.MATCH_NOTE_PAINT_FREE, warning = false))
        }
        val rows = used.mapIndexed { row, fileIndex ->
            val filament = info.filaments.getOrNull(fileIndex)
            val slot = slots[targets[row]]
            val name = filament?.name?.let { shortPresetName(it) }.orEmpty().ifBlank { filament?.type.orEmpty() }.ifBlank { Strings.MultiColor.matchFilamentTitle(fileIndex + 1) }
            MatchRowState(
                index = row,
                fileColor = filament?.color ?: slot.color,
                name = name,
                sub = Strings.MultiColor.matchUsedBy(users[row]),
                slotNumber = "${targets[row] + 1}",
                slotColor = slot.color,
                slotName = slot.name,
                tag = tagOf(kinds[row]),
                a11y = Strings.MultiColor.matchRowA11y(filament = name, slot = targets[row] + 1),
            )
        }
        val picker = pickerRow?.let { row -> renderPicker(row = row, title = rows[row].name, pro = pro) }
        return MatchFilamentsState(
            title = Strings.MultiColor.MATCH_TITLE,
            fileName = fileName,
            sub = Strings.MultiColor.matchSub(source = sourceName(info), filaments = used.size, parts = partCount),
            notes = notes,
            sectionTitle = Strings.MultiColor.MATCH_SECTION,
            rows = rows,
            picker = picker,
            importLabel = Strings.MultiColor.MATCH_IMPORT,
            cancelLabel = Strings.CANCEL,
        )
    }

    private fun renderPicker(row: Int, title: String, pro: Boolean): MatchPickerState {
        val own = ownsSlot(row)
        val currentRef = slots[targets[row]].ref
        val words = SearchWords(pickerQuery)
        fun rows(list: List<FilamentChoice>) = list.filter { words.matches(it.search) }.map {
            MatchChoiceRow(ref = it.ref, name = it.name, subtitle = it.type, color = it.color, current = own && it.ref == currentRef, tag = tagOf(kindOf(row, name = it.fullName, type = it.type)))
        }
        val yours = rows(choices.yours)
        val library = rows(choices.library)
        val kept = slots.indices.filter { it < baseCount || it in targets }
        val same = kept.filter { !(own && it == targets[row]) }.map { i ->
            MatchSlotRow(
                slot = i,
                number = "${i + 1}",
                title = Strings.MultiColor.matchSameAsSlot(i + 1),
                name = slots[i].name,
                color = slots[i].color,
                current = !own && i == targets[row],
                badge = if (pro || i == 0) null else Strings.Pro.BADGE,
            )
        }
        return MatchPickerState(
            title = title,
            query = pickerQuery,
            searchPlaceholder = Strings.MultiColor.MATCH_SEARCH_PLACEHOLDER,
            yoursTitle = Strings.MultiColor.MATCH_PICK_YOURS,
            yours = yours,
            libraryTitle = Strings.MultiColor.MATCH_PICK_LIBRARY,
            library = library,
            sameTitle = Strings.MultiColor.MATCH_PICK_SAME,
            same = if (pickerQuery.isBlank()) same else emptyList(),
            noResults = Strings.MultiColor.MATCH_NO_RESULTS.takeIf { yours.isEmpty() && library.isEmpty() && pickerQuery.isNotBlank() },
            cancelLabel = Strings.CANCEL,
        )
    }

    companion object {
        /** Colour paint states (filament slots) 1..24. */
        const val PAINT_STATES = 24

        private val UNKNOWN_COLORS = listOf(0xFFFF9A4DL, 0xFF3D8BFFL, 0xFF5CC27AL, 0xFFE5484DL, 0xFFA78BFAL, 0xFFFACC15L, 0xFF14B8A6L, 0xFF9CA3AFL)

        /** RGB distance (0 to 441) up to which a project's slot counts as the same colour (AC39). */
        const val CLOSE_COLOR = 30.0

        /**
         * Builds the match. [profileOf] gives the profile (and its fallback) for each used file filament, in [used] order; [base] = the project's
         * slots (empty for a new project). A row reuses a slot with the same profile and, for slots of the project, a close colour (for slots
         * this import created: the same colour); else it gets a new slot while there is room, else the last slot (AC40).
         */
        fun build(
            fileName: String,
            info: ThreeMfInfo,
            used: List<Int>,
            objects: List<NewObject>,
            profileOf: (fileIndex: Int) -> SlotOption,
            base: List<SlotOption>,
            maxSlots: Int,
        ): ImportMatch {
            val slots = base.toMutableList()
            val targets = ArrayList<Int>()
            val overflow = ArrayList<Int>()
            used.forEachIndexed { row, fileIndex ->
                val profile = profileOf(fileIndex)
                // A file that names no colour (PrusaSlicer without a config) gets a distinct one per filament, so they are not merged into one slot.
                val color = info.filaments.getOrNull(fileIndex)?.color ?: UNKNOWN_COLORS[fileIndex % UNKNOWN_COLORS.size]
                val reuse = slots.indices.firstOrNull { i -> slots[i].ref == profile.ref && colorDistance(slots[i].color, color) <= (if (i < base.size) CLOSE_COLOR else 0.0) }
                when {
                    reuse != null -> targets += reuse
                    slots.size < maxSlots -> { slots += SlotOption(ref = profile.ref, name = profile.name, color = color); targets += slots.lastIndex }
                    else -> { targets += maxSlots - 1; overflow += row }
                }
            }
            val usersOf = used.map { fileIndex ->
                objects.flatMap { o ->
                    val parts = if (o.parts.isEmpty()) listOfNotNull(o.name.takeIf { o.filamentSlot == fileIndex }) else o.parts.filter { it.filamentSlot == fileIndex }.map { it.name }
                    // Colour paint: the object itself names it (paint is not tied to a part's name).
                    parts + listOfNotNull(o.name.takeIf { fileIndex in o.paintFilaments })
                }.distinct()
            }
            return ImportMatch(
                fileName = fileName,
                info = info,
                used = used,
                users = usersOf,
                partCount = objects.sumOf { maxOf(1, it.parts.size) },
                slots = slots,
                baseCount = base.size,
                targets = targets,
                kinds = used.map { profileOf(it).matchKind },
                maxSlots = maxSlots,
                overflowRows = overflow,
                colorPaint = objects.any { o -> o.paint.color != null || o.parts.any { it.paint.color != null } },
            )
        }

        fun colorDistance(a: Long, b: Long): Double {
            fun ch(c: Long, shift: Int) = ((c shr shift) and 0xFF).toDouble()
            val dr = ch(a, 16) - ch(b, 16)
            val dg = ch(a, 8) - ch(b, 8)
            val db = ch(a, 0) - ch(b, 0)
            return sqrt(dr * dr + dg * dg + db * db)
        }

        /** "Bambu PLA Basic @BBL X1C" -> "Bambu PLA Basic". */
        fun shortPresetName(name: String): String = name.substringBefore(" @").trim()

        /** "MakerWorld" for Bambu / Orca files that say so, else the slicer; null when the file does not say. */
        fun sourceName(info: ThreeMfInfo): String? = when {
            info.origin.contains("makerworld", ignoreCase = true) || info.application.contains("makerworld", ignoreCase = true) -> "MakerWorld"
            info.source == ThreeMfSource.Prusa -> "PrusaSlicer"
            info.source == ThreeMfSource.Orca -> "Orca Slicer"
            info.source == ThreeMfSource.Bambu -> "Bambu Studio"
            else -> null
        }
    }
}

/** The "Match filaments" sheet (AC38); Cancel / Import = `onMatchCancelled` / `onMatchImportClicked`, a row = `onMatchSlotTapped(row)` (opens the picker). */
data class MatchFilamentsState(
    val title: String,
    val fileName: String,
    /** "From MakerWorld · 4 filaments · 5 parts". */
    val sub: String,
    val notes: List<MatchNoteState>,
    /** "FILAMENTS IN THE FILE". */
    val sectionTitle: String,
    val rows: List<MatchRowState>,
    /** The filament picker of a row, null = closed. */
    val picker: MatchPickerState?,
    /** "Import". */
    val importLabel: String,
    val cancelLabel: String,
)

data class MatchNoteState(val text: String, val warning: Boolean)

data class MatchRowState(
    val index: Int,
    /** The file's colour of the filament (0xAARRGGBB). */
    val fileColor: Long,
    val name: String,
    /** "used by Body, Scales". */
    val sub: String,
    /** Target slot number, 1-based. */
    val slotNumber: String,
    val slotColor: Long,
    val slotName: String,
    /** "Matched" (preset name or Orca id), "Same material" (type only), null = no tag (fallback or picked by the user). */
    val tag: String?,
    val a11y: String,
)

/**
 * The picker of a row (AC39): the user's filaments, the library (both searchable), then "Same as slot N". Intents: `onMatchFilamentPicked(ref)`,
 * `onMatchSlotPicked(slot)`, `onMatchSearchChanged(query)`, `onMatchPickerDismissed`.
 */
data class MatchPickerState(
    /** Name of the file's filament the picker is for. */
    val title: String,
    val query: String,
    val searchPlaceholder: String,
    val yoursTitle: String,
    val yours: List<MatchChoiceRow>,
    val libraryTitle: String,
    val library: List<MatchChoiceRow>,
    val sameTitle: String,
    /** Empty while a search is active and when there is no other slot. */
    val same: List<MatchSlotRow>,
    /** A search without result. */
    val noResults: String?,
    val cancelLabel: String,
)

data class MatchChoiceRow(
    /** User profile id or `lib:` ref. */
    val ref: String,
    val name: String,
    /** The material type, "PLA". */
    val subtitle: String,
    val color: Long,
    /** The row's slot has this filament (checkmark). */
    val current: Boolean,
    /** "Matched" (same preset as the file's filament), "Same material" (same type), null = neither. */
    val tag: String?,
)

data class MatchSlotRow(
    /** 0-based slot of the match. */
    val slot: Int,
    val number: String,
    /** "Same as slot 2". */
    val title: String,
    /** The slot's filament. */
    val name: String,
    val color: Long,
    val current: Boolean,
    /** "Pro" for free users on slots other than 1. */
    val badge: String?,
)
