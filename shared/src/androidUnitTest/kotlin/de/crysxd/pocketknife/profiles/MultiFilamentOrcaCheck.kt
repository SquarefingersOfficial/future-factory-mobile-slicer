package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.TestPaths
import de.crysxd.pocketknife.profiles.library.FileLibraryAssets
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Our N-filament merge ([FilamentMerge]) against Orca's `full_config(false)` from
 * `pk_dump_presets --full-config` dumps in env `PK_MM_DIR` (scratch, never committed). Prints every differing key, grouped:
 * keys that also differ for a single filament (pre-existing, already covered by the G-code comparison) vs new ones.
 */
class MultiFilamentOrcaCheck {
    @Test
    fun `multi filament merge vs Orca`() {
        val dir = System.getenv("PK_MM_DIR")
        assumeTrue("PK_MM_DIR not set", !dir.isNullOrBlank())
        val library = Library(FileLibraryAssets("${TestPaths.REPO_ROOT}/tools/profiles/dist/library"))
        val files = File(dir!!).listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedBy { it.name }
        val report = StringBuilder()
        for (file in files) {
            val root = Json.parseToJsonElement(file.readText()).jsonObject
            val vendor = root.getValue("vendor").jsonPrimitive.content
            val orca = root.getValue("config").jsonObject.mapValues { it.value.jsonPrimitive.content }
            fun resolve(kind: LibraryKind, name: String) = library.resolve(LibraryRef(kind, vendor, name)).getOrElse {
                // filaments from OrcaFilamentLibrary
                library.resolve(LibraryRef(kind, "OrcaFilamentLibrary", name)).getOrThrow()
            }
            val printer = resolve(LibraryKind.Machine, root.getValue("printer").jsonPrimitive.content)
            val print = resolve(LibraryKind.Process, root.getValue("process").jsonPrimitive.content)
            val presetNames = root.getValue("filament_presets").jsonArray.map { it.jsonPrimitive.content }
            val filaments = presetNames.map { resolve(LibraryKind.Filament, it) }
            // Colours from Orca's result (the dump pads tool changers); filament ids from Orca too: our Flattener drops `filament_id`.
            val colours = orca.getValue("filament_colour").split(';')
            val ids = orca.getValue("filament_ids").split(';')
            val nozzles = printer.getValue("nozzle_diameter").split(',').size
            val ours = (printer + FilamentMerge.filaments(filaments) + print).filterKeys { it !in ConfigAssembler.BOOKKEEPING } +
                FilamentMerge.projectKeys(colours = colours, filamentNames = presetNames, filamentIds = ids, nozzles = nozzles) +
                mapOf(
                    "printer_settings_id" to root.getValue("printer").jsonPrimitive.content,
                    "print_settings_id" to root.getValue("process").jsonPrimitive.content,
                )

            val differing = orca.keys.filter { it in ours && ours[it] != orca[it] }.sorted()
            val onlyOrca = orca.keys.filter { it !in ours }.sorted()
            val onlyOurs = ours.keys.filter { it !in orca }.sorted()
            report.appendLine("== ${file.name}: ${presetNames.size} filaments, ${orca.size} Orca keys, ${ours.size} ours, ${differing.size} differ")
            for (k in differing) report.appendLine("  DIFF $k\n    orca: ${orca[k]?.take(160)}\n    ours: ${ours[k]?.take(160)}")
            report.appendLine("  only in Orca (${onlyOrca.size}): ${onlyOrca.joinToString(" ") { "$it=${orca[it]?.take(40)}" }}")
            report.appendLine("  only in ours (${onlyOurs.size}): ${onlyOurs.joinToString(" ")}")
        }
        File(dir, "report.txt").writeText(report.toString())
        println(report)
    }
}
