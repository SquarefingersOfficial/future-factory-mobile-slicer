package de.crysxd.pocketknife.profiles.store

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.library.LibraryUnavailableException
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.realLibraryDir
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileStoreTest {
    private val retraction = "retraction_length"

    @Test
    fun `AC5 create from library stores base and empty overrides and the default plate`() = runTest {
        val repos = Repos()
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        assertEquals(P2S, printer.base)
        assertFalse(printer.isCustom)
        assertEquals(0, printer.overrideCount)
        assertEquals("Textured PEI Plate", printer.defaultPlate)
        assertEquals("Bambu Lab P2S", printer.name)
        assertEquals(repos.library.resolve(P2S).getOrThrow(), repos.printers.editBase(printer.id))
        assertEquals(repos.printers.editBase(printer.id), repos.printers.editCurrent(printer.id))
        assertEquals(printer.id, repos.printers.activeId.value, "the first printer becomes active")
        assertEquals(printer.id, repos.preferences.activePrinterId)

        val explicit = repos.printers.createFromLibrary(ref = P2S, defaultPlate = "High Temp Plate").getOrThrow()
        assertEquals("High Temp Plate", explicit.defaultPlate)
        assertEquals(printer.id, repos.printers.activeId.value, "later printers do not steal the active slot")

        // Survives a restart: new repositories over the same directory.
        val again = Repos(root = repos.root, preferences = repos.preferences)
        again.printers.load().getOrThrow()
        assertEquals(listOf(printer.id, explicit.id), again.printers.profiles.value.map { it.id })
        assertEquals(printer.id, again.printers.activeId.value)
        assertEquals(P2S, again.printers.profiles.value.first().base)
    }

    @Test
    fun `AC5 a ref of the wrong kind is refused`() = runTest {
        val repos = Repos()
        assertTrue(repos.printers.createFromLibrary(BAMBU_PLA).isFailure)
        assertTrue(repos.filaments.createFromLibrary(P2S).isFailure)
        assertEquals(0, repos.printers.profiles.value.size)
    }

    @Test
    fun `AC6 custom printer stores the full MyMarlin set in values`() = runTest {
        val repos = Repos()
        val printer = repos.printers.createCustom().getOrThrow()
        assertTrue(printer.isCustom)
        assertNull(printer.base)
        assertEquals("0.4", printer.nozzle)
        assertNull(repos.printers.editBase(printer.id))
        assertEquals(repos.library.resolve(repos.printersSeed()).getOrThrow(), repos.printers.editCurrent(printer.id))
        assertEquals(repos.printers.editCurrent(printer.id), repos.printers.resolve(printer.id).getOrThrow().values)
        assertContains(Files.readText("${repos.printerDir()}/${printer.id}.json").orEmpty(), "\"values\"")
    }

    @Test
    fun `AC7 a value equal to the library value is dropped and name and plate never count`() = runTest {
        val repos = Repos()
        val id = repos.printers.createFromLibrary(P2S).getOrThrow().id
        val libraryValue = assertNotNull(repos.printers.editBase(id)?.get(retraction))

        val modified = repos.printers.update(id, ProfileChange.values(mapOf(retraction to "9.9"))).getOrThrow()
        assertEquals(1, modified.overrideCount)
        assertEquals("9.9", repos.printers.editCurrent(id)[retraction])
        assertEquals("9.9", repos.printers.resolve(id).getOrThrow().values[retraction])

        val back = repos.printers.update(id, ProfileChange.values(mapOf(retraction to libraryValue))).getOrThrow()
        assertEquals(0, back.overrideCount)
        assertContains(Files.readText("${repos.printerDir()}/$id.json").orEmpty(), "\"overrides\":{}")

        repos.printers.update(id, ProfileChange.values(mapOf(retraction to "9.9"))).getOrThrow()
        assertEquals(0, repos.printers.update(id, ProfileChange.reset(setOf(retraction))).getOrThrow().overrideCount)

        val renamed = repos.printers.update(id, ProfileChange.rename("  Shop printer ")).getOrThrow()
        assertEquals("Shop printer", renamed.name)
        assertEquals(0, renamed.overrideCount)
        assertEquals("Smooth PEI Plate", repos.printers.update(id, ProfileChange.plate("Smooth PEI Plate")).getOrThrow().defaultPlate)
        assertEquals(0, repos.printers.profiles.value.single().overrideCount)
        assertTrue(repos.printers.update(id, ProfileChange.rename("   ")).isFailure)
        assertEquals("Shop printer", repos.printers.profiles.value.single().name)
    }

    @Test
    fun `AC7 custom printer edits the full set and its nozzle`() = runTest {
        val repos = Repos()
        val id = repos.printers.createCustom().getOrThrow().id
        val updated = repos.printers.update(id, ProfileChange.values(mapOf(retraction to "3"))).getOrThrow()
        assertEquals(0, updated.overrideCount)
        assertEquals("3", repos.printers.editCurrent(id)[retraction])
        assertEquals("0.6", repos.printers.update(id, ProfileChange.nozzle("0.6")).getOrThrow().nozzle)
    }

    @Test
    fun `AC8 a library version bump refreshes the snapshot and keeps overrides`() = runTest {
        val repos = Repos()
        val id = repos.printers.createFromLibrary(P2S).getOrThrow().id
        repos.printers.update(id, ProfileChange.values(mapOf(retraction to "9.9"))).getOrThrow()
        val expectedBase = repos.library.resolve(P2S).getOrThrow()

        // Pretend the file was written by an older library: stale version and a snapshot that no longer matches.
        val path = "${repos.printerDir()}/$id.json"
        val oldVersion = hashOf(Files.readText("$realLibraryDir/manifest.json").orEmpty())
        val stale = Files.readText(path).orEmpty()
            .replace("\"libraryVersion\":\"$oldVersion\"", "\"libraryVersion\":\"old\"")
            .replace("\"baseSnapshot\":{", "\"baseSnapshot\":{\"bogus_key\":\"1\",")
        assertNotEquals(Files.readText(path), stale)
        Files.writeText(path, stale)

        val again = Repos(root = repos.root)
        again.printers.load().getOrThrow()
        assertEquals(expectedBase, again.printers.editBase(id))
        assertFalse("bogus_key" in again.printers.editCurrent(id))
        assertEquals("9.9", again.printers.editCurrent(id)[retraction])
        assertEquals(1, again.printers.profiles.value.single().overrideCount)
        assertFalse(again.printers.profiles.value.single().missingFromLibrary)
        assertContains(Files.readText(path).orEmpty(), "\"libraryVersion\":\"$oldVersion\"")

        // A different library build: the snapshot is taken again, tagged with the new version.
        val bumped = Repos(root = repos.root, library = libraryWithVersion("f".repeat(64)))
        bumped.printers.load().getOrThrow()
        assertContains(Files.readText(path).orEmpty(), "\"libraryVersion\":\"${"f".repeat(64)}\"")
        assertEquals("9.9", bumped.printers.editCurrent(id)[retraction])
    }

    @Test
    fun `AC8 a base that left the library is flagged and resolves from the snapshot`() = runTest {
        val repos = Repos()
        val id = repos.printers.createFromLibrary(P2S).getOrThrow().id
        repos.printers.update(id, ProfileChange.values(mapOf(retraction to "9.9"))).getOrThrow()
        val before = repos.printers.resolve(id).getOrThrow().values

        val path = "${repos.printerDir()}/$id.json"
        Files.writeText(
            path,
            Files.readText(path).orEmpty()
                .replace("\"name\":\"Bambu Lab P2S 0.4 nozzle\"", "\"name\":\"Printer from the future\"")
                .replace("\"libraryVersion\":\"", "\"libraryVersion\":\"old"),
        )
        val again = Repos(root = repos.root)
        again.printers.load().getOrThrow()
        val summary = again.printers.profiles.value.single()
        assertTrue(summary.missingFromLibrary)
        assertEquals(before, again.printers.resolve(id).getOrThrow().values)
        assertTrue(again.printers.resolve(id).getOrThrow().missingFromLibrary)
        // Still editable, and the flag stays.
        assertEquals(1, again.printers.update(id, ProfileChange.rename("Kept")).getOrThrow().overrideCount)
        assertTrue(again.printers.profiles.value.single().missingFromLibrary)
    }

    @Test
    fun `AC8 refresh drops an override that now equals the new library value - AC7`() = runTest {
        val repos = Repos()
        val id = repos.printers.createFromLibrary(P2S).getOrThrow().id
        repos.printers.update(id, ProfileChange.values(mapOf(retraction to "9.9"))).getOrThrow()
        val newBase = repos.library.resolve(P2S).getOrThrow().getValue(retraction)

        // Older library: the snapshot held another value, the user override (9.9 became "same as the new library") is a real override there.
        val path = "${repos.printerDir()}/$id.json"
        val oldVersion = hashOf(Files.readText("$realLibraryDir/manifest.json").orEmpty())
        val root = Json.parseToJsonElement(Files.readText(path).orEmpty()).jsonObject
        val stale = JsonObject(
            root + mapOf(
                "libraryVersion" to JsonPrimitive("old"),
                "overrides" to JsonObject(mapOf(retraction to JsonPrimitive(newBase))),
                "baseSnapshot" to JsonObject(root.getValue("baseSnapshot").jsonObject + (retraction to JsonPrimitive("123"))),
            ),
        )
        Files.writeText(path, stale.toString())
        assertNotEquals(oldVersion, "old")

        val again = Repos(root = repos.root)
        again.printers.load().getOrThrow()
        assertEquals(0, again.printers.profiles.value.single().overrideCount)
        assertEquals(newBase, again.printers.editCurrent(id)[retraction])
        assertContains(Files.readText(path).orEmpty(), "\"overrides\":{}")
    }

    @Test
    fun `AC16 custom filament seeds from Generic PLA`() = runTest {
        val repos = Repos()
        val filament = repos.filaments.createCustom().getOrThrow()
        assertTrue(filament.isCustom)
        assertEquals(LibraryKind.Filament, filament.kind)
        assertEquals(repos.library.resolve(Library.SEED_FILAMENT).getOrThrow(), repos.filaments.editCurrent(filament.id))
        assertNull(repos.filaments.activeId.value, "last used is set by markUsed only")
        repos.filaments.markUsed(filament.id).getOrThrow()
        assertEquals(filament.id, repos.filaments.activeId.value)
        assertEquals(filament.id, repos.preferences.lastFilamentId)
        val fromLibrary = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
        assertEquals(0, fromLibrary.overrideCount)
        assertEquals(repos.library.resolve(BAMBU_PLA).getOrThrow(), repos.filaments.editBase(fromLibrary.id))
    }

    @Test
    fun `AC16 custom print profile seeds from the active printer default and else the Marlin one`() = runTest {
        val repos = Repos()
        val plain = repos.prints.createCustom().getOrThrow()
        assertEquals(repos.library.resolve(Library.SEED_PRINT).getOrThrow(), repos.prints.editCurrent(plain.id))

        repos.printers.createFromLibrary(P2S).getOrThrow()
        val defaultPrint = repos.printers.library().getOrThrow().findVariant("BBL", P2S.name)!!.defaultPrint
        assertTrue(defaultPrint.isNotEmpty())
        val seeded = repos.prints.createCustom().getOrThrow()
        val expected = repos.library.resolve(LibraryRef(LibraryKind.Process, "BBL", defaultPrint)).getOrThrow()
        assertEquals(expected, repos.prints.editCurrent(seeded.id))
        assertNotEquals(repos.prints.editCurrent(plain.id), repos.prints.editCurrent(seeded.id))
        repos.prints.markUsed(seeded.id).getOrThrow()
        assertEquals(seeded.id, repos.preferences.lastPrintProfileId)
    }

    @Test
    fun `a new printer brings its compatible library print profiles once`() = runTest {
        val repos = Repos()
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val compatible = repos.prints.compatibleLibraryRefs(p2s.id).getOrThrow()
        val added = repos.prints.addLibraryPresetsFor(p2s.id).getOrThrow()
        assertEquals(compatible.toSet(), added.mapNotNull { it.base }.toSet())
        assertEquals(compatible.size, repos.prints.profiles.value.size)
        assertTrue(repos.prints.addLibraryPresetsFor(p2s.id).getOrThrow().isEmpty(), "presets already in the list are not added twice")
        assertEquals(compatible.size, repos.prints.profiles.value.size)
    }

    @Test
    fun `AC17 lookup through the repository follows the printer`() = runTest {
        val repos = Repos()
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val custom = repos.printers.createCustom().getOrThrow()

        val forP2s = repos.filaments.compatibleLibraryRefs(p2s.id).getOrThrow()
        assertContains(forP2s, BAMBU_PLA)
        val forCustom = repos.filaments.compatibleLibraryRefs(custom.id).getOrThrow()
        assertContains(forCustom, Library.SEED_FILAMENT)
        assertTrue(BAMBU_PLA !in forCustom, "vendor presets are not offered to a custom printer")
        assertTrue(forCustom.all { it.vendor == Library.ORCA_FILAMENT_LIBRARY })

        val printsForP2s = repos.prints.compatibleLibraryRefs(p2s.id).getOrThrow()
        assertContains(printsForP2s, LibraryRef(LibraryKind.Process, "BBL", "0.20mm Standard @BBL P2S"))
        assertContains(repos.prints.compatibleLibraryRefs(custom.id).getOrThrow(), Library.SEED_PRINT)
        assertTrue(repos.filaments.compatibleLibraryRefs("nope").isFailure)
        assertTrue(repos.filaments.library().getOrThrow().size > 1000)
    }

    @Test
    fun `corrupt profile file is skipped and logged and kept on disk`() = runTest {
        val repos = Repos()
        val good = repos.printers.createFromLibrary(P2S).getOrThrow()
        Files.writeText("${repos.printerDir()}/broken.json", "{ not json")
        Files.writeText("${repos.printerDir()}/future.json", """{"formatVersion":99,"id":"future","name":"x"}""")
        Files.writeText("${repos.printerDir()}/stale.json.tmp", "half written")

        val again = Repos(root = repos.root)
        again.printers.load().getOrThrow()
        assertEquals(listOf(good.id), again.printers.profiles.value.map { it.id })
        assertEquals(2, again.logs.size)
        assertEquals("{ not json", Files.readText("${repos.printerDir()}/broken.json"))
        assertTrue(Files.exists("${repos.printerDir()}/future.json"))
        assertFalse(Files.exists("${repos.printerDir()}/stale.json.tmp"))
    }

    @Test
    fun `write failure keeps the in-memory state and the edit can be retried`() = runTest {
        var failing = false
        val repos = Repos(writer = ProfileFileWriter { path, text ->
            if (failing) throw IllegalStateException("disk full")
            AtomicProfileFileWriter.write(path, text)
        })
        val id = repos.printers.createFromLibrary(P2S).getOrThrow().id
        val before = repos.printers.profiles.value
        val onDisk = Files.readText("${repos.printerDir()}/$id.json")

        failing = true
        assertTrue(repos.printers.update(id, ProfileChange.values(mapOf(retraction to "9.9"))).isFailure)
        assertTrue(repos.printers.createCustom().isFailure)
        assertTrue(repos.printers.duplicate(id).isFailure)
        assertEquals(before, repos.printers.profiles.value)
        assertNotEquals("9.9", repos.printers.editCurrent(id)[retraction])
        assertEquals(onDisk, Files.readText("${repos.printerDir()}/$id.json"))

        failing = false
        assertEquals(1, repos.printers.update(id, ProfileChange.values(mapOf(retraction to "9.9"))).getOrThrow().overrideCount)
    }

    @Test
    fun `library unavailable existing profiles still resolve and creating from the library fails`() = runTest {
        val repos = Repos()
        val id = repos.printers.createFromLibrary(P2S).getOrThrow().id
        repos.printers.update(id, ProfileChange.values(mapOf(retraction to "9.9"))).getOrThrow()
        val custom = repos.printers.createCustom().getOrThrow().id
        val expected = repos.printers.editCurrent(id)

        val offline = Repos(root = repos.root, library = unavailableLibrary())
        offline.printers.load().getOrThrow()
        assertEquals(2, offline.printers.profiles.value.size)
        assertEquals(expected, offline.printers.resolve(id).getOrThrow().values)
        assertTrue(offline.printers.resolve(custom).getOrThrow().values.isNotEmpty())
        assertFalse(offline.printers.profiles.value.any { it.missingFromLibrary })
        offline.printers.update(id, ProfileChange.rename("Offline edit")).getOrThrow()
        assertEquals("9.9", offline.printers.editCurrent(id)[retraction])

        val failure = offline.printers.createFromLibrary(P2S).exceptionOrNull()
        assertIs<LibraryUnavailableException>(failure)
        assertTrue(offline.printers.library().isFailure)
        assertTrue(offline.printers.createCustom().isFailure)
        assertEquals(2, offline.printers.profiles.value.size)
        assertTrue(offline.filaments.compatibleLibraryRefs(id).isFailure)
    }

    @Test
    fun `deleting the active printer activates the next one and then none`() = runTest {
        val repos = Repos()
        val a = repos.printers.createFromLibrary(P2S).getOrThrow().id
        val b = repos.printers.createCustom().getOrThrow().id
        val c = repos.printers.duplicate(b).getOrThrow().id
        assertEquals(a, repos.printers.activeId.value)

        repos.printers.setActive(b).getOrThrow()
        assertEquals(b, repos.preferences.activePrinterId)
        repos.printers.delete(b).getOrThrow()
        assertEquals(a, repos.printers.activeId.value, "next in list order")
        repos.printers.delete(a).getOrThrow()
        assertEquals(c, repos.printers.activeId.value)
        repos.printers.delete(c).getOrThrow()
        assertNull(repos.printers.activeId.value)
        assertNull(repos.preferences.activePrinterId)
        assertEquals(0, repos.printers.profiles.value.size)
        assertEquals(0, Files.list(repos.printerDir()).size)
        assertTrue(repos.printers.delete(c).isFailure)
    }

    @Test
    fun `delete publishes the new state even when saving the active id throws`() = runTest {
        var failing = false
        val inner = InMemoryPreferences()
        val prefs = object : Preferences by inner {
            override var activePrinterId: String?
                get() = inner.activePrinterId
                set(value) {
                    if (failing) throw IllegalStateException("disk full")
                    inner.activePrinterId = value
                }
        }
        val repos = Repos(preferences = prefs)
        val a = repos.printers.createCustom().getOrThrow().id
        val b = repos.printers.duplicate(a).getOrThrow().id
        assertEquals(a, repos.printers.activeId.value)

        failing = true
        assertTrue(repos.printers.delete(a).isFailure)
        assertEquals(listOf(b), repos.printers.profiles.value.map { it.id }, "profiles follow the store, which already lost the file")
        assertEquals(b, repos.printers.activeId.value, "active id follows the store too")
        assertFalse(Files.exists("${repos.printerDir()}/$a.json"))

        // The stale saved id is replaced on the next start.
        failing = false
        val again = Repos(root = repos.root, preferences = prefs)
        again.printers.load().getOrThrow()
        assertEquals(b, again.printers.activeId.value)
    }

    @Test
    fun `deleting a used filament clears last used`() = runTest {
        val repos = Repos()
        val id = repos.filaments.createCustom().getOrThrow().id
        repos.filaments.markUsed(id).getOrThrow()
        repos.filaments.delete(id).getOrThrow()
        assertNull(repos.filaments.activeId.value)
        assertNull(repos.preferences.lastFilamentId)
    }

    @Test
    fun `an active id that no longer exists is replaced on load`() = runTest {
        val repos = Repos()
        repos.preferences.activePrinterId = "ghost"
        val id = repos.printers.createCustom().getOrThrow().id
        assertEquals(id, repos.printers.activeId.value)
        assertEquals(id, repos.preferences.activePrinterId)
    }

    @Test
    fun `duplicate copies overrides and picks a free name and stays inactive`() = runTest {
        val repos = Repos()
        val id = repos.printers.createFromLibrary(P2S).getOrThrow().id
        repos.printers.update(id, ProfileChange.values(mapOf(retraction to "9.9"))).getOrThrow()
        val first = repos.printers.duplicate(id).getOrThrow()
        val second = repos.printers.duplicate(id).getOrThrow()
        assertEquals("Bambu Lab P2S copy", first.name)
        assertEquals("Bambu Lab P2S copy 2", second.name)
        assertNotEquals(id, first.id)
        assertEquals(1, first.overrideCount)
        assertEquals(P2S, first.base)
        assertEquals(repos.printers.editCurrent(id), repos.printers.editCurrent(first.id))
        assertEquals(id, repos.printers.activeId.value)
        assertEquals(listOf(id, first.id, second.id), repos.printers.profiles.value.map { it.id })
        assertTrue(repos.printers.duplicate("nope").isFailure)
    }

    @Test
    fun `resetToLibrary clears overrides and custom profiles go back to the seed`() = runTest {
        val repos = Repos()
        val id = repos.printers.createFromLibrary(P2S).getOrThrow().id
        repos.printers.update(id, ProfileChange.values(mapOf(retraction to "9.9", "z_hop" to "0.8"))).getOrThrow()
        repos.printers.update(id, ProfileChange.rename("Mine")).getOrThrow()
        val reset = repos.printers.resetToLibrary(id).getOrThrow()
        assertEquals(0, reset.overrideCount)
        assertEquals("Mine", reset.name)
        assertEquals(repos.printers.editBase(id), repos.printers.editCurrent(id))

        val custom = repos.printers.createCustom().getOrThrow().id
        val seed = repos.printers.editCurrent(custom)
        repos.printers.update(custom, ProfileChange.values(mapOf(retraction to "7"))).getOrThrow()
        assertNotEquals(seed, repos.printers.editCurrent(custom))
        repos.printers.resetToLibrary(custom).getOrThrow()
        assertEquals(seed, repos.printers.editCurrent(custom))
    }

    @Test
    fun `unknown ids fail cleanly`() = runTest {
        val repos = Repos()
        assertTrue(repos.printers.resolve("nope").isFailure)
        assertTrue(repos.printers.update("nope", ProfileChange.rename("x")).isFailure)
        assertTrue(repos.printers.setActive("nope").isFailure)
        assertNull(repos.printers.editBase("nope"))
        assertEquals(emptyMap(), repos.printers.editCurrent("nope"))
    }

    @Test
    fun `Files replace overwrites an existing target atomically`() {
        val dir = TestFiles.newDir()
        Files.writeText("$dir/target", "old")
        Files.writeText("$dir/temp", "new")
        Files.replace(from = "$dir/temp", to = "$dir/target")
        assertEquals("new", Files.readText("$dir/target"))
        assertFalse(Files.exists("$dir/temp"))
        Files.writeText("$dir/temp", "newest")
        Files.replace(from = "$dir/temp", to = "$dir/fresh")
        assertEquals("newest", Files.readText("$dir/fresh"))
    }

    private fun Repos.printersSeed(): LibraryRef = PrinterRepository.SEED
}
