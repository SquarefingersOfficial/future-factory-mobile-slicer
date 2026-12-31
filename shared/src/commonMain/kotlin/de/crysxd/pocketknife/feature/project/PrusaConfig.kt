package de.crysxd.pocketknife.feature.project

import okio.FileSystem
import okio.Path.Companion.toPath
import okio.buffer
import okio.openZip
import okio.use

/**
 * Orca's 3MF loader reads only the model config of a PrusaSlicer 3MF, not its project config, so the filaments' colours and names come
 * from `Metadata/Slic3r_PE.config` here (`; key = value` lines, values separated by `;`).
 */
internal object PrusaConfig {
    private const val ENTRY = "/Metadata/Slic3r_PE.config"

    /** [info] with the filaments of the file's config filled in; unchanged when the file has none or cannot be read. Blocking. */
    fun enrichFromFile(info: ThreeMfInfo, path: String): ThreeMfInfo = try {
        val text = FileSystem.SYSTEM.openZip(path.toPath()).source(ENTRY.toPath()).buffer().use { it.readUtf8() }
        enrich(info = info, config = text)
    } catch (e: Exception) {
        info
    }

    fun enrich(info: ThreeMfInfo, config: String): ThreeMfInfo {
        val values = config.lines().mapNotNull { line ->
            val body = line.trim().removePrefix(";").trim()
            val eq = body.indexOf('=')
            if (eq <= 0) null else body.substring(0, eq).trim() to body.substring(eq + 1).trim()
        }.toMap()
        fun list(key: String) = values[key]?.split(';')?.map { it.trim().trim('"') }.orEmpty()
        val extruderColours = list("extruder_colour")
        val filamentColours = list("filament_colour")
        val names = list("filament_settings_id")
        val types = list("filament_type")
        val count = maxOf(info.filaments.size, filamentColours.size, names.size)
        if (count == info.filaments.size && filamentColours.isEmpty() && names.isEmpty() && types.isEmpty()) return info
        return info.copy(
            filaments = List(count) { i ->
                val known = info.filaments.getOrNull(i)
                // PrusaSlicer shows the extruder colour when one is set, else the filament's.
                val colour = extruderColours.getOrNull(i)?.takeIf { it.isNotBlank() } ?: filamentColours.getOrNull(i).orEmpty()
                FileFilament(
                    color = known?.color ?: ThreeMfSidecar.parseColor(colour),
                    name = known?.name?.ifBlank { null } ?: names.getOrNull(i).orEmpty(),
                    orcaId = known?.orcaId.orEmpty(),
                    type = known?.type?.ifBlank { null } ?: types.getOrNull(i).orEmpty(),
                )
            },
        )
    }
}
