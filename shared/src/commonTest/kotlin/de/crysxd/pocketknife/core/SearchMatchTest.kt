package de.crysxd.pocketknife.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SearchMatchTest {
    private val text = "bambu lab bambu lab a1 mini".lowercase()

    @Test
    fun `blank query matches all`() {
        assertTrue(matchesAllWords(text, ""))
        assertTrue(matchesAllWords(text, "   "))
    }

    @Test
    fun `multi word order independent case insensitive with extra spaces`() {
        assertTrue(matchesAllWords(text, "bambu a1"))
        assertTrue(matchesAllWords(text, "a1 bambu"))
        assertTrue(matchesAllWords(text, "  BAMBU    A1 "))
    }

    @Test
    fun `every word must match`() {
        assertFalse(matchesAllWords(text, "bambu x1"))
        assertFalse(matchesAllWords(text, "prusa"))
    }

    @Test
    fun `search words split once match like the single call and tabs and newlines count as spaces`() {
        val words = SearchWords(" Bambu\tA1\n")
        assertTrue(words.matches(text))
        assertFalse(SearchWords("bambu x1").matches(text))
        assertTrue(SearchWords("").matches(text))
    }
}
