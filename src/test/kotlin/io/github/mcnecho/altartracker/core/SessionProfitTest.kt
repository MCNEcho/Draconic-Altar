package io.github.mcnecho.altartracker.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SessionProfitTest {
    private val prices = PriceSource { id ->
        when (id) {
            "ESSENCE_DRAGON" -> ItemPrice(5000.0, 4800.0)
            "YOUNG_FRAGMENT" -> ItemPrice(7500.0, 6500.0)
            "RITUAL_RESIDUE" -> ItemPrice(1_600_000.0, 1_500_000.0)
            "SUMMONING_EYE" -> ItemPrice(1_400_000.0, 1_300_000.0)
            "DRAGON_HORN" -> ItemPrice(1_600_000.0, 1_300_000.0)
            else -> null
        }
    }
    private val s = ProfitSettings(bonusChance = 0.0) // ignored: each record's level is used
    private val sellTax = 1 - 0.0125

    @Test
    fun `actual profit is counted by hand from real drops`() {
        val records = listOf(
            SacrificeRecord(1, "Young Dragon Boots", 22, 0, listOf(BonusDrop("Young Dragon Fragment", 20))),
            SacrificeRecord(2, "Young Dragon Boots", 24, 0, listOf(BonusDrop("Ritual Residue", 1))),
            SacrificeRecord(3, "Young Dragon Boots", 24, 0),
            SacrificeRecord(4, "Ender Necklace", 3, 0, listOf(BonusDrop("Enchanted Ender Pearl", 5))), // Other: left out
        )
        val craft = 40 * 6500.0 // buy orders: pay the instant-sell price
        val ess = 4800.0 * sellTax
        val byHand = (22 * ess + 20 * 6500.0 - craft) + (24 * ess + 1_500_000 * sellTax - craft) + (24 * ess - craft)
        val p = SessionProfit.compute(records, s, prices)!!
        assertEquals(3, p.counted)
        assertEquals(byHand, p.actual, 1e-6)
        val v = AltarMath.value(ArmorPiece.fromItemName("Young Dragon Boots")!!, s.copy(bonusChance = 0.45), prices)
        // Expected bonus value with the real essence (22 + 24 + 24), so only drop luck separates the two numbers.
        assertEquals(3 * (v.profit - v.parts[0]) + 70 * ess, p.expected, 1e-6)
    }

    @Test
    fun `each sacrifice uses the Endermite level it was made with`() {
        val boots = ArmorPiece.fromItemName("Young Dragon Boots")!!
        // 20 essence = the base, so the modelled and real essence agree here.
        val records = listOf(SacrificeRecord(1, boots.itemName, 20, 0, mythicLevel = 100), SacrificeRecord(2, boots.itemName, 20, 0))
        val p = SessionProfit.compute(records, s, prices)!!
        val e = AltarMath.value(boots, s.copy(bonusChance = 0.495), prices).profit + AltarMath.value(boots, s.copy(bonusChance = 0.45), prices).profit
        assertEquals(e, p.expected, 1e-6)
    }

    @Test
    fun `a missing price gives no number rather than a wrong one`() {
        assertNull(SessionProfit.compute(listOf(SacrificeRecord(1, "Old Dragon Boots", 20, 0)), s, prices))
    }
}
