package de.crysxd.pocketknife.profiles.importer

import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef

/**
 * Orca's 3 step parent lookup (`PresetCollection::find_preset2`, Preset.cpp 3894-3932) over the bundled library:
 * 1. exact name,
 * 2. the `renamed_from` map of the library presets (follows chains, `find_preset` 3880-3892),
 * 3. a name containing "Generic" rewritten by Orca's regex to `Generic <material> @System` (OrcaFilamentLibrary), then steps 1 and 2 again.
 *
 * Only selectable (`instantiation`) presets count; their names are unique per kind. The `renamed_from` names are a column of `presets.json`
 * (`PresetTable.renamedFrom`); no other file is read.
 */
internal class ParentLookup(
    private val library: Library,
) {
    private val byName: Map<Pair<LibraryKind, String>, LibraryRef> by lazy {
        val table = library.presets().getOrThrow()
        buildMap {
            for (record in 0 until table.size) {
                if (!table.isInstantiable(record)) continue
                val kind = table.kind(record)
                if (kind == LibraryKind.Model) continue
                put(kind to table.name(record), table.ref(record))
            }
        }
    }

    /**
     * Old name to the current name, per kind (Orca keeps one map per collection, `update_map_system_profile_renamed`: the first preset that claims
     * an old name keeps it).
     */
    private val renamedFrom: Map<Pair<LibraryKind, String>, String> by lazy {
        val table = library.presets().getOrThrow()
        buildMap {
            for (record in 0 until table.size) {
                if (!table.isInstantiable(record)) continue
                val kind = table.kind(record)
                if (kind == LibraryKind.Model) continue
                for (old in table.renamedFrom(record)) if ((kind to old) !in this) put(kind to old, table.name(record))
            }
        }
    }

    fun find(kind: LibraryKind, name: String): LibraryRef? {
        if (name.isEmpty()) return null
        findRenamed(kind, name)?.let { return it }
        if ("Generic" in name) {
            val alter = genericRegex.replace(name, "Generic $2 @System")
            if (alter != name) findRenamed(kind, alter)?.let { return it }
        }
        return null
    }

    /** Steps 1 and 2: exact, then through the rename map; a chain A -> B -> C ends at the first name that exists. */
    private fun findRenamed(kind: LibraryKind, name: String): LibraryRef? {
        byName[kind to name]?.let { return it }
        var current = name
        val seen = HashSet<String>()
        while (seen.add(current)) {
            val next = renamedFrom[kind to current] ?: return null
            byName[kind to next]?.let { return it }
            current = next
        }
        return null
    }

    private companion object {
        /** The pattern of `find_preset2` (std::regex ECMAScript). */
        val genericRegex = Regex("""^(?:.*?\b(?:\w+_)?)(Generic)\b\s+([^@]+?)\s*(?:@.*)?$""")
    }
}
