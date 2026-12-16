package io.github.mcnecho.altartracker.gametest

import io.github.mcnecho.altartracker.data.SessionJournal
import io.github.mcnecho.altartracker.game.Tracker
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext
import net.minecraft.network.chat.Component
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readLines

/** Step 5 proof in the real game: held-before-profile, saving, continuing, restart to history. */
object StorageGameTest {
    private const val PROFILE_A = "aaaaaaaa-1111-2222-3333-444444444444"
    private const val PROFILE_B = "bbbbbbbb-1111-2222-3333-444444444444"

    fun run(context: ClientGameTestContext, world: TestSingleplayerContext, typeCommand: (String) -> Unit) {
        Tracker.reset()
        fun say(line: String) {
            world.server.runOnServer<RuntimeException> { it.playerList.broadcastSystemMessage(Component.literal(line), false) }
            context.waitTicks(1)
        }
        // One sacrifice before Hypixel's profile line: must be held, then saved to profile A.
        say("SACRIFICE! You turned Young Dragon Boots into 22 Dragon Essence!")
        say("§8Profile ID: $PROFILE_A")
        say("BONUS LOOT! You also received 17x Young Dragon Fragment from your sacrifice!")
        say("SACRIFICE! You turned Young Dragon Boots into 24 Dragon Essence!")
        context.waitTicks(5)
        Tracker.awaitSaves()

        val onDisk = SessionJournal.load(Tracker.currentFile(PROFILE_A).readLines()).session.sacrifices
        check(onDisk == Tracker.session.sacrifices && onDisk.size == 2) { "Saved file differs from memory: $onDisk vs ${Tracker.session.sacrifices}" }
        check(onDisk[0].bonuses.single().count == 17) { "Held sacrifice lost its bonus: $onDisk" }

        // Switch to another profile and back: A's session continues from disk.
        say("Profile ID: $PROFILE_B")
        context.waitTicks(3)
        check(Tracker.session.sacrifices.isEmpty()) { "Profile B should start empty" }
        say("Profile ID: $PROFILE_A")
        context.waitTicks(3)
        check(Tracker.session.sacrifices == onDisk) { "Profile A did not continue: ${Tracker.session.sacrifices}" }

        // /altar restart, typed like a player: the session moves to history and a new one starts.
        typeCommand("altar restart")
        context.waitTicks(5)
        Tracker.awaitSaves()
        check(Tracker.session.sacrifices.isEmpty()) { "Restart did not clear the session" }
        val history = Tracker.historyDir(PROFILE_A).listDirectoryEntries("*.jsonl")
        check(history.size == 1 && SessionJournal.load(history.single().readLines()).session.sacrifices == onDisk) { "History is wrong: $history" }
        check(Tracker.currentFile(PROFILE_A).exists()) { "No fresh session file after restart" }
        println("ALTAR-GAMETEST: step 5 storage checks passed")
    }
}
