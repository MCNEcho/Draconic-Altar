package io.github.mcnecho.altartracker.gametest

import io.github.mcnecho.altartracker.AltarTrackerMod
import io.github.mcnecho.altartracker.game.ui.AltarScreen
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.gui.components.ChatComponent
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import kotlin.io.path.exists
import kotlin.io.path.readText

/**
 * Step 1 proof, run inside the real game:
 *  1. The mod loads (the test would not start otherwise) and its log file is written.
 *  2. Typing `/altar` in chat opens AltarScreen, and it is still open 2 seconds later.
 *  3. Control: a command that opens a screen *without* the one-tick delay loses it to the
 *     closing chat box. This shows the delay is needed, not just harmless.
 */
class AltarScreenGameTest : FabricClientGameTest {
    override fun runTest(context: ClientGameTestContext) {
        context.worldBuilder().create().use { world ->
            world.connection.waitForChunksRender()
            PricesGameTest.checkNothingBeforeSkyBlock()

            StorageGameTest.run(context, world) { typeCommand(context, it) }
            SessionScreenGameTest.firstRun(context, world) { typeCommand(context, it) }
            ChatHookGameTest.run(context, world)
            HudGameTest.run(context) { typeCommand(context, it) }
            LocationGameTest.run(context, world)
            PricesGameTest.run(context, world) { typeCommand(context, it) }
            SessionScreenGameTest.tabs(context) { typeCommand(context, it) }

            typeCommand(context, "altar")
            context.waitTicks(2)
            context.assertScreen(AltarScreen::class.java, "right after /altar")
            context.waitTicks(40)
            context.assertScreen(AltarScreen::class.java, "2 seconds after /altar")
            context.takeScreenshot("altar-screen")

            context.setScreen { null }
            context.waitTicks(2)

            typeCommand(context, "altartest_direct")
            context.waitTicks(5)
            val after = context.computeOnClient<Screen?, RuntimeException> { it.gui.screen() }
            check(after !is ControlCommand.DirectScreen) {
                "Control failed: a screen opened directly from a command stayed open, so the one-tick delay may be unnecessary"
            }

            val logFile = AltarTrackerMod.log.file
            check(logFile.exists()) { "Log file missing: $logFile" }
        }
        // Read the log only after the world closed, so everything has been flushed.
        context.waitTicks(20)
        val text = AltarTrackerMod.log.file.readText()
        for (expected in listOf("[env] Altar Tracker", "Installed mods", "[command] /altar", "Opened AltarScreen", "AltarScreen closed")) {
            check(expected in text) { "Log is missing \"$expected\". Log was:\n$text" }
        }
        println("ALTAR-GAMETEST: all step 1 checks passed")
    }

    private fun typeCommand(context: ClientGameTestContext, command: String) {
        context.runOnClient<RuntimeException> { it.gui.openChatScreen(ChatComponent.ChatMethod.COMMAND) }
        context.waitTicks(2)
        context.input.typeChars(command)
        context.input.pressKey(GLFW.GLFW_KEY_ENTER)
    }

    private fun ClientGameTestContext.assertScreen(type: Class<out Screen>, whenChecked: String) {
        val screen = computeOnClient<Screen?, RuntimeException> { it.gui.screen() }
        check(type.isInstance(screen)) { "Expected ${type.simpleName} $whenChecked, but the screen was ${screen?.javaClass?.name}" }
    }
}

/** Test-only command for the control case: opens a screen immediately, with no tick delay. */
object ControlCommand : ClientModInitializer {
    class DirectScreen : Screen(Component.literal("direct"))

    override fun onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(ClientCommands.literal("altartest_direct").executes { ctx ->
                ctx.source.client.gui.setScreen(DirectScreen())
                1
            })
        }
    }
}
