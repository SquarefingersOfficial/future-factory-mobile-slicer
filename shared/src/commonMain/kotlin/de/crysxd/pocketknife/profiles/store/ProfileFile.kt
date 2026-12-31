package de.crysxd.pocketknife.profiles.store

import de.crysxd.pocketknife.profiles.library.LibraryRef
import kotlinx.serialization.Serializable

/**
 * One user profile on disk (`profiles/<kind>/<id>.json` §3). Library based profiles hold [overrides] on top of
 * [baseSnapshot]; custom profiles (`base == null`) hold their full config in [values]. All values are Orca serialized strings.
 */
@Serializable
internal data class ProfileFile(
    val formatVersion: Int = FORMAT_VERSION,
    val id: String,
    val name: String,
    /** Library preset this profile is based on, null = custom. */
    val base: LibraryRef? = null,
    /** Printers only; not an override. */
    val defaultPlate: String? = null,
    /** Custom printers only; not an override. */
    val nozzle: String? = null,
    val overrides: Map<String, String> = emptyMap(),
    /** Custom profiles: the complete config. */
    val values: Map<String, String>? = null,
    /** Flattened library base at the last library refresh (AC8). */
    val baseSnapshot: Map<String, String>? = null,
    /** `manifest.json` version (source tree hash) the snapshot was taken from. */
    val libraryVersion: String? = null,
    /** Epoch ms, orders the list. */
    val createdAt: Long = 0,
) {
    val isCustom: Boolean get() = base == null

    /** Config without the user's overrides: the library base, null for custom profiles. */
    fun baseConfig(): Map<String, String>? = if (isCustom) null else baseSnapshot.orEmpty()

    /** What the engine gets. */
    fun currentConfig(): Map<String, String> = if (isCustom) values.orEmpty() else baseSnapshot.orEmpty() + overrides

    companion object {
        const val FORMAT_VERSION = 1
    }
}
