package io.github.mcnecho.altartracker.game

import io.github.mcnecho.altartracker.AltarTrackerMod.log
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.gui.screens.Screen

/**
 * Opens a screen at the end of the next client tick.
 *
 * A command runs while the chat box is still open, and the chat box closes itself right after,
 * which would close a screen opened directly from the command. Waiting one tick avoids that
 * (Skyblocker's `Scheduler.queueOpenScreen` does the same).
 */
object ScreenOpener {
    private var pending: (() -> Screen)? = null

    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { client ->
            val factory = pending ?: return@register
            pending = null
            val screen = factory()
            client.gui.setScreen(screen) // 26.2 moved screen handling from Minecraft to Gui
            log.debug("ui", "Opened ${screen.javaClass.simpleName}")
        }
    }

    fun openNextTick(factory: () -> Screen) {
        pending = factory
    }
}
