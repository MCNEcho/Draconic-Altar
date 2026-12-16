package io.github.mcnecho.altartracker.core

/**
 * Published altar odds and armor data. One place, with its source and date, so a Hypixel change
 * is a one-file fix.
 *
 * Source: community wiki, Draconic Altar page, read 2026-12-15. SkyBlock 0.27.2 (2026-10-06)
 * reworked the altar; check Hypixel's News and Announcements forum for anything newer.
 */
object DropTable {
    const val SOURCE = "hypixelskyblock.minecraft.wiki/w/Draconic_Altar, read 2026-12-15"

    const val BASE_BONUS_CHANCE = 0.45

    /** Share of successful bonus rolls that give each drop (dragon armor). */
    const val FRAGMENT_SHARE = 0.8193
    const val RESIDUE_SHARE = 0.1084
    const val EYE_SHARE = 0.0482
    const val HORN_SHARE = 0.0241

    const val FRAGMENTS_MIN = 15
    const val FRAGMENTS_MAX = 20
    const val FRAGMENTS_MEAN = (FRAGMENTS_MIN + FRAGMENTS_MAX) / 2.0

    /** Expected fragments back per successful roll: 0.8193 × 17.5. */
    const val FRAGMENTS_PER_SUCCESS = FRAGMENT_SHARE * FRAGMENTS_MEAN

    const val ESSENCE = "ESSENCE_DRAGON"
    const val RITUAL_RESIDUE = "RITUAL_RESIDUE"
    const val SUMMONING_EYE = "SUMMONING_EYE"
    const val DRAGON_HORN = "DRAGON_HORN"

    /** Bonus item names as they appear in chat. */
    const val RESIDUE_NAME = "Ritual Residue"
    const val EYE_NAME = "Summoning Eye"
    const val HORN_NAME = "Dragon Horn"
}

enum class EssenceTier(val helmet: Int, val chestplate: Int, val leggings: Int, val boots: Int) {
    STANDARD(25, 40, 35, 20),
    HOLY(35, 50, 45, 30),
    SUPERIOR(50, 80, 70, 40),
}

enum class DragonSet(val displayName: String, val fragmentId: String, val tier: EssenceTier) {
    YOUNG("Young", "YOUNG_FRAGMENT", EssenceTier.STANDARD),
    UNSTABLE("Unstable", "UNSTABLE_FRAGMENT", EssenceTier.STANDARD),
    PROTECTOR("Protector", "PROTECTOR_FRAGMENT", EssenceTier.STANDARD),
    OLD("Old", "OLD_FRAGMENT", EssenceTier.STANDARD),
    WISE("Wise", "WISE_FRAGMENT", EssenceTier.STANDARD),
    STRONG("Strong", "STRONG_FRAGMENT", EssenceTier.STANDARD),
    HOLY("Holy", "HOLY_FRAGMENT", EssenceTier.HOLY),
    SUPERIOR("Superior", "SUPERIOR_FRAGMENT", EssenceTier.SUPERIOR),
    ;

    /** As the bonus line names it: "Young Dragon Fragment". */
    val fragmentName = "$displayName Dragon Fragment"
}

enum class ArmorSlot(val displayName: String, val fragments: Int) {
    HELMET("Helmet", 50),
    CHESTPLATE("Chestplate", 80),
    LEGGINGS("Leggings", 70),
    BOOTS("Boots", 40),
}

data class ArmorPiece(val set: DragonSet, val slot: ArmorSlot) {
    val fragments get() = slot.fragments
    val baseEssence
        get() = when (slot) {
            ArmorSlot.HELMET -> set.tier.helmet
            ArmorSlot.CHESTPLATE -> set.tier.chestplate
            ArmorSlot.LEGGINGS -> set.tier.leggings
            ArmorSlot.BOOTS -> set.tier.boots
        }

    /** As the sacrifice line names it: "Young Dragon Boots". */
    val itemName get() = "${set.displayName} Dragon ${slot.displayName}"

    companion object {
        /** All 32 pieces, in the website's order (set, then helmet → boots). */
        val ALL: List<ArmorPiece> = DragonSet.entries.flatMap { set -> ArmorSlot.entries.map { ArmorPiece(set, it) } }
        private val byName = ALL.associateBy { it.itemName }

        /** Null for anything that isn't dragon armor (e.g. Ender Cloak), which is recorded as "Other". */
        fun fromItemName(name: String): ArmorPiece? = byName[name]
    }
}
