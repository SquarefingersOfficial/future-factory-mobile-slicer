package de.crysxd.pocketknife.core

/** Currency symbol of the device locale ("€", "$"), empty when unknown; label only, prices are never converted (filaments AC20). */
internal expect fun platformCurrencySymbol(): String
