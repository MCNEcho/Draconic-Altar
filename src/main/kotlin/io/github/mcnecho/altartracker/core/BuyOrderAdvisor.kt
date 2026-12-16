package io.github.mcnecho.altartracker.core

import kotlin.math.min

/**
 * Which dragon armor to make next, and what to pay for its fragments. Advice only: the player places
 * every order. No Minecraft code. See "How the buy-order advice works" in 02_Roadmap.md.
 *
 * For each piece: price the fragments (top buy order + 0.1, or instant-buy when the order would save
 * under 10%), value one sacrifice at the low / expected / high bonus chance, estimate how many
 * fragments a buy order catches per hour, and rank by coins per hour, so a fat margin that never
 * fills can't beat a slightly smaller one that does.
 */
object BuyOrderAdvisor {
    /** Bazaar order prices move in steps of 0.1 coins; one step above the top order puts you first in line. */
    const val OUTBID_STEP = 0.1
    /** If a buy order costs more than this share of instant-buy, waiting isn't worth it. */
    const val ORDER_WORTH_IT = 0.90
    /** Starting guess for the share of instant-sells your order catches (other orders compete). Measured from real fills. */
    const val DEFAULT_SHARE = 0.5
    /** Assumed sacrifices per hour before your own sessions show your speed (the author's first sessions: ~620). */
    const val DEFAULT_SPEED = 600.0

    /** The order book of one fragment, as the advisor needs it. */
    data class Market(
        val productId: String,
        val topBuyOrder: Double?,
        val instaBuy: Double?,
        /** Items instant-sold last week: what fills buy orders. */
        val sellMovingWeek: Long,
        /** Items instant-bought last week: how much the sell-offer side normally supplies. */
        val buyMovingWeek: Long = 0,
    )

    /** Judged by how long fragments for [BATCH_CRAFTS] crafts take: up to 15 min Fast, up to 1 h OK, else Slow. */
    enum class Fill { FAST, OK, SLOW }

    const val BATCH_CRAFTS = 10

    fun fillLabel(minutesForBatch: Double) = when {
        minutesForBatch <= 15 -> Fill.FAST
        minutesForBatch <= 60 -> Fill.OK
        else -> Fill.SLOW
    }

    data class Option(
        val piece: ArmorPiece,
        /** What to pay per fragment, and whether that is a buy order (false: instant-buy). */
        val price: Double,
        val buyOrder: Boolean,
        val profitLow: Double,
        val profitExpected: Double,
        val profitHigh: Double,
        /** Fragments you must buy per craft after reusing the ones bonus rolls give back. */
        val newFragmentsPerCraft: Double,
        /**
         * Fragments per hour you can get: a buy order's share of instant-sells, or for instant-buy the same
         * share of what players normally instant-buy (buying much more than that walks the price up the book).
         */
        val fillsPerHour: Double,
        /** Sacrifices per hour the fills can keep up with. */
        val sacrificesPerHourSupported: Double,
        val fill: Fill,
        /** Expected coins per hour at the slower of your speed and the fills. */
        val coinsPerHour: Double,
    ) {
        /** Minutes for a buy order of [fragments] to fill, at the expected rate. */
        fun minutesToFill(fragments: Int): Double? = if (fillsPerHour <= 0) null else fragments / fillsPerHour * 60
    }

    /**
     * Best piece per dragon set (8 rows), best first. [markets] by product id; a set without both
     * a price and its essence/drop prices is left out.
     */
    fun rank(
        markets: Map<String, Market>,
        prices: PriceSource,
        settings: ProfitSettings,
        chance: BonusChance,
        sacrificesPerHour: Double = DEFAULT_SPEED,
        share: Double = DEFAULT_SHARE,
    ): List<Option> = DragonSet.entries.mapNotNull { set ->
        val m = markets[set.fragmentId] ?: return@mapNotNull null
        ArmorSlot.entries.mapNotNull { slot -> option(ArmorPiece(set, slot), m, prices, settings, chance, sacrificesPerHour, share) }
            .maxWithOrNull(BEST_FIRST.reversed())
    }.sortedWith(BEST_FIRST)

    /**
     * Profitable options by coins per hour; losing ones after them, by how little they lose per
     * sacrifice (a loss that "fills slowly" isn't better, it's just as bad per sacrifice).
     */
    val BEST_FIRST: Comparator<Option> = compareByDescending<Option> { it.profitExpected > 0 }
        .thenByDescending { if (it.profitExpected > 0) it.coinsPerHour else it.profitExpected }

    fun option(
        piece: ArmorPiece,
        m: Market,
        prices: PriceSource,
        settings: ProfitSettings,
        chance: BonusChance,
        sacrificesPerHour: Double,
        share: Double,
    ): Option? {
        val instaBuy = m.instaBuy
        val order = m.topBuyOrder?.plus(OUTBID_STEP)
        val useOrder = settings.buyOrders && order != null && (instaBuy == null || order <= ORDER_WORTH_IT * instaBuy)
        val price = (if (useOrder) order else instaBuy ?: order) ?: return null
        // Price the fragment at what you'd actually pay: AltarMath reads instaSell for buy orders, instaBuy otherwise.
        val withPrice = PriceSource { id -> if (id == m.productId) ItemPrice(price, price) else prices.price(id) }
        return try {
            fun at(p: Double) = AltarMath.value(piece, settings.copy(bonusChance = p), withPrice)
            val exp = at(chance.expected)
            val back = if (settings.reuseFragments) chance.expected * DropTable.FRAGMENTS_PER_SUCCESS else 0.0
            val newFragments = piece.fragments - back
            val fills = (if (useOrder) m.sellMovingWeek else m.buyMovingWeek) / 168.0 * share
            val supported = fills / newFragments
            val rate = min(sacrificesPerHour, supported)
            Option(
                piece, price, useOrder,
                profitLow = at(chance.low).profit, profitExpected = exp.profit, profitHigh = at(chance.high).profit,
                newFragmentsPerCraft = newFragments,
                fillsPerHour = fills,
                sacrificesPerHourSupported = supported,
                fill = fillLabel(BATCH_CRAFTS * newFragments / fills * 60),
                coinsPerHour = exp.profit * rate,
            )
        } catch (_: MissingPriceException) {
            null
        }
    }

    /**
     * Reads a coin amount the way players type it: "50m", "2.5M", "750k", "1,200,000", "3b".
     * Null when it isn't a positive amount.
     */
    fun parseCoins(text: String): Double? {
        val t = text.trim().lowercase().replace(",", "").replace("_", "")
        if (t.isEmpty()) return null
        val mult = when (t.last()) { 'k' -> 1e3; 'm' -> 1e6; 'b' -> 1e9; else -> 1.0 }
        val num = (if (mult == 1.0) t else t.dropLast(1)).toDoubleOrNull() ?: return null
        return (num * mult).takeIf { it > 0 && it.isFinite() }
    }
}
