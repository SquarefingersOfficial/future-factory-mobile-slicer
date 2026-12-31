package de.crysxd.pocketknife.ui.editor

import android.view.KeyEvent
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import de.crysxd.pocketknife.feature.editor.EditorAction
import de.crysxd.pocketknife.feature.editor.ShortcutKey
import de.crysxd.pocketknife.feature.editor.ShortcutState

/**
 * Hardware keyboard shortcuts of the activity window. The activity asks before any view does, so they work while the canvas' WebView
 * has the focus. Dialogs, sheets and menus are windows of their own and never get here.
 */
object KeyShortcuts {
    private var handler: ((KeyEvent) -> Boolean)? = null
    private val taken = mutableSetOf<Int>()

    internal fun register(next: (KeyEvent) -> Boolean): () -> Unit {
        handler = next
        return { if (handler === next) handler = null }
    }

    /** True = the key was a shortcut. [focused]: the view with the focus; while it takes text, the system's keys apply. */
    fun dispatch(event: KeyEvent, focused: View?): Boolean {
        // The release of a taken key is taken too: a focused button would click on the release of Return.
        if (event.action == KeyEvent.ACTION_UP) return taken.remove(event.keyCode)
        if (event.action != KeyEvent.ACTION_DOWN || focused?.onCheckIsTextEditor() == true) return false
        if (handler?.invoke(event) != true) return false
        taken += event.keyCode
        return true
    }
}

private fun keyOf(keyCode: Int): ShortcutKey? = when (keyCode) {
    KeyEvent.KEYCODE_A -> ShortcutKey.A
    KeyEvent.KEYCODE_C -> ShortcutKey.C
    KeyEvent.KEYCODE_X -> ShortcutKey.X
    KeyEvent.KEYCODE_V -> ShortcutKey.V
    KeyEvent.KEYCODE_D -> ShortcutKey.D
    KeyEvent.KEYCODE_Z -> ShortcutKey.Z
    KeyEvent.KEYCODE_R -> ShortcutKey.R
    KeyEvent.KEYCODE_O -> ShortcutKey.O
    KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL -> ShortcutKey.Delete
    KeyEvent.KEYCODE_LEFT_BRACKET -> ShortcutKey.BracketLeft
    KeyEvent.KEYCODE_RIGHT_BRACKET -> ShortcutKey.BracketRight
    KeyEvent.KEYCODE_ESCAPE -> ShortcutKey.Escape
    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> ShortcutKey.Return
    else -> null
}

@Composable
actual fun KeyShortcutsEffect(
    shortcuts: List<ShortcutState>,
    onShortcut: (EditorAction) -> Boolean,
) {
    val current by rememberUpdatedState(shortcuts)
    val perform by rememberUpdatedState(onShortcut)
    DisposableEffect(Unit) {
        val unregister = KeyShortcuts.register { event ->
            val key = keyOf(event.keyCode)
            val plain = !event.isAltPressed && !event.isMetaPressed && !event.isShiftPressed
            val match = current.firstOrNull { it.enabled && it.shortcut.key == key && it.shortcut.command == event.isCtrlPressed && plain }
            // A held key repeats the brush size only.
            when {
                match == null -> false
                // A held key repeats the brush size only; the repeats of a taken key stay taken.
                event.repeatCount > 0 && match.action != EditorAction.BrushSmaller && match.action != EditorAction.BrushLarger -> true
                else -> perform(match.action)
            }
        }
        onDispose { unregister() }
    }
}
