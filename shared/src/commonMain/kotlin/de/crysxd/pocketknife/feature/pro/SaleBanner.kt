package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.core.Strings
import kotlin.time.Instant

/** Render-ready sale card (pro spec AC28), the same on the paywall and the project list. [dismissLabel] non-null = the project list's X. */
data class SaleBannerState(
    /** Uppercase; the card shows it small and letter-spaced. */
    val title: String,
    val text: String,
    /** "ENDS IN" next to the title; null without `countdown` or `endsAt`. */
    val countdownLabel: String? = null,
    /** Four tiles (days unpadded, then hours, minutes, seconds); null without `countdown` or `endsAt`. */
    val countdownTiles: List<SaleTile>? = null,
    /** "Offer ends in 2d 04h 13m 04s" for the tile group; null without tiles. */
    val countdownA11y: String? = null,
    val dismissLabel: String? = null,
)

/** One countdown tile: [number] "2" / "04", [unit] "d" / "h" / "m" / "s". */
data class SaleTile(val number: String, val unit: String)

object SaleBanners {
    private const val SECOND = 1000L
    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR

    /** The card of [sale] at [now]; null when the sale has no banner (or an empty one) or is over. */
    fun stateOf(sale: SaleConfig?, now: Long, dismissLabel: String? = null): SaleBannerState? {
        sale ?: return null
        val banner = sale.banner ?: return null
        if (banner.title.isBlank() && banner.text.isBlank()) return null
        val end = sale.endsAtMs()
        if (!sale.activeAt(now)) return null
        val tiles = if (banner.countdown && end != null) tiles(remainingMs = end - now) else null
        return SaleBannerState(
            title = banner.title.uppercase(),
            text = banner.text,
            countdownLabel = Strings.Pro.SALE_ENDS_IN.takeIf { tiles != null },
            countdownTiles = tiles,
            countdownA11y = tiles?.let { Strings.Pro.saleEndsInA11y(it.joinToString(" ") { tile -> tile.number + tile.unit }) },
            dismissLabel = dismissLabel,
        )
    }

    /** The four tiles for [remainingMs] (whole seconds, rounded up so the last second still shows); days stay "0d" under a day. */
    fun tiles(remainingMs: Long): List<SaleTile> {
        val total = ((remainingMs.coerceAtLeast(0) + SECOND - 1) / SECOND)
        val rest = total % 86_400
        return listOf(
            SaleTile(number = (total / 86_400).toString(), unit = Strings.Pro.SALE_UNIT_DAYS),
            SaleTile(number = two(rest / 3600), unit = Strings.Pro.SALE_UNIT_HOURS),
            SaleTile(number = two(rest % 3600 / 60), unit = Strings.Pro.SALE_UNIT_MINUTES),
            SaleTile(number = two(rest % 60), unit = Strings.Pro.SALE_UNIT_SECONDS),
        )
    }

    /**
     * When the screen showing [banner] of [sale] must render again: every second while a countdown shows, else once at the end of the
     * sale; null = never (no end). The countdown timer thus only runs while a banner is up (pro spec AC28).
     */
    fun nextTickMs(sale: SaleConfig?, banner: SaleBannerState?, now: Long): Long? {
        val end = sale?.endsAtMs() ?: return null
        if (banner?.countdownTiles != null) return SECOND
        return (end - now + 1).coerceAtLeast(1)
    }

    /** The end of [sale] as an ISO instant, for the debug sale. */
    fun iso(epochMs: Long): String = Instant.fromEpochMilliseconds(epochMs).toString()

    private fun two(value: Long) = value.toString().padStart(2, '0')
}

/** Debug builds only: the sale PK_DEBUG `paywallSale` runs, with everything AC28 can show; `paywallSale:intro` without the banner. */
object DebugSale {
    const val PRODUCT_ID = "debug_lifetime_sale"

    /** The debug sale named by [tokens], or null when they have no `paywallSale` token. */
    fun fromTokens(tokens: List<String>, now: Long): SaleConfig? = when {
        "paywallSale:intro" in tokens -> create(now = now, banner = false)
        "paywallSale" in tokens -> create(now = now, banner = true)
        else -> null
    }

    fun create(now: Long, banner: Boolean = true) = SaleConfig(
        plan = "lifetime",
        android = PRODUCT_ID,
        ios = PRODUCT_ID,
        endsAt = SaleBanners.iso(now + 2 * 24 * 3_600_000L + 4 * 3_600_000L + 13 * 60_000L + 9_000L),
        banner = SaleBanner(title = "Introductory offer", text = "Lifetime, 30% off", countdown = true)
            .takeIf { banner },
    )
}
