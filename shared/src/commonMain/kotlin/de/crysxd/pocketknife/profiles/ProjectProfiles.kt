package de.crysxd.pocketknife.profiles

import io.github.aakira.napier.Napier
import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.canvas.ExcludedArea
import de.crysxd.pocketknife.settings.schema.AreaList
import de.crysxd.pocketknife.feature.project.FilamentLabel
import de.crysxd.pocketknife.feature.project.FlushSettings
import de.crysxd.pocketknife.feature.project.ProfileNames
import de.crysxd.pocketknife.feature.project.ProjectChanges
import de.crysxd.pocketknife.feature.project.ProjectPlateType
import de.crysxd.pocketknife.feature.project.ProjectFile
import de.crysxd.pocketknife.feature.project.ProjectProfileSet
import de.crysxd.pocketknife.feature.project.ProjectSnapshots
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.store.ProfileSummary
import de.crysxd.pocketknife.profiles.library.PresetTable
import de.crysxd.pocketknife.profiles.store.FilamentRepository
import de.crysxd.pocketknife.profiles.store.PrintProfileRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import de.crysxd.pocketknife.profiles.store.resultOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * What a project's three profile slots resolve to right now (AC9, AC10): the live config when the reference resolves, else the
 * snapshot, else a fallback ([fallback] = true, the UI shows `Strings.PROFILE_FALLBACK`). The ids are the effective ones.
 */
data class ResolvedProfiles(
    val printerId: String,
    val printProfileId: String,
    val filamentIds: List<String>,
    /** Effective configs: saved profile (or snapshot) + [changes] (what the engine gets). */
    val printer: Map<String, String>,
    val print: Map<String, String>,
    val filaments: List<Map<String, String>>,
    val names: ProfileNames,
    /** What the resolved configs are now; written to `profiles.json` when [snapshotChanged]. */
    val snapshots: ProjectSnapshots,
    val snapshotChanged: Boolean,
    val fallback: Boolean,
    /** The saved profiles (or their snapshots) without the project's changes; the editor measures its markers against these. */
    val savedPrinter: Map<String, String> = printer,
    val savedPrint: Map<String, String> = print,
    val savedFilaments: List<Map<String, String>> = filaments,
    /** The project's changes, without keys that equal the saved value (project-changes AC14). */
    val changes: ProjectChanges = ProjectChanges(),
    /** Slots that run on their snapshot because the saved profile is gone ("Project only" rows, project-changes AC17). */
    val snapshotOnly: SnapshotOnly = SnapshotOnly(),
) {
    /** The same profiles with other project [changes] (normalized against the saved values). */
    fun withChanges(next: ProjectChanges): ResolvedProfiles {
        val normalized = next.sharedBetweenSlots(filamentIds).normalized(savedPrinter = savedPrinter, savedPrint = savedPrint, savedFilaments = savedFilaments)
        val filaments = savedFilaments.mapIndexed { i, saved -> saved + normalized.filaments.getOrNull(i).orEmpty() }
        return copy(
            printer = savedPrinter + normalized.printer,
            print = savedPrint + normalized.print,
            filaments = filaments,
            // The colour follows the project's changes (a colour edited with Done shows on the chip, canvas and Projects card).
            names = names.copy(filaments = names.filaments.mapIndexed { i, label -> label.copy(color = FilamentColors.of(filaments.getOrNull(i).orEmpty())) }),
            changes = normalized,
        )
    }
}

/** Which slots of a project resolved from their snapshot (the profile was deleted, or its library preset is gone); filament = slot 0. */
data class SnapshotOnly(val printer: Boolean = false, val print: Boolean = false, val filament: Boolean = false)

/**
 * Glue between a project and the three profile repositories: defaults for new projects (AC11, AC18) and
 * resolving a project's references with snapshots. All operations are `suspend` + `Result`; they never change the active printer.
 *
 * @param ready startup gate (AC15 migration + dev seed), awaited before the first read.
 */
class ProjectProfiles(
    internal val printers: PrinterRepository,
    internal val filaments: FilamentRepository,
    internal val prints: PrintProfileRepository,
    private val library: Library,
    /** Cache directory for assembled engine configs (`<cacheDir>/engine`). */
    configDir: String,
    private val ready: suspend () -> Unit = {},
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Pro AC18: a locked printer is not picked for a new project (the active printer may be one after a lapse); existing projects keep theirs (AC20). */
    private val isPrinterLocked: (String) -> Boolean = { false },
    private val slotMemory: ToolSlotMemory = ToolSlotMemory(),
) {
    private val assembler = ConfigAssembler(dir = configDir)

    /** The nozzle switch of this project's profile stores (Process sheet and printer editor). */
    val nozzleSwitch: NozzleSwitch = NozzleSwitch(printers = printers, prints = prints)

    /** One writer at a time: a slice and a 3MF export assembling together must not prune each other's file. */
    private val assembleLock = Mutex()

    /** Printer = active, filament = last used else Generic PLA, print = last used if compatible else the printer's default (AC11, AC18). */
    suspend fun newProjectProfiles(): Result<ProjectProfileSet> = resultOf {
        prepare()
        val active = printers.activeId.value ?: throw NoSuchElementException("no printer")
        val printerId = if (isPrinterLocked(active)) printers.profiles.value.firstOrNull { !isPrinterLocked(it.id) }?.id ?: active else active
        // Last used filament, only while it still exists and is compatible with the printer (a deleted custom filament, a library preset gone).
        val lastFilament = filaments.activeId.value?.takeIf { id -> isUsableFilament(id = id, printerId = printerId) }
        val filamentId = lastFilament ?: ProfileRef.formatPreset(Library.SEED_FILAMENT)
        val printId = lastPrintId(printerId) ?: ProfileRef.formatPreset(printers.defaultPrintOf(printerId) ?: Library.SEED_PRINT)
        val resolved = resolve(
            printerId = printerId,
            printProfileId = printId,
            filamentIds = listOf(filamentId),
            names = ProfileNames(),
            snapshots = null,
        )
        ProjectProfileSet(
            printerId = resolved.printerId,
            printProfileId = resolved.printProfileId,
            filamentIds = resolved.filamentIds,
            names = resolved.names,
            snapshots = resolved.snapshots,
        )
    }

    /** The filament still exists and is compatible with the printer. */
    private suspend fun isUsableFilament(id: String, printerId: String): Boolean =
        describeFilament(id, printerId)?.let { if (it.base == null) it.customCompatible else it.base in compatibleFilaments(printerId) } == true

    /** Tools of a tool changer (`nozzle_diameter` count > 1, not a Bambu dual-nozzle), null for every other printer. */
    fun toolCount(printer: Map<String, String>): Int? =
        (printer["nozzle_diameter"]?.split(',')?.size ?: 1).takeIf { it > 1 && !ConfigAssembler.isBblPrinter(printer) }

    /** Multi-color AC56: the user set up [slots] on the tool changer [printerId]. */
    fun rememberToolSlots(printerId: String, slots: ToolSlots) =
        slotMemory.save(printerId = printerId, slots = slots, knownPrinters = printers.profiles.value.map { it.id }.toSet() + printerId)

    /**
     * The slots last set up on the tool changer [printerId], at most [tools] (multi-color AC56). A filament that is gone or does not fit the
     * printer any more is replaced by [fallback]; its colour stays. Null = nothing remembered.
     */
    suspend fun rememberedToolSlots(printerId: String, tools: Int, fallback: String): ToolSlots? {
        val slots = slotMemory.load(printerId) ?: return null
        return ToolSlots(
            filaments = slots.filaments.take(tools).map { id -> if (isUsableFilament(id = id, printerId = printerId)) id else fallback },
            colors = slots.colors.take(tools),
        )
    }

    /** [newProjectProfiles] for a project that is created without the editor's empty plate: a tool changer starts with its remembered slots. */
    suspend fun newProjectProfilesWithToolSlots(): Result<ProjectProfileSet> = newProjectProfiles().mapCatching { set ->
        val tools = printers.resolve(set.printerId).getOrNull()?.let { toolCount(it.values) } ?: return@mapCatching set
        val slots = rememberedToolSlots(printerId = set.printerId, tools = tools, fallback = set.filamentIds.first()) ?: return@mapCatching set
        val resolved = resolve(set.copy(filamentIds = slots.filaments, names = set.names.copy(filaments = emptyList()), snapshots = null)).getOrThrow()
        set.copy(filamentIds = resolved.filamentIds, names = resolved.names, snapshots = resolved.snapshots, slotColors = slots.colors)
    }

    /**
     * The user's filament that fits a filament of an imported file (multi-color AC39): same preset name, else same Orca filament id, else same
     * type (the first one); [MatchedFilament.kind] says which. Null when none fits.
     */
    suspend fun matchUserFilament(name: String, orcaId: String, type: String): MatchedFilament? {
        prepare()
        val all = filaments.profiles.value.filter { it.kind == LibraryKind.Filament }
        fun short(text: String) = text.substringBefore(" @").trim().lowercase()
        suspend fun values(id: String) = filaments.resolve(id).getOrNull()?.values.orEmpty()
        fun found(p: ProfileSummary, values: Map<String, String>, kind: MatchKind) =
            MatchedFilament(ref = p.id, name = p.name.substringBefore(" @").trim(), color = FilamentColors.of(values), kind = kind)
        if (name.isNotBlank()) all.firstOrNull { short(it.name) == short(name) }?.let { return found(it, values(it.id), MatchKind.Name) }
        if (orcaId.isNotBlank()) all.forEach { p -> values(p.id).let { v -> if (v["filament_id"] == orcaId) return found(p, v, MatchKind.Id) } }
        if (type.isNotBlank()) all.forEach { p -> values(p.id).let { v -> if (v["filament_type"]?.firstValue().equals(type, ignoreCase = true)) return found(p, v, MatchKind.Type) } }
        return null
    }

    /**
     * The filaments a "Match filaments" row can pick (multi-color AC39): the user's filaments as the Filaments tab lists them (compatible with
     * the printer, list order) and the library filaments compatible with the printer (vendor, name). [printerId] null or gone = the active printer.
     */
    suspend fun filamentChoices(printerId: String?): FilamentChoices {
        prepare()
        val printer = printerId?.takeIf { id -> printers.profiles.value.any { it.id == id } } ?: printers.activeId.value ?: return FilamentChoices()
        val table = filaments.presetTable().getOrNull()
        val compat = filaments.compatibleLibraryRefs(printer).getOrNull().orEmpty()
        val compatSet = compat.toSet()
        val customOk = filaments.compatibleCustomIds(printer).getOrNull()
        val yours = filaments.profiles.value.filter { it.kind == LibraryKind.Filament }.mapNotNull { user ->
            if (user.base != null && !user.missingFromLibrary && user.base !in compatSet) return@mapNotNull null
            if (user.base == null && customOk != null && user.id !in customOk) return@mapNotNull null
            val values = filaments.resolve(user.id).getOrNull()?.values.orEmpty()
            val type = values["filament_type"]?.firstValue().orEmpty().ifBlank { user.base?.let { filamentTypeOf(table, it) }.orEmpty() }
            val name = if (user.isCustom) user.name else shortUserProfileName(user.name, user.base)
            FilamentChoice(ref = user.id, name = name, type = type, color = FilamentColors.of(values), search = "${user.name} $type".lowercase())
        }
        val library = compat.map { ref ->
            val record = table?.indexOf(ref)
            fun summary(field: String) = record?.let { table.summary(it, field) }.orEmpty()
            val type = summary("filament_type")
            val vendor = summary("filament_vendor")
            FilamentChoice(
                ref = ProfileRef.formatPreset(ref),
                name = shortProfileName(ref.name),
                type = type,
                color = FilamentColors.of(mapOf("filament_type" to type)),
                search = "${ref.name} $vendor $type".lowercase(),
                vendor = vendor,
                fullName = ref.name,
            )
        }.sortedWith(compareBy({ it.vendor.lowercase() }, { it.fullName.lowercase() }))
        // Presets that differ only after " @" ("Bambu PLA Basic @BBL P2S" and "... @System") keep the suffix, like the Filaments tab.
        val duplicated = library.groupBy { it.vendor to it.name.lowercase() }.filterValues { it.size > 1 }.keys
        return FilamentChoices(
            yours = yours,
            library = library.map { if ((it.vendor to it.name.lowercase()) in duplicated) it.copy(name = it.fullName) else it },
        )
    }

    /**
     * The bed types ("plates") the printer [printerId] offers, in Orca's names (multi-plate AC35: Plate settings show "Bed type" only with
     * more than one). Empty for a custom printer, one without a choice, or while the library is unavailable.
     */
    suspend fun printerPlates(printerId: String): List<String> {
        prepare()
        return printers.platesOf(printerId)
    }

    /** Resolves [project] with [snapshots] (its `profiles.json`, null when it has none). */
    suspend fun resolve(project: ProjectFile, snapshots: ProjectSnapshots?): Result<ResolvedProfiles> = resultOf {
        prepare()
        resolve(
            printerId = project.printerId,
            printProfileId = project.printProfileId,
            filamentIds = project.filamentIds,
            names = project.profileNames,
            snapshots = snapshots,
            changes = project.changes,
        )
    }

    /** [resolve] for the profile choice of a project that does not exist yet (the editor before the first import). */
    suspend fun resolve(set: ProjectProfileSet): Result<ResolvedProfiles> = resultOf {
        prepare()
        resolve(printerId = set.printerId, printProfileId = set.printProfileId, filamentIds = set.filamentIds, names = set.names, snapshots = set.snapshots, changes = set.changes)
    }

    /**
     * AC1: the project switches to [printerId]; the filament refs stay; a library print preset the
     * new printer is not compatible with becomes the new printer's default print preset (user print profiles stay). Resolved live
     * (no snapshot), the caller stores the new snapshot.
     */
    suspend fun resolveWithPrinter(
        printerId: String,
        printProfileId: String,
        filamentIds: List<String>,
        names: ProfileNames,
        changes: ProjectChanges = ProjectChanges(),
        /** The project's current resolution: a slot whose ref stays and whose profile is gone keeps running on its snapshot (project-changes AC17). */
        previous: ResolvedProfiles? = null,
    ): Result<ResolvedProfiles> = resultOf {
        prepare()
        // One pass (AC8 + AC7): the print profile and the filament are both checked against the new printer.
        val printerName = printers.profiles.value.firstOrNull { it.id == printerId }?.name.orEmpty()
        val table = filaments.presetTable().getOrNull()
        // A printer that only lives in the project (snapshot) has no library compatibility to check against: the profiles stay as picked.
        val printerExists = printers.profiles.value.any { it.id == printerId }
        // Nozzle and plate AC3: every slot is checked (a slot that stays compatible keeps its filament).
        val compatibleSet = if (printerExists) compatibleFilaments(printerId) else emptySet()
        val filamentDecisions = filamentIds.map { id ->
            id.takeIf { printerExists }?.let { describeFilament(it, printerId) }?.let { current ->
                ActiveFilamentResolver.resolve(
                    current = current,
                    printerName = printerName,
                    compatible = compatibleSet,
                    typeOf = { ref -> filamentTypeOf(table, ref) },
                )
            } as? ActiveFilamentResolver.Decision.Switch
        }
        val printDecision = if (printerExists) decidePrint(printerId = printerId, ref = printProfileId, printerName = printerName, projectChange = changes.print["layer_height"]) else null
        // A printer without a library base (custom, like Orca's root "Voron 0.2"): a user profile that fits wins over the generic "Custom" presets,
        // like Orca, which lists only the user presets there. Those generic presets stay the fallback when nothing fits.
        val customPrinter = printers.profiles.value.firstOrNull { it.id == printerId }?.base == null
        // (A bare preset that does not switch is handled in the core resolve, every path goes through it.)
        val userFallback = if (printerExists && customPrinter && printDecision != null) {
            fittingUserPrint(printerId = printerId, layerHeight = changes.print["layer_height"] ?: layerHeightOf(printProfileId))
        } else {
            null
        }
        val nextPrintId = userFallback?.id ?: printDecision?.let { userCopyOf(prints.profiles.value, it.to) ?: ProfileRef.formatPreset(it.to) } ?: printProfileId
        val nextFilamentIds = filamentIds.mapIndexed { i, id ->
            filamentDecisions[i]?.let { userCopyOf(filaments.profiles.value, it.to) ?: ProfileRef.formatPreset(it.to) } ?: id
        }
        // Switched profiles are not announced (the "Switched to …" toast was removed).
        resolve(
            printerId = printerId,
            printProfileId = nextPrintId,
            filamentIds = nextFilamentIds,
            names = names,
            snapshots = previous?.keptSnapshots(printerId = printerId, printProfileId = nextPrintId, filamentIds = nextFilamentIds),
            changes = changes,
        )
    }

    private suspend fun compatibleFilaments(printerId: String): Set<LibraryRef> = filaments.compatibleLibraryRefs(printerId).getOrNull().orEmpty().toSet()

    private fun filamentTypeOf(table: PresetTable?, ref: LibraryRef): String =
        table?.let { t -> t.indexOf(ref)?.let { t.summary(it, "filament_type") } }.orEmpty()

    /** The project's filament as the resolver needs it; null when it does not exist (deleted custom filament, preset gone) or cannot be read. */
    private suspend fun describeFilament(ref: String, printerId: String): ActiveFilamentResolver.Current? {
        val table = filaments.presetTable().getOrNull()
        val preset = ProfileRef.parsePreset(ref)
        if (preset != null) {
            if (preset.kind != LibraryKind.Filament || table?.indexOf(preset) == null) return null
            return ActiveFilamentResolver.Current(base = preset, name = preset.name, type = filamentTypeOf(table, preset))
        }
        val summary = filaments.profiles.value.firstOrNull { it.id == ref } ?: return null
        val base = summary.base
        if (base == null) {
            // Custom: its own type, and its own compatible_printers / condition against the printer.
            val type = filaments.resolve(ref).getOrNull()?.values?.get("filament_type")?.firstValue().orEmpty()
            return ActiveFilamentResolver.Current(base = null, name = summary.name, type = type, customCompatible = filaments.isCustomCompatible(id = ref, printerId = printerId))
        }
        return ActiveFilamentResolver.Current(base = base, name = summary.name, type = filamentTypeOf(table, base))
    }

    /**
     * The user's unchanged profile of the library preset [ref] (no saved changes, library name), first in list order; the auto-switch picks it instead of
     * the bare preset, so the list does not show the preset twice. A copy with changes is not picked (it would apply them silently).
     */
    private fun userCopyOf(profiles: List<ProfileSummary>, ref: LibraryRef): String? =
        profiles.firstOrNull { it.base == ref && it.overrideCount == 0 && it.name == ref.name }?.id

    /** A user print profile that accepts [printerId] (custom: its own compatibility; library based: its base fits), same layer height first. */
    private suspend fun fittingUserPrint(printerId: String, layerHeight: String): ProfileSummary? {
        val compatible = prints.compatibleLibraryRefs(printerId).getOrNull().orEmpty().toSet()
        val fitting = prints.profiles.value.filter { p ->
            val base = p.base
            if (base != null) base in compatible else prints.isCustomCompatible(id = p.id, printerId = printerId)
        }
        val wanted = layerHeight.trim().toDoubleOrNull()
        return fitting.firstOrNull { wanted != null && layerHeightOf(it.id).trim().toDoubleOrNull()?.let { h -> kotlin.math.abs(h - wanted) < 1e-6 } == true }
            ?: fitting.firstOrNull()
    }

    /** `layer_height` of a print profile id or `lib:` ref; empty when unknown. */
    private suspend fun layerHeightOf(id: String): String {
        ProfileRef.parsePreset(id)?.let { ref ->
            val table = prints.presetTable().getOrNull() ?: return ""
            return table.indexOf(ref)?.let { table.summary(it, "layer_height") }.orEmpty()
        }
        return prints.resolve(id).getOrNull()?.values?.get("layer_height")?.firstValue().orEmpty()
    }

    private fun describePrintName(id: String): String =
        ProfileRef.parsePreset(id)?.let { shortProfileName(it.name) } ?: prints.profiles.value.firstOrNull { it.id == id }?.name.orEmpty()

    private fun preferCopy(profiles: List<ProfileSummary>, id: String): String =
        ProfileRef.parsePreset(id)?.let { userCopyOf(profiles, it) } ?: id

    private suspend fun decidePrint(printerId: String, ref: String, printerName: String, projectChange: String?): ActivePrintProfileResolver.Decision.Switch? {
        val current = describePrint(ref, projectChange, printerId) ?: return null
        val compatible = prints.compatibleLibraryRefs(printerId).getOrNull() ?: return null
        val table = prints.presetTable().getOrNull()
        return ActivePrintProfileResolver.resolve(
            current = current,
            printerName = printerName,
            compatible = compatible,
            layerHeightOf = { r -> table?.let { t -> t.indexOf(r)?.let { t.summary(it, "layer_height") } }.orEmpty() },
            default = printers.defaultPrintOf(printerId),
        ) as? ActivePrintProfileResolver.Decision.Switch
    }

    /**
     * The project's print profile as the resolver needs it; null when it does not exist (deleted profile, preset gone) or cannot be read.
     * Its layer height is the effective one: the saved profile's value, or the project's change of it ([projectChange], print-settings AC7).
     */
    private suspend fun describePrint(ref: String, projectChange: String?, printerId: String): ActivePrintProfileResolver.Current? {
        val table = prints.presetTable().getOrNull()
        val preset = ProfileRef.parsePreset(ref)
        if (preset != null) {
            val record = table?.indexOf(preset)
            if (preset.kind != LibraryKind.Process || record == null) return null
            return ActivePrintProfileResolver.Current(base = preset, name = preset.name, layerHeight = projectChange ?: table.summary(record, "layer_height").orEmpty())
        }
        val summary = prints.profiles.value.firstOrNull { it.id == ref } ?: return null
        val layerHeight = projectChange ?: prints.resolve(ref).getOrNull()?.values?.get("layer_height")?.firstValue().orEmpty()
        val customCompatible = summary.base != null || prints.isCustomCompatible(id = ref, printerId = printerId)
        return ActivePrintProfileResolver.Current(base = summary.base, name = summary.name, layerHeight = layerHeight, customCompatible = customCompatible)
    }

    /** AC12, AC19: writes the merged engine config of [resolved] into the cache. [slotColors]: multi-color slot colours (ARGB per slot). */
    suspend fun assemble(
        resolved: ResolvedProfiles,
        slotColors: List<Long> = emptyList(),
        flush: FlushSettings? = null,
        /** The project's plate type (nozzle-and-plate AC11): the config's `curr_bed_type` is the project's plate, else the printer's default plate. */
        plateType: String? = null,
    ): Result<AssembledConfig> = resultOf {
        val plate = ProjectPlateType.normalize(plateType) ?: printers.profiles.value.firstOrNull { it.id == resolved.printerId }?.defaultPlate?.let { ProjectPlateType.normalize(it) }
        val withPlate = if (plate == null) resolved else resolved.copy(printer = resolved.printer + (ProjectPlateType.KEY to plate))
        AssembledConfig(
            path = assembleLock.withLock { withContext(io) { assembler.write(withPlate, slotColors, flush) } },
            resolved = resolved,
            overrides = ConfigAssembler.engineOverrides(resolved, flush),
        )
    }

    /** Rows of the printer sheet: the user printers. The Filaments sheet is `FilamentsViewModel`. */
    suspend fun sheetEntries(resolved: ResolvedProfiles): Result<SheetEntries> = resultOf {
        prepare()
        val printerEntries = printers.profiles.value.map { summary ->
            val values = printers.resolve(summary.id).getOrNull()?.values ?: emptyMap()
            val bed = PrinterGeometry.bed(values)
            PrinterEntry(id = summary.id, name = summary.name, nozzle = PrinterGeometry.nozzle(values), width = bed.width, depth = bed.depth, height = bed.height)
        }
        SheetEntries(printers = printerEntries)
    }

    private suspend fun prepare() {
        ready()
        printers.load().getOrThrow()
        filaments.load().getOrThrow()
        prints.load().getOrThrow()
    }

    private suspend fun lastPrintId(printerId: String): String? {
        val id = prints.activeId.value ?: return null
        val summary = prints.profiles.value.firstOrNull { it.id == id } ?: return null
        val base = summary.base ?: return id.takeIf { prints.isCustomCompatible(id = id, printerId = printerId) }
        val compatible = prints.compatibleLibraryRefs(printerId).getOrNull() ?: return null
        return id.takeIf { base in compatible }
    }

    /** [fromSnapshot]: the saved profile is gone and the slot runs on the project's snapshot. */
    private class Slot(val values: Map<String, String>, val name: String, val ref: String, val fallback: Boolean, val fromSnapshot: Boolean = false)

    /** The snapshots of a slot whose ref stays; a slot that moved to another profile has none (its snapshot belongs to the old one). */
    private fun ResolvedProfiles.keptSnapshots(printerId: String, printProfileId: String, filamentIds: List<String>) = ProjectSnapshots(
        printer = if (printerId == this.printerId) snapshots.printer else emptyMap(),
        print = if (printProfileId == this.printProfileId) snapshots.print else emptyMap(),
        filaments = filamentIds.mapIndexed { i, id -> if (id == this.filamentIds.getOrNull(i)) snapshots.filaments.getOrNull(i).orEmpty() else emptyMap() },
    )

    private suspend fun resolve(
        printerId: String,
        printProfileId: String,
        filamentIds: List<String>,
        names: ProfileNames,
        snapshots: ProjectSnapshots?,
        changes: ProjectChanges = ProjectChanges(),
    ): ResolvedProfiles {
        val printer = printerSlot(printerId = printerId, name = names.printer, snapshot = snapshots?.printer)
        // A bare library preset the user has an unchanged copy of runs as that copy (no twin rows in the lists), whatever path set it.
        // On a custom printer a bare preset the user never added (the seed a project gets before it has a printer) gives way to a user profile that
        // fits, like Orca, which lists only user presets there.
        val copied = preferCopy(prints.profiles.value, printProfileId)
        val customPrinter = printers.profiles.value.firstOrNull { it.id == printer.ref }?.let { it.base == null } == true
        val printRef = if (customPrinter && ProfileRef.parsePreset(copied) != null) {
            fittingUserPrint(printerId = printer.ref, layerHeight = changes.print["layer_height"] ?: layerHeightOf(copied))?.id ?: copied
        } else {
            copied
        }
        val print = printSlot(ref = printRef, printerId = printer.ref, name = names.print, snapshot = snapshots?.print)
        val slots = filamentIds.map { preferCopy(filaments.profiles.value, it) }.ifEmpty { listOf("") }
        val filamentSlots = slots.mapIndexed { i, ref ->
            filamentSlot(ref = ref, name = names.filaments.getOrNull(i)?.name, snapshot = snapshots?.filaments?.getOrNull(i))
        }
        val labels = filamentSlots.map { FilamentLabel(name = it.name, color = FilamentColors.of(it.values)) }
        val next = ProjectSnapshots(printer = printer.values, print = print.values, filaments = filamentSlots.map { it.values })
        val plain = ResolvedProfiles(
            printerId = printer.ref,
            printProfileId = print.ref,
            filamentIds = filamentSlots.map { it.ref },
            printer = printer.values,
            print = print.values,
            filaments = filamentSlots.map { it.values },
            names = ProfileNames(printer = printer.name, print = print.name, filaments = labels),
            snapshots = next,
            snapshotChanged = next != snapshots,
            fallback = printer.fallback || print.fallback || filamentSlots.any { it.fallback },
            snapshotOnly = SnapshotOnly(printer = printer.fromSnapshot, print = print.fromSnapshot, filament = filamentSlots.first().fromSnapshot),
        )
        if (plain.fallback) Napier.w(tag = TAG, message = "Project profiles fell back to the active ones (printer ${plain.printerId}, print ${plain.printProfileId}, filaments ${plain.filamentIds})")
        return if (changes.isEmpty) plain else plain.withChanges(changes)
    }

    private suspend fun printerSlot(printerId: String, name: String, snapshot: Map<String, String>?): Slot {
        printers.resolve(printerId).getOrNull()?.let {
            return Slot(values = it.values, name = printers.profiles.value.firstOrNull { p -> p.id == printerId }?.name ?: name, ref = printerId, fallback = false)
        }
        if (!snapshot.isNullOrEmpty()) return Slot(values = snapshot, name = name, ref = printerId, fallback = false, fromSnapshot = true)
        val active = printers.activeId.value ?: throw NoSuchElementException("no printer")
        val resolved = printers.resolve(active).getOrThrow()
        return Slot(values = resolved.values, name = printers.profiles.value.firstOrNull { it.id == active }?.name.orEmpty(), ref = active, fallback = true)
    }

    private suspend fun printSlot(ref: String, printerId: String, name: String, snapshot: Map<String, String>?): Slot {
        live(ref = ref, kind = LibraryKind.Process)?.let { return Slot(values = it.first, name = it.second, ref = ref, fallback = false) }
        if (!snapshot.isNullOrEmpty()) return Slot(values = snapshot, name = name, ref = ref, fallback = false, fromSnapshot = true)
        val fallback = ProfileRef.formatPreset(printers.defaultPrintOf(printerId) ?: Library.SEED_PRINT)
        val resolved = live(ref = fallback, kind = LibraryKind.Process) ?: throw NoSuchElementException("no print profile")
        return Slot(values = resolved.first, name = resolved.second, ref = fallback, fallback = true)
    }

    private suspend fun filamentSlot(ref: String, name: String?, snapshot: Map<String, String>?): Slot {
        live(ref = ref, kind = LibraryKind.Filament)?.let { return Slot(values = it.first, name = it.second, ref = ref, fallback = false) }
        if (!snapshot.isNullOrEmpty()) return Slot(values = snapshot, name = name.orEmpty(), ref = ref, fallback = false, fromSnapshot = true)
        val fallback = ProfileRef.formatPreset(Library.SEED_FILAMENT)
        val resolved = live(ref = fallback, kind = LibraryKind.Filament) ?: throw NoSuchElementException("no filament")
        return Slot(values = resolved.first, name = resolved.second, ref = fallback, fallback = true)
    }

    /** Config + display name of a filament / print reference, null when it does not resolve (deleted profile, preset gone). */
    private suspend fun live(ref: String, kind: LibraryKind): Pair<Map<String, String>, String>? {
        if (ref.isEmpty()) return null
        val preset = ProfileRef.parsePreset(ref)
        if (preset != null) {
            if (preset.kind != kind) return null
            val values = withContext(io) { library.resolveLock.withLock { library.resolve(preset) } }.getOrNull() ?: return null
            return values to preset.name
        }
        return when (kind) {
            LibraryKind.Filament -> filaments.resolve(ref).getOrNull()?.let { r -> filaments.profiles.value.firstOrNull { p -> p.id == ref }?.let { r.values to it.name } }
            LibraryKind.Process -> prints.resolve(ref).getOrNull()?.let { r -> prints.profiles.value.firstOrNull { p -> p.id == ref }?.let { r.values to it.name } }
            else -> null
        }
    }
}

/** How a user filament was found for a filament of an imported 3MF (multi-color AC39), in the order tried. */
enum class MatchKind { Name, Id, Type }

/** A user filament that fits a filament of an imported 3MF. */
class MatchedFilament(val ref: String, val name: String, val color: Long, val kind: MatchKind)

/** A filament a "Match filaments" row can pick: [ref] is a user profile id or a `lib:` ref. */
data class FilamentChoice(
    val ref: String,
    val name: String,
    val type: String,
    val color: Long,
    /** Lower case text the search matches. */
    val search: String,
    val vendor: String = "",
    val fullName: String = name,
)

data class FilamentChoices(val yours: List<FilamentChoice> = emptyList(), val library: List<FilamentChoice> = emptyList())

/** Filament colours: Orca presets carry none (`filament_colour` is a project key), so a type default is used. */
internal object FilamentColors {
    private const val FALLBACK = 0xFFFF9A4DL
    private val byType = mapOf(
        "PLA" to 0xFFFF9A4DL,
        "PETG" to 0xFF3D8BFFL,
        "ABS" to 0xFF3A3D44L,
        "ASA" to 0xFFF2F2F0L,
        "TPU" to 0xFF5CC27AL,
    )

    /** A colour the preset itself defines (`filament_colour` / `default_filament_colour`), null when there is none. */
    fun explicit(values: Map<String, String>): Long? =
        listOf("filament_colour", "default_filament_colour").firstNotNullOfOrNull { key ->
            val text = values[key]?.trim()?.trim('"')?.substringBefore(';')?.removePrefix("#").orEmpty()
            if (text.length == 6) text.toLongOrNull(16)?.let { 0xFF000000L or it } else null
        }

    /** "#RRGGBB" of an ARGB colour from [of]. */
    fun hex(argb: Long): String = "#" + (argb and 0xFFFFFFL).toString(16).uppercase().padStart(6, '0')

    fun of(values: Map<String, String>): Long =
        explicit(values) ?: byType[values["filament_type"]?.substringBefore(';')?.uppercase()] ?: FALLBACK
}

class PrinterEntry(val id: String, val name: String, val nozzle: String, val width: Double, val depth: Double, val height: Double)

class SheetEntries(val printers: List<PrinterEntry>)

/** First element of an Orca serialized vector (`"220,220"`, `"PLA;PLA"`), unquoted. */
internal fun String.firstValue(): String = trim().substringBefore(';').substringBefore(',').trim('"')

/** Bed + nozzle of a resolved printer config. */
internal object PrinterGeometry {
    private val DEFAULT = Bed(width = 220.0, depth = 220.0, height = 250.0)

    /**
     * `printable_area` (`0x0,350x0,...` points) and `printable_height`: bounding box as size, the outline as polygon unless it is an
     * axis aligned rectangle (delta / custom shapes are drawn and checked as they are), `bed_exclude_area` rectangles; all in bed
     * coordinates (origin = front-left of the bounding box).
     */
    fun bed(values: Map<String, String>): Bed {
        val points = values["printable_area"].orEmpty().split(',').mapNotNull { point ->
            val xy = point.trim().split('x')
            if (xy.size == 2) (xy[0].toDoubleOrNull() ?: return@mapNotNull null) to (xy[1].toDoubleOrNull() ?: return@mapNotNull null) else null
        }
        if (points.size < 3) return DEFAULT
        val height = values["printable_height"]?.toDoubleOrNull() ?: DEFAULT.height
        val minX = points.minOf { it.first }
        val minY = points.minOf { it.second }
        val maxX = points.maxOf { it.first }
        val maxY = points.maxOf { it.second }
        val rectangle = points.size == 4 && points.all { (x, y) -> (x == minX || x == maxX) && (y == minY || y == maxY) }
        return Bed(
            width = maxX - minX,
            depth = maxY - minY,
            height = height,
            polygon = if (rectangle) emptyList() else points.map { (x, y) -> (x - minX) to (y - minY) },
            excluded = AreaList.parseRects(values["bed_exclude_area"].orEmpty()).orEmpty()
                .map { ExcludedArea(x = it.x - minX, y = it.y - minY, w = it.w, d = it.d) },
            originX = minX,
            originY = minY,
        )
    }

    fun nozzle(values: Map<String, String>): String = values["nozzle_diameter"]?.firstValue().orEmpty()

    fun fallbackBed(): Bed = DEFAULT
}

private const val TAG = "ProjectProfiles"
