package de.crysxd.pocketknife.core

import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.time.Duration

/** "2h 14m", "14m", "45s". */
fun Duration.formatPrintTime(): String {
    val totalSeconds = inWholeSeconds
    if (totalSeconds < 60) return "${totalSeconds}s"
    val totalMinutes = (totalSeconds + 30) / 60
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}

/** "38 g", "3.2 g". */
fun formatGrams(grams: Double): String = when {
    grams >= 10 -> "${grams.roundToInt()} g"
    else -> {
        val tenths = (grams * 10).roundToLong()
        "${tenths / 10}.${tenths % 10} g"
    }
}
