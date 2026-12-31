package de.crysxd.pocketknife.profiles.store

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.profiles.ProfileRef
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.sharedTestLibrary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Repository additions: undo-safe delete, custom copies, library refs as last used (filaments AC3, AC5, AC6). */
@OptIn(ExperimentalCoroutinesApi::class)
class FilamentRepositoryTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val root = TestFiles.newDir()
    private val repos = Repos(root = root, library = sharedTestLibrary, io = dispatcher)
    private val seedRef = ProfileRef.formatPreset(Library.SEED_FILAMENT)

    @Test
    fun `AC5 restore brings a deleted filament back with its id and position`() = runTest(dispatcher) {
        val a = repos.filaments.createCustom().getOrThrow()
        val b = repos.filaments.createCustom().getOrThrow()
        val c = repos.filaments.createCustom().getOrThrow()
        repos.filaments.update(id = b.id, change = ProfileChange.values(mapOf("filament_cost" to "30"))).getOrThrow()
        val deleted = repos.filaments.deleteWithUndo(b.id).getOrThrow()
        assertEquals(listOf(a.id, c.id), repos.filaments.profiles.value.map { it.id })
        val restored = repos.filaments.restore(deleted).getOrThrow()
        assertEquals(b.id, restored.id)
        assertEquals(listOf(a.id, b.id, c.id), repos.filaments.profiles.value.map { it.id }, "same position")
        assertEquals("30", repos.filaments.resolve(b.id).getOrThrow().values["filament_cost"], "same values")
        assertTrue(repos.filaments.restore(deleted).isFailure, "restoring twice fails")
    }

    @Test
    fun `AC5 restore of a custom filament renames it when its name was taken meanwhile`() = runTest(dispatcher) {
        val first = repos.filaments.createCustom().getOrThrow()
        val deleted = repos.filaments.deleteWithUndo(first.id).getOrThrow()
        val taker = repos.filaments.createCustom().getOrThrow()
        assertEquals(first.name, taker.name)
        val restored = repos.filaments.restore(deleted).getOrThrow()
        assertEquals("${first.name} 2", restored.name)
    }

    @Test
    fun `AC5 delete with undo clears last used and restore does not set it again`() = runTest(dispatcher) {
        val a = repos.filaments.createCustom().getOrThrow()
        repos.filaments.markUsed(a.id).getOrThrow()
        val deleted = repos.filaments.deleteWithUndo(a.id).getOrThrow()
        assertEquals(null, repos.filaments.activeId.value)
        repos.filaments.restore(deleted).getOrThrow()
        assertEquals(null, repos.filaments.activeId.value)
    }

    @Test
    fun `AC4 new custom filaments are called My PLA then My PLA 2`() = runTest(dispatcher) {
        assertEquals("My PLA", repos.filaments.createCustom().getOrThrow().name)
        assertEquals("My PLA 2", repos.filaments.createCustom().getOrThrow().name)
    }

    @Test
    fun `AC5 duplicate as custom copies the resolved values of a library based filament`() = runTest(dispatcher) {
        val library = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
        repos.filaments.update(id = library.id, change = ProfileChange.values(mapOf("filament_cost" to "99"))).getOrThrow()
        val copy = repos.filaments.duplicateAsCustom(library.id).getOrThrow()
        assertTrue(copy.isCustom)
        assertEquals("Bambu PLA Basic @BBL P2S copy", copy.name)
        assertEquals("99", repos.filaments.resolve(copy.id).getOrThrow().values["filament_cost"])
        assertEquals(repos.filaments.resolve(library.id).getOrThrow().values, repos.filaments.resolve(copy.id).getOrThrow().values)
        assertEquals("Bambu PLA Basic @BBL P2S copy 2", repos.filaments.duplicateAsCustom(library.id).getOrThrow().name)
    }

    @Test
    fun `AC5 duplicate of a library preset without a user file is a custom copy`() = runTest(dispatcher) {
        val copy = repos.filaments.duplicatePresetAsCustom(BAMBU_PLA).getOrThrow()
        assertTrue(copy.isCustom)
        assertEquals(sharedTestLibrary.resolve(BAMBU_PLA).getOrThrow(), repos.filaments.resolve(copy.id).getOrThrow().values)
        assertTrue(repos.filaments.duplicatePresetAsCustom(LibraryRef(LibraryKind.Machine, "Voron", "x")).isFailure)
    }

    @Test
    fun `AC3 a library preset can be the last used filament and survives a restart`() = runTest(dispatcher) {
        repos.filaments.markUsed(seedRef).getOrThrow()
        assertEquals(seedRef, repos.filaments.activeId.value)
        val again = Repos(root = root, library = sharedTestLibrary, preferences = repos.preferences, io = dispatcher)
        again.filaments.load().getOrThrow()
        assertEquals(seedRef, again.filaments.activeId.value)
        assertFalse(repos.filaments.markUsed("nope").isSuccess, "an unknown user id is still rejected")
        assertFalse(repos.filaments.markUsed("lib:process/Custom/0.20mm Standard @MyMarlin").isSuccess, "a preset of another kind is rejected")
        assertNotNull(repos.filaments.activeId.value)
    }
}
