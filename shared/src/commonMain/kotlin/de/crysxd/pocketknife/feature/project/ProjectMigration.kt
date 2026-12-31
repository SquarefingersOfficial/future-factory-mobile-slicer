package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.profiles.LegacyMocks
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * `project.json` v1 -> v2, pure. [ids] = mock id -> new id / `lib:` ref (written by the mock migration,
 * empty when it did not run). Unknown ids stay as they are; they fall back when the project is opened.
 * No `profiles.json` is created here (the first save / slice does).
 */
internal fun migrateProjectV1(root: JsonObject, ids: Map<String, String>): JsonObject {
    val printer = root["printerId"]?.jsonPrimitive?.content.orEmpty()
    val process = root["processId"]?.jsonPrimitive?.content.orEmpty()
    val filaments = root["filamentIds"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
    val names = ProfileNames(
        printer = LegacyMocks.printers.firstOrNull { it.id == printer }?.name ?: printer,
        print = if (process == LegacyMocks.PROCESS_ID) LegacyMocks.processRef.name else process,
        filaments = filaments.map { id ->
            val mock = LegacyMocks.filaments.firstOrNull { it.id == id }
            FilamentLabel(name = mock?.name ?: id, color = mock?.color ?: UNKNOWN_COLOR)
        },
    )
    val out = root.toMutableMap()
    out.remove("processId")
    out["formatVersion"] = JsonPrimitive(2)
    out["printerId"] = JsonPrimitive(ids[printer] ?: printer)
    out["printProfileId"] = JsonPrimitive(ids[process] ?: process)
    out["filamentIds"] = JsonArray(filaments.map { JsonPrimitive(ids[it] ?: it) })
    out["profileNames"] = Json.encodeToJsonElement(ProfileNames.serializer(), names)
    return JsonObject(out)
}

private const val UNKNOWN_COLOR = 0xFF9AA0A6

/**
 * `project.json` v2 -> v3 (multi-plate AC22), pure: the top-level objects, prime tower and layer items move into one plate
 * "Plate 1"; `currentPlate` 0, empty clipboard.
 */
internal fun migrateProjectV2(root: JsonObject): JsonObject {
    val plate = mutableMapOf<String, JsonElement>(
        "id" to JsonPrimitive(MIGRATED_PLATE_ID),
        "name" to JsonPrimitive(Strings.Plates.defaultName(n = 1)),
        "objects" to (root["objects"] ?: JsonArray(emptyList())),
    )
    root["primeTower"]?.let { plate["primeTower"] = it }
    root["layerItems"]?.let { plate["layerItems"] = it }
    val out = root.toMutableMap()
    out.remove("objects")
    out.remove("primeTower")
    out.remove("layerItems")
    out["formatVersion"] = JsonPrimitive(3)
    out["plates"] = JsonArray(listOf(JsonObject(plate)))
    out["currentPlate"] = JsonPrimitive(0)
    return JsonObject(out)
}

internal const val MIGRATED_PLATE_ID = "plate1"
