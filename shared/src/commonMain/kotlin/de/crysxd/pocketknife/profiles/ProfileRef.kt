package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef

/**
 * What a project stores per profile slot: a user profile id (`p_7f3a...`) or a library preset that has no user
 * file (`lib:filament/OrcaFilamentLibrary/Generic PLA @System`). Printers are always user ids.
 */
sealed interface ProfileRef {
    data class User(val id: String) : ProfileRef

    data class Preset(val ref: LibraryRef) : ProfileRef

    fun format(): String = when (this) {
        is User -> id
        is Preset -> formatPreset(ref)
    }

    companion object {
        private const val PREFIX = "lib:"

        fun parse(text: String): ProfileRef = parsePreset(text)?.let { Preset(it) } ?: User(text)

        /** Null for anything that is not a well formed `lib:` ref. */
        fun parsePreset(text: String): LibraryRef? {
            if (!text.startsWith(PREFIX)) return null
            val parts = text.removePrefix(PREFIX).split('/', limit = 3)
            if (parts.size != 3 || parts.any { it.isEmpty() }) return null
            val kind = when (parts[0]) {
                "filament" -> LibraryKind.Filament
                "process" -> LibraryKind.Process
                "machine" -> LibraryKind.Machine
                else -> return null
            }
            return LibraryRef(kind = kind, vendor = parts[1], name = parts[2])
        }

        fun formatPreset(ref: LibraryRef): String {
            val kind = when (ref.kind) {
                LibraryKind.Filament -> "filament"
                LibraryKind.Process -> "process"
                LibraryKind.Machine -> "machine"
                LibraryKind.Model -> error("model presets are not referenced by projects")
            }
            return "$PREFIX$kind/${ref.vendor}/${ref.name}"
        }
    }
}
