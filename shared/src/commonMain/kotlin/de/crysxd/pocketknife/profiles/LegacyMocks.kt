package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef

/**
 * The early mock profiles, kept only to migrate existing projects (AC15). Nothing reads them at runtime
 * other than [MockMigration] and the project v1 -> v2 reader.
 */
internal object LegacyMocks {
    class Printer(val id: String, val name: String, val nozzle: String, val width: Int, val depth: Int, val height: Int)

    class Filament(val id: String, val type: String, val color: Long) {
        val name: String get() = "Generic $type"
        val ref: LibraryRef get() = LibraryRef(LibraryKind.Filament, ORCA_FILAMENT_LIBRARY, "Generic $type @System")
    }

    private const val ORCA_FILAMENT_LIBRARY = "OrcaFilamentLibrary"

    val printers = listOf(
        Printer(id = "voron24", name = "Voron 2.4 350", nozzle = "0.4", width = 350, depth = 350, height = 340),
        Printer(id = "voron02", name = "Voron 0.2", nozzle = "0.4", width = 120, depth = 120, height = 120),
        Printer(id = "x1c", name = "Bambu Lab X1 Carbon", nozzle = "0.4", width = 256, depth = 256, height = 256),
        Printer(id = "mk4", name = "Prusa MK4", nozzle = "0.4", width = 250, depth = 210, height = 220),
    )

    val filaments = listOf(
        Filament(id = "pla", type = "PLA", color = 0xFFFF9A4D),
        Filament(id = "petg", type = "PETG", color = 0xFF3D8BFF),
        Filament(id = "abs", type = "ABS", color = 0xFF3A3D44),
        Filament(id = "asa", type = "ASA", color = 0xFFF2F2F0),
        Filament(id = "tpu", type = "TPU", color = 0xFF5CC27A),
    )

    const val PROCESS_ID = "standard"
    val processRef = LibraryRef(LibraryKind.Process, "Custom", "0.20mm Standard @MyMarlin")

    /** mock filament / process id -> `lib:` ref string. Printers are not in it (they become user profiles). */
    val libraryIds: Map<String, String> =
        filaments.associate { it.id to ProfileRef.formatPreset(it.ref) } + (PROCESS_ID to ProfileRef.formatPreset(processRef))
}
