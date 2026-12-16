package io.github.mcnecho.altartracker.core

import io.github.mcnecho.altartracker.core.LuckCheck.Reading
import io.github.mcnecho.altartracker.core.LuckCheck.Verdict
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class LuckCheckTest {
    private val level100 = BonusChance.forMythicEndermite(100)

    @Test
    fun `the three readings at level 100 are 45, 49_5 and 55 percent`() {
        assertEquals(0.45, level100.low, 1e-12)
        assertEquals(0.495, level100.expected, 1e-12)
        assertEquals(0.55, level100.high, 1e-12)
        assertEquals(BonusChance(0.45, 0.45, 0.45), BonusChance.forMythicEndermite(null))
    }

    @Test
    fun `binomial maths agrees with known values`() {
        assertEquals(0.24609375, LuckCheck.binomPmf(5, 10, 0.5), 1e-12)
        assertEquals(1.0, (0..1000).sumOf { LuckCheck.binomPmf(it, 1000, 0.45) }, 1e-9)
        assertEquals(1.0, LuckCheck.twoSidedP(500, 1000, 0.5), 1e-9)
        // Checked with exact fractions in Python (sum of P(i) <= P(60), the same rule R binom.test uses): 0.0033559979488
        assertEquals(0.0033559979488, LuckCheck.twoSidedP(60, 100, 0.45), 1e-10)
    }

    @Test
    fun `no verdict before the first checkpoint`() {
        assertNull(LuckCheck.checkpointFor(999))
        assertEquals(1_000, LuckCheck.checkpointFor(1_000))
        assertEquals(3_000, LuckCheck.checkpointFor(4_999))
        assertEquals(Verdict.NotYet, LuckCheck.bonusRateVerdict(550, null, level100))
    }

    @Test
    fun `clear rates at 1,000 pick the right reading`() {
        assertEquals(Reading.HIGH, (LuckCheck.bonusRateVerdict(560, 1_000, level100) as Verdict.Fits).reading)
        assertEquals(Reading.LOW, (LuckCheck.bonusRateVerdict(440, 1_000, level100) as Verdict.Fits).reading)
        assertTrue(LuckCheck.bonusRateVerdict(380, 1_000, level100) is Verdict.BelowAll)
        assertTrue(LuckCheck.bonusRateVerdict(620, 1_000, level100) is Verdict.AboveAll)
        // 47% sits between 45% and 49.5%: both still fit, so no verdict yet.
        assertEquals(Verdict.NotYet, LuckCheck.bonusRateVerdict(470, 1_000, level100))
    }

    @Test
    fun `without a Mythic Endermite a normal rate fits`() {
        val none = BonusChance.forMythicEndermite(null)
        assertTrue(LuckCheck.bonusRateVerdict(452, 1_000, none) is Verdict.Fits)
    }

    /**
     * The roadmap's promise: with checks only at the checkpoints and a 1% level, a correctly set-up
     * player is told their setup looks wrong (BelowAll/AboveAll) far less than 5% of the time.
     */
    @Test
    fun `false alarms stay rare for correctly set up players`() {
        val rng = Random(7)
        val players = 1_000
        for (trueRate in listOf(0.45, 0.495, 0.55)) {
            var alarms = 0
            repeat(players) {
                var successes = 0
                var n = 0
                var alarmed = false
                for (cp in LuckCheck.CHECKPOINTS.take(4)) { // up to 5,000 sacrifices
                    while (n < cp) { if (rng.nextDouble() < trueRate) successes++; n++ }
                    val v = LuckCheck.bonusRateVerdict(successes, cp, level100)
                    if (v is Verdict.BelowAll || v is Verdict.AboveAll) alarmed = true
                }
                if (alarmed) alarms++
            }
            val rate = alarms.toDouble() / players
            println("true rate $trueRate: setup warning for ${"%.1f".format(rate * 100)}% of players")
            assertTrue(rate < 0.05, "false-alarm rate $rate at true rate $trueRate")
        }
    }

    @Test
    fun `percentile is a half at the exact average and labels are sensible`() {
        assertEquals(0.5, LuckCheck.bonusPercentile(500, 1000, 0.5), 1e-9)
        assertTrue(LuckCheck.bonusPercentile(560, 1000, 0.5) > 0.99)
        assertEquals("Normal", LuckCheck.describe(0.5))
        assertEquals("Very unlucky", LuckCheck.describe(0.05))
        assertEquals("Very lucky", LuckCheck.describe(0.95))
    }

    @Test
    fun `chat names map to armor pieces, anything else is Other`() {
        assertEquals(ArmorPiece(DragonSet.YOUNG, ArmorSlot.BOOTS), ArmorPiece.fromItemName("Young Dragon Boots"))
        assertEquals(40, ArmorPiece.fromItemName("Superior Dragon Boots")!!.baseEssence)
        assertEquals(50, ArmorPiece.fromItemName("Holy Dragon Chestplate")!!.baseEssence)
        assertNull(ArmorPiece.fromItemName("Ender Cloak"))
        assertEquals(32, ArmorPiece.ALL.size)
    }
}
