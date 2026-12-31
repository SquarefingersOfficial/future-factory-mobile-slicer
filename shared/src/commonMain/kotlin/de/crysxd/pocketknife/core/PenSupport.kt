package de.crysxd.pocketknife.core

/**
 * Painting AC31: true when the system already says a pen is in use: iPadOS "Only Draw with Apple Pencil"
 * (`UIPencilInteraction.prefersPencilOnlyDrawing`), or an Android input device with `SOURCE_STYLUS` (S Pen, connected stylus).
 * Not a promise that a pen exists; the app also remembers earlier pen use (`Preferences.penUsed`) and switches on the first pen touch / hover.
 */
internal expect fun platformPrefersPen(): Boolean
