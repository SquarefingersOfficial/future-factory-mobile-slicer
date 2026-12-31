package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.feature.project.FlushSettings
import kotlinx.serialization.json.JsonObject
import de.crysxd.pocketknife.profiles.library.ValueSerializer
import kotlinx.serialization.json.JsonPrimitive

/** The engine config of a project: [path] is a JSON object file (`key: "Orca serialized value"`) for `SliceRequest` / `ThreeMf.export`. */
class AssembledConfig(
    val path: String,
    val resolved: ResolvedProfiles,
    /** Reserved engine override lines (`pk_is_bbl_printer`), pass them as `SliceRequest.overrides`. */
    val overrides: Map<String, String> = emptyMap(),
)

/**
 * AC19: merges printer + filament slot 0 + print config (+ [projectKeys]) into one file in the cache. The three key sets are
 * disjoint (asserted by a test over the whole library), so the merge order only matters for a bookkeeping key that slipped through;
 * print wins. Identical content reuses the same file; older files are pruned. Blocking, call from IO.
 */
internal class ConfigAssembler(
    private val dir: String,
    private val now: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
) {
    fun write(resolved: ResolvedProfiles, slotColors: List<Long> = emptyList(), flush: FlushSettings? = null): String {
        val text = JsonObject(merge(resolved, slotColors, flush).entries.sortedBy { it.key }.associate { it.key to JsonPrimitive(it.value) }).toString()
        Files.mkdirs(dir)
        val hash = fnv1a(text)
        val existing = Files.list(dir).firstOrNull { it.endsWith("-$hash.json") }
        if (existing != null && Files.readText(existing) == text) return existing
        val path = "$dir/config-${now().toString().padStart(15, '0')}-$hash.json"
        val temp = "$path.tmp"
        Files.writeText(path = temp, text = text)
        Files.move(from = temp, to = path)
        prune(keep = path)
        return path
    }

    private fun prune(keep: String) {
        Files.list(dir)
            .filter { it.substringAfterLast('/').startsWith("config-") && it.endsWith(".json") }
            .sorted()
            .dropLast(KEEP)
            .filter { it != keep }
            .forEach { Files.delete(it) }
    }

    companion object {
        private const val KEEP = 5

        /**
         * Keys every preset kind carries (empty `inherits`, the `compatible_*` lists); AC19 drops them from the merged file. The
         * engine needs none of them (they only matter for Orca's preset selection).
         */
        internal val BOOKKEEPING = setOf(
            "inherits",
            "compatible_printers",
            "compatible_printers_condition",
            "compatible_prints",
            "compatible_prints_condition",
        )

        /**
         * One filament: exactly the single-filament config of before (multi-color spec AC27). Several: Orca's N-filament merge
         * ([FilamentMerge], == `PresetBundle::full_config(false)`) with the slot colours ([slotColors], ARGB per slot; missing = the
         * filament's colour). `filament_ids` stay empty: the library does not expose Orca's `filament_id` yet (the Orca CLI writes them
         * empty too). The engine computes the flush matrix from the colours (pk_flush.cpp).
         */
        fun merge(resolved: ResolvedProfiles, slotColors: List<Long> = emptyList(), flush: FlushSettings? = null): Map<String, String> {
            if (resolved.filaments.size <= 1) {
                return (resolved.printer + resolved.filaments.firstOrNull().orEmpty() + resolved.print).filterKeys { it !in BOOKKEEPING } +
                    projectKeys(resolved)
            }
            val n = resolved.filaments.size
            val colours = List(n) { i -> FilamentColors.hex(slotColors.getOrNull(i) ?: FilamentColors.of(resolved.filaments[i])) }
            val names = List(n) { i -> resolved.names.filaments.getOrNull(i)?.name.orEmpty() }
            val nozzles = resolved.printer["nozzle_diameter"]?.split(',')?.size?.coerceAtLeast(1) ?: 1
            return (resolved.printer + FilamentMerge.filaments(resolved.filaments) + resolved.print).filterKeys { it !in BOOKKEEPING } +
                FilamentMerge.projectKeys(colours = colours, filamentNames = names, filamentIds = List(n) { "" }, nozzles = nozzles) +
                flushKeys(flush = flush, n = n, nozzles = nozzles) +
                buildMap {
                    if (resolved.names.printer.isNotEmpty()) put("printer_settings_id", ValueSerializer.escapeString(resolved.names.printer))
                    if (resolved.names.print.isNotEmpty()) put("print_settings_id", ValueSerializer.escapeString(resolved.names.print))
                }
        }

        /**
         * The project's flushing volumes (AC47 to AC52): the multiplier per nozzle, and the matrix once the user edited it (the engine then gets
         * `pk_flush_auto = 0`, see [engineOverrides]). Nothing for the default (auto, the profile's multiplier).
         */
        internal fun flushKeys(flush: FlushSettings?, n: Int, nozzles: Int): Map<String, String> {
            if (flush == null) return emptyMap()
            return buildMap {
                flush.multiplier?.let { m -> put("flush_multiplier", FlushSettings.text(List(nozzles) { m.getOrNull(it) ?: m.lastOrNull() ?: 1.0 })) }
                if (flush.usesMatrix(n, nozzles)) put("flush_volumes_matrix", FlushSettings.text(flush.matrix.orEmpty()))
            }
        }

        /**
         * Keys desktop Orca writes from the project, not from a preset (found by comparing G-code): the filament colour (else the
         * engine default orange ends up in the G-code, which hosts use for previews) and the names of the three presets.
         */
        internal fun projectKeys(resolved: ResolvedProfiles): Map<String, String> {
            val colour = FilamentColors.hex(FilamentColors.of(resolved.filaments.firstOrNull().orEmpty()))
            val filamentName = resolved.names.filaments.firstOrNull()?.name.orEmpty()
            return buildMap {
                put("filament_colour", ValueSerializer.escapeStrings(listOf(colour)))
                put("extruder_colour", ValueSerializer.escapeStrings(listOf(colour)))
                if (resolved.names.printer.isNotEmpty()) put("printer_settings_id", ValueSerializer.escapeString(resolved.names.printer))
                if (resolved.names.print.isNotEmpty()) put("print_settings_id", ValueSerializer.escapeString(resolved.names.print))
                if (filamentName.isNotEmpty()) put("filament_settings_id", ValueSerializer.escapeStrings(listOf(filamentName)))
            }
        }

        /**
         * Engine overrides outside the config file. Orca's GUI marks the print as a Bambu printer (`Print::is_BBL_printer`) for the BBL
         * vendor: Bambu G-code dialect and the relative-E validation rule. The library
         * presets of that vendor carry `printer_model = "Bambu Lab ..."`; custom printers have no `printer_model`.
         */
        fun engineOverrides(resolved: ResolvedProfiles, flush: FlushSettings? = null): Map<String, String> = buildMap {
            if (isBblPrinter(resolved.printer)) put(IS_BBL_KEY, "1")
            val n = resolved.filaments.size
            val nozzles = resolved.printer["nozzle_diameter"]?.split(',')?.size?.coerceAtLeast(1) ?: 1
            if (n > 1 && flush?.usesMatrix(n, nozzles) == true) put(FLUSH_AUTO_KEY, "0")
        }

        internal fun isBblPrinter(printer: Map<String, String>): Boolean = printer["printer_model"].orEmpty().startsWith("Bambu Lab")

        /** Reserved override line of `pk_slice` (native/pocketknife/pocketknife.h). */
        internal const val IS_BBL_KEY = "pk_is_bbl_printer"

        /** Reserved override: `0` = the engine uses the config's `flush_volumes_matrix` instead of computing it from the colours. */
        internal const val FLUSH_AUTO_KEY = "pk_flush_auto"

        /** 64 bit FNV-1a of the UTF-8 text as 16 hex digits (the common source set has no SHA-1; this is a cache key, not security). */
        internal fun fnv1a(text: String): String {
            var hash = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
            for (byte in text.encodeToByteArray()) {
                hash = (hash xor (byte.toLong() and 0xff)) * 0x100000001b3L
            }
            return hash.toULong().toString(16).padStart(16, '0')
        }
    }
}
