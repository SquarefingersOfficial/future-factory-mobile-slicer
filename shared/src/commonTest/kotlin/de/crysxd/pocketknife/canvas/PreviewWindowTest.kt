package de.crysxd.pocketknife.canvas

import de.crysxd.pocketknife.core.PreviewLayers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** preview-performance spec. */
class PreviewWindowTest {
    // 20 layers of 1000 moves each.
    private val ends = (1..20).map { it * 1000 }

    // 200 layers of 1000 moves each.
    private val tall = (1..200).map { it * 1000 }

    @Test
    fun `AC2 auto tries 100 and 50 layers first`() {
        // 30 ms for 200k moves: 100 layers = 15 ms fits.
        assertEquals(100, PreviewWindow.layers(PreviewLayers.Auto, tall, alwaysMoves = 0, fullFrameMs = 30.0))
        // 60 ms: 100 layers = 30 ms, 50 layers = 15 ms.
        assertEquals(50, PreviewWindow.layers(PreviewLayers.Auto, tall, alwaysMoves = 0, fullFrameMs = 60.0))
        assertEquals(100, PreviewWindow.layers(PreviewLayers.Top100, tall, alwaysMoves = 0, fullFrameMs = null))
        assertEquals(50, PreviewWindow.layers(PreviewLayers.Top50, tall, alwaysMoves = 0, fullFrameMs = null))
    }

    @Test
    fun `AC1 fixed settings give their window or all`() {
        assertNull(PreviewWindow.layers(PreviewLayers.All, ends, alwaysMoves = 0, fullFrameMs = 500.0))
        assertEquals(10, PreviewWindow.layers(PreviewLayers.Top10, ends, alwaysMoves = 0, fullFrameMs = 1.0))
        assertEquals(3, PreviewWindow.layers(PreviewLayers.Top3, ends, alwaysMoves = 0, fullFrameMs = null))
        assertEquals(1, PreviewWindow.layers(PreviewLayers.Top1, ends, alwaysMoves = 0, fullFrameMs = null))
        // A window as tall as the print draws everything.
        assertNull(PreviewWindow.layers(PreviewLayers.Top10, ends.take(10), alwaysMoves = 0, fullFrameMs = null))
    }

    @Test
    fun `AC2 auto draws all when the full frame fits the budget or was not measured`() {
        assertNull(PreviewWindow.layers(PreviewLayers.Auto, ends, alwaysMoves = 0, fullFrameMs = 12.0))
        assertNull(PreviewWindow.layers(PreviewLayers.Auto, ends, alwaysMoves = 0, fullFrameMs = null))
    }

    @Test
    fun `AC2 auto picks the largest window whose estimate fits`() {
        // 30 ms for 20k moves: 10 layers = 15 ms fits.
        assertEquals(10, PreviewWindow.layers(PreviewLayers.Auto, ends, alwaysMoves = 0, fullFrameMs = 30.0))
        // 100 ms: 10 layers = 50 ms, 3 layers = 15 ms.
        assertEquals(3, PreviewWindow.layers(PreviewLayers.Auto, ends, alwaysMoves = 0, fullFrameMs = 100.0))
        // Always-drawn moves count: 3 layers + 4000 supports = 35 ms, 1 layer + 4000 = 25 ms; nothing fits -> 1.
        assertEquals(1, PreviewWindow.layers(PreviewLayers.Auto, ends, alwaysMoves = 4000, fullFrameMs = 100.0))
        assertEquals(1, PreviewWindow.layers(PreviewLayers.Auto, ends, alwaysMoves = 0, fullFrameMs = 2000.0))
    }

    @Test
    fun `AC2 the estimate uses the busiest layers`() {
        val uneven = listOf(100, 200, 10_200, 10_300)
        assertEquals(10_000, PreviewWindow.maxWindowMoves(uneven, 1))
        assertEquals(10_100, PreviewWindow.maxWindowMoves(uneven, 2))
    }

    @Test
    fun `AC3 AC4 window start follows the slider`() {
        assertNull(PreviewWindow.windowFrom(layers = null, layerEnds = ends, layer = 20))
        assertEquals(0, PreviewWindow.windowFrom(layers = 10, layerEnds = ends, layer = 10)) // inside the first window: no model
        assertEquals(1000, PreviewWindow.windowFrom(layers = 10, layerEnds = ends, layer = 11)) // layer 1 is the model
        assertEquals(19_000, PreviewWindow.windowFrom(layers = 1, layerEnds = ends, layer = 20))
    }

    // 400 layers of 5000 moves each = 2M moves (Nothing Phone 1 report: context lost from ~1.8M moves).
    private val huge = (1..400).map { it * 5000 }

    @Test
    fun `AC12 auto never draws more than MAX_FRAME_MOVES even when the timing looks fast`() {
        // A lost context reads back instantly (0.9 ms): Auto must still not draw all 2M moves.
        val fast = PreviewWindow.layers(PreviewLayers.Auto, huge, alwaysMoves = 0, fullFrameMs = 0.9)
        assertEquals(100, fast) // 100 layers = 500k moves
        // Not measured: same cap.
        assertEquals(100, PreviewWindow.layers(PreviewLayers.Auto, huge, alwaysMoves = 0, fullFrameMs = null))
        // Always-drawn moves count against the cap: 100 layers + 600k = 1.1M > 1M, 50 layers + 600k = 850k.
        assertEquals(50, PreviewWindow.layers(PreviewLayers.Auto, huge, alwaysMoves = 600_000, fullFrameMs = 0.9))
        // Small prints are unchanged.
        assertNull(PreviewWindow.layers(PreviewLayers.Auto, ends, alwaysMoves = 0, fullFrameMs = 0.9))
        // Explicit choices are honoured while the GPU never failed.
        assertNull(PreviewWindow.layers(PreviewLayers.All, huge, alwaysMoves = 0, fullFrameMs = 0.9))
    }

    @Test
    fun `AC13 after a GPU loss every setting stays within GPU_LOST_MOVES`() {
        // 250k moves: 50 layers = 250k fits, 100 layers = 500k does not.
        assertEquals(50, PreviewWindow.layers(PreviewLayers.Auto, huge, alwaysMoves = 0, fullFrameMs = 0.9, gpuLost = true))
        assertEquals(50, PreviewWindow.layers(PreviewLayers.All, huge, alwaysMoves = 0, fullFrameMs = null, gpuLost = true))
        assertEquals(10, PreviewWindow.layers(PreviewLayers.Top10, huge, alwaysMoves = 0, fullFrameMs = null, gpuLost = true))
        // Small prints still draw everything.
        assertNull(PreviewWindow.layers(PreviewLayers.All, ends, alwaysMoves = 0, fullFrameMs = null, gpuLost = true))
    }

    @Test
    fun `AC13 the window after a GPU loss is safe and smaller than the one that failed`() {
        assertEquals(50, PreviewWindow.afterGpuLoss(current = null, layerEnds = huge, alwaysMoves = 0))
        assertEquals(50, PreviewWindow.afterGpuLoss(current = 100, layerEnds = huge, alwaysMoves = 0))
        assertEquals(10, PreviewWindow.afterGpuLoss(current = 50, layerEnds = huge, alwaysMoves = 0))
        assertEquals(1, PreviewWindow.afterGpuLoss(current = 1, layerEnds = huge, alwaysMoves = 0))
        // Small print that still failed: smaller than all layers.
        assertEquals(10, PreviewWindow.afterGpuLoss(current = null, layerEnds = ends, alwaysMoves = 0))
    }
}
