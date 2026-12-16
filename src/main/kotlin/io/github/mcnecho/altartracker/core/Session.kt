package io.github.mcnecho.altartracker.core

data class BonusDrop(val item: String, val count: Int)

/** One of your sacrifices, with any bonus drops attached to it. */
data class SacrificeRecord(
    val number: Int,
    val item: String,
    val essence: Int,
    val timeMillis: Long,
    val bonuses: List<BonusDrop> = emptyList(),
    /** Mythic Endermite level when this sacrifice happened (null: none), so predictions survive a level-up. */
    val mythicLevel: Int? = null,
)

/** What [Session.apply] did with an event; the chat hook writes this to the log. */
sealed interface SessionChange {
    data class Sacrificed(val record: SacrificeRecord) : SessionChange
    /** [extra] is true when the sacrifice already had a bonus: not expected, so it's flagged in the log. */
    data class BonusAttached(val number: Int, val drop: BonusDrop, val millisAfterSacrifice: Long, val extra: Boolean) : SessionChange
    /** A bonus with no earlier sacrifice in this session. Kept, never attached to a guess. */
    data class BonusUnmatched(val drop: BonusDrop) : SessionChange
    data object InProgressIgnored : SessionChange
}

/**
 * The sacrifices of one session, in memory. No Minecraft code.
 *
 * You can only have one sacrifice in progress, so a bonus always belongs to your most recent
 * sacrifice. Other players' lines never reach this class (the parser drops them), so they can't
 * get in between.
 */
class Session {
    private val records = mutableListOf<SacrificeRecord>()
    private val unmatched = mutableListOf<BonusDrop>()

    val sacrifices: List<SacrificeRecord> get() = records
    val unmatchedBonuses: List<BonusDrop> get() = unmatched

    fun apply(event: AltarEvent, timeMillis: Long, mythicLevel: Int? = null): SessionChange = when (event) {
        is AltarEvent.Sacrifice -> {
            val record = SacrificeRecord(records.size + 1, event.item, event.essence, timeMillis, mythicLevel = mythicLevel)
            records += record
            SessionChange.Sacrificed(record)
        }
        is AltarEvent.Bonus -> {
            val drop = BonusDrop(event.item, event.count)
            val last = records.lastOrNull()
            if (last == null) {
                unmatched += drop
                SessionChange.BonusUnmatched(drop)
            } else {
                records[records.lastIndex] = last.copy(bonuses = last.bonuses + drop)
                SessionChange.BonusAttached(last.number, drop, timeMillis - last.timeMillis, extra = last.bonuses.isNotEmpty())
            }
        }
        AltarEvent.InProgress -> SessionChange.InProgressIgnored
    }

    /**
     * Gives [level] to every sacrifice so far that has no level, because it was made before the
     * first-run setup told the mod. Returns how many changed.
     */
    fun fillMissingMythicLevel(level: Int?): Int {
        if (level == null) return 0
        var changed = 0
        for (i in records.indices) if (records[i].mythicLevel == null) { records[i] = records[i].copy(mythicLevel = level); changed++ }
        return changed
    }

    // --- Rebuilding from a saved session file ---

    fun restoreSacrifice(number: Int, item: String, essence: Int, timeMillis: Long, mythicLevel: Int?) {
        records += SacrificeRecord(number, item, essence, timeMillis, mythicLevel = mythicLevel)
    }

    /** Attaches a saved bonus to sacrifice [number]. False if that sacrifice isn't in the file. */
    fun restoreBonus(number: Int, drop: BonusDrop): Boolean {
        val i = records.indexOfLast { it.number == number }
        if (i < 0) return false
        records[i] = records[i].copy(bonuses = records[i].bonuses + drop)
        return true
    }

    fun restoreUnmatched(drop: BonusDrop) {
        unmatched += drop
    }
}
