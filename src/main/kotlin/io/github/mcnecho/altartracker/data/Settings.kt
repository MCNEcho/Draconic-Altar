package io.github.mcnecho.altartracker.data

import kotlinx.serialization.Serializable

/**
 * Settings that belong to the player whatever profile they're on. Every file carries [version]
 * so a later mod version can upgrade it instead of losing it. Defaults fill any missing field.
 */
@Serializable
data class Settings(
    val version: Int = CURRENT_VERSION,
    /** Buy fragments with buy orders (true) or instant-buy (false). */
    val buyOrders: Boolean = true,
    /** Sell drops and essence with sell offers (true: at the lowest sell offer) or instant-sell (false). */
    val sellOffers: Boolean = false,
    /** The on-screen tracker panel stays visible while this is on. */
    val overlayEnabled: Boolean = true,
    /** When on, the panel only shows inside the Draconic Altar area in The End. */
    val overlayOnlyAtAltar: Boolean = false,
    /**
     * Top-left corner of the panel as a share of the screen (0.0-1.0), not pixels, so it stays in the
     * same place when the window is resized or the GUI scale changes.
     */
    val overlayX: Double = DEFAULT_OVERLAY_X,
    val overlayY: Double = DEFAULT_OVERLAY_Y,
    /** Panel size, 0.5-2.0 (scroll the mouse wheel in "Edit GUI position"). */
    val overlayScale: Double = 1.0,
    /** What was last typed in the Plan tab's budget box. */
    val lastBudget: String = "",
) {
    companion object {
        const val CURRENT_VERSION = 1
                const val DEFAULT_OVERLAY_X = 0.01
        // Upper left: clear of chat (bottom left), the scoreboard (right) and boss bars (top centre).
        const val DEFAULT_OVERLAY_Y = 0.12
        const val MIN_SCALE = 0.5
        const val MAX_SCALE = 2.0
    }
}

/** Settings that differ between SkyBlock profiles (each has its own pets and upgrades). */
@Serializable
data class ProfileSettings(
    val version: Int = CURRENT_VERSION,
    /** Level of a Mythic Endermite pet, or null without one. Only Mythic has the Sacrificer ability. */
    val mythicEndermiteLevel: Int? = null,
    val essenceOfDragons: Int = 0,
    val echoOfEssence: Int = 0,
    val echoOfEchoes: Int = 0,
    /** Community Shop upgrade: Bazaar tax 1.125% instead of 1.25%. */
    val reducedBazaarTax: Boolean = false,
    /** False until the first-run setup card has been answered on this profile. */
    val setupDone: Boolean = false,
) {
    val bazaarTax get() = if (reducedBazaarTax) 0.01125 else 0.0125

    companion object { const val CURRENT_VERSION = 1 }
}
