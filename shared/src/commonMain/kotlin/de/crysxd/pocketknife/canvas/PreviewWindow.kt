package de.crysxd.pocketknife.canvas

import de.crysxd.pocketknife.core.PreviewLayers

/**
 * Preview performance: how many top layers the preview draws as toolpaths; the rest is drawn as the
 * model. Null = all layers.
 */
object PreviewWindow {
    /** AC2: a frame must fit this budget (ms) for Auto to draw it. */
    const val FRAME_BUDGET_MS = 20.0

    /**
     * AC12: Auto never draws more moves in one frame, whatever the timing says. One instanced draw of ~1.8M moves trips the GPU watchdog
     * on Adreno 6xx phones (Nothing Phone 1: context lost from 1.79M moves, 1.4M took 570 ms); 1M moves took ~600 ms there and survived.
     */
    const val MAX_FRAME_MOVES = 1_000_000

    /** AC13: after the canvas lost its GPU context on this device, every setting draws at most this many moves per frame. */
    const val GPU_LOST_MOVES = 250_000

    /** AC2: Auto tries these windows, largest first, and falls back to the last one. */
    private val AUTO_WINDOWS = listOf(100, 50, 10, 3, 1)

    /**
     * [layerEnds] = move count at the end of each layer, [alwaysMoves] = moves drawn in every mode (supports, brim, ...), [fullFrameMs] = the
     * canvas' timed frame with every move (null = not measured), [gpuLost] = the canvas lost its GPU context on this device before (AC13).
     */
    fun layers(setting: PreviewLayers, layerEnds: List<Int>, alwaysMoves: Int, fullFrameMs: Double?, gpuLost: Boolean = false): Int? {
        val layers = when {
            gpuLost -> smallest(setting.layers, capped(layerEnds = layerEnds, alwaysMoves = alwaysMoves, maxMoves = GPU_LOST_MOVES))
            setting == PreviewLayers.Auto -> auto(layerEnds = layerEnds, alwaysMoves = alwaysMoves, fullFrameMs = fullFrameMs)
            else -> setting.layers
        }
        // A window as tall as the print draws everything anyway.
        return layers?.takeIf { it < layerEnds.size }
    }

    /** AC13: the window after a GPU context loss while [current] was drawn: within [GPU_LOST_MOVES] and smaller than [current]. */
    fun afterGpuLoss(current: Int?, layerEnds: List<Int>, alwaysMoves: Int): Int {
        val safe = capped(layerEnds = layerEnds, alwaysMoves = alwaysMoves, maxMoves = GPU_LOST_MOVES) ?: Int.MAX_VALUE
        val limit = current ?: layerEnds.size
        val smaller = AUTO_WINDOWS.firstOrNull { it < limit } ?: AUTO_WINDOWS.last()
        return minOf(safe, smaller)
    }

    private fun smallest(a: Int?, b: Int?): Int? = if (a == null) b else if (b == null) a else minOf(a, b)

    private fun auto(layerEnds: List<Int>, alwaysMoves: Int, fullFrameMs: Double?): Int? {
        val total = layerEnds.lastOrNull() ?: 0
        if (total <= 0) return null
        if (total <= MAX_FRAME_MOVES && (fullFrameMs == null || fullFrameMs <= FRAME_BUDGET_MS)) return null
        val msPerMove = (fullFrameMs ?: 0.0) / total
        return AUTO_WINDOWS.firstOrNull { n ->
            val moves = maxWindowMoves(layerEnds, n) + alwaysMoves
            moves <= MAX_FRAME_MOVES && msPerMove * moves <= FRAME_BUDGET_MS
        } ?: AUTO_WINDOWS.last()
    }

    /** Largest Auto window (or null = all) whose worst frame stays within [maxMoves]; the smallest window when none does. */
    private fun capped(layerEnds: List<Int>, alwaysMoves: Int, maxMoves: Int): Int? {
        val total = layerEnds.lastOrNull() ?: 0
        if (total <= maxMoves) return null
        return AUTO_WINDOWS.firstOrNull { n -> maxWindowMoves(layerEnds, n) + alwaysMoves <= maxMoves } ?: AUTO_WINDOWS.last()
    }

    /** Most moves any [n] consecutive layers hold. */
    internal fun maxWindowMoves(layerEnds: List<Int>, n: Int): Int {
        var max = 0
        for (top in layerEnds.indices) {
            val bottom = top - n
            val start = if (bottom < 0) 0 else layerEnds[bottom]
            max = maxOf(max, layerEnds[top] - start)
        }
        return max
    }

    /** First move drawn as toolpaths with [layers] at the 1-based [layer] (0 = no model yet); null without a window. */
    fun windowFrom(layers: Int?, layerEnds: List<Int>, layer: Int): Int? {
        layers ?: return null
        val bottom = layer - layers // layers of the model: 1..bottom
        return if (bottom < 1) 0 else layerEnds[bottom - 1]
    }
}
