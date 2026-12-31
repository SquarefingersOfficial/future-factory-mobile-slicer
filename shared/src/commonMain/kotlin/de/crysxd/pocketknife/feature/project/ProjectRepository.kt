package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.editor.ScratchProjectStore
import de.crysxd.pocketknife.feature.paint.PaintFile
import de.crysxd.pocketknife.feature.paint.PaintMode
import io.github.aakira.napier.Napier
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.StateFlow
import kotlin.random.Random

/** A model to put into a project; [meshTempPath] is moved into the project folder. */
data class NewObject(
    val name: String,
    val meshTempPath: String,
    val transform: Transform = Transform(),
    /** Slot of a one-part object (0-based). */
    val filamentSlot: Int = 0,
    /** Parts of a multi-part object (3MF import); [meshTempPath] is then the merged mesh. Moved into the project like the mesh. */
    val parts: List<NewPart> = emptyList(),
    /** 0-based plate of a multi-plate import (multi-plate AC23); ignored when the import has no plate names. */
    val plate: Int = 0,
    /** 3MF import (color-painting AC24): paint files of a one-part object (scratch paths), moved into the project like the mesh. */
    val paint: ImportedPaint = ImportedPaint(),
    /**
     * File filament indices (0-based) the colour paint of this object (all its parts) uses: only set while the file's parts and paint use
     * several filaments (then they are matched to slots like the parts', color-painting AC25). The colour paint's states are `index + 1`.
     */
    val paintFilaments: List<Int> = emptyList(),
)

/** A part of a [NewObject]: own STL (object coordinates) + slot (0-based) + its paint (3MF import). */
data class NewPart(
    val name: String,
    val meshTempPath: String,
    val filamentSlot: Int = 0,
    val paint: ImportedPaint = ImportedPaint(),
)

/** Project storage (spec projects.md AC2, AC11, AC13, AC19, AC26). Blocking; call from IO. */
interface ProjectRepository {
    /** Bumps on every change (create, save, delete, restore, thumbnail); the Projects list reloads on it. */
    val changes: StateFlow<Int>

    /** Summaries of all projects except the ones pending delete. Unordered. */
    fun list(): List<ProjectSummary>

    /** Null when missing, damaged or written by a newer app version. */
    fun load(id: String): ProjectFile?

    /** Creates a project from the first model; moves [meshTempPath] into it. Name = [name]. */
    fun create(name: String, meshTempPath: String): ProjectFile =
        create(name = name, objects = listOf(NewObject(name = name, meshTempPath = meshTempPath)))

    /**
     * Creates a project holding [objects] (meshes are moved in) with the given profile choice (AC11, AC18). [plateNames] (not empty) = one
     * plate per entry ("" = "Plate N") with the objects on their [NewObject.plate] (multi-plate AC23).
     */
    fun create(
        name: String,
        objects: List<NewObject>,
        profiles: ProjectProfileSet = ProjectProfileSet(),
        plateNames: List<String> = emptyList(),
        plateSettings: List<Map<String, String>> = emptyList(),
    ): ProjectFile

    /** `profiles.json` (AC9), null when the project has none yet (v1 project not saved since the migration). */
    fun loadSnapshots(id: String): ProjectSnapshots?

    /** Atomic write of `profiles.json`; call before [save] so `project.json` never points at newer data than the snapshots. */
    fun saveSnapshots(id: String, snapshots: ProjectSnapshots)

    /** Atomic write of `project.json`; sets modifiedAt to now and returns the stored file. */
    fun save(project: ProjectFile): ProjectFile

    /** Replaces all objects with one new model (AC22). Old meshes are removed. */
    fun replaceWithModel(id: String, name: String, meshTempPath: String): ProjectFile =
        replaceObjects(id = id, objects = listOf(NewObject(name = name, meshTempPath = meshTempPath)))

    /** Replaces all objects (AC22). Old meshes are removed. */
    fun replaceObjects(id: String, objects: List<NewObject>): ProjectFile

    /** Appends [objects] to the plate [plateId] (null = the stored current plate; "+", arrange-objects AC2); meshes are moved in, the other objects stay. */
    fun addObjects(id: String, objects: List<NewObject>, plateId: String? = null): ProjectFile

    /**
     * Appends one plate per entry of [plateNames] after the existing plates ("" = "Plate N") holding [objects] by their [NewObject.plate];
     * the first new plate becomes the current one (multi-plate AC23). Meshes are moved in.
     */
    fun addPlates(id: String, objects: List<NewObject>, plateNames: List<String>, plateSettings: List<Map<String, String>> = emptyList()): ProjectFile

    /** Stores the thumbnail PNG (AC20). */
    fun saveThumbnail(id: String, png: ByteArray)

    fun rename(id: String, name: String): ProjectFile?

    /** Copy named "<name> copy", "<name> copy 2", … Returns the new project. */
    fun duplicate(id: String): ProjectFile?

    /** Hides the project; files go on [purgePending]. */
    fun markDeleted(id: String)

    fun restore(id: String)

    /** Removes all projects marked deleted from disk (on toast end and at launch). */
    fun purgePending()

    fun meshPath(id: String, obj: ProjectObject): String

    /** Absolute path of a part's mesh (multi-part objects, multi-color spec). */
    fun partPath(id: String, part: ProjectPart): String = meshesDir(id).substringBeforeLast("/objects") + "/" + part.meshFile

    /** Absolute path of a file of the project folder given by its project-relative path (paint files, painting AC21). */
    fun filePath(id: String, relative: String): String = meshesDir(id).substringBeforeLast("/objects") + "/" + relative

    /** Folder of the project's mesh files (`objects/`): meshes and their derived hull files. */
    fun meshesDir(id: String): String

    fun thumbnailPath(id: String): String

    /** Absolute path of a plate's thumbnail (multi-plate AC8); the file may not exist. */
    fun plateThumbnailPath(id: String, plateId: String): String

    /** Stores a plate's thumbnail PNG;. */
    fun savePlateThumbnail(id: String, plateId: String, png: ByteArray)

    fun hasPlateThumbnail(id: String, plateId: String): Boolean

    fun hasThumbnail(id: String): Boolean

    fun isSlicingInterrupted(id: String): Boolean

    fun setSlicingInterrupted(id: String, value: Boolean)

    /** An engine slice of the project runs since [startedAt] (epoch ms); survives a killed process (stopped-while-slicing spec AC1). */
    fun markSliceRunning(id: String, startedAt: Long)

    fun clearSliceRunning(id: String)

    /** Project id and start time of every marker on disk. */
    fun sliceRunningMarkers(): List<Pair<String, Long>>

    /** AC2: turns the legacy scratch model into a project once. Returns the new project, null if nothing to do. */
    fun migrateScratch(scratch: ScratchProjectStore, scratchDir: String, profiles: ProjectProfileSet = ProjectProfileSet()): ProjectFile?
}

class FileProjectRepository(
    private val dir: String,
    private val clock: () -> Long,
    /** Mock id -> new id / `lib:` ref written by the AC15 migration; used by the v1 -> v2 reader. */
    private val legacyIds: () -> Map<String, String> = { emptyMap() },
) : ProjectRepository {
    private val mutableChanges = MutableStateFlow(0)
    override val changes: StateFlow<Int> = mutableChanges

    private fun changed() {
        mutableChanges.value += 1
    }

    /** Bumped on every thumbnail save: the file path never changes, so the UIs reload the picture when this does. */
    private val thumbnailVersions = MutableStateFlow<Map<String, Int>>(emptyMap())

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private fun folder(id: String) = "$dir/$id"
    private fun jsonPath(id: String) = "${folder(id)}/project.json"
    private fun snapshotsPath(id: String) = "${folder(id)}/profiles.json"
    private fun pendingMarker(id: String) = "${folder(id)}/.pending-delete"
    private fun interruptedMarker(id: String) = "${folder(id)}/.slicing-interrupted"

    private fun runningMarker(id: String) = "${folder(id)}/.slice-running"

    override fun list(): List<ProjectSummary> = Files.list(dir)
        .filter { Files.isDirectory(it) }
        .map { it.substringAfterLast('/') }
        .filterNot { Files.exists(pendingMarker(it)) }
        .map { summary(it) }

    private fun summary(id: String): ProjectSummary {
        val thumbnail = thumbnailPath(id).takeIf { Files.exists(it) }
        return when (val read = read(id)) {
            is Read.Ok -> ProjectSummary(
                id = id,
                status = ProjectStatus.Ok,
                name = read.file.name,
                modifiedAt = read.file.modifiedAt,
                printerId = read.file.printerId,
                printerName = read.file.profileNames.printer,
                // Multi-plate AC25: objects of all plates, thumbnail = plate 1 (the file `thumbnail.png`).
                objectCount = read.file.allObjects.size,
                filamentColors = read.file.allObjects
                    .map { it.filamentSlot }
                    .distinct()
                    .mapNotNull { read.file.profileNames.filaments.getOrNull(it)?.color },
                thumbnailPath = thumbnail,
                thumbnailVersion = thumbnailVersions.value[id] ?: 0,
            )
            is Read.TooNew -> ProjectSummary(id, ProjectStatus.TooNew, read.name ?: id, read.modifiedAt, null, "", 0, emptyList(), thumbnail)
            Read.Damaged -> ProjectSummary(id, ProjectStatus.Damaged, id, 0, null, "", 0, emptyList(), thumbnail)
        }
    }

    private sealed interface Read {
        data class Ok(val file: ProjectFile) : Read
        data class TooNew(val name: String?, val modifiedAt: Long) : Read
        data object Damaged : Read
    }

    private fun read(id: String): Read {
        val text = Files.readText(jsonPath(id)) ?: run {
            Napier.w(tag = TAG, message = "Project $id: project.json missing or unreadable")
            return Read.Damaged
        }
        return try {
            val root: JsonObject = json.parseToJsonElement(text).jsonObject
            val version = root["formatVersion"]?.jsonPrimitive?.int ?: 1
            if (version > PROJECT_FORMAT_VERSION) {
                Napier.w(tag = TAG, message = "Project $id: format $version is newer than this app understands ($PROJECT_FORMAT_VERSION)")
                Read.TooNew(
                    name = root["name"]?.jsonPrimitive?.content,
                    modifiedAt = root["modifiedAt"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0,
                )
            } else {
                val v2 = if (version < 2) migrateProjectV1(root = root, ids = legacyIds()) else root
                val current = if (version < 3) migrateProjectV2(v2) else v2
                val file = json.decodeFromJsonElement(ProjectFile.serializer(), current)
                // A project always has a plate (damaged / hand-edited files).
                Read.Ok(ProjectPlateType.migrated(if (file.plates.isEmpty()) file.copy(plates = listOf(ProjectPlate(id = newId(), name = "Plate 1"))) else file))
            }
        } catch (e: Exception) {
            Napier.w(tag = TAG, message = "Project $id: project.json is damaged", throwable = e)
            Read.Damaged
        }
    }

    override fun load(id: String): ProjectFile? = (read(id) as? Read.Ok)?.file

    override fun loadSnapshots(id: String): ProjectSnapshots? =
        Files.readText(snapshotsPath(id))?.let { runCatching { json.decodeFromString(ProjectSnapshots.serializer(), it) }.getOrNull() }

    override fun saveSnapshots(id: String, snapshots: ProjectSnapshots) {
        Files.mkdirs(folder(id))
        val temp = "${snapshotsPath(id)}.tmp"
        Files.writeText(path = temp, text = json.encodeToString(ProjectSnapshots.serializer(), snapshots))
        Files.move(from = temp, to = snapshotsPath(id))
    }

    override fun create(name: String, objects: List<NewObject>, profiles: ProjectProfileSet, plateNames: List<String>, plateSettings: List<Map<String, String>>): ProjectFile {
        val id = newId()
        // A new project (import of a file that was exported earlier, same file twice) never shares a name.
        val name = if (name in takenNames()) copyName(name) else name
        try {
            val stored = moveIn(id = id, objects = objects)
            val now = clock()
            val project = ProjectFile(
                id = id,
                name = name,
                createdAt = now,
                modifiedAt = now,
                printerId = profiles.printerId,
                printProfileId = profiles.printProfileId,
                filamentIds = profiles.filamentIds,
                profileNames = profiles.names,
                changes = profiles.changes,
                pendingTransfer = profiles.pendingTransfer,
                plates = if (plateNames.isEmpty()) listOf(ProjectPlate(id = newId(), name = Strings.Plates.defaultName(1), objects = stored)) else newPlates(names = plateNames, taken = emptySet(), objects = objects, stored = stored, settings = plateSettings),
                slotColors = profiles.slotColors,
                flush = profiles.flush,
            )
            profiles.snapshots?.let { saveSnapshots(id = id, snapshots = it) }
            write(project)
            Napier.i(tag = TAG, message = "Project created: $id (${stored.size} objects)")
            return project
        } catch (e: Exception) {
            Napier.w(tag = TAG, message = "Creating project $id failed", throwable = e)
            // Nothing half-written: no folder without project.json (it would show as a damaged card).
            Files.deleteRecursively(folder(id))
            throw e
        }
    }

    /** One plate per name ("" = "Plate N", N = its position, bumped when taken) with the [stored] objects (parallel to [objects]) by plate. */
    private fun newPlates(names: List<String>, taken: Set<String>, objects: List<NewObject>, stored: List<ProjectObject>, offset: Int = 0, settings: List<Map<String, String>> = emptyList()): List<ProjectPlate> {
        val used = taken.toMutableSet()
        return names.mapIndexed { i, raw ->
            var name = raw.trim().take(Strings.Plates.MAX_NAME_LENGTH)
            if (name.isEmpty()) {
                var n = offset + i + 1
                while (Strings.Plates.defaultName(n) in used) n++
                name = Strings.Plates.defaultName(n)
            }
            used += name
            ProjectPlate(
                id = newId(),
                name = name,
                objects = stored.filterIndexed { k, _ -> objects[k].plate.coerceIn(0, names.size - 1) == i },
                settings = settings.getOrNull(i).orEmpty(),
            )
        }
    }

    private fun moveIn(id: String, objects: List<NewObject>): List<ProjectObject> {
        Files.mkdirs("${folder(id)}/objects")
        val moved = mutableListOf<ProjectObject>()
        try {
            // Several entries with the same mesh = instances of one 3MF object: one mesh file, one clone group (instances.md AC18).
            val shared = objects.groupingBy { it.meshTempPath }.eachCount().filterValues { it > 1 }.keys
            val firstOf = HashMap<String, ProjectObject>()
            objects.forEach {
                val objectId = newId()
                val first = firstOf[it.meshTempPath]
                if (first != null) {
                    // Another instance of the same 3MF object: a clone sharing mesh, parts, filament and name.
                    moved += ProjectObject(
                        id = objectId,
                        name = first.name,
                        meshFile = first.meshFile,
                        transform = it.transform,
                        filamentSlot = first.filamentSlot,
                        parts = first.parts,
                        cloneGroup = first.cloneGroup,
                        supportPaint = first.supportPaint,
                        seamPaint = first.seamPaint,
                        colorPaint = first.colorPaint,
                    )
                    return@forEach
                }
                // Paint files of a 3MF import (color-painting AC24): content addressed like the paint workspace's, moved in next to the meshes.
                fun paintIn(owner: String, mode: PaintMode, temp: String?): String? = temp?.let { importPaint(id = id, owner = owner, mode = mode, tempPath = it) }
                val parts = it.parts.mapIndexed { i, part ->
                    val owner = "$objectId-p${i + 1}"
                    ProjectPart(
                        id = "p${i + 1}",
                        name = part.name,
                        meshFile = "objects/$owner.stl",
                        filamentSlot = part.filamentSlot,
                        supportPaint = paintIn(owner, PaintMode.Supports, part.paint.support),
                        seamPaint = paintIn(owner, PaintMode.Seam, part.paint.seam),
                        colorPaint = paintIn(owner, PaintMode.Color, part.paint.color),
                    )
                }
                val obj = ProjectObject(
                    id = objectId,
                    name = it.name,
                    meshFile = "objects/$objectId.stl",
                    transform = it.transform,
                    filamentSlot = it.filamentSlot,
                    parts = parts,
                    cloneGroup = if (it.meshTempPath in shared) objectId else null,
                    supportPaint = paintIn(objectId, PaintMode.Supports, it.paint.support.takeIf { _ -> it.parts.isEmpty() }),
                    seamPaint = paintIn(objectId, PaintMode.Seam, it.paint.seam.takeIf { _ -> it.parts.isEmpty() }),
                    colorPaint = paintIn(objectId, PaintMode.Color, it.paint.color.takeIf { _ -> it.parts.isEmpty() }),
                )
                firstOf[it.meshTempPath] = obj
                // Registered first: a failure below removes whatever of this object was already moved.
                moved += obj
                Files.move(from = it.meshTempPath, to = "${folder(id)}/${obj.meshFile}")
                parts.forEachIndexed { i, part -> Files.move(from = it.parts[i].meshTempPath, to = "${folder(id)}/${part.meshFile}") }
            }
        } catch (e: Exception) {
            moved.distinctBy { it.meshFile }.forEach { deleteMeshes(id, it) }
            throw e
        }
        return moved
    }

    private fun deleteMeshes(id: String, obj: ProjectObject) {
        Files.delete("${folder(id)}/${obj.meshFile}")
        obj.parts.forEach { Files.delete("${folder(id)}/${it.meshFile}") }
        obj.paintFiles.forEach { Files.delete("${folder(id)}/$it") }
    }

    /** Moves the paint file [tempPath] into the project as `objects/<owner>.<mode>.<hash>.pkp` and returns that relative path. */
    private fun importPaint(id: String, owner: String, mode: PaintMode, tempPath: String): String? {
        if (!Files.exists(tempPath)) return null
        val bytes = Files.readBytes(tempPath)
        if (bytes.isEmpty()) return null
        val relative = "objects/$owner.${mode.fileTag}.${PaintFile.hash(bytes)}.pkp"
        Files.move(from = tempPath, to = "${folder(id)}/$relative")
        return relative
    }

    override fun save(project: ProjectFile): ProjectFile = project.copy(modifiedAt = clock()).also {
        write(it)
        Napier.d(tag = TAG, message = "Project saved: ${it.id} (${it.allObjects.size} objects on ${it.plates.size} plates)")
    }

    private fun write(project: ProjectFile) {
        Files.mkdirs(folder(project.id))
        val temp = "${jsonPath(project.id)}.tmp"
        Files.writeText(path = temp, text = json.encodeToString(ProjectFile.serializer(), project))
        Files.move(from = temp, to = jsonPath(project.id))
        changed()
    }

    override fun replaceObjects(id: String, objects: List<NewObject>): ProjectFile {
        val old = load(id) ?: error("Project $id not readable")
        val stored = moveIn(id = id, objects = objects)
        val saved = try {
            save(old.withObjects(stored))
        } catch (e: Exception) {
            stored.distinctBy { it.meshFile }.forEach { deleteMeshes(id, it) }
            throw e
        }
        // Meshes the other plates or the clipboard still use stay.
        val keep = saved.referencedObjects.flatMap { o -> listOf(o.meshFile) + o.parts.map { it.meshFile } }.toSet()
        old.objects.distinctBy { it.meshFile }.filter { it.meshFile !in keep }.forEach {
            deleteMeshes(id, it)
            Files.delete("${folder(id)}/${it.meshFile.removeSuffix(".stl")}.hull")
        }
        // Their paint files go too (painting AC21), unless a kept object still points at them.
        val keepPaint = saved.referencedObjects.flatMap { it.paintFiles }.toSet()
        old.objects.flatMap { it.paintFiles }.distinct().filter { it !in keepPaint }.forEach { Files.delete("${folder(id)}/$it") }
        return saved
    }

    override fun addObjects(id: String, objects: List<NewObject>, plateId: String?): ProjectFile {
        val old = load(id) ?: error("Project $id not readable")
        val target = plateId?.takeIf { p -> old.plates.any { it.id == p } } ?: old.plate.id
        val stored = moveIn(id = id, objects = objects)
        return try {
            save(old.withPlate(target) { it.copy(objects = it.objects + stored) })
        } catch (e: Exception) {
            stored.distinctBy { it.meshFile }.forEach { deleteMeshes(id, it) }
            throw e
        }
    }

    override fun addPlates(id: String, objects: List<NewObject>, plateNames: List<String>, plateSettings: List<Map<String, String>>): ProjectFile {
        val old = load(id) ?: error("Project $id not readable")
        require(plateNames.isNotEmpty()) { "no plates" }
        val stored = moveIn(id = id, objects = objects)
        return try {
            val added = newPlates(names = plateNames, taken = old.plates.map { it.name }.toSet(), objects = objects, stored = stored, offset = old.plates.size, settings = plateSettings)
            save(old.copy(plates = old.plates + added, currentPlate = old.plates.size))
        } catch (e: Exception) {
            stored.distinctBy { it.meshFile }.forEach { deleteMeshes(id, it) }
            throw e
        }
    }

    override fun saveThumbnail(id: String, png: ByteArray) {
        val temp = "${thumbnailPath(id)}.tmp"
        de.crysxd.pocketknife.core.Files.writeBytes(path = temp, bytes = png)
        Files.move(from = temp, to = thumbnailPath(id))
        thumbnailVersions.update { it + (id to ((it[id] ?: 0) + 1)) }
        changed()
    }

    override fun rename(id: String, name: String): ProjectFile? = load(id)?.let { save(it.copy(name = name)) }

    override fun duplicate(id: String): ProjectFile? {
        val source = load(id) ?: return null
        val newId = newId()
        val copyName = copyName(source.name)
        Files.copyRecursively(from = folder(id), to = folder(newId))
        Files.delete(interruptedMarker(newId))
        Files.delete(runningMarker(newId))
        val now = clock()
        val copy = source.copy(id = newId, name = copyName, createdAt = now, modifiedAt = now)
        write(copy)
        Napier.i(tag = TAG, message = "Project duplicated: $id -> $newId")
        return copy
    }

    private fun takenNames(): Set<String> = list().map { it.name }.toSet()

    /** "<name> copy", "<name> copy 2", … the first one not used by another project. */
    private fun copyName(name: String): String {
        val taken = takenNames()
        return generateSequence(1) { it + 1 }
            .map { if (it == 1) "$name copy" else "$name copy $it" }
            .first { it !in taken }
    }

    override fun markDeleted(id: String) {
        Napier.i(tag = TAG, message = "Project marked deleted: $id")
        Files.writeText(path = pendingMarker(id), text = "1")
        changed()
    }

    override fun restore(id: String) {
        Napier.i(tag = TAG, message = "Project restored: $id")
        Files.delete(pendingMarker(id))
        changed()
    }

    override fun purgePending() {
        Files.list(dir).filter { Files.exists("$it/.pending-delete") }.forEach {
            Napier.i(tag = TAG, message = "Project purged: ${it.substringAfterLast('/')}")
            Files.deleteRecursively(it)
        }
    }

    override fun meshPath(id: String, obj: ProjectObject) = "${folder(id)}/${obj.meshFile}"

    override fun partPath(id: String, part: ProjectPart) = "${folder(id)}/${part.meshFile}"

    override fun meshesDir(id: String) = "${folder(id)}/objects"

    override fun filePath(id: String, relative: String) = "${folder(id)}/$relative"

    override fun thumbnailPath(id: String) = "${folder(id)}/thumbnail.png"

    override fun plateThumbnailPath(id: String, plateId: String) = "${folder(id)}/thumbnails/$plateId.png"

    override fun savePlateThumbnail(id: String, plateId: String, png: ByteArray) {
        Files.mkdirs("${folder(id)}/thumbnails")
        val temp = "${plateThumbnailPath(id, plateId)}.tmp"
        de.crysxd.pocketknife.core.Files.writeBytes(path = temp, bytes = png)
        Files.move(from = temp, to = plateThumbnailPath(id, plateId))
    }

    override fun hasPlateThumbnail(id: String, plateId: String) = Files.exists(plateThumbnailPath(id, plateId))

    override fun hasThumbnail(id: String) = Files.exists(thumbnailPath(id))

    override fun isSlicingInterrupted(id: String) = Files.exists(interruptedMarker(id))

    override fun setSlicingInterrupted(id: String, value: Boolean) {
        if (value) Files.writeText(path = interruptedMarker(id), text = "1") else Files.delete(interruptedMarker(id))
    }

    override fun markSliceRunning(id: String, startedAt: Long) = Files.writeText(path = runningMarker(id), text = startedAt.toString())

    override fun clearSliceRunning(id: String) = Files.delete(runningMarker(id))

    override fun sliceRunningMarkers(): List<Pair<String, Long>> = Files.list(dir)
        .map { it.substringAfterLast('/') }
        .filter { Files.exists(runningMarker(it)) }
        // A marker cut off by the kill still counts; 0 = start unknown.
        .map { it to (Files.readText(runningMarker(it))?.trim()?.toLongOrNull() ?: 0L) }

    override fun migrateScratch(scratch: ScratchProjectStore, scratchDir: String, profiles: ProjectProfileSet): ProjectFile? {
        val model = scratch.loadModel() ?: return null
        // Copy, not move: a failure leaves the scratch folder untouched and is retried next launch (AC2).
        val temp = "$dir/.migrate-${newId()}.stl"
        Files.mkdirs(dir)
        Files.copy(from = model.path, to = temp)
        val project = try {
            create(name = model.name.ifBlank { "Untitled" }, objects = listOf(NewObject(name = model.name.ifBlank { "Untitled" }, meshTempPath = temp)), profiles = profiles)
        } catch (e: Exception) {
            Files.delete(temp)
            throw e
        }
        Napier.i(tag = TAG, message = "Scratch project migrated to ${project.id}")
        if (scratch.slicingInterrupted) setSlicingInterrupted(project.id, true)
        Files.deleteRecursively(scratchDir)
        return project
    }

    private fun newId(): String = Random.nextLong(0, Long.MAX_VALUE).toString(36) + Random.nextInt(0, 1296).toString(36)
}

private const val TAG = "ProjectRepository"
