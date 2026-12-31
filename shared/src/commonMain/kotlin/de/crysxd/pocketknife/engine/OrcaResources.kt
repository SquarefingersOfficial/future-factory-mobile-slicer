package de.crysxd.pocketknife.engine

import de.crysxd.pocketknife.core.Files
import io.github.aakira.napier.Napier

/**
 * Data files libslic3r reads from `<workDir>/resources` while slicing. The engine points Orca's resources dir at
 * that folder (`setup_dirs` in native/pocketknife/pocketknife.cpp) but nothing else lives there, so each file Orca
 * needs during a slice is written here.
 *
 * - `info/nozzle_info.json`: nozzle hardness (HRC) per nozzle type, read by `Print::get_hrc_by_nozzle_type` for
 *   the "nozzle too soft for this filament" check. Missing, Orca logs a json parse_error on the first slice and
 *   falls back to a built-in table without `E3D`.
 * - `flush/flush_data_*.txt`: Orca's colour flush data ([OrcaFlushData]) for the flush volume matrix of a multi-filament slice
 *   (native/pocketknife/pk_flush.cpp). Missing, the matrix falls back to the colour formula without the measured data.
 *
 * Contents are copied from Orca's `resources/` at the pinned tag (native/setup-orca.sh `ORCA_TAG`, now v2.5.5).
 * Re-check them when the tag is bumped.
 */
internal object OrcaResources {

    private const val TAG = "OrcaResources"

    val files: Map<String, String> = mapOf(
        "info/nozzle_info.json" to """
            {
            	"version": "1.0.0.3",
            	"nozzle_hrc": {
            		"hardened_steel": 55,
            		"stainless_steel": 20,
            		"tungsten_carbide": 85,
            		"brass": 2,
            		"E3D": 55,
            		"undefine": 0
            	}
            }
        """.trimIndent() + "\n",
        "flush/flush_data_standard.txt" to OrcaFlushData.STANDARD,
        "flush/flush_data_dual_standard.txt" to OrcaFlushData.DUAL_STANDARD,
        "flush/flush_data_dual_highflow.txt" to OrcaFlushData.DUAL_HIGHFLOW,
    )

    /** Writes missing or outdated files. Never fails a slice: Orca has fallbacks for all of them. */
    fun install(workDir: String) {
        for ((relative, content) in files) {
            val path = "$workDir/resources/$relative"
            try {
                if (Files.readText(path) == content) continue
                Files.mkdirs(path.substringBeforeLast('/'))
                Files.writeText(path, content)
                Napier.i(tag = TAG, message = "Engine resource written: $relative")
            } catch (e: Exception) {
                Napier.w(tag = TAG, message = "Engine resource not written: $relative", throwable = e)
            }
        }
    }
}
