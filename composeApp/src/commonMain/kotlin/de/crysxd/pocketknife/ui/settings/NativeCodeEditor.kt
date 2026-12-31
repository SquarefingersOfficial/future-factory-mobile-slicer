package de.crysxd.pocketknife.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/** Lets the UI read the native view's cursor (UTF-16 offset) when a chip is tapped; the actual fills [cursor]. */
class CodeEditorHandle {
    var cursor: () -> Int = { 0 }
}

/**
 * Native multi-line text view for G-code (Android `EditText`): monospace, soft wrap, no suggestions / autocorrect /
 * autocapitalization. It owns the text: [initialText] is loaded only when [revision] changes (open, insert), every edit goes
 * to [onTextChanged]. A plain Compose text field re-lays out the whole string per keystroke; a 10k line text needs the native view.
 */
@Composable
expect fun NativeCodeEditor(
    initialText: String,
    revision: Int,
    cursor: Int,
    handle: CodeEditorHandle,
    textColor: Color,
    onTextChanged: (String) -> Unit,
    modifier: Modifier,
)
