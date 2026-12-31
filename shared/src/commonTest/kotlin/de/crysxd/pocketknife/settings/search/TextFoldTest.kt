package de.crysxd.pocketknife.settings.search

import kotlin.test.Test
import kotlin.test.assertEquals

class TextFoldTest {
    @Test
    fun `fold lower cases and strips Latin-1 diacritics`() {
        assertEquals("aaaaaa", TextFold.fold("ÀÁÂÃÄÅ"))
        assertEquals("schichthohe uberblick cafe nino", TextFold.fold("Schichthöhe Überblick Café Niño"))
        assertEquals("ss", TextFold.fold("ßS"))
        assertEquals("oooo", TextFold.fold("ÒØöø"))
    }

    @Test
    fun `fold strips Latin Extended-A diacritics`() {
        assertEquals("lodz sacz cesky", TextFold.fold("Łódź Śącz Český"))
        assertEquals("gaga sgie", TextFold.fold("Ğąğa ŞĞIE"))
        assertEquals("zzz", TextFold.fold("ŹŻŽ"))
    }

    @Test
    fun `fold keeps the length so match ranges stay valid in the original`() {
        val s = "Größe ŁŒÆ ÿ Ünï Çödé 123 ABC xyz ÀÉÎÕÜ"
        assertEquals(s.length, TextFold.fold(s).length)
    }

    @Test
    fun `fold passes through text it does not know and lower cases it`() {
        assertEquals("0.2 mm / 15%", TextFold.fold("0.2 MM / 15%"))
        assertEquals("σ", TextFold.fold("Σ"))
    }
}
