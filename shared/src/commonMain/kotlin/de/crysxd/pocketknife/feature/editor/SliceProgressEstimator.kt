package de.crysxd.pocketknife.feature.editor

import kotlin.math.exp
import kotlin.math.max
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Smooths Orca's jumpy progress so the bar keeps moving while one step runs.
 *
 * Orca reports fixed milestones (libslic3r Print/PrintObject/GCode `set_status`): 5 slicing mesh, 15 walls,
 * 25 infill regions, 35 infill toolpath, 40 z contouring, 50 supports, 70 skirt/brim, 71 overhangs,
 * 75 optimizing, 80 G-code. Between two milestones the estimate creeps toward the next one (asymptotically,
 * never more than [MAX_GAP_SHARE] of the gap). During G-code export Orca reports "layer N"; with the estimated
 * [layerCount] that phase (80 → 100) becomes real progress.
 */
class SliceProgressEstimator(
    private val layerCount: Int?,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private var reported = 0.0
    private var since: TimeMark = timeSource.markNow()
    private var shown = 0.0

    fun report(percent: Int?, stage: String) {
        var value = percent?.toDouble() ?: reported
        val layer = LAYER.find(stage)?.groupValues?.get(1)?.toIntOrNull()
        if (value >= GCODE_START && layer != null && layerCount != null && layerCount > 0) {
            value = GCODE_START + (100 - GCODE_START) * (layer.toDouble() / layerCount).coerceIn(0.0, 1.0)
        }
        if (value != reported) {
            reported = value
            since = timeSource.markNow()
        }
    }

    /** 0..1, never decreasing. */
    fun fraction(): Float {
        val next = MILESTONES.firstOrNull { it > reported + 1e-9 } ?: 100.0
        val gap = if (reported >= GCODE_START && layerCount != null) {
            (100 - GCODE_START) / layerCount.coerceAtLeast(1) // creep within the current layer only
        } else {
            next - reported
        }
        val seconds = since.elapsedNow().inWholeMilliseconds / 1000.0
        val creep = gap * MAX_GAP_SHARE * (1 - exp(-seconds / TIME_CONSTANT_SECONDS))
        shown = max(shown, (reported + creep).coerceAtMost(99.0))
        return (shown / 100).toFloat()
    }

    private companion object {
        val MILESTONES = listOf(5.0, 15.0, 25.0, 35.0, 40.0, 50.0, 70.0, 71.0, 75.0, 80.0, 100.0)
        const val GCODE_START = 80.0
        const val MAX_GAP_SHARE = 0.85
        const val TIME_CONSTANT_SECONDS = 8.0
        val LAYER = Regex("layer (\\d+)", RegexOption.IGNORE_CASE)
    }
}
