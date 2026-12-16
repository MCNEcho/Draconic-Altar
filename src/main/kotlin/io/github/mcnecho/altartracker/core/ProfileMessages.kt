package io.github.mcnecho.altartracker.core

/**
 * Hypixel's "Profile ID: <uuid>" chat line, sent when you join a SkyBlock server. The mod never
 * sends /profileid itself; if the line never arrives it will ask you to type it (step 6).
 */
object ProfileMessages {
    private val profileId = Regex("""Profile ID: ([0-9a-fA-F]{8}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{12})""")

    fun profileId(raw: String): String? =
        profileId.matchEntire(AltarMessages.stripColor(raw).trim())?.groupValues?.get(1)?.lowercase()
}
