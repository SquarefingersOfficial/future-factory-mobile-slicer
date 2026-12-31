package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.model.InvalidStlException
import de.crysxd.pocketknife.model.StlReader
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.openZip
import okio.use

/** A ZIP that has no model in it, or one too big to unpack (add-model AC9). */
class ModelZipException(val reason: Reason, message: String? = null) : Exception(message) {
    enum class Reason { NoModels, TooLarge }
}

/** The 1-based file filaments the colour paint of [this] object uses (one-part objects list it on the object, others per part). */
private fun ImportedObject.colorFilaments(): List<Int> = (paint.colorFilaments + parts.flatMap { it.paint.colorFilaments }).distinct()

/** Objects, info, plate names and plate settings of a read 3MF. */
private class Loaded3mf(val objects: List<NewObject>, val info: ThreeMfInfo, val plateNames: List<String>, val plateSettings: List<Map<String, String>>)

/** The models of one picked / received file, ready for `ProjectRepository.create` / `addObjects`. */
class LoadedModels(
    val objects: List<NewObject>,
    /** True for a plain 3MF: its objects keep the file's positions when they fit (arrange-objects AC3); everything else is arranged. */
    val keepFileTransforms: Boolean,
    /**
     * A single 3MF: what the file says about its filaments. Objects then carry the file's filament index (0-based) as slot, multi-part
     * objects their parts; both only while the file uses more than one filament ([usedFilaments]), else everything is one slot as before.
     */
    val fileInfo: ThreeMfInfo? = null,
    /** Plate names of a 3MF that has plate data (Orca / Bambu), "" = unnamed; empty for everything else (one plate). Objects say theirs in [NewObject.plate]. */
    val plateNames: List<String> = emptyList(),
    /** Plate settings per plate of that 3MF (multi-plate AC38), parallel to [plateNames]. */
    val plateSettings: List<Map<String, String>> = emptyList(),
) {
    /**
     * File filament indices (0-based) some part or the colour paint uses, ascending (the import sheet opens when parts **or paint** use more
     * than one filament, color-painting AC25). Empty for anything but a multi-filament 3MF.
     */
    val usedFilaments: List<Int> = objects.flatMap { o -> (if (o.parts.isEmpty()) listOf(o.filamentSlot) else o.parts.map { it.filamentSlot }) + o.paintFilaments }
        .distinct().sorted().takeIf { fileInfo != null && it.size > 1 }.orEmpty()

    /** The file has colour paint (some object carries a colour paint file): the import sheet's note (AC26). */
    val hasColorPaint: Boolean = objects.any { o -> o.paint.color != null || o.parts.any { it.paint.color != null } }
}

/**
 * Reads the models of a local file by its name: `.3mf` (all objects), `.zip` (every STL / 3MF inside, add-model AC8) or STL.
 * Meshes are written below [scratch]; the caller deletes it once the objects are stored. Blocking; call from IO.
 * Throws [de.crysxd.pocketknife.model.InvalidStlException], [ThreeMfException] or [ModelZipException].
 */
class ModelFileLoader(private val threeMf: ThreeMf) {

    /**
     * [selectedEntries]: for a ZIP, the entry paths (as listed by [ModelZip.list]) to import in this order; null = every model in it.
     * The 100 models / 2 GB limits apply to what is imported.
     */
    fun load(path: String, fileName: String, scratch: String, selectedEntries: List<String>? = null): LoadedModels {
        Files.deleteRecursively(scratch)
        Files.mkdirs(scratch)
        val baseName = fileName.substringBeforeLast('.').ifBlank { fileName }
        return when (extensionOf(fileName)) {
            "3mf" -> {
                val file = load3mf(path = path, outDir = "$scratch/3mf")
                LoadedModels(objects = file.objects, keepFileTransforms = true, fileInfo = file.info, plateNames = file.plateNames, plateSettings = file.plateSettings)
            }
            "zip" -> LoadedModels(objects = loadZip(path = path, scratch = scratch, selectedEntries = selectedEntries), keepFileTransforms = false)
            else -> {
                StlReader.inspect(path)
                LoadedModels(objects = listOf(NewObject(name = baseName, meshTempPath = path)), keepFileTransforms = false)
            }
        }
    }

    /** Objects of the 3MF at [path] + its info. Parts and slots only for files that use several filaments (single filament files import as before). */
    private fun load3mf(path: String, outDir: String): Loaded3mf {
        Files.mkdirs(outDir)
        val file = threeMf.load(path = path, outDir = outDir)
        if (file.objects.isEmpty()) throw ThreeMfException(ThreeMfException.Reason.NoModels)
        fun slot(part: ImportedPart) = (part.extruder - 1).coerceAtLeast(0)
        // Filaments the parts and the colour paint use (file numbers are 1-based; slots here 0-based).
        val used = (file.objects.flatMap { o -> o.parts.map { slot(it) } } + file.objects.flatMap { o -> o.colorFilaments() }.map { it - 1 }).distinct()
        val multi = used.size > 1
        val objects = file.objects.map { o ->
            val plate = if (file.plateNames.isEmpty()) 0 else o.plate.coerceIn(0, file.plateNames.size - 1)
            val paintFilaments = if (multi) o.colorFilaments().map { it - 1 }.distinct().sorted() else emptyList()
            val partPaint = o.parts.any { it.paint.any }
            when {
                o.parts.isEmpty() -> NewObject(name = o.name, meshTempPath = o.meshPath, transform = o.transform, plate = plate, paint = o.paint, paintFilaments = paintFilaments)
                o.parts.size == 1 -> NewObject(
                    name = o.name,
                    meshTempPath = o.meshPath,
                    transform = o.transform,
                    filamentSlot = if (multi) slot(o.parts[0]) else 0,
                    plate = plate,
                    paint = o.parts[0].paint,
                    paintFilaments = paintFilaments,
                )
                // Paint lives on the part meshes: a painted multi-part object keeps its parts even when everything prints with one slot.
                !multi && !partPaint -> NewObject(name = o.name, meshTempPath = o.meshPath, transform = o.transform, plate = plate)
                else -> NewObject(
                    name = o.name,
                    meshTempPath = o.meshPath,
                    transform = o.transform,
                    plate = plate,
                    parts = o.parts.mapIndexed { i, p ->
                        NewPart(name = p.name.ifBlank { Strings.MultiColor.partFallbackName(i + 1) }, meshTempPath = p.meshPath, filamentSlot = if (multi) slot(p) else 0, paint = p.paint)
                    },
                    paintFilaments = paintFilaments,
                )
            }
        }
        val info = if (file.info.source == ThreeMfSource.Prusa) PrusaConfig.enrichFromFile(info = file.info, path = path) else file.info
        return Loaded3mf(objects, info, file.plateNames, file.plateSettings)
    }

    private fun loadZip(path: String, scratch: String, selectedEntries: List<String>?): List<NewObject> {
        val zip = FileSystem.SYSTEM.openZip(path.toPath())
        val all = ModelZip.listEntries(zip)
        if (all.isEmpty()) throw ModelZipException(ModelZipException.Reason.NoModels)
        val chosen = if (selectedEntries == null) all else {
            val byPath = all.associateBy { it.path }
            selectedEntries.map { byPath[it] ?: throw ModelZipException(ModelZipException.Reason.NoModels) }
        }
        if (chosen.isEmpty()) throw ModelZipException(ModelZipException.Reason.NoModels)
        if (chosen.size > ModelZip.MAX_MODELS) throw ModelZipException(ModelZipException.Reason.TooLarge, "${chosen.size} models")
        val total = chosen.sumOf { it.size }
        if (total > ModelZip.MAX_UNPACKED_BYTES) throw ModelZipException(ModelZipException.Reason.TooLarge, "$total bytes unpacked")
        val entries = chosen.map { ModelZip.toOkio(it.path) }
        val objects = ArrayList<NewObject>()
        entries.forEachIndexed { index, entry ->
            val ext = extensionOf(entry.name)
            val target = "$scratch/$index.$ext"
            zip.source(entry).use { source -> FileSystem.SYSTEM.sink(target.toPath()).buffer().use { it.writeAll(source) } }
            if (ext == "3mf") {
                objects += load3mf(path = target, outDir = "$scratch/$index-3mf").objects.map { it.copy(filamentSlot = 0, parts = emptyList(), plate = 0, paint = ImportedPaint(), paintFilaments = emptyList()) }
            } else {
                StlReader.inspect(target)
                objects += NewObject(name = entry.name.substringBeforeLast('.').ifBlank { entry.name }, meshTempPath = target)
            }
        }
        return objects
    }

    private fun extensionOf(name: String) = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
}

/** Message of the "Import failed" dialog for an exception of [ModelFileLoader.load] or the copy before it. */
fun importFailureMessage(e: Throwable): String = when {
    (e as? ThreeMfException)?.reason == ThreeMfException.Reason.NoModels -> Strings.IMPORT_FAILED_NO_MODELS
    e is ThreeMfException -> Strings.IMPORT_FAILED_3MF
    (e as? ModelZipException)?.reason == ModelZipException.Reason.NoModels -> Strings.IMPORT_FAILED_ZIP_NO_MODELS
    e is ModelZipException -> Strings.IMPORT_FAILED_ZIP_TOO_LARGE
    (e as? InvalidStlException)?.reason == InvalidStlException.Reason.NotStl -> Strings.IMPORT_FAILED_NOT_STL
    (e as? InvalidStlException)?.reason == InvalidStlException.Reason.Empty -> Strings.IMPORT_FAILED_EMPTY
    else -> Strings.IMPORT_FAILED_READ
}

/** ZIP archives of models (add-model AC8, AC10). */
object ModelZip {
    /** More parts than this is not a model download; refused as too large. */
    const val MAX_MODELS = 100

    /** Unpacked size limit of the model entries (zip bombs, phone storage). */
    const val MAX_UNPACKED_BYTES = 2L * 1024 * 1024 * 1024

    /** True when the ZIP at [path] holds at least one STL / 3MF. False for anything unreadable. Blocking. */
    fun containsModels(path: String): Boolean = try {
        modelEntries(FileSystem.SYSTEM.openZip(path.toPath())).isNotEmpty()
    } catch (e: Exception) {
        false
    }

    /** The models of the ZIP at [path] with their unpacked sizes, for the ZIP picker. Throws [ModelZipException] (NoModels) when there is none. Blocking. */
    fun list(path: String): List<ZipEntryInfo> =
        listEntries(FileSystem.SYSTEM.openZip(path.toPath())).also { if (it.isEmpty()) throw ModelZipException(ModelZipException.Reason.NoModels) }

    internal fun listEntries(zip: FileSystem): List<ZipEntryInfo> =
        modelEntries(zip).map { ZipEntryInfo(path = it.toString().trimStart('/'), size = zip.metadataOrNull(it)?.size ?: 0L) }

    internal fun toOkio(entryPath: String): Path = "/$entryPath".toPath()

    /** STL / 3MF files in [zip], sorted by path; macOS metadata (`__MACOSX/`, `._x`) and hidden files skipped. */
    internal fun modelEntries(zip: FileSystem): List<Path> =
        zip.listRecursively("/".toPath())
            .filter { entry ->
                val segments = entry.segments
                val name = entry.name
                segments.none { it == "__MACOSX" } && !name.startsWith(".") &&
                    name.substringAfterLast('.', "").lowercase() in setOf("stl", "3mf") &&
                    zip.metadataOrNull(entry)?.isRegularFile == true
            }
            .sortedBy { it.toString().lowercase() }
            .toList()
}
