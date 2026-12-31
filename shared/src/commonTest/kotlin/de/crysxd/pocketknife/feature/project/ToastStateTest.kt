package de.crysxd.pocketknife.feature.project

import kotlin.test.Test
import kotlin.test.assertEquals

class ToastStateTest {
    @Test
    fun everyToastDefaultsToFiveSeconds() {
        assertEquals(expected = 5000L, actual = ToastState(message = "x", actionLabel = null, id = 1).durationMs)
        assertEquals(expected = 5000L, actual = ToastState(message = "x", actionLabel = "Undo", id = 2).durationMs)
    }
}
