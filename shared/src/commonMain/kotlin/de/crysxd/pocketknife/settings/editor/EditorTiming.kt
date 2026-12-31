package de.crysxd.pocketknife.settings.editor

import io.github.aakira.napier.Napier
import kotlin.time.Duration

/**
 * Debug-only keystroke timing: while [enabled] (switched on by the `editorTiming` debug command, which only exists in
 * debug / benchmark builds) every row or search keystroke logs `PK_TIMING editorKeystroke <ms> row|search`, measured around reduce +
 * project + emission of the new state. Nothing runs while it is off.
 */
internal object EditorTiming {
    var enabled: Boolean = false

    fun report(kind: String, elapsed: Duration) {
        val micros = elapsed.inWholeMicroseconds
        Napier.i(tag = "EditorTiming", message = "PK_TIMING editorKeystroke ${micros / 1000}.${(micros % 1000).toString().padStart(3, '0')} $kind")
    }
}
