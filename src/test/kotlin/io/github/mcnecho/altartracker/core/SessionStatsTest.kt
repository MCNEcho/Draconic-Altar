package io.github.mcnecho.altartracker.core

import io.github.mcnecho.altartracker.data.JournalLine
import io.github.mcnecho.altartracker.data.SessionJournal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.random.Random

class SessionStatsTest {
    private val prices = PriceSource { id ->
        when (id) {
            "ESSENCE_DRAGON" -> ItemPrice(5000.0, 4800.0)
            "YOUNG_FRAGMENT" -> ItemPrice(7500.0, 6500.0)
            "OLD_FRAGMENT" -> ItemPrice(19000.0, 7000.0)
            "RITUAL_RESIDUE" -> ItemPrice(1_600_000.0, 1_500_000.0)
            "SUMMONING_EYE" -> ItemPrice(1_400_000.0, 1_300_000.0)
            "DRAGON_HORN" -> ItemPrice(1_600_000.0, 1_300_000.0)
            else -> null
        }
    }
    private val s = ProfitSettings(bonusChance = 0.0)

    private fun boots(n: Int, t: Long, vararg drops: BonusDrop, mite: Int? = null) =
        SacrificeRecord(n, "Young Dragon Boots", 22, t, drops.toList(), mite)

    @Test
    fun `counts, rate, expected drops and active time by hand`() {
        val min = 60_000L
        val records = listOf(
            boots(1, 0, BonusDrop("Young Dragon Fragment", 17)),
            boots(2, 1 * min, BonusDrop("Ritual Residue", 1)),
            boots(3, 2 * min),
            boots(4, 30 * min, mite = 100), // 28-minute break: not active time
            SacrificeRecord(5, "Ender Necklace", 3, 31 * min), // Other
        )
        val st = SessionStats.of(records)
        assertEquals(5, st.sacrifices)
        assertEquals(4, st.counted)
        assertEquals(2, st.bonusRolls)
        assertEquals(0.5, st.rate, 1e-12)
        assertEquals(3 * min, st.activeMillis) // 1 + 1 + (break) + 1
        val chanceSum = 3 * 0.45 + 0.495
        assertEquals(chanceSum / 4, st.expectedRate, 1e-12)
        val byName = st.drops.associateBy { it.name }
        assertEquals(88, byName["Dragon Essence"]!!.actual) // the necklace's 3 essence is Other
        assertEquals(80.0, byName["Dragon Essence"]!!.expected, 1e-9)
        assertEquals(17, byName[SessionStats.FRAGMENTS]!!.actual)
        assertEquals(chanceSum * DropTable.FRAGMENTS_PER_SUCCESS, byName[SessionStats.FRAGMENTS]!!.expected, 1e-9)
        assertEquals(1, byName["Ritual Residue"]!!.actual)
        assertEquals(chanceSum * DropTable.RESIDUE_SHARE, byName["Ritual Residue"]!!.expected, 1e-9)
        assertEquals(5 * 3_600_000.0 / (3 * min), st.perHour!!, 1e-9)
    }

    @Test
    fun `the simulated players average out to the same expected profit as SessionProfit`() {
        // Mixed pieces and levels, so a per-record simulation is really needed.
        val rnd = Random(7)
        val records = (1..300).map { i ->
            val item = if (i % 3 == 0) "Old Dragon Boots" else "Young Dragon Boots"
            SacrificeRecord(i, item, 20 + 2 * rnd.nextInt(3), i * 1000L, mythicLevel = if (i > 150) 60 else null)
        }
        val expected = SessionProfit.compute(records, s, prices)!!.expected
        // At exactly the expected profit, about half the simulated players do better.
        val luck = ProfitLuck.compute(records, expected, s, prices)!!
        assertTrue(abs(luck.percentile - 0.5) < 0.06, "percentile at the expected profit was ${luck.percentile}")
        assertTrue(luck.low < expected && expected < luck.high)
        // Far below the range: almost everyone does better.
        assertTrue(ProfitLuck.compute(records, luck.low - 1e7, s, prices)!!.percentile < 0.01)
    }

    @Test
    fun `luck needs prices and stays fast on a huge session`() {
        assertNull(ProfitLuck.compute(listOf(SacrificeRecord(1, "Wise Dragon Boots", 20, 0)), 0.0, s, prices))
        val big = (1..10_000).map { boots(it, it * 1000L) }
        val t0 = System.nanoTime()
        val luck = ProfitLuck.compute(big, 0.0, s, prices)!!
        val ms = (System.nanoTime() - t0) / 1e6
        assertEquals(200, luck.runs)
        assertTrue(ms < 500, "10,000 sacrifices took $ms ms")
        println("ProfitLuck on 10,000 sacrifices: ${"%.1f".format(ms)} ms, ${luck.runs} runs")
    }

    @Test
    fun `setup line gives its level to earlier sacrifices only, and survives a reload`() {
        val lines = listOf(
            JournalLine.Start(time = 0, profile = "p"),
            JournalLine.Sacrifice(1, 1, "Young Dragon Boots", 22),
            JournalLine.Sacrifice(2, 2, "Young Dragon Boots", 22),
            JournalLine.Setup(3, mite = 80),
            JournalLine.Sacrifice(3, 4, "Young Dragon Boots", 22, mite = 81),
        ).map(SessionJournal::encode)
        val loaded = SessionJournal.load(lines)
        assertEquals(listOf(80, 80, 81), loaded.session.sacrifices.map { it.mythicLevel })
        // "None" at setup leaves them without a level.
        val none = SessionJournal.load(lines.take(3) + SessionJournal.encode(JournalLine.Setup(3, null)))
        assertEquals(listOf(null, null), none.session.sacrifices.map { it.mythicLevel })
    }
}
