package io.github.mcnecho.altartracker.gametest

import io.github.mcnecho.altartracker.core.BonusDrop
import io.github.mcnecho.altartracker.game.Tracker
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext
import net.minecraft.network.chat.Component

/**
 * Step 4 proof, part 1. Real messages are sent by the integrated server, travel through the
 * network code and Fabric's message events exactly as Hypixel's would.
 */
object ChatHookGameTest {
    /** A realistic stream: your sacrifices mixed with another player's, a quote, stacking copies. */
    private val script = listOf(
        "§c§lSACRIFICE! §r§eYou turned §r§6Young Dragon Boots §r§einto §r§d22 Dragon Essence§r§e!",
        "SACRIFICE! [VIP] Superjaw turned Ender Cloak into 3 Dragon Essence!",
        "BONUS LOOT! They also received Summoning Eye from their sacrifice!",
        "§c§lBONUS LOOT! §r§eYou also received §r§817x §r§5Young Dragon Fragment §r§efrom your sacrifice!",
        "BONUS LOOT! You also received 17x Young Dragon Fragment from your sacrifice! (2)",
        "You already have a sacrifice in progress!",
        "SACRIFICE! You turned Young Dragon Boots into 24 Dragon Essence!",
        "Party > [MVP+] Someone: SACRIFICE! You turned Old Dragon Boots into 20 Dragon Essence!",
        "BONUS LOOT! You also received Ritual Residue from your sacrifice!",
        "SACRIFICE! You turned Young Dragon Boots into 21 Dragon Essence!",
    )

    fun run(context: ClientGameTestContext, world: TestSingleplayerContext) {
        Interference.register()

        // Round 1: no interference.
        runScript(context, world, "no interference")

        // Round 2: other mods block before us, block after us, and rewrite the text.
        Interference.enabled = true
        Interference.reset()
        runScript(context, world, "blocked and edited by other mods")
        check(Interference.blockedBefore > 0 && Interference.blockedAfter > 0) {
            "Control failed: the blocking listeners never ran (${Interference.blockedBefore}/${Interference.blockedAfter})"
        }
        check(Interference.reachedGameStage == 0) {
            "Control failed: blocked messages still reached the GAME stage (${Interference.reachedGameStage})"
        }
        Interference.enabled = false

        // Round 3: the same line as an action-bar message must not count.
        Tracker.reset()
        world.server.runOnServer<RuntimeException> { server ->
            server.playerList.players.forEach {
                it.sendSystemMessage(Component.literal("SACRIFICE! You turned Young Dragon Boots into 22 Dragon Essence!"), true)
            }
        }
        context.waitTicks(10)
        check(Tracker.session.sacrifices.isEmpty()) { "An action-bar message was counted" }
        println("ALTAR-GAMETEST: step 4 chat hook checks passed")
        runScript(context, world, "again, for the screenshot")
    }

    private fun runScript(context: ClientGameTestContext, world: TestSingleplayerContext, label: String) {
        Tracker.reset()
        for (line in script) {
            world.server.runOnServer<RuntimeException> { it.playerList.broadcastSystemMessage(Component.literal(line), false) }
            context.waitTicks(1)
        }
        context.waitTicks(10)
        val records = Tracker.session.sacrifices
        val summary = records.joinToString { "#${it.number} ${it.item} ${it.essence} ${it.bonuses}" }
        check(records.map { it.essence } == listOf(22, 24, 21)) { "[$label] wrong sacrifices: $summary" }
        check(records.all { it.item == "Young Dragon Boots" }) { "[$label] wrong items: $summary" }
        check(records[0].bonuses == listOf(BonusDrop("Young Dragon Fragment", 17))) { "[$label] wrong bonus on #1: $summary" }
        check(records[1].bonuses == listOf(BonusDrop("Ritual Residue", 1))) { "[$label] wrong bonus on #2: $summary" }
        check(records[2].bonuses.isEmpty()) { "[$label] #3 should have no bonus: $summary" }
        check(Tracker.session.unmatchedBonuses.isEmpty()) { "[$label] unexpected unmatched bonus" }
        println("ALTAR-GAMETEST: [$label] counted exactly: $summary")
    }
}
