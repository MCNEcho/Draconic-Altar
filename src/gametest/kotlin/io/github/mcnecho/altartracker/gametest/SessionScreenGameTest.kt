package io.github.mcnecho.altartracker.gametest

import io.github.mcnecho.altartracker.data.SessionJournal
import io.github.mcnecho.altartracker.game.Tracker
import io.github.mcnecho.altartracker.game.ui.AltarScreen
import io.github.mcnecho.altartracker.game.ui.IntSlider
import io.github.mcnecho.altartracker.game.ui.SessionTab
import io.github.mcnecho.altartracker.game.ui.SetupScreen
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext
import org.lwjgl.glfw.GLFW
import kotlin.io.path.readLines
import kotlin.io.path.readText

/** Step 9 proof: first-run setup, the Session tab's numbers, drops, Restart's confirm dialog, the Settings tab. */
object SessionScreenGameTest {
    /** Run on a profile that has never been set up, with a couple of sacrifices already in its session. */
    fun firstRun(context: ClientGameTestContext, world: TestSingleplayerContext, typeCommand: (String) -> Unit) {
        val id = checkNotNull(Tracker.profileId) { "needs a known profile" }
        check(!Tracker.profile.setupDone) { "profile already set up" }
        // Two sacrifices made before the setup: they must take the level given in it.
        for (line in listOf("SACRIFICE! You turned Young Dragon Boots into 22 Dragon Essence!", "SACRIFICE! You turned Old Dragon Boots into 24 Dragon Essence!")) {
            world.server.runOnServer<RuntimeException> { it.playerList.broadcastSystemMessage(Component.literal(line), false) }
            context.waitTicks(1)
        }
        context.waitTicks(3)
        val before = Tracker.session.sacrifices.size
        check(before == 2 && Tracker.session.sacrifices.all { it.mythicLevel == null }) { "Setup precondition: ${Tracker.session.sacrifices}" }
        typeCommand("altar")
        context.waitForScreen(SetupScreen::class.java)
        context.waitTicks(2)
        // Click the slider with the real mouse where level 7 sits (the handle is 8 px wide, so values span width - 8).
        val (scale, target) = context.computeOnClient<Pair<Double, Pair<Double, Double>>, RuntimeException> { mc ->
            val slider = (mc.gui.screen() as SetupScreen).children().filterIsInstance<IntSlider>().single()
            mc.window.guiScale.toDouble() to ((slider.x + 4 + 0.07 * (slider.width - 8)) to (slider.y + slider.height / 2.0))
        }
        context.input.setCursorPos(target.first * scale, target.second * scale)
        context.waitTick()
        context.input.pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT)
        context.waitTicks(2)
        context.takeScreenshot("setup-card")
        context.clickScreenButton("altartracker.setup.start")
        context.waitForScreen(AltarScreen::class.java)
        Tracker.awaitSaves()

        check(Tracker.profile.setupDone && Tracker.profile.mythicEndermiteLevel == 7) { "Setup not applied: ${Tracker.profile}" }
        val saved = io.github.mcnecho.altartracker.AltarTrackerMod.configDir.resolve("profiles/$id.json").readText()
        check("\"setupDone\": true" in saved && "\"mythicEndermiteLevel\": 7" in saved) { "Profile file wrong:\n$saved" }
        check(Tracker.session.sacrifices.take(before).all { it.mythicLevel == 7 }) { "Earlier sacrifices not given the level: ${Tracker.session.sacrifices}" }
        val reloaded = SessionJournal.load(Tracker.currentFile(id).readLines()).session.sacrifices
        check(reloaded == Tracker.session.sacrifices) { "Reload disagrees after setup: $reloaded vs ${Tracker.session.sacrifices}" }
        context.takeScreenshot("session-tab-after-setup")

        // Second /altar goes straight to the tabs.
        context.setScreen { null }
        context.waitTicks(2)
        typeCommand("altar")
        context.waitForScreen(AltarScreen::class.java)
        context.setScreen { null }
        println("ALTAR-GAMETEST: step 9 first-run setup passed ($before earlier sacrifices given level 7)")
    }

    /** Run with live prices and a few sacrifices in the session. */
    fun tabs(context: ClientGameTestContext, typeCommand: (String) -> Unit) {
        typeCommand("altar")
        context.waitForScreen(AltarScreen::class.java)
        context.waitTicks(3)
        val view = context.computeOnClient<SessionTab.View, RuntimeException> { (it.gui.screen() as AltarScreen).sessionTab!!.view() }
        val labels = view.cards.map { it.label }
        check(view.cards.size == 4) { "Expected 4 headline numbers, got $labels" }
        check(view.cards[0].value.removePrefix("▲ ").removePrefix("▼ ").let { it.startsWith("+") || it.startsWith("-") }) { "No profit number: ${view.cards[0]}" }
        check("land in" in view.cards[0].detail2) { "Profit has no range: ${view.cards[0]}" }
        check(view.cards[1].value == "${Tracker.session.sacrifices.size}") { "Sacrifice count wrong: ${view.cards[1]}" }
        check(view.banner.startsWith("Session from today")) { "Banner: ${view.banner}" }
        context.takeScreenshot("session-tab")

        context.clickScreenButton("altartracker.session.show_drops")
        context.waitTicks(2)
        context.takeScreenshot("session-drops")
        context.clickScreenButton("altartracker.session.hide_drops")

        // Restart asks first; Cancel keeps everything.
        val n = Tracker.session.sacrifices.size
        context.clickScreenButton("altartracker.session.restart")
        context.waitForScreen(ConfirmScreen::class.java)
        context.takeScreenshot("restart-confirm")
        context.clickScreenButton("gui.cancel")
        context.waitForScreen(AltarScreen::class.java)
        check(Tracker.session.sacrifices.size == n && n > 0) { "Cancel lost the session" }

        // Plan tab: a ranked list from live prices, Copy price puts the pick's price on the clipboard.
        context.runOnClient<RuntimeException> { (it.gui.screen() as AltarScreen).selectTab(1) }
        context.waitTicks(2)
        val plan = context.computeOnClient<io.github.mcnecho.altartracker.game.ui.PlanTab.View, RuntimeException> { (it.gui.screen() as AltarScreen).planTab!!.view() }
        check(plan.options.size == 8) { "Expected 8 fragment types, got ${plan.options.map { it.piece.itemName }}" }
        check(plan.options == plan.options.sortedWith(io.github.mcnecho.altartracker.core.BuyOrderAdvisor.BEST_FIRST)) { "Not ranked best first" }
        context.input.typeChars("") // focus stays put; type a budget into the box like a player
        context.runOnClient<RuntimeException> { mc ->
            val box = (mc.gui.screen() as AltarScreen).children().filterIsInstance<net.minecraft.client.gui.components.EditBox>().single()
            mc.gui.screen()!!.setFocused(box); box.setFocused(true)
        }
        context.input.typeChars("50m")
        context.waitTicks(2)
        context.clickScreenButton("altartracker.plan.copy")
        context.waitTicks(2)
        val clip = context.computeOnClient<String, RuntimeException> { it.keyboardHandler.clipboard }
        check(clip == "%.1f".format(plan.options[0].price)) { "Clipboard has \"$clip\", expected the pick's price ${plan.options[0].price}" }
        context.takeScreenshot("plan-tab")
        // Flip both toggles on the Plan tab: the numbers change at once, then flip back.
        fun top() = context.computeOnClient<io.github.mcnecho.altartracker.core.BuyOrderAdvisor.Option, RuntimeException> {
            (it.gui.screen() as AltarScreen).planTab!!.view().options.first { o -> o.piece.set == plan.options[0].piece.set }
        }
        val before = top()
        context.clickScreenButton("altartracker.settings.sell_style")
        context.waitTicks(2)
        check(Tracker.settings.sellOffers) { "Sell toggle did nothing" }
        val sellOffers = top()
        check(sellOffers.profitExpected > before.profitExpected) { "Sell offers should value drops higher: ${before.profitExpected} -> ${sellOffers.profitExpected}" }
        context.takeScreenshot("plan-tab-sell-offers")
        context.clickScreenButton("altartracker.settings.buy_style")
        context.waitTicks(2)
        val insta = top()
        check(!Tracker.settings.buyOrders && !insta.buyOrder && insta.price >= before.price) { "Instant-buy toggle: $insta" }
        context.clickScreenButton("altartracker.settings.buy_style")
        context.clickScreenButton("altartracker.settings.sell_style")
        context.waitTicks(2)
        check(Tracker.settings.buyOrders && !Tracker.settings.sellOffers)
        println("ALTAR-GAMETEST: toggles: ${before.piece.itemName} ${before.profitExpected.toLong()} -> sell offers ${sellOffers.profitExpected.toLong()} -> + instant-buy ${insta.profitExpected.toLong()}")
        println("ALTAR-GAMETEST: step 10 plan: " + plan.options.joinToString(" | ") { "${it.piece.itemName} ${"%.1f".format(it.price)} ${it.fill} ${it.coinsPerHour.toLong()}/h" })

        context.runOnClient<RuntimeException> { (it.gui.screen() as AltarScreen).selectTab(2) }
        context.waitTicks(2)
        context.takeScreenshot("settings-tab")
        val screen = context.computeOnClient<Screen?, RuntimeException> { it.gui.screen() }
        check(screen is AltarScreen) { "Settings tab left the screen: $screen" }
        // The same three tabs at the author's size (854x457 GUI pixels: 1708x914 at GUI scale 2).
        context.input.resizeWindow(1708, 914)
        context.runOnClient<RuntimeException> { it.options.guiScale().set(2); it.resizeGui() }
        context.waitTicks(5)
        for ((i, name) in listOf("session", "plan", "settings").withIndex()) {
            context.runOnClient<RuntimeException> { (it.gui.screen() as AltarScreen).selectTab(i) }
            context.waitTicks(3)
            context.takeScreenshot("large-$name")
        }
        context.setScreen { null }
        context.waitTicks(3)
        context.takeScreenshot("large-hud")
        context.runOnClient<RuntimeException> { it.options.guiScale().set(0); it.resizeGui() }
        context.input.resizeWindow(1280, 720)
        context.waitTicks(3)
        println("ALTAR-GAMETEST: step 9 tabs passed: ${view.cards.joinToString(" | ") { "${it.label}: ${it.value} (${it.detail})" }}")
    }
}
