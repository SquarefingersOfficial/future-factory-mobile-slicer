package de.crysxd.pocketknife.canvas

import de.crysxd.pocketknife.feature.arrange.MeshHull
import de.crysxd.pocketknife.feature.paint.PaintBrush
import de.crysxd.pocketknife.feature.paint.PaintMode
import de.crysxd.pocketknife.feature.project.Transform
import de.crysxd.pocketknife.model.Point2
import de.crysxd.pocketknife.model.Polygons
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Excluded rectangle of a printer (`bed_exclude_area`), bed coordinates in mm (origin = front-left of the bed's bounding box). */
data class ExcludedArea(
    val x: Double,
    val y: Double,
    val w: Double,
    val d: Double,
)

/**
 * Printable volume in millimetres; origin front-left of the bounding box.
 * [polygon] = outline of a non-rectangular `printable_area` in bed coordinates (empty = the rectangle), [excluded] = areas the
 * printer cannot reach (printers AC27, carry-over g).
 */
data class Bed(
    val width: Double,
    val depth: Double,
    val height: Double,
    val polygon: List<Pair<Double, Double>> = emptyList(),
    val excluded: List<ExcludedArea> = emptyList(),
    /** `printable_area` minimum: bed coordinates + origin = the printer's own coordinates (what the engine gets). Usually 0, 0. */
    val originX: Double = 0.0,
    val originY: Double = 0.0,
) {
    /** The outline of the printable area in bed coordinates (the rectangle for a rectangular bed). */
    val outline: List<Point2>
        get() = if (polygon.size >= 3) polygon else Polygons.rectangle(0.0, 0.0, width, depth)

    /** [footprint] (convex, bed coordinates) lies on the printable area and the object of [height] mm is not too tall (AC5 "outside the bed"). */
    fun contains(footprint: List<Point2>, height: Double): Boolean {
        if (height > this.height + EPS) return false
        if (footprint.isEmpty()) return false
        if (footprint.any { (x, y) -> x < -EPS || y < -EPS || x > width + EPS || y > depth + EPS }) return false
        if (polygon.size < 3) return true
        val outline = outline
        return footprint.all { (x, y) -> Polygons.contains(outline, x, y, EPS) } &&
            footprint.indices.all { i ->
                val a = footprint[i]
                val b = footprint[(i + 1) % footprint.size]
                Polygons.contains(outline, (a.first + b.first) / 2, (a.second + b.second) / 2, EPS)
            }
    }

    /** [footprint] overlaps an excluded area (AC5, printers AC27). */
    fun overlapsExcluded(footprint: List<Point2>): Boolean =
        excluded.any { a -> Polygons.overlap(footprint, Polygons.rectangle(a.x, a.y, a.w, a.d)) }

    private companion object {
        /** The engine lets objects sit flush on the edge and accepts 0.01 mm outside (`find_outside_bed`); arrange can place items exactly there. */
        const val EPS = 0.01
    }
}

/** Everything the plate canvas (web/src/main.js) shows. Rendered by the platform PlateWebView. */
data class CanvasState(
    val bed: Bed,
    /** Every object of the plate (arrange-objects AC1); empty = empty bed. */
    val objects: List<CanvasObject> = emptyList(),
    /** Stale result (printers AC24): the toolpaths are drawn at 35 % opacity. */
    val gcodeDimmed: Boolean = false,
    /** Absolute G-code path; shows toolpaths instead of the model. */
    val gcodePath: String?,
    /** Number of toolpath moves drawn from the start, null = all. */
    val visibleMoves: Int?,
    /** While scrubbing moves: index of the current layer's first move; earlier moves are faded. Null = no fading. */
    val focusFrom: Int? = null,
    /** While scrubbing: index after the current layer's last move (layer = focusFrom until focusTo). */
    val focusTo: Int? = null,
    /** Show a nozzle at the end of the last visible move. */
    val nozzle: Boolean = false,
    /**
     * Layer window (preview-performance AC3 / AC4): null = every layer as toolpaths. Otherwise moves before this index are drawn as the objects'
     * models (cut at that layer) plus the always-shown roles; 0 = window mode, but no model yet.
     */
    val windowFrom: Int? = null,
    /** One-shot camera move: the canvas animates to [CameraRequest.view] whenever [CameraRequest.id] changes. */
    val cameraRequest: CameraRequest? = null,
    /** One-shot: the host calls the canvas `snapshot()` whenever this changes (project thumbnails, AC20). */
    val snapshotRequest: Int = 0,
    /** One-shot: the host calls the canvas `thumbnails()` whenever [ThumbnailRequest.id] changes (G-code thumbnails, gcode-thumbnails.md AC2). */
    val thumbnailRequest: ThumbnailRequest? = null,
    /** Viewport fractions covered by app UI; camera fits (views, layer zoom, reset) use the rest. */
    val insets: ViewportInsets = ViewportInsets.Edit,
    /** One-finger drag on the selected object moves it (arrange-objects AC13); off while slicing, in Preview and in lay on face. */
    val dragEnabled: Boolean = false,
    /** Indices into [Bed.excluded] that an object overlaps: drawn with a stronger red tint (AC5). */
    val highlightedExcluded: List<Int> = emptyList(),
    /** Lay on face mode (AC20): the canvas shows only this object (no bed, no other objects), null = normal scene. */
    val layOnFaceObjectId: String? = null,
    /** One-shot: the lay on face view returns to its default whenever this changes (Reset view). */
    val resetViewRequest: Int = 0,
    /** 0xAARRGGBB of the selected object (AC7): contrasts with the filament colour; the other objects are drawn semi-transparent while one is selected. */
    val selectionColor: Long = SelectionColor.BLUE,
    /** One-shot: the camera glides so [FocusRequest.objectId] sits in the free part of the viewport (see [insets]) whenever [FocusRequest.id] changes. */
    val focusRequest: FocusRequest? = null,
    /** One-shot: the object turns from [TransformAnimation.from] to its current transform (lay on face result) whenever [TransformAnimation.id] changes. */
    val transformAnimation: TransformAnimation? = null,
    /** One-shot: [SpawnAnimation.objectIds] grow and drop onto the bed one after another whenever [SpawnAnimation.id] changes (instances.md). */
    val spawnAnimation: SpawnAnimation? = null,
    /** One-shot: the objects with these ids that leave [objects] lift off the bed and shrink away whenever [SpawnAnimation.id] changes (delete). */
    val removeAnimation: SpawnAnimation? = null,
    /** One-shot counter: when it changes, the tower's next appearance spawns in / its next disappearance lifts and shrinks away (tower switch). */
    val towerToggle: Int = 0,
    /**
     * Convex hulls of the meshes of [objects] that are known, by `CanvasObject.meshPath` (mesh space). The host sends each one to the canvas
     * once ([HullSync]) so the selection footprint can follow rotate / scale animations; objects without a hull animate without it.
     */
    val hulls: Map<String, MeshHull> = emptyMap(),
    /** Empty plate (empty-plate.md AC4): a ghost cube bobs above the bed centre; still when the OS asks to reduce motion (the page reads it). */
    val ghostCube: Boolean = false,
    /** The editor is on screen (the host said so): the canvas fades in once this is true and its first scene is drawn. */
    val revealed: Boolean = true,
    /** Multi-color prime tower (AC15 to AC18) drawn on the plate; null = none (one slot, tower off, not estimated yet). */
    val tower: CanvasTower? = null,
    /** Multi-color AC29: colour the toolpaths by filament: 0xAARRGGBB per tool (0-based, as the G-code's `T<n>`); null = by feature. */
    val toolColors: List<Long>? = null,
    /** Paint workspace (painting AC4): the canvas shows only this object, like lay on face, and runs the brush; null = closed. */
    val paint: CanvasPaint? = null,
    /** Painting AC30: paint of the selected object on the plate (both modes at full strength); null = none. */
    val paintPreview: CanvasPaintPreview? = null,
    /** Color-painting AC14: the colour paint of every other painted object on the plate (each with its own render epoch); empty = none. */
    val paintPreviews: List<CanvasPaintPreview> = emptyList(),
    /**
     * Painted geometry from the engine, not yet confirmed by the canvas ([CanvasEvent.PaintApplied]); the hosts hand each render to the page
     * once ([PaintRenderSync]) and the scene never carries them. Ordered; may hold renders of several epochs.
     */
    val paintRenders: List<CanvasPaintRender> = emptyList(),
    /**
     * Colour paint (color-painting AC13, AC14): the slot colours (0xAARRGGBB, index 0 = slot 1) the painted geometry's states 1..N are drawn in; follows
     * slot colour changes at once. Empty while nothing is painted in colour (no object has colour paint, no workspace open). In the workspace the
     * canvas draws the active [CanvasPaint.mode]'s paint at full strength and the other modes' at 22 % (board 15).
     */
    val paintPalette: List<Long> = emptyList(),
    /** Resolved appearance, only for the floor grid beyond the bed (dark-mode spec AC13). */
    val dark: Boolean = false,
)

/**
 * The paint workspace of [objectId]. The brush runs in the engine (Orca's `TriangleSelector`): the canvas sends
 * [CanvasEvent.PaintStep]s and draws the geometry that comes back as [CanvasState.paintRenders] of this [epoch]. [ready] = false while the
 * engine session loads (the canvas isolates the object, paint tools wait).
 */
data class CanvasPaint(
    val objectId: String,
    val ready: Boolean,
    /** Renders with this epoch belong to this workspace (one per session / page restart). */
    val epoch: Int,
    val mode: PaintMode,
    val brush: PaintBrush,
    /**
     * The state a brush step paints: supports / seam 0..2 (as [brush]), colour 0 = erase, 1..24 = the slot (color-painting AC7). The canvas sends it
     * as `state` of every [CanvasEvent.PaintStep]; in Color it replaces [brush].
     */
    val brushState: Int = brush.state,
    val sizeMm: Int,
    /** AC35: the Fill tool: a tap without movement sends one fill step, a drag one per area it passes (AC38a). */
    val fill: Boolean = false,
    /** AC36: smart fill angle in degrees. */
    val fillAngleDeg: Int = 2,
    /** Pen mode (AC31): only the pen paints, fingers turn. */
    val penMode: Boolean,
    /** AC32: fingers paint again (true outside pen mode). */
    val fingerPaints: Boolean,
)

/** Paint of the selected object on the plate (painting AC30, both modes at full strength); its renders carry this [epoch]. */
data class CanvasPaintPreview(val objectId: String, val epoch: Int)

/**
 * Painted geometry of one engine call (render format in native/pocketknife/pocketknife.h), [data] base64. [meshOffset] is added to the
 * mesh index of every block (a plate preview renders one mesh per call). [answers] = the [CanvasEvent.PaintStep.seq] this render
 * answers (0 = none): the canvas sends its next step after it. [hit] false = the ray missed the model ([data] empty).
 */
data class CanvasPaintRender(
    val id: Int,
    val epoch: Int,
    val data: String,
    val meshOffset: Int = 0,
    val answers: Int = 0,
    val hit: Boolean = true,
    /** How far along the step's ray the hit was (mesh file units): the canvas sizes the brush circle with it. */
    val distance: Double = 0.0,
)

/**
 * The prime tower block: [x] / [y] = the anchor (min corner of the body) in bed coordinates, [outline] relative to it, [brim] mm around the
 * body on the bed, [height] mm, [colors] = bands bottom to top (0xAARRGGBB, the used slots), [error] = red outline (touches an object / off bed).
 */
data class CanvasTower(
    val x: Double,
    val y: Double,
    val outline: List<Pair<Double, Double>>,
    val brim: Double,
    val height: Double,
    val colors: List<Long>,
    val selected: Boolean = false,
    val error: Boolean = false,
    /** Rib wall (Orca `wipe_tower_wall_type` = rib): width of the two diagonal ribs over [outline], mm; null = plain walls. */
    val ribWidth: Double? = null,
    /** `wipe_tower_extra_rib_length`: how much longer than the diagonal the ribs are at the base (they shrink to the diagonal at the top), mm. */
    val ribExtra: Double = 0.0,
)

/** G-code thumbnails to render: objects only, transparent, one PNG per size; answered by [CanvasEvent.Thumbnails] with the same [id]. */
data class ThumbnailRequest(
    val id: Int,
    val sizes: List<ThumbnailSize>,
)

data class ThumbnailSize(
    val width: Int,
    val height: Int,
)

/** Camera focus on one object (arrange-objects AC7a): selected object centred in the viewport area not covered by the Arrange sheet. */
data class FocusRequest(
    /** The object to focus; null = the sheet closed: glide back to the plate framing (bed + models, [ViewportInsets.Edit]). */
    val objectId: String?,
    val id: Int,
    /** Sheet height change: only move if the object is hidden behind the sheet or off centre. */
    val onlyIfNeeded: Boolean = false,
    /** The object was scaled: recentre it, zoom out if it no longer fits, in a bit if it became small, else keep the distance. */
    val reframe: Boolean = false,
)

/** New copies / clones appear like a game spawn: each grows from nothing while dropping onto the bed, staggered in [objectIds] order. */
data class SpawnAnimation(
    val objectIds: List<String>,
    val id: Int,
)

/**
 * The canvas shows [objectId] moving from [from] to [to] (slerp about its bounding-box centre, settling onto the bed) over a few hundred
 * ms; Kotlin state already holds [to] (lay on face result, AC21a).
 */
data class TransformAnimation(
    val objectId: String,
    val from: Transform,
    val to: Transform,
    val id: Int,
    /** Lay on face turns slowly; scale steps are short so hold-to-repeat stays responsive. */
    val durationMs: Int = LAY_ON_FACE_MS,
    /** Spring easing for the position (supported by the canvas; unused since it was removed from move). */
    val spring: Boolean = false,
) {
    companion object {
        const val LAY_ON_FACE_MS = 550
        const val SCALE_MS = 220
        const val MOVE_MS = 220
        const val ROTATE_MS = 280
    }
}

/** Picks the selection colour (AC7): blue or purple, whichever is further from the filament colour in hue; neutral filaments get blue. */
object SelectionColor {
    const val BLUE = 0xFF3B82F6
    /** Purple instead of the accent orange (orange read as red, the error colour); more neutral. */
    const val PURPLE = 0xFF8B5CF6
    private const val BLUE_HUE = 217.0
    private const val PURPLE_HUE = 258.0

    fun forFilament(argb: Long): Long {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        if (max < 1e-9 || delta / max < 0.2) return BLUE
        val hue = when (max) {
            r -> 60 * (((g - b) / delta) % 6)
            g -> 60 * ((b - r) / delta + 2)
            else -> 60 * ((r - g) / delta + 4)
        }.let { if (it < 0) it + 360 else it }
        fun distance(other: Double) = kotlin.math.abs(hue - other).let { minOf(it, 360 - it) }
        return if (distance(BLUE_HUE) >= distance(PURPLE_HUE)) BLUE else PURPLE
    }
}

/** One object on the canvas: the mesh file is loaded once per path (copies share it) and placed with [transform] (bed coordinates, Orca Euler angles). */
data class CanvasObject(
    val id: String,
    /** Absolute STL path. */
    val meshPath: String,
    val transform: Transform,
    /** 0xAARRGGBB */
    val color: Long,
    /** Drawn in [CanvasState.selectionColor] (AC7). */
    val selected: Boolean = false,
    /** Red (AC5: outside the bed, overlapping or in an excluded area). */
    val error: Boolean = false,
    /** Convex footprint on the bed (bed coordinates), only for the selected object: drawn as the footprint ring and the base of a drag (AC7, AC13). */
    val footprint: List<Point2>? = null,
    /** Multi-part object with several slots (multi-color AC14): each part is drawn from its own mesh in its own colour; empty = the object is one mesh. */
    val parts: List<CanvasPart> = emptyList(),
    /** Has colour paint: while [selected] it keeps [color] (base + paint visible) with a dashed outline instead of the selection colour. */
    val colorPainted: Boolean = false,
)

/** One part of a [CanvasObject]: [meshPath] in object coordinates (same space as the object's mesh). */
data class CanvasPart(
    val meshPath: String,
    /** 0xAARRGGBB, the part's slot colour. */
    val color: Long,
    /** Dashed accent outline in [CanvasState.selectionColor]. */
    val outlined: Boolean = false,
    /** Drawn semi-transparent (not selected while something else is). */
    val dimmed: Boolean = false,
)

data class ViewportInsets(
    val top: Double,
    val bottom: Double,
    val left: Double,
    val right: Double,
) {
    companion object {
        /** Chips on top, Slice button / progress card at the bottom, nothing on the sides. */
        val Edit = ViewportInsets(top = 0.15, bottom = 0.2, left = 0.04, right = 0.04)

        /** + legend and preview card at the bottom, layer slider on the right. */
        val Preview = ViewportInsets(top = 0.15, bottom = 0.31, left = 0.02, right = 0.17)

        /** Expanded preview (tablet-layout AC14): no phone card, only the move slider + legend row at the bottom and the layer slider at the right edge. */
        val PreviewExpanded = ViewportInsets(top = 0.15, bottom = 0.2, left = 0.02, right = 0.15)

        /**
         * Arrange sheet open: chips on top, the sheet covers [bottom] of the viewport (measured by the UI, see EditorViewModel.onArrangeSheetCoverage).
         */
        fun arrange(bottom: Double) = ViewportInsets(top = 0.15, bottom = bottom, left = 0.04, right = 0.04)

        /** Lay on face: top bar + hint chip, bottom card. */
        val LayOnFace = ViewportInsets(top = 0.21, bottom = 0.25, left = 0.04, right = 0.04)

        /** Paint workspace on a phone: top bar + hint chip, the bottom panel (modes, brushes, size). */
        val Paint = ViewportInsets(top = 0.21, bottom = 0.34, left = 0.04, right = 0.1)
    }
}

enum class CameraView {
    Top, Front, Right, Back, Left, Bottom,

    /** Default 3/4 angle fitted to the model / toolpaths instead of the bed. Not in the views menu: debug driver only (`view:Hero`, store screenshots). */
    Hero,
}

data class CameraRequest(
    val view: CameraView,
    val id: Int,
)

/** Messages from the canvas page. */
sealed interface CanvasEvent {
    data object Ready : CanvasEvent

    /** Tap on empty canvas (not on an object). */
    data object Tap : CanvasEvent

    /** Tap on the prime tower. */
    data object TowerTapped : CanvasEvent

    /** A drag of the selected prime tower ended: [x] / [y] = its new anchor in bed coordinates (mm). */
    data class TowerMoved(val x: Double, val y: Double) : CanvasEvent

    /** Tap on an object (picking). */
    data class ObjectTapped(val id: String) : CanvasEvent

    /** A drag of the selected object ended: [x] / [y] = its new footprint centre in bed coordinates (mm). */
    data class ObjectMoved(
        val id: String,
        val x: Double,
        val y: Double,
    ) : CanvasEvent

    /** Lay on face: the coplanar region under the tap has the outward normal ([x], [y], [z]) in world coordinates. */
    data class FacePicked(
        val x: Double,
        val y: Double,
        val z: Double,
    ) : CanvasEvent

    /** Lay on face: the highlighted region was tapped again, or empty space was tapped. */
    data object FaceCleared : CanvasEvent

    data class ModelLoaded(val triangles: Int) : CanvasEvent

    /**
     * Paint workspace: one brush step (the canvas has at most one in flight). [seq] counts steps; the answer is a [CanvasPaintRender] with
     * `answers = seq`. Ray and camera are in the object's mesh file coordinates, [radiusMm] is the brush radius there. [first] = first step of a stroke.
     */
    data class PaintStep(
        val seq: Int,
        val mode: PaintMode,
        val state: Int,
        val radiusMm: Double,
        val first: Boolean,
        val origin: List<Double>,
        val dir: List<Double>,
        val camera: List<Double>,
        /** AC35: a smart fill at the hit (angle [angleDeg]) instead of a brush step; [radiusMm] is unused then. */
        val fill: Boolean = false,
        val angleDeg: Int = 0,
        /** When the page sent it (epoch ms, fractional): the first leg of the round trip breakdown. */
        val sent: Double = 0.0,
    ) : CanvasEvent

    /** The stroke finished: the view model snapshots the paint for the in-workspace Undo. */
    data object PaintStrokeEnd : CanvasEvent

    /** The stroke is taken back (AC12 stray dab, pointer cancel): the paint goes back to before the stroke. */
    data object PaintStrokeCancel : CanvasEvent

    /** The canvas applied every render up to [id]; the view model forgets them. */
    data class PaintApplied(val id: Int) : CanvasEvent

    /** A pen touched or hovered over the canvas (pointer type "pen"): pen mode (painting AC31). */
    data object PenDetected : CanvasEvent

    /** A mouse or trackpad was used on the canvas (mac spec AC11). */
    data object MouseDetected : CanvasEvent

    /** A right click at canvas point ([x], [y]) in CSS px (mac spec AC19); [objectId] = the model under it, null = none. */
    data class MenuRequested(val x: Double, val y: Double, val objectId: String? = null) : CanvasEvent

    /** Preview performance AC13: the browser took the canvas' WebGL context away (GPU watchdog, driver reset); nothing draws until restored. */
    data object GpuLost : CanvasEvent

    /** The WebGL context is back after [GpuLost]; the canvas re-uploads its scene by itself. */
    data object GpuRestored : CanvasEvent

    /**
     * [layerEnds] = move count at the end of each layer; [features] = feature types in drawing order; [alwaysMoves] = moves of the roles drawn
     * below a layer window too; [fullFrameMs] = timed frame with every move drawn, null = not measured (preview-performance AC2).
     */
    data class ToolpathsLoaded(
        val layerEnds: List<Int>,
        val features: List<Feature>,
        val alwaysMoves: Int = 0,
        val fullFrameMs: Double? = null,
        /** Print Z (mm) of each layer, same length as [layerEnds] (empty when the page sent none); layer items sit at these heights (AC30). */
        val layerZ: List<Double> = emptyList(),
        /** Tools (0-based) the paths print with, in order; more than one = a multi-color result (AC29). */
        val tools: List<Int> = emptyList(),
    ) : CanvasEvent

    data class Feature(
        val name: String,
        val color: Long,
    )

    data class Snapshot(val dataUrl: String) : CanvasEvent

    /** Answer to [ThumbnailRequest] [id]: PNG data URLs; empty when the plate has no objects to draw. */
    data class Thumbnails(
        val id: Int,
        val images: List<ThumbnailImage>,
    ) : CanvasEvent

    data class ThumbnailImage(
        val width: Int,
        val height: Int,
        val dataUrl: String,
    )

    data class Error(val message: String) : CanvasEvent
}

/**
 * True when [next] differs from [previous] only in what the selection decides (selected object,
 * selection colour, footprint of the selected object, outlined / dimmed parts) and in at least one of those. Everything else, including every
 * one-shot request, must be equal; otherwise the host sends the whole scene. A selection-only change goes out as the small [PlateScript.setSelection]
 * message (no mesh, toolpath or hull work on the page).
 */
fun isSelectionOnlyChange(previous: CanvasState, next: CanvasState): Boolean =
    previous != next && previous.withoutSelection() == next.withoutSelection()

private fun CanvasState.withoutSelection() = copy(
    selectionColor = 0,
    objects = objects.map { o ->
        o.copy(selected = false, footprint = null, parts = o.parts.map { it.copy(outlined = false, dimmed = false) })
    },
)

/**
 * Per-host bookkeeping of the hulls the canvas already has: [pending] returns the `pk.setHull` calls still missing for [CanvasState.hulls]
 * (each mesh once). [reset] when the page reloaded.
 */
class HullSync {
    private val sent = HashMap<String, MeshHull>()

    fun pending(state: CanvasState, fileUrl: (String) -> String): List<String> {
        val calls = ArrayList<String>()
        for ((path, hull) in state.hulls) {
            if (sent[path] === hull) continue
            sent[path] = hull
            calls += PlateScript.setHull(url = fileUrl(path), hull = hull)
        }
        return calls
    }

    fun reset() = sent.clear()
}

/**
 * Per-host bookkeeping of the paint renders the page already got: [pending] returns the `pk.paintApply` calls still missing for
 * [CanvasState.paintRenders] (each render once, in order). [reset] when the page reloaded (the view model sends a fresh epoch then).
 */
class PaintRenderSync {
    private var lastId = 0

    fun pending(state: CanvasState): List<String> {
        val calls = ArrayList<String>()
        for (render in state.paintRenders) {
            if (render.id <= lastId) continue
            lastId = render.id
            calls += PlateScript.paintApply(render)
        }
        return calls
    }

    fun reset() {
        lastId = 0
    }
}

/**
 * The fast path of the paint brush: brush steps skip the editor state. The WebView host hands a
 * `paintStep` message straight to [eventSink] (on whatever thread it arrives; no main thread hop) and runs the scripts the view model
 * pushes through [pageSink] (the host posts them to the main thread, the only hop left). Both are null when nobody listens; the view model
 * then falls back to the state path ([CanvasState.paintRenders]), which is what the tests exercise.
 */
object PaintFastPath {
    /** Set by the view model while a paint workspace is open: brush steps, stroke ends and cancels. */
    @kotlin.concurrent.Volatile
    var eventSink: ((CanvasEvent) -> Unit)? = null

    /** Set by the WebView host: runs a script in the page. */
    @kotlin.concurrent.Volatile
    var pageSink: ((String) -> Unit)? = null

    /** Host: a canvas message; true when it was a brush step that went to the view model. */
    fun offer(message: String): Boolean {
        if (!message.startsWith("paintStep|") && !message.startsWith("paintStrokeEnd") && !message.startsWith("paintStrokeCancel")) return false
        val sink = eventSink ?: return false
        sink(PlateScript.parseEvent(message) ?: return false)
        return true
    }
}

/**
 * Renders of brush steps waiting to be fetched by the page: the script that announces one carries only its id, the page fetches
 * `/paint/<id>` (served by the host's asset / scheme handler) as binary. A megabyte of base64 inside `evaluateJavascript` costs the page
 * more than 100 ms to receive and parse; a fetch of the same bytes costs a few. An entry is taken once; old ones are dropped.
 */
@OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)
object PaintBlobs {
    private val blobs = kotlin.concurrent.atomics.AtomicReference<Map<Int, ByteArray>>(emptyMap())
    private val ids = kotlin.concurrent.atomics.AtomicInt(0)

    fun put(bytes: ByteArray): Int {
        val id = ids.fetchAndAdd(1) + 1
        while (true) {
            val old = blobs.load()
            val next = (old + (id to bytes)).let { m -> if (m.size > MAX) m.filterKeys { it > id - MAX } else m }
            if (blobs.compareAndSet(old, next)) return id
        }
    }

    /** The bytes of [id], once; null when unknown or already taken. */
    fun take(id: Int): ByteArray? {
        while (true) {
            val old = blobs.load()
            val bytes = old[id] ?: return null
            if (blobs.compareAndSet(old, old - id)) return bytes
        }
    }

    private const val MAX = 16
}

/** JavaScript bridge to window.pk (web/src/main.js). Shared by the Android and iOS WebView hosts. */
object PlateScript {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class JsRect(val x: Double, val y: Double, val w: Double, val d: Double)

    @Serializable
    private data class JsBed(
        val width: Double,
        val depth: Double,
        val height: Double,
        val polygon: List<List<Double>>? = null,
        val excluded: List<JsRect> = emptyList(),
        val excludedHot: List<Int> = emptyList(),
    )

    @Serializable
    private data class JsScene(
        val bed: JsBed,
        val objects: List<JsObject>,
        val gcodeOpacity: Double,
        val gcode: String?,
        val visibleMoves: Int?,
        val focusFrom: Int?,
        val focusTo: Int?,
        val nozzle: Boolean,
        val windowFrom: Int? = null,
        val cameraView: String?,
        val cameraRequestId: Int?,
        val insets: JsInsets,
        val dragEnabled: Boolean,
        val layOnFace: String?,
        val resetViewRequestId: Int,
        val selectionColor: String,
        val focusObjectId: String? = null,
        val focusRequestId: Int? = null,
        val focusIfNeeded: Boolean = false,
        val focusReframe: Boolean = false,
        val animation: JsAnimation? = null,
        val spawn: JsSpawn? = null,
        val remove: JsSpawn? = null,
        val towerToggle: Int = 0,
        val ghost: Boolean = false,
        val revealed: Boolean = true,
        val tower: JsTower? = null,
        val toolColors: List<String>? = null,
        val paint: JsPaint? = null,
        val paintPreview: JsPaintPreview? = null,
        val paintPreviews: List<JsPaintPreview> = emptyList(),
        val paintPalette: List<String> = emptyList(),
        val dark: Boolean = false,
    )

    @Serializable
    private data class JsPaint(
        val objectId: String,
        val ready: Boolean,
        val epoch: Int,
        val mode: String,
        val brushState: Int,
        val sizeMm: Int,
        val fill: Boolean = false,
        // No default: values equal to a default are not encoded, and the canvas would fill at its own fallback (2 deg was sent as 30).
        val fillAngleDeg: Int,
        val penMode: Boolean,
        val fingerPaints: Boolean,
    )

    @Serializable
    private data class JsPaintPreview(val objectId: String, val epoch: Int)

    @Serializable
    private data class JsPaintRender(val id: Int, val epoch: Int, val data: String, val meshOffset: Int, val answers: Int, val hit: Boolean, val distance: Double)

    @Serializable
    private data class JsPaintStep(
        val seq: Int,
        val mode: String,
        val state: Int,
        val radius: Double,
        val first: Boolean,
        val origin: List<Double>,
        val dir: List<Double>,
        val camera: List<Double>,
        val fill: Boolean = false,
        val angle: Double = 0.0,
        val sent: Double = 0.0,
    )

    @Serializable
    private data class JsPaintApplied(val id: Int)

    @Serializable
    private data class JsSelection(val selectionColor: String, val objects: List<JsSelectedObject>)

    @Serializable
    private data class JsSelectedObject(val id: String, val selected: Boolean, val footprint: List<List<Double>>? = null, val parts: List<JsSelectedPart> = emptyList())

    @Serializable
    private data class JsSelectedPart(val outlined: Boolean, val dimmed: Boolean)

    @Serializable
    private data class JsTower(
        val x: Double,
        val y: Double,
        val outline: List<List<Double>>,
        val brim: Double,
        val height: Double,
        val colors: List<String>,
        val selected: Boolean,
        val error: Boolean,
        val ribWidth: Double? = null,
        val ribExtra: Double = 0.0,
    )

    @Serializable
    private data class JsTowerMoved(val x: Double, val y: Double)

    @Serializable
    private data class JsSpawn(val objectIds: List<String>, val id: Int)

    @Serializable
    private data class JsTransform(val position: List<Double>, val rotation: List<Double>, val scale: List<Double>)

    @Serializable
    private data class JsAnimation(val objectId: String, val id: Int, val from: JsTransform, val to: JsTransform, val durationMs: Int, val spring: Boolean)

    @Serializable
    private data class JsObject(
        val id: String,
        val mesh: String,
        val position: List<Double>,
        val rotation: List<Double>,
        val scale: List<Double>,
        val color: String,
        val selected: Boolean,
        val error: Boolean,
        val footprint: List<List<Double>>? = null,
        val parts: List<JsPart> = emptyList(),
        val colorPainted: Boolean = false,
    )

    @Serializable
    private data class JsPart(val mesh: String, val color: String, val outlined: Boolean, val dimmed: Boolean)

    @Serializable
    private data class JsInsets(val top: Double, val bottom: Double, val left: Double, val right: Double)

    @Serializable
    private data class JsModel(val triangles: Int = 0)

    @Serializable
    private data class JsRole(val name: String, val color: String)

    @Serializable
    private data class JsGcode(
        val layerEnds: List<Int> = emptyList(),
        val roles: List<JsRole> = emptyList(),
        val layerZ: List<Double> = emptyList(),
        val tools: List<Int> = emptyList(),
        val alwaysMoves: Int = 0,
        val fullFrameMs: Double? = null,
    )

    @Serializable
    private data class JsMenu(val x: Double, val y: Double, val id: String? = null)

    @Serializable
    private data class JsObjectTap(val id: String)

    @Serializable
    private data class JsObjectMoved(val id: String, val x: Double, val y: Double)

    @Serializable
    private data class JsFace(val x: Double, val y: Double, val z: Double)

    @Serializable
    private data class JsSnapshot(val dataUrl: String = "")

    @Serializable
    private data class JsThumbnail(val width: Int = 0, val height: Int = 0, val dataUrl: String = "")

    @Serializable
    private data class JsThumbnails(val id: Int = 0, val images: List<JsThumbnail> = emptyList())

    @Serializable
    private data class JsError(val message: String = "")

    /** [fileUrl] maps an absolute path to a URL the page can fetch (platform specific scheme/host). */
    fun setScene(state: CanvasState, fileUrl: (String) -> String): String {
        val scene = JsScene(
            dark = state.dark,
            bed = JsBed(
                width = state.bed.width,
                depth = state.bed.depth,
                height = state.bed.height,
                polygon = state.bed.polygon.takeIf { it.size >= 3 }?.map { listOf(it.first, it.second) },
                excluded = state.bed.excluded.map { JsRect(x = it.x, y = it.y, w = it.w, d = it.d) },
                excludedHot = state.highlightedExcluded,
            ),
            objects = state.objects.map {
                JsObject(
                    id = it.id,
                    mesh = fileUrl(it.meshPath),
                    position = it.transform.position,
                    rotation = it.transform.rotation,
                    scale = it.transform.scale,
                    color = "#" + (it.color and 0xFFFFFF).toString(16).padStart(6, '0'),
                    selected = it.selected,
                    error = it.error,
                    footprint = it.footprint?.map { p -> listOf(p.first, p.second) },
                    parts = it.parts.map { p ->
                        JsPart(
                            mesh = fileUrl(p.meshPath),
                            color = "#" + (p.color and 0xFFFFFF).toString(16).padStart(6, '0'),
                            outlined = p.outlined,
                            dimmed = p.dimmed,
                        )
                    },
                    colorPainted = it.colorPainted,
                )
            },
            paint = state.paint?.let { p ->
                JsPaint(
                    objectId = p.objectId,
                    ready = p.ready,
                    epoch = p.epoch,
                    mode = p.mode.jsName,
                    brushState = p.brushState,
                    sizeMm = p.sizeMm,
                    fill = p.fill,
                    fillAngleDeg = p.fillAngleDeg,
                    penMode = p.penMode,
                    fingerPaints = p.fingerPaints,
                )
            },
            paintPreview = state.paintPreview?.let { pv -> JsPaintPreview(objectId = pv.objectId, epoch = pv.epoch) },
            paintPreviews = state.paintPreviews.map { pv -> JsPaintPreview(objectId = pv.objectId, epoch = pv.epoch) },
            paintPalette = state.paintPalette.map { "#" + (it and 0xFFFFFF).toString(16).padStart(6, '0') },
            gcodeOpacity = if (state.gcodeDimmed) STALE_OPACITY else 1.0,
            gcode = state.gcodePath?.let(fileUrl),
            visibleMoves = state.visibleMoves,
            focusFrom = state.focusFrom,
            focusTo = state.focusTo,
            nozzle = state.nozzle,
            windowFrom = state.windowFrom,
            cameraView = state.cameraRequest?.view?.name?.lowercase(),
            cameraRequestId = state.cameraRequest?.id,
            insets = JsInsets(top = state.insets.top, bottom = state.insets.bottom, left = state.insets.left, right = state.insets.right),
            dragEnabled = state.dragEnabled,
            layOnFace = state.layOnFaceObjectId,
            resetViewRequestId = state.resetViewRequest,
            selectionColor = "#" + (state.selectionColor and 0xFFFFFF).toString(16).padStart(6, '0'),
            focusObjectId = state.focusRequest?.objectId,
            focusRequestId = state.focusRequest?.id,
            focusIfNeeded = state.focusRequest?.onlyIfNeeded == true,
            focusReframe = state.focusRequest?.reframe == true,
            ghost = state.ghostCube,
            revealed = state.revealed,
            toolColors = state.toolColors?.map { "#" + (it and 0xFFFFFF).toString(16).padStart(6, '0') },
            tower = state.tower?.let { t ->
                JsTower(
                    x = t.x,
                    y = t.y,
                    outline = t.outline.map { listOf(it.first, it.second) },
                    brim = t.brim,
                    height = t.height,
                    colors = t.colors.map { "#" + (it and 0xFFFFFF).toString(16).padStart(6, '0') },
                    selected = t.selected,
                    error = t.error,
                    ribWidth = t.ribWidth,
                    ribExtra = t.ribExtra,
                )
            },
            spawn = state.spawnAnimation?.let { JsSpawn(objectIds = it.objectIds, id = it.id) },
            remove = state.removeAnimation?.let { JsSpawn(objectIds = it.objectIds, id = it.id) },
            towerToggle = state.towerToggle,
            animation = state.transformAnimation?.let {
                JsAnimation(
                    objectId = it.objectId,
                    id = it.id,
                    from = JsTransform(position = it.from.position, rotation = it.from.rotation, scale = it.from.scale),
                    to = JsTransform(position = it.to.position, rotation = it.to.rotation, scale = it.to.scale),
                    durationMs = it.durationMs,
                    spring = it.spring,
                )
            },
        )
        return "pk.setScene(${json.encodeToString(JsScene.serializer(), scene)})"
    }

    /** `pk.setSelection(...)`: only what [isSelectionOnlyChange] allows to differ. */
    fun setSelection(state: CanvasState): String {
        val selection = JsSelection(
            selectionColor = "#" + (state.selectionColor and 0xFFFFFF).toString(16).padStart(6, '0'),
            objects = state.objects.map { o ->
                JsSelectedObject(
                    id = o.id,
                    selected = o.selected,
                    footprint = o.footprint?.map { p -> listOf(p.first, p.second) },
                    parts = o.parts.map { JsSelectedPart(outlined = it.outlined, dimmed = it.dimmed) },
                )
            },
        )
        return "pk.setSelection(${json.encodeToString(JsSelection.serializer(), selection)})"
    }

    /**
     * `pk.paintStepApply(...)`: the render of one brush step on the fast path (no id, no ack); [blob] = [PaintBlobs] id the page fetches (0 = a miss, no geometry). [received] / [out] are Kotlin clock stamps (epoch ms)
     * and [engineMs] the engine time, for the round trip breakdown the page logs.
     */
    fun paintStepApply(epoch: Int, answers: Int, hit: Boolean, distance: Double, received: Double, engineMs: Double, out: Double, blob: Int, meshOffset: Int = 0): String =
        "pk.paintStepApply($epoch,$answers,$hit,$distance,$received,$engineMs,$out,$blob,$meshOffset)"

    /** `pk.paintApply({...})`: one engine render for the paint workspace or the plate preview. */
    fun paintApply(render: CanvasPaintRender): String =
        "pk.paintApply(${json.encodeToString(JsPaintRender.serializer(), JsPaintRender(id = render.id, epoch = render.epoch, data = render.data, meshOffset = render.meshOffset, answers = render.answers, hit = render.hit, distance = render.distance))})"

    /** `pk.setHull(url, [x y z, ...])`: the mesh at [url] has this convex hull (mesh space); the canvas caches it. */
    fun setHull(url: String, hull: MeshHull): String {
        val v = hull.vertices
        val out = StringBuilder(v.size * 9 + 64)
        out.append("pk.setHull(\"").append(url).append("\",[")
        for (i in v.indices) {
            if (i > 0) out.append(',')
            out.append(v[i].toFloat())
        }
        return out.append("])").toString()
    }

    /** Toolpath opacity of a stale result (printers AC24). */
    const val STALE_OPACITY = 0.35

    const val SNAPSHOT = "pk.snapshot()"

    /** Mac spec AC3: a mouse wheel step the host received instead of the page; [deltaY] as in a wheel event, canvas point in CSS px. */
    fun wheeled(deltaY: Double, x: Double, y: Double): String = "window.pk && pk.hostWheel($deltaY,$x,$y)"

    /** Mac spec AC3: a trackpad scroll step of ([dx], [dy]) CSS px with the pointer at ([x], [y]): the view moves with the fingers. */
    fun panned(dx: Double, dy: Double, x: Double, y: Double): String = "window.pk && pk.hostPan($dx,$dy,$x,$y)"

    /** Mac spec AC3: a step of a trackpad pinch the host received; [factor] since the last step, > 1 = closer. */
    fun pinched(factor: Double, x: Double, y: Double): String = "window.pk && pk.hostPinch($factor,$x,$y)"

    /** Frees the canvas GPU memory and loses the WebGL context on purpose; run right before the WebView is destroyed (crash
     *  POCKETKNIFE-ANDROID-4: Adreno driver crash when a new context is set up while the old one still holds the toolpaths). */
    const val TEARDOWN = "window.pk && pk.teardown()"

    /** `pk.thumbnails(id, [[w, h], ...])`: renders the G-code thumbnails of [request]. */
    fun thumbnails(request: ThumbnailRequest): String =
        "pk.thumbnails(${request.id},[${request.sizes.joinToString(",") { "[${it.width},${it.height}]" }}])"

    fun parseEvent(message: String): CanvasEvent? {
        val type = message.substringBefore('|')
        val payload = message.substringAfter('|', missingDelimiterValue = "")
        return try {
            when (type) {
                "ready" -> CanvasEvent.Ready
                "tap" -> CanvasEvent.Tap
                "objectTap" -> CanvasEvent.ObjectTapped(id = json.decodeFromString(JsObjectTap.serializer(), payload).id)
                "towerTap" -> CanvasEvent.TowerTapped
                "towerMoved" -> json.decodeFromString(JsTowerMoved.serializer(), payload).let { CanvasEvent.TowerMoved(x = it.x, y = it.y) }
                "objectMoved" -> json.decodeFromString(JsObjectMoved.serializer(), payload).let { CanvasEvent.ObjectMoved(id = it.id, x = it.x, y = it.y) }
                "facePicked" -> json.decodeFromString(JsFace.serializer(), payload).let { CanvasEvent.FacePicked(x = it.x, y = it.y, z = it.z) }
                "faceCleared" -> CanvasEvent.FaceCleared
                "penDetected" -> CanvasEvent.PenDetected
                "mouseDetected" -> CanvasEvent.MouseDetected
                "menu" -> json.decodeFromString(JsMenu.serializer(), payload).let { CanvasEvent.MenuRequested(x = it.x, y = it.y, objectId = it.id) }
                "paintStep" -> json.decodeFromString(JsPaintStep.serializer(), payload).let { step ->
                    CanvasEvent.PaintStep(
                        seq = step.seq,
                        mode = when (step.mode) {
                            "seam" -> PaintMode.Seam
                            "color" -> PaintMode.Color
                            else -> PaintMode.Supports
                        },
                        state = step.state,
                        radiusMm = step.radius,
                        first = step.first,
                        origin = step.origin,
                        dir = step.dir,
                        camera = step.camera,
                        fill = step.fill,
                        angleDeg = step.angle.toInt(),
                        sent = step.sent,
                    )
                }
                "paintStrokeEnd" -> CanvasEvent.PaintStrokeEnd
                "paintStrokeCancel" -> CanvasEvent.PaintStrokeCancel
                "paintApplied" -> CanvasEvent.PaintApplied(id = json.decodeFromString(JsPaintApplied.serializer(), payload).id)
                "contextLost" -> CanvasEvent.GpuLost
                "contextRestored" -> CanvasEvent.GpuRestored
                "model" -> CanvasEvent.ModelLoaded(triangles = json.decodeFromString(JsModel.serializer(), payload).triangles)
                "gcode" -> json.decodeFromString(JsGcode.serializer(), payload).let { gcode ->
                    CanvasEvent.ToolpathsLoaded(
                        layerEnds = gcode.layerEnds,
                        alwaysMoves = gcode.alwaysMoves,
                        fullFrameMs = gcode.fullFrameMs,
                        layerZ = gcode.layerZ,
                        tools = gcode.tools,
                        features = gcode.roles.map { CanvasEvent.Feature(name = it.name, color = parseColor(it.color)) },
                    )
                }
                "thumbnails" -> json.decodeFromString(JsThumbnails.serializer(), payload).let { t ->
                    CanvasEvent.Thumbnails(id = t.id, images = t.images.map { CanvasEvent.ThumbnailImage(width = it.width, height = it.height, dataUrl = it.dataUrl) })
                }
                "snapshot" -> CanvasEvent.Snapshot(dataUrl = json.decodeFromString(JsSnapshot.serializer(), payload).dataUrl)
                "error" -> CanvasEvent.Error(message = json.decodeFromString(JsError.serializer(), payload).message)
                else -> null
            }
        } catch (e: Exception) {
            CanvasEvent.Error(message = "Bad canvas message '$type': ${e.message}")
        }
    }

    private val PaintMode.jsName: String
        get() = when (this) {
            PaintMode.Seam -> "seam"
            PaintMode.Color -> "color"
            PaintMode.Supports -> "supports"
        }

    private fun parseColor(hex: String): Long = 0xFF000000 or (hex.removePrefix("#").toLongOrNull(16) ?: 0xE6B3B3)
}
