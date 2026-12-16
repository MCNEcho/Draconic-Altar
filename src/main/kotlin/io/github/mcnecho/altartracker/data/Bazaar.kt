package io.github.mcnecho.altartracker.data

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import io.github.mcnecho.altartracker.core.DragonSet
import io.github.mcnecho.altartracker.core.DropTable
import io.github.mcnecho.altartracker.core.ItemPrice
import io.github.mcnecho.altartracker.core.PriceSource
import java.io.InputStream
import java.io.InputStreamReader

/**
 * One Bazaar product, from the order book where possible.
 *
 * Hypixel's names are backwards: `sell_summary` holds players' BUY ORDERS (highest first) and
 * `buy_summary` holds SELL OFFERS (lowest first).
 */
data class BazaarProduct(
    val id: String,
    /** Highest buy order: what instant-selling gets you, and the price to beat with a buy order. */
    val topBuyOrder: Double?,
    /** Lowest sell offer: what instant-buying costs. */
    val topSellOffer: Double?,
    val quickSellPrice: Double,
    val quickBuyPrice: Double,
    /** Items instant-sold in the last 7 days: the volume that fills buy orders. */
    val sellMovingWeek: Long,
    val buyMovingWeek: Long,
) {
    /** The calculator's (instant-buy, instant-sell) pair. Order book first, `quick_status` averages if a side is empty. */
    fun price(): ItemPrice? {
        val instaBuy = topSellOffer ?: quickBuyPrice.takeIf { it > 0 }
        val instaSell = topBuyOrder ?: quickSellPrice.takeIf { it > 0 }
        if (instaBuy == null && instaSell == null) return null
        return ItemPrice(instaBuy ?: instaSell!!, instaSell ?: instaBuy!!)
    }
}

data class BazaarSnapshot(
    /** Hypixel's own timestamp for the data. */
    val lastUpdated: Long,
    val fetchedAt: Long,
    val products: Map<String, BazaarProduct>,
) : PriceSource {
    override fun price(productId: String): ItemPrice? = products[productId]?.price()

    fun ageMillis(now: Long = System.currentTimeMillis()) = now - fetchedAt
    fun isStale(now: Long = System.currentTimeMillis()) = ageMillis(now) > STALE_AFTER_MILLIS

    companion object {
        /** Older than this, every price-based number is marked as stale. */
        const val STALE_AFTER_MILLIS = 10 * 60 * 1000L
    }
}

/**
 * Reads Hypixel's `/v2/skyblock/bazaar` response as a stream, keeping only [wanted] products.
 * The response is about 3.8 MB with 2,000+ products; building a full JSON tree every 2 minutes
 * would allocate far more than the 12 products we use. Gson ships with Minecraft, so this adds nothing.
 */
object BazaarParser {
    val WANTED: Set<String> = buildSet {
        add(DropTable.ESSENCE); add(DropTable.RITUAL_RESIDUE); add(DropTable.SUMMONING_EYE); add(DropTable.DRAGON_HORN)
        DragonSet.entries.forEach { add(it.fragmentId) }
    }

    class BazaarException(message: String) : Exception(message)

    fun parse(input: InputStream, fetchedAt: Long, wanted: Set<String> = WANTED): BazaarSnapshot {
        JsonReader(InputStreamReader(input, Charsets.UTF_8).buffered(64 * 1024)).use { r ->
            var success = false
            var lastUpdated = 0L
            val products = HashMap<String, BazaarProduct>()
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "success" -> success = r.nextBoolean()
                    "lastUpdated" -> lastUpdated = r.nextLong()
                    "cause" -> throw BazaarException("Hypixel error: ${r.nextString()}")
                    "products" -> {
                        r.beginObject()
                        while (r.hasNext()) {
                            val id = r.nextName()
                            if (id in wanted) products[id] = readProduct(r, id) else r.skipValue()
                        }
                        r.endObject()
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()
            if (!success) throw BazaarException("Hypixel answered success=false")
            return BazaarSnapshot(lastUpdated, fetchedAt, products)
        }
    }

    private fun readProduct(r: JsonReader, id: String): BazaarProduct {
        var topBuyOrder: Double? = null
        var topSellOffer: Double? = null
        var qSell = 0.0; var qBuy = 0.0; var sellWeek = 0L; var buyWeek = 0L
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "sell_summary" -> topBuyOrder = firstPrice(r)
                "buy_summary" -> topSellOffer = firstPrice(r)
                "quick_status" -> {
                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "sellPrice" -> qSell = r.nextDouble()
                            "buyPrice" -> qBuy = r.nextDouble()
                            "sellMovingWeek" -> sellWeek = r.nextLong()
                            "buyMovingWeek" -> buyWeek = r.nextLong()
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        return BazaarProduct(id, topBuyOrder, topSellOffer, qSell, qBuy, sellWeek, buyWeek)
    }

    /** pricePerUnit of the first entry of an order list, or null when the list is empty. */
    private fun firstPrice(r: JsonReader): Double? {
        var first: Double? = null
        r.beginArray()
        while (r.hasNext()) {
            if (first == null && r.peek() == JsonToken.BEGIN_OBJECT) {
                r.beginObject()
                while (r.hasNext()) {
                    if (r.nextName() == "pricePerUnit") first = r.nextDouble() else r.skipValue()
                }
                r.endObject()
            } else {
                r.skipValue()
            }
        }
        r.endArray()
        return first?.takeIf { it > 0 }
    }
}
