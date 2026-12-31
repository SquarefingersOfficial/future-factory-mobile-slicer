package de.crysxd.pocketknife.core

import platform.Foundation.NSLocale
import platform.Foundation.currencySymbol
import platform.Foundation.currentLocale

internal actual fun platformCurrencySymbol(): String = NSLocale.currentLocale.currencySymbol ?: ""
