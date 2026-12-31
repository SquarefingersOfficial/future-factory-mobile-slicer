package de.crysxd.pocketknife.core

/** Last write time of the file at [path] in epoch ms, null when it does not exist. kotlinx-io has no call for it. */
internal expect fun fileModifiedAt(path: String): Long?
