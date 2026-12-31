package de.crysxd.pocketknife.core

import java.text.NumberFormat

internal actual fun formatCurrency(amount: Double): String = NumberFormat.getCurrencyInstance().format(amount)
