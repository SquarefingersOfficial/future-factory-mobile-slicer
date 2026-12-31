package de.crysxd.pocketknife.core

import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleDecimalSeparator
import platform.Foundation.currentLocale

internal actual fun platformDecimalSeparator(): Char =
    (NSLocale.currentLocale.objectForKey(NSLocaleDecimalSeparator) as? String)?.firstOrNull() ?: '.'
