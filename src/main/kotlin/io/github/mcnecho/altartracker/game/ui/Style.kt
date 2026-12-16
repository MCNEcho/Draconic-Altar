package io.github.mcnecho.altartracker.game.ui

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * One palette and a few drawing helpers shared by every screen and the HUD, so the mod looks like one
 * thing. Colours follow Minecraft's own chat colours (gold, green, red, gray) so they feel native, and
 * no meaning is carried by colour alone: gains and losses always carry a sign and an arrow too.
 */
object Style {
    const val TEXT = 0xFFFFFFFF.toInt()
    const val MUTED = 0xFFB0B0B0.toInt()
    const val FAINT = 0xFF808080.toInt()
    const val ACCENT = 0xFFFFAA00.toInt()   // Minecraft gold: titles, the recommended pick
    const val GOOD = 0xFF55FF55.toInt()
    const val BAD = 0xFFFF5555.toInt()
    const val WARN = 0xFFFFFF55.toInt()

    const val PANEL = 0xE0101014.toInt()
    const val PANEL_BORDER = 0x40FFFFFF
    const val ROW_ALT = 0x14FFFFFF
    const val HIGHLIGHT = 0x30FFAA00
    const val RULE = 0x30FFFFFF

    const val UP = "▲"
    const val DOWN = "▼"

    /** A dark rounded-feel box with a hairline border: the one container style used everywhere. */
    fun panel(g: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, accent: Int? = null) {
        g.fill(x, y, x + w, y + h, PANEL)
        g.outline(x, y, w, h, PANEL_BORDER)
        if (accent != null) g.fill(x, y, x + 2, y + h, accent)
    }

    /** Small gray section title with a rule under it, like the headings in vanilla's options lists. */
    fun section(g: GuiGraphicsExtractor, font: Font, title: String, x: Int, y: Int, w: Int) {
        g.text(font, title, x, y, ACCENT, true)
        g.fill(x, y + font.lineHeight + 1, x + w, y + font.lineHeight + 2, RULE)
    }

    /** Text at [scale] (2 = crisp double size; Minecraft's font only looks clean at whole numbers). */
    fun bigText(g: GuiGraphicsExtractor, font: Font, text: String, x: Int, y: Int, color: Int, scale: Float = 2f) {
        val pose = g.pose()
        pose.pushMatrix()
        pose.translate(x.toFloat(), y.toFloat())
        pose.scale(scale, scale)
        g.text(font, text, 0, 0, color, true)
        pose.popMatrix()
    }

    fun rightText(g: GuiGraphicsExtractor, font: Font, text: String, right: Int, y: Int, color: Int, shadow: Boolean = false) =
        g.text(font, text, right - font.width(text), y, color, shadow)

    /** Colour and arrow for an actual value against what was expected (within 1% counts as on target). */
    fun versus(actual: Double, expected: Double): Pair<Int, String> {
        val tolerance = maxOf(1.0, kotlin.math.abs(expected) * 0.01)
        return when {
            actual > expected + tolerance -> GOOD to UP
            actual < expected - tolerance -> BAD to DOWN
            else -> TEXT to ""
        }
    }
}
