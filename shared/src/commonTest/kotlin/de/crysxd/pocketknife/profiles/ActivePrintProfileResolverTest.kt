package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.profiles.ActivePrintProfileResolver.Current
import de.crysxd.pocketknife.profiles.ActivePrintProfileResolver.Decision
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import kotlin.test.Test
import kotlin.test.assertEquals

/** Print settings AC7 resolver matrix (pure): keep / same layer height / default / seed / custom. */
class ActivePrintProfileResolverTest {
    private fun ref(name: String) = LibraryRef(LibraryKind.Process, "Voron", name)

    private val bambu016 = ref("0.16mm Optimal @BBL P2S")
    private val v016Fine = ref("0.16mm Fine @Voron")
    private val v016Standard = ref("0.16mm Standard @Voron")
    private val v020 = ref("0.20mm Standard @Voron")
    private val v020Strong = ref("0.20mm Strong @Voron")
    private val v028 = ref("0.28mm Draft @Voron")
    private val heights = mapOf(bambu016 to "0.16", v016Fine to "0.16", v016Standard to "0.16", v020 to "0.2", v020Strong to "0.20", v028 to "0.28")
    private val compatible = listOf(v028, v020Strong, v016Fine, v016Standard, v020)

    private fun resolve(
        current: Current,
        compatible: List<LibraryRef> = this.compatible,
        default: LibraryRef? = v020,
    ) = ActivePrintProfileResolver.resolve(
        current = current,
        printerName = "Voron 2.4 350",
        compatible = compatible,
        layerHeightOf = { heights[it].orEmpty() },
        default = default,
    )

    @Test
    fun `AC7 a compatible profile is kept`() {
        assertEquals(Decision.Keep, resolve(Current(base = v020, name = v020.name, layerHeight = "0.2")))
    }

    @Test
    fun `AC7 an incompatible profile becomes the compatible one with the same layer height and Standard wins the tie`() {
        val decision = resolve(Current(base = bambu016, name = bambu016.name, layerHeight = "0.16"))
        assertEquals(
            Decision.Switch(to = v016Standard, message = "Switched to 0.16mm Standard; 0.16mm Optimal is not compatible with Voron 2.4 350."),
            decision,
        )
        val fine = resolve(Current(base = bambu016, name = bambu016.name, layerHeight = "0.160"), compatible = listOf(v016Fine, ref("0.16mm Zzz @Voron")).also { })
        assertEquals(v016Fine, (fine as Decision.Switch).to, "no Standard: name order")
    }

    @Test
    fun `AC7 layer heights compare as numbers`() {
        val decision = resolve(Current(base = bambu016, name = bambu016.name, layerHeight = "0.2")) as Decision.Switch
        assertEquals(v020, decision.to, "0.2 equals 0.20; Standard first")
    }

    @Test
    fun `AC7 no compatible profile with that layer height switches to the printer default`() {
        val decision = resolve(Current(base = bambu016, name = bambu016.name, layerHeight = "0.08"), default = v020Strong) as Decision.Switch
        assertEquals(v020Strong, decision.to)
        assertEquals("Switched to 0.20mm Strong; 0.16mm Optimal is not compatible with Voron 2.4 350.", decision.message)
        val unknown = resolve(Current(base = bambu016, name = bambu016.name, layerHeight = "")) as Decision.Switch
        assertEquals(v020, unknown.to, "an unknown layer height goes to the default")
    }

    @Test
    fun `AC7 without a default the seed is used`() {
        val decision = resolve(Current(base = bambu016, name = bambu016.name, layerHeight = "0.08"), default = null) as Decision.Switch
        assertEquals(Library.SEED_PRINT, decision.to)
    }

    @Test
    fun `AC7 a custom profile never switches`() {
        assertEquals(Decision.Keep, resolve(Current(base = null, name = "My profile", layerHeight = "0.08"), compatible = emptyList(), default = null))
    }

    @Test
    fun `AC7 a profile whose replacement would be itself is kept`() {
        assertEquals(Decision.Keep, resolve(Current(base = Library.SEED_PRINT, name = Library.SEED_PRINT.name, layerHeight = "0.08"), compatible = emptyList(), default = null))
    }
}
