package de.crysxd.pocketknife.core

/** [amount] as money in the device locale's currency ("€1.39"); no conversion, Orca prices carry no currency (multi-plate AC28). */
internal expect fun formatCurrency(amount: Double): String
