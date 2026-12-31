package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.feature.project.FakeDateFormatter
import kotlin.test.Test
import kotlin.test.assertEquals

/** AC16: the subtitle and tap action of the "Future Factory Mobile Slicer Pro" row of App settings, per tier. */
class ProRowTest {
    private val formatter = FakeDateFormatter()
    private val now = 1_800_000_000_000L - 1_800_000_000_000L % DAY + 9 * HOUR // 09:00 UTC

    private fun state(tier: ProTier, plan: ProPlan? = null, trialEndsAt: Long? = null, trialAvailable: Boolean = tier == ProTier.Free) =
        ProState(tier = tier, plan = plan, trialEndsAt = trialEndsAt, showBadges = tier != ProTier.Pro, trialAvailable = trialAvailable, lapsed = false)

    private fun row(state: ProState) = ProRow.of(state = state, now = now, dateFormatter = formatter)

    @Test
    fun `AC16 Free offers the trial and a used trial says only Free`() {
        assertEquals("Free · try Future Factory Mobile Slicer Pro for 3 days", row(state(ProTier.Free)).subtitle)
        assertEquals("Free", row(state(ProTier.Free, trialAvailable = false)).subtitle)
        assertEquals(ProRowAction.Paywall, row(state(ProTier.Free)).action)
        assertEquals("Future Factory Mobile Slicer Pro", row(state(ProTier.Free)).title)
    }

    @Test
    fun `AC16 Trial counts days left then ends today or tomorrow in the last 24 hours`() {
        assertEquals("Trial · 2 days left", row(state(ProTier.Trial, trialEndsAt = now + 2 * DAY + 5 * HOUR)).subtitle)
        assertEquals("Trial · 1 day left", row(state(ProTier.Trial, trialEndsAt = now + DAY + HOUR)).subtitle)
        assertEquals("Trial · ends today, 14:00", row(state(ProTier.Trial, trialEndsAt = now + 5 * HOUR)).subtitle)
        assertEquals("Trial · ends tomorrow, 08:30", row(state(ProTier.Trial, trialEndsAt = now + 23 * HOUR + 30 * 60_000)).subtitle)
        assertEquals(ProRowAction.Paywall, row(state(ProTier.Trial, trialEndsAt = now + HOUR)).action)
    }

    @Test
    fun `AC16 Pro says unlocked and only a subscription opens the store management`() {
        assertEquals("Unlocked; thank you for the support", row(state(ProTier.Pro, ProPlan.Lifetime)).subtitle)
        assertEquals(ProRowAction.None, row(state(ProTier.Pro, ProPlan.Lifetime)).action)
        assertEquals(ProRowAction.ManageSubscription, row(state(ProTier.Pro, ProPlan.Yearly)).action)
        assertEquals(ProRowAction.ManageSubscription, row(state(ProTier.Pro, ProPlan.Monthly)).action)
        // Beta / debug Pro has no plan: unlocked, nothing to manage.
        assertEquals(ProRowAction.None, row(state(ProTier.Pro, plan = null)).action)
        assertEquals("Unlocked; thank you for the support", row(state(ProTier.Pro, plan = null)).subtitle)
    }

    @Test
    fun `AC26 lifetime while the old subscription still renews asks to cancel it and opens the store management`() {
        val switched = state(ProTier.Pro, ProPlan.Lifetime).copy(subscriptionRenews = true)
        assertEquals("Lifetime; your old subscription still renews, tap to cancel it", row(switched).subtitle)
        assertEquals(ProRowAction.ManageSubscription, row(switched).action)
    }
}
