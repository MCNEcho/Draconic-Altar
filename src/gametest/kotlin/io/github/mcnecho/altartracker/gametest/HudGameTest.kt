package io.github.mcnecho.altartracker.gametest

import io.github.mcnecho.altartracker.AltarTrackerMod
import io.github.mcnecho.altartracker.game.Tracker
import io.github.mcnecho.altartracker.game.ui.AltarScreen
import io.github.mcnecho.altartracker.game.ui.HudEditScreen
import io.github.mcnecho.altartracker.game.ui.TrackerPanel
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import org.lwjgl.glfw.GLFW
import kotlin.io.path.readText
import kotlin.math.abs

/** The tracker overlay, the settings screen and "Edit GUI position", driven like a player would. */
object HudGameTest {
    fun run(context: ClientGameTestContext, typeCommand: (String) -> Unit) {
        context.setScreen { null }
        context.waitTicks(5)
        check(Tracker.settings.overlayEnabled) { "Overlay should be on by default" }
        context.takeScreenshot("hud-default-position")

        // /altar -> Settings -> Edit GUI position
        typeCommand("altar")
        context.waitForScreen(AltarScreen::class.java)
        context.runOnClient<RuntimeException> { (it.gui.screen() as AltarScreen).selectTab(2) }
        context.waitTicks(2)
        context.clickScreenButton("altartracker.settings.edit_gui")
        context.waitForScreen(HudEditScreen::class.java)
        context.waitTicks(2)

        // Drag the panel with the real mouse: press on it, move 120 x 60 GUI pixels, release.
        val (scale, guiW, guiH) = context.computeOnClient<Triple<Double, Int, Int>, RuntimeException> {
            Triple(it.window.guiScale.toDouble(), it.window.guiScaledWidth, it.window.guiScaledHeight)
        }
        val font = context.computeOnClient<net.minecraft.client.gui.Font, RuntimeException> { it.font }
        val content = TrackerPanel.content(sampleIfEmpty = true)
        val (bw, bh) = TrackerPanel.scaledSize(font, content, Tracker.settings.overlayScale)
        val (x0, y0) = TrackerPanel.pixelPosition(guiW, guiH, bw, bh)
        context.input.setCursorPos((x0 + 10) * scale, (y0 + 5) * scale)
        context.waitTick()
        context.input.holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT)
        repeat(6) { context.input.moveCursor(20 * scale, 10 * scale); context.waitTick() }
        context.input.releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT)
        context.waitTicks(2)
        // One wheel notch up: 10% bigger.
        context.input.scroll(1.0)
        context.waitTicks(2)
        context.takeScreenshot("edit-gui-after-drag")
        context.clickScreenButton("gui.done")
        context.waitForScreen(AltarScreen::class.java)
        context.waitTicks(2)

        Tracker.awaitSaves()
        val s = Tracker.settings
        val movedX = s.overlayX * guiW - x0
        val movedY = s.overlayY * guiH - y0
        check(abs(s.overlayScale - 1.1) < 1e-9) { "Scroll did not resize the panel: ${s.overlayScale}" }
        check(abs(movedX - 120) <= 2 && abs(movedY - 60) <= 2) { "Drag moved the panel by ($movedX, $movedY), expected (120, 60)" }
        val saved = AltarTrackerMod.configDir.resolve("settings.json").readText()
        check("\"overlayX\": ${s.overlayX}" in saved) { "Position not saved to settings.json:\n$saved" }

        // Toggle the overlay off and on with the settings button.
        context.clickScreenButton("altartracker.settings.overlay")
        context.waitTicks(2)
        check(!Tracker.settings.overlayEnabled) { "Toggle did not turn the overlay off" }
        context.setScreen { null }
        context.waitTicks(3)
        context.takeScreenshot("hud-off")
        Tracker.updateSettings { it.copy(overlayEnabled = true) }

        // A different window size keeps the panel at the same share of the screen.
        context.input.resizeWindow(1280, 720)
        context.waitTicks(5)
        context.takeScreenshot("hud-after-resize")
        println("ALTAR-GAMETEST: HUD and Edit GUI checks passed (moved ${movedX.toInt()},${movedY.toInt()}; gui scale $scale)")
    }
}
