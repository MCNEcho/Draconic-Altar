package io.github.mcnecho.altartracker.core

/** Where the player is, from Hypixel's own location event. No Minecraft code. */
data class Location(
    val serverName: String? = null,
    /** Hypixel's server type, e.g. "SKYBLOCK". Null while not on Hypixel or before the first event. */
    val serverType: String? = null,
    /** SkyBlock island id, e.g. "hub" or "combat_3" (The End). */
    val mode: String? = null,
    /** Display name of the island, e.g. "The End". */
    val map: String? = null,
) {
    val onSkyBlock get() = serverType.equals("SKYBLOCK", ignoreCase = true)
    val inTheEnd get() = onSkyBlock && (mode == THE_END_MODE || map.equals("The End", ignoreCase = true))

    companion object {
        const val THE_END_MODE = "combat_3"
    }
}

/**
 * The Draconic Altar area. Box from SkyHanni's DraconicSacrificeTracker (-601, 4, -282 to -586, 15, -269),
 * widened by [MARGIN] blocks sideways so standing at the edge of the platform still counts. Player
 * positions are logged with each sacrifice, so the margin can be checked against real data.
 */
object AltarArea {
    const val MARGIN = 3.0
    private const val MIN_X = -601.0 - MARGIN
    private const val MAX_X = -586.0 + MARGIN
    private const val MIN_Y = 4.0
    private const val MAX_Y = 15.0
    private const val MIN_Z = -282.0 - MARGIN
    private const val MAX_Z = -269.0 + MARGIN

    fun contains(x: Double, y: Double, z: Double) = x in MIN_X..MAX_X && y in MIN_Y..MAX_Y && z in MIN_Z..MAX_Z
}
