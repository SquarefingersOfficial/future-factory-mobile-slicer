package de.crysxd.pocketknife.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class FormatTest {
    @Test
    fun printTime() {
        assertEquals("2h 14m", (2.hours + 14.minutes).formatPrintTime())
        assertEquals("14m", (14.minutes + 10.seconds).formatPrintTime())
        assertEquals("45s", 45.seconds.formatPrintTime())
        assertEquals("1h 0m", (59.minutes + 50.seconds).formatPrintTime())
    }

    @Test
    fun grams() {
        assertEquals("38 g", formatGrams(38.4))
        assertEquals("3.2 g", formatGrams(3.24))
        assertEquals("0.0 g", formatGrams(0.0))
    }
}
