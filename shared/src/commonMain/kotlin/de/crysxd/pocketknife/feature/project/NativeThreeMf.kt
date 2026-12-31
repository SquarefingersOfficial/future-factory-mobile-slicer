package de.crysxd.pocketknife.feature.project

import io.github.aakira.napier.Napier
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.NativeBridge
import de.crysxd.pocketknife.engine.Plate
import de.crysxd.pocketknife.engine.PlateInstance
import de.crysxd.pocketknife.engine.PlateJson
import de.crysxd.pocketknife.engine.PlateObject
import de.crysxd.pocketknife.engine.PlatePart

/** [ThreeMf] over the native C API (pk_load_3mf reads a tab separated manifest, one line per instance; pk_export_3mf_plate takes a plate file). */
class NativeThreeMf(
    private val bridge: NativeBridge,
    private val workDir: String,
) : ThreeMf {

    override fun import(path: String, outDir: String): List<ImportedObject> = load(path = path, outDir = outDir).objects

    override fun load(path: String, outDir: String): ImportedFile {
        Files.mkdirs(outDir)
        val manifest = "$outDir/manifest.tsv"
        val error = bridge.load3mf(workDir = workDir, path = path, outDir = outDir, manifestPath = manifest)
        if (error != null) {
            Napier.w(tag = TAG, message = "3MF import failed in the engine: $error")
            val reason = if (error.contains(NO_OBJECTS)) ThreeMfException.Reason.NoModels else ThreeMfException.Reason.Unreadable
            throw ThreeMfException(reason, error)
        }
        Napier.d(tag = TAG, message = "3MF read by the engine")
        val lines = Files.readText(manifest)?.lines()?.filter { it.isNotBlank() }.orEmpty()
        val sidecar = Files.readText("$manifest.json")?.let { ThreeMfSidecar.parse(text = it, outDir = outDir) }
        Files.delete(manifest)
        Files.delete("$manifest.json")
        Napier.i(tag = TAG, message = "3MF imported: ${lines.size} objects, ${sidecar?.info?.filaments?.size ?: 0} filaments")
        val objects = lines.map { line ->
            val cells = line.split('\t')
            // 11 cells = an engine without plates; the 12th is the 0-based plate.
            if (cells.size != 11 && cells.size != 12) throw ThreeMfException(ThreeMfException.Reason.Unreadable, "bad manifest")
            val n = cells.subList(2, 11).map { it.toDoubleOrNull() ?: throw ThreeMfException(ThreeMfException.Reason.Unreadable, "bad manifest") }
            ImportedObject(
                name = cells[0],
                meshPath = cells[1],
                transform = Transform(position = n.subList(0, 3), rotation = n.subList(3, 6), scale = n.subList(6, 9)),
                parts = sidecar?.partsByMesh?.get(cells[1]).orEmpty(),
                paint = sidecar?.paintByMesh?.get(cells[1]) ?: ImportedPaint(),
                plate = cells.getOrNull(11)?.toIntOrNull() ?: 0,
            )
        }
        return ImportedFile(objects = objects, info = sidecar?.info ?: ThreeMfInfo(), plateNames = sidecar?.plateNames.orEmpty(),
            plateSettings = sidecar?.plateSettings.orEmpty().map { PlateSettings.fromOrca(it) },
        )
    }

    override fun export(objects: List<ExportObject>, configPath: String, outPath: String, plateNames: List<String>, plateSettings: List<Map<String, String>>) {
        val plate = Plate(
            objects = objects.withIndex().groupBy { (i, o) -> o.cloneGroup?.let { "g:$it" } ?: "o:$i" }.values.map { indexed ->
                val group = indexed.map { it.value }
                val o = group.first()
                PlateObject(
                    name = o.name,
                    meshPath = o.meshPath,
                    overrides = o.overrides,
                    supportPaint = o.supportPaint.takeIf { o.parts.isEmpty() },
                    seamPaint = o.seamPaint.takeIf { o.parts.isEmpty() },
                    colorPaint = o.colorPaint.takeIf { o.parts.isEmpty() },
                    parts = o.parts.takeIf { it.isNotEmpty() }?.map {
                        PlatePart(name = it.name, meshPath = it.meshPath, filament = it.filament, supportPaint = it.supportPaint, seamPaint = it.seamPaint, colorPaint = it.colorPaint)
                    },
                    instances = group.map { c -> PlateInstance(position = c.transform.position, rotation = c.transform.rotation, scale = c.transform.scale, plate = c.plate.takeIf { it != 0 }) },
                )
            },
            plateNames = plateNames.takeIf { it.isNotEmpty() },
            plateSettings = plateSettings.map { PlateSettings.toOrca(it) }.takeIf { list -> list.any { it.isNotEmpty() } },
        )
        val platePath = "$outPath.plate.json"
        Files.writeText(platePath, PlateJson.encode(plate))
        try {
            val error = bridge.export3mfPlate(
                workDir = workDir,
                platePath = platePath,
                configPath = configPath,
                overrides = null,
                outPath = outPath,
            )
            if (error != null) throw ThreeMfException(ThreeMfException.Reason.Unreadable, error)
            Napier.i(tag = TAG, message = "3MF exported: ${objects.size} objects, ${plateNames.size} plates")
        } finally {
            Files.delete(platePath)
        }
    }

    private companion object {
        const val NO_OBJECTS = "no printable objects"
    }
}

private const val TAG = "NativeThreeMf"
