package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryRef
import kotlin.math.abs

/**
 * AC7, pure: what happens to the project's print profile when the printer changes. Compatible profiles and custom
 * profiles that accept the printer stay; an incompatible library based or custom profile becomes the compatible library profile with the same `layer_height` (ties: a
 * name containing "Standard" first, then name order), else the printer's default print profile, else the seed.
 */
internal object ActivePrintProfileResolver {
    /** The project's print profile. [base] = library preset it is (or is based on), null for a custom profile; [layerHeight] = its own `layer_height` value.
     * [customCompatible] = a custom profile's own `compatible_printers` / condition accept the new printer (ignored for a library based one). */
    class Current(val base: LibraryRef?, val name: String, val layerHeight: String, val customCompatible: Boolean = true)

    sealed interface Decision {
        data object Keep : Decision

        data class Switch(val to: LibraryRef, val message: String) : Decision
    }

    /**
     * @param compatible library print profiles of the new printer; [layerHeightOf] = `layer_height` of a preset (empty when unknown);
     * [default] = the new printer's default print profile (null when it has none).
     */
    fun resolve(
        current: Current,
        printerName: String,
        compatible: Collection<LibraryRef>,
        layerHeightOf: (LibraryRef) -> String,
        default: LibraryRef?,
        seed: LibraryRef = Library.SEED_PRINT,
    ): Decision {
        val base = current.base
        if (base == null && current.customCompatible) return Decision.Keep
        if (base != null && base in compatible) return Decision.Keep
        val wanted = current.layerHeight.trim().toDoubleOrNull()
        val sameHeight = if (wanted == null) {
            emptyList()
        } else {
            compatible.filter { ref -> layerHeightOf(ref).trim().toDoubleOrNull()?.let { abs(it - wanted) < EPSILON } == true }
        }
        val best = sameHeight.minWithOrNull(compareBy({ !it.name.contains("Standard") }, { it.name.lowercase() }, { it.name }))
        val to = best ?: default ?: seed
        if (to == base) return Decision.Keep
        return Decision.Switch(
            to = to,
            message = Strings.Prints.switched(new = shortProfileName(to.name), old = shortProfileName(current.name), printer = printerName),
        )
    }

    private const val EPSILON = 1e-6
}
