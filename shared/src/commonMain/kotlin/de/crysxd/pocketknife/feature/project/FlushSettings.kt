package de.crysxd.pocketknife.feature.project

import kotlinx.serialization.Serializable
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Multi-color flushing volumes of a project (multi-color spec AC47 to AC52), Orca's "Flushing volumes" dialog.
 * `ProjectFile.flush == null` is the default: [auto] with the profile's multiplier.
 *
 * [matrix] has n * n * nozzles raw values in mm3 (nozzle-major, row = from slot, column = to slot, like Orca's `flush_volumes_matrix`);
 * the volume Orca purges is value * multiplier of the nozzle (the dialog shows that product). It is kept only while [auto] is false;
 * while auto the engine computes it from the colours. [multiplier] = `flush_multiplier` per nozzle, null = the profile's.
 */
@Serializable
data class FlushSettings(
    val auto: Boolean = true,
    val matrix: List<Double>? = null,
    val multiplier: List<Double>? = null,
) {
    /** True when the engine must use [matrix] as given (size n * n * nozzles). */
    fun usesMatrix(n: Int, nozzles: Int): Boolean = !auto && matrix?.size == n * n * nozzles

    companion object {
        /** `flush_volumes_matrix` / `flush_multiplier` as Orca config text. */
        fun text(values: List<Double>): String = values.joinToString(",") { number(it) }

        fun number(value: Double): String = if (value == floor(value) && kotlin.math.abs(value) < 1e9) value.toLong().toString() else value.toString()

        /**
         * The matrix after the slots changed: [order] has one entry per new slot, the old slot it comes from (null = a new slot). Entries between
         * two kept slots follow them (so a move permutes, a remove drops a row and a column); everything else comes from [fill]
         * (nozzle, from, to) in the new numbering. The diagonal is 0.
         */
        fun reshaped(
            matrix: List<Double>,
            oldN: Int,
            nozzles: Int,
            order: List<Int?>,
            fill: (nozzle: Int, from: Int, to: Int) -> Double,
        ): List<Double> {
            val n = order.size
            val out = ArrayList<Double>(n * n * nozzles)
            for (nozzle in 0 until nozzles) {
                for (from in 0 until n) {
                    for (to in 0 until n) {
                        val of = order[from]
                        val ot = order[to]
                        out += when {
                            from == to -> 0.0
                            of != null && ot != null && of < oldN && ot < oldN -> matrix.getOrNull(nozzle * oldN * oldN + of * oldN + ot) ?: fill(nozzle, from, to)
                            else -> fill(nozzle, from, to)
                        }
                    }
                }
            }
            return out
        }

        /** What the dialog shows for a raw value: round(raw * multiplier). */
        fun display(raw: Double, multiplier: Double): Int = (raw * multiplier).roundToInt()

        /** The raw value of an edited displayed value: round(display / multiplier), 0 with a multiplier of 0. */
        fun raw(display: Double, multiplier: Double): Double = if (multiplier == 0.0) 0.0 else (display / multiplier).roundToInt().toDouble()
    }
}
