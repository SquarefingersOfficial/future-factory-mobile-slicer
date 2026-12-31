package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.ProjectPlate

/**
 * One reversible change (AC26, multi-plate AC26): the objects of plate [plateId] as they were before it, and the object it affects
 * (selected after the undo). A plate add / delete sets [plates] = all plates before the change (and [currentPlateId] = the plate shown then);
 * the undo restores them instead.
 */
class UndoEntry(
    var before: List<ProjectObject>,
    val affectedId: String?,
    val mergeKey: String?,
    var lastAtMs: Long,
    val plateId: String? = null,
    var plates: List<ProjectPlate>? = null,
    val currentPlateId: String? = null,
    /** Cut / paste: the project clipboard as it was before the change (restored with the objects, multi-plate AC17 / AC19). */
    val clipboard: List<ProjectObject>? = null,
)

/**
 * Plate snapshots for the Undo tool (AC26): 50 steps, no redo, lives in memory for the open project. A change with a [mergeKey]
 * (a nudge run) merges into the previous entry when the same key was pushed less than [MERGE_WINDOW_MS] ago.
 */
class UndoStack(private val limit: Int = 50) {
    private val entries = ArrayList<UndoEntry>()

    val isEmpty: Boolean get() = entries.isEmpty()

    val size: Int get() = entries.size

    fun push(
        before: List<ProjectObject>,
        affectedId: String?,
        mergeKey: String?,
        nowMs: Long,
        plateId: String? = null,
        plates: List<ProjectPlate>? = null,
        currentPlateId: String? = null,
        clipboard: List<ProjectObject>? = null,
    ) {
        val top = entries.lastOrNull()
        if (mergeKey != null && top != null && top.mergeKey == mergeKey && top.plateId == plateId && nowMs - top.lastAtMs < MERGE_WINDOW_MS) {
            top.lastAtMs = nowMs
            return
        }
        entries += UndoEntry(before = before, affectedId = affectedId, mergeKey = mergeKey, lastAtMs = nowMs, plateId = plateId, plates = plates, currentPlateId = currentPlateId, clipboard = clipboard)
        while (entries.size > limit) entries.removeAt(0)
    }

    fun peek(): UndoEntry? = entries.lastOrNull()

    fun pop(): UndoEntry? = if (entries.isEmpty()) null else entries.removeAt(entries.size - 1)

    fun clear() = entries.clear()

    /**
     * A deleted object came back through the delete toast: puts it into the snapshots of every step taken after the delete
     * ([deleteEntry]; all steps when it is gone), so a later Undo does not remove it again.
     */
    fun reinsert(deleteEntry: UndoEntry?, obj: ProjectObject, index: Int, plateId: String? = null) {
        val from = if (deleteEntry == null) 0 else entries.indexOf(deleteEntry).let { if (it < 0) 0 else it + 1 }
        for (i in from until entries.size) {
            val e = entries[i]
            if (e.plates != null || e.plateId != plateId) continue
            if (e.before.none { it.id == obj.id }) {
                e.before = e.before.toMutableList().also { it.add(index.coerceIn(0, it.size), obj) }
            }
        }
    }

    /** A plate was renamed: older plate snapshots take the new name (rename is not an undo step). */
    fun renamePlate(plateId: String, name: String) {
        for (e in entries) {
            val plates = e.plates ?: continue
            e.plates = plates.map { if (it.id == plateId) it.copy(name = name) else it }
        }
    }

    /** A plate was locked / unlocked: older plate snapshots follow (lock is not an undo step). */
    fun lockPlate(plateId: String, locked: Boolean) {
        for (e in entries) {
            val plates = e.plates ?: continue
            e.plates = plates.map { if (it.id == plateId) it.copy(locked = locked) else it }
        }
    }

    /** A deleted plate came back through the delete toast: it joins the plate snapshots of the steps taken after the delete. */
    fun reinsertPlate(deleteEntry: UndoEntry?, plate: ProjectPlate, index: Int) {
        val from = if (deleteEntry == null) 0 else entries.indexOf(deleteEntry).let { if (it < 0) 0 else it + 1 }
        for (i in from until entries.size) {
            val e = entries[i]
            val plates = e.plates ?: continue
            if (plates.none { it.id == plate.id }) e.plates = plates.toMutableList().also { it.add(index.coerceIn(0, it.size), plate) }
        }
    }

    /** Paint files (project-relative paths) that undo steps still refer to; they must not be deleted while the editor is open (AC21). */
    fun referencedPaintFiles(): Set<String> = entries.flatMap { e ->
        (e.before + e.plates.orEmpty().flatMap { it.objects } + e.clipboard.orEmpty()).flatMap { it.paintFiles }
    }.toSet()

    /** Mesh files (merged meshes and part meshes) that undo steps still refer to; clones share files, so this is a set. */
    fun referencedMeshes(): Set<String> = entries.flatMap { e ->
        (e.before + e.plates.orEmpty().flatMap { it.objects } + e.clipboard.orEmpty()).flatMap { o -> listOf(o.meshFile) + o.parts.map { it.meshFile } }
    }.toSet()

    companion object {
        const val MERGE_WINDOW_MS = 1000L
    }
}
