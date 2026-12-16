package io.github.mcnecho.altartracker.game

import io.github.mcnecho.altartracker.AltarTrackerMod.log
import io.github.mcnecho.altartracker.game.ui.AltarScreen
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.minecraft.network.chat.Component

/** `/altar`: a client-side command, so nothing is ever sent to Hypixel. */
object AltarCommand {
    fun register() {
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(
                ClientCommands.literal("altar")
                    .executes {
                        log.info("command", "/altar")
                        ScreenOpener.openNextTick { AltarScreen.forCommand() }
                        1
                    }
                    .then(
                        ClientCommands.literal("restart").executes { ctx ->
                            log.info("command", "/altar restart")
                            val had = Tracker.session.sacrifices.size
                            Tracker.restart()
                            ctx.source.sendFeedback(
                                Component.literal("Altar Tracker: started a new session. The old one ($had sacrifices) was moved to history."),
                            )
                            1
                        },
                    ),
            )
        }
    }
}
