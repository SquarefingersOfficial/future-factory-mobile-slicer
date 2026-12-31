package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.core.DateFormatter
import de.crysxd.pocketknife.core.Strings

/** What a tap on the "Pocket Knife Pro" row of App settings does (AC16). */
enum class ProRowAction { Paywall, ManageSubscription, None }

/** The first row of App settings. */
data class ProRowState(val title: String, val subtitle: String, val action: ProRowAction)

object ProRow {
    /**
     * AC16: subtitle per tier. Trial: "N days left", in the last 24 h "ends today / tomorrow, HH:mm". Pro: "Unlocked; thank you for the support"
     * (a subscription opens the store's management, lifetime / beta / debug Pro (plan null) does nothing). AC26: lifetime while a subscription
     * still renews says so and opens the store's management.
     */
    fun of(state: ProState, now: Long, dateFormatter: DateFormatter): ProRowState = when (state.tier) {
        ProTier.Free -> ProRowState(
            title = Strings.Pro.SETTINGS_ROW_TITLE,
            subtitle = if (state.trialAvailable) Strings.Pro.SETTINGS_FREE else Strings.Pro.SETTINGS_FREE_USED,
            action = ProRowAction.Paywall,
        )
        ProTier.Trial -> {
            val end = state.trialEndsAt ?: now
            val left = end - now
            val subtitle = when {
                left >= Entitlements.DAY_MS -> Strings.Pro.settingsTrialDays(days = (left / Entitlements.DAY_MS).toInt())
                dateFormatter.localDay(end) == dateFormatter.localDay(now) -> Strings.Pro.settingsTrialToday(dateFormatter.formatTime(end))
                else -> Strings.Pro.settingsTrialTomorrow(dateFormatter.formatTime(end))
            }
            ProRowState(title = Strings.Pro.SETTINGS_ROW_TITLE, subtitle = subtitle, action = ProRowAction.Paywall)
        }
        ProTier.Pro -> if (state.plan == ProPlan.Lifetime && state.subscriptionRenews) {
            ProRowState(title = Strings.Pro.SETTINGS_ROW_TITLE, subtitle = Strings.Pro.SETTINGS_LIFETIME_RENEWS, action = ProRowAction.ManageSubscription)
        } else {
            ProRowState(
                title = Strings.Pro.SETTINGS_ROW_TITLE,
                subtitle = Strings.Pro.SETTINGS_PRO,
                action = if (state.plan == ProPlan.Monthly || state.plan == ProPlan.Yearly) ProRowAction.ManageSubscription else ProRowAction.None,
            )
        }
    }
}
