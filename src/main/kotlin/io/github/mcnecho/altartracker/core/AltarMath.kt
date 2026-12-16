package io.github.mcnecho.altartracker.core

import kotlin.math.floor
import kotlin.math.max

/**
 * The three readings of the Mythic Endermite's Sacrificer ability (see 01_Project_Brief.md).
 * Without a Mythic Endermite all three are 45%.
 */
data class BonusChance(val low: Double, val expected: Double, val high: Double) {
    companion object {
        fun forMythicEndermite(level: Int?): BonusChance {
            val base = DropTable.BASE_BONUS_CHANCE
            if (level == null || level <= 0) return BonusChance(base, base, base)
            val l = level.coerceAtMost(100)
            return BonusChance(low = base, expected = base * (1 + 0.001 * l), high = base + 0.001 * l)
        }
    }
}

/** Instant-buy and instant-sell price of one Bazaar product (the website's "b" and "s"). */
data class ItemPrice(val instaBuy: Double, val instaSell: Double)

fun interface PriceSource {
    fun price(productId: String): ItemPrice?
}

/** Essence bonus from the three attributes, each 0-10, as the website models it (max ≈ +13%). */
fun essenceBonus(essenceOfDragons: Int, echoOfEssence: Int, echoOfEchoes: Int): Double {
    fun c(v: Int) = v.coerceIn(0, 10)
    return c(essenceOfDragons) * 0.01 * (1 + c(echoOfEssence) * 0.02 * (1 + c(echoOfEchoes) * 0.05))
}

data class ProfitSettings(
    val bonusChance: Double,
    val essenceBonus: Double = 0.0,
    val tax: Double = 0.0125,
    /** Buy fragments with buy orders (pay about the instant-sell price) rather than instant-buy. */
    val buyOrders: Boolean = true,
    /** Sell drops with sell offers (get about the instant-buy price) rather than instant-sell. */
    val sellOffers: Boolean = false,
    /** Fragments you get back are reused for the next craft, so they're worth what you'd pay. */
    val reuseFragments: Boolean = true,
    val sellEssence: Boolean = true,
)

/** Average result of one sacrifice. [parts] is essence, fragments back, residue, eye, horn. */
data class SacrificeValue(
    val fragmentCost: Double,
    val craftCost: Double,
    val totalReturn: Double,
    val parts: List<Double>,
    /** Fragment price at which profit is zero. */
    val breakEvenFragmentPrice: Double,
    val essence: Double,
    /** What one returned fragment is worth: its cost when reused, its sale value otherwise. */
    val fragmentValue: Double,
) {
    val profit get() = totalReturn - craftCost
    val returnOnCost get() = profit / craftCost
}

/**
 * Expected value of a sacrifice: a line-by-line port of the website calculator's `calc()`,
 * held to its outputs by golden tests.
 */
object AltarMath {
    fun fragmentCost(piece: ArmorPiece, s: ProfitSettings, prices: PriceSource): Double {
        val p = prices.require(piece.set.fragmentId)
        return if (s.buyOrders) p.instaSell else p.instaBuy
    }

    /** What you receive for selling one item, after tax. */
    fun saleValue(productId: String, s: ProfitSettings, prices: PriceSource): Double {
        val p = prices.require(productId)
        return (if (s.sellOffers) p.instaBuy else p.instaSell) * (1 - s.tax)
    }

    fun value(piece: ArmorPiece, s: ProfitSettings, prices: PriceSource): SacrificeValue {
        val fc = fragmentCost(piece, s, prices)
        val craft = fc * piece.fragments
        val fragmentValue = if (s.reuseFragments) fc else saleValue(piece.set.fragmentId, s, prices)
        val essence = piece.baseEssence * (1 + s.essenceBonus)
        val p = s.bonusChance
        val parts = listOf(
            if (s.sellEssence) essence * saleValue(DropTable.ESSENCE, s, prices) else 0.0,
            p * DropTable.FRAGMENTS_PER_SUCCESS * fragmentValue,
            p * DropTable.RESIDUE_SHARE * saleValue(DropTable.RITUAL_RESIDUE, s, prices),
            p * DropTable.EYE_SHARE * saleValue(DropTable.SUMMONING_EYE, s, prices),
            p * DropTable.HORN_SHARE * saleValue(DropTable.DRAGON_HORN, s, prices),
        )
        val total = parts.sum()
        val other = total - parts[1]
        val breakEven = if (s.reuseFragments) other / (piece.fragments - p * DropTable.FRAGMENTS_PER_SUCCESS) else total / piece.fragments
        return SacrificeValue(fc, craft, total, parts, breakEven, essence, fragmentValue)
    }

    /** Sacrifices a budget pays for, reusing returned fragments when that setting is on. */
    fun sacrificesFromBudget(budget: Double, piece: ArmorPiece, s: ProfitSettings, prices: PriceSource): Int {
        val back = if (s.reuseFragments) s.bonusChance * DropTable.FRAGMENTS_PER_SUCCESS else 0.0
        return max(1, floor(max(0.0, budget) / (fragmentCost(piece, s, prices) * (piece.fragments - back))).toInt())
    }

    private fun PriceSource.require(id: String) = price(id) ?: throw MissingPriceException(id)
}

class MissingPriceException(val productId: String) : RuntimeException("No Bazaar price for $productId")
