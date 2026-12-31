package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.feature.project.ProfileNames
import de.crysxd.pocketknife.feature.project.ProjectFile
import de.crysxd.pocketknife.feature.project.ProjectSnapshots
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.store.BAMBU_PLA
import de.crysxd.pocketknife.profiles.store.P2S
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.Repos
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Profiles.md AC9, AC10, AC11, AC18 on [ProjectProfiles]. */
class ProjectProfilesTest {
    private val repos = Repos()
    private val profiles = ProjectProfiles(printers = repos.printers, filaments = repos.filaments, prints = repos.prints, library = repos.library, configDir = "${repos.root}/engine")

    private val genericPla = ProfileRef.formatPreset(de.crysxd.pocketknife.profiles.library.Library.SEED_FILAMENT)
    private val genericPrint = ProfileRef.formatPreset(LibraryRef(LibraryKind.Process, "Custom", "0.20mm Standard @MyMarlin"))
    private val p2sPrint = ProfileRef.formatPreset(LibraryRef(LibraryKind.Process, "BBL", "0.20mm Standard @BBL P2S"))

    private fun project(printerId: String, print: String = p2sPrint, filament: String = genericPla, names: ProfileNames = ProfileNames()) = ProjectFile(
        id = "p1", name = "cube", createdAt = 1, modifiedAt = 1,
        printerId = printerId, printProfileId = print, filamentIds = listOf(filament), profileNames = names, plates = listOf(de.crysxd.pocketknife.feature.project.ProjectPlate(id = "pl", name = "Plate 1")),
    )

    @Test
    fun `AC9 the live printer wins over the snapshot and flags a re-snapshot`() = runTest {
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        val first = profiles.resolve(project(printer.id), snapshots = null).getOrThrow()
        assertTrue(first.snapshotChanged, "a project without profiles.json gets one")
        val stored = first.snapshots

        val same = profiles.resolve(project(printer.id), snapshots = stored).getOrThrow()
        assertFalse(same.snapshotChanged)

        repos.printers.update(printer.id, ProfileChange.values(mapOf("retraction_length" to "3.5"))).getOrThrow()
        val edited = profiles.resolve(project(printer.id), snapshots = stored).getOrThrow()
        assertEquals("3.5", edited.printer["retraction_length"], "the edited live printer is used, not the snapshot")
        assertNotEquals("3.5", stored.printer["retraction_length"])
        assertTrue(edited.snapshotChanged)
        assertEquals("3.5", edited.snapshots.printer["retraction_length"])
        assertFalse(edited.fallback)
    }

    @Test
    fun `AC9 opening a project never changes the active printer`() = runTest {
        val a = repos.printers.createFromLibrary(P2S).getOrThrow()
        val b = repos.printers.createCustom().getOrThrow()
        assertEquals(a.id, repos.printers.activeId.value)
        val resolved = profiles.resolve(project(b.id), snapshots = null).getOrThrow()
        assertEquals(b.id, resolved.printerId)
        assertEquals(a.id, repos.printers.activeId.value)
        assertEquals(a.id, repos.preferences.activePrinterId)
    }

    @Test
    fun `AC10 a deleted printer resolves from the snapshot and keeps its name`() = runTest {
        val keep = repos.printers.createFromLibrary(P2S).getOrThrow()
        val doomed = repos.printers.createCustom().getOrThrow()
        val before = profiles.resolve(project(doomed.id), snapshots = null).getOrThrow()
        val names = before.names
        assertEquals("Custom printer", names.printer)
        repos.printers.delete(doomed.id).getOrThrow()

        val after = profiles.resolve(project(doomed.id, names = names), snapshots = before.snapshots).getOrThrow()
        assertEquals(doomed.id, after.printerId)
        assertEquals("Custom printer", after.names.printer)
        assertEquals(before.printer, after.printer)
        assertFalse(after.fallback)
        assertFalse(after.snapshotChanged)
        assertEquals(keep.id, repos.printers.activeId.value)
    }

    @Test
    fun `AC10 a reference without live profile and snapshot falls back to the active printer and defaults`() = runTest {
        val active = repos.printers.createFromLibrary(P2S).getOrThrow()
        val resolved = profiles.resolve(
            project(printerId = "gone", print = "p_gone", filament = "p_gone_too"),
            snapshots = null,
        ).getOrThrow()
        assertTrue(resolved.fallback)
        assertEquals(active.id, resolved.printerId)
        assertEquals(genericPla, resolved.filamentIds.single())
        assertEquals(p2sPrint, resolved.printProfileId)
        assertEquals("Generic PLA @System", resolved.names.filaments.single().name)
    }

    @Test
    fun `AC11 a new project takes the active printer`() = runTest {
        val a = repos.printers.createFromLibrary(P2S).getOrThrow()
        repos.printers.createCustom().getOrThrow()
        val set = profiles.newProjectProfiles().getOrThrow()
        assertEquals(a.id, set.printerId)
        assertEquals("Bambu Lab P2S", set.names.printer)
        assertEquals(set.names.printer, set.names.printer)
        assertEquals(repos.library.resolve(P2S).getOrThrow(), set.snapshots!!.printer)
    }

    @Test
    fun `AC18 a new project defaults to Generic PLA and the printer default print profile`() = runTest {
        repos.printers.createFromLibrary(P2S).getOrThrow()
        val set = profiles.newProjectProfiles().getOrThrow()
        assertEquals(listOf(genericPla), set.filamentIds)
        assertEquals(p2sPrint, set.printProfileId)
        assertEquals("0.20mm Standard @BBL P2S", set.names.print)
        assertEquals(1, set.snapshots!!.filaments.size)
    }

    @Test
    fun `AC18 a custom printer defaults to the Marlin standard print profile`() = runTest {
        repos.printers.createCustom().getOrThrow()
        assertEquals(genericPrint, profiles.newProjectProfiles().getOrThrow().printProfileId)
    }

    @Test
    fun `AC18 the last used filament and a compatible last used print profile seed new projects`() = runTest {
        repos.printers.createFromLibrary(P2S).getOrThrow()
        val filament = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
        repos.filaments.markUsed(filament.id).getOrThrow()
        val print = repos.prints.createFromLibrary(LibraryRef(LibraryKind.Process, "BBL", "0.16mm Standard @BBL P2S")).getOrThrow()
        repos.prints.markUsed(print.id).getOrThrow()

        val set = profiles.newProjectProfiles().getOrThrow()
        assertEquals(listOf(filament.id), set.filamentIds)
        assertEquals(print.id, set.printProfileId)
        assertEquals("Bambu PLA Basic @BBL P2S", set.names.filaments.single().name)
    }

    @Test
    fun `AC18 an incompatible last used print profile is replaced by the printer default`() = runTest {
        repos.printers.createFromLibrary(P2S).getOrThrow()
        val other = repos.prints.createFromLibrary(LibraryRef(LibraryKind.Process, "Voron", "0.20mm Standard @Voron")).getOrThrow()
        repos.prints.markUsed(other.id).getOrThrow()
        assertEquals(p2sPrint, profiles.newProjectProfiles().getOrThrow().printProfileId)
    }

    @Test
    fun `AC9 a library preset reference resolves without a user file`() = runTest {
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        val resolved = profiles.resolve(project(printer.id), snapshots = null).getOrThrow()
        assertEquals(repos.library.resolve(LibraryRef(LibraryKind.Process, "BBL", "0.20mm Standard @BBL P2S")).getOrThrow(), resolved.print)
        assertTrue(repos.filaments.profiles.value.isEmpty(), "no user file is created for a library reference")
        assertEquals(ProjectSnapshots(resolved.printer, resolved.print, resolved.filaments), resolved.snapshots)
    }

    @Test
    fun `canvas bed from printable_area covers rectangular centred and delta beds`() {
        val rect = PrinterGeometry.bed(mapOf("printable_area" to "0x0,350x0,350x350,0x350", "printable_height" to "325"))
        assertEquals(de.crysxd.pocketknife.canvas.Bed(350.0, 350.0, 325.0), rect.copy(originX = 0.0, originY = 0.0))
        val centred = PrinterGeometry.bed(mapOf("printable_area" to "-140x-125,140x-125,140x125,-140x125", "printable_height" to "100"))
        assertEquals(de.crysxd.pocketknife.canvas.Bed(280.0, 250.0, 100.0, originX = -140.0, originY = -125.0), centred)
        val circle = (0 until 8).joinToString(",") { i ->
            val angle = i * kotlin.math.PI / 4
            "${(135 * kotlin.math.cos(angle)).toInt()}x${(135 * kotlin.math.sin(angle)).toInt()}"
        }
        val delta = PrinterGeometry.bed(mapOf("printable_area" to circle, "printable_height" to "300"))
        assertEquals(270.0, delta.width)
        assertEquals(270.0, delta.depth)
        assertTrue(rect.fitsCentred(350.0, 350.0, 325.0))
        assertFalse(rect.fitsCentred(350.0, 350.0, 326.0))
    }

    // printers AC27 / carry-over g: outline, excluded areas, fits against the outline
    @Test
    fun `printers AC27 canvas bed keeps the outline and the excluded areas in bed coordinates`() {
        val rect = PrinterGeometry.bed(mapOf("printable_area" to "10x20,260x20,260x230,10x230", "bed_exclude_area" to "10x20,30x20,30x40,10x40", "printable_height" to "200"))
        assertTrue(rect.polygon.isEmpty(), "an axis aligned rectangle needs no outline")
        assertEquals(listOf(de.crysxd.pocketknife.canvas.ExcludedArea(x = 0.0, y = 0.0, w = 20.0, d = 20.0)), rect.excluded)
        // Centred model 100 x 100 on a 250 x 210 bed: footprint x 75..175, y 55..155.
        assertFalse(rect.overlapsExcludedCentred(100.0, 100.0))
        assertTrue(rect.overlapsExcludedCentred(240.0, 200.0))
        // L-shaped bed 100 x 100 with the top right 30 x 30 corner cut away.
        val ell = PrinterGeometry.bed(mapOf("printable_area" to "0x0,100x0,100x70,70x70,70x100,0x100", "printable_height" to "100"))
        assertEquals(6, ell.polygon.size)
        assertTrue(ell.fitsCentred(40.0, 40.0, 10.0))
        assertFalse(ell.fitsCentred(60.0, 60.0, 10.0), "centred 60 x 60 reaches into the cut-away corner")
        assertFalse(ell.fitsCentred(110.0, 10.0, 10.0))
    }

    @Test
    fun `ProfileRef formats and parses user ids and library presets`() {
        val preset = ProfileRef.Preset(LibraryRef(LibraryKind.Filament, "OrcaFilamentLibrary", "Generic PLA @System"))
        assertEquals("lib:filament/OrcaFilamentLibrary/Generic PLA @System", preset.format())
        assertEquals(preset, ProfileRef.parse(preset.format()))
        assertEquals(ProfileRef.User("p_7f3a"), ProfileRef.parse("p_7f3a"))
        val slash = LibraryRef(LibraryKind.Process, "V", "0.2/odd name")
        assertEquals(slash, ProfileRef.parsePreset(ProfileRef.formatPreset(slash)))
    }

    private fun de.crysxd.pocketknife.canvas.Bed.footprintOf(x: Double, y: Double) =
        de.crysxd.pocketknife.model.Polygons.rectangle((width - x) / 2, (depth - y) / 2, x, y)

    private fun de.crysxd.pocketknife.canvas.Bed.fitsCentred(x: Double, y: Double, z: Double) = contains(footprintOf(x, y), z)

    private fun de.crysxd.pocketknife.canvas.Bed.overlapsExcludedCentred(x: Double, y: Double) = overlapsExcluded(footprintOf(x, y))
}
