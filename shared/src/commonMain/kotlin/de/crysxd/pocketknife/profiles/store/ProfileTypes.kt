package de.crysxd.pocketknife.profiles.store

import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef

/** Data only; display text (subtitles, "Modified" badges) is the UI layer's job. */
data class ProfileSummary(
    val id: String,
    val name: String,
    val kind: LibraryKind,
    /** Library preset this profile is based on, null = custom. */
    val base: LibraryRef?,
    val isCustom: Boolean,
    /** Number of keys that differ from the library base (AC7); 0 for custom profiles. */
    val overrideCount: Int,
    /** The base is no longer in the bundled library (AC8): the profile resolves from its last snapshot. */
    val missingFromLibrary: Boolean,
    /** Printers only. */
    val defaultPlate: String?,
    /** Custom printers only. */
    val nozzle: String?,
)

/** Engine ready config of a profile (flattened library base + overrides, or the custom set). Orca serialized values. */
class ResolvedConfig(
    val id: String,
    val values: Map<String, String>,
    val missingFromLibrary: Boolean,
)

/**
 * An edit of a profile. Fields that are null / empty are left alone. [setValues] and [resetKeys] work on overrides of
 * library based profiles; on custom profiles [setValues] writes into the full set and [resetKeys] is ignored.
 * After every update, overrides equal to the library value are dropped (AC7).
 */
class ProfileChange(
    val name: String?,
    val defaultPlate: String?,
    val nozzle: String?,
    val setValues: Map<String, String>,
    val resetKeys: Set<String>,
    /**
     * Library based profiles: moves the profile onto another library preset of the same kind (printer nozzle change). The overrides
     * stay, those equal to the new library value are dropped (AC7), the snapshot follows the new base. Null / same base = no re-base.
     */
    val base: LibraryRef? = null,
) {
    companion object {
        fun rename(name: String) = ProfileChange(name = name, defaultPlate = null, nozzle = null, setValues = emptyMap(), resetKeys = emptySet())
        fun plate(defaultPlate: String) =
            ProfileChange(name = null, defaultPlate = defaultPlate, nozzle = null, setValues = emptyMap(), resetKeys = emptySet())
        fun rebase(base: LibraryRef) =
            ProfileChange(name = null, defaultPlate = null, nozzle = null, setValues = emptyMap(), resetKeys = emptySet(), base = base)
        fun nozzle(nozzle: String) = ProfileChange(name = null, defaultPlate = null, nozzle = nozzle, setValues = emptyMap(), resetKeys = emptySet())
        fun values(setValues: Map<String, String>) =
            ProfileChange(name = null, defaultPlate = null, nozzle = null, setValues = setValues, resetKeys = emptySet())
        fun reset(resetKeys: Set<String>) =
            ProfileChange(name = null, defaultPlate = null, nozzle = null, setValues = emptyMap(), resetKeys = resetKeys)
    }
}
