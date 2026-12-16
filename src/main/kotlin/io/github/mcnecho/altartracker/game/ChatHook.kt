package io.github.mcnecho.altartracker.game

import io.github.mcnecho.altartracker.AltarTrackerMod.log
import io.github.mcnecho.altartracker.core.AltarMessages
import io.github.mcnecho.altartracker.core.BazaarMessages
import io.github.mcnecho.altartracker.core.ParsedMessage
import io.github.mcnecho.altartracker.core.ProfileMessages
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents

/**
 * Reads server messages at Fabric's first stage, ALLOW_GAME, which sees the server's original text
 * before any mod edits, hides or stacks it, and which Fabric calls for every listener even when
 * another mod blocks the message. Always returns true: this mod never hides a message.
 */
object ChatHook {
    fun register() {
        ClientReceiveMessageEvents.ALLOW_GAME.register { message, overlay ->
            if (!overlay) { // action-bar text fires this event too; skip it
                try {
                    handle(message.string)
                } catch (e: Exception) {
                    log.error("chat", "Failed to handle message: ${message.string}", e)
                }
            }
            true
        }
    }

    internal fun handle(text: String) {
        ProfileMessages.profileId(text)?.let { Tracker.onProfile(it); return }
        BazaarMessages.parse(text)?.let { Advice.onBazaar(it); return }
        if (BazaarMessages.isUnknownFragmentLine(text)) log.info("orders", "Bazaar line about dragon fragments, wording not known: \"${AltarMessages.stripColor(text)}\"")
        when (val parsed = AltarMessages.parse(text)) {
            is ParsedMessage.Own -> Tracker.onEvent(parsed.event)
            is ParsedMessage.StackedCopy -> log.info("chat", "Ignored stacked copy from another mod: \"${parsed.text}\"")
            is ParsedMessage.OtherAltarLine -> log.debug("chat", "Altar line, not yours: \"${parsed.text}\"")
            ParsedMessage.Unrelated -> Unit // never log ordinary chat
        }
    }
}
