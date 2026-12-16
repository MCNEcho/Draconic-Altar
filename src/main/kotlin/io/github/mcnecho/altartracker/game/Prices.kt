package io.github.mcnecho.altartracker.game

import io.github.mcnecho.altartracker.AltarTrackerMod.log
import io.github.mcnecho.altartracker.core.ProfitSettings
import io.github.mcnecho.altartracker.core.SessionProfit
import io.github.mcnecho.altartracker.core.essenceBonus
import io.github.mcnecho.altartracker.data.BazaarSnapshot
import io.github.mcnecho.altartracker.data.PriceService
import net.fabricmc.loader.api.FabricLoader
import java.net.URI
import kotlin.math.abs
import kotlin.math.roundToLong

/** Live Bazaar prices (downloaded only while on SkyBlock) and the profit numbers built on them. */
object Prices {
    private val version = FabricLoader.getInstance().getModContainer("altartracker").map { it.metadata.version.friendlyString }.orElse("dev")

    val service = PriceService(
        url = URI("https://api.hypixel.net/v2/skyblock/bazaar"),
        userAgent = "AltarTracker/$version",
        shouldFetch = { PlayerContext.location.onSkyBlock },
        log = { level, msg, e ->
            when (level) {
                "INFO" -> log.info("prices", msg)
                "WARN" -> log.warn("prices", msg, e)
                else -> log.error("prices", msg, e)
            }
        },
    )

    val snapshot: BazaarSnapshot? get() = service.snapshot

    /** Website defaults: instant-sell drops, reuse returned fragments, sell the essence. */
    fun profitSettings(): ProfitSettings {
        val p = Tracker.profile
        return ProfitSettings(
            bonusChance = 0.0, // per-sacrifice level is used instead
            essenceBonus = essenceBonus(p.essenceOfDragons, p.echoOfEssence, p.echoOfEchoes),
            tax = p.bazaarTax,
            buyOrders = Tracker.settings.buyOrders,
            sellOffers = Tracker.settings.sellOffers,
        )
    }

    fun sessionProfit(): SessionProfit? = snapshot?.let { SessionProfit.compute(Tracker.session.sacrifices, profitSettings(), it) }

    /** Like the website: 1.23M, 45k, 950. */
    fun coins(v: Double, sign: Boolean = true): String {
        val a = abs(v)
        val s = if (v < 0) "-" else if (sign && v > 0) "+" else ""
        return s + when {
            a >= 1e6 -> "%.2fM".format(a / 1e6)
            a >= 1e4 -> "${(a / 1e3).roundToLong()}k"
            else -> "%,d".format(a.roundToLong())
        }
    }
}
