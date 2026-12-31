package de.crysxd.pocketknife.core

import java.io.File

internal actual fun fileModifiedAt(path: String): Long? = File(path).lastModified().takeIf { it > 0 }
