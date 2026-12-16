package io.github.mcnecho.altartracker.core

import io.github.mcnecho.altartracker.data.BazaarParser
import io.github.mcnecho.altartracker.data.OrderJournal
import io.github.mcnecho.altartracker.data.OrderLine
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.zip.GZIPInputStream

class BuyOrderAdvisorTest {
    private val drops = mapOf(
        "ESSENCE_DRAGON" to ItemPrice(5000.0, 4800.0),
        "RITUAL_RESIDUE" to ItemPrice(1_600_000.0, 1_500_000.0),
        "SUMMONING_EYE" to ItemPrice(1_400_000.0, 1_300_000.0),
        "DRAGON_HORN" to ItemPrice(1_600_000.0, 1_300_000.0),
    )
    private val s = ProfitSettings(bonusChance = 0.0, tax = 0.0125)
    private val chance = BonusChance.forMythicEndermite(100)

    @Test
    fun `one option worked out by hand`() {
        val m = BuyOrderAdvisor.Market("YOUNG_FRAGMENT", topBuyOrder = 6000.0, instaBuy = 7500.0, sellMovingWeek = 168_000)
        val boots = ArmorPiece(DragonSet.YOUNG, ArmorSlot.BOOTS)
        val prices = PriceSource { drops[it] ?: if (it == "YOUNG_FRAGMENT") ItemPrice(7500.0, 6000.0) else null }
        val o = BuyOrderAdvisor.option(boots, m, prices, s.copy(buyOrders = true), chance, sacrificesPerHour = 600.0, share = 0.5)!!
        assertTrue(o.buyOrder)
        assertEquals(6000.1, o.price, 1e-9)
        val byHand = AltarMath.value(boots, s.copy(bonusChance = 0.495), PriceSource { drops[it] ?: ItemPrice(6000.1, 6000.1) })
        assertEquals(byHand.profit, o.profitExpected, 1e-6)
        assertEquals(40 - 0.495 * DropTable.FRAGMENTS_PER_SUCCESS, o.newFragmentsPerCraft, 1e-9)
        assertEquals(500.0, o.fillsPerHour, 1e-9) // 168,000 a week = 1,000/h, half of it is yours
        assertEquals(500.0 / o.newFragmentsPerCraft, o.sacrificesPerHourSupported, 1e-9)
        assertEquals(byHand.profit * o.sacrificesPerHourSupported, o.coinsPerHour, 1e-6) // fills are slower than 600/h
        assertEquals(BuyOrderAdvisor.Fill.OK, o.fill) // 10 crafts = 326 fragments = 39 min
        assertEquals(330 / 500.0 * 60, o.minutesToFill(330)!!, 1e-9)
        assertTrue(o.profitLow < o.profitExpected && o.profitExpected < o.profitHigh)
    }

    @Test
    fun `volume decides between a fat margin that never fills and a thinner one that does`() {
        // Old: cheap fragments (big margin) but almost nobody instant-sells them. Young: pricier, huge volume.
        val markets = mapOf(
            "OLD_FRAGMENT" to BuyOrderAdvisor.Market("OLD_FRAGMENT", 3000.0, 9000.0, 1_000),
            "YOUNG_FRAGMENT" to BuyOrderAdvisor.Market("YOUNG_FRAGMENT", 6000.0, 7500.0, 10_000_000),
        )
        val prices = PriceSource { drops[it] ?: markets[it]?.let { m -> ItemPrice(m.instaBuy!!, m.topBuyOrder!!) } }
        val ranked = BuyOrderAdvisor.rank(markets, prices, s, chance)
        assertEquals(listOf(DragonSet.YOUNG, DragonSet.OLD), ranked.map { it.piece.set })
        // Control: by profit per sacrifice alone, Old would have won. That's the ranking the roadmap rejects.
        assertTrue(ranked.first { it.piece.set == DragonSet.OLD }.profitExpected > ranked[0].profitExpected)
        assertEquals(BuyOrderAdvisor.Fill.FAST, ranked[0].fill)
        assertEquals(BuyOrderAdvisor.Fill.SLOW, ranked[1].fill)
    }

    @Test
    fun `a buy order that saves under 10 percent says instant-buy, and instant-buy mode never waits`() {
        val m = BuyOrderAdvisor.Market("YOUNG_FRAGMENT", topBuyOrder = 7000.0, instaBuy = 7500.0, sellMovingWeek = 10, buyMovingWeek = 10_000_000)
        val prices = PriceSource { drops[it] ?: ItemPrice(7500.0, 7000.0) }
        val boots = ArmorPiece(DragonSet.YOUNG, ArmorSlot.BOOTS)
        val o = BuyOrderAdvisor.option(boots, m, prices, s, chance, 600.0, 0.5)!!
        assertFalse(o.buyOrder)
        assertEquals(7500.0, o.price)
        assertEquals(BuyOrderAdvisor.Fill.FAST, o.fill) // judged by instant-buy volume, not buy-order fills
        val insta = BuyOrderAdvisor.option(boots, m.copy(topBuyOrder = 5000.0), prices, s.copy(buyOrders = false), chance, 600.0, 0.5)!!
        assertFalse(insta.buyOrder)
    }

    @Test
    fun `budget amounts typed like players type them`() {
        assertEquals(50e6, BuyOrderAdvisor.parseCoins("50m"))
        assertEquals(2.5e6, BuyOrderAdvisor.parseCoins(" 2.5M "))
        assertEquals(750e3, BuyOrderAdvisor.parseCoins("750k"))
        assertEquals(1.2e6, BuyOrderAdvisor.parseCoins("1,200,000"))
        assertEquals(3e9, BuyOrderAdvisor.parseCoins("3b"))
        listOf("", "abc", "-5m", "0", "m").forEach { assertNull(BuyOrderAdvisor.parseCoins(it), it) }
    }

    @Test
    fun `ranks all 8 fragment types on the real Bazaar response saved today`() {
        val gz = javaClass.getResource("/bazaar/bazaar-2026-12-15T19-18Z.json.gz")!!.openStream()
        val snap = BazaarParser.parse(GZIPInputStream(gz), 0)
        val markets = snap.products.mapValues { (id, p) -> BuyOrderAdvisor.Market(id, p.topBuyOrder, p.topSellOffer, p.sellMovingWeek, p.buyMovingWeek) }
        val ranked = BuyOrderAdvisor.rank(markets, snap, s.copy(tax = 0.01125, essenceBonus = 0.13), chance, 620.0)
        assertEquals(8, ranked.size)
        val (good, bad) = ranked.partition { it.profitExpected > 0 }
        assertEquals(good.sortedByDescending { it.coinsPerHour } + bad.sortedByDescending { it.profitExpected }, ranked)
        ranked.forEach {
            println("%-28s %8s %9.1f %s %,12.0f/h  per sac %,9.0f  supports %,.0f sac/h".format(it.piece.itemName, if (it.buyOrder) "order" else "instant", it.price, it.fill, it.coinsPerHour, it.profitExpected, it.sacrificesPerHourSupported))
        }
    }

    @Test
    fun `Bazaar order lines, only for dragon fragments`() {
        assertEquals(
            BazaarMessages.Event.OrderPlaced("Young Dragon Fragment", 160, 1_040_016.0),
            BazaarMessages.parse("§6[Bazaar] §r§7§7Buy Order Setup! §r§a160§r§7x §r§fYoung Dragon Fragment §r§7for §r§61,040,016 coins§r§7."),
        )
        assertEquals(BazaarMessages.Event.OrderFilled("Old Dragon Fragment", 1_024), BazaarMessages.parse("[Bazaar] Your Buy Order for 1,024x Old Dragon Fragment was filled!"))
        assertNull(BazaarMessages.parse("[Bazaar] Your Buy Order for 64x Enchanted Diamond was filled!"))
        assertNull(BazaarMessages.parse("Player: [Bazaar] Your Buy Order for 64x Old Dragon Fragment was filled!"))
        // the author's real lines (0.1.6 log), the claim wording learned from them.
        assertEquals(
            BazaarMessages.Event.OrderPlaced("Young Dragon Fragment", 3000, 19_575_600.0),
            BazaarMessages.parse("[Bazaar] Buy Order Setup! 3,000x Young Dragon Fragment for 19,575,600 coins."),
        )
        assertEquals(
            BazaarMessages.Event.Claimed("Young Dragon Fragment", 235, 6525.2),
            BazaarMessages.parse("[Bazaar] Claimed 235x Young Dragon Fragment worth 1,533,422 coins bought for 6,525.2 each!"),
        )
        assertEquals(
            BazaarMessages.Event.Claimed("Unstable Dragon Fragment", 1045, 6303.1),
            BazaarMessages.parse("[Bazaar] Claimed 1,045x Unstable Dragon Fragment worth 6,586,740 coins bought for 6,303.1 each!"),
        )
        assertTrue(BazaarMessages.isUnknownFragmentLine("[Bazaar] Cancelled! Refunded 1,000 coins from cancelling Buy Order for 3x Old Dragon Fragment!"))
        assertFalse(BazaarMessages.isUnknownFragmentLine("[Bazaar] Claimed 64x Enchanted Diamond"))
    }

    @Test
    fun `fills measure your share, and the journal reloads them`(@TempDir dir: Path) {
        val j = OrderJournal(dir.resolve("orders.jsonl"))
        val t0 = 1_000_000L
        val week = 168_000L // 1,000 instant-sells an hour
        // Three 100x orders filling in 12, 20 and 30 min: shares 0.5, 0.3, 0.2 -> median 0.3.
        listOf(12, 20, 30).forEachIndexed { i, min ->
            j.append(OrderLine.Placed(t0 + i, "Young Dragon Fragment", 100, 6e5, predictedMin = 12.0, weekVolume = week))
            j.append(OrderLine.Filled(t0 + i + min * 60_000L, "Young Dragon Fragment", 100))
        }
        j.append(OrderLine.Placed(t0, "Old Dragon Fragment", 64, 4e5, 30.0, 1000))
        val t = j.load(now = t0 + 3_600_000)
        assertEquals(listOf(0.5, 0.3, 0.2), t.recentFills.map { Math.round(it.impliedShare!! * 1000) / 1000.0 })
        assertEquals(listOf(1.0, 20 / 12.0, 2.5), t.recentFills.map { it.ratio!! })
        assertEquals(0.3, t.measuredShare()!!, 1e-9)
        assertEquals(1, t.openOrders.size)
        assertNull(OrderTracker().measuredShare())
        // An open order a week old is dropped (cancelled without the mod seeing it).
        assertEquals(0, j.load(now = t0 + 8 * 24 * 3_600_000L).openOrders.size)
    }

    @Test
    fun `the author's real order measured from its claim, and claims add up to complete`(@TempDir dir: Path) {
        val j = OrderJournal(dir.resolve("orders.jsonl"))
        // As saved by 0.1.6 at 12:45:25.802, then claimed 235 at 12:54:46.664.
        val placed = 1797367525802L
        j.append(OrderLine.Placed(placed, "Young Dragon Fragment", 3000, 1.95756E7, 46.620334112394474, 1297288))
        j.append(OrderLine.Claimed(placed + 560_862, "Young Dragon Fragment", 235, 6525.2))
        // A claim at another price belongs to an older order the mod never saw.
        j.append(OrderLine.Claimed(placed + 600_000, "Young Dragon Fragment", 944, 6523.4))
        val t = j.load(placed + 700_000)
        val f = t.recentFills.single()
        assertEquals(235, f.filled)
        assertFalse(f.complete)
        assertEquals(9.348, f.minutes, 0.001)
        // 235 in 9.35 min = 1,508/h against 1,297,288/168 = 7,722/h instant-sold: share 19.5%.
        assertEquals(0.1953, f.impliedShare!!, 0.0005)
        // On pace for 119 min against 46.6 predicted: 2.56x slower than the 50% guess said.
        assertEquals(2.56, f.ratio!!, 0.01)
        assertEquals(235, t.openOrders.single().claimed)

        // Two more claims finish it; the order closes and the latest measurement replaces the first.
        t.claimed("Young Dragon Fragment", 1765, 6525.2, placed + 60 * 60_000L)
        val done = t.claimed("Young Dragon Fragment", 1000, 6525.2, placed + 100 * 60_000L)!!
        assertTrue(done.complete)
        assertEquals(0, t.openOrders.size)
        assertEquals(1, t.recentFills.size)
        assertEquals(3000 / (100 / 60.0) / (1297288 / 168.0), done.impliedShare!!, 1e-9)
    }
}
