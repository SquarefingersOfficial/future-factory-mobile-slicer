package de.crysxd.pocketknife.feature.print

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Handoff contract sections 4 and 5: links and results, against results.txt. */
class HandoffLinksTest {
    @Test
    fun `AC16 results txt parses to the expected results`() {
        val lines = fixture("results.txt").lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(7, lines.size)
        for (line in lines) {
            val parts = line.split(" | ").map { it.trim().removeSuffix(" |").removeSuffix("|").trim() }
            val result = HandoffLinks.parseResult(parts[0])!!
            assertEquals(parts[1], result.id, line)
            val expectedKind = when (parts[2]) {
                "printing" -> OctoAppResultKind.Printing
                "uploaded" -> OctoAppResultKind.Uploaded
                "offline" -> OctoAppResultKind.Offline
                "busy" -> OctoAppResultKind.Busy
                "cancelled" -> OctoAppResultKind.Cancelled
                else -> OctoAppResultKind.Failed
            }
            assertEquals(expectedKind, result.kind, line)
            assertEquals(parts[3], result.printer, line)
            assertEquals(parts.getOrNull(4)?.trim()?.takeIf { it.isNotEmpty() }, result.message, line)
        }
    }

    @Test
    fun `stored result json parses like a return url`() {
        val result = HandoffLinks.parseResult("""{"v":1,"id":"abc","result":"printing","printer":"p2s"}""")!!
        assertEquals(OctoAppResultKind.Printing, result.kind)
        assertEquals("p2s", result.printer)
        assertNull(HandoffLinks.parseResult("https://example.com"))
        assertNull(HandoffLinks.parseResult("pocketknife://print-result?v=1&result=busy"))
    }

    @Test
    fun `a result id that is not a single path segment is rejected`() {
        for (id in listOf("..", ".", "a%2Fb", "..%2F..", "a%5Cb", "a%00b")) {
            assertNull(HandoffLinks.parseResult("pocketknife://print-result?v=1&id=$id&result=failed&printer=x"), id)
        }
        assertNull(HandoffLinks.parseResult("""{"v":1,"id":"../x","result":"failed","printer":"p"}"""))
    }

    @Test
    fun `AC14 print link percent encodes every value`() {
        val url = HandoffLinks.printUrl(handoffId = "id1", printerId = "p 1", action = "print", fileName = "Benchy; ü.gcode", timeSeconds = 6120, grams = 18.4)
        assertEquals(
            "octoapp-print://print?v=1&id=id1&printer=p%201&action=print&name=Benchy%3B%20%C3%BC.gcode&time=6120&grams=18.4&return=pocketknife%3A%2F%2Fprint-result",
            url,
        )
        assertEquals("Benchy; ü.gcode", HandoffLinks.decode("Benchy%3B%20%C3%BC.gcode"))
        assertTrue(HandoffLinks.mimeTypeOf("a.gcode.3mf") == "model/3mf" && HandoffLinks.mimeTypeOf("a.gcode") == "text/x-gcode")
    }
}
