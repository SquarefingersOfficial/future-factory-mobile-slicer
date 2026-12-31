package de.crysxd.pocketknife.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A plate as the engine slices / exports it (plate file format). Instances keep their transforms
 * exactly: the engine only drops each instance onto the bed, it never centres or arranges.
 */
@Serializable
data class Plate(
    val objects: List<PlateObject>,
    /** Pause / filament change / custom G-code at a layer (multi-color AC35); null = none (the key is left out). */
    @SerialName("layer_items") val layerItems: List<PlateLayerItem>? = null,
    /** 3MF export only (multi-plate AC24): names of the plates in order; null = one unnamed plate (the key is left out). */
    @SerialName("plate_names") val plateNames: List<String>? = null,
    /** 3MF export only (multi-plate AC38): Orca plate options per plate (parallel to [plateNames]), Orca key -> value; null = none. */
    @SerialName("plate_settings") val plateSettings: List<Map<String, String>>? = null,
)

/**
 * Orca `CustomGCode::Item`: [type] `pause` | `tool_change` | `custom`; [printZ] = the print Z of the layer it runs before; [extruder] is
 * 1-based (tool_change); [gcode] is the text of a custom item.
 */
@Serializable
data class PlateLayerItem(
    @SerialName("print_z") val printZ: Double,
    val type: String,
    val extruder: Int? = null,
    val gcode: String? = null,
)

@Serializable
data class PlateObject(
    val name: String,
    /** Absolute path of the mesh (STL). Not read by the engine when [parts] is set. */
    @SerialName("mesh") val meshPath: String,
    /** Per-object Orca keys, serialized values. */
    val overrides: Map<String, String> = emptyMap(),
    val instances: List<PlateInstance>,
    /** Filament slot, 1-based (multi-color spec); null = slot 1 / the engine default. Sent only for multi-filament plates. */
    val filament: Int? = null,
    /** Multi-part object: each part's mesh (object coordinates) and slot; null = [meshPath] is the whole object. */
    val parts: List<PlatePart>? = null,
    /** Painting AC23: absolute path of the support paint file (`PKP1`) of [meshPath]; null = none. Never sent for objects with [parts]. */
    @SerialName("support_paint") val supportPaint: String? = null,
    /** Absolute path of the seam paint file of [meshPath]; null = none. */
    @SerialName("seam_paint") val seamPaint: String? = null,
    /** Color painting AC20: absolute path of the colour paint file (`PKP3`) of [meshPath]; null = none. Never sent for objects with [parts]. */
    @SerialName("color_paint") val colorPaint: String? = null,
)

/** One part of a multi-part object (Orca `ModelVolume`). */
@Serializable
data class PlatePart(
    val name: String,
    /** Absolute path of the part's mesh (STL, object coordinates). */
    @SerialName("mesh") val meshPath: String,
    /** Filament slot, 1-based. */
    val filament: Int,
    /** Painting AC23: absolute path of this part's support paint file; null = none. */
    @SerialName("support_paint") val supportPaint: String? = null,
    /** Absolute path of this part's seam paint file; null = none. */
    @SerialName("seam_paint") val seamPaint: String? = null,
    /** Color painting AC20: absolute path of this part's colour paint file (`PKP3`); null = none. */
    @SerialName("color_paint") val colorPaint: String? = null,
)

/** [position] mm, [rotation] degrees, [scale] factors; x / y / z each (Orca `ModelInstance` offset / rotation / scaling factor). */
@Serializable
data class PlateInstance(
    val position: List<Double>,
    val rotation: List<Double> = listOf(0.0, 0.0, 0.0),
    val scale: List<Double> = listOf(1.0, 1.0, 1.0),
    /** 3MF export only: 0-based plate of this instance (position = plate-local); null = plate 0 (the key is left out). */
    val plate: Int? = null,
)

internal object PlateJson {
    // explicitNulls = false: the engine treats a present "parts" / "filament" key as set, so null fields must be left out.
    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
    }

    fun encode(plate: Plate): String = json.encodeToString(Plate.serializer(), plate)
}
