package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryRef

/** "Generic PLA @System" -> "Generic PLA": Orca presets carry their vendor / printer after " @". */
internal fun shortProfileName(name: String): String = name.substringBefore(" @")

/**
 * [shortProfileName] of a user profile. Copies of the same library preset are named "<preset> 2", "<preset> 3" (NameRules.unique), which
 * the plain short name would collapse to identical rows; the number is kept: "Generic PLA @System 2" -> "Generic PLA 2".
 */
internal fun shortUserProfileName(name: String, base: LibraryRef?): String {
    val rest = base?.takeIf { name.startsWith(it.name) }?.let { name.removePrefix(it.name) }
    // The copy number follows the base name after a space; the base is shortened itself ("X @System" -> "X"), so "X 2" based on "X" stays "X 2".
    val copy = rest?.takeIf { it.startsWith(' ') }?.trim()?.takeIf { it.isNotEmpty() && it.all { c -> c.isDigit() } }
    return if (base != null && copy != null) "${shortProfileName(base.name)} $copy" else shortProfileName(name)
}

/**
 * AC8, pure: what happens to the project's filament when the printer changes. Compatible filaments and custom
 * filaments that accept the printer stay; an incompatible library filament becomes the compatible preset with the same short name
 * (nozzle-and-plate.md AC3), an incompatible custom filament the first compatible library filament of the same type (sorted by name),
 * else Generic PLA.
 */
internal object ActiveFilamentResolver {
    /**
     * The project's filament. [base] = library preset it is (or is based on), null for a custom filament. [customCompatible] = a custom filament's own
     * `compatible_printers` / condition accept the new printer (ignored for a library based one).
     */
    class Current(val base: LibraryRef?, val name: String, val type: String, val customCompatible: Boolean = true)

    sealed interface Decision {
        data object Keep : Decision

        data class Switch(val to: LibraryRef, val message: String) : Decision
    }

    /**
     * @param compatible library filaments of the new printer; [typeOf] = `filament_type` of a preset (empty when unknown).
     */
    fun resolve(
        current: Current,
        printerName: String,
        compatible: Collection<LibraryRef>,
        typeOf: (LibraryRef) -> String,
        seed: LibraryRef = Library.SEED_FILAMENT,
    ): Decision {
        val base = current.base
        if (base == null && current.customCompatible) return Decision.Keep
        if (base != null && (base in compatible || base == seed)) return Decision.Keep
        // Nozzle and plate spec AC3: the preset with the same short name first ("Bambu PLA Basic @BBL P1S" -> "... @BBL P1S 0.6 nozzle"), the one
        // named like the current preset plus the new nozzle before any other.
        val sameName = base?.let { b ->
            compatible.filter { shortProfileName(it.name) == shortProfileName(b.name) }
                .minWithOrNull(compareBy({ !it.name.startsWith(b.name) }, { it.name.lowercase() }, { it.name }))
        }
        if (sameName != null) {
            return Decision.Switch(
                to = sameName,
                message = Strings.Filaments.switched(new = shortProfileName(sameName.name), old = shortProfileName(current.name), printer = printerName),
            )
        }
        val type = current.type
        val sameType = if (type.isBlank()) null else compatible.filter { typeOf(it).equals(type, ignoreCase = true) }.minWithOrNull(compareBy({ it.name.lowercase() }, { it.name }))
        val to = sameType ?: seed
        return Decision.Switch(
            to = to,
            message = Strings.Filaments.switched(new = shortProfileName(to.name), old = shortProfileName(current.name), printer = printerName),
        )
    }
}
