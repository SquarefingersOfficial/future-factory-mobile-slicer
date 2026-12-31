package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.Repos
import de.crysxd.pocketknife.profiles.store.unavailableLibrary
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** AC15 mock migration, v1 -> v2 project reader, dev printer seed (3.5). */
class MockMigrationTest {
    private val repos = Repos()
    private val projectsDir = "${repos.root}/projects"
    private var now = 10L
    private val projects = FileProjectRepository(dir = projectsDir, clock = { now++ }, legacyIds = { MockMigration.idsOf(repos.preferences) })
    private val migration = MockMigration(printers = repos.printers, projects = projects, preferences = repos.preferences)

    private fun v1Project(id: String, printer: String, filaments: List<String> = listOf("petg")) {
        Files.mkdirs("$projectsDir/$id")
        Files.writeText(
            "$projectsDir/$id/project.json",
            """{"formatVersion":1,"id":"$id","name":"$id","createdAt":1,"modifiedAt":2,"printerId":"$printer","processId":"standard",
              |"filamentIds":[${filaments.joinToString(",") { "\"$it\"" }}],
              |"objects":[{"id":"o","name":"o","meshFile":"objects/o.stl"}]}""".trimMargin(),
        )
    }

    @Test
    fun `AC15 a referenced mock printer becomes a custom printer with the mock bed and nozzle`() = runTest {
        v1Project("a", "voron02")
        v1Project("b", "mk4")
        v1Project("c", "mk4")
        migration.run().getOrThrow()

        val printers = repos.printers.profiles.value
        assertEquals(setOf("Voron 0.2", "Prusa MK4"), printers.map { it.name }.toSet(), "only referenced mock printers are created")
        assertTrue(printers.all { it.isCustom && it.nozzle == "0.4" })
        val voron = printers.first { it.name == "Voron 0.2" }
        val values = repos.printers.resolve(voron.id).getOrThrow().values
        assertEquals("0x0,120x0,120x120,0x120", values["printable_area"])
        assertEquals("120", values["printable_height"])
        assertEquals("0.4", values["nozzle_diameter"])
        val mk4 = repos.printers.resolve(printers.first { it.name == "Prusa MK4" }.id).getOrThrow().values
        assertEquals("0x0,250x0,250x210,0x210", mk4["printable_area"])
        assertTrue(repos.preferences.mockMigrationDone)

        // Existing projects now point at the new printers; filament / process map to library refs.
        val project = assertNotNull(projects.load("a"))
        assertEquals(voron.id, project.printerId)
        assertEquals("lib:filament/OrcaFilamentLibrary/Generic PETG @System", project.filamentIds.single())
        assertEquals("lib:process/Custom/0.20mm Standard @MyMarlin", project.printProfileId)
        assertEquals(3, project.formatVersion)
        assertEquals("Voron 0.2", project.profileNames.printer)
    }

    @Test
    fun `AC15 every mapped library preset exists in the bundled library`() {
        LegacyMocks.libraryIds.values.forEach { id ->
            val ref = assertNotNull(ProfileRef.parsePreset(id))
            assertNotNull(repos.library.presets().getOrThrow().indexOf(ref), "missing in library: $id")
        }
    }

    @Test
    fun `AC15 runs once and creates nothing when no project uses a mock printer`() = runTest {
        migration.run().getOrThrow()
        assertTrue(repos.printers.profiles.value.isEmpty())
        assertTrue(repos.preferences.mockMigrationDone)
        v1Project("late", "x1c")
        migration.run().getOrThrow()
        assertTrue(repos.printers.profiles.value.isEmpty(), "done flag: the second run does nothing")
    }

    @Test
    fun `AC15 a failed run marks nothing done and the retry creates no duplicates`() = runTest {
        v1Project("a", "voron02")
        v1Project("b", "x1c")
        val broken = Repos(root = repos.root, library = unavailableLibrary(), preferences = repos.preferences)
        val failing = MockMigration(printers = broken.printers, projects = projects, preferences = repos.preferences)
        assertTrue(failing.run().isFailure)
        assertFalse(repos.preferences.mockMigrationDone)
        assertEquals(null, repos.preferences.mockMigrationMap)

        // A leftover of an earlier attempt: the printer exists already, the retry reuses it by name.
        val existing = repos.printers.createCustom().getOrThrow()
        repos.printers.update(existing.id, ProfileChange.rename("Voron 0.2")).getOrThrow()
        migration.run().getOrThrow()
        val names = repos.printers.profiles.value.map { it.name }
        assertEquals(listOf("Voron 0.2", "Bambu Lab X1 Carbon"), names)
        assertEquals(existing.id, assertNotNull(projects.load("a")).printerId)
        assertTrue(repos.preferences.mockMigrationDone)
    }

    @Test
    fun `AC15 a v1 project opens and resolves after the migration`() = runTest {
        v1Project("old", "voron24", filaments = listOf("pla"))
        migration.run().getOrThrow()
        val profiles = ProjectProfiles(printers = repos.printers, filaments = repos.filaments, prints = repos.prints, library = repos.library, configDir = "${repos.root}/engine")
        val project = assertNotNull(projects.load("old"))
        val resolved = profiles.resolve(project, snapshots = null).getOrThrow()
        assertFalse(resolved.fallback)
        assertEquals("Voron 2.4 350", resolved.names.printer)
        assertEquals("0x0,350x0,350x350,0x350", resolved.printer["printable_area"])
        assertEquals("PLA", resolved.filaments.single()["filament_type"])
        assertEquals("0.2", resolved.print["layer_height"])
        val summary = projects.list().single()
        assertEquals("Voron 2.4 350", summary.printerName)
        assertEquals(listOf(0xFFFF9A4DL), summary.filamentColors)
    }

    @Test
    fun `AC15 a v1 project without migration map keeps working through the fallback`() = runTest {
        v1Project("old", "voron24")
        val project = assertNotNull(projects.load("old"))
        assertEquals("voron24", project.printerId, "unmapped ids stay as they are")
        repos.printers.createFromLibrary(VORON_350).getOrThrow()
        val profiles = ProjectProfiles(printers = repos.printers, filaments = repos.filaments, prints = repos.prints, library = repos.library, configDir = "${repos.root}/engine")
        val resolved = profiles.resolve(project, snapshots = null).getOrThrow()
        assertTrue(resolved.fallback)
        assertEquals(repos.printers.activeId.value, resolved.printerId)
    }
}
