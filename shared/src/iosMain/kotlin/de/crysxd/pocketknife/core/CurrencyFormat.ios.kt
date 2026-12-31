package de.crysxd.pocketknife.core

import platform.Foundation.NSNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterCurrencyStyle

internal actual fun formatCurrency(amount: Double): String {
    val formatter = NSNumberFormatter().apply { numberStyle = NSNumberFormatterCurrencyStyle }
    return formatter.stringFromNumber(NSNumber(double = amount)) ?: amount.toString()
}
