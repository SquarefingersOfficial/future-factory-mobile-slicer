package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.profiles.ActiveFilamentResolver.Current
import de.crysxd.pocketknife.profiles.ActiveFilamentResolver.Decision
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import kotlin.test.Test
import kotlin.test.assertEquals

/** Filaments AC8 resolver matrix (pure): keep / same type / Generic PLA / custom filament. */
class ActiveFilamentResolverTest {
    private fun ref(vendor: String, name: String) = LibraryRef(LibraryKind.Filament, vendor, name)

    private val bambuPla = ref("BBL", "Bambu PLA Basic @BBL P2S")
    private val bambuPetg = ref("BBL", "Bambu PETG Basic @BBL P2S")
    private val vPlaB = ref("Voron", "Beta PLA")
    private val vPlaA = ref("Voron", "Alpha PLA @Voron")
    private val vPetg = ref("Voron", "Voron PETG")
    private val seed = Library.SEED_FILAMENT
    private val types = mapOf(bambuPla to "PLA", bambuPetg to "PETG", vPlaA to "PLA", vPlaB to "PLA", vPetg to "PETG", seed to "PLA")
    private val voronCompatible = listOf(vPetg, vPlaB, vPlaA, seed)

    private fun resolve(current: Current, compatible: List<LibraryRef> = voronCompatible) = ActiveFilamentResolver.resolve(
        current = current,
        printerName = "Voron 2.4 350",
        compatible = compatible,
        typeOf = { types[it].orEmpty() },
    )

    @Test
    fun `AC8 a compatible filament is kept`() {
        assertEquals(Decision.Keep, resolve(Current(base = vPlaA, name = vPlaA.name, type = "PLA")))
    }

    @Test
    fun `AC8 an incompatible filament becomes the first compatible one of the same type sorted by name`() {
        val decision = resolve(Current(base = bambuPla, name = bambuPla.name, type = "PLA"))
        assertEquals(
            Decision.Switch(to = vPlaA, message = "Switched to Alpha PLA; Bambu PLA Basic is not compatible with Voron 2.4 350."),
            decision,
        )
        val petg = resolve(Current(base = bambuPetg, name = bambuPetg.name, type = "petg")) as Decision.Switch
        assertEquals(vPetg, petg.to, "type compares case-insensitively")
    }

    @Test
    fun `AC8 no compatible filament of that type switches to Generic PLA`() {
        val abs = ref("BBL", "Bambu ABS @BBL P2S")
        val decision = resolve(Current(base = abs, name = abs.name, type = "ABS")) as Decision.Switch
        assertEquals(seed, decision.to)
        assertEquals("Switched to Generic PLA; Bambu ABS is not compatible with Voron 2.4 350.", decision.message)
        val unknownType = resolve(Current(base = abs, name = abs.name, type = "")) as Decision.Switch
        assertEquals(seed, unknownType.to, "a filament without a type goes to Generic PLA")
    }

    @Test
    fun `AC8 a custom filament never switches`() {
        assertEquals(Decision.Keep, resolve(Current(base = null, name = "My PLA", type = "ABS"), compatible = emptyList()))
    }

    @Test
    fun `AC8 Generic PLA is kept even when the compat list does not name it`() {
        assertEquals(Decision.Keep, resolve(Current(base = seed, name = seed.name, type = "PLA"), compatible = listOf(vPetg)))
    }

    @Test
    fun `AC8 custom printer uses the generic rule of OrcaFilamentLibrary presets and the seed`() {
        val generic = ref(Library.ORCA_FILAMENT_LIBRARY, "Generic PETG @System")
        val customCompatible = listOf(generic, seed)
        val decision = ActiveFilamentResolver.resolve(
            current = Current(base = bambuPetg, name = bambuPetg.name, type = "PETG"),
            printerName = "Custom printer",
            compatible = customCompatible,
            typeOf = { if (it == generic) "PETG" else "PLA" },
        ) as Decision.Switch
        assertEquals(generic, decision.to)
        assertEquals("Switched to Generic PETG; Bambu PETG Basic is not compatible with Custom printer.", decision.message)
    }

    @Test
    fun `short user profile name keeps a copy number once and does not mangle names without a vendor suffix`() {
        val base = LibraryRef(LibraryKind.Filament, "Generic", "Generic PLA @System")
        assertEquals("Generic PLA 2", shortUserProfileName("Generic PLA @System 2", base))
        assertEquals("Generic PLA", shortUserProfileName("Generic PLA @System", base))
        // A base without " @": the name "X 2" is the second copy of "X", never "X 2 2".
        val plain = LibraryRef(LibraryKind.Filament, "Custom", "X")
        assertEquals("X 2", shortUserProfileName("X 2", plain))
        assertEquals("X", shortUserProfileName("X", plain))
        // Digits that only look like a copy number of another base stay as they are.
        assertEquals("X 2024", shortUserProfileName("X 2024", plain))
        assertEquals("Y 2", shortUserProfileName("Y 2", plain))
        assertEquals("X2", shortUserProfileName("X2", plain))
        assertEquals("My PLA", shortUserProfileName("My PLA @mine", null))
    }

    @Test
    fun `nozzle-and-plate AC3 the preset with the same short name wins before the same type rule`() {
        val p1s04 = ref("BBL", "Bambu PLA Basic @BBL P1S")
        val p1s06 = ref("BBL", "Bambu PLA Basic @BBL P1S 0.6 nozzle")
        val aero = ref("BBL", "Bambu PLA Aero @BBL P1S 0.6 nozzle")
        val decision = ActiveFilamentResolver.resolve(
            current = Current(base = p1s04, name = p1s04.name, type = "PLA"),
            printerName = "P1S",
            compatible = listOf(aero, p1s06),
            typeOf = { "PLA" },
        )
        assertEquals(p1s06, (decision as Decision.Switch).to, "same short name, not the alphabetically first PLA")
        val noName = ActiveFilamentResolver.resolve(
            current = Current(base = p1s04, name = p1s04.name, type = "PLA"),
            printerName = "P1S",
            compatible = listOf(aero),
            typeOf = { "PLA" },
        )
        assertEquals(aero, (noName as Decision.Switch).to, "no same-name preset: the same type rule")
    }
}
