package io.github.mcnecho.altartracker.game.ui

import io.github.mcnecho.altartracker.AltarTrackerMod
import io.github.mcnecho.altartracker.game.PlayerContext
import io.github.mcnecho.altartracker.game.Tracker
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements
import net.minecraft.client.Minecraft
import net.minecraft.resources.Identifier

/**
 * Puts the tracker panel on the HUD. It is drawn just after chat, so chat never covers it, and it is
 * hidden with the rest of the HUD (F1) because it is a HUD layer. Nothing is computed per frame
 * beyond reading the cached rows.
 */
object AltarHud {
    private val ID: Identifier = Identifier.fromNamespaceAndPath(AltarTrackerMod.MOD_ID, "tracker")

    fun register() {
        HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT, ID) { graphics, _ ->
            val mc = Minecraft.getInstance()
            val settings = Tracker.settings
            if (!settings.overlayEnabled || (settings.overlayOnlyAtAltar && !PlayerContext.atAltar)) return@attachElementAfter
            if (mc.gui.screen() is HudEditScreen) return@attachElementAfter // the editor draws its own copy
            val font = mc.font
            val content = TrackerPanel.content()
            val (w, h) = TrackerPanel.scaledSize(font, content, settings.overlayScale)
            val (x, y) = TrackerPanel.pixelPosition(graphics.guiWidth(), graphics.guiHeight(), w, h)
            TrackerPanel.draw(graphics, font, x, y, content, settings.overlayScale)
        }
    }
}
