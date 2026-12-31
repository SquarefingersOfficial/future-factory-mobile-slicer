package de.crysxd.pocketknife.core

import java.util.Currency
import java.util.Locale

internal actual fun platformCurrencySymbol(): String =
    try {
        Currency.getInstance(Locale.getDefault()).getSymbol(Locale.getDefault())
    } catch (e: IllegalArgumentException) {
        ""
    }
