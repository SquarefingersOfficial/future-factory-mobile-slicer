package de.crysxd.pocketknife.profiles.library

import de.crysxd.pocketknife.core.Strings
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** `printers.json`: browse tree vendor > model > variant (AC1). Typed classes keep parsing cheap. */
@Serializable
class PrinterIndex(val vendors: List<VendorEntry>) {
    @Serializable
    class VendorEntry(val name: String, val display: String, val models: List<ModelEntry>)

    @Serializable
    class ModelEntry(val name: String, val family: String = "", val modelId: String = "", val record: Int, val variants: List<VariantEntry>)

    @Serializable
    class VariantEntry(
        val record: Int,
        val name: String,
        val nozzle: String,
        val nozzleType: String = "",
        val bed: Bed,
        val flavor: String = "",
        val multiPlate: Boolean = false,
        val plates: List<String> = emptyList(),
        val defaultPlate: String = "",
        val defaultFilament: List<String> = emptyList(),
        val defaultPrint: String = "",
    ) {
        /** "Brass", "Hardened steel" ... (nozzle card subtitle, nozzle-and-plate AC8); "Standard" when the library names no type. */
        fun typeLabel(): String = when (nozzleType) {
            "hardened_steel" -> Strings.Printers.NOZZLE_HARDENED
            "brass" -> Strings.Printers.NOZZLE_BRASS
            "stainless_steel" -> Strings.Printers.NOZZLE_STAINLESS
            else -> Strings.Printers.NOZZLE_STANDARD
        }

        /** "Standard · Hardened steel" style hint of this nozzle (add flow step 2 and the nozzle picker of the editor), null without one. */
        fun nozzleHint(): String? = listOfNotNull(
            Strings.Printers.NOZZLE_STANDARD.takeIf { nozzle == "0.4" },
            when (nozzleType) {
                "hardened_steel" -> Strings.Printers.NOZZLE_HARDENED
                "brass" -> Strings.Printers.NOZZLE_BRASS
                "stainless_steel" -> Strings.Printers.NOZZLE_STAINLESS
                else -> null
            },
        ).let { Strings.dotted(*it.toTypedArray()) }.ifEmpty { null }
    }

    @Serializable
    class Bed(val area: List<List<Double>>, val maxHeight: Double = 0.0)

    /** Finds a variant by library vendor and variant name (variant names are globally unique). */
    fun findVariant(vendor: String, name: String): VariantEntry? =
        vendors.firstOrNull { it.name == vendor }?.models?.firstNotNullOfOrNull { m -> m.variants.firstOrNull { it.name == name } }

    /** The model that holds the library variant [name] of [vendor]. */
    fun modelOfVariant(vendor: String, name: String): ModelEntry? =
        vendors.firstOrNull { it.name == vendor }?.models?.firstOrNull { m -> m.variants.any { it.name == name } }

    internal companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): PrinterIndex = json.decodeFromString(text)
    }
}
