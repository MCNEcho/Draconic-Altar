package io.github.mcnecho.altartracker.game.ui

import io.github.mcnecho.altartracker.AltarTrackerMod.log
import io.github.mcnecho.altartracker.data.Settings
import io.github.mcnecho.altartracker.game.Tracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * "Edit GUI position": drag the tracker, nudge it with the arrow keys, and resize it with the mouse
 * wheel. While dragging it snaps to the screen edges and centre lines (shown as guides) so it is easy
 * to line up; hold Alt to place it freely. Position and size are saved when the screen closes,
 * the position as a share of the screen so it stays put when the window or GUI scale changes.
 */
class HudEditScreen(private val parent: Screen?) : Screen(Component.translatable("altartracker.edit.title")) {
    private var boxX = 0
    private var boxY = 0
    private var scale = Tracker.settings.overlayScale
    private var dragOffset: Pair<Double, Double>? = null
    private var guideX: Int? = null
    private var guideY: Int? = null
    private val content get() = TrackerPanel.content(sampleIfEmpty = true)
    private val boxW get() = TrackerPanel.scaledSize(font, content, scale).first
    private val boxH get() = TrackerPanel.scaledSize(font, content, scale).second

    override fun init() {
        val (x, y) = TrackerPanel.pixelPosition(width, height, boxW, boxH)
        boxX = x; boxY = y
        addRenderableWidget(
            Button.builder(Component.translatable("altartracker.edit.reset")) {
                scale = 1.0
                place((Settings.DEFAULT_OVERLAY_X * width).toInt(), (Settings.DEFAULT_OVERLAY_Y * height).toInt(), snap = false)
            }.bounds(width / 2 - 102, height - 28, 100, 20).build(),
        )
        addRenderableWidget(Button.builder(Component.translatable("gui.done")) { onClose() }.bounds(width / 2 + 2, height - 28, 100, 20).build())
    }

    private fun place(x: Int, y: Int, snap: Boolean) {
        var nx = x.coerceIn(0, maxOf(0, width - boxW))
        var ny = y.coerceIn(0, maxOf(0, height - boxH))
        guideX = null; guideY = null
        if (snap) {
            // Left edge, centre, right edge of the box against the screen's edges and centre.
            for ((target, offset) in listOf(0 to 0, width / 2 to boxW / 2, width to boxW)) {
                if (abs(nx + offset - target) <= SNAP) { nx = target - offset; guideX = target; break }
            }
            for ((target, offset) in listOf(0 to 0, height / 2 to boxH / 2, height to boxH)) {
                if (abs(ny + offset - target) <= SNAP) { ny = target - offset; guideY = target; break }
            }
        }
        boxX = nx.coerceIn(0, maxOf(0, width - boxW))
        boxY = ny.coerceIn(0, maxOf(0, height - boxH))
    }

    private fun isOverBox(mx: Double, my: Double) = mx >= boxX && mx < boxX + boxW && my >= boxY && my < boxY + boxH

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (super.mouseClicked(event, doubleClick)) return true // buttons first
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT && isOverBox(event.x(), event.y())) {
            dragOffset = (event.x() - boxX) to (event.y() - boxY)
            return true
        }
        return false
    }

    override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        val offset = dragOffset ?: return super.mouseDragged(event, dx, dy)
        val alt = GLFW.glfwGetKey(Minecraft.getInstance().window.handle(), GLFW.GLFW_KEY_LEFT_ALT) == GLFW.GLFW_PRESS
        place((event.x() - offset.first).toInt(), (event.y() - offset.second).toInt(), snap = !alt)
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (dragOffset != null) { dragOffset = null; guideX = null; guideY = null; return true }
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY == 0.0) return false
        // Resize around the box's top-left corner, in 10% steps.
        scale = ((scale + 0.1 * scrollY.coerceIn(-1.0, 1.0)) * 10).roundToInt() / 10.0
        scale = scale.coerceIn(Settings.MIN_SCALE, Settings.MAX_SCALE)
        place(boxX, boxY, snap = false)
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val step = if (event.hasShiftDown()) 10 else 1
        when (event.key()) {
            GLFW.GLFW_KEY_LEFT -> place(boxX - step, boxY, snap = false)
            GLFW.GLFW_KEY_RIGHT -> place(boxX + step, boxY, snap = false)
            GLFW.GLFW_KEY_UP -> place(boxX, boxY - step, snap = false)
            GLFW.GLFW_KEY_DOWN -> place(boxX, boxY + step, snap = false)
            GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD -> mouseScrolled(0.0, 0.0, 0.0, 1.0)
            GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT -> mouseScrolled(0.0, 0.0, 0.0, -1.0)
            else -> return super.keyPressed(event)
        }
        return true
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, delta)
        // Faint centre lines always, a bright guide on the line it snapped to.
        graphics.fill(width / 2, 0, width / 2 + 1, height, 0x18FFFFFF)
        graphics.fill(0, height / 2, width, height / 2 + 1, 0x18FFFFFF)
        guideX?.let { gx -> graphics.fill(gx.coerceAtMost(width - 1), 0, gx.coerceAtMost(width - 1) + 1, height, Style.WARN) }
        guideY?.let { gy -> graphics.fill(0, gy.coerceAtMost(height - 1), width, gy.coerceAtMost(height - 1) + 1, Style.WARN) }

        // Instructions in a panel at the top centre, out of the way of the hotbar and chat.
        val hint1 = Component.translatable("altartracker.edit.hint").string
        val hint2 = Component.translatable("altartracker.edit.hint2").string
        val hw = maxOf(font.width(hint1), font.width(hint2)) + 12
        Style.panel(graphics, width / 2 - hw / 2, 6, hw, 28)
        graphics.centeredText(font, hint1, width / 2, 10, Style.TEXT)
        graphics.centeredText(font, hint2, width / 2, 22, Style.MUTED)

        TrackerPanel.draw(graphics, font, boxX, boxY, content, scale)
        val hot = dragOffset != null || isOverBox(mouseX.toDouble(), mouseY.toDouble())
        graphics.outline(boxX - 1, boxY - 1, boxW + 2, boxH + 2, if (hot) Style.WARN else Style.FAINT)
        val info = "x ${boxX}, y ${boxY}, size ${(scale * 100).roundToInt()}%"
        val below = if (boxY + boxH + 12 < height - 32) boxY + boxH + 3 else boxY - 11
        graphics.text(font, info, boxX, below, Style.MUTED, true)
    }

    // Blur would hide the game behind the panel, which is exactly what you are lining it up against.
    override fun isPauseScreen() = false

    override fun removed() {
        Tracker.updateSettings { it.copy(overlayX = boxX.toDouble() / width, overlayY = boxY.toDouble() / height, overlayScale = scale) }
        log.info("ui", "Tracker moved to ($boxX, $boxY) at ${(scale * 100).roundToInt()}% on a ${width}x$height screen")
        super.removed()
    }

    override fun onClose() {
        Minecraft.getInstance().gui.setScreen(parent)
    }

    private companion object {
        const val SNAP = 4
    }
}
