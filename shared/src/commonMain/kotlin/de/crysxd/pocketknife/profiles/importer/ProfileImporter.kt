package de.crysxd.pocketknife.profiles.importer

import io.github.aakira.napier.Napier
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.store.FilamentRepository
import de.crysxd.pocketknife.profiles.store.ImportReceipt
import de.crysxd.pocketknife.profiles.store.NameRules
import de.crysxd.pocketknife.profiles.store.ImportWrite
import de.crysxd.pocketknife.profiles.store.PrintProfileRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import de.crysxd.pocketknife.profiles.store.ProfileRepositoryCore
import de.crysxd.pocketknife.profiles.store.resultOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath

/**
 * Profile import: [read] a file into a read-only [ImportPlan], [store] the ticked rows in one all-or-nothing step.
 * No UI state here; the import view model holds the selection and calls these two.
 *
 * Both calls run on the IO dispatcher.
 */
class ProfileImporter(
    private val library: Library,
    private val printers: PrinterRepository,
    private val filaments: FilamentRepository,
    private val prints: PrintProfileRepository,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val limits: ImportLimits = ImportLimits(),
) {
    private val lookup = ParentLookup(library = library)
    private val planner = ImportPlanner(library = library, lookup = lookup)

    /**
     * Reads [path] (`.orca_printer`, `.orca_filament`, `.orca_bundle`, `.bbscfg`, `.bbsflmt`, `.zip`, `.json`). Failure is an [ImportFailure]
     * (AC7): [ImportError.CantRead] for an unreadable / corrupt file, [ImportError.TooBig], [ImportError.NotABundle] for a file with no usable preset.
     * A library that cannot be loaded fails with its own exception.
     */
    suspend fun read(path: String): Result<ImportPlan> = read(paths = listOf(path))

    /**
     * AC13: several files (and zips of bundles) become one plan. Presets merge in the order of [paths]; one unreadable file is counted
     * ([ImportPlan.unreadableFiles], plus [extraUnreadable] files the caller could not even copy) and the rest imports; all unreadable is the first file's error.
     */
    suspend fun read(paths: List<String>, extraUnreadable: Int = 0): Result<ImportPlan> = resultOf {
        Napier.i(tag = TAG, message = "Profile import: reading ${paths.size} files (+$extraUnreadable not copyable)")
        withContext(io) {
            val defaults = library.defaults().getOrThrow()
            val total = paths.sumOf { runCatching { FileSystem.SYSTEM.metadataOrNull(it.toPath())?.size }.getOrNull() ?: 0L }
            if (total > limits.maxBatchBytes) throw ImportFailure(ImportError.TooBig, "$total bytes is more than ${limits.maxBatchBytes}")
            val merger = PresetMerger()
            var unreadable = 0
            var unreadableFiles = extraUnreadable
            var failed = 0
            var firstFailure: ImportFailure? = null
            for (path in paths) {
                try {
                    val file = BundleReader.read(path = path, defaults = defaults, limits = limits)
                    merger.addFile(file.presets)
                    unreadable += file.unreadable
                    unreadableFiles += file.unreadableFiles
                } catch (e: ImportFailure) {
                    Napier.w(tag = TAG, message = "Profile import: file ${path.substringAfterLast('/')} unreadable (${e.error})", throwable = e)
                    unreadableFiles++
                    failed++
                    if (firstFailure == null) firstFailure = e
                }
            }
            if (failed == paths.size && firstFailure != null) throw firstFailure
            val bundle = ParsedBundle(presets = merger.presets, unreadable = unreadable, unreadableFiles = unreadableFiles)
            if (bundle.presets.isEmpty()) throw ImportFailure(ImportError.NotABundle, "0 usable presets (${bundle.unreadable} unreadable entries)")
            val existing = HashMap<LibraryKind, List<ExistingProfile>>()
            for ((kind, core) in cores()) existing[kind] = existingOf(core)
            val plan = planner.plan(fileName = paths.first().substringAfterLast('/'), bundle = bundle, existing = { existing.getValue(it) })
            // Only warnings and skipped rows (nothing importable, nothing to say): still a bundle, the list explains it.
            Napier.i(tag = TAG, message = "Profile import: plan ready (${bundle.presets.size} presets, ${bundle.unreadable} unreadable entries, $unreadableFiles unreadable files)")
            plan
        }
    }.onFailure { Napier.w(tag = TAG, message = "Profile import: reading failed", throwable = it) }

    /**
     * AC8: stores the selected rows (Printers, then Filaments, then Print settings). All or none: a failure removes what was written and the failure is
     * returned. Rows that cannot be ticked (skipped, already imported) are ignored; Replace applies to conflict rows only. The project's profiles stay as
     * they are; the first printer becomes the active one only when there was none.
     */
    suspend fun store(plan: ImportPlan, selection: ImportSelection): Result<ImportResult> = resultOf {
        Napier.i(tag = TAG, message = "Profile import: storing ${selection.ids.size} selected rows (${selection.replace.size} replace)")
        withContext(io) {
            val done = ArrayList<Pair<ProfileRepositoryCore, ImportReceipt>>()
            val stored = ArrayList<ImportedProfile>()
            try {
                for ((kind, core) in cores()) {
                    val rows = plan.groups.first { it.kind == kind }.rows.filter { it.id in selection.ids && it.selectable }
                    if (rows.isEmpty()) continue
                    val writes = rows.map { row ->
                        writeOf(
                            row = row,
                            replace = row.id in selection.replace && row.status is ImportStatus.Conflict,
                            defaultPlate = if (row.libraryPrinter) printers.defaultPlateOf(checkNotNull(row.parent)) else null,
                        )
                    }
                    val receipt = core.applyImport(writes).getOrThrow()
                    done += core to receipt
                    rows.forEachIndexed { i, row ->
                        val summary = receipt.summaries[i]
                        stored += ImportedProfile(kind = kind, id = summary.id, name = summary.name, replaced = writes[i].replaceId != null)
                    }
                }
            } catch (e: Throwable) {
                Napier.w(tag = TAG, message = "Profile import: storing failed, rolling back ${done.size} repositories", throwable = e)
                for ((core, receipt) in done.asReversed()) core.rollbackImport(receipt)
                throw e
            }
            // print-settings AC2b: an imported printer with a library base brings its library print profiles, like Add printer (outside the
            // all-or-nothing step; a failure here leaves the import as it is, the "+" add flow can add them later). A custom printer (no base) brings
            // none: Orca shows only user presets for it, not the generic "Custom" ones.
            val libraryBased = plan.printers.rows.filter { it.parent != null }.map { it.id }.toSet()
            val printerRows = plan.printers.rows.filter { it.id in selection.ids && it.selectable }
            for (p in stored.filter { it.kind == LibraryKind.Machine }) {
                val row = printerRows.getOrNull(stored.filter { it.kind == LibraryKind.Machine }.indexOf(p)) ?: continue
                if (row.id in libraryBased) prints.addLibraryPresetsFor(p.id).onFailure { Napier.w(tag = TAG, message = "Adding print presets for imported printer failed", throwable = it) }
            }
            Napier.i(tag = TAG, message = "Profile import: stored ${stored.size} profiles (${stored.count { it.replaced }} replaced)")
            ImportResult(stored)
        }
    }

    private fun writeOf(row: ImportRow, replace: Boolean, defaultPlate: String? = null): ImportWrite {
        val custom = row.parent == null
        val isPrinter = row.kind == LibraryKind.Machine
        if (row.libraryPrinter) {
            // AC11: exactly Add printer: model name (made unique by the store), the variant's default plate, no overrides.
            val ref = checkNotNull(row.parent)
            return ImportWrite(
                name = NameRules.modelName(ref.name), base = ref, overrides = emptyMap(), values = null,
                defaultPlate = defaultPlate, nozzle = null, replaceId = null,
            )
        }
        return ImportWrite(
            name = row.name,
            base = row.parent,
            overrides = if (custom) emptyMap() else row.values,
            values = if (custom) row.values else null,
            defaultPlate = if (isPrinter) ImportPlanner.plateOf(row.resolved) else null,
            nozzle = if (isPrinter && custom) ImportPlanner.nozzleOf(row.resolved) else null,
            replaceId = (row.status as? ImportStatus.Conflict)?.existingId?.takeIf { replace },
        )
    }

    private fun cores(): List<Pair<LibraryKind, ProfileRepositoryCore>> = listOf(
        LibraryKind.Machine to printers.core,
        LibraryKind.Filament to filaments.core,
        LibraryKind.Process to prints.core,
    )

    private suspend fun existingOf(core: ProfileRepositoryCore): List<ExistingProfile> {
        core.load().getOrThrow()
        return core.profiles.value.map { ExistingProfile(id = it.id, name = it.name, config = core.editCurrent(it.id), base = it.base) }
    }
}

private const val TAG = "ProfileImporter"
