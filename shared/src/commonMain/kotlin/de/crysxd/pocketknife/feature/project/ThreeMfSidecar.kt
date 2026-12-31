package de.crysxd.pocketknife.feature.project

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The JSON the engine writes next to `pk_load_3mf`'s manifest (`<manifest>.json`, see pocketknife.h). */
internal class ThreeMfSidecar(
    val info: ThreeMfInfo,
    /** Parts per merged object mesh path (what the manifest lines name). */
    val partsByMesh: Map<String, List<ImportedPart>>,
    /** Plate names in plate order; empty when the file has no plate data. */
    val plateNames: List<String> = emptyList(),
    /** Plate settings per plate as Orca values (`plate_settings`, see pocketknife.h); empty when the file has none. */
    val plateSettings: List<Map<String, String>> = emptyList(),
    /** Paint per merged object mesh path (an object of exactly one part: the engine repeats its part's paint on the object entry). */
    val paintByMesh: Map<String, ImportedPaint> = emptyMap(),
) {
    companion object {
        /**
         * Null for text that is not the engine's sidecar (the old engine, a broken file): the import goes on without parts. [outDir] = the folder
         * the engine wrote the meshes and paint files to (the paint entries carry names relative to it).
         */
        fun parse(text: String, outDir: String = ""): ThreeMfSidecar? = try {
            val root = Json.parseToJsonElement(text).jsonObject
            fun str(o: JsonObject, key: String) = o[key]?.jsonPrimitive?.content.orEmpty()
            val filaments = (root["filaments"] as? JsonArray).orEmpty().map { it.jsonObject }.map { f ->
                FileFilament(color = parseColor(str(f, "color")), name = str(f, "name"), orcaId = str(f, "id"), type = str(f, "type"))
            }
            fun file(name: String) = if (name.isEmpty()) null else if (outDir.isEmpty() || name.startsWith("/")) name else "$outDir/$name"
            fun paintOf(o: JsonObject) = ImportedPaint(
                color = file(str(o, "colorPaint")),
                support = file(str(o, "supportPaint")),
                seam = file(str(o, "seamPaint")),
                colorFilaments = (o["paintFilaments"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.intOrNull },
            )
            val objectEntries = (root["objects"] as? JsonArray).orEmpty().map { it.jsonObject }
            val parts = objectEntries.associate { o ->
                str(o, "stl") to (o["parts"] as? JsonArray).orEmpty().map { it.jsonObject }.map { p ->
                    ImportedPart(name = str(p, "name"), meshPath = str(p, "stl"), extruder = p["extruder"]?.jsonPrimitive?.int ?: 1, paint = paintOf(p))
                }
            }
            val paint = objectEntries.associate { o -> str(o, "stl") to paintOf(o) }.filterValues { it.any }
            ThreeMfSidecar(
                info = ThreeMfInfo(
                    source = when (str(root, "source")) {
                        "bambu" -> ThreeMfSource.Bambu
                        "orca" -> ThreeMfSource.Orca
                        "prusa" -> ThreeMfSource.Prusa
                        else -> ThreeMfSource.Other
                    },
                    application = str(root, "application"),
                    origin = str(root, "origin"),
                    painted = root["painted"]?.jsonPrimitive?.boolean ?: false,
                    skippedVolumes = root["skipped_volumes"]?.jsonPrimitive?.int ?: 0,
                    filaments = filaments,
                    paintFilaments = (root["paintFilaments"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.intOrNull },
                    paintClamped = root["paintClamped"]?.jsonPrimitive?.boolean ?: false,
                    paintDropped = root["paintDropped"]?.jsonPrimitive?.intOrNull ?: 0,
                ),
                partsByMesh = parts,
                plateNames = (root["plates"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content },
                plateSettings = (root["plate_settings"] as? JsonArray).orEmpty().map { plate ->
                    plate.jsonObject.mapValues { it.value.jsonPrimitive.content }
                },
                paintByMesh = paint,
            )
        } catch (e: Exception) {
            null
        }

        /** "#RRGGBB" / "#RRGGBBAA" (Orca writes the alpha last) -> 0xFFRRGGBB, null for anything else. */
        fun parseColor(text: String): Long? {
            val hex = text.trim().removePrefix("#")
            if (hex.length != 6 && hex.length != 8) return null
            val rgb = hex.take(6).toLongOrNull(16) ?: return null
            return 0xFF000000L or rgb
        }
    }
}
