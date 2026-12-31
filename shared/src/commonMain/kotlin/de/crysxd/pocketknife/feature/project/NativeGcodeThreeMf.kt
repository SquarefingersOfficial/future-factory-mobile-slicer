package de.crysxd.pocketknife.feature.project

import io.github.aakira.napier.Napier
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.NativeBridge
import de.crysxd.pocketknife.engine.Plate
import de.crysxd.pocketknife.engine.PlateJson
import de.crysxd.pocketknife.engine.STATS_PATH_KEY
import de.crysxd.pocketknife.engine.overrideLines
import de.crysxd.pocketknife.engine.statsPathOf

/** What a sliced plate file (`.gcode.3mf`) is made from: the inputs of the slice plus its results. */
data class GcodeThreeMfRequest(
    /** The plate, config and overrides the slice used. */
    val plate: Plate,
    val configPath: String?,
    val overrides: Map<String, String>,
    /** The slice's G-code file. */
    val gcodePath: String,
    /** PNG shown by the printer, optional. */
    val thumbnailPath: String?,
    /** Vendor `model_id` of the printer model, e.g. `N7` for Bambu Lab P2S. */
    val printerModelId: String,
    val predictionSeconds: Int,
    val weightGrams: Double,
    val filamentMillimetres: Double,
)

/** Writes the sliced plate file Bambu printers print (via OctoApp); plain G-code is not accepted there. */
interface GcodeThreeMfExporter {
    /** Throws [ThreeMfException] when the engine fails. */
    fun export(request: GcodeThreeMfRequest, outPath: String)
}

/** [GcodeThreeMfExporter] over `pk_export_gcode_3mf`. */
class NativeGcodeThreeMf(
    private val bridge: NativeBridge,
    private val workDir: String,
) : GcodeThreeMfExporter {

    override fun export(request: GcodeThreeMfRequest, outPath: String) {
        val platePath = "$outPath.plate.json"
        Files.writeText(platePath, PlateJson.encode(request.plate))
        try {
            val error = bridge.exportGcode3mf(
                workDir = workDir,
                platePath = platePath,
                configPath = request.configPath,
                // The slice's per-filament statistics give one <filament> per used slot (multi-color spec AC28).
                overrides = overrideLines(
                    request.overrides + listOfNotNull(statsPathOf(request.gcodePath).takeIf { Files.exists(it) }?.let { STATS_PATH_KEY to it }),
                ),
                gcodePath = request.gcodePath,
                thumbnailPath = request.thumbnailPath,
                printerModelId = request.printerModelId,
                predictionSeconds = request.predictionSeconds,
                weightGrams = request.weightGrams,
                filamentMillimetres = request.filamentMillimetres,
                outPath = outPath,
            )
            if (error != null) throw ThreeMfException(ThreeMfException.Reason.Unreadable, error)
            Napier.i(tag = TAG, message = "Sliced plate file (.gcode.3mf) exported")
        } finally {
            Files.delete(platePath)
        }
    }
}

private const val TAG = "NativeGcodeThreeMf"
