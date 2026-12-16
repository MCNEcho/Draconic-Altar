package io.github.mcnecho.altartracker.core

/** What one of *your* altar chat lines means. */
sealed interface AltarEvent {
    data class Sacrifice(val item: String, val essence: Int) : AltarEvent
    data class Bonus(val item: String, val count: Int) : AltarEvent
    /** "You already have a sacrifice in progress!": nothing was sacrificed. */
    data object InProgress : AltarEvent
}

/** The result of reading one chat message. Only [Own] changes any numbers; the rest are for the log. */
sealed interface ParsedMessage {
    data class Own(val event: AltarEvent) : ParsedMessage
    /** An altar line with a trailing "(2)"-style counter: a copy made by a chat-stacking mod. Never counted. */
    data class StackedCopy(val text: String) : ParsedMessage
    /** Mentions the altar but isn't one of our lines: another player's, a quote in party chat, or new wording. */
    data class OtherAltarLine(val text: String) : ParsedMessage
    data object Unrelated : ParsedMessage
}

/**
 * Turns chat text into altar events. Pure Kotlin, no Minecraft code, so every rule is unit-tested.
 *
 * Ownership comes from the wording alone ("You turned", "from your sacrifice"), never from
 * message order or the username. Each pattern must match the *whole* message, so a line quoted
 * inside party or guild chat, or carrying a stacking counter, is never counted.
 */
object AltarMessages {
    private val colorCode = Regex("§.")
    private val sacrifice = Regex("""SACRIFICE! You turned (?<item>.+?) into (?<ess>[\d,]+) Dragon Essence!""")
    private val bonus = Regex("""BONUS LOOT! You also received (?:(?<count>[\d,]+)x )?(?<item>.+?) from your sacrifice!""")
    private const val IN_PROGRESS = "You already have a sacrifice in progress!"
    private val stackCounter = Regex("""\s\(\d+\)$""")
    private val altarMarkers = listOf("SACRIFICE!", "BONUS LOOT!", "sacrifice in progress")

    fun stripColor(text: String): String = colorCode.replace(text, "")

    fun parse(raw: String): ParsedMessage {
        val text = stripColor(raw).trim()
        // Cheap test first: almost every chat line is unrelated, so skip the regexes for those.
        if (altarMarkers.none { it in text }) return ParsedMessage.Unrelated

        sacrifice.matchEntire(text)?.let {
            return ParsedMessage.Own(AltarEvent.Sacrifice(it.groups["item"]!!.value, it.groups["ess"]!!.value.toCount()))
        }
        bonus.matchEntire(text)?.let {
            val count = it.groups["count"]?.value?.toCount() ?: 1
            return ParsedMessage.Own(AltarEvent.Bonus(it.groups["item"]!!.value, count))
        }
        if (text == IN_PROGRESS) return ParsedMessage.Own(AltarEvent.InProgress)

        if (stackCounter.containsMatchIn(text)) {
            val withoutCounter = stackCounter.replace(text, "")
            if (sacrifice.matches(withoutCounter) || bonus.matches(withoutCounter) || withoutCounter == IN_PROGRESS) {
                return ParsedMessage.StackedCopy(text)
            }
        }
        return ParsedMessage.OtherAltarLine(text)
    }

    private fun String.toCount(): Int = replace(",", "").toInt()
}
