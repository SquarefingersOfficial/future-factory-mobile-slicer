package de.crysxd.pocketknife.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The App settings "Theme" choice (dark-mode spec AC1). The order is the order of the options. */
enum class Appearance { System, Light, Dark }

/**
 * The one owner of the appearance: the persisted choice and what it resolves to on this device right now. Only the platform knows
 * what [Appearance.System] means, so the UI root reports the resolved flag back ([resolve]). Main thread.
 */
class AppearanceSetting(private val preferences: Preferences) {
    private val mutableAppearance = MutableStateFlow(preferences.appearance)
    val appearance: StateFlow<Appearance> = mutableAppearance

    private val mutableDark = MutableStateFlow(preferences.appearance == Appearance.Dark)

    /** The resolved appearance, for the few things that are not drawn by the UI toolkit (the canvas floor grid). */
    val dark: StateFlow<Boolean> = mutableDark

    fun select(value: Appearance) {
        preferences.appearance = value
        mutableAppearance.value = value
    }

    fun resolve(dark: Boolean) {
        mutableDark.value = dark
    }
}
