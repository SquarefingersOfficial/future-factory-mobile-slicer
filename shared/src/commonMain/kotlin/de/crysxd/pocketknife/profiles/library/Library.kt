package de.crysxd.pocketknife.profiles.library

import io.github.aakira.napier.Napier
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** `manifest.json` (only what the loader needs). `version` identifies the library build (source tree hash). */
@Serializable
class LibraryManifest(
    val format: Int,
    val orca: String,
    val sourceTreeSha256: String,
) {
    val version: String get() = sourceTreeSha256
}

/** The bundled library cannot be used (missing / corrupt file or unknown format). Repositories show it, the app keeps running. */
class LibraryUnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Facade over the bundled profile library. Every file is loaded on first use and kept: `printers.json` only for the add flow,
 * `presets.json` + `defaults.json` on the first resolve / list, `compat.json` on the first compat lookup, `pack.jsonl` records by offset.
 *
 * **Blocking API**: loads read and parse files, call from an IO dispatcher. Loading is thread safe, [resolve] is not (it shares the
 * flattener cache); serialize resolves (the repositories do).
 * A format mismatch, a missing or a corrupt file surfaces as `Result.failure(LibraryUnavailableException)`, never a crash,
 * and sticks for the session (no retry).
 */
class Library(private val assets: LibraryAssets) {
    /** Held by the profile repositories around [resolve] (the flattener is not thread safe; three repositories share one library). */
    internal val resolveLock = Mutex()

    private val manifestResult: Result<LibraryManifest> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        load(MANIFEST) {
            val manifest = manifestJson.decodeFromString<LibraryManifest>(assets.readText(MANIFEST))
            if (manifest.format != FORMAT_VERSION) {
                throw IllegalStateException("library format ${manifest.format}, app expects $FORMAT_VERSION")
            }
            manifest
        }
    }
    private val printersResult by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { load("printers.json") { PrinterIndex.parse(assets.readText("printers.json")) } }
    private val presetsResult by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { load("presets.json") { PresetTable.parse(assets.readText("presets.json")) } }
    private val compatResult by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { load("compat.json") { CompatIndex.parse(assets.readText("compat.json")) } }
    private val defaultsResult by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { load("defaults.json") { Defaults.parse(assets.readText("defaults.json")) } }
    private val flattenerResult by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        presets().mapCatching { table -> Flattener(table, defaults().getOrThrow(), assets) }
    }

    /** Manifest (format check). Failure = library unavailable. */
    fun manifest(): Result<LibraryManifest> = manifestResult

    /** Add flow index (AC1). Does not touch `pack.jsonl` or `presets.json`. */
    fun printers(): Result<PrinterIndex> = checked { printersResult }
    fun presets(): Result<PresetTable> = checked { presetsResult }
    fun compat(): Result<CompatIndex> = checked { compatResult }
    fun defaults(): Result<Defaults> = checked { defaultsResult }

    /** Flattened Orca config of a preset (AC3, AC16). Failure if the library is unavailable or the preset is not in it. */
    fun resolve(ref: LibraryRef): Result<Map<String, String>> =
        presets().mapCatching { table ->
            val record = table.indexOf(ref) ?: throw NoSuchElementException("not in library: ${ref.kind} ${ref.vendor} / ${ref.name}")
            resolve(record).getOrThrow()
        }

    /** Same by record index of this build (indices are not stable across builds, do not persist them). */
    fun resolve(record: Int): Result<Map<String, String>> =
        flattenerResult.mapCatching { it.resolve(record) }

    /** Compatible filament or process presets for a library printer variant (AC17). */
    fun compatible(printer: LibraryRef, kind: LibraryKind): Result<List<LibraryRef>> =
        presets().mapCatching { table ->
            val record = table.indexOf(printer) ?: throw NoSuchElementException("not in library: ${printer.name}")
            compat().getOrThrow().lookup(record, kind).map { table.ref(it) }
        }

    /**
     * Compatible presets for a custom printer (no library base): every instantiable `OrcaFilamentLibrary` preset of the kind plus the seed
     * (filament [SEED_FILAMENT], print [seedPrint], default [SEED_PRINT]) if it exists in the library.
     */
    fun compatibleForCustomPrinter(kind: LibraryKind, seedPrint: LibraryRef? = null): Result<List<LibraryRef>> =
        presets().mapCatching { table ->
            val seed = when (kind) {
                LibraryKind.Filament -> SEED_FILAMENT
                LibraryKind.Process -> seedPrint ?: SEED_PRINT
                else -> null
            }
            val shared = table.instantiable(kind, ORCA_FILAMENT_LIBRARY).map { table.ref(it) }
            if (seed != null && table.indexOf(seed) != null && seed !in shared) shared + seed else shared
        }

    /** Result of `block` (a lazily loaded file) unless the manifest already failed. */
    private fun <T> checked(block: () -> Result<T>): Result<T> =
        manifestResult.fold(onSuccess = { block() }, onFailure = { Result.failure(it) })

    private fun <T> load(name: String, block: () -> T): Result<T> =
        try {
            Result.success(block()).also { Napier.i(tag = TAG, message = "Library file $name loaded") }
        } catch (e: LibraryUnavailableException) {
            Napier.e(tag = TAG, message = "Library file $name unavailable", throwable = e)
            Result.failure(e)
        } catch (e: Exception) {
            Napier.e(tag = TAG, message = "Library file $name missing or corrupt", throwable = e)
            Result.failure(LibraryUnavailableException("Profile library file $name is missing or corrupt: ${e.message}", e))
        }

    companion object {
        const val FORMAT_VERSION = 1
        private const val MANIFEST = "manifest.json"
        private val manifestJson = Json { ignoreUnknownKeys = true }
        const val ORCA_FILAMENT_LIBRARY = "OrcaFilamentLibrary"
        val SEED_FILAMENT = LibraryRef(LibraryKind.Filament, ORCA_FILAMENT_LIBRARY, "Generic PLA @System")
        val SEED_PRINT = LibraryRef(LibraryKind.Process, "Custom", "0.20mm Standard @MyMarlin")
    }
}

private const val TAG = "Library"
