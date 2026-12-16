package io.github.mcnecho.altartracker.game

import io.github.mcnecho.altartracker.AltarTrackerMod
import io.github.mcnecho.altartracker.AltarTrackerMod.log
import io.github.mcnecho.altartracker.core.BazaarMessages
import io.github.mcnecho.altartracker.core.BonusChance
import io.github.mcnecho.altartracker.core.BuyOrderAdvisor
import io.github.mcnecho.altartracker.core.DragonSet
import io.github.mcnecho.altartracker.core.OrderTracker
import io.github.mcnecho.altartracker.core.SessionStats
import io.github.mcnecho.altartracker.data.OrderJournal
import io.github.mcnecho.altartracker.data.OrderLine

/**
 * The Plan tab's numbers, and the measurement of real buy-order fills that tunes them.
 * Everything runs on the game thread; files are written on the IO thread.
 */
object Advice {
    private val journal = OrderJournal(AltarTrackerMod.configDir.resolve("orders.jsonl"))
    private val orders: OrderTracker = journal.load(System.currentTimeMillis()).also {
        log.info("orders", "Loaded ${it.openOrders.size} open fragment buy orders, ${it.recentFills.size} measured fills" +
            (it.measuredShare()?.let { s -> ", measured share ${(s * 100).toInt()}%" } ?: ""))
    }

    data class Speed(val perHour: Double, val measured: Boolean)
    data class Share(val value: Double, val fills: Int)

    /** Your sacrifice speed: from this session once it has 20 sacrifices over 2+ active minutes. */
    fun speed(): Speed {
        val st = SessionStats.of(Tracker.session.sacrifices)
        val ph = st.perHour
        return if (st.sacrifices >= 20 && st.activeMillis >= 120_000 && ph != null) Speed(ph, true) else Speed(BuyOrderAdvisor.DEFAULT_SPEED, false)
    }

    fun share(): Share = Share(orders.measuredShare() ?: BuyOrderAdvisor.DEFAULT_SHARE, orders.recentFills.count { it.impliedShare != null })

    fun markets(): Map<String, BuyOrderAdvisor.Market> = Prices.snapshot?.products?.mapValues { (id, p) ->
        BuyOrderAdvisor.Market(id, p.topBuyOrder, p.topSellOffer, p.sellMovingWeek, p.buyMovingWeek)
    } ?: emptyMap()

    fun rank(): List<BuyOrderAdvisor.Option> {
        val snap = Prices.snapshot ?: return emptyList()
        return BuyOrderAdvisor.rank(
            markets(), snap, Prices.profitSettings(), BonusChance.forMythicEndermite(Tracker.profile.mythicEndermiteLevel),
            speed().perHour, share().value,
        )
    }

    fun onBazaar(e: BazaarMessages.Event) {
        val now = System.currentTimeMillis()
        when (e) {
            is BazaarMessages.Event.OrderPlaced -> {
                val set = DragonSet.entries.first { it.fragmentName == e.item }
                val volume = markets()[set.fragmentId]?.sellMovingWeek ?: 0L
                val share = share().value
                val perHour = volume / 168.0 * share
                val predicted = if (perHour > 0) e.amount / perHour * 60 else null
                log.info(
                    "orders",
                    "Buy order placed: ${e.amount}x ${e.item} for ${"%,.1f".format(e.totalCoins)} coins (${"%,.1f".format(e.totalCoins / e.amount)} each). " +
                        "Predicted fill: ${predicted?.let { "%.1f min".format(it) } ?: "unknown (no volume data)"} " +
                        "(weekly instant-sells $volume, share ${(share * 100).toInt()}%)",
                )
                orders.placed(OrderTracker.Open(e.item, e.amount, now, predicted, volume, e.totalCoins / e.amount))
                Tracker.background("save order") { journal.append(OrderLine.Placed(now, e.item, e.amount, e.totalCoins, predicted, volume)) }
            }
            is BazaarMessages.Event.Claimed -> {
                val fill = orders.claimed(e.item, e.amount, e.unitPrice, now)
                if (fill == null) log.info("orders", "Claimed ${e.amount}x ${e.item} at ${e.unitPrice} each (order placed before the mod saw it: not measured)")
                else logFill("Claimed ${e.amount}x ${e.item}", fill)
                Tracker.background("save claim") { journal.append(OrderLine.Claimed(now, e.item, e.amount, e.unitPrice)) }
            }
            is BazaarMessages.Event.OrderFilled -> {
                val fill = orders.filled(e.item, e.amount, now)
                if (fill == null) log.info("orders", "Buy order filled: ${e.amount}x ${e.item} (already counted from claims, or placed before the mod saw it)")
                else logFill("Buy order filled: ${e.amount}x ${e.item}", fill)
                Tracker.background("save fill") { journal.append(OrderLine.Filled(now, e.item, e.amount)) }
            }
        }
    }

    private fun logFill(what: String, f: OrderTracker.Fill) {
        log.info(
            "orders",
            "$what: ${f.filled} of ${f.order.amount} filled after ${"%.1f".format(f.minutes)} min" +
                (if (f.complete) " (complete)" else "") +
                (f.ratio?.let { ", on pace for ${"%.1f".format(f.minutes / f.filled * f.order.amount)} min vs predicted ${"%.1f".format(f.order.predictedMinutes)} (x${"%.2f".format(it)})" } ?: "") +
                (f.impliedShare?.let { ", your share of instant-sells ${"%.0f".format(it * 100)}%" } ?: "") +
                (orders.measuredShare()?.let { "; measured share now ${(it * 100).toInt()}%" } ?: ""),
        )
    }
}
