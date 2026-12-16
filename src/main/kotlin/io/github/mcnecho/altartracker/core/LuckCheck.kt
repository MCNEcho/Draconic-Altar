package io.github.mcnecho.altartracker.core

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * How unusual your results are, measured against the published odds (never against your own rate).
 * No Minecraft code.
 */
object LuckCheck {
    /** The only sample sizes at which the bonus-rate verdict is checked (see the roadmap: keeps false alarms under 3%). */
    val CHECKPOINTS = listOf(1_000, 2_000, 3_000, 5_000, 10_000)
    const val SIGNIFICANCE = 0.01

    enum class Reading { LOW, EXPECTED, HIGH }

    sealed interface Verdict {
        /** Not at a checkpoint yet, or the data can't separate the readings. */
        data object NotYet : Verdict
        data class Fits(val reading: Reading, val rate: Double) : Verdict
        /** Clearly outside every reading: suggest checking the saved Mythic Endermite level. */
        data class BelowAll(val rate: Double) : Verdict
        data class AboveAll(val rate: Double) : Verdict
    }

    /** The checkpoint that applies to [sacrifices], or null before the first. */
    fun checkpointFor(sacrifices: Int): Int? = CHECKPOINTS.lastOrNull { it <= sacrifices }

    /**
     * Uses the first [checkpoint][checkpointFor] sacrifices only, so the answer changes only at checkpoints.
     * A reading "fits" when a two-sided exact binomial test can't reject it at 1%; the verdict names a
     * reading only when exactly one fits.
     */
    fun bonusRateVerdict(successesAtCheckpoint: Int, checkpoint: Int?, chance: BonusChance): Verdict {
        if (checkpoint == null) return Verdict.NotYet
        val rate = successesAtCheckpoint.toDouble() / checkpoint
        val readings = linkedMapOf(Reading.LOW to chance.low, Reading.EXPECTED to chance.expected, Reading.HIGH to chance.high)
        val fitting = readings.filter { (_, p) -> twoSidedP(successesAtCheckpoint, checkpoint, p) >= SIGNIFICANCE }
        return when {
            fitting.isEmpty() && rate < chance.low -> Verdict.BelowAll(rate)
            fitting.isEmpty() && rate > chance.high -> Verdict.AboveAll(rate)
            fitting.size == 1 -> Verdict.Fits(fitting.keys.single(), rate)
            // With no Mythic Endermite the three readings are the same number.
            fitting.values.distinct().size == 1 -> Verdict.Fits(fitting.keys.first(), rate)
            else -> Verdict.NotYet
        }
    }

    /** Chance of a result at least as far from n·p as k, in either direction (exact, summed in log space). */
    fun twoSidedP(k: Int, n: Int, p: Double): Double {
        val pk = binomPmf(k, n, p)
        var total = 0.0
        for (i in 0..n) {
            val pi = binomPmf(i, n, p)
            if (pi <= pk * (1 + 1e-7)) total += pi
        }
        return min(1.0, total)
    }

    /** Share of players with this many sacrifices who'd have fewer bonuses than you (0.5 = exactly average). */
    fun bonusPercentile(successes: Int, n: Int, p: Double): Double {
        var below = 0.0
        for (i in 0 until successes) below += binomPmf(i, n, p)
        return below + binomPmf(successes, n, p) / 2
    }

    fun binomPmf(k: Int, n: Int, p: Double): Double {
        if (k < 0 || k > n) return 0.0
        if (p <= 0.0) return if (k == 0) 1.0 else 0.0
        if (p >= 1.0) return if (k == n) 1.0 else 0.0
        return exp(lnChoose(n, k) + k * ln(p) + (n - k) * ln(1 - p))
    }

    private fun lnChoose(n: Int, k: Int) = lnFactorial(n) - lnFactorial(k) - lnFactorial(n - k)

    private val lnFactCache = DoubleArray(20_001).also { for (i in 2 until it.size) it[i] = it[i - 1] + ln(i.toDouble()) }

    private fun lnFactorial(n: Int): Double = if (n < lnFactCache.size) lnFactCache[n] else {
        // Stirling with correction terms; error < 1e-10 for n > 20,000.
        val x = n.toDouble()
        x * ln(x) - x + 0.5 * ln(2 * Math.PI * x) + 1 / (12 * x) - 1 / (360 * x * x * x)
    }

    /** 95% margin of the measured bonus rate after [n] sacrifices: ±1.96 × √(p(1−p)/n). */
    fun margin95(p: Double, n: Int): Double = if (n <= 0) 1.0 else 1.96 * sqrt(p * (1 - p) / n)

    /**
     * Profit luck: where your profit falls among [runs] simulated players doing the same [n] sacrifices,
     * using the same model as the website's luck simulation. Deterministic for a given [seed].
     */
    fun profitPercentile(
        actualProfit: Double,
        n: Int,
        value: SacrificeValue,
        bonusChance: Double,
        saleValues: RareValues,
        runs: Int = 2_000,
        seed: Long = 1,
    ): Double {
        if (n <= 0) return 0.5
        val fragmentValue = value.fragmentValue
        val base = value.parts[0] - value.craftCost
        val rng = Random(seed)
        var below = 0
        repeat(runs) {
            var s = 0.0
            repeat(n) {
                s += base
                if (rng.nextDouble() < bonusChance) {
                    val x = rng.nextDouble()
                    s += when {
                        x < DropTable.FRAGMENT_SHARE -> rng.nextInt(DropTable.FRAGMENTS_MIN, DropTable.FRAGMENTS_MAX + 1) * fragmentValue
                        x < DropTable.FRAGMENT_SHARE + DropTable.RESIDUE_SHARE -> saleValues.residue
                        x < DropTable.FRAGMENT_SHARE + DropTable.RESIDUE_SHARE + DropTable.EYE_SHARE -> saleValues.eye
                        else -> saleValues.horn
                    }
                }
            }
            if (s < actualProfit) below++
        }
        return below.toDouble() / runs
    }

    data class RareValues(val residue: Double, val eye: Double, val horn: Double)

    /** Plain-words label for a percentile, for the one-line Luck display. */
    fun describe(percentile: Double): String = when {
        percentile < 0.10 -> "Very unlucky"
        percentile < 0.30 -> "Unlucky"
        percentile <= 0.70 -> "Normal"
        percentile <= 0.90 -> "Lucky"
        else -> "Very lucky"
    }
}
