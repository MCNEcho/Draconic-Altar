package io.github.mcnecho.altartracker.gametest

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.event.Event
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier

/**
 * Pretends to be other mods that hide or rewrite altar messages, registered both before and after
 * Altar Tracker's listener. Only active while [enabled]. Test-only.
 */
object Interference {
    var enabled = false
    var blockedBefore = 0
    var blockedAfter = 0
    var editedCount = 0
    /** Altar lines that reached the GAME stage. When blocking works, this stays 0. */
    var reachedGameStage = 0

    private val before = Identifier.fromNamespaceAndPath("altartracker-gametest", "before")
    private val after = Identifier.fromNamespaceAndPath("altartracker-gametest", "after")

    private fun isAltar(text: String) = "SACRIFICE!" in text || "BONUS LOOT!" in text

    fun register() {
        ClientReceiveMessageEvents.ALLOW_GAME.addPhaseOrdering(before, Event.DEFAULT_PHASE)
        ClientReceiveMessageEvents.ALLOW_GAME.addPhaseOrdering(Event.DEFAULT_PHASE, after)
        ClientReceiveMessageEvents.ALLOW_GAME.register(before) { message, _ ->
            if (enabled && isAltar(message.string)) { blockedBefore++; false } else true
        }
        ClientReceiveMessageEvents.ALLOW_GAME.register(after) { message, _ ->
            if (enabled && isAltar(message.string)) { blockedAfter++; false } else true
        }
        ClientReceiveMessageEvents.MODIFY_GAME.register { message, _ ->
            if (enabled && isAltar(message.string)) {
                editedCount++
                Component.literal(message.string.replace("You turned", "Someone turned").replace("Essence", "Stuff") + " (2)")
            } else message
        }
        ClientReceiveMessageEvents.GAME.register { message, _ ->
            if (enabled && isAltar(message.string)) reachedGameStage++
        }
    }

    fun reset() { blockedBefore = 0; blockedAfter = 0; editedCount = 0; reachedGameStage = 0 }
}
