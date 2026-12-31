package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.settings.demo.DemoSchema
import de.crysxd.pocketknife.settings.demo.InMemoryEditSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The host: flow wiring and the save effect (AC12). */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsEditorTest {
    @Test
    fun `AC12 save sends the changes once and closes`() = runTest {
        val session = InMemoryEditSession.library()
        val editor = SettingsEditor(scope = this, schema = DemoSchema.compiled, session = session, decimalSeparator = '.')
        editor.onTextChanged(rowId = "layer_height", text = "0.3")
        assertTrue(editor.state.value.canSave)
        editor.onSave()
        assertTrue(editor.state.value.saving)
        editor.onSave() // second tap while saving: ignored
        advanceUntilIdle()
        assertEquals(1, session.saved.size)
        assertEquals(mapOf("layer_height" to "0.3"), session.saved.single().changes)
        assertEquals("Demo printer", session.saved.single().name)
        assertTrue(editor.state.value.closed)
        assertFalse(editor.state.value.saving)
    }

    @Test
    fun `AC12 failed save keeps the draft and prompts and and retry works`() = runTest {
        val session = InMemoryEditSession.library()
        session.failure = IllegalStateException("Disk full")
        val editor = SettingsEditor(scope = this, schema = DemoSchema.compiled, session = session, decimalSeparator = '.')
        editor.onTextChanged(rowId = "layer_height", text = "0.3")
        editor.onSave()
        advanceUntilIdle()
        var s = editor.state.value
        assertFalse(s.closed)
        assertFalse(s.saving)
        assertEquals(PromptKind.SaveFailed, s.prompt?.kind)
        assertEquals("Disk full", s.prompt?.message)
        assertTrue(s.canSave)
        assertEquals("0.3", s.sections.flatMap { it.rows }.first { it.id == "layer_height" }.value)
        // Try again succeeds.
        session.failure = null
        editor.onPromptConfirmed()
        advanceUntilIdle()
        s = editor.state.value
        assertTrue(s.closed)
        assertEquals(1, session.saved.size)
    }

    @Test
    fun `invalid input blocks onSave and intents flow into state`() = runTest {
        val session = InMemoryEditSession.library()
        val editor = SettingsEditor(scope = this, schema = DemoSchema.compiled, session = session, decimalSeparator = '.')
        editor.onTextChanged(rowId = "layer_height", text = "abc")
        editor.onSave()
        advanceUntilIdle()
        assertTrue(session.saved.isEmpty())
        editor.onCancel()
        assertEquals(PromptKind.FixInvalid, editor.state.value.prompt?.kind)
        editor.onPromptDismissed()
        assertTrue(editor.state.value.closed)
    }
}
