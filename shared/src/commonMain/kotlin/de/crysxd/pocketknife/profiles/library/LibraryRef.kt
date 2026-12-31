package de.crysxd.pocketknife.profiles.library

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Preset kinds in the library (`kind` ints in presets.json: 0 model, 1 machine, 2 filament, 3 process). */
@Serializable
enum class LibraryKind(internal val code: Int) {
    @SerialName("model") Model(0),
    @SerialName("machine") Machine(1),
    @SerialName("filament") Filament(2),
    @SerialName("process") Process(3);

    internal companion object {
        fun fromCode(code: Int): LibraryKind = entries.first { it.code == code }
    }
}

/**
 * Persistent reference to a library preset. Never a record index (they change with every library build).
 * `vendor` is the library vendor folder name (e.g. `BBL`, `OrcaFilamentLibrary`), `name` Orca's preset name.
 */
@Serializable
data class LibraryRef(
    val kind: LibraryKind,
    val vendor: String,
    val name: String,
)
