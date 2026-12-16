package io.github.mcnecho.altartracker.game

import io.github.mcnecho.altartracker.AltarTrackerMod.log
import io.github.mcnecho.altartracker.core.AltarArea
import io.github.mcnecho.altartracker.core.Location
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.hypixel.modapi.HypixelModAPI
import net.hypixel.modapi.packet.impl.clientbound.event.ClientboundLocationPacket
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component

/**
 * Am I on SkyBlock, which island, am I at the altar, and is the profile known?
 *
 * Location comes from the official Hypixel Mod API event. This mod only subscribes to that event;
 * it never sends chat or commands (not even /profileid: it asks you to type it).
 */
object PlayerContext {
    @Volatile var location = Location() // read by the price thread
        private set
    var atAltar = false
        private set

    /**
     * Hypixel sends "Profile ID" a few seconds after each SkyBlock server join; in the author's first real
     * log it came 8 s after the last server switch. 30 s after the *latest* switch leaves a wide margin.
     */
    private const val PROFILE_HINT_DELAY_TICKS = 20 * 30
    private var ticksOnSkyBlockWithoutProfile = 0
    private var profileHintShown = false
    private var tickCounter = 0

    fun register() {
        val api = HypixelModAPI.getInstance()
        api.subscribeToEventPacket(ClientboundLocationPacket::class.java)
        api.createHandler(ClientboundLocationPacket::class.java) { packet ->
            // The Mod API may call this off the game thread; all our state lives on the game thread.
            Minecraft.getInstance().execute { onLocation(packet) }
        }
        ClientTickEvents.END_CLIENT_TICK.register { onTick(it) }
        ClientPlayConnectionEvents.DISCONNECT.register { _, client ->
            client.execute {
                log.info("location", "Disconnected")
                location = Location()
                setAtAltar(false)
            }
        }
    }

    internal fun onLocation(packet: ClientboundLocationPacket) {
        val next = Location(
            serverName = packet.serverName,
            serverType = packet.serverType.map { (it as? Enum<*>)?.name ?: it.name }.orElse(null),
            mode = packet.mode.orElse(null),
            map = packet.map.orElse(null),
        )
        log.info("location", "Hypixel location: $packet -> SkyBlock=${next.onSkyBlock}, The End=${next.inTheEnd}")
        // Every server switch restarts the wait: Hypixel sends the profile line after each join.
        if (next.onSkyBlock) ticksOnSkyBlockWithoutProfile = 0
        if (next.onSkyBlock && !location.onSkyBlock) profileHintShown = false
        location = next
        if (!next.inTheEnd) setAtAltar(false)
    }

    private fun onTick(client: Minecraft) {
        val player = client.player ?: return
        // Position checks only matter in The End, and twice a second is plenty for "am I at the altar".
        if (location.inTheEnd && ++tickCounter % 10 == 0) setAtAltar(AltarArea.contains(player.x, player.y, player.z))

        if (location.onSkyBlock && Tracker.profileId == null && !profileHintShown) {
            if (++ticksOnSkyBlockWithoutProfile >= PROFILE_HINT_DELAY_TICKS) showProfileHint("no Profile ID line 30 s after the last SkyBlock server join")
        }
    }

    /** Called when a sacrifice arrives with no profile known: ask once, right away. */
    fun onSacrificeWithoutProfile() {
        if (!profileHintShown) showProfileHint("sacrifice before the profile was known")
    }

    private fun showProfileHint(reason: String) {
        profileHintShown = true
        log.info("profile", "Asking the player to type /profileid ($reason)")
        Minecraft.getInstance().player?.sendSystemMessage(
            Component.translatable("altartracker.profile_hint").withStyle { it.withColor(0xFFAA00) },
        )
    }

    private fun setAtAltar(value: Boolean) {
        if (value == atAltar) return
        atAltar = value
        val p = Minecraft.getInstance().player
        log.info("location", (if (value) "Entered" else "Left") + " the altar area" + (p?.let { " at %.1f, %.1f, %.1f".format(it.x, it.y, it.z) } ?: ""))
    }

    /** "x, y, z" of the player, for the log. */
    fun positionForLog(): String =
        Minecraft.getInstance().player?.let { "%.1f, %.1f, %.1f".format(it.x, it.y, it.z) } ?: "unknown"
}
