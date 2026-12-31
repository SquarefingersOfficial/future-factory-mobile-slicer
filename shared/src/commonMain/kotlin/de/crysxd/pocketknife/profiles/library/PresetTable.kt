package de.crysxd.pocketknife.profiles.library

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * `presets.json` as primitive columns. Record indices are valid for this library build only; persist [LibraryRef]
 * (kind, vendor, name) and use [indexOf] to find the record.
 */
class PresetTable internal constructor(file: File) {
    @Serializable
    internal class File(
        val vendors: List<String>,
        val kind: List<Int>,
        val vendor: List<Int>,
        val name: List<String>,
        val offset: List<Long>,
        val length: List<Int>,
        val parent: List<Int>,
        val includes: List<List<Int>>,
        val instantiable: List<Boolean>,
        val summary: Map<String, List<String?>> = emptyMap(),
        /** Sparse: record index (string) to the explicit `renamed_from` names of that preset. */
        val renamedFrom: Map<String, List<String>> = emptyMap(),
    )

    private val vendors = file.vendors.toTypedArray()
    private val kinds = file.kind.toIntArray()
    private val vendorOf = file.vendor.toIntArray()
    private val names = file.name.toTypedArray()
    private val offsets = file.offset.toLongArray()
    private val lengths = file.length.toIntArray()
    private val parents = file.parent.toIntArray()
    private val includeLists = Array(file.includes.size) { file.includes[it].toIntArray() }
    private val instantiables = file.instantiable.toBooleanArray()
    private val summaries = file.summary
    private val renamedFroms: Map<Int, List<String>> = file.renamedFrom.mapKeys { it.key.toInt() }
    private val index: Map<LibraryRef, Int> = HashMap<LibraryRef, Int>(names.size * 2).also { map ->
        for (i in names.indices) map[ref(i)] = i
    }

    val size: Int get() = names.size

    fun ref(record: Int): LibraryRef = LibraryRef(LibraryKind.fromCode(kinds[record]), vendors[vendorOf[record]], names[record])
    fun indexOf(ref: LibraryRef): Int? = index[ref]
    fun kind(record: Int): LibraryKind = LibraryKind.fromCode(kinds[record])
    fun vendor(record: Int): String = vendors[vendorOf[record]]
    fun name(record: Int): String = names[record]
    fun offset(record: Int): Long = offsets[record]
    fun length(record: Int): Int = lengths[record]

    /** Resolved `inherits` record, or -1. */
    fun parent(record: Int): Int = parents[record]

    /** Resolved `include` records in Orca order. */
    fun includes(record: Int): IntArray = includeLists[record]
    fun isInstantiable(record: Int): Boolean = instantiables[record]

    /** Build-time summary column (e.g. `filament_type`), null if the record has none. */
    fun summary(record: Int, field: String): String? = summaries[field]?.getOrNull(record)

    /**
     * Old names the preset was renamed from (Orca `renamed_from`). Explicit ones come from the library; a preset without any and with an `@` in its
     * name gets Orca's derived one (the name with the `@` removed, `resolve_vendor_preset`; the build guarantees no preset has an `alias`).
     */
    fun renamedFrom(record: Int): List<String> {
        renamedFroms[record]?.let { return it }
        val name = names[record]
        val at = name.indexOf('@')
        return if (at < 0) emptyList() else listOf(name.substring(startIndex = 0, endIndex = at) + name.substring(startIndex = at + 1))
    }

    /** All records of a kind and vendor (all vendors if null) that can be selected (`instantiation: true`). */
    fun instantiable(kind: LibraryKind, vendor: String? = null): List<Int> =
        names.indices.filter { kinds[it] == kind.code && instantiables[it] && (vendor == null || vendor(it) == vendor) }

    internal companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): PresetTable = PresetTable(json.decodeFromString<File>(text))
    }
}
