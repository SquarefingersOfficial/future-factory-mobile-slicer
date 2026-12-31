package de.crysxd.pocketknife.engine

import kotlinx.coroutines.flow.Flow
import kotlin.time.Duration

/** On-device slicer (OrcaSlicer libslic3r). */
interface SlicingEngine {
    val version: String

    /**
     * Slices [request]. Emits [SliceEvent.Progress] while working and ends with exactly one [SliceEvent.Completed].
     * Failures are thrown as [SliceFailure]. Cancelling the collecting coroutine cancels the native slice.
     * Only one slice runs at a time; concurrent calls wait.
     */
    fun slice(request: SliceRequest): Flow<SliceEvent>

    /**
     * The plate's prime tower before slicing (pk_wipe_tower, multi-color spec AC15-AC18): Orca's footprint and automatic position, and
     * whether the position in [request]'s config / overrides (`wipe_tower_x` / `wipe_tower_y`) collides. Needs [SliceRequest.plate].
     * Null when the engine cannot tell (fake engines); throws [SliceFailure] on engine errors.
     */
    suspend fun wipeTower(request: SliceRequest): WipeTowerEstimate? = null

    /**
     * The colour-based flush volume matrix of [request]'s config (pk_flush_matrix, multi-color spec AC47); only [SliceRequest.configPath] and
     * [SliceRequest.overrides] are used. Null when the engine cannot tell (fake engines); throws [SliceFailure] on engine errors.
     */
    suspend fun flushMatrix(request: SliceRequest): FlushMatrix? = null
}

/**
 * pk_flush_matrix's answer. [matrix] has n * n * [nozzles] raw values (mm3, nozzle-major, row = from, column = to; empty with one filament);
 * the volume Orca purges is value * [multiplier] of the nozzle (the flushing dialog shows that product).
 */
data class FlushMatrix(
    val n: Int,
    val nozzles: Int,
    val matrix: List<Double>,
    val multiplier: List<Double>,
    val maxVolume: Double = MAX_VOLUME,
) {
    companion object {
        /** Orca's `g_max_flush_volume` (the flushing dialog's upper limit of a cell). */
        const val MAX_VOLUME = 20000.0
    }
}

/** pk_wipe_tower's answer (native/pocketknife/pocketknife.h); positions are engine (bed) coordinates in mm, anchor = body min corner. */
data class WipeTowerEstimate(
    val printed: Boolean,
    val width: Double,
    val depth: Double,
    val brimWidth: Double,
    val autoX: Double,
    val autoY: Double,
    val x: Double,
    val y: Double,
    val rotation: Double,
    /** First-layer body outline relative to the anchor (rotated, brim excluded). */
    val outline: List<Pair<Double, Double>>,
    val usedSlots: List<Int>,
    /** Indices of plate objects the tower + brim touches. */
    val collides: List<Int>,
    val outside: Boolean,
    /** Set when "No sparse layers" keeps the tower low (Orca 2.5.3): the keep-out arrange respects. */
    val compacted: CompactedTower? = null,
)

/**
 * Keep-out of a prime tower compacted by "No sparse layers" (pk_wipe_tower "compacted"): [zone] relative to the anchor like
 * [WipeTowerEstimate.outline] (brim, padding and spiral Z-hop included); the clearances in mm. Input of [de.crysxd.pocketknife.engine.ArrangeTower].
 */
data class CompactedTower(
    val zone: List<Pair<Double, Double>>,
    val bodyRadius: Double,
    val nozzleHeight: Double,
    val rodHeight: Double,
    val rodDistance: Double,
)

data class SliceRequest(
    /** Flattened Orca JSON config, or null for the engine defaults. */
    val configPath: String?,
    /** Orca option key → serialized value, applied on top of the config. */
    val overrides: Map<String, String>,
    /** Absolute G-code output path. */
    val outputPath: String,
    /** The plate to slice (objects, instances, per-object settings); its transforms are kept exactly. Null = the built-in 20 mm test cube (engine checks). */
    val plate: Plate? = null,
)

sealed interface SliceEvent {
    /** [percent] 0..100 or null if unknown; [stage] = Orca's status text (English). */
    data class Progress(
        val percent: Int?,
        val stage: String,
    ) : SliceEvent

    data class Completed(
        val gcodePath: String,
        val printTime: Duration,
        val filamentGrams: Double,
        val filamentMillimetres: Double,
        /** Per used filament slot (multi-color spec AC25); empty when the engine wrote no statistics. */
        val filaments: List<FilamentUsage> = emptyList(),
        /** Filament changes (AMS / MMU swaps and tool changes). */
        val filamentChanges: Int = 0,
    ) : SliceEvent
}

/** One filament's share of a slice ([slot] 1-based). [grams] / [millimetres] are everything incl. [towerGrams] and [flushGrams]. */
data class FilamentUsage(
    val slot: Int,
    val grams: Double,
    val millimetres: Double,
    val modelGrams: Double,
    val supportGrams: Double,
    val towerGrams: Double,
    val flushGrams: Double,
)

class SliceFailure(
    val kind: Kind,
    message: String,
    /** [Kind.Gcode]: the Orca config key whose custom G-code failed (`machine_start_gcode`, ...). */
    val configKey: String? = null,
    /** [Kind.OutsideBed]: (object index, instance index) of every instance outside the bed. */
    val outside: List<Pair<Int, Int>> = emptyList(),
    /** [Kind.PaintMismatch]: the name of the object whose paint does not belong to its mesh (painting AC25). */
    val paintObject: String? = null,
) : Exception(message) {
    enum class Kind { InvalidArgument, Config, Validation, Engine, Gcode, OutsideBed, PaintMismatch }
}
