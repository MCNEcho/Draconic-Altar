package io.github.mcnecho.altartracker.core

/**
 * Hypixel's own Bazaar chat lines about *your* buy orders, used to measure how fast real orders fill
 * (the advisor's "share" starts as a 50% guess; the roadmap asks for a measured figure). Read-only:
 * the mod never places, changes or claims an order.
 *
 * Only orders for dragon fragments are tracked or logged; every other Bazaar line is ignored.
 */
object BazaarMessages {
    sealed interface Event {
        val item: String
        val amount: Int
        data class OrderPlaced(override val item: String, override val amount: Int, val totalCoins: Double) : Event
        data class OrderFilled(override val item: String, override val amount: Int) : Event
        /** "Claimed 235x Young Dragon Fragment worth 1,533,422 coins bought for 6,525.2 each!": everything filled so far was collected. */
        data class Claimed(override val item: String, override val amount: Int, val unitPrice: Double) : Event
    }

    private val placed = Regex("""\[Bazaar] Buy Order Setup! (?<amount>[\d,]+)x (?<item>.+?) for (?<coins>[\d,.]+) coins\.?""")
    private val filled = Regex("""\[Bazaar] Your Buy Order for (?<amount>[\d,]+)x (?<item>.+?) was filled!""")
    private val claimed = Regex("""\[Bazaar] Claimed (?<amount>[\d,]+)x (?<item>.+?) worth [\d,.]+ coins bought for (?<unit>[\d,.]+) each!""")
    private val fragmentNames = DragonSet.entries.map { it.fragmentName }.toSet()

    fun parse(raw: String): Event? {
        val text = AltarMessages.stripColor(raw).trim()
        if (!text.startsWith("[Bazaar]") || "Dragon Fragment" !in text) return null
        placed.matchEntire(text)?.let { m ->
            val item = m.groups["item"]!!.value
            if (item !in fragmentNames) return null
            return Event.OrderPlaced(item, m.groups["amount"]!!.value.replace(",", "").toInt(), m.groups["coins"]!!.value.replace(",", "").toDouble())
        }
        filled.matchEntire(text)?.let { m ->
            val item = m.groups["item"]!!.value
            if (item !in fragmentNames) return null
            return Event.OrderFilled(item, m.groups["amount"]!!.value.replace(",", "").toInt())
        }
        claimed.matchEntire(text)?.let { m ->
            val item = m.groups["item"]!!.value
            if (item !in fragmentNames) return null
            return Event.Claimed(item, m.groups["amount"]!!.value.replace(",", "").toInt(), m.groups["unit"]!!.value.replace(",", "").toDouble())
        }
        return null
    }

    /** True for a dragon-fragment Bazaar line this parser doesn't know: logged so the real wording can be learned. */
    fun isUnknownFragmentLine(raw: String): Boolean {
        val text = AltarMessages.stripColor(raw).trim()
        return text.startsWith("[Bazaar]") && "Dragon Fragment" in text && parse(raw) == null
    }
}

/**
 * Open buy orders and how fast they really fill. Hypixel says little: "Buy Order Setup!" when you
 * place one, "Claimed Nx ... bought for P each!" each time you collect (claiming takes everything
 * filled so far), and "was filled!" when it's complete (only if you're online). An order is
 * matched by item and unit price, so two orders for the same fragment at different prices stay apart.
 *
 * Each claim gives a measurement: fragments filled so far ÷ time since placing = your fill rate,
 * and that ÷ the fragment's hourly instant-sell volume = your "share". The median over the latest
 * measurement of each of the last [WINDOW] orders replaces the 50% guess once there are [MIN_FILLS].
 */
class OrderTracker {
    data class Open(
        val item: String,
        val amount: Int,
        val time: Long,
        val predictedMinutes: Double?,
        val weekVolume: Long,
        val unitPrice: Double? = null,
        val claimed: Int = 0,
    )

    data class Fill(val order: Open, val filled: Int, val minutes: Double, val impliedShare: Double?, val complete: Boolean) {
        /** Actual ÷ predicted pace (1.0 = exact; the roadmap's bar is "within about 2×"). */
        val ratio get() = order.predictedMinutes?.takeIf { it > 0 && filled > 0 }?.let { (minutes / filled * order.amount) / it }
    }

    private val open = mutableListOf<Open>()
    private val fills = mutableListOf<Fill>()

    val openOrders: List<Open> get() = open
    /** The latest measurement of each recent order, oldest first. */
    val recentFills: List<Fill> get() = fills

    fun placed(order: Open) { open += order }

    /** A claim of [amount] at [unitPrice]. Null if no open order matches (placed before the mod saw it). */
    fun claimed(item: String, amount: Int, unitPrice: Double, time: Long): Fill? {
        val i = open.indexOfFirst { it.item == item && it.unitPrice != null && kotlin.math.abs(it.unitPrice - unitPrice) < 0.051 }
        if (i < 0) return null
        val o = open[i].copy(claimed = open[i].claimed + amount)
        val complete = o.claimed >= o.amount
        if (complete) open.removeAt(i) else open[i] = o
        return measure(o, o.claimed, time, complete)
    }

    /** "was filled!": matches the oldest open order for the same item and amount. */
    fun filled(item: String, amount: Int, time: Long): Fill? {
        val i = open.indexOfFirst { it.item == item && it.amount == amount }
        if (i < 0) return null
        return measure(open.removeAt(i), amount, time, complete = true)
    }

    private fun measure(o: Open, filled: Int, time: Long, complete: Boolean): Fill {
        val minutes = (time - o.time) / 60_000.0
        val hourlyVolume = o.weekVolume / 168.0
        // Under a few minutes the timing is mostly how fast you went to claim, not the market.
        val share = if (minutes >= MIN_MINUTES && hourlyVolume > 0) filled / (minutes / 60) / hourlyVolume else null
        val fill = Fill(o, filled, minutes, share, complete)
        fills.removeAll { it.order.time == o.time && it.order.item == o.item }
        fills += fill
        if (fills.size > WINDOW) fills.removeAt(0)
        return fill
    }

    /** Drops orders older than [maxAgeMillis] (cancelled, or the mod never saw them finish). */
    fun expire(now: Long, maxAgeMillis: Long = 7 * 24 * 3_600_000L) { open.removeAll { now - it.time > maxAgeMillis } }

    /** Median measured share (capped at 1), or null before [MIN_FILLS] orders have a measurement. */
    fun measuredShare(): Double? {
        val s = fills.mapNotNull { it.impliedShare }.sorted()
        if (s.size < MIN_FILLS) return null
        val mid = s.size / 2
        return (if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2).coerceIn(0.01, 1.0)
    }

    companion object {
        const val WINDOW = 10
        const val MIN_FILLS = 3
        const val MIN_MINUTES = 3.0
    }
}
