package io.github.mcnecho.altartracker.data

import io.github.mcnecho.altartracker.core.BonusDrop
import io.github.mcnecho.altartracker.core.Session
import io.github.mcnecho.altartracker.core.SessionChange
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One line of a session file (`current.jsonl`). Sessions are only ever appended to: a bonus gets its
 * own line naming its sacrifice, and loading joins them. Each sacrifice records the Mythic Endermite
 * level that applied at that moment, so a mid-session level-up keeps old predictions right.
 */
@Serializable
sealed interface JournalLine {
    @Serializable @SerialName("start")
    data class Start(val v: Int = FORMAT_VERSION, val time: Long, val profile: String) : JournalLine

    @Serializable @SerialName("sac")
    data class Sacrifice(val n: Int, val time: Long, val item: String, val ess: Int, val mite: Int? = null) : JournalLine

    @Serializable @SerialName("bonus")
    data class Bonus(val n: Int, val time: Long, val item: String, val count: Int) : JournalLine

    @Serializable @SerialName("unmatched")
    data class Unmatched(val time: Long, val item: String, val count: Int) : JournalLine

    /**
     * The first-run setup was answered: sacrifices before this line that have no Mythic Endermite
     * level take [mite] (they happened before the mod knew it). Later lines carry their own.
     */
    @Serializable @SerialName("setup")
    data class Setup(val time: Long, val mite: Int? = null) : JournalLine

    companion object { const val FORMAT_VERSION = 1 }
}

object SessionJournal {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; classDiscriminator = "t" }

    fun encode(line: JournalLine): String = json.encodeToString(JournalLine.serializer(), line)

    /** The journal line for a change [Session.apply] just made, or null if nothing needs saving. */
    fun lineFor(change: SessionChange, timeMillis: Long, mythicLevel: Int?): JournalLine? = when (change) {
        is SessionChange.Sacrificed -> change.record.let { JournalLine.Sacrifice(it.number, it.timeMillis, it.item, it.essence, mythicLevel) }
        is SessionChange.BonusAttached -> JournalLine.Bonus(change.number, timeMillis, change.drop.item, change.drop.count)
        is SessionChange.BonusUnmatched -> JournalLine.Unmatched(timeMillis, change.drop.item, change.drop.count)
        SessionChange.InProgressIgnored -> null
    }

    data class Loaded(val session: Session, val start: JournalLine.Start?, val skippedLines: List<Int>)

    /**
     * Rebuilds a session from its lines. A line that can't be read (usually the last one, cut off by
     * a crash) is skipped and reported; everything else still loads.
     */
    fun load(lines: List<String>): Loaded {
        val session = Session()
        var start: JournalLine.Start? = null
        val skipped = mutableListOf<Int>()
        lines.forEachIndexed { i, raw ->
            if (raw.isBlank()) return@forEachIndexed
            val line = try {
                json.decodeFromString(JournalLine.serializer(), raw)
            } catch (_: Exception) {
                skipped += i + 1
                return@forEachIndexed
            }
            when (line) {
                is JournalLine.Start -> if (start == null) start = line
                is JournalLine.Sacrifice -> session.restoreSacrifice(line.n, line.item, line.ess, line.time, line.mite)
                is JournalLine.Bonus -> if (!session.restoreBonus(line.n, BonusDrop(line.item, line.count))) skipped += i + 1
                is JournalLine.Unmatched -> session.restoreUnmatched(BonusDrop(line.item, line.count))
                is JournalLine.Setup -> session.fillMissingMythicLevel(line.mite)
            }
        }
        return Loaded(session, start, skipped)
    }
}
