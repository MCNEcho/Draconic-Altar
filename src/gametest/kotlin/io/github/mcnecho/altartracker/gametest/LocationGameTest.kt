package io.github.mcnecho.altartracker.gametest

import io.github.mcnecho.altartracker.game.PlayerContext
import io.github.mcnecho.altartracker.game.Tracker
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext
import net.hypixel.data.type.GameType
import net.hypixel.modapi.HypixelModAPI
import net.hypixel.modapi.packet.impl.clientbound.event.ClientboundLocationPacket

/**
 * Step 6 proof: real Mod API location packets go through the real Mod API dispatcher to our handler.
 * The player is teleported in and out of the altar coordinates.
 */
object LocationGameTest {
    private fun send(context: ClientGameTestContext, packet: ClientboundLocationPacket) {
        context.runOnClient<RuntimeException> { HypixelModAPI.getInstance().handle(packet) }
        context.waitTicks(3)
    }

    fun run(context: ClientGameTestContext, world: TestSingleplayerContext) {
        send(context, ClientboundLocationPacket("mini1A", GameType.SKYBLOCK, null, "hub", "Hub"))
        check(PlayerContext.location.onSkyBlock && !PlayerContext.location.inTheEnd) { "Hub not recognised: ${PlayerContext.location}" }

        send(context, ClientboundLocationPacket("mini2B", GameType.SKYBLOCK, null, "combat_3", "The End"))
        check(PlayerContext.location.inTheEnd) { "The End not recognised: ${PlayerContext.location}" }

        // Spectator mode so the player doesn't fall out of the box in the test world.
        world.server.runCommand("gamemode spectator @a")
        world.server.runCommand("tp @a -593.5 5 -275.5")
        context.waitTicks(15)
        check(PlayerContext.atAltar) {
            "Not at the altar after teleporting into the altar box; player at " +
                context.computeOnClient<String, RuntimeException> { PlayerContext.positionForLog() }
        }

        // "Show only at the altar": visible here...
        Tracker.updateSettings { it.copy(overlayOnlyAtAltar = true) }
        context.waitTicks(2)
        context.takeScreenshot("hud-only-at-altar-inside")

        world.server.runCommand("tp @a -650 5 -275")
        context.waitTicks(15)
        check(!PlayerContext.atAltar) { "Still at the altar after leaving it" }
        context.takeScreenshot("hud-only-at-altar-outside")

        // Leaving The End clears it even if the coordinates happen to match.
        world.server.runCommand("tp @a -593.5 5 -275.5")
        context.waitTicks(15)
        send(context, ClientboundLocationPacket("mini1A", GameType.SKYBLOCK, null, "hub", "Hub"))
        context.waitTicks(15)
        check(!PlayerContext.atAltar) { "Altar flag stayed on outside The End" }
        Tracker.updateSettings { it.copy(overlayOnlyAtAltar = false) }

        // The /profileid hint is a local message only (nothing is sent to the server).
        context.runOnClient<RuntimeException> { PlayerContext.onSacrificeWithoutProfile() }
        context.waitTicks(3)
        println("ALTAR-GAMETEST: step 6 location checks passed")
    }
}
