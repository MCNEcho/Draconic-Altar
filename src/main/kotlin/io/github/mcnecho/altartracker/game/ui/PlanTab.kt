package io.github.mcnecho.altartracker.game.ui

import io.github.mcnecho.altartracker.AltarTrackerMod.log
import io.github.mcnecho.altartracker.core.AltarMath
import io.github.mcnecho.altartracker.core.BonusChance
import io.github.mcnecho.altartracker.core.BuyOrderAdvisor
import io.github.mcnecho.altartracker.game.Advice
import io.github.mcnecho.altartracker.game.Prices
import io.github.mcnecho.altartracker.game.Tracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.components.tabs.Tab
import net.minecraft.client.gui.layouts.Layout
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.network.chat.Component
import java.util.function.Consumer

/**
 * Plan tab: the best fragment to buy right now with a price to copy, the 8 fragment types ranked by
 * coins per hour, and a budget box. Advice only: you place orders yourself in the Bazaar.
 */
class PlanTab(font: Font, onDone: () -> Unit) : Tab {
    private var area = ScreenRectangle(0, 0, 0, 0)
    private var budgetText = Tracker.settings.lastBudget

    private val copyButton = Button.builder(Component.translatable("altartracker.plan.copy")) { copyPrice() }.width(100).build()
    private val budget = EditBox(font, 0, 0, 100, 20, Component.translatable("altartracker.plan.budget")).also { box ->
        box.setMaxLength(16)
        box.setHint(Component.translatable("altartracker.plan.budget.hint"))
        box.value = budgetText
        box.setResponder { budgetText = it }
        box.setTooltip(Tooltip.create(Component.translatable("altartracker.plan.budget.tip")))
    }
    /** Flip these and every number below changes at once, to compare trading styles. */
    private val toggles = LinearLayout.horizontal().spacing(8).also { row ->
        row.addChild(SettingsTab.buyStyleButton(150))
        row.addChild(SettingsTab.sellStyleButton(150))
    }
    private val bottom = LinearLayout.horizontal().spacing(8).also { row ->
        row.addChild(budget)
        row.addChild(copyButton)
        row.addChild(Button.builder(Component.translatable("gui.done")) { onDone() }.width(100).build())
    }

    override fun getTabTitle(): Component = Component.translatable("altartracker.tab.plan")
    override fun getTabExtraNarration(): Component = Component.empty()
    override fun visitChildren(visitor: Consumer<AbstractWidget>) {
        toggles.visitWidgets(visitor)
        bottom.visitWidgets(visitor)
    }
    override fun getLayout(): Layout = bottom

    override fun doLayout(rect: ScreenRectangle) {
        area = rect
        toggles.arrangeElements()
        toggles.setPosition(rect.left() + (rect.width() - toggles.width) / 2, rect.top() + 4)
        bottom.arrangeElements()
        bottom.setPosition(rect.left() + (rect.width() - bottom.width) / 2, rect.bottom() - bottom.height - 8)
    }

    /** Remembers the budget for next time. Called when the screen closes. */
    fun save() {
        if (budgetText != Tracker.settings.lastBudget) Tracker.updateSettings { it.copy(lastBudget = budgetText) }
    }

    // ---- numbers (cached) ----

    class View(val options: List<BuyOrderAdvisor.Option>, val speed: Advice.Speed, val share: Advice.Share)

    private var cacheKey: Any? = null
    private var cache: View? = null

    fun view(): View {
        val s = Tracker.session
        val key = listOf(System.identityHashCode(Prices.snapshot), Tracker.profile, Tracker.settings.buyOrders, Tracker.settings.sellOffers, s.sacrifices.size / 10, System.identityHashCode(s))
        if (key != cacheKey || cache == null) {
            cache = View(Advice.rank(), Advice.speed(), Advice.share())
            cacheKey = key
        }
        return cache!!
    }

    private fun copyPrice() {
        val best = view().options.firstOrNull() ?: return
        val text = "%.1f".format(best.price)
        Minecraft.getInstance().keyboardHandler.setClipboard(text)
        log.info("ui", "Copied price $text for ${best.piece.set.fragmentName}")
        copyButton.message = Component.translatable("altartracker.plan.copied")
    }

    // ---- drawing ----

    fun draw(graphics: GuiGraphicsExtractor, font: Font) {
        val v = view()
        val cx = area.left() + area.width() / 2
        var y = area.top() + 4 + toggles.height + 6
        val best = v.options.firstOrNull()
        copyButton.active = best != null
        if (best == null) {
            graphics.centeredText(font, if (Prices.snapshot == null) "Bazaar prices load while you're on SkyBlock." else "No fragment has every price it needs.", cx, y + 20, Style.MUTED)
            return
        }

        // Recommendation card
        val w = minOf(430, area.width() - 20)
        val x = cx - w / 2
        Style.panel(graphics, x, y, w, 46, accent = Style.ACCENT)
        graphics.text(font, "★ Best right now: ${best.piece.itemName}", x + 8, y + 5, Style.ACCENT, true)
        val how = if (best.buyOrder) "Buy order for ${best.piece.set.fragmentName} at ${"%,.1f".format(best.price)} coins"
        else if (!Tracker.settings.buyOrders) "Instant-buy ${best.piece.set.fragmentName} at ${"%,.1f".format(best.price)} coins"
        else "Instant-buy ${best.piece.set.fragmentName} at ${"%,.1f".format(best.price)} (a buy order saves under 10%)"
        graphics.text(font, font.plainSubstrByWidth(how, w - 16), x + 8, y + 18, Style.TEXT)
        val batch = (best.newFragmentsPerCraft * BuyOrderAdvisor.BATCH_CRAFTS).toInt()
        val fillText = if (!best.buyOrder) "buy in small batches"
            else best.minutesToFill(batch)?.let { "10 crafts ($batch) fill in ~${minutes(it)}" } ?: "fill time unknown"
        graphics.text(
            font, font.plainSubstrByWidth("${Prices.coins(best.profitExpected)} per sacrifice · ${Prices.coins(best.coinsPerHour)}/h · $fillText", w - 16),
            x + 8, y + 31, Style.MUTED,
        )
        y += 52

        // Ranking table: as many rows as fit above the budget line and buttons (all 8 on normal GUI scales).
        // Roomy: notes panel holds the basis and budget lines. Compact (short screens): only the budget
        // line, so the table keeps more rows; the basis shows once the window is taller.
        val roomyNotes = 2 * LINE + 14
        val compact = (bottom.y - 6 - roomyNotes - y - LINE) / ROW < v.options.size
        val notesH = if (compact) LINE + 10 else roomyNotes
        val limit = bottom.y - 6 - notesH
        val rowsRoom = (limit - y - LINE) / ROW
        // If not all fit, keep one row for the "+N more" note.
        val fit = (if (rowsRoom >= v.options.size) v.options.size else rowsRoom - 1).coerceIn(1, v.options.size)
        val col = intArrayOf(0, 33, 51, 75, 86).map { x + 8 + it * (w - 16) / 100 }
        // The table panel hugs its rows; the notes sit in their own panel right under it.
        val tableH = 4 + LINE + fit * ROW + (if (fit < v.options.size) ROW else 0) + 2
        Style.panel(graphics, x, y - 4, w, tableH)
        graphics.text(font, "Piece", col[0], y, Style.MUTED)
        graphics.text(font, "Per sac.", col[1], y, Style.MUTED)
        graphics.text(font, "Low to high", col[2], y, Style.MUTED)
        graphics.text(font, "Fill", col[3], y, Style.MUTED)
        graphics.text(font, "Per hour", col[4], y, Style.MUTED)
        graphics.fill(x + 6, y + 9, x + w - 6, y + 10, Style.RULE)
        y += LINE
        v.options.take(fit).forEachIndexed { i, o ->
            if (i == 0 && o.profitExpected > 0) graphics.fill(x + 1, y - 1, x + w - 1, y + ROW - 1, Style.HIGHLIGHT)
            else if (i % 2 == 1) graphics.fill(x + 1, y - 1, x + w - 1, y + ROW - 1, Style.ROW_ALT)
            val color = if (o.profitExpected > 0) Style.TEXT else Style.BAD
            graphics.text(font, o.piece.itemName.replace(" Dragon", ""), col[0], y, color)
            graphics.text(font, Prices.coins(o.profitExpected), col[1], y, color)
            graphics.text(font, "${Prices.coins(o.profitLow)} to ${Prices.coins(o.profitHigh)}", col[2], y, Style.MUTED)
            graphics.text(font, if (!o.buyOrder) "Instant" else "● " + FILL_NAMES.getValue(o.fill), col[3], y, fillColor(o))
            graphics.text(font, if (o.profitExpected > 0) Prices.coins(o.coinsPerHour) else "-", col[4], y, color)
            y += ROW
        }
        if (fit < v.options.size) {
            graphics.text(font, "+${v.options.size - fit} more: lower the GUI scale to see all", col[0], y, Style.FAINT)
            y += ROW
        }
        y += if (compact) 6 else 8
        Style.panel(graphics, x, y - 4, w, notesH - (if (compact) 6 else 8))
        val basis = "Speed ${"%,.0f".format(v.speed.perHour)}/h (${if (v.speed.measured) "measured" else "assumed"}) · " +
            "order share ${(v.share.value * 100).toInt()}% (${if (v.share.fills >= 3) "from ${v.share.fills} fills" else "guess until 3 fills"})"
        if (!compact) {
            graphics.text(font, font.plainSubstrByWidth(basis, w - 16), x + 8, y, Style.FAINT)
            y += LINE
        }

        val coins = BuyOrderAdvisor.parseCoins(budgetText)
        val line = if (coins == null) "Type a budget below (e.g. 50m) to plan a batch."
        else {
            val s = Prices.profitSettings().copy(bonusChance = BonusChance.forMythicEndermite(Tracker.profile.mythicEndermiteLevel).expected)
            val withPrice = io.github.mcnecho.altartracker.core.PriceSource { id ->
                if (id == best.piece.set.fragmentId) io.github.mcnecho.altartracker.core.ItemPrice(best.price, best.price) else Prices.snapshot?.price(id)
            }
            val n = AltarMath.sacrificesFromBudget(coins, best.piece, s, withPrice)
            "Budget ${Prices.coins(coins, sign = false)} → about $n sacrifices → ${Prices.coins(n * best.profitExpected)} expected"
        }
        graphics.text(font, font.plainSubstrByWidth(line, w - 16), x + 8, y, if (coins == null) Style.MUTED else Style.TEXT)
    }

    private fun fillColor(o: BuyOrderAdvisor.Option) = when {
        !o.buyOrder -> Style.MUTED
        o.fill == BuyOrderAdvisor.Fill.FAST -> Style.GOOD
        o.fill == BuyOrderAdvisor.Fill.OK -> Style.WARN
        else -> Style.BAD
    }

    private fun minutes(m: Double) = if (m < 90) "${m.toInt().coerceAtLeast(1)} min" else "%.1f h".format(m / 60)

    private companion object {
        const val LINE = 12
        const val ROW = 10
        val FILL_NAMES = mapOf(BuyOrderAdvisor.Fill.FAST to "Fast", BuyOrderAdvisor.Fill.OK to "OK", BuyOrderAdvisor.Fill.SLOW to "Slow")
    }
}
