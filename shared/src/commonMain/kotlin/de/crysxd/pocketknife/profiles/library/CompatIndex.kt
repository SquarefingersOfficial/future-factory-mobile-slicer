package de.crysxd.pocketknife.profiles.library

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** `compat.json` (AC17): compatible filament / process record ids per machine variant record, plus the universal lists. */
@Serializable
class CompatIndex(
    val universal: Lists,
    val byVariant: Map<String, Lists>,
) {
    @Serializable
    class Lists(val filament: List<Int> = emptyList(), val process: List<Int> = emptyList())

    /** Record ids of compatible presets of `kind` (filament or process) for a variant record: `byVariant[v] + universal`, sorted, distinct. */
    fun lookup(variantRecord: Int, kind: LibraryKind): List<Int> {
        val specific = byVariant[variantRecord.toString()]
        return when (kind) {
            LibraryKind.Filament -> (universal.filament + (specific?.filament ?: emptyList()))
            LibraryKind.Process -> (universal.process + (specific?.process ?: emptyList()))
            else -> emptyList()
        }.distinct().sorted()
    }

    internal companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): CompatIndex = json.decodeFromString(text)
    }
}
