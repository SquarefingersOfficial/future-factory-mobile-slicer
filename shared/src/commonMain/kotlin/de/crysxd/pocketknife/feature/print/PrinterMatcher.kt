package de.crysxd.pocketknife.feature.print

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.profiles.ConfigAssembler
import de.crysxd.pocketknife.profiles.PrinterGeometry
import kotlin.math.roundToInt

/** The PocketKnife printer of a project as the matcher sees it (OctoApp handoff contract section 6). */
data class PkPrinter(
    /** PocketKnife printer profile id (memory key); null in tests that do not use the memory. */
    val id: String?,
    /** Profile name, "Voron 2.4 350". */
    val name: String,
    /** The Orca `printer_model` ("Bambu Lab P2S"), empty for custom printers. */
    val printerModel: String,
    /** The Orca `gcode_flavor` ("klipper", "marlin2", ...), empty when unknown. */
    val gcodeFlavor: String,
    val volume: Volume?,
) {
    /** `bambu`, `centauri`, `klipper`, `marlin` or null (unknown). */
    val family: String? = when {
        ConfigAssembler.isBblPrinter(mapOf("printer_model" to printerModel)) -> FAMILY_BAMBU
        printerModel.startsWith(CENTAURI_PREFIX) -> FAMILY_CENTAURI
        gcodeFlavor == "klipper" -> FAMILY_KLIPPER
        gcodeFlavor.isNotEmpty() -> FAMILY_MARLIN
        else -> null
    }

    /** Normalized model of a Bambu / Centauri printer, null when unknown to the contract tables (a model newer than one of the apps). */
    val model: String? = when (family) {
        FAMILY_BAMBU -> PrinterMatcher.normalizeBambuModel(printerModel.removePrefix(BAMBU_PREFIX))
        FAMILY_CENTAURI -> if (printerModel.startsWith(CENTAURI_2_PREFIX)) "centauri2" else "centauri"
        else -> null
    }

    val isBambu: Boolean get() = family == FAMILY_BAMBU

    /** What "Sliced for ..." names: the model for Bambu / Centauri, the family otherwise. */
    val slicedForName: String = when (family) {
        FAMILY_BAMBU, FAMILY_CENTAURI -> printerModel
        FAMILY_KLIPPER -> Strings.Print.FAMILY_KLIPPER
        FAMILY_MARLIN -> Strings.Print.FAMILY_MARLIN
        else -> name
    }

    companion object {
        const val FAMILY_BAMBU = "bambu"
        const val FAMILY_CENTAURI = "centauri"
        const val FAMILY_KLIPPER = "klipper"
        const val FAMILY_MARLIN = "marlin"
        private const val BAMBU_PREFIX = "Bambu Lab"
        private const val CENTAURI_PREFIX = "Elegoo Centauri Carbon"
        private const val CENTAURI_2_PREFIX = "Elegoo Centauri Carbon 2"

        /** From the resolved printer config of a project. */
        fun of(id: String?, name: String, config: Map<String, String>): PkPrinter {
            val bed = PrinterGeometry.bed(config)
            val hasArea = config["printable_area"].orEmpty().isNotBlank()
            return PkPrinter(
                id = id,
                name = name,
                printerModel = config["printer_model"].orEmpty(),
                gcodeFlavor = config["gcode_flavor"].orEmpty(),
                volume = if (hasArea) Volume(x = bed.width, y = bed.depth, z = bed.height) else null,
            )
        }
    }
}

enum class Match { Exact, Larger, Mismatch, Blocked, Unknown }

data class RowMatch(val match: Match, val tag: String?)

/** Rules of OctoApp handoff contract section 6, one place, table tested against the shared fixtures. */
object PrinterMatcher {
    /** X / Y of OctoApp may be this much smaller before the volume counts as different (mm). */
    private const val SMALLER_MM = 2.0

    /** X / Y larger than this make a printer "larger" (mm). */
    private const val LARGER_MM = 10.0

    /** Models both apps know (OctoApp's `BambuPrinterModel`, normalized). Anything else is "unknown": only family and volume count. */
    private val knownBambuModels = setOf("x1c", "x1e", "x2d", "h2d", "h2c", "h2s", "p1p", "p1s", "p2s", "a1", "a1mini")

    /** Orca names that do not normalize to OctoApp's (drop "Bambu Lab", spaces, case). */
    private val bambuAliases = mapOf("x1carbon" to "x1c")

    /** "A1 mini" -> `a1mini`, "X1 Carbon" -> `x1c`; null when the name is in neither table. */
    fun normalizeBambuModel(name: String): String? {
        val normalized = name.replace(" ", "").lowercase().removePrefix("bambulab")
        val mapped = bambuAliases[normalized] ?: normalized
        return mapped.takeIf { it in knownBambuModels }
    }

    fun match(pk: PkPrinter, octo: OctoAppPrinter): RowMatch {
        val sliced = Strings.Print.tagSlicedFor(pk.slicedForName)
        if (octo.host == "bambu" && !pk.isBambu) return RowMatch(Match.Blocked, Strings.Print.TAG_NEEDS_BAMBU)

        val octoFamily = octo.family
        if (pk.family != null && octoFamily != null) {
            if (pk.family != octoFamily) return RowMatch(Match.Mismatch, sliced)
            if (pk.family == PkPrinter.FAMILY_BAMBU || pk.family == PkPrinter.FAMILY_CENTAURI) {
                val octoModel = octo.model?.let { if (pk.family == PkPrinter.FAMILY_BAMBU) normalizeBambuModel(it) else it.lowercase() }
                if (pk.model != null && octoModel != null && pk.model != octoModel) return RowMatch(Match.Mismatch, sliced)
            }
        }

        val pkVolume = pk.volume
        val octoVolume = octo.volume?.takeIf { v -> !octo.volumeIsDefault || pkVolume != null && withinExact(pkVolume, v) }
        if (pkVolume != null && octoVolume != null) {
            if (octoVolume.x < pkVolume.x - SMALLER_MM || octoVolume.y < pkVolume.y - SMALLER_MM || octoVolume.z < pkVolume.z - SMALLER_MM) {
                return RowMatch(Match.Mismatch, Strings.Print.TAG_DIFFERENT_VOLUME)
            }
        }
        if (pk.family == null || octoFamily == null || pkVolume == null || octoVolume == null) return RowMatch(Match.Unknown, null)
        val larger = octoVolume.x - pkVolume.x > LARGER_MM || octoVolume.y - pkVolume.y > LARGER_MM
        return if (larger) RowMatch(Match.Larger, Strings.Print.TAG_LARGER) else RowMatch(Match.Exact, null)
    }

    /** X and Y within -2 / +10 mm, Z not smaller (Z never makes a printer "larger"). */
    private fun withinExact(pk: Volume, octo: Volume): Boolean =
        octo.x - pk.x in -SMALLER_MM..LARGER_MM && octo.y - pk.y in -SMALLER_MM..LARGER_MM && octo.z >= pk.z - SMALLER_MM

    /** Spec AC9 over the matched rows: remembered (not mismatch / blocked) > the only exact row > none. */
    fun preselect(rows: List<Pair<OctoAppPrinter, RowMatch>>, remembered: String?): String? {
        rows.firstOrNull { (printer, match) -> printer.id == remembered && match.match != Match.Mismatch && match.match != Match.Blocked }
            ?.let { return it.first.id }
        return rows.filter { it.second.match == Match.Exact }.singleOrNull()?.first?.id
    }

    /** "Moonraker · Klipper · 350 × 350 × 340 mm" (missing parts left out). */
    fun detail(octo: OctoAppPrinter): String {
        val host = when (octo.host) {
            "octoprint" -> Strings.Print.HOST_OCTOPRINT
            "moonraker" -> Strings.Print.HOST_MOONRAKER
            "bambu" -> Strings.Print.HOST_BAMBU
            "centauri", "centauri2" -> Strings.Print.HOST_CENTAURI
            else -> null
        }
        val firmware = when (octo.family) {
            "klipper" -> Strings.Print.FAMILY_KLIPPER
            "marlin" -> Strings.Print.FAMILY_MARLIN
            else -> null
        }
        val size = octo.volume?.let { "${mm(it.x)} × ${mm(it.y)} × ${mm(it.z)} mm" }
        return Strings.dotted(host, firmware, size)
    }

    private fun mm(value: Double): String = if (value == value.roundToInt().toDouble()) value.roundToInt().toString() else ((value * 10).roundToInt() / 10.0).toString()
}
