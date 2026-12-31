package de.crysxd.pocketknife.feature.pro

enum class PaywallPhase { Plans, Busy, SuccessPro, SuccessTrial, Failed, Pending, NothingFound, KeepPrinter, CancelSubscription }

/**
 * Icon of a result screen: the yellow heart, a red "!", a neutral "?", a spinner while checking purchases, an amber "!"
 * (AC26: cancel your subscription).
 */
enum class ResultKind { Ok, Error, Info, Busy, Warning }

enum class ResultActionStyle { Primary, Quiet }

/** One radio row. [id] is the config plan key (`trial`, `monthly`, `yearly`, `lifetime`). */
data class PlanRow(
    val id: String,
    val name: String,
    val subtitle: String,
    /** Localized store price with its period ("4,99 € / month"), "Free", "Price unavailable" or blank while loading. */
    val price: String,
    val tag: String?,
    val selected: Boolean,
    /** AC28: the sale row: tag white on the accent colour, price bold in the accent colour and one step larger, the old price muted above. */
    val highlight: Boolean = false,
    /** AC26: the full Lifetime price, crossed out next to [price] (with tag "-30%"); null when there is no discount to show. */
    val originalPrice: String? = null,
    /** Screen reader text for [originalPrice] ("instead of 49,99 €"). */
    val originalPriceA11y: String? = null,
    /** Cross-app spec P6: the discount box under this row (the Lifetime row); null = none. */
    val discountBox: DiscountBoxState? = null,
)

/** Cross-app spec P7: a link for the host to open; [preferOctoApp] = hand it to the OctoApp package (Android). Answered with `onOctoAppLaunched`. */
data class OctoAppLaunch(val url: String, val preferOctoApp: Boolean)

data class FeatureRow(
    val id: String,
    val title: String,
    val subtitle: String,
    /** 24 x 24 stroke glyph (SVG path data). */
    val iconPath: String,
    /** The feature that opened the paywall (amber row). */
    val highlighted: Boolean,
)

/** One row of the keep sheet (AC17): a printer model, [id] = model key. [subtitle] "Used 3 days ago", null without a recorded use. */
data class KeepRow(val id: String, val name: String, val subtitle: String?, val selected: Boolean)

/** [id] goes back to `PaywallViewModel.onResultAction`. */
data class ResultAction(val id: String, val label: String, val style: ResultActionStyle, val enabled: Boolean = true)

/** Render-ready paywall sheet (pro spec, State contract). Hosted app-wide; every field is display text or a flag. */
data class PaywallState(
    val visible: Boolean,
    val phase: PaywallPhase,
    /** "Pocket Knife Pro" and the intro under the photo (Plans / Busy while buying). */
    val title: String,
    val intro: String,
    val note: String,
    val kicker: String?,
    val plans: List<PlanRow>,
    val features: List<FeatureRow>,
    /** AC12: "Can't reach <store>. Check your connection." */
    val pricesUnavailable: String?,
    val primaryLabel: String,
    val primaryEnabled: Boolean,
    /** Spinner in the primary button; plans, restore and close are disabled (AC13). */
    val busy: Boolean,
    /** AC15: false while the system purchase sheet is up; AC26: false on the cancel-your-subscription screen (only its button leaves it). */
    val closeEnabled: Boolean,
    val closeLabel: String,
    val plansLabel: String,
    val showRestore: Boolean,
    val restoreLabel: String,
    /** AC25: "Test purchases: ..." above the primary button while the store is the sandbox (TestFlight, App Review); null otherwise. */
    val testStoreNote: String? = null,
    val resultKind: ResultKind?,
    val resultTitle: String?,
    val resultText: String?,
    val resultActions: List<ResultAction>,
    /** AC17 (phase KeepPrinter): one row per printer model, most recently used first. Empty in every other phase. */
    val keepRows: List<KeepRow> = emptyList(),
    /** AC17: "Unlock Pro" under the primary button of the keep sheet (opens the paywall); null outside the keep sheet. */
    val keepUnlockLabel: String? = null,
    val keepListLabel: String = "",
    /** AC18: "Keep this printer instead" under the plans while the one switch is unused, null otherwise. */
    val showKeepInstead: String? = null,
    /** "Keeping <name>" after a keep choice; shown by the host above every screen, answered with `onToastShown`. */
    val toast: de.crysxd.pocketknife.feature.project.ToastState? = null,
    /** AC26: one-shot, the store's subscription management to open (the host opens it, then calls `onUrlOpened`). */
    val openUrl: String? = null,
    /** AC28: the sale card between the intro and the plans; null = none. A tap calls `onSaleBannerClicked`. */
    val saleBanner: SaleBannerState? = null,
    /** Cross-app spec P2: small print under the buttons while the Lifetime row sells an OctoApp discount product. */
    val footnote: String? = null,
    /** Cross-app spec P7: one-shot, OctoApp's store page or purchase screen. */
    val octoAppLaunch: OctoAppLaunch? = null,
) {
    val showsKeep: Boolean get() = phase == PaywallPhase.KeepPrinter

    /** The result screen shows instead of the plans (everything but [PaywallPhase.Plans], and Busy while buying keeps the plans). */
    val showsResult: Boolean get() = resultTitle != null

    /** The top close (X): hidden on a result screen that has its own actions (Close / Done there; the X was redundant). */
    val showsCloseButton: Boolean get() = !(showsResult && resultActions.isNotEmpty())
}

/** What App settings needs of the paywall (AC16, AC14). */
interface PaywallEntry {
    /** The Pro row of App settings: the paywall without a kicker. */
    fun onOpenFromSettings()

    /** "Already bought Pro on this account?": restore, shown as the busy / result sheet. */
    fun onRestoreFromSettings()

    /** AC26: "Switch to lifetime" of a subscriber: the paywall with the one lifetime plan. */
    fun onSwitchToLifetime()

    /** AC28: the sale card of the project list: the paywall with the sale plan preselected. */
    fun onOpenSale()
}
