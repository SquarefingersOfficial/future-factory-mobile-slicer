package de.crysxd.pocketknife.ui.settings

import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView

@Composable
actual fun NativeCodeEditor(
    initialText: String,
    revision: Int,
    cursor: Int,
    handle: CodeEditorHandle,
    textColor: Color,
    onTextChanged: (String) -> Unit,
    modifier: Modifier,
) {
    val state = remember { LoadState() }
    // The editor leaves the screen focused (Save, Cancel, back) and the keyboard would stay open over the settings. The
    // EditText is already detached here, so close it through the Compose host view, which keeps its window.
    val hostView = LocalView.current
    DisposableEffect(hostView) {
        onDispose {
            hostView.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(hostView.windowToken, 0)
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            EditText(context).apply {
                typeface = Typeface.MONOSPACE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                background = null
                gravity = Gravity.TOP or Gravity.START
                val h = (16 * resources.displayMetrics.density).toInt()
                val v = (12 * resources.displayMetrics.density).toInt()
                setPadding(h, v, h, v)
                setHorizontallyScrolling(false)
                // multi line, no suggestions or autocorrect, no autocapitalization (no CAP_* flag)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
                setHighlightColor(AndroidColor.argb(60, 194, 65, 12))
                handle.cursor = { selectionStart.coerceAtLeast(0) }
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        if (!state.loading) state.callback(s?.toString().orEmpty())
                    }
                })
            }
        },
        update = { view ->
            state.callback = onTextChanged
            view.setTextColor(textColor.toArgb())
            if (state.loadedRevision != revision) {
                state.loadedRevision = revision
                state.loading = true
                view.setText(initialText)
                view.setSelection(cursor.coerceIn(0, view.text.length))
                state.loading = false
                if (revision == 0) view.requestFocus()
            }
        },
    )
}

private class LoadState {
    var loadedRevision: Int = -1
    var loading: Boolean = false
    var callback: (String) -> Unit = {}
}
