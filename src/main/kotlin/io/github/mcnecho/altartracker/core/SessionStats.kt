package io.github.mcnecho.altartracker.core

import kotlin.math.max
import kotlin.random.Random

/**
 * Everything the Session tab shows, worked out from the saved records. No Minecraft code.
 *
 * Only dragon armor counts towards the bonus rate, the drops and the profit; anything else is
 * "Other" and is shown as a count only (its odds aren't published).
 */
data class SessionStats(
    val sacrifices: Int,
    val counted: Int,
    /** Time spent sacrificing: gaps longer than [BREAK_MILLIS] between sacrifices count as a break. */
    val activeMillis: Long,
    val bonusRolls: Int,
    /** Average published bonus chance over the counted sacrifices (each uses its own Mythic Endermite level). */
    val expectedRate: Double,
    val drops: List<DropCount>,
) {
    val rate get() = if (counted == 0) 0.0 else bonusRolls.toDouble() / counted
    val perHour get() = if (activeMillis < 60_000) null else sacrifices * 3_600_000.0 / activeMillis

    /** 95% range of the bonus rate a player with these odds would see after this many sacrifices. */
    val rateRange get() = LuckCheck.margin95(expectedRate, counted).let { (expectedRate - it).coerceAtLeast(0.0) to (expectedRate + it).coerceAtMost(1.0) }

    data class DropCount(val name: String, val expected: Double, val actual: Int)

    companion object {
        const val BREAK_MILLIS = 5 * 60_000L

        fun of(records: List<SacrificeRecord>, essenceBonus: Double = 0.0): SessionStats {
            var active = 0L
            for (i in 1 until records.size) {
                val gap = records[i].timeMillis - records[i - 1].timeMillis
                if (gap in 0..BREAK_MILLIS) active += gap
            }
            var counted = 0
            var rolls = 0
            var chanceSum = 0.0
            var essenceExpected = 0.0
            val actual = HashMap<String, Int>()
            for (r in records) {
                val piece = ArmorPiece.fromItemName(r.item) ?: continue
                counted++
                chanceSum += BonusChance.forMythicEndermite(r.mythicLevel).expected
                essenceExpected += piece.baseEssence * (1 + essenceBonus)
                if (r.bonuses.isNotEmpty()) rolls++
                for (d in r.bonuses) {
                    val key = if (d.item.endsWith("Dragon Fragment")) FRAGMENTS else d.item
                    actual.merge(key, d.count, Int::plus)
                }
            }
            val essence = records.filter { ArmorPiece.fromItemName(it.item) != null }.sumOf { it.essence }
            val drops = listOf(
                DropCount("Dragon Essence", essenceExpected, essence),
                DropCount(FRAGMENTS, chanceSum * DropTable.FRAGMENTS_PER_SUCCESS, actual[FRAGMENTS] ?: 0),
                DropCount(DropTable.RESIDUE_NAME, chanceSum * DropTable.RESIDUE_SHARE, actual[DropTable.RESIDUE_NAME] ?: 0),
                DropCount(DropTable.EYE_NAME, chanceSum * DropTable.EYE_SHARE, actual[DropTable.EYE_NAME] ?: 0),
                DropCount(DropTable.HORN_NAME, chanceSum * DropTable.HORN_SHARE, actual[DropTable.HORN_NAME] ?: 0),
            )
            return SessionStats(records.size, counted, active, rolls, if (counted == 0) 0.0 else chanceSum / counted, drops)
        }

        const val FRAGMENTS = "Dragon Fragments"
    }
}

/**
 * Where a session's profit sits among simulated players who made exactly the same sacrifices with
 * the published odds, plus the 5th-95th percentile range they land in. Same model as the website's
 * luck simulation, but per record, so a session that mixes armor pieces or Mythic Endermite levels
 * is simulated as it happened.
 */
data class ProfitLuck(val low: Double, val high: Double, val percentile: Double, val runs: Int) {
    /** "42% of players would do better". */
    val shareDoingBetter get() = 1.0 - percentile

    companion object {
        /** Total simulated sacrifices is kept near this, so a 10,000-sacrifice session still takes milliseconds. */
        const val WORK_BUDGET = 2_000_000L

        fun compute(
            records: List<SacrificeRecord>,
            actualProfit: Double,
            settings: ProfitSettings,
            prices: PriceSource,
            seed: Long = 1,
        ): ProfitLuck? = try {
            val sims = records.mapNotNull { r ->
                val piece = ArmorPiece.fromItemName(r.item) ?: return@mapNotNull null
                val v = AltarMath.value(piece, settings.copy(bonusChance = 0.0), prices)
                val essence = if (settings.sellEssence) r.essence * AltarMath.saleValue(DropTable.ESSENCE, settings, prices) else 0.0
                Sim(essence - v.craftCost, BonusChance.forMythicEndermite(r.mythicLevel).expected, v.fragmentValue)
            }
            if (sims.isEmpty()) null else {
                val residue = AltarMath.saleValue(DropTable.RITUAL_RESIDUE, settings, prices)
                val eye = AltarMath.saleValue(DropTable.SUMMONING_EYE, settings, prices)
                val horn = AltarMath.saleValue(DropTable.DRAGON_HORN, settings, prices)
                val runs = (WORK_BUDGET / sims.size).coerceIn(200, 2_000).toInt()
                val rng = Random(seed)
                val totals = DoubleArray(runs) {
                    var s = 0.0
                    for (sim in sims) {
                        s += sim.base
                        if (rng.nextDouble() < sim.chance) {
                            val x = rng.nextDouble()
                            s += when {
                                x < DropTable.FRAGMENT_SHARE -> rng.nextInt(DropTable.FRAGMENTS_MIN, DropTable.FRAGMENTS_MAX + 1) * sim.fragmentValue
                                x < DropTable.FRAGMENT_SHARE + DropTable.RESIDUE_SHARE -> residue
                                x < DropTable.FRAGMENT_SHARE + DropTable.RESIDUE_SHARE + DropTable.EYE_SHARE -> eye
                                else -> horn
                            }
                        }
                    }
                    s
                }
                totals.sort()
                val below = totals.count { it < actualProfit }
                val ties = totals.count { it == actualProfit }
                ProfitLuck(
                    low = totals[(runs * 0.05).toInt()],
                    high = totals[max(0, (runs * 0.95).toInt() - 1)],
                    percentile = (below + ties / 2.0) / runs,
                    runs = runs,
                )
            }
        } catch (_: MissingPriceException) {
            null
        }

        private class Sim(val base: Double, val chance: Double, val fragmentValue: Double)
    }
}
