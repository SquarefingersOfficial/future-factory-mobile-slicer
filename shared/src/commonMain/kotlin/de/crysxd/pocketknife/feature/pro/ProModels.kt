package de.crysxd.pocketknife.feature.pro

enum class ProTier { Free, Trial, Pro }

enum class ProFeature { AdvancedPrintSettings, Duplicate, MultiplePrinters, MultiColor }

enum class ProPlan { Monthly, Yearly, Lifetime }

/** Which store sells Pro on this platform (expect / actual, `ProPlatform.kt`). */
enum class StoreKind(val displayName: String) {
    AppStore("the App Store"),
    GooglePlay("Google Play"),
}

/**
 * App-wide Pro state (State contract). Every gated view model reads it and puts render-ready flags into its own state.
 * Entitled = [tier] Trial or Pro.
 */
data class ProState(
    val tier: ProTier,
    /** The plan behind [ProTier.Pro]; null for Free / Trial and for unlocked beta builds. */
    val plan: ProPlan? = null,
    /** End of the running trial (epoch ms), null unless [tier] is Trial. */
    val trialEndsAt: Long? = null,
    /** Pro badges show (AC5: Free and Trial). */
    val showBadges: Boolean,
    /** The trial was never used (AC2); false = the paywall drops the trial plan. */
    val trialAvailable: Boolean,
    /** Free after having been entitled (AC19: Advanced is read-only). */
    val lapsed: Boolean,
    /** Model key of the kept printer model while a limit is active; null = no limit active. */
    val keptPrinterModel: String? = null,
    /** The one switch of the kept printer is still unused and the limit is active (AC18). */
    val canSwitchKeptPrinter: Boolean = false,
    /** AC17: show "Which printer do you keep?" at the next foreground. */
    val needsKeepChoice: Boolean = false,
    /** AC10a: "Add printer" is allowed (entitled, or no printer model exists yet). */
    val canAddPrinter: Boolean = true,
    /** AC18: printer profile ids that can't be selected (their model is not the kept one). */
    val lockedPrinterIds: Set<String> = emptySet(),
    /**
     * AC26: the store lists a monthly / yearly subscription that will charge again. With [plan] Lifetime that is a buyer who switched and still
     * has to cancel the subscription (App settings says so). False while only the cache answers.
     */
    val subscriptionRenews: Boolean = false,
) {
    val entitled: Boolean get() = tier != ProTier.Free

    fun isPrinterLocked(profileId: String): Boolean = profileId in lockedPrinterIds
}
