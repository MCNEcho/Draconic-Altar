package io.github.mcnecho.altartracker.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import kotlin.math.abs

/**
 * Golden tests: `golden/website-calculator.json` was produced by running the website calculator's
 * own JavaScript (extracted from 07_Altar_Calculator.html by scripts/golden.js) at the Dec 15, 2026
 * snapshot prices. Every piece in every setting must match it.
 */
class AltarMathGoldenTest {
    private val golden = Json.parseToJsonElement(
        javaClass.getResource("/golden/website-calculator.json")!!.readText(),
    ).jsonObject

    private val prices = PriceSource { id ->
        golden["prices"]!!.jsonObject[id]?.jsonObject?.let {
            ItemPrice(it["b"]!!.jsonPrimitive.double, it["s"]!!.jsonPrimitive.double)
        }
    }

    private fun JsonObject.opt(key: String) = this[key]?.jsonPrimitive

    private fun settingsFor(options: JsonObject): ProfitSettings {
        val level = options.opt("lvl")?.int ?: 100
        val chance = if (options.opt("mite")?.boolean == false) BonusChance.forMythicEndermite(null)
        else BonusChance.forMythicEndermite(level)
        val p = when (options.opt("mode")?.content) {
            "off" -> chance.low
            "mul" -> chance.expected
            else -> chance.high
        }
        return ProfitSettings(
            bonusChance = p,
            essenceBonus = essenceBonus(options.opt("eod")?.int ?: 0, options.opt("eoe")?.int ?: 0, options.opt("eoeo")?.int ?: 0),
            tax = (options.opt("tax")?.doubleOrNull ?: 1.25) / 100,
            buyOrders = options.opt("buy")?.content != "insta",
            sellOffers = options.opt("sell")?.content == "order",
            reuseFragments = options.opt("reuse")?.boolean ?: true,
            sellEssence = options.opt("sellEss")?.boolean ?: true,
        )
    }

    @TestFactory
    fun `every piece in every setting matches the website`(): List<DynamicTest> =
        golden["cases"]!!.jsonObject.map { (name, case) ->
            DynamicTest.dynamicTest(name) {
                case as JsonObject
                val s = settingsFor(case["options"]!!.jsonObject)
                assertClose(case["chance"]!!.jsonPrimitive.double, s.bonusChance, "$name chance")
                assertClose(case["essenceBonus"]!!.jsonPrimitive.double, s.essenceBonus, "$name essence bonus")
                val pieces = case["pieces"]!!.jsonArray
                assertEquals(32, pieces.size)
                pieces.forEachIndexed { i, el ->
                    val g = el.jsonObject
                    val piece = ArmorPiece.ALL[i]
                    // The website calls pieces "Old Boots"; chat calls them "Old Dragon Boots".
                    assertEquals(g["piece"]!!.jsonPrimitive.content, "${piece.set.displayName} ${piece.slot.displayName}")
                    val v = AltarMath.value(piece, s, prices)
                    val label = "$name / ${piece.itemName}"
                    assertClose(g["fragmentCost"]!!.jsonPrimitive.double, v.fragmentCost, "$label fragment cost")
                    assertClose(g["craft"]!!.jsonPrimitive.double, v.craftCost, "$label craft")
                    assertClose(g["ret"]!!.jsonPrimitive.double, v.totalReturn, "$label return")
                    assertClose(g["profit"]!!.jsonPrimitive.double, v.profit, "$label profit")
                    assertClose(g["roi"]!!.jsonPrimitive.double, v.returnOnCost, "$label roi")
                    assertClose(g["breakEven"]!!.jsonPrimitive.double, v.breakEvenFragmentPrice, "$label break-even")
                    g["parts"]!!.jsonArray.forEachIndexed { j, part -> assertClose(part.jsonPrimitive.double, v.parts[j], "$label part $j") }
                }
            }
        }

    @Test
    fun `documented headline - Old Dragon Boots best at about +40k and 16_4 percent`() {
        val s = ProfitSettings(bonusChance = BonusChance.forMythicEndermite(100).high)
        val best = ArmorPiece.ALL.maxBy { AltarMath.value(it, s, prices).profit }
        val v = AltarMath.value(best, s, prices)
        assertEquals("Old Dragon Boots", best.itemName)
        assertEquals(39_898.0, v.profit, 1.0)
        assertEquals(0.164, v.returnOnCost, 0.0005)
        // 50M budget -> 256 sacrifices, about +10.2M (04_Game_Data.md)
        val n = AltarMath.sacrificesFromBudget(50_000_000.0, best, s, prices)
        assertEquals(256, n)
        assertEquals(10.2e6, n * v.profit, 0.05e6)
    }

    @Test
    fun `win chance matches the website's 94 percent for that batch`() {
        val s = ProfitSettings(bonusChance = 0.55)
        val piece = ArmorPiece.fromItemName("Old Dragon Boots")!!
        val v = AltarMath.value(piece, s, prices)
        val rare = LuckCheck.RareValues(
            AltarMath.saleValue(DropTable.RITUAL_RESIDUE, s, prices),
            AltarMath.saleValue(DropTable.SUMMONING_EYE, s, prices),
            AltarMath.saleValue(DropTable.DRAGON_HORN, s, prices),
        )
        val lossShare = LuckCheck.profitPercentile(0.0, 256, v, 0.55, rare, runs = 4_000, seed = 42)
        assertEquals(0.06, lossShare, 0.02)
    }

    private fun assertClose(expected: Double, actual: Double, what: String) {
        val tolerance = 1e-9 * maxOf(1.0, abs(expected))
        assert(abs(expected - actual) <= tolerance) { "$what: website $expected, mod $actual" }
    }
}
