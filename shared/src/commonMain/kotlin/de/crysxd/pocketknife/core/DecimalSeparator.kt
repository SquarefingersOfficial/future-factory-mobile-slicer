package de.crysxd.pocketknife.core

/** Decimal separator of the device locale ('.' or ','); used to display numbers, never to store them. */
internal expect fun platformDecimalSeparator(): Char
