package de.crysxd.pocketknife.ui.editor

import de.crysxd.pocketknife.ui.theme.AccentButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.editor.GcodeErrorState

/**
 * "Printer G-code has an error" (printers AC26): the engine message, "Edit <field>" (opens that G-code field of the printer) and Close.
 * Mirror: iosApp/Editor/GcodeErrorSheet.swift
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GcodeErrorSheet(state: GcodeErrorState, onEdit: () -> Unit, onClose: () -> Unit) {
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(state.title, style = MaterialTheme.typography.headlineSmall)
            Text(
                state.message,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp))
                    .padding(12.dp),
            )
            AccentButton(onClick = onEdit, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(state.editLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            PillTextButton(onClick = onClose, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Text(state.closeLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
