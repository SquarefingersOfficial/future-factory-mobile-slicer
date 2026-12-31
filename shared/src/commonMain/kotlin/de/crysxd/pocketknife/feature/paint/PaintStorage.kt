package de.crysxd.pocketknife.feature.paint

import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.NativeBridge
import de.crysxd.pocketknife.engine.PaintRemapFile
import de.crysxd.pocketknife.feature.project.ProjectFile
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.ProjectPart
import de.crysxd.pocketknife.feature.project.ProjectRepository
import io.github.aakira.napier.Napier

/**
 * Paint files in the project folder (painting spec AC21). Files are immutable and content addressed: [write] never rewrites a
 * file, a changed paint is a new file and the object points at it, so an undo step restores older paint by pointing back. Blocking;
 * call from IO.
 */
class PaintStorage(private val repository: ProjectRepository) {

    /**
     * Writes [bytes] (a `PKP2` file made by the engine) as a new paint file of [owner] (`<object id>` or `<object id>-<part id>`) and
     * returns its project-relative path (`objects/<owner>.<support|seam|color>.<hash>.pkp`). Null when [bytes] is empty: a mode without paint
     * stores nothing. A file with the same content already there is reused, never rewritten.
     */
    fun write(projectId: String, owner: String, mode: PaintMode, bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        val relative = "objects/$owner.${mode.fileTag}.${PaintFile.hash(bytes)}.pkp"
        val path = repository.filePath(id = projectId, relative = relative)
        if (Files.size(path) != bytes.size.toLong()) {
            Files.mkdirs(repository.meshesDir(projectId))
            // Temp file + atomic rename: a crash never leaves a half-written file under the final name.
            val temp = "$path.tmp"
            Files.writeBytes(path = temp, bytes = bytes)
            Files.move(from = temp, to = path)
        }
        return relative
    }

    /** The header of a stored paint file, null when it is missing or damaged. */
    fun header(projectId: String, relative: String): PaintHeader? = PaintFile.header(repository.filePath(id = projectId, relative = relative))

    /**
     * Rewrites colour paint files with the engine (color-painting spec AC22): old state `i` becomes `map[i]` (25 entries). Returns, per
     * ref, the new file's relative path (a new immutable file, the old one stays), or null when nothing is painted afterwards. A ref that
     * is not readable or an engine failure keeps the ref and logs. Blocking; call from IO, never with a session open on the same call stack.
     */
    fun remapColor(projectId: String, bridge: NativeBridge, map: List<Int>, refs: List<String>): List<String?> {
        if (refs.isEmpty()) return emptyList()
        val files = refs.mapIndexed { i, ref ->
            val input = repository.filePath(id = projectId, relative = ref)
            PaintRemapFile(input = input, output = "$input.remap$i.tmp")
        }
        val results = try {
            bridge.paintRemap(map = map, files = files)
        } catch (e: Exception) {
            files.forEach { Files.delete(it.output) }
            Napier.w(tag = TAG, message = "Colour paint remap failed", throwable = e)
            throw e
        }
        return refs.mapIndexed { i, ref ->
            val out = files[i].output
            if (results[i].empty) {
                Files.delete(out)
                return@mapIndexed null
            }
            val bytes = Files.readBytes(out)
            val owner = ref.substringAfterLast('/').substringBefore(".${PaintMode.Color.fileTag}.")
            Files.delete(out)
            write(projectId = projectId, owner = owner, mode = PaintMode.Color, bytes = bytes)
        }
    }

    /**
     * Drops every paint file of [project] that is missing or not the right format (a development build's `PKP1`, a damaged file) and logs a
     * warning. No toast: the user never saw that paint work. A triangle count that does not fit the mesh is found by the engine
     * (paint session open, slicing) and handled there (AC25).
     */
    fun dropUnreadable(project: ProjectFile): ProjectFile {
        var dropped = 0
        fun keep(ref: String?, color: Boolean = false): String? {
            if (ref == null) return null
            if (header(projectId = project.id, relative = ref)?.color == color) return ref
            dropped++
            return null
        }
        fun check(o: ProjectObject): ProjectObject {
            if (!o.hasPaint) return o
            return o.copy(
                supportPaint = keep(o.supportPaint),
                seamPaint = keep(o.seamPaint),
                colorPaint = keep(o.colorPaint, color = true),
                parts = o.parts.map { p: ProjectPart -> p.copy(supportPaint = keep(p.supportPaint), seamPaint = keep(p.seamPaint), colorPaint = keep(p.colorPaint, color = true)) },
            )
        }
        val checked = project.mapAllObjects(::check)
        if (dropped > 0) Napier.w(tag = TAG, message = "$dropped paint file(s) dropped: missing or not the right paint format")
        return if (dropped > 0) checked else project
    }

    /** Names (not paths) of the project's files in `objects/` that [project] still refers to; used by the orphan cleanup. */
    fun referencedFileNames(objects: List<ProjectObject>): Set<String> = objects.flatMap { it.paintFiles }.map { it.substringAfterLast('/') }.toSet()

    private companion object {
        const val TAG = "PaintStorage"
    }
}
