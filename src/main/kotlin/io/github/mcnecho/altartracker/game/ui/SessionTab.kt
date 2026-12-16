package io.github.mcnecho.altartracker.game.ui

import io.github.mcnecho.altartracker.core.LuckCheck
import io.github.mcnecho.altartracker.core.ProfitLuck
import io.github.mcnecho.altartracker.core.SessionStats
import io.github.mcnecho.altartracker.core.essenceBonus
import io.github.mcnecho.altartracker.game.Prices
import io.github.mcnecho.altartracker.game.Tracker
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.tabs.Tab
import net.minecraft.client.gui.layouts.Layout
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.network.chat.Component
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.function.Consumer

/**
 * Session tab: a continue banner, four headline numbers (profit, sacrifices, bonus rate, luck) and,
 * behind "Show drops", the drop table. Text is drawn by [AltarScreen]; this class owns the buttons
 * and the numbers, which are rebuilt only when the session, prices or settings change.
 */
class SessionTab(onRestart: () -> Unit, onDone: () -> Unit) : Tab {
    var showDrops = false
        private set
    private var area = ScreenRectangle(0, 0, 0, 0)
    private val dropsButton = Button.builder(dropsLabel()) { showDrops = !showDrops; it.message = dropsLabel() }.width(100).build()
    private val buttons = LinearLayout.horizontal().spacing(8).also { row ->
        row.addChild(dropsButton)
        row.addChild(Button.builder(Component.translatable("altartracker.session.restart")) { onRestart() }.width(100).build())
        row.addChild(Button.builder(Component.translatable("gui.done")) { onDone() }.width(100).build())
    }

    private fun dropsLabel() = Component.translatable(if (showDrops) "altartracker.session.hide_drops" else "altartracker.session.show_drops")

    override fun getTabTitle(): Component = Component.translatable("altartracker.tab.session")
    override fun getTabExtraNarration(): Component = Component.empty()
    override fun visitChildren(visitor: Consumer<AbstractWidget>) = buttons.visitWidgets(visitor)
    override fun getLayout(): Layout = buttons

    override fun doLayout(rect: ScreenRectangle) {
        area = rect
        buttons.arrangeElements()
        buttons.setPosition(rect.left() + (rect.width() - buttons.width) / 2, rect.bottom() - buttons.height - 8)
    }

    // ---- numbers (cached) ----

    data class Card(val label: String, val value: String, val detail: String, val detail2: String = "", val color: Int = Style.TEXT)
    class View(val banner: String, val cards: List<Card>, val drops: List<SessionStats.DropCount>, val other: Int)

    private var cacheKey: Any? = null
    private var cache: View? = null

    fun view(): View {
        val s = Tracker.session
        val snap = Prices.snapshot
        val key = listOf(
            System.identityHashCode(s), s.sacrifices.size, s.sacrifices.sumOf { it.bonuses.size }, s.sacrifices.lastOrNull()?.mythicLevel,
            System.identityHashCode(snap), snap?.isStale(), Tracker.profile, Tracker.settings.buyOrders, Tracker.settings.sellOffers, Tracker.profileId,
            System.currentTimeMillis() / 60_000, // the banner's "active" time and "today" move on
        )
        if (key != cacheKey || cache == null) { cache = build(); cacheKey = key }
        return cache!!
    }

    private fun build(): View {
        val records = Tracker.session.sacrifices
        val p = Tracker.profile
        val stats = SessionStats.of(records, essenceBonus(p.essenceOfDragons, p.echoOfEssence, p.echoOfEchoes))
        val profit = Prices.sessionProfit()
        val luck = if (profit != null && profit.counted > 0) Prices.snapshot?.let { ProfitLuck.compute(records, profit.actual, Prices.profitSettings(), it) } else null
        val old = if (Prices.snapshot?.isStale() == true) " (old prices)" else ""

        val profitCard = when {
            Prices.snapshot == null -> Card("Profit so far", "-", "Bazaar prices load while you're on SkyBlock")
            profit == null -> Card("Profit so far", "-", "A Bazaar price is missing")
            profit.counted == 0 -> Card("Profit so far", "-", "No dragon armor sacrificed yet")
            else -> Style.versus(profit.actual, profit.expected).let { (color, arrow) ->
                Card(
                    "Profit so far$old",
                    arrowed(arrow, Prices.coins(profit.actual)),
                    "expected ${Prices.coins(profit.expected)}",
                    luck?.let { "90% land in ${Prices.coins(it.low)} to ${Prices.coins(it.high)}" } ?: "",
                    color,
                )
            }
        }
        val sacrificeCard = Card(
            "Sacrifices",
            "%,d".format(stats.sacrifices),
            stats.perHour?.let { "%,.0f per hour".format(it) } ?: "per hour shows after a minute",
            if (stats.sacrifices > stats.counted) "${stats.sacrifices - stats.counted} not dragon armor" else "",
        )
        val rateCard = if (stats.counted == 0) Card("Bonus rate", "-", "expected ${pct(stats.expectedRate.takeIf { it > 0 } ?: Tracker.expectedChance())}")
        else {
            val (lo, hi) = stats.rateRange
            val (color, arrow) = Style.versus(stats.rate * 1000, stats.expectedRate * 1000)
            Card(
                "Bonus rate  (${stats.bonusRolls} of ${stats.counted})", arrowed(arrow, pct(stats.rate)), "expected ${pct(stats.expectedRate)}",
                if (stats.counted >= MIN_FOR_LUCK) "95% land in ${pct(lo)} to ${pct(hi)}" else "",
                color,
            )
        }
        val luckCard = when {
            luck == null -> Card("Luck", "-", "needs Bazaar prices and dragon armor", color = Style.MUTED)
            stats.counted < MIN_FOR_LUCK -> Card("Luck", "Too early", "shows after $MIN_FOR_LUCK sacrifices", color = Style.MUTED)
            else -> Card(
                "Luck (profit)",
                LuckCheck.describe(luck.percentile),
                "${(luck.shareDoingBetter * 100).toInt()}% of players would do better",
                "against the same sacrifices",
                when {
                    luck.percentile > 0.70 -> Style.GOOD
                    luck.percentile < 0.30 -> Style.BAD
                    else -> Style.TEXT
                },
            )
        }
        return View(banner(stats), listOf(profitCard, sacrificeCard, rateCard, luckCard), stats.drops, stats.sacrifices - stats.counted)
    }

    private fun banner(stats: SessionStats): String {
        if (Tracker.profileId == null) return "Profile not known yet: type /profileid once so this session is saved to the right profile."
        val start = Tracker.sessionStartedAt ?: return "New session"
        val zone = ZoneId.systemDefault()
        val at = Instant.ofEpochMilli(start).atZone(zone)
        val day = if (at.toLocalDate() == LocalDate.now(zone)) "today" else at.format(DateTimeFormatter.ofPattern("MMM d"))
        val m = stats.activeMillis / 60_000
        return "Session from $day ${at.format(DateTimeFormatter.ofPattern("HH:mm"))}, ${m / 60}h ${m % 60}m active, " +
            "${"%,d".format(stats.sacrifices)} sacrifices"
    }

    // ---- drawing ----

    fun draw(graphics: GuiGraphicsExtractor, font: Font) {
        val v = view()
        val cx = area.left() + area.width() / 2
        var y = area.top() + 6
        graphics.centeredText(font, v.banner, cx, y, Style.MUTED)
        y += 14
        if (showDrops) drawDrops(graphics, font, v, cx, y) else drawCards(graphics, font, v, cx, y)
    }

    private fun drawCards(graphics: GuiGraphicsExtractor, font: Font, v: View, cx: Int, top: Int) {
        val cardW = minOf(210, (area.width() - 30) / 2)
        // Double-size numbers when there's room (normal GUI scales); plain size on a cramped window.
        val room = buttons.y - 6 - top
        val big = room >= 2 * BIG_CARD + GAP
        val cardH = if (big) BIG_CARD else SMALL_CARD
        v.cards.forEachIndexed { i, card ->
            val x = cx + (if (i % 2 == 0) -cardW - GAP / 2 else GAP / 2)
            val y = top + (i / 2) * (cardH + GAP)
            Style.panel(graphics, x, y, cardW, cardH, accent = if (i == 0) Style.ACCENT else null)
            var ty = y + 6
            graphics.text(font, card.label, x + 8, ty, Style.MUTED)
            ty += 12
            if (big) { Style.bigText(graphics, font, card.value, x + 8, ty, card.color); ty += 22 }
            else { graphics.text(font, card.value, x + 8, ty, card.color, true); ty += 12 }
            graphics.text(font, font.plainSubstrByWidth(card.detail, cardW - 16), x + 8, ty, Style.MUTED)
            if (card.detail2.isNotEmpty()) graphics.text(font, font.plainSubstrByWidth(card.detail2, cardW - 16), x + 8, ty + 11, Style.FAINT)
        }
    }

    private fun drawDrops(graphics: GuiGraphicsExtractor, font: Font, v: View, cx: Int, top: Int) {
        val w = minOf(320, area.width() - 20)
        val x = cx - w / 2
        val h = 18 + 12 * v.drops.size + 18
        Style.panel(graphics, x, top, w, h)
        val cExp = x + w * 66 / 100
        val cGot = x + w - 10
        var y = top + 6
        graphics.text(font, "Drop", x + 8, y, Style.MUTED)
        Style.rightText(graphics, font, "Expected", cExp, y, Style.MUTED)
        Style.rightText(graphics, font, "You got", cGot, y, Style.MUTED)
        y += 10
        graphics.fill(x + 6, y, x + w - 6, y + 1, Style.RULE)
        y += 3
        v.drops.forEachIndexed { i, d ->
            if (i % 2 == 1) graphics.fill(x + 1, y - 1, x + w - 1, y + 11, Style.ROW_ALT)
            val (color, arrow) = Style.versus(d.actual.toDouble(), d.expected)
            graphics.text(font, d.name, x + 8, y + 1, Style.TEXT)
            Style.rightText(graphics, font, if (d.expected < 10) "%.1f".format(d.expected) else "%,.0f".format(d.expected), cExp, y + 1, Style.MUTED)
            Style.rightText(graphics, font, (if (arrow.isEmpty()) "" else "$arrow ") + "%,d".format(d.actual), cGot, y + 1, color)
            y += 12
        }
        graphics.text(font, font.plainSubstrByWidth("Expected: published odds with your Mythic Endermite level.", w - 16), x + 8, y + 4, Style.FAINT)
    }

    private fun arrowed(arrow: String, v: String) = if (arrow.isEmpty()) v else "$arrow $v"

    private companion object {
        const val BIG_CARD = 64
        const val SMALL_CARD = 54
        const val GAP = 8
        const val MIN_FOR_LUCK = 20
        fun pct(v: Double, digits: Int = 1) = "%.${digits}f%%".format(v * 100)
    }
}
