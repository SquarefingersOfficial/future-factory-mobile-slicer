package de.crysxd.pocketknife.feature.print

import de.crysxd.pocketknife.feature.editor.ShareState
import de.crysxd.pocketknife.feature.project.ToastState

/** State of the Print sheet (octoapp-print spec "State contract"). Render-ready: the UIs only draw it and forward intents. */
data class PrintSheetState(
    val visible: Boolean = false,
    /** "Benchy test plate.gcode" (`.gcode.3mf` for Bambu printers). */
    val title: String = "",
    /** "1h 42m · 18.4 g · Voron 2.4 350". */
    val subtitle: String = "",
    /** The platform read takes longer than 300 ms (AC2): a small progress row. */
    val loading: Boolean = false,
    val content: PrintSheetContent = PrintSheetContent.Loading(message = ""),
    /** AC19. */
    val stale: StaleWarning? = null,
    val shareEnabled: Boolean = false,
    val shareLabel: String = "",
    val shareHint: String = "",
    val closeLabel: String = "",
    /** AC11. */
    val mismatch: MismatchDialog? = null,
    /** One-shot effects, answered by the UI. */
    val share: ShareState? = null,
    val handoff: HandoffRequest? = null,
    val launch: LaunchTarget? = null,
    /** Result toast (AC16); the hosts render it like the editor's toast and answer with `onToastExpired` / `onToastActionClicked`. */
    val toast: ToastState? = null,
)

sealed interface PrintSheetContent {
    /** Before the platform read finished (shown only after 300 ms, AC2). */
    data class Loading(val message: String) : PrintSheetContent

    data class Printers(
        val header: String,
        val rows: List<PrinterRow>,
        val uploadAndPrintLabel: String,
        val uploadOnlyLabel: String,
        /** AC10, AC15, AC19. */
        val actionsEnabled: Boolean,
    ) : PrintSheetContent

    data class NoPrinters(val title: String, val message: String, val openLabel: String) : PrintSheetContent

    data class UpdateNeeded(val title: String, val message: String) : PrintSheetContent

    data class NotInstalled(
        /** Null after the dismiss (AC7). */
        val promo: Promo?,
        /** "Print with OctoApp" quiet link, null while the promo is shown. */
        val reopenLabel: String?,
    ) : PrintSheetContent
}

enum class TagKind { Accent, Neutral, Warning }

data class PrinterRow(
    val id: String,
    val name: String,
    /** "Moonraker · Klipper · 350 × 350 × 340 mm". */
    val detail: String,
    val selected: Boolean,
    val dimmed: Boolean,
    val tag: String?,
    val tagKind: TagKind,
)

data class Promo(val title: String, val message: String, val buttonLabel: String, val dismissLabel: String)

data class StaleWarning(val message: String, val actionLabel: String)

data class MismatchDialog(val message: String, val confirmLabel: String, val cancelLabel: String)

/** What the UI opens for [PrintSheetState.launch]; answered with `onLaunched`. */
sealed interface LaunchTarget {
    data object OpenOctoApp : LaunchTarget
    data class Store(val url: String) : LaunchTarget
}
