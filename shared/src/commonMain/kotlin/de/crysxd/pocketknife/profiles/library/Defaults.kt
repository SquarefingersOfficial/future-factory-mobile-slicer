package de.crysxd.pocketknife.profiles.library

import kotlinx.serialization.json.Json

/** `defaults.json`: per kind (`machine`, `filament`, `process`) the Orca-serialized default of every preset key. */
class Defaults internal constructor(private val byKind: Map<String, Map<String, String>>) {
    /** Default values for a kind; empty for [LibraryKind.Model]. */
    fun forKind(kind: LibraryKind): Map<String, String> = when (kind) {
        LibraryKind.Machine -> byKind["machine"]
        LibraryKind.Filament -> byKind["filament"]
        LibraryKind.Process -> byKind["process"]
        LibraryKind.Model -> null
    } ?: emptyMap()

    internal companion object {
        fun parse(text: String): Defaults = Defaults(Json.decodeFromString<Map<String, Map<String, String>>>(text))
    }
}
