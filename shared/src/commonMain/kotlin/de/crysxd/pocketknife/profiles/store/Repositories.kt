package de.crysxd.pocketknife.profiles.store

import io.github.aakira.napier.Napier
import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.profiles.CompatPrinter
import de.crysxd.pocketknife.profiles.CustomCompat
import de.crysxd.pocketknife.profiles.firstValue
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.library.PresetTable
import de.crysxd.pocketknife.profiles.library.PrinterIndex
import de.crysxd.pocketknife.profiles.library.ValueSerializer
import de.crysxd.pocketknife.settings.filament.FilamentSchema
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/*
 * The three public repositories (profiles.md state contract). Same shape, no generics, no default arguments.
 * Call `load()` once at start (the first operation loads anyway); `profiles` / `activeId` are empty until then.
 * Blocking work (file reads, library parsing) runs on the IO dispatcher inside each suspend function.
 */

private const val PRINTERS = "printers"
private const val FILAMENTS = "filaments"
private const val PRINTS = "prints"

private fun newStore(filesDir: String, sub: String) =
    ProfileStore(dir = "$filesDir/profiles/$sub", writer = AtomicProfileFileWriter, log = { Napier.w(tag = "ProfileStore", message = it) })

/** Printer profiles. Active printer = global, persisted in [Preferences.activePrinterId]. */
class PrinterRepository internal constructor(
    internal val core: ProfileRepositoryCore,
    /** Background dispatcher of the store (also used by [de.crysxd.pocketknife.profiles.NozzleSwitch] to keep the re-base off Main). */
    internal val io: CoroutineDispatcher,
) {
    constructor(filesDir: String, library: Library, preferences: Preferences, clock: () -> Long) : this(
        core = printerCore(newStore(filesDir, PRINTERS), library, preferences, clock, Dispatchers.IO),
        io = Dispatchers.IO,
    )

    val profiles: StateFlow<List<ProfileSummary>> get() = core.profiles
    val activeId: StateFlow<String?> get() = core.activeId

    /** Called with (source id, copy id) right before a duplicate is published, so the Pro limit knows both are one model (set by `AppGraph`). */
    var onDuplicating: ((sourceId: String, copyId: String) -> Unit)? = null

    suspend fun load(): Result<Unit> = core.load()

    /** Vendor / model / variant browse tree (AC1). Failure = library unavailable (the add flow offers only the generic printer). */
    suspend fun library(): Result<PrinterIndex> = withContext(io) { core.library.printers() }

    /** Creates a printer from a library variant; the plate is the variant's default one (AC5). */
    suspend fun createFromLibrary(ref: LibraryRef): Result<ProfileSummary> =
        createFromLibrary(ref = ref, defaultPlate = variantOf(ref)?.defaultPlate?.ifEmpty { null })

    suspend fun createFromLibrary(ref: LibraryRef, defaultPlate: String?): Result<ProfileSummary> =
        core.createFromLibrary(ref = ref, defaultPlate = defaultPlate)

    /** Generic printer from the Marlin template: its full config goes into `values` (AC6). */
    suspend fun createCustom(): Result<ProfileSummary> {
        val seed = variantOf(SEED)
        return core.createCustom(defaultPlate = seed?.defaultPlate?.ifEmpty { null }, nozzle = seed?.nozzle ?: DEFAULT_NOZZLE)
    }

    suspend fun update(id: String, change: ProfileChange): Result<ProfileSummary> = core.update(id = id, change = change)

    /** Custom printer from a project's snapshot (the printer was deleted, "Project only" Save): its nozzle is the snapshot's, the plate its `curr_bed_type` when it has one. */
    suspend fun createFromSnapshot(name: String, values: Map<String, String>): Result<ProfileSummary> = core.createFromValues(
        name = name,
        values = values,
        defaultPlate = values["curr_bed_type"]?.firstValue()?.takeIf { it.isNotEmpty() },
        nozzle = values["nozzle_diameter"]?.firstValue()?.takeIf { it.isNotEmpty() },
    )
    suspend fun duplicate(id: String): Result<ProfileSummary> = core.duplicate(id) { copyId -> onDuplicating?.invoke(id, copyId) }
    suspend fun resetToLibrary(id: String): Result<ProfileSummary> = core.resetToLibrary(id)
    suspend fun delete(id: String): Result<Unit> = core.delete(id)

    /** App settings AC9: removes every profile of this kind and clears the active / last used id. */
    suspend fun deleteAll(): Result<Int> = core.deleteAll()
    suspend fun resolve(id: String): Result<ResolvedConfig> = core.resolve(id)
    suspend fun editBase(id: String): Map<String, String>? = core.editBase(id)
    suspend fun editCurrent(id: String): Map<String, String> = core.editCurrent(id)

    /** Flattened values of a library variant, nothing is stored (editor live preview of a nozzle change). */
    suspend fun libraryValues(ref: LibraryRef): Result<Map<String, String>> = resultOf { core.flattenRef(ref) }

    /** The printer profile as it is now (base, overrides, nozzle, default plate), for [restoreSnapshot]. */
    suspend fun snapshot(id: String): Result<PrinterSnapshot> = core.snapshotOf(id).map { PrinterSnapshot(it) }

    /** Puts the printer back exactly as [snapshot] saw it (nozzle switch Undo: not a second re-base). */
    suspend fun restoreSnapshot(snapshot: PrinterSnapshot): Result<ProfileSummary> = core.overwrite(snapshot.file)

    /** Makes a printer the active one (seeds new projects). */
    suspend fun setActive(id: String): Result<Unit> = core.setActive(id)

    /** Library preset of a printer (null = custom); failure for an unknown id. */
    internal suspend fun libraryBaseOf(id: String): Result<LibraryRef?> = core.baseOf(id)

    /** `defaultPrint` of the active printer's variant if it is in the library (AC16 seed of a custom print profile). */
    internal suspend fun activeDefaultPrint(): LibraryRef? = core.activeId.value?.let { defaultPrintOf(it) }

    /** `defaultPrint` of a printer's variant if it is in the library (null for custom printers); project default (AC18). */
    internal suspend fun defaultPrintOf(id: String): LibraryRef? = withContext(io) {
        val base = core.baseOf(id).getOrNull() ?: return@withContext null
        val name = variantOf(base)?.defaultPrint?.ifEmpty { null } ?: return@withContext null
        val ref = LibraryRef(kind = LibraryKind.Process, vendor = base.vendor, name = name)
        ref.takeIf { core.library.presets().getOrNull()?.indexOf(it) != null }
    }

    /** Default plate of a library printer (what [createFromLibrary] sets); the importer uses it for AC11 rows. */
    internal suspend fun defaultPlateOf(ref: LibraryRef): String? = variantOf(ref)?.defaultPlate?.ifEmpty { null }

    /**
     * The plates the user can choose from on printer [id]: its library variant's, when the variant or the profile itself (an override, Orca's
     * "Support multi bed types") has more than one bed type. Empty = no choice (also custom printers).
     */
    internal suspend fun platesOf(id: String): List<String> {
        val variant = core.baseOf(id).getOrNull()?.let { variantOf(it) } ?: return emptyList()
        val multiPlate = variant.multiPlate || core.editCurrent(id)["support_multi_bed_types"]?.firstValue() in setOf("1", "true")
        return variant.plates.takeIf { multiPlate && it.size > 1 }.orEmpty()
    }

    private suspend fun variantOf(ref: LibraryRef): PrinterIndex.VariantEntry? = withContext(io) {
        core.library.printers().getOrNull()?.findVariant(vendor = ref.vendor, name = ref.name)
    }

    companion object {
        /** AC6 template. */
        val SEED = LibraryRef(kind = LibraryKind.Machine, vendor = "Custom", name = "MyMarlin 0.4 nozzle")
        private const val DEFAULT_NOZZLE = "0.4"
        internal const val CUSTOM_NAME = Strings.CUSTOM_PRINTER_NAME

        internal fun printerCore(
            store: ProfileStore,
            library: Library,
            preferences: Preferences,
            clock: () -> Long,
            io: CoroutineDispatcher,
        ) = ProfileRepositoryCore(
            kind = LibraryKind.Machine,
            store = store,
            library = library,
            io = io,
            clock = clock,
            autoActivate = true,
            readActive = { preferences.activePrinterId },
            writeActive = { preferences.activePrinterId = it },
            seedRef = { SEED },
            customName = CUSTOM_NAME,
        )
    }
}

/** Filament profiles. [activeId] = last used filament (seeds new projects). */
class FilamentRepository internal constructor(
    internal val core: ProfileRepositoryCore,
    private val printers: PrinterRepository,
    private val io: CoroutineDispatcher,
) {
    constructor(filesDir: String, library: Library, preferences: Preferences, clock: () -> Long, printers: PrinterRepository) : this(
        core = filamentCore(newStore(filesDir, FILAMENTS), library, preferences, clock, Dispatchers.IO),
        printers = printers,
        io = Dispatchers.IO,
    )

    val profiles: StateFlow<List<ProfileSummary>> get() = core.profiles
    val activeId: StateFlow<String?> get() = core.activeId

    suspend fun load(): Result<Unit> = core.load()

    /** Every selectable library filament preset (AC16). Filter with [compatibleLibraryRefs]. */
    suspend fun library(): Result<List<LibraryRef>> = withContext(io) { allLibraryRefs(core.library, LibraryKind.Filament) }

    /** Library filaments compatible with a printer profile (AC17): library printer = compat index, custom printer = generic rule. */
    suspend fun compatibleLibraryRefs(printerId: String): Result<List<LibraryRef>> =
        compatibleRefs(core.library, printers, printerId, LibraryKind.Filament, io)

    /** Custom filaments (no library base) whose own `compatible_printers` / condition accept the printer; the others stay out of its lists. */
    suspend fun compatibleCustomIds(printerId: String): Result<Set<String>> = compatibleCustom(core, printers, printerId)

    /** Whether the custom filament [id] accepts the printer; true for a profile with a library base (that one is checked through its base). */
    suspend fun isCustomCompatible(id: String, printerId: String): Boolean = isCustomCompatible(core, printers, id, printerId)

    suspend fun createFromLibrary(ref: LibraryRef): Result<ProfileSummary> = core.createFromLibrary(ref = ref, defaultPlate = null)

    /** Generic filament: `OrcaFilamentLibrary / Generic PLA @System` into `values` (AC16). */
    suspend fun createCustom(): Result<ProfileSummary> = core.createCustom(defaultPlate = null, nozzle = null)

    /**
     * Custom filament of a material type with default values ("My PETG"): the full values of the library's `Generic <type> @System`
     * preset where it exists, else Generic PLA with the type and typical temperatures set. [type] is Orca's `filament_type`.
     */
    suspend fun createCustomOfType(type: String): Result<ProfileSummary> {
        val generic = LibraryRef(kind = LibraryKind.Filament, vendor = Library.SEED_FILAMENT.vendor, name = "Generic $type @System")
        val exists = withContext(io) { core.library.presets().getOrNull()?.indexOf(generic) != null }
        val defaults = if (exists) null else FALLBACK_TYPES[type]
        return core.createCustom(
            defaultPlate = null,
            nozzle = null,
            seed = generic.takeIf { exists },
            name = "My $type",
            patch = defaults?.let { (nozzle, bed) -> typePatch(type = type, nozzle = nozzle, bed = bed) }.orEmpty(),
        )
    }

    /** The material types [createCustomOfType] offers (Orca's `filament_type` list without "Other") with their default nozzle temperature. */
    internal suspend fun customTypes(): List<CustomType> {
        val table = presetTable().getOrNull()
        return FilamentSchema.typeOptions.map { it.id }.filter { it != "Other" }.map { type ->
            val generic = LibraryRef(kind = LibraryKind.Filament, vendor = Library.SEED_FILAMENT.vendor, name = "Generic $type @System")
            val nozzle = table?.indexOf(generic)?.let { table.summary(it, "nozzle_temperature") } ?: FALLBACK_TYPES[type]?.first?.toString().orEmpty()
            CustomType(type = type, nozzle = nozzle)
        }
    }

    internal class CustomType(val type: String, val nozzle: String)

    suspend fun update(id: String, change: ProfileChange): Result<ProfileSummary> = core.update(id = id, change = change)

    /** Custom profile from a project's snapshot (the profile was deleted or left the library, "Project only" Save). */
    suspend fun createFromSnapshot(name: String, values: Map<String, String>): Result<ProfileSummary> =
        core.createFromValues(name = name, values = values, defaultPlate = null, nozzle = null)
    suspend fun duplicate(id: String): Result<ProfileSummary> = core.duplicate(id)
    suspend fun resetToLibrary(id: String): Result<ProfileSummary> = core.resetToLibrary(id)
    suspend fun delete(id: String): Result<Unit> = core.delete(id)

    /** App settings AC9: removes every profile of this kind and clears the active / last used id. */
    suspend fun deleteAll(): Result<Int> = core.deleteAll()

    /** AC5: delete that can be taken back with [restore] (the removed file is kept by the caller for the toast lifetime). */
    suspend fun deleteWithUndo(id: String): Result<DeletedProfile> = core.deleteKeeping(id).map { DeletedProfile(it) }

    /** Brings a [deleteWithUndo] profile back with the same id and position (same `createdAt`). */
    suspend fun restore(deleted: DeletedProfile): Result<ProfileSummary> = core.restore(deleted.file)

    /** AC5: custom copy "<name> copy" of a user filament (library based or custom). */
    suspend fun duplicateAsCustom(id: String): Result<ProfileSummary> = core.duplicateAsCustom(id)

    /** AC5: custom copy of a library preset that has no user file. */
    suspend fun duplicatePresetAsCustom(ref: LibraryRef): Result<ProfileSummary> = core.duplicatePresetAsCustom(ref)

    suspend fun resolve(id: String): Result<ResolvedConfig> = core.resolve(id)
    suspend fun editBase(id: String): Map<String, String>? = core.editBase(id)
    suspend fun editCurrent(id: String): Map<String, String> = core.editCurrent(id)

    /** Flattened values of a library preset, nothing is stored (list rows of presets without a user file). Runs on IO. */
    suspend fun libraryValues(ref: LibraryRef): Result<Map<String, String>> = withContext(io) { resultOf { core.flattenRef(ref) } }

    /** Preset table of the bundled library (build time summary columns), loaded once. */
    internal suspend fun presetTable(): Result<PresetTable> = withContext(io) { core.library.presets() }

    /** Remembers the filament (a user profile id or a `lib:` preset ref) as last used. */
    suspend fun markUsed(id: String): Result<Unit> = core.setActive(id)

    companion object {
        internal const val CUSTOM_NAME = Strings.CUSTOM_FILAMENT_NAME

        /** Types without a Generic preset in Orca's library: nozzle and bed temperature (all plates) laid over Generic PLA. */
        private val FALLBACK_TYPES = mapOf("PET" to (255 to 70), "PEEK" to (400 to 120))

        private fun typePatch(type: String, nozzle: Int, bed: Int): Map<String, String> = buildMap {
            put("filament_type", ValueSerializer.escapeStrings(listOf(type)))
            put("nozzle_temperature", nozzle.toString())
            put("nozzle_temperature_initial_layer", nozzle.toString())
            for (plate in FilamentSchema.plates) {
                put(plate.otherKey, bed.toString())
                put(plate.firstKey, bed.toString())
            }
        }

        internal fun filamentCore(
            store: ProfileStore,
            library: Library,
            preferences: Preferences,
            clock: () -> Long,
            io: CoroutineDispatcher,
        ) = ProfileRepositoryCore(
            kind = LibraryKind.Filament,
            store = store,
            library = library,
            io = io,
            clock = clock,
            autoActivate = false,
            readActive = { preferences.lastFilamentId },
            writeActive = { preferences.lastFilamentId = it },
            seedRef = { Library.SEED_FILAMENT },
            customName = CUSTOM_NAME,
        )
    }
}

/** A printer profile as it was at one moment, opaque; hand it to `PrinterRepository.restoreSnapshot`. */
class PrinterSnapshot internal constructor(internal val file: ProfileFile) {
    val id: String get() = file.id
    val base: LibraryRef? get() = file.base
    val defaultPlate: String? get() = file.defaultPlate
    val nozzle: String? get() = file.nozzle
    val overrides: Map<String, String> get() = file.overrides
}

/** A deleted user profile, opaque; hand it to the repository's `restore` (undo). */
class DeletedProfile internal constructor(internal val file: ProfileFile)

/** Print (process) profiles. [activeId] = last used print profile (seeds new projects). */
class PrintProfileRepository internal constructor(
    internal val core: ProfileRepositoryCore,
    private val printers: PrinterRepository,
    private val io: CoroutineDispatcher,
) {
    constructor(filesDir: String, library: Library, preferences: Preferences, clock: () -> Long, printers: PrinterRepository) : this(
        core = printCore(newStore(filesDir, PRINTS), library, preferences, clock, Dispatchers.IO, printers),
        printers = printers,
        io = Dispatchers.IO,
    )

    val profiles: StateFlow<List<ProfileSummary>> get() = core.profiles
    val activeId: StateFlow<String?> get() = core.activeId

    suspend fun load(): Result<Unit> = core.load()

    /** Every selectable library print preset (AC16). Filter with [compatibleLibraryRefs]. */
    suspend fun library(): Result<List<LibraryRef>> = withContext(io) { allLibraryRefs(core.library, LibraryKind.Process) }

    /** Library print presets compatible with a printer profile (AC17). */
    suspend fun compatibleLibraryRefs(printerId: String): Result<List<LibraryRef>> =
        compatibleRefs(core.library, printers, printerId, LibraryKind.Process, io)

    /** Custom print profiles (no library base) whose own `compatible_printers` / condition accept the printer. */
    suspend fun compatibleCustomIds(printerId: String): Result<Set<String>> = compatibleCustom(core, printers, printerId)

    /** Whether the custom print profile [id] accepts the printer; true for a profile with a library base. */
    suspend fun isCustomCompatible(id: String, printerId: String): Boolean = isCustomCompatible(core, printers, id, printerId)

    suspend fun createFromLibrary(ref: LibraryRef): Result<ProfileSummary> = core.createFromLibrary(ref = ref, defaultPlate = null)

    /**
     * Adds every library print preset compatible with [printerId] that no user profile is based on yet (a new printer
     * brings its print profiles). Returns the added profiles.
     */
    suspend fun addLibraryPresetsFor(printerId: String): Result<List<ProfileSummary>> = resultOf {
        val have = profiles.value.mapNotNull { it.base }.toSet()
        compatibleLibraryRefs(printerId).getOrThrow().filter { it !in have }.map { createFromLibrary(it).getOrThrow() }
    }

    /** Generic print profile: the active printer's `defaultPrint`, else `Custom / 0.20mm Standard @MyMarlin`, into `values` (AC16). */
    suspend fun createCustom(): Result<ProfileSummary> = core.createCustom(defaultPlate = null, nozzle = null)

    /** Custom print profile [name] (made unique) with the full values of the library preset [seed]; null = as [createCustom] (AC4). */
    suspend fun createCustomFrom(seed: LibraryRef?, name: String): Result<ProfileSummary> =
        core.createCustom(defaultPlate = null, nozzle = null, seed = seed, name = name)

    suspend fun update(id: String, change: ProfileChange): Result<ProfileSummary> = core.update(id = id, change = change)

    /** Custom profile from a project's snapshot (the profile was deleted or left the library, "Project only" Save). */
    suspend fun createFromSnapshot(name: String, values: Map<String, String>): Result<ProfileSummary> =
        core.createFromValues(name = name, values = values, defaultPlate = null, nozzle = null)
    suspend fun duplicate(id: String): Result<ProfileSummary> = core.duplicate(id)
    suspend fun resetToLibrary(id: String): Result<ProfileSummary> = core.resetToLibrary(id)
    suspend fun delete(id: String): Result<Unit> = core.delete(id)

    /** App settings AC9: removes every profile of this kind and clears the active / last used id. */
    suspend fun deleteAll(): Result<Int> = core.deleteAll()

    /** Delete that can be taken back with [restore] (5 s Undo, print-settings AC5). */
    suspend fun deleteWithUndo(id: String): Result<DeletedProfile> = core.deleteKeeping(id).map { DeletedProfile(it) }

    /** Brings a [deleteWithUndo] profile back with the same id and position. */
    suspend fun restore(deleted: DeletedProfile): Result<ProfileSummary> = core.restore(deleted.file)

    /** Custom copy "<name> copy" of a user profile (library based or custom). */
    suspend fun duplicateAsCustom(id: String): Result<ProfileSummary> = core.duplicateAsCustom(id)

    /** Custom copy of a library preset that has no user file. */
    suspend fun duplicatePresetAsCustom(ref: LibraryRef): Result<ProfileSummary> = core.duplicatePresetAsCustom(ref)

    suspend fun resolve(id: String): Result<ResolvedConfig> = core.resolve(id)
    suspend fun editBase(id: String): Map<String, String>? = core.editBase(id)
    suspend fun editCurrent(id: String): Map<String, String> = core.editCurrent(id)

    /** Preset table of the bundled library (build time summary columns: layer height, infill, walls), loaded once. */
    internal suspend fun presetTable(): Result<PresetTable> = withContext(io) { core.library.presets() }

    /** Remembers the print profile as last used. */
    /** Flattened values of a library preset (the project edits a preset it did not add). */
    suspend fun libraryValues(ref: LibraryRef): Result<Map<String, String>> = withContext(io) { resultOf { core.flattenRef(ref) } }

    suspend fun markUsed(id: String): Result<Unit> = core.setActive(id)

    companion object {
        internal const val CUSTOM_NAME = Strings.CUSTOM_PRINT_NAME

        internal fun printCore(
            store: ProfileStore,
            library: Library,
            preferences: Preferences,
            clock: () -> Long,
            io: CoroutineDispatcher,
            printers: PrinterRepository,
        ) = ProfileRepositoryCore(
            kind = LibraryKind.Process,
            store = store,
            library = library,
            io = io,
            clock = clock,
            autoActivate = false,
            readActive = { preferences.lastPrintProfileId },
            writeActive = { preferences.lastPrintProfileId = it },
            seedRef = { printers.activeDefaultPrint() ?: Library.SEED_PRINT },
            customName = CUSTOM_NAME,
        )
    }
}

private fun allLibraryRefs(library: Library, kind: LibraryKind): Result<List<LibraryRef>> =
    library.presets().map { table -> table.instantiable(kind).map { table.ref(it) } }

private suspend fun compatibleRefs(
    library: Library,
    printers: PrinterRepository,
    printerId: String,
    kind: LibraryKind,
    io: CoroutineDispatcher,
): Result<List<LibraryRef>> {
    val base = printers.libraryBaseOf(printerId).getOrElse { return Result.failure(it) }
    return withContext(io) {
        if (base != null) library.compatible(printer = base, kind = kind) else library.compatibleForCustomPrinter(kind = kind, seedPrint = null)
    }
}

/** The printer as Orca checks compatibility against it: its name, the library printer it inherits (null = custom printer) and its config. Null = unknown printer. */
private suspend fun compatPrinter(printers: PrinterRepository, printerId: String): CompatPrinter? {
    val summary = printers.profiles.value.firstOrNull { it.id == printerId } ?: return null
    val values = printers.resolve(printerId).getOrNull()?.values ?: return null
    val parent = printers.libraryBaseOf(printerId).getOrNull()
    return CompatPrinter(name = summary.name, parentName = parent?.name, values = values)
}

private suspend fun compatibleCustom(core: ProfileRepositoryCore, printers: PrinterRepository, printerId: String): Result<Set<String>> = resultOf {
    val customs = core.profiles.value.filter { it.base == null }
    val printer = compatPrinter(printers, printerId)
    // A printer that is not in the store (project only) has nothing to check against: every custom profile stays.
    if (printer == null) return@resultOf customs.map { it.id }.toSet()
    customs.filter { custom ->
        val values = core.resolve(custom.id).getOrNull()?.values ?: return@filter true
        CustomCompat.isCompatible(profile = values, printer = printer)
    }.map { it.id }.toSet()
}

private suspend fun isCustomCompatible(core: ProfileRepositoryCore, printers: PrinterRepository, id: String, printerId: String): Boolean {
    val summary = core.profiles.value.firstOrNull { it.id == id } ?: return true
    if (summary.base != null) return true
    val printer = compatPrinter(printers, printerId) ?: return true
    val values = core.resolve(id).getOrNull()?.values ?: return true
    return CustomCompat.isCompatible(profile = values, printer = printer)
}
