package io.github.mcnecho.altartracker.gametest

import io.github.mcnecho.altartracker.game.Prices
import io.github.mcnecho.altartracker.game.Tracker
import io.github.mcnecho.altartracker.game.ui.AltarScreen
import io.github.mcnecho.altartracker.game.ui.TrackerPanel
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext
import net.hypixel.data.type.GameType
import net.hypixel.modapi.HypixelModAPI
import net.hypixel.modapi.packet.impl.clientbound.event.ClientboundLocationPacket
import net.minecraft.network.chat.Component

/** Step 7 proof: live prices from api.hypixel.net, only once on SkyBlock, and profit on the panel. */
object PricesGameTest {
    /** Call before anything says "SkyBlock": nothing may have been downloaded yet. */
    fun checkNothingBeforeSkyBlock() {
        check(Prices.snapshot == null) { "Prices were downloaded before joining SkyBlock" }
    }

    fun run(context: ClientGameTestContext, world: TestSingleplayerContext, typeCommand: (String) -> Unit) {
        context.runOnClient<RuntimeException> {
            HypixelModAPI.getInstance().handle(ClientboundLocationPacket("mini20AV", GameType.SKYBLOCK, null, "combat_3", "The End"))
        }
        context.waitFor({ Prices.snapshot != null }, 20 * 60)
        val snap = Prices.snapshot!!
        check(snap.products.size == 12) { "Expected 12 products, got ${snap.products.keys}" }
        check(listOf("ESSENCE_DRAGON", "SUMMONING_EYE", "YOUNG_FRAGMENT").all { snap.price(it) != null }) { "Missing live prices" }

        // A short real-looking session, then the panel must show a profit line.
        Tracker.reset()
        for (line in listOf(
            "SACRIFICE! You turned Young Dragon Boots into 24 Dragon Essence!",
            "BONUS LOOT! You also received 17x Young Dragon Fragment from your sacrifice!",
            "SACRIFICE! You turned Young Dragon Boots into 22 Dragon Essence!",
            "BONUS LOOT! You also received Dragon Horn from your sacrifice!",
        )) {
            world.server.runOnServer<RuntimeException> { it.playerList.broadcastSystemMessage(Component.literal(line), false) }
            context.waitTicks(1)
        }
        context.waitTicks(5)
        val lines = TrackerPanel.lines()
        check(lines.last().startsWith("Profit: ") && "expected" in lines.last()) { "No profit on the panel: $lines" }
        check("Dragon Horns: 1 (expected 0.0)" in lines && lines.any { it.startsWith("Ritual Residue: 0 (expected ") } && lines.any { it.startsWith("Summoning Eyes: 0") }) { "Rare drops missing: $lines" }
        println("ALTAR-GAMETEST: rare drops on the panel: $lines")
        context.setScreen { null }
        context.waitTicks(3)
        context.takeScreenshot("hud-with-profit")
        typeCommand("altar")
        context.waitForScreen(AltarScreen::class.java)
        context.waitTicks(3)
        context.takeScreenshot("altar-screen-with-prices")
        // Step 10: Hypixel's real Bazaar lines go through the real chat hook into the order tracker.
        for (line in listOf(
            "§6[Bazaar] §r§7Buy Order Setup! §r§a3,000§r§7x §r§fYoung Dragon Fragment §r§7for §r§619,575,600 coins§r§7.",
            "[Bazaar] Claimed 235x Young Dragon Fragment worth 1,533,422 coins bought for 6,525.2 each!",
        )) {
            world.server.runOnServer<RuntimeException> { it.playerList.broadcastSystemMessage(Component.literal(line), false) }
            context.waitTicks(1)
        }
        context.waitTicks(3)
        Tracker.awaitSaves()
        val orders = io.github.mcnecho.altartracker.AltarTrackerMod.configDir.resolve("orders.jsonl").toFile().readLines()
        check(orders.takeLast(2).map { it.substringAfter("\"t\":\"").substringBefore("\"") } == listOf("order", "claimed")) { "orders.jsonl: $orders" }
        val logText = io.github.mcnecho.altartracker.AltarTrackerMod.log.file.toFile().readText()
        check("235 of 3000 filled" in logText) { "Claim not measured in the log" }

        context.setScreen { null }
        println("ALTAR-GAMETEST: step 7 prices checks passed: ${lines.last()}")
    }
}
