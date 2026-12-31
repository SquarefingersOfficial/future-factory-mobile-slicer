package de.crysxd.pocketknife.profiles.importer

import de.crysxd.pocketknife.profiles.library.Defaults
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.ValueSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okio.Buffer
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.buffer
import okio.openZip
import okio.use

/**
 * One preset of a file after parsing: keys renamed like Orca does, unknown keys removed, values in Orca serialization.
 * [values] holds only keys of the preset kind (no `name`, `inherits`, `*_settings_id`, ...). [skipped] are the old (file) keys that were dropped.
 */
internal class ParsedPreset(
    val entry: String,
    val name: String,
    val kind: LibraryKind,
    val fromSystem: Boolean,
    val inherits: String,
    val values: Map<String, String>,
    val skipped: Set<String>,
)

/** The usable presets of a file (in entry path order) and how many entries were not. */
internal class ParsedBundle(val presets: List<ParsedPreset>, val unreadable: Int, val unreadableFiles: Int = 0)

/**
 * Merges the presets of several files in file order (AC13): a preset that an earlier file has too (same kind, name and values) is dropped silently,
 * a same-name preset with different values is kept (the planner then ignores it as a duplicate: the first file wins).
 */
internal class PresetMerger {
    val presets = ArrayList<ParsedPreset>()
    private val earlier = HashMap<Pair<LibraryKind, String>, ParsedPreset>()

    fun addFile(file: List<ParsedPreset>) {
        for (preset in file) {
            val before = earlier[preset.kind to preset.name]
            if (before != null && before.inherits == preset.inherits && before.fromSystem == preset.fromSystem && before.values == preset.values) continue
            presets += preset
        }
        for (preset in file) earlier.getOrPut(preset.kind to preset.name) { preset }
    }
}

/**
 * Reads a profile file (zip bundle or single `.json`) into [ParsedPreset]s, following Orca's `import_presets` / `import_json_presets` (PresetBundle.cpp 2355-2680):
 * zip entries are read by file name (folders ignored, `bundle_structure.json` and `bed/` entries skipped), the preset type comes from the keys, `version` must
 * parse. Blocking: call from an IO dispatcher.
 */
internal object BundleReader {
    private val json = Json
    private val zipMagic = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private val zipEmptyMagic = byteArrayOf(0x50, 0x4B, 0x05, 0x06)

    /** Orca's `Semver::parse` accepts `1.6.0.0` (four numbers) and `0.0.0.0`; anything that is not dotted numbers is rejected. */
    private val versionPattern = Regex("""^\d+(\.\d+){1,3}([-+][0-9A-Za-z.+-]*)?$""")

    private val bookkeeping = setOf(
        "name", "from", "version", "inherits", "type", "instantiation", "setting_id", "filament_id", "description", "include", "renamed_from",
        "is_custom_defined", "print_settings_id", "filament_settings_id", "printer_settings_id", "different_settings_to_system",
    )

    private val bundleExtensions = listOf(".orca_printer", ".orca_filament", ".orca_bundle", ".bbscfg", ".bbsflmt")

    fun read(path: String, defaults: Defaults, limits: ImportLimits): ParsedBundle = readFile(path = path, defaults = defaults, limits = limits, nested = true)

    /** [nested]: a zip may contain bundle files (AC13, one level deep); they are read as files of their own. */
    private fun readFile(path: String, defaults: Defaults, limits: ImportLimits, nested: Boolean): ParsedBundle {
        val fs = FileSystem.SYSTEM
        val file = path.toPath()
        val size = try {
            fs.metadataOrNull(file)?.size
        } catch (e: Exception) {
            throw ImportFailure(ImportError.CantRead, "cannot read $path", e)
        } ?: throw ImportFailure(ImportError.CantRead, "no such file: $path")
        if (size > limits.maxFileBytes) throw ImportFailure(ImportError.TooBig, "$size bytes is more than ${limits.maxFileBytes}")
        val head = try {
            fs.source(file).buffer().use { it.readByteArray(minOf(size, 4L)) }
        } catch (e: Exception) {
            throw ImportFailure(ImportError.CantRead, "cannot read $path", e)
        }
        if (head.isEmpty()) throw ImportFailure(ImportError.CantRead, "empty file")
        val presets = ArrayList<ParsedPreset>()
        val nestedFiles = ArrayList<List<ParsedPreset>>()
        var unreadable = 0
        var unreadableFiles = 0
        fun add(entry: String, bytes: ByteArray?) {
            val parsed = bytes?.let { parsePreset(entry = entry, bytes = it, defaults = defaults) }
            if (parsed == null) unreadable++ else presets += parsed
        }
        if (head.startsWith(zipMagic) || head.startsWith(zipEmptyMagic)) {
            readZip(file, limits, nested) { entry, bytes, isBundle ->
                if (!isBundle) {
                    add(entry, bytes)
                } else if (bytes == null) {
                    unreadableFiles++
                } else {
                    val inner = readNested(entry = entry, bytes = bytes, defaults = defaults, limits = limits)
                    if (inner == null) {
                        unreadableFiles++
                    } else {
                        nestedFiles += inner.presets
                        unreadable += inner.unreadable
                    }
                }
            }
            presets.sortBy { it.entry }
            if (nestedFiles.isNotEmpty()) {
                val merger = PresetMerger()
                merger.addFile(presets)
                nestedFiles.forEach { merger.addFile(it) }
                return ParsedBundle(presets = merger.presets, unreadable = unreadable, unreadableFiles = unreadableFiles)
            }
        } else {
            val bytes = try {
                fs.source(file).buffer().use { it.readByteArray() }
            } catch (e: Exception) {
                throw ImportFailure(ImportError.CantRead, "cannot read $path", e)
            }
            // A single preset file: if it is not JSON at all the file is unreadable, a JSON object without a preset type is "not a bundle" (0 presets below).
            if (decodeJson(bytes) == null) throw ImportFailure(ImportError.CantRead, "not a zip and not JSON")
            add(path.substringAfterLast('/'), bytes)
        }
        return ParsedBundle(presets = presets, unreadable = unreadable, unreadableFiles = unreadableFiles)
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean = size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

    /** A bundle file inside a zip: written to a temp file (the zip reader needs a file), read like any file, entry names prefixed with the bundle's. Null = unreadable. */
    private fun readNested(entry: String, bytes: ByteArray, defaults: Defaults, limits: ImportLimits): ParsedBundleList? {
        val fs = FileSystem.SYSTEM
        val tmp = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "pk-nested-${entry.hashCode().toUInt()}-${bytes.size}.bin"
        return try {
            fs.write(tmp) { write(bytes) }
            val read = readFile(path = tmp.toString(), defaults = defaults, limits = limits, nested = false)
            ParsedBundleList(
                presets = read.presets.map { p -> ParsedPreset(entry = "$entry/${p.entry}", name = p.name, kind = p.kind, fromSystem = p.fromSystem, inherits = p.inherits, values = p.values, skipped = p.skipped) },
                unreadable = read.unreadable,
            )
        } catch (e: ImportFailure) {
            null
        } catch (e: Exception) {
            null
        } finally {
            runCatching { fs.delete(tmp) }
        }
    }

    private class ParsedBundleList(val presets: List<ParsedPreset>, val unreadable: Int)

    /** Calls [onEntry] per candidate entry (`isBundle`: a nested bundle file); `bytes == null` when the entry could not be read or is too big. */
    private fun readZip(file: okio.Path, limits: ImportLimits, nested: Boolean, onEntry: (String, ByteArray?, Boolean) -> Unit) {
        val zip = try {
            FileSystem.SYSTEM.openZip(file)
        } catch (e: Exception) {
            throw ImportFailure(ImportError.CantRead, "corrupt zip", e)
        }
        val paths = try {
            zip.listRecursively("/".toPath()).toList()
        } catch (e: Exception) {
            throw ImportFailure(ImportError.CantRead, "corrupt zip", e)
        }
        if (paths.size > limits.maxEntries) throw ImportFailure(ImportError.TooBig, "${paths.size} zip entries")
        var total = 0L
        for (entry in paths.sortedBy { it.toString() }) {
            val segments = entry.segments
            if (segments.isEmpty()) continue
            val metadata = try {
                zip.metadataOrNull(entry)
            } catch (e: Exception) {
                throw ImportFailure(ImportError.CantRead, "corrupt zip", e)
            }
            if (metadata?.isDirectory == true) continue
            val isBundle = nested && isBundleFile(segments)
            if (!isBundle && !isCandidate(segments)) continue
            val cap = if (isBundle) limits.maxFileBytes else limits.maxEntryBytes
            val declared = metadata?.size
            if (declared != null && declared > cap) {
                onEntry(entry.toString(), null, isBundle)
                continue
            }
            val bytes = try {
                readLimited(zip, entry, cap)
            } catch (e: Exception) {
                // A damaged entry (bad CRC / deflate data): unusable like a broken JSON file; the file as a whole is still a zip.
                null
            }
            if (bytes != null) total += bytes.size
            if (total > limits.maxTotalBytes) throw ImportFailure(ImportError.TooBig, "zip content is more than ${limits.maxTotalBytes} bytes")
            onEntry(entry.toString(), bytes, isBundle)
        }
    }

    private fun isBundleFile(segments: List<String>): Boolean {
        val name = segments.last().lowercase()
        if (name.startsWith("._") || segments.dropLast(1).any { it == "__MACOSX" }) return false
        return bundleExtensions.any { name.endsWith(it) }
    }

    /** `.json` entries by file name; not the manifest, not bed assets, not macOS resource forks. */
    private fun isCandidate(segments: List<String>): Boolean {
        val name = segments.last()
        if (!name.endsWith(".json", ignoreCase = true)) return false
        if (name == "bundle_structure.json" || name.startsWith("._")) return false
        if (segments.dropLast(1).any { it == "bed" || it == "__MACOSX" }) return false
        return true
    }

    private fun readLimited(zip: FileSystem, entry: okio.Path, max: Long): ByteArray? {
        val out = Buffer()
        zip.source(entry).buffer().use { source ->
            while (true) {
                val n = source.read(out, 8192)
                if (n < 0) break
                if (out.size > max) return null
            }
        }
        return out.readByteArray()
    }

    private fun decodeJson(bytes: ByteArray): JsonObject? =
        try {
            var text = bytes.decodeToString(throwOnInvalidSequence = true)
            if (text.startsWith("﻿")) text = text.substring(1)
            json.parseToJsonElement(text) as? JsonObject
        } catch (e: Exception) {
            null
        }

    /** A usable preset, or null for broken JSON / a non-preset / a bad version. */
    private fun parsePreset(entry: String, bytes: ByteArray, defaults: Defaults): ParsedPreset? {
        val obj = decodeJson(bytes) ?: return null
        val version = (obj["version"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        if (!versionPattern.matches(version)) return null
        val name = (obj["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val kind = when {
            "printer_settings_id" in obj -> LibraryKind.Machine
            "print_settings_id" in obj -> LibraryKind.Process
            "filament_settings_id" in obj -> LibraryKind.Filament
            else -> return null
        }
        val kindKeys = defaults.forKind(kind)
        val renamed = LegacyKeyRenames.apply(obj)
        val values = LinkedHashMap<String, String>()
        val skipped = LinkedHashSet<String>()
        for (old in renamed.dropped) if (old !in bookkeeping) skipped += old
        for ((key, kept) in renamed.kept) {
            if (key in bookkeeping || kept.oldKey in bookkeeping) continue
            val value = kept.value
            if (key !in kindKeys || value is JsonObject || value is JsonNull || (value is JsonArray && value.any { it !is JsonPrimitive })) {
                skipped += kept.oldKey
                continue
            }
            values[key] = ValueSerializer.serialize(key, value)
        }
        val inherits = (obj["inherits"] as? JsonPrimitive)?.content.orEmpty()
        val from = (obj["from"] as? JsonPrimitive)?.content
        return ParsedPreset(
            entry = entry,
            name = name,
            kind = kind,
            fromSystem = from == "System",
            inherits = inherits,
            values = values,
            skipped = skipped,
        )
    }
}
