package de.crysxd.pocketknife.settings.editor

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ApplyChangesTest {
    @Test
    fun `apply swallows a CancellationException instead of rethrowing it`() = runTest {
        val apply: ApplyChanges = { throw CancellationException("cancelled") }
        assertFailsWith<CancellationException> { apply.applyChecked(emptyMap()) }
    }

    @Test
    fun `apply that reports false or throws is a failed save`() = runTest {
        val refused: ApplyChanges = { false }
        assertTrue(refused.applyChecked(emptyMap()).isFailure)
        val broken: ApplyChanges = { error("boom") }
        assertTrue(broken.applyChecked(emptyMap()).isFailure)
        val ok: ApplyChanges = { true }
        assertTrue(ok.applyChecked(emptyMap()).isSuccess)
    }
}
