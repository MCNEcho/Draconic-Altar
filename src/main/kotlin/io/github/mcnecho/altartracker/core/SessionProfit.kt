package io.github.mcnecho.altartracker.core

/**
 * Coins made by a session at current prices, next to what the published odds predict for the same
 * sacrifices. Only dragon armor counts; anything else ("Other") is left out of both.
 *
 * Both sides use the essence each sacrifice really gave (it's in the chat line), so the gap between
 * them is bonus-drop luck only. the author's real data showed why: 956 essence against a base of 820.
 */
data class SessionProfit(val counted: Int, val actual: Double, val expected: Double) {
    companion object {
        /**
         * [settings] gives tax, buy/sell style and fragment reuse; its bonusChance is ignored, because
         * each record carries the Mythic Endermite level that applied when it happened.
         * Returns null if a needed price is missing.
         */
        fun compute(records: List<SacrificeRecord>, settings: ProfitSettings, prices: PriceSource): SessionProfit? = try {
            var actual = 0.0
            var expected = 0.0
            var counted = 0
            for (r in records) {
                val piece = ArmorPiece.fromItemName(r.item) ?: continue
                val chance = BonusChance.forMythicEndermite(r.mythicLevel).expected
                val v = AltarMath.value(piece, settings.copy(bonusChance = chance), prices)
                val essence = if (settings.sellEssence) r.essence * AltarMath.saleValue(DropTable.ESSENCE, settings, prices) else 0.0
                // v.parts[0] is the modelled essence; swap it for the real one.
                expected += v.profit - v.parts[0] + essence
                var got = essence
                for (drop in r.bonuses) got += drop.count * bonusValue(drop.item, piece, v, settings, prices)
                actual += got - v.craftCost
                counted++
            }
            SessionProfit(counted, actual, expected)
        } catch (_: MissingPriceException) {
            null
        }

        private fun bonusValue(item: String, piece: ArmorPiece, v: SacrificeValue, s: ProfitSettings, prices: PriceSource): Double =
            when (item) {
                piece.set.fragmentName -> v.fragmentValue
                DropTable.RESIDUE_NAME -> AltarMath.saleValue(DropTable.RITUAL_RESIDUE, s, prices)
                DropTable.EYE_NAME -> AltarMath.saleValue(DropTable.SUMMONING_EYE, s, prices)
                DropTable.HORN_NAME -> AltarMath.saleValue(DropTable.DRAGON_HORN, s, prices)
                else -> DragonSet.entries.firstOrNull { it.fragmentName == item }
                    ?.let { AltarMath.saleValue(it.fragmentId, s, prices) } ?: 0.0
            }
    }
}
