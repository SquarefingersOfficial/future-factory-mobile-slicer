package de.crysxd.pocketknife.ui.common

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Where toasts are centred (tablet-layout AC31): the editor's split view reports the width its sidebar takes at the start, so toasts sit
 * in the middle of the canvas beside it, also those of hosts outside the editor (Print). 0 = the whole window.
 * Mirror: iosApp/Editor/ToastArea.swift
 */
internal object ToastArea {
    var start: Dp by mutableStateOf(0.dp)
        private set

    @Composable
    fun Report(start: Dp) {
        DisposableEffect(start) {
            ToastArea.start = start
            onDispose { ToastArea.start = 0.dp }
        }
    }
}

/** On every toast that can show over the editor. */
@Composable
internal fun Modifier.besideSidebar(): Modifier = padding(start = ToastArea.start)
