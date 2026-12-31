package de.crysxd.pocketknife.profiles.export

import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.ZipWriter
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.ValueSerializer
import de.crysxd.pocketknife.profiles.store.FilamentRepository
import de.crysxd.pocketknife.profiles.store.PrintProfileRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import de.crysxd.pocketknife.profiles.store.ProfileFile
import de.crysxd.pocketknife.profiles.store.resultOf
import de.crysxd.pocketknife.settings.schema.OrcaKeys
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** How many profiles of each kind a bundle would hold (App settings AC6): custom profiles and library based ones with changes. */
data class ExportCounts(val printers: Int, val filaments: Int, val prints: Int) {
    val total: Int get() = printers + filaments + prints

    fun of(kind: LibraryKind): Int = when (kind) {
        LibraryKind.Machine -> printers
        LibraryKind.Filament -> filaments
        LibraryKind.Process -> prints
        LibraryKind.Model -> 0
    }
}

/**
 * Writes the user's profiles as an Orca user-preset bundle (App settings AC7, the layout of Orca's "Export preset bundle": a zip with
 * `printer/`, `filament/`, `process/` JSON files and `bundle_structure.json`). A profile with a library base is written as an `inherits`
 * diff (its overrides), a custom one with its complete config. Library based profiles without changes carry nothing the parent does not
 * have and are left out. Blocking file work runs on [io].
 */
class ProfileExporter(
    private val printers: PrinterRepository,
    private val filaments: FilamentRepository,
    private val prints: PrintProfileRepository,
    private val clock: () -> Long,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun counts(): Result<ExportCounts> = resultOf {
        ExportCounts(
            printers = exportablePrinters().size,
            filaments = exportable(filaments.core.files().getOrThrow()).size,
            prints = exportable(prints.core.files().getOrThrow()).size,
        )
    }

    /** Printers with a changed default plate count too: the plate is a field of the profile, not an override (compared with the library variant's own default). */
    private suspend fun exportablePrinters(): List<ProfileFile> =
        printers.core.files().getOrThrow().filter { file -> file.isCustom || file.overrides.isNotEmpty() || changedPlate(file) != null }

    /** The default plate of a library based printer when the user changed it (other than the library variant's own), else null. */
    private suspend fun changedPlate(file: ProfileFile): String? {
        val plate = file.defaultPlate ?: return null
        val base = file.base ?: return null
        return plate.takeIf { it != printers.defaultPlateOf(base) }
    }

    /** Writes [fileName] into [dir] (created, an older file of that name is replaced) with the profiles of [kinds]; returns the zip's path. */
    suspend fun export(kinds: Set<LibraryKind>, dir: String, fileName: String): Result<String> = resultOf {
        val entries = bundleEntries(kinds).getOrThrow()
        withContext(io) {
            Files.mkdirs(dir)
            val path = "$dir/$fileName"
            Files.delete(path)
            Files.writeBytes(path, ZipWriter.write(entries))
            path
        }
    }.onFailure { Napier.w(tag = TAG, message = "Profile export failed (kinds $kinds)", throwable = it) }

    /** The files of the bundle (App settings AC7 layout) as zip entries: `printer/`, `filament/`, `process/` and `bundle_structure.json`. Bug reports embed them under `profiles/`. */
    suspend fun bundleEntries(kinds: Set<LibraryKind>): Result<List<Pair<String, ByteArray>>> = resultOf {
        val printerFiles = if (LibraryKind.Machine in kinds) exportablePrinters() else emptyList()
        val filamentFiles = if (LibraryKind.Filament in kinds) exportable(filaments.core.files().getOrThrow()) else emptyList()
        val printFiles = if (LibraryKind.Process in kinds) exportable(prints.core.files().getOrThrow()) else emptyList()
        // A custom printer carries its plate always, a library based one only when the user changed it.
        val plates = printerFiles.mapNotNull { file -> (if (file.isCustom) file.defaultPlate else changedPlate(file))?.let { file.id to it } }.toMap()
        withContext(io) {
            val entries = ArrayList<Pair<String, ByteArray>>()
            val names = HashSet<String>()
            fun add(folder: String, kind: LibraryKind, files: List<ProfileFile>): List<String> = files.map { file ->
                val entry = "$folder/" + uniqueFileName(fileNameOf(file.name), folder, names) + ".json"
                entries += entry to text(presetOf(file, kind, plate = plates[file.id])).encodeToByteArray()
                entry
            }
            val printerEntries = add("printer", LibraryKind.Machine, printerFiles)
            val filamentEntries = add("filament", LibraryKind.Filament, filamentFiles)
            val processEntries = add("process", LibraryKind.Process, printFiles)
            val structure = buildJsonObject {
                put("version", "")
                put("bundle_id", "pocketknife_${clock()}")
                put("bundle_type", "printer config bundle")
                put("printer_preset_name", printerFiles.firstOrNull()?.name.orEmpty())
                put("printer_config", buildJsonArray { printerEntries.forEach { add(JsonPrimitive(it)) } })
                put("filament_config", buildJsonArray { filamentEntries.forEach { add(JsonPrimitive(it)) } })
                put("process_config", buildJsonArray { processEntries.forEach { add(JsonPrimitive(it)) } })
            }
            entries += "bundle_structure.json" to text(structure).encodeToByteArray()
            Napier.i(tag = TAG, message = "Profile bundle built: ${printerFiles.size} printers, ${filamentFiles.size} filaments, ${printFiles.size} print profiles")
            entries
        }
    }

    internal companion object {
        /** Orca version written into the files (the engine's tag); the importer only needs dotted numbers. */
        const val ORCA_VERSION = "2.5.5.0"

        private val json = Json { prettyPrint = true; prettyPrintIndent = "    " }

        /** Custom profiles and library based ones with overrides (filaments, print profiles; printers: [exportablePrinters]). */
        fun exportable(files: List<ProfileFile>): List<ProfileFile> = files.filter { file -> file.isCustom || file.overrides.isNotEmpty() }

        /** Orca keeps a printer's default plate in `default_bed_type` (a string, plate name or legacy number). */
        private const val PLATE_KEY = "default_bed_type"

        /** The key that carries the preset's own name, per kind; also what Orca's loader and the importer use to tell the kind. */
        private fun idKey(kind: LibraryKind) = when (kind) {
            LibraryKind.Machine -> "printer_settings_id"
            LibraryKind.Filament -> "filament_settings_id"
            else -> "print_settings_id"
        }

        private val identity = setOf("name", "from", "version", "inherits", "printer_settings_id", "filament_settings_id", "print_settings_id")

        /** [plate]: the printer's default plate to write (see [export]). */
        fun presetOf(file: ProfileFile, kind: LibraryKind, plate: String?): JsonObject {
            val values = LinkedHashMap<String, String>()
            if (file.isCustom) values.putAll(file.values.orEmpty()) else values.putAll(file.overrides)
            // The default plate is a field of the profile (not an override); Orca keeps it as `default_bed_type`.
            if (kind == LibraryKind.Machine && plate != null) values[PLATE_KEY] = plate
            return buildJsonObject {
                put("name", file.name)
                put("from", "User")
                put("inherits", file.base?.name.orEmpty())
                put("version", ORCA_VERSION)
                put(idKey(kind), file.name)
                for ((key, value) in values.entries.sortedBy { it.key }.map { it.key to it.value }) {
                    if (key in identity) continue
                    put(key, jsonOf(key, value))
                }
            }
        }

        /** Inverse of `ValueSerializer.serialize`: vectors become arrays of element strings, a plain string value is unescaped (Orca files hold it raw). */
        fun jsonOf(key: String, serialized: String): JsonElement {
            val type = OrcaKeys.types[key] ?: return JsonPrimitive(serialized)
            return when {
                ValueSerializer.isVector(type) -> JsonArray(ValueSerializer.splitSerialized(type, serialized).map { JsonPrimitive(it) })
                type == de.crysxd.pocketknife.settings.schema.OrcaType.String -> JsonPrimitive(ValueSerializer.unescapeString(serialized) ?: serialized)
                else -> JsonPrimitive(serialized)
            }
        }

        private fun text(element: JsonElement) = json.encodeToString(JsonElement.serializer(), element)

        /** A file name for a profile name: the characters no file system takes become `_` (Orca names its files after the preset). */
        fun fileNameOf(name: String): String = name.map { if (it in "\\/:*?\"<>|" || it.code < 32) '_' else it }.joinToString("").trim().trim('.').ifEmpty { "profile" }

        private fun uniqueFileName(base: String, folder: String, taken: MutableSet<String>): String {
            var candidate = base
            var n = 2
            while (!taken.add("$folder/${candidate.lowercase()}")) candidate = "$base ($n)".also { n++ }
            return candidate
        }
    }
}

private const val TAG = "ProfileExporter"
