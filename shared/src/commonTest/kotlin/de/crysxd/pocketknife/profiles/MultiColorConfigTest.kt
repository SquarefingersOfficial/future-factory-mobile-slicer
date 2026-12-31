package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.feature.project.FilamentLabel
import de.crysxd.pocketknife.feature.project.FlushSettings
import de.crysxd.pocketknife.feature.project.ProfileNames
import de.crysxd.pocketknife.feature.project.ProjectFile
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.store.P2S
import de.crysxd.pocketknife.profiles.store.Repos
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** multi-color spec AC24 / AC27 on [ConfigAssembler.merge] (the full Orca comparison is MultiFilamentOrcaCheck, env-gated). */
class MultiColorConfigTest {
    private val repos = Repos(library = sharedTestLibrary)
    private val profiles = ProjectProfiles(
        printers = repos.printers, filaments = repos.filaments, prints = repos.prints, library = repos.library, configDir = "${repos.root}/engine",
    )

    private suspend fun single(): ResolvedProfiles {
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        val project = ProjectFile(
            id = "p", name = "n", createdAt = 1, modifiedAt = 1, printerId = printer.id,
            printProfileId = ProfileRef.formatPreset(LibraryRef(LibraryKind.Process, "BBL", "0.20mm Standard @BBL P2S")),
            filamentIds = listOf(ProfileRef.formatPreset(de.crysxd.pocketknife.profiles.library.Library.SEED_FILAMENT)),
            profileNames = ProfileNames(), plates = listOf(de.crysxd.pocketknife.feature.project.ProjectPlate(id = "pl", name = "Plate 1")),
        )
        return profiles.resolve(project, snapshots = null).getOrThrow()
    }

    private fun two(resolved: ResolvedProfiles): ResolvedProfiles {
        val f = resolved.filaments.single()
        return resolved.copy(
            filaments = listOf(f, f),
            names = resolved.names.copy(filaments = listOf(FilamentLabel("A", 0xFFFF0000), FilamentLabel("B", 0xFF00AE42))),
        )
    }

    @Test
    fun `AC27 one slot merges exactly as before and ignores slot colours`() = runTest {
        val resolved = single()
        assertEquals(ConfigAssembler.merge(resolved), ConfigAssembler.merge(resolved, slotColors = listOf(0xFF123456)))
        assertFalse("filament_self_index" in ConfigAssembler.merge(resolved))
    }

    @Test
    fun `AC24 two slots give N-sized filament arrays with the slot colours and names`() = runTest {
        val merged = ConfigAssembler.merge(two(single()), slotColors = listOf(0xFFFF0000, 0xFF00AE42))
        assertEquals("#FF0000;#00AE42", merged["filament_colour"])
        assertEquals("A;B", merged["filament_settings_id"])
        assertEquals(2, merged.getValue("filament_diameter").split(',').size)
        assertEquals("1,1", merged["filament_map"])
        // Placeholder matrix of the right size; the engine replaces it with Orca's colour-based one (pk_flush.cpp).
        assertEquals(4, merged.getValue("flush_volumes_matrix").split(',').size)
    }

    @Test
    fun `AC52 an edited flush matrix goes into the config with pk_flush_auto 0 and auto sends only the multiplier`() = runTest {
        val resolved = two(single())
        val edited = FlushSettings(auto = false, matrix = listOf(0.0, 1667.0, 201.0, 0.0), multiplier = listOf(0.4))
        val merged = ConfigAssembler.merge(resolved, flush = edited)
        assertEquals("0,1667,201,0", merged["flush_volumes_matrix"])
        assertEquals("0.4", merged["flush_multiplier"])
        assertEquals("0", ConfigAssembler.engineOverrides(resolved, edited)["pk_flush_auto"])
        // Auto: the placeholder matrix stays, the engine computes the values.
        val auto = FlushSettings(auto = true, matrix = null, multiplier = listOf(0.5))
        val mergedAuto = ConfigAssembler.merge(resolved, flush = auto)
        assertEquals("0.5", mergedAuto["flush_multiplier"])
        assertEquals(ConfigAssembler.merge(resolved)["flush_volumes_matrix"], mergedAuto["flush_volumes_matrix"])
        assertEquals(null, ConfigAssembler.engineOverrides(resolved, auto)["pk_flush_auto"])
        // A matrix of the wrong size is not sent (the engine would compute anyway).
        val wrong = FlushSettings(auto = false, matrix = listOf(0.0, 1.0, 2.0), multiplier = null)
        assertEquals(null, ConfigAssembler.engineOverrides(resolved, wrong)["pk_flush_auto"])
        assertEquals(ConfigAssembler.merge(resolved)["flush_volumes_matrix"], ConfigAssembler.merge(resolved, flush = wrong)["flush_volumes_matrix"])
        // One slot ignores flush settings completely.
        val one = single()
        assertEquals(ConfigAssembler.merge(one), ConfigAssembler.merge(one, flush = edited))
        assertEquals(null, ConfigAssembler.engineOverrides(one, edited)["pk_flush_auto"])
    }

    @Test
    fun `AC24 a slot without its own colour uses the filament's colour`() = runTest {
        val resolved = two(single())
        val merged = ConfigAssembler.merge(resolved, slotColors = listOf(0xFF0000FF))
        val second = FilamentColors.hex(FilamentColors.of(resolved.filaments[1]))
        assertEquals("#0000FF;$second", merged["filament_colour"])
    }
}
