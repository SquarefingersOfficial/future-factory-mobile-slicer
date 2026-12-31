package de.crysxd.pocketknife.core

import android.view.InputDevice

internal actual fun platformPrefersPen(): Boolean = try {
    InputDevice.getDeviceIds().any { id ->
        val sources = InputDevice.getDevice(id)?.sources ?: 0
        (sources and InputDevice.SOURCE_STYLUS) == InputDevice.SOURCE_STYLUS
    }
} catch (e: Exception) {
    false
}
