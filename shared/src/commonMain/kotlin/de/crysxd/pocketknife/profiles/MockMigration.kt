package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.feature.project.ProjectRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.resultOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * AC15: the mock printers referenced by existing projects become custom printers with the mock's bed and
 * nozzle; the id map (mock id -> new id / `lib:` ref) goes into [Preferences.mockMigrationMap] for the project v1 -> v2 reader.
 * Runs once ([Preferences.mockMigrationDone]); a failure leaves nothing marked done and is retried next launch. A printer created
 * by an earlier attempt is reused by name, so a retry never duplicates.
 */
class MockMigration(
    private val printers: PrinterRepository,
    private val projects: ProjectRepository,
    private val preferences: Preferences,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun run(): Result<Unit> = resultOf {
        if (preferences.mockMigrationDone) return@resultOf
        printers.load().getOrThrow()
        val referenced = withContext(io) { projects.list() }.mapNotNull { it.printerId }.toSet()
        val ids = LegacyMocks.libraryIds.toMutableMap()
        for (mock in LegacyMocks.printers) {
            if (mock.id !in referenced) continue
            val existing = printers.profiles.value.firstOrNull { it.isCustom && it.name == mock.name }
            ids[mock.id] = existing?.id ?: create(mock)
        }
        preferences.mockMigrationMap = Json.encodeToString<Map<String, String>>(ids)
        preferences.mockMigrationDone = true
    }

    private suspend fun create(mock: LegacyMocks.Printer): String {
        val created = printers.createCustom().getOrThrow()
        try {
            val area = "0x0,${mock.width}x0,${mock.width}x${mock.depth},0x${mock.depth}"
            printers.update(
                id = created.id,
                change = ProfileChange(
                    name = mock.name,
                    defaultPlate = null,
                    nozzle = mock.nozzle,
                    setValues = mapOf(
                        "printable_area" to area,
                        "printable_height" to mock.height.toString(),
                        "nozzle_diameter" to mock.nozzle,
                    ),
                    resetKeys = emptySet(),
                ),
            ).getOrThrow()
        } catch (e: Exception) {
            printers.delete(created.id)
            throw e
        }
        return created.id
    }

    companion object {
        /** The id map for [de.crysxd.pocketknife.feature.project.FileProjectRepository]; empty before the migration ran. */
        fun idsOf(preferences: Preferences): Map<String, String> =
            preferences.mockMigrationMap?.let { runCatching { Json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()
    }
}
