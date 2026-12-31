package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.core.FilePreferences
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.feature.project.ProjectChanges
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.store.FilamentRepository
import de.crysxd.pocketknife.profiles.store.PrintProfileRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.settings.filament.FilamentSchema
import kotlinx.coroutines.flow.toList

/**
 * Real-engine check of the filament path, shared by the Android instrumented test (`RealEngineTest`) and the
 * debug device check (`PK_DEBUG=engineCheck`, iOS / Android marker file). Slices the built-in cube on the Voron sample printer with
 * a library filament, an edited library filament, a custom filament with Auto fan values and an explicit colour, and asserts that the
 * G-code temperatures follow the filament: `M104 / M109 S<nozzle>` and `M140 / M190 S<bed of the printer's plate>`.
 *
 * @return one report line per scenario; throws [IllegalStateException] on the first violated expectation.
 */
suspend fun runFilamentEngineScenarios(engine: SlicingEngine, library: Library, dir: String): List<String> {
    Files.deleteRecursively(dir)
    Files.mkdirs(dir)
    val preferences = FilePreferences(dir = "$dir/preferences")
    var now = 1L
    val clock = { now++ }
    val printers = PrinterRepository(filesDir = dir, library = library, preferences = preferences, clock = clock)
    val filaments = FilamentRepository(filesDir = dir, library = library, preferences = preferences, clock = clock, printers = printers)
    val profiles = ProjectProfiles(
        printers = printers,
        filaments = filaments,
        prints = PrintProfileRepository(filesDir = dir, library = library, preferences = preferences, clock = clock, printers = printers),
        library = library,
        configDir = "$dir/engine",
    )
    printers.createFromLibrary(LibraryRef(LibraryKind.Machine, "Voron", "Voron 2.4 350 0.4 nozzle")).getOrThrow()
    val base = profiles.newProjectProfiles().getOrThrow()
    // The plate [ProjectProfiles.assemble] slices with when the project has no plate type of its own: the printer's default plate.
    val slicePlate = FilamentSchema.plateOf(printers.profiles.value.first { it.id == base.printerId }.defaultPlate)
    val report = mutableListOf<String>()

    suspend fun slice(name: String, filamentId: String, expect: Expectation): String {
        val resolved = profiles.resolve(base.copy(filamentIds = listOf(filamentId))).getOrThrow()
        val assembled = profiles.assemble(resolved).getOrThrow()
        val out = "$dir/$name.gcode"
        val events = engine.slice(SliceRequest(configPath = assembled.path, overrides = assembled.overrides, outputPath = out)).toList()
        check(events.last() is SliceEvent.Completed) { "$name: no Completed event" }
        val gcode = Files.readText(out).orEmpty()
        val filament = resolved.filaments.first()
        val nozzleFirst = filament["nozzle_temperature_initial_layer"]!!.firstValue()
        val nozzleOther = filament["nozzle_temperature"]!!.firstValue()
        val bedFirst = filament[slicePlate.firstKey]!!.firstValue()
        expect.nozzleFirst?.let { check(nozzleFirst == it) { "$name: resolved nozzle first layer $nozzleFirst, expected $it" } }
        expect.nozzleOther?.let { check(nozzleOther == it) { "$name: resolved nozzle other layers $nozzleOther, expected $it" } }
        expect.bedFirst?.let { check(bedFirst == it) { "$name: resolved bed ${slicePlate.id} $bedFirst, expected $it" } }
        val nozzleTemps = temps(gcode, "M104", "M109")
        val bedTemps = temps(gcode, "M140", "M190")
        check(nozzleFirst.toDouble() in nozzleTemps) { "$name: no M104/M109 S$nozzleFirst in the G-code (found $nozzleTemps)" }
        check(nozzleOther.toDouble() in nozzleTemps) { "$name: no M104/M109 S$nozzleOther in the G-code (found $nozzleTemps)" }
        check(bedFirst.toDouble() in bedTemps) { "$name: no M140/M190 S$bedFirst (plate ${slicePlate.id}) in the G-code (found $bedTemps)" }
        for ((key, value) in expect.configEcho) {
            check(gcode.contains("; $key = $value")) { "$name: G-code config footer lacks '$key = $value'" }
        }
        return "$name ok: plate=${slicePlate.id} nozzle=$nozzleFirst/$nozzleOther bed=$bedFirst temps M104/M109=$nozzleTemps M140/M190=$bedTemps"
    }

    // 1. Library filament, nothing edited: values straight from the library.
    val petg = filaments.compatibleLibraryRefs(base.printerId).getOrThrow().first { it.name.startsWith("Generic PETG") }
    report += slice("library", ProfileRef.formatPreset(petg), Expectation(configEcho = mapOf("filament_type" to "PETG")))

    // 2. Edited library filament: temperatures overridden, one value per plate so the right plate is proven.
    val edited = filaments.createFromLibrary(petg).getOrThrow()
    val plateValues = buildMap {
        FilamentSchema.plates.forEachIndexed { i, plate ->
            put(plate.firstKey, (51 + 2 * i).toString())
            put(plate.otherKey, (52 + 2 * i).toString())
        }
    }
    filaments.update(
        id = edited.id,
        change = ProfileChange(
            name = null,
            defaultPlate = null,
            nozzle = null,
            setValues = plateValues + mapOf("nozzle_temperature_initial_layer" to "233", "nozzle_temperature" to "227"),
            resetKeys = emptySet(),
        ),
    ).getOrThrow()
    val plateFirst = plateValues.getValue(slicePlate.firstKey)
    report += slice("edited", edited.id, Expectation(nozzleFirst = "233", nozzleOther = "227", bedFirst = plateFirst))

    // 3. Custom filament: Auto fan values (-1), an explicit colour and its own temperatures.
    val custom = filaments.createCustom().getOrThrow()
    filaments.update(
        id = custom.id,
        change = ProfileChange(
            name = null,
            defaultPlate = null,
            nozzle = null,
            setValues = mapOf(
                "nozzle_temperature_initial_layer" to "241",
                "nozzle_temperature" to "239",
                "internal_bridge_fan_speed" to "-1",
                "support_material_interface_fan_speed" to "-1",
                "ironing_fan_speed" to "-1",
                "default_filament_colour" to "#3D8BFF",
            ),
            resetKeys = emptySet(),
        ),
    ).getOrThrow()
    report += slice(
        "custom",
        custom.id,
        Expectation(
            nozzleFirst = "241",
            nozzleOther = "239",
            configEcho = mapOf(
                "internal_bridge_fan_speed" to "-1",
                "support_material_interface_fan_speed" to "-1",
                "ironing_fan_speed" to "-1",
                "default_filament_colour" to "#3D8BFF",
            ),
        ),
    )

    // 4. Orca parity keys: the options added to the filament editor are accepted by pk_slice and reach the config.
    val parity = filaments.createFromLibrary(petg).getOrThrow()
    val parityValues = mapOf(
        "pellet_flow_coefficient" to "0.5",
        "adaptive_pressure_advance_overhangs" to "1",
        "adaptive_pressure_advance_bridges" to "0.03",
        "activate_chamber_temp_control" to "1",
        "close_fan_the_first_x_layers" to "0",
        "initial_layer_fan_speed" to "40",
        "additional_cooling_fan_speed" to "50",
        "activate_air_filtration" to "1",
        "during_print_exhaust_fan_speed" to "55",
        "complete_print_exhaust_fan_speed" to "65",
        "filament_adaptive_volumetric_speed" to "0",
    )
    filaments.update(
        id = parity.id,
        change = ProfileChange(name = null, defaultPlate = null, nozzle = null, setValues = parityValues, resetKeys = emptySet()),
    ).getOrThrow()
    report += slice("parity", parity.id, Expectation(configEcho = parityValues))

    // 5. Project changes: a print, a filament and a printer change on top of the saved profiles reach the G-code.
    val changed = base.copy(
        changes = ProjectChanges(
            printer = mapOf("retraction_length" to "2.7"),
            print = mapOf("wall_loops" to "5"),
            filaments = listOf(mapOf("nozzle_temperature_initial_layer" to "236", "nozzle_temperature" to "231")),
        ),
    )
    val resolvedChanged = profiles.resolve(changed).getOrThrow()
    val assembledChanged = profiles.assemble(resolvedChanged).getOrThrow()
    val changedOut = "$dir/project-changes.gcode"
    val changedEvents = engine.slice(SliceRequest(configPath = assembledChanged.path, overrides = assembledChanged.overrides, outputPath = changedOut)).toList()
    check(changedEvents.last() is SliceEvent.Completed) { "project-changes: no Completed event" }
    val changedGcode = Files.readText(changedOut).orEmpty()
    for (echo in listOf("wall_loops = 5", "retraction_length = 2.7")) {
        check(changedGcode.contains("; $echo")) { "project-changes: G-code config footer lacks '$echo'" }
    }
    check(236.0 in temps(changedGcode, "M104", "M109") && 231.0 in temps(changedGcode, "M104", "M109")) { "project-changes: filament temperatures 236 / 231 missing" }
    report += "project-changes ok: wall_loops=5 retraction_length=2.7 nozzle=236/231"
    return report
}

private class Expectation(
    val nozzleFirst: String? = null,
    val nozzleOther: String? = null,
    val bedFirst: String? = null,
    val configEcho: Map<String, String> = emptyMap(),
)

/** `S` values of every line starting with one of [commands] (`M104 S220`, `M109 S220.0 T0`). */
private fun temps(gcode: String, vararg commands: String): Set<Double> =
    gcode.lineSequence()
        .map { it.trim() }
        .filter { line -> commands.any { line == it || line.startsWith("$it ") } }
        .mapNotNull { line -> line.split(' ').firstOrNull { it.startsWith("S") }?.drop(1)?.toDoubleOrNull() }
        .toSet()
