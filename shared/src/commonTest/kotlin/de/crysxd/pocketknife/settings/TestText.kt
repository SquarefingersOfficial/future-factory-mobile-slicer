package de.crysxd.pocketknife.settings

/** Summaries carry no-break spaces and word joiners (Strings.keepUnits): tests compare the plain text. */
internal fun String.plain(): String = replace(' ', ' ').replace("⁠", "")
