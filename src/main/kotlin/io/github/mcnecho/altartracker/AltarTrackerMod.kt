package io.github.mcnecho.altartracker

import io.github.mcnecho.altartracker.game.AltarCommand
import io.github.mcnecho.altartracker.game.ChatHook
import io.github.mcnecho.altartracker.game.PlayerContext
import io.github.mcnecho.altartracker.game.Prices
import io.github.mcnecho.altartracker.game.ScreenOpener
import io.github.mcnecho.altartracker.game.Tracker
import io.github.mcnecho.altartracker.game.ui.AltarHud
import io.github.mcnecho.altartracker.log.ModLog
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.loader.api.FabricLoader

object AltarTrackerMod : ClientModInitializer {
    const val MOD_ID = "altartracker"

    /** `.minecraft/config/altartracker/`: settings, sessions and logs all live here. */
    val configDir = FabricLoader.getInstance().configDir.resolve(MOD_ID)

    val log = ModLog(configDir.resolve("logs"))

    /** Short path for on-screen text, e.g. `config/altartracker/logs/latest.log`. */
    val logFileForDisplay: String
        get() = runCatching { FabricLoader.getInstance().gameDir.relativize(log.file).toString().replace('\\', '/') }
            .getOrDefault(log.file.toString())

    override fun onInitializeClient() {
        log.start()
        logEnvironment()

        ScreenOpener.register()
        AltarCommand.register()
        ChatHook.register()
        AltarHud.register()
        try {
            PlayerContext.register()
        } catch (e: LinkageError) {
            // Only possible without the Hypixel Mod API mod, which fabric.mod.json requires; keeps dev runs alive.
            log.error("location", "Hypixel Mod API not available: location features are off", e)
        }

        Prices.service.start()

        ClientLifecycleEvents.CLIENT_STOPPING.register {
            log.info("lifecycle", "Client stopping")
            Prices.service.stop()
            Tracker.shutdown()
            log.stop()
        }
        log.info("lifecycle", "Altar Tracker initialised")
    }

    /** Everything we'd want to know about a player's setup when reading their log. */
    private fun logEnvironment() {
        val loader = FabricLoader.getInstance()
        fun version(id: String) = loader.getModContainer(id).map { it.metadata.version.friendlyString }.orElse("not installed")
        log.info("env", "Altar Tracker ${version(MOD_ID)} starting")
        log.info("env", "Minecraft ${version("minecraft")}, Fabric Loader ${version("fabricloader")}, " +
            "Fabric API ${version("fabric-api")}, Fabric Language Kotlin ${version("fabric-language-kotlin")}, " +
            "Hypixel Mod API ${version("hypixel-mod-api")}")
        log.info("env", "Java ${System.getProperty("java.version")} (${System.getProperty("java.vendor")}), " +
            "OS ${System.getProperty("os.name")} ${System.getProperty("os.version")}, " +
            "max memory ${Runtime.getRuntime().maxMemory() / (1024 * 1024)} MB, dev=${loader.isDevelopmentEnvironment}")
        log.info("env", "Config folder: ${configDir.toAbsolutePath()}")
        // The full mod list lets us spot conflicts (step 12) without asking for screenshots.
        val mods = loader.allMods
            .filter { it.containingMod.isEmpty } // top-level mods only, not bundled libraries
            .sortedBy { it.metadata.id }
            .joinToString(", ") { "${it.metadata.id} ${it.metadata.version.friendlyString}" }
        log.info("env", "Installed mods (${loader.allMods.count { it.containingMod.isEmpty }}): $mods")
    }
}
