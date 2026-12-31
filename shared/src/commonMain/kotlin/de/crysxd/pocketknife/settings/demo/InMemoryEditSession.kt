package de.crysxd.pocketknife.settings.demo

import de.crysxd.pocketknife.settings.editor.EditSession
import de.crysxd.pocketknife.settings.schema.ProfileFacts
import de.crysxd.pocketknife.settings.schema.ProfileSource

/** [EditSession] over plain maps for the demo editor and tests; [failure] makes the next saves fail. */
internal class InMemoryEditSession(
    override val title: String,
    override val caption: String,
    override val name: String,
    override val base: Map<String, String>?,
    override val current: Map<String, String>,
    override val facts: ProfileFacts,
    var failure: Throwable? = null,
) : EditSession {
    class Saved(val changes: Map<String, String>, val name: String)

    val saved = mutableListOf<Saved>()

    override suspend fun save(changes: Map<String, String>, name: String): Result<Unit> {
        failure?.let { return Result.failure(it) }
        saved += Saved(changes = changes, name = name)
        return Result.success(Unit)
    }

    companion object {
        /** Raw values as the Orca library flattens them (arrays comma joined). */
        val libraryBase: Map<String, String> = mapOf(
            "printable_area" to "0x0,220x0,220x220,0x220",
            "bed_exclude_area" to "0x0",
            "printable_height" to "250",
            "gcode_flavor" to "marlin2",
            "machine_max_speed_x" to "500,200",
            "use_firmware_retraction" to "0",
            "nozzle_diameter" to "0.4",
            "line_width" to "0.45",
            "layer_height" to "0.20",
            "sparse_infill_density" to "15%",
            "sparse_infill_pattern" to "grid",
            "brim_type" to "no_brim",
            "brim_width" to "5",
            "enable_prime_tower" to "0",
            "ironing_fan_speed" to "-1",
            "filament_colour" to "#f2754e",
            "machine_start_gcode" to "G28\nM104 S[nozzle_temperature_initial_layer]",
            "machine_end_gcode" to "",
        )

        private fun facts(source: ProfileSource) =
            ProfileFacts(source = source, nozzleDiameter = 0.4, activePlate = null, extra = emptyMap())

        /** Library based profile: base = library, current = base + [overrides]. */
        fun library(overrides: Map<String, String> = emptyMap(), base: Map<String, String> = libraryBase): InMemoryEditSession =
            InMemoryEditSession(
                title = "Demo printer",
                caption = "Library profile",
                name = "Demo printer",
                base = base,
                current = base + overrides,
                facts = facts(ProfileSource.Library),
            )

        /** Custom profile: no base, no modified / reset. */
        fun custom(values: Map<String, String> = libraryBase): InMemoryEditSession =
            InMemoryEditSession(
                title = "My printer",
                caption = "Custom profile",
                name = "My printer",
                base = null,
                current = values,
                facts = facts(ProfileSource.Custom),
            )
    }
}
