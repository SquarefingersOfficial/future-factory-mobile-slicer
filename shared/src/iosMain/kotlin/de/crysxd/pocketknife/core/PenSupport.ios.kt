package de.crysxd.pocketknife.core

import platform.UIKit.UIPencilInteraction

internal actual fun platformPrefersPen(): Boolean = UIPencilInteraction.prefersPencilOnlyDrawing
