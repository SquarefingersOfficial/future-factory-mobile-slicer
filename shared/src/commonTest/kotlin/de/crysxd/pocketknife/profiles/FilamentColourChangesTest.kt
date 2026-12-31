package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.feature.project.FilamentLabel
import de.crysxd.pocketknife.feature.project.ProfileNames
import de.crysxd.pocketknife.feature.project.ProjectChanges
import de.crysxd.pocketknife.feature.project.ProjectSnapshots
import kotlin.test.Test
import kotlin.test.assertEquals

/** A filament colour edited with Done (a project change) shows on the chip, canvas and Projects card. */
class FilamentColourChangesTest {

    private val saved = mapOf("filament_type" to "PLA", "default_filament_colour" to "#FF9A4D")

    private val resolved = ResolvedProfiles(
        printerId = "p",
        printProfileId = "lib:process/x/y",
        filamentIds = listOf("f"),
        printer = emptyMap(),
        print = emptyMap(),
        filaments = listOf(saved),
        names = ProfileNames(printer = "P", print = "X", filaments = listOf(FilamentLabel(name = "PLA", color = 0xFFFF9A4DL))),
        snapshots = ProjectSnapshots(printer = emptyMap(), print = emptyMap(), filaments = listOf(saved)),
        snapshotChanged = false,
        fallback = false,
    )

    @Test
    fun editedColourFollowsTheProjectChanges() {
        val changed = resolved.withChanges(ProjectChanges(filaments = listOf(mapOf("default_filament_colour" to "#3D8BFF"))))
        assertEquals(0xFF3D8BFFL, changed.names.filaments.first().color)
    }

    @Test
    fun discardingTheChangeBringsTheSavedColourBack() {
        val changed = resolved.withChanges(ProjectChanges(filaments = listOf(mapOf("default_filament_colour" to "#3D8BFF"))))
        val discarded = changed.withChanges(ProjectChanges())
        assertEquals(0xFFFF9A4DL, discarded.names.filaments.first().color)
    }
}
