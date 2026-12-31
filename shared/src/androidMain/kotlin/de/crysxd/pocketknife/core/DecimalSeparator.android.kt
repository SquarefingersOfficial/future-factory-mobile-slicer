package de.crysxd.pocketknife.core

import java.text.DecimalFormatSymbols

internal actual fun platformDecimalSeparator(): Char = DecimalFormatSymbols.getInstance().decimalSeparator
