package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.core.Strings

/** Cross-app spec P6: how a pill of the discount box looks. */
enum class PillStyle { Applied, NotAdded, Plain }

/** One row of the discount box; every field is display text or a flag. [id] is `competitor`, `installed` or `lifetime`. */
data class DiscountRow(
    val id: String,
    val pill: String,
    val pillStyle: PillStyle,
    val title: String,
    val subtitle: String,
    /** The outlined "Get" pill; a tap calls `onGetOctoAppClicked(id)`. */
    val showsGet: Boolean,
    val getLabel: String,
    val getA11y: String,
    /** The "or" divider above this row. */
    val orBefore: Boolean,
)

/** Cross-app spec P6: the box under the Lifetime row. */
data class DiscountBoxState(val kicker: String, val rows: List<DiscountRow>)

/** One OctoApp discount product with its percent against the full Lifetime. */
internal class BoxOffer(val productId: String, val percent: Int)

/** Cross-app spec P6: what the paywall sells now. [percent] 0 = the full price. */
internal class BoxSold(val kind: Kind, val percent: Int, val productId: String?) {
    enum class Kind { Own, Sale, Upgrade, Discount }
}

/** The sale / subscriber price that an OctoApp discount beat. */
internal class BoxRival(val title: String, val percent: Int)

internal object DiscountBoxes {
    fun build(tier: CrossAppTier, installed: BoxOffer?, lifetime: BoxOffer?, sold: BoxSold, rival: BoxRival?): DiscountBoxState? {
        if (installed == null && lifetime == null) return null
        val discounted = sold.kind == BoxSold.Kind.Discount
        val best = if (sold.percent > 0) sold.percent else 0
        val rows = mutableListOf<DiscountRow>()
        if (discounted && rival != null) {
            rows += DiscountRow(
                id = "competitor",
                pill = Strings.Pro.tagDiscount(rival.percent),
                pillStyle = PillStyle.NotAdded,
                title = rival.title,
                subtitle = Strings.Pro.discountNotAdded(Strings.Pro.bestOcto(sold.percent)),
                showsGet = false,
                getLabel = Strings.Pro.DISCOUNT_GET,
                getA11y = "",
                orBefore = false,
            )
        }
        fun add(id: String, offer: BoxOffer?, reached: Boolean, title: String, notReachedTitle: String, a11y: String, defaultSub: String) {
            offer ?: return
            val applied = reached && discounted && sold.productId == offer.productId
            val bigger = offer.percent > best
            val bestShort = bestName(sold, long = false)
            val bestLong = bestName(sold, long = true)
            val subtitle = when {
                applied -> Strings.Pro.DISCOUNT_APPLIED
                reached -> Strings.Pro.discountNotAdded(bestShort.orEmpty())
                bigger -> bestShort?.let { Strings.Pro.discountReplaces(it) } ?: defaultSub
                offer.percent == best -> Strings.Pro.discountSame(bestLong.orEmpty())
                else -> Strings.Pro.discountLower(bestLong.orEmpty())
            }
            rows += DiscountRow(
                id = id,
                pill = Strings.Pro.tagDiscount(offer.percent),
                pillStyle = if (applied) PillStyle.Applied else if (reached) PillStyle.NotAdded else PillStyle.Plain,
                title = if (reached) title else notReachedTitle,
                subtitle = subtitle,
                showsGet = !reached && bigger,
                getLabel = Strings.Pro.DISCOUNT_GET,
                getA11y = a11y,
                orBefore = rows.isNotEmpty(),
            )
        }
        add("installed", installed, tier != CrossAppTier.None, Strings.Pro.DISCOUNT_INSTALLED, Strings.Pro.DISCOUNT_INSTALL, Strings.Pro.DISCOUNT_GET_A11Y, Strings.Pro.DISCOUNT_SUB_TEAM)
        add("lifetime", lifetime, tier == CrossAppTier.Lifetime, Strings.Pro.DISCOUNT_OWNED, Strings.Pro.DISCOUNT_GET_LIFETIME, Strings.Pro.DISCOUNT_GET_LIFETIME, Strings.Pro.DISCOUNT_SUB_OPEN)
        return DiscountBoxState(
            kicker = if (discounted) Strings.Pro.DISCOUNT_KICKER_ACTIVE else Strings.Pro.DISCOUNT_KICKER_OFFER,
            rows = rows,
        )
    }

    private fun bestName(sold: BoxSold, long: Boolean): String? = when {
        sold.kind == BoxSold.Kind.Upgrade -> Strings.Pro.BEST_SUBSCRIBER
        sold.percent <= 0 || sold.kind == BoxSold.Kind.Own -> null
        sold.kind == BoxSold.Kind.Sale -> Strings.Pro.bestSale(sold.percent)
        long -> Strings.Pro.bestOctoLong(sold.percent)
        else -> Strings.Pro.bestOcto(sold.percent)
    }
}
