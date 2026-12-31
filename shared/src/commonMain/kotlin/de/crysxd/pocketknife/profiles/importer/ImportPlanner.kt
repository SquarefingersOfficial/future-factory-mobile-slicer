package de.crysxd.pocketknife.profiles.importer

import de.crysxd.pocketknife.profiles.firstValue
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.store.NameRules
import de.crysxd.pocketknife.profiles.store.ProfileRepositoryCore
import de.crysxd.pocketknife.settings.filament.FilamentSchema
import kotlinx.coroutines.sync.withLock

/** A user profile that exists already (name and effective config), what AC5 / AC12 compare with. */
internal class ExistingProfile(val id: String, val name: String, val config: Map<String, String>, val base: LibraryRef? = null)

/**
 * Turns the parsed presets of a file into the [ImportPlan] (AC2, AC3, AC5, AC11, AC12): finds the library parent (Orca's 3 steps), computes what is stored
 * (overrides on the flattened parent, or kind defaults + file values for a custom root) and decides the status of every row.
 */
internal class ImportPlanner(
    private val library: Library,
    private val lookup: ParentLookup,
) {
    suspend fun plan(
        fileName: String,
        bundle: ParsedBundle,
        existing: (LibraryKind) -> List<ExistingProfile>,
    ): ImportPlan {
        val defaults = library.defaults().getOrThrow()
        val flatCache = HashMap<LibraryRef, Map<String, String>>()
        suspend fun flatten(ref: LibraryRef): Map<String, String> =
            flatCache.getOrPut(ref) { library.resolveLock.withLock { library.resolve(ref).getOrThrow() } }

        val seen = HashSet<Pair<LibraryKind, String>>()
        val duplicates = ArrayList<String>()
        val skipped = HashSet<String>()
        val usable = ArrayList<ParsedPreset>()
        for (preset in bundle.presets) {
            if (!seen.add(preset.kind to preset.name)) {
                duplicates += preset.name
                continue
            }
            usable += preset
        }
        val namesInFile = usable.groupBy({ it.kind }, { it.name }).mapValues { it.value.toSet() }
        // AC11: Orca exports every visible nozzle variant of a library printer; one row per model (the nozzle is picked in the printer editor).
        // The variant is 0.4 if the file has it (Add printer's default), else the file's first.
        val libraryRefs = HashMap<ParsedPreset, LibraryRef>()
        for (preset in usable) {
            if (preset.kind != LibraryKind.Machine || !preset.fromSystem) continue
            lookup.find(LibraryKind.Machine, preset.name)?.let { libraryRefs[preset] = it }
        }
        val libraryPick: Map<String, ParsedPreset> = libraryRefs.keys.groupBy { NameRules.modelName(libraryRefs.getValue(it).name) }
            .mapValues { (_, presets) -> presets.firstOrNull { flatten(libraryRefs.getValue(it))["nozzle_diameter"]?.firstValue() == "0.4" } ?: presets.first() }
        val rows = HashMap<LibraryKind, MutableList<ImportRow>>()
        for (preset in usable) {
            val kind = preset.kind
            val taken = existing(kind)
            val ref = libraryRefs[preset]
            if (ref != null) {
                // AC11: a library printer is a plain "add this library printer" row, like picking it in Add printer.
                val model = NameRules.modelName(ref.name)
                if (libraryPick[model] !== preset) continue
                val have = taken.firstOrNull { e -> e.base?.let { it.kind == LibraryKind.Machine && NameRules.modelName(it.name) == model } == true }
                rows.getOrPut(kind) { ArrayList() } += ImportRow(
                    id = "${kind.name.lowercase()}:${rows[kind]?.size ?: 0}", kind = kind, name = model, parent = ref, inherits = "",
                    status = if (have != null) ImportStatus.AlreadyAdded(have.id) else ImportStatus.Importable,
                    storedName = model, values = emptyMap(), resolved = emptyMap(), libraryPrinter = true,
                )
                continue
            }
            val sameName = taken.firstOrNull { it.name == preset.name }
            val parent = if (preset.inherits.isEmpty()) null else lookup.find(kind, preset.inherits)
            val n = rows.getOrPut(kind) { ArrayList() }.size
            val id = "${kind.name.lowercase()}:$n"
            if (preset.inherits.isNotEmpty() && parent == null) {
                rows.getValue(kind) += ImportRow(
                    id = id, kind = kind, name = preset.name, parent = null, inherits = preset.inherits,
                    status = ImportStatus.MissingParent(preset.inherits), storedName = preset.name, values = emptyMap(), resolved = emptyMap(),
                )
                continue
            }
            val stored: Map<String, String>
            val resolved: Map<String, String>
            if (parent != null) {
                val base = flatten(parent)
                stored = ProfileRepositoryCore.dropEqualToLibrary(preset.values, base)
                resolved = base + stored
            } else {
                resolved = defaults.forKind(kind) + preset.values
                stored = resolved
            }
            skipped.addAll(preset.skipped)
            val status = when {
                sameName == null -> ImportStatus.Importable
                sameName.config == resolved -> ImportStatus.AlreadyImported(sameName.id)
                else -> ImportStatus.Conflict(sameName.id)
            }
            val storedName = if (status is ImportStatus.Conflict) {
                suffixed(preset.name, taken = taken.map { it.name }.toSet() + namesInFile[kind].orEmpty())
            } else {
                preset.name
            }
            rows.getValue(kind) += ImportRow(
                id = id, kind = kind, name = preset.name, parent = parent, inherits = preset.inherits,
                status = status, storedName = storedName, values = stored, resolved = resolved,
            )
        }
        fun group(kind: LibraryKind) = ImportGroup(kind = kind, rows = rows[kind].orEmpty())
        return ImportPlan(
            fileName = fileName,
            printers = group(LibraryKind.Machine),
            filaments = group(LibraryKind.Filament),
            prints = group(LibraryKind.Process),
            skippedKeys = skipped.sorted(),
            ignoredDuplicates = duplicates,
            unreadableEntries = bundle.unreadable,
            unreadableFiles = bundle.unreadableFiles,
        )
    }

    companion object {
        /** "name (2)", "name (3)", ... (AC5 Keep both). */
        fun suffixed(name: String, taken: Collection<String>): String {
            var n = 2
            while ("$name ($n)" in taken) n++
            return "$name ($n)"
        }

        /**
         * Plate the printer opens with: Orca's `default_bed_type` (a plate name or a legacy number, see [FilamentSchema.defaultPlateId]), else
         * the config's `curr_bed_type`, if set. Null = the config names no plate, the store then takes the library's default.
         */
        internal fun plateOf(config: Map<String, String>): String? =
            FilamentSchema.defaultPlateId(config["default_bed_type"])
                ?: config["curr_bed_type"]?.firstValue()?.takeIf { it.isNotEmpty() }

        /** Nozzle diameter text of a custom printer (the list shows it, engine reads the value). */
        internal fun nozzleOf(config: Map<String, String>): String? = config["nozzle_diameter"]?.firstValue()?.takeIf { it.isNotEmpty() }
    }
}
