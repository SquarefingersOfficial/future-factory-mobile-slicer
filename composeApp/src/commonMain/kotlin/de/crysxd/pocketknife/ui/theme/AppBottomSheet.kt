package de.crysxd.pocketknife.ui.theme

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

/**
 * Closes the enclosing [AppBottomSheet] with its slide-down animation, then calls its `onDismissRequest`. Use it for Done / Close buttons
 * inside a sheet: calling the view model directly removes the sheet at once ("Done just makes it disappear").
 */
val LocalSheetDismiss = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * Material [ModalBottomSheet] whose drag handle has no ripple (M3 makes the handle clickable, the ripple drew a square
 * around it). The ripple is switched off around the sheet and on again for [content], so rows and buttons inside keep theirs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    sheetMaxWidth: Dp = BottomSheetDefaults.SheetMaxWidth,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    properties: ModalBottomSheetProperties = ModalBottomSheetProperties(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val ripple = LocalRippleConfiguration.current
    val scope = rememberCoroutineScope()
    val dismiss: () -> Unit = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismissRequest() } }
    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            modifier = modifier,
            sheetState = sheetState,
            sheetMaxWidth = sheetMaxWidth,
            containerColor = containerColor,
            properties = properties,
        ) {
            CompositionLocalProvider(LocalRippleConfiguration provides ripple, LocalSheetDismiss provides dismiss) { content() }
        }
    }
}
