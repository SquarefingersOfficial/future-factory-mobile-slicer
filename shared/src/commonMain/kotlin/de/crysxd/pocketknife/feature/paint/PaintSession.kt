package de.crysxd.pocketknife.feature.paint

import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.NativeBridge
import de.crysxd.pocketknife.engine.PaintCall
import de.crysxd.pocketknife.engine.PaintRemapFile
import io.github.aakira.napier.Napier
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One mesh of the object being painted: the mesh file as for slicing, whether it is a part, and the paint files at entry (absolute paths). */
data class PaintMeshSpec(val meshPath: String, val part: Boolean, val supportPath: String?, val seamPath: String?, val colorPath: String? = null)

/** What the engine made of a [PaintMeshSpec]: its triangle count and which paint files it dropped because they do not belong to the mesh (AC25). */
data class PaintMeshInfo(val triangles: Int, val supportDropped: Boolean, val seamDropped: Boolean, val colorDropped: Boolean = false)

/** The paint of an object when its session ended: the `PKP2` / `PKP3` bytes per mesh and mode (empty = no paint), [changed] against the entry state. */
class PaintSnapshot(val objectId: String, val bytes: List<List<ByteArray>>, val changed: Boolean)

/** One step of the in-workspace Undo (AC16, AC17): per mesh and mode the paint before it. */
private class PaintStep(val parts: List<PaintStepPart>, val clearedMode: PaintMode?)

private class PaintStepPart(val mesh: Int, val mode: PaintMode, val before: ByteArray)

/** Engine failure of a paint call ([code] is a PK_* code, [PaintCall.CODE_PAINT_MISMATCH] among them). */
class PaintEngineException(val code: Int, message: String) : Exception(message)

/**
 * The paint of the object being edited in the workspace: an engine paint session (Orca's `TriangleSelector`,
 * the only code that splits triangles) plus the stroke undo list as `PKP2` snapshots. The canvas sends brush steps ([step]) and draws
 * what the engine returns. Nothing is written to disk until Done (the caller writes [snapshot]).
 *
 * Not thread safe and blocking: the view model runs every call under one lock on an IO dispatcher.
 */
class PaintSession private constructor(
    private val bridge: NativeBridge,
    private val handle: Long,
    val objectId: String,
    private val initial: List<List<ByteArray>>,
) {
    /** The paint as of the last finished step (undo list and Done read this, not the engine's live selectors). */
    private val current: List<MutableList<ByteArray>> = initial.map { it.toMutableList() }
    private val steps = ArrayList<PaintStep>()
    private var closed = false

    val meshCount: Int get() = current.size

    /** Some mesh has paint of [state] (1 enforcer, 2 blocker) in [mode]: the legend, Clear and the support warning read this. */
    fun hasState(mode: PaintMode, state: Int): Boolean = current.any { PaintFile.header(it[mode.ordinal])?.has(state) == true }

    fun hasPaint(mode: PaintMode): Boolean = current.any { it[mode.ordinal].isNotEmpty() }

    val hasAnyPaint: Boolean get() = PaintMode.entries.any(::hasPaint)

    /** Colour paint: the painted slots (1..24) of all meshes as a mask, bit n = slot n (color-painting AC15, AC16, AC3: part tag, legend). */
    fun colorMask(): Int = current.fold(0) { mask, mesh -> mask or (PaintFile.header(mesh[PaintMode.Color.ordinal])?.usedMask ?: 0) } and COLOR_SLOTS_MASK

    /** AC16: at least one stroke or clear can be taken back. */
    val canUndo: Boolean get() = steps.isNotEmpty()

    /** True when the paint differs from the entry state (what Done would store differently). */
    val changed: Boolean get() = current.indices.any { m -> PaintMode.entries.any { !current[m][it.ordinal].contentEquals(initial[m][it.ordinal]) } }

    /** The step [undo] would take back was a Clear of [mode] (the toast Undo of AC17 applies only then). */
    fun lastStepClearedMode(): PaintMode? = steps.lastOrNull()?.clearedMode

    /** One brush step. [PaintCall.bytes] is the changed geometry, [PaintCall.hit] false when the ray missed the model. */
    fun step(stepJson: String): PaintCall = check(bridge.paintStep(handle, stepJson))

    /**
     * A finished stroke in [mode]: reads the paint back from the engine and, when it differs from before the stroke, records one undo step
     * (several meshes of a multi-part object are one step). False when nothing changed.
     */
    fun endStroke(mode: PaintMode): Boolean {
        val parts = ArrayList<PaintStepPart>()
        for (mesh in current.indices) {
            val now = check(bridge.paintGet(handle, mesh, mode.engineMode)).bytes
            if (now.contentEquals(current[mesh][mode.ordinal])) continue
            parts += PaintStepPart(mesh = mesh, mode = mode, before = current[mesh][mode.ordinal])
            current[mesh][mode.ordinal] = now
        }
        if (parts.isEmpty()) return false
        steps += PaintStep(parts = parts, clearedMode = null)
        return true
    }

    /**
     * The canvas took a stroke back (AC12 stray dab, pointer cancel): the engine goes back to the paint of before the stroke. The canvas
     * restores its own geometry, so the engine's render of the restore is not used; returns it only for tests.
     */
    fun revertStroke(mode: PaintMode): List<ByteArray> = current.indices.map { mesh ->
        check(bridge.paintSet(handle, mesh, mode.engineMode, current[mesh][mode.ordinal])).bytes
    }

    /** AC17: removes all paint of [mode]; null when there was none, else the render of the cleared mode. The step belongs to Undo as well. */
    fun clear(mode: PaintMode): ByteArray? {
        if (!hasPaint(mode)) return null
        val call = check(bridge.paintClear(handle, mode.engineMode))
        val parts = current.indices.filter { current[it][mode.ordinal].isNotEmpty() }.map { PaintStepPart(mesh = it, mode = mode, before = current[it][mode.ordinal]) }
        for (mesh in current.indices) current[mesh][mode.ordinal] = ByteArray(0)
        steps += PaintStep(parts = parts, clearedMode = mode)
        return call.bytes
    }

    /**
     * Colour paint states move by [map] (25 entries, index = old state; engine `pk_paint_remap`): the Undo of a slot added in the workspace (color-painting
     * AC9) sends that slot back to the part's (0). Works over files in [scratch] (a folder the caller owns, emptied afterwards). One undo step; returns the
     * renders that show the new paint (one per changed mesh), null when nothing changed.
     */
    fun remapColor(map: List<Int>, scratch: String): List<ByteArray>? {
        val meshes = current.indices.filter { current[it][PaintMode.Color.ordinal].isNotEmpty() }
        if (meshes.isEmpty()) return null
        Files.mkdirs(scratch)
        try {
            val files = meshes.map { PaintRemapFile(input = "$scratch/in-$it.pkp", output = "$scratch/out-$it.pkp") }
            meshes.forEachIndexed { i, mesh -> Files.writeBytes(files[i].input, current[mesh][PaintMode.Color.ordinal]) }
            val results = bridge.paintRemap(map = map, files = files)
            val parts = ArrayList<PaintStepPart>()
            val renders = ArrayList<ByteArray>()
            meshes.forEachIndexed { i, mesh ->
                val now = if (results[i].empty) ByteArray(0) else Files.readBytes(files[i].output)
                if (now.contentEquals(current[mesh][PaintMode.Color.ordinal])) return@forEachIndexed
                parts += PaintStepPart(mesh = mesh, mode = PaintMode.Color, before = current[mesh][PaintMode.Color.ordinal])
                current[mesh][PaintMode.Color.ordinal] = now
                renders += check(bridge.paintSet(handle, mesh, PaintMode.Color.engineMode, now)).bytes
            }
            if (parts.isEmpty()) return null
            steps += PaintStep(parts = parts, clearedMode = null)
            return renders
        } finally {
            Files.deleteRecursively(scratch)
        }
    }

    /** AC16: takes the last step back; returns the renders that show the restored paint, null when there is nothing to undo. */
    fun undo(): List<ByteArray>? {
        val step = steps.removeLastOrNull() ?: return null
        return step.parts.map { part ->
            current[part.mesh][part.mode.ordinal] = part.before
            check(bridge.paintSet(handle, part.mesh, part.mode.engineMode, part.before)).bytes
        }
    }

    /** All painted geometry of the session (a fresh canvas page, AC5 on open). */
    fun renderAll(): ByteArray = check(bridge.paintRender(handle)).bytes

    /** Ends the session: frees the engine and returns the paint ([snapshot] stays valid). */
    fun finish(): PaintSnapshot {
        val result = snapshot()
        close()
        return result
    }

    fun snapshot(): PaintSnapshot = PaintSnapshot(objectId = objectId, bytes = current.map { it.toList() }, changed = changed)

    fun close() {
        if (closed) return
        closed = true
        bridge.paintClose(handle)
    }

    private fun check(call: PaintCall): PaintCall {
        if (!call.ok) throw PaintEngineException(code = call.code, message = call.error ?: "paint failed")
        return call
    }

    companion object {
        private const val TAG = "PaintSession"

        /** Colour paint states: filament slots 1..24. */
        const val COLOR_STATES = 24

        /** Bits 1..24 of a `PKP3` used-state mask. */
        const val COLOR_SLOTS_MASK = 0x1FFFFFE
        private val json = Json { ignoreUnknownKeys = true }

        @Serializable
        private data class SpecMesh(val mesh: String, val part: Boolean, val support: String? = null, val seam: String? = null, val color: String? = null)

        @Serializable
        private data class Spec(val meshes: List<SpecMesh>)

        @Serializable
        private data class InfoMesh(val triangles: Int, val supportDropped: Boolean = false, val seamDropped: Boolean = false, val colorDropped: Boolean = false)

        @Serializable
        private data class Info(val meshes: List<InfoMesh>)

        /**
         * Opens an engine session for [objectId]'s [meshes] (blocking: reads and indexes the meshes). Returns the session and what the engine
         * made of each mesh, or throws [PaintEngineException] (a mesh that can not be read: AC5 failure).
         */
        fun open(bridge: NativeBridge, objectId: String, meshes: List<PaintMeshSpec>): Pair<PaintSession, List<PaintMeshInfo>> {
            val spec = json.encodeToString(Spec(meshes.map { SpecMesh(mesh = it.meshPath, part = it.part, support = it.supportPath, seam = it.seamPath, color = it.colorPath) }))
            val call = bridge.paintOpen(spec)
            if (!call.ok) throw PaintEngineException(code = call.code, message = call.error ?: "paint open failed")
            val info = json.decodeFromString<Info>(call.bytes.decodeToString()).meshes.map {
                PaintMeshInfo(triangles = it.triangles, supportDropped = it.supportDropped, seamDropped = it.seamDropped, colorDropped = it.colorDropped)
            }
            return try {
                // The entry paint as the engine writes it (what Done compares against and Undo goes back to).
                val initial = meshes.indices.map { mesh ->
                    PaintMode.entries.map { mode -> bridge.paintGet(call.handle, mesh, mode.engineMode).takeIf { it.ok }?.bytes ?: ByteArray(0) }
                }
                PaintSession(bridge = bridge, handle = call.handle, objectId = objectId, initial = initial) to info
            } catch (e: Exception) {
                Napier.w(tag = TAG, message = "Paint session setup failed", throwable = e)
                bridge.paintClose(call.handle)
                throw e
            }
        }
    }
}
