package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.feature.project.ProjectObject

/**
 * Clone groups (instances.md AC17): objects with the same [ProjectObject.cloneGroup]. A group with one member is an independent model
 * (AC13): the id is never cleaned up, so an undo that brings a clone back finds its group again.
 */
object CloneGroups {

    /** The members of [obj]'s group in plate order; just [obj] for an independent model. */
    fun members(objects: List<ProjectObject>, obj: ProjectObject): List<ProjectObject> {
        val group = obj.cloneGroup ?: return listOf(obj)
        return objects.filter { it.cloneGroup == group }.ifEmpty { listOf(obj) }
    }

    /** True when [obj] has at least one other clone on the plate. */
    fun isClone(objects: List<ProjectObject>, obj: ProjectObject): Boolean = members(objects, obj).size > 1

    /** Key that identifies a group on the plate: the group id when it has ≥ 2 members, else the object id. */
    fun key(objects: List<ProjectObject>, obj: ProjectObject): String =
        if (isClone(objects, obj)) "g:${obj.cloneGroup}" else "o:${obj.id}"

    /** Groups in plate order (first member decides the position); each list is in plate order. */
    fun groups(objects: List<ProjectObject>): List<List<ProjectObject>> {
        val byKey = LinkedHashMap<String, MutableList<ProjectObject>>()
        val counts = objects.mapNotNull { it.cloneGroup }.groupingBy { it }.eachCount()
        for (o in objects) {
            val k = o.cloneGroup?.takeIf { (counts[it] ?: 0) > 1 }?.let { "g:$it" } ?: "o:${o.id}"
            byKey.getOrPut(k) { mutableListOf() } += o
        }
        return byKey.values.toList()
    }

    /** [count] new clones of [source] (ids from [newId]), same transform; the caller places them. */
    fun clones(source: ProjectObject, group: String, count: Int, newId: () -> String): List<ProjectObject> =
        (1..count).map { source.copy(id = newId(), cloneGroup = group) }

    /**
     * The settings every member of [source]'s group shares, copied from [source] onto the others (AC14: a settings edit on one clone
     * changes them all).
     */
    fun syncShared(objects: List<ProjectObject>, source: ProjectObject): List<ProjectObject> {
        val group = source.cloneGroup ?: return objects
        return objects.map {
            if (it.cloneGroup == group && it.id != source.id) {
                it.copy(
                    name = source.name,
                    meshFile = source.meshFile,
                    overrides = source.overrides,
                    filamentSlot = source.filamentSlot,
                    parts = source.parts,
                    // Painting AC22: linked copies share paint.
                    supportPaint = source.supportPaint,
                    seamPaint = source.seamPaint,
                    colorPaint = source.colorPaint,
                )
            } else {
                it
            }
        }
    }

    /**
     * Next free "<base> (N).<ext>" name (AC4, AC11): "3DBenchy.stl" → "3DBenchy (2).stl", "3DBenchy (3).stl" … A name that already ends
     * in " (N)" counts on from its base. Names without extension get no extension.
     */
    fun nextName(name: String, taken: Set<String>): String {
        val dot = name.lastIndexOf('.').takeIf { it > 0 && name.length - it <= 5 && !name.substring(it + 1).contains(' ') }
        val stem = if (dot != null) name.substring(0, dot) else name
        val ext = if (dot != null) name.substring(dot) else ""
        val base = SUFFIX.find(stem)?.let { stem.substring(0, it.range.first) } ?: stem
        return generateSequence(2) { it + 1 }.map { "$base ($it)$ext" }.first { it !in taken }
    }

    private val SUFFIX = Regex(""" \(\d+\)$""")
}
