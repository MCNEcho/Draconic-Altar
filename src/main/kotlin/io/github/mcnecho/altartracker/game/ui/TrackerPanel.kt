package io.github.mcnecho.altartracker.game.ui

import io.github.mcnecho.altartracker.core.BonusChance
import io.github.mcnecho.altartracker.core.DropTable
import io.github.mcnecho.altartracker.core.SessionStats
import io.github.mcnecho.altartracker.game.Prices
import io.github.mcnecho.altartracker.game.Tracker
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.roundToInt

/**
 * The tracker panel on the HUD: a title and a few rows read at a glance, laid out as a small table
 * (label left, number right-aligned, comparison faint) so the eye finds the numbers without reading.
 * A number above or below what the odds predict gets green ▲ or red ▼, never colour alone.
 *
 * Shared by the HUD and the position editor so both show the same box. Rows are rebuilt only when
 * the session, prices or settings change, never every frame.
 */
object TrackerPanel {
    const val PADDING = 4
    private const val ROW_GAP = 2
    private const val COL_GAP = 8

    data class Row(val label: String, val value: String, val color: Int, val note: String)
    data class Content(val title: String, val corner: String, val rows: List<Row>)

    private var cacheKey: List<Any?>? = null
    private var cache: Content? = null

    /** Shown in the editor before any sacrifice, so the box has its real size while you place it. */
    private val SAMPLE = Content(
        "Altar Tracker", "1h 10m",
        listOf(
            Row("Sacrifices", "161", Style.TEXT, "137/h"),
            Row("Bonus rate", "${Style.UP} 52.1%", Style.GOOD, "expected 49.5%"),
            Row("Dragon Horns", "2", Style.TEXT, "expected 1.9"),
            Row("Ritual Residue", "9", Style.TEXT, "expected 8.6"),
            Row("Summoning Eyes", "4", Style.TEXT, "expected 3.8"),
            Row("Profit", "${Style.UP} +4.12M", Style.GOOD, "expected +3.20M"),
        ),
    )

    fun content(sampleIfEmpty: Boolean = false): Content {
        val session = Tracker.session
        if (session.sacrifices.isEmpty()) {
            return if (sampleIfEmpty) SAMPLE else Content("Altar Tracker", "", listOf(Row("Sacrifices", "0", Style.MUTED, "waiting for your first")))
        }
        val snap = Prices.snapshot
        val key = listOf(
            System.identityHashCode(session), session.sacrifices.size, session.sacrifices.last().bonuses.size,
            Tracker.profile, System.identityHashCode(snap), snap?.isStale(), Tracker.settings.buyOrders, Tracker.settings.sellOffers,
            System.currentTimeMillis() / 60_000,
        )
        if (key != cacheKey || cache == null) {
            cache = build()
            cacheKey = key
        }
        return cache!!
    }

    /** Plain-text form of the rows, for the log and tests: "Profit: +1.2M (expected +0.9M)". */
    fun lines(sampleIfEmpty: Boolean = false): List<String> =
        content(sampleIfEmpty).rows.map { r -> "${r.label}: ${r.value.removePrefix("${Style.UP} ").removePrefix("${Style.DOWN} ")}" + (if (r.note.isEmpty()) "" else " (${r.note})") }

    private fun build(): Content {
        val records = Tracker.session.sacrifices
        val stats = SessionStats.of(records)
        val m = stats.activeMillis / 60_000
        val rows = mutableListOf(Row("Sacrifices", "%,d".format(records.size), Style.TEXT, stats.perHour?.let { "%,.0f/h".format(it) } ?: ""))

        val expected = if (stats.counted > 0) stats.expectedRate else BonusChance.forMythicEndermite(Tracker.profile.mythicEndermiteLevel).expected
        if (stats.counted > 0) {
            val (color, arrow) = Style.versus(stats.rate * 1000, expected * 1000)
            rows += Row("Bonus rate", arrowed(arrow, pct(stats.rate)), color, "expected ${pct(expected)}")
        } else {
            rows += Row("Bonus rate", "-", Style.MUTED, "no dragon armor yet")
        }

        // Rare drops (the author's request): count plus the expected count. No ▲▼ here: with a few in a
        // session, being under the average is normal and an arrow would read as a warning.
        for ((name, label) in RARE_DROPS) {
            val d = stats.drops.first { it.name == name }
            rows += Row(label, "%,d".format(d.actual), if (d.actual > 0) Style.TEXT else Style.MUTED, "expected ${expectedCount(d.expected)}")
        }

        val snap = Prices.snapshot
        val p = Prices.sessionProfit()
        rows += when {
            snap == null -> Row("Profit", "-", Style.MUTED, "waiting for Bazaar prices")
            p == null -> Row("Profit", "-", Style.MUTED, "a Bazaar price is missing")
            p.counted == 0 -> Row("Profit", "-", Style.MUTED, "no dragon armor yet")
            else -> {
                val (color, arrow) = Style.versus(p.actual, p.expected)
                Row("Profit", arrowed(arrow, Prices.coins(p.actual)), color, "expected ${Prices.coins(p.expected)}" + if (snap.isStale()) ", old prices" else "")
            }
        }
        return Content("Altar Tracker", if (m > 0) "${m / 60}h ${m % 60}m" else "", rows)
    }

    private val RARE_DROPS = listOf(
        DropTable.HORN_NAME to "Dragon Horns",
        DropTable.RESIDUE_NAME to "Ritual Residue",
        DropTable.EYE_NAME to "Summoning Eyes",
    )

    private fun expectedCount(v: Double) = if (v < 10) "%.1f".format(v) else "%,.0f".format(v)

    private fun arrowed(arrow: String, v: String) = if (arrow.isEmpty()) v else "$arrow $v"
    private fun pct(v: Double) = "${(v * 1000).roundToInt() / 10.0}%"

    // ---- geometry, in unscaled pixels; the HUD multiplies by the panel scale ----

    private fun labelWidth(font: Font, c: Content) = c.rows.maxOf { font.width(it.label) }
    private fun valueWidth(font: Font, c: Content) = c.rows.maxOf { font.width(it.value) }
    private fun noteWidth(font: Font, c: Content) = c.rows.maxOf { font.width(it.note) }

    fun width(font: Font, c: Content): Int {
        val table = labelWidth(font, c) + COL_GAP + valueWidth(font, c) + COL_GAP + noteWidth(font, c)
        val title = font.width(c.title) + (if (c.corner.isEmpty()) 0 else COL_GAP + font.width(c.corner))
        return maxOf(table, title) + 2 * PADDING + 2
    }

    fun height(font: Font, c: Content) = PADDING + font.lineHeight + 4 + c.rows.size * (font.lineHeight + ROW_GAP) - ROW_GAP + PADDING

    fun scaledSize(font: Font, c: Content, scale: Double) = (width(font, c) * scale).roundToInt() to (height(font, c) * scale).roundToInt()

    /** Draws at ([x], [y]) in screen pixels, scaled by [scale] from that corner. */
    fun draw(g: GuiGraphicsExtractor, font: Font, x: Int, y: Int, c: Content, scale: Double = 1.0) {
        val pose = g.pose()
        pose.pushMatrix()
        pose.translate(x.toFloat(), y.toFloat())
        pose.scale(scale.toFloat(), scale.toFloat())
        val w = width(font, c)
        val h = height(font, c)
        Style.panel(g, 0, 0, w, h, accent = Style.ACCENT)
        val left = PADDING + 2
        var ty = PADDING
        g.text(font, c.title, left, ty, Style.ACCENT, true)
        if (c.corner.isNotEmpty()) Style.rightText(g, font, c.corner, w - PADDING, ty, Style.FAINT)
        ty += font.lineHeight + 1
        g.fill(left, ty, w - PADDING, ty + 1, Style.RULE)
        ty += 3
        val valueRight = left + labelWidth(font, c) + COL_GAP + valueWidth(font, c)
        for (r in c.rows) {
            g.text(font, r.label, left, ty, Style.MUTED, true)
            Style.rightText(g, font, r.value, valueRight, ty, r.color, shadow = true)
            if (r.note.isNotEmpty()) g.text(font, r.note, valueRight + COL_GAP, ty, Style.FAINT, true)
            ty += font.lineHeight + ROW_GAP
        }
        pose.popMatrix()
    }

    /** Converts the saved share-of-screen position to pixels, keeping the whole box on screen. */
    fun pixelPosition(screenW: Int, screenH: Int, boxW: Int, boxH: Int): Pair<Int, Int> {
        val s = Tracker.settings
        val x = (s.overlayX * screenW).roundToInt().coerceIn(0, maxOf(0, screenW - boxW))
        val y = (s.overlayY * screenH).roundToInt().coerceIn(0, maxOf(0, screenH - boxH))
        return x to y
    }
}
