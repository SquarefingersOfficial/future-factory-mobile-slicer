package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.feature.project.ProfileNames
import de.crysxd.pocketknife.feature.project.ProjectFile
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.store.P2S
import de.crysxd.pocketknife.profiles.store.Repos
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Profiles.md AC12, AC13 (file side), AC19 on [ConfigAssembler] / [ProjectProfiles.assemble]. */
class ConfigAssemblerTest {
    private val repos = Repos(library = sharedTestLibrary)
    private val profiles = ProjectProfiles(
        printers = repos.printers, filaments = repos.filaments, prints = repos.prints, library = repos.library, configDir = "${repos.root}/engine",
    )

    private val bookkeeping = ConfigAssembler.BOOKKEEPING

    @Test
    fun `AC19 key sets of printer filament and print configs are disjoint over the whole library defaults`() {
        val defaults = repos.library.defaults().getOrThrow()
        val machine = defaults.forKind(LibraryKind.Machine).keys
        val filament = defaults.forKind(LibraryKind.Filament).keys
        val process = defaults.forKind(LibraryKind.Process).keys
        val overlaps = mapOf(
            "machine/filament" to machine.intersect(filament),
            "machine/process" to machine.intersect(process),
            "filament/process" to filament.intersect(process),
        ).mapValues { (_, keys) -> keys - bookkeeping }
        assertTrue(overlaps.values.all { it.isEmpty() }, "overlapping keys: $overlaps")
    }

    @Test
    fun `AC19 the merged config drops bookkeeping keys and keeps every other key once`() = runTest {
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        val resolved = profiles.resolve(project(printer.id), snapshots = null).getOrThrow()
        val filament = resolved.filaments.single()
        val overlap = resolved.printer.keys.intersect(filament.keys) + resolved.printer.keys.intersect(resolved.print.keys) +
            filament.keys.intersect(resolved.print.keys)
        assertEquals(emptySet(), overlap - bookkeeping, "resolved configs overlap outside the bookkeeping keys")
        val merged = ConfigAssembler.merge(resolved)
        assertTrue(merged.keys.none { it in bookkeeping })
        val all = resolved.printer.keys + filament.keys + resolved.print.keys
        assertEquals(all.filterNot { it in bookkeeping }.toSet() + "filament_colour", merged.keys)
        assertEquals(resolved.print["layer_height"], merged["layer_height"])
    }

    @Test
    fun `the merged config carries the filament colour and the preset names like desktop Orca`() = runTest {
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        val resolved = profiles.resolve(project(printer.id), snapshots = null).getOrThrow()
        val merged = ConfigAssembler.merge(resolved)
        val colour = FilamentColors.hex(FilamentColors.of(resolved.filaments.single()))
        assertEquals(colour, merged["filament_colour"])
        assertEquals(colour, merged["extruder_colour"])
        assertEquals(resolved.names.printer, merged["printer_settings_id"])
        assertEquals(resolved.names.print, merged["print_settings_id"])
        val filamentName = resolved.names.filaments.single().name
        assertEquals(if (' ' in filamentName) "\"$filamentName\"" else filamentName, merged["filament_settings_id"])
    }

    @Test
    fun `AC12 the assembled config is one JSON file of string values in the cache`() = runTest {
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        val resolved = profiles.resolve(project(printer.id), snapshots = null).getOrThrow()
        val assembled = profiles.assemble(resolved).getOrThrow()
        assertTrue(assembled.path.startsWith("${repos.root}/engine/"), "in the cache dir, never the project folder")
        val json = Json.parseToJsonElement(Files.readText(assembled.path)!!).jsonObject
        // The project's effective plate (nozzle-and-plate AC11) is part of the config: here the printer's default plate.
        val plate = repos.printers.profiles.value.single().defaultPlate!!
        assertEquals(ConfigAssembler.merge(resolved.copy(printer = resolved.printer + ("curr_bed_type" to plate))), json.mapValues { it.value.jsonPrimitive.content })
        assertTrue(json.values.all { it.jsonPrimitive.isString })
    }

    @Test
    fun `AC12 identical content reuses the file and old files are pruned`() = runTest {
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        val resolved = profiles.resolve(project(printer.id), snapshots = null).getOrThrow()
        val first = profiles.assemble(resolved).getOrThrow().path
        assertEquals(first, profiles.assemble(resolved).getOrThrow().path)
        val other = resolved.copy(print = resolved.print + ("layer_height" to "0.3"))
        assertNotEquals(first, profiles.assemble(other).getOrThrow().path)
        repeat(8) { i -> profiles.assemble(resolved.copy(print = resolved.print + ("layer_height" to "0.${i + 4}"))).getOrThrow() }
        assertEquals(5, Files.list("${repos.root}/engine").size)
    }

    @Test
    fun `AC13 the 3MF export gets the assembled file with the project values`() = runTest {
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        val resolved = profiles.resolve(project(printer.id), snapshots = null).getOrThrow()
        val text = Files.readText(profiles.assemble(resolved).getOrThrow().path)!!
        val json: JsonObject = Json.parseToJsonElement(text).jsonObject
        assertEquals(resolved.print["layer_height"], json["layer_height"]?.jsonPrimitive?.content)
        assertEquals(resolved.printer["printable_area"], json["printable_area"]?.jsonPrimitive?.content)
        assertEquals(resolved.filaments.single()["filament_type"], json["filament_type"]?.jsonPrimitive?.content)
    }

    @Test
    fun `AC12 Bambu Lab library printers get the reserved pk_is_bbl_printer override and no G92 shim`() = runTest {
        val bbl = repos.printers.createFromLibrary(P2S).getOrThrow()
        val resolved = profiles.resolve(project(bbl.id), snapshots = null).getOrThrow()
        assertEquals(mapOf("pk_is_bbl_printer" to "1"), ConfigAssembler.engineOverrides(resolved))
        assertEquals(resolved.printer["layer_change_gcode"], ConfigAssembler.merge(resolved)["layer_change_gcode"])
        assertEquals(mapOf("pk_is_bbl_printer" to "1"), profiles.assemble(resolved).getOrThrow().overrides)
        // Other vendors and custom printers: no override.
        assertEquals(emptyMap(), ConfigAssembler.engineOverrides(resolved.copy(printer = resolved.printer - "printer_model")))
    }

    private fun project(printerId: String) = ProjectFile(
        id = "p", name = "n", createdAt = 1, modifiedAt = 1, printerId = printerId,
        printProfileId = ProfileRef.formatPreset(LibraryRef(LibraryKind.Process, "BBL", "0.20mm Standard @BBL P2S")),
        filamentIds = listOf(ProfileRef.formatPreset(de.crysxd.pocketknife.profiles.library.Library.SEED_FILAMENT)),
        profileNames = ProfileNames(), plates = listOf(de.crysxd.pocketknife.feature.project.ProjectPlate(id = "pl", name = "Plate 1")),
    )
}
