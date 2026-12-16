package io.github.mcnecho.altartracker.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The five sequencing rules from 05_Chat_Test_Samples.md, fed through the real parser. */
class SessionTest {
    private val session = Session()
    private var clock = 0L

    private fun chat(vararg lines: String): List<SessionChange> = lines.mapNotNull { line ->
        clock += 1_000
        (AltarMessages.parse(line) as? ParsedMessage.Own)?.let { session.apply(it.event, clock) }
    }

    private val boots = "SACRIFICE! You turned Young Dragon Boots into 22 Dragon Essence!"
    private val fragments = "BONUS LOOT! You also received 17x Young Dragon Fragment from your sacrifice!"
    private val residue = "BONUS LOOT! You also received Ritual Residue from your sacrifice!"

    @Test
    fun `1 a bonus attaches to the most recent own sacrifice`() {
        chat(boots, boots.replace("22", "24"), fragments)
        assertEquals(emptyList<BonusDrop>(), session.sacrifices[0].bonuses)
        assertEquals(listOf(BonusDrop("Young Dragon Fragment", 17)), session.sacrifices[1].bonuses)
    }

    @Test
    fun `2 two bonuses after one sacrifice are both attached and the second is flagged`() {
        val changes = chat(boots, fragments, residue)
        assertEquals(2, session.sacrifices.single().bonuses.size)
        val flags = changes.filterIsInstance<SessionChange.BonusAttached>().map { it.extra }
        assertEquals(listOf(false, true), flags)
    }

    @Test
    fun `3 a bonus with no earlier sacrifice is kept unmatched`() {
        val changes = chat(residue, boots)
        assertTrue(changes.first() is SessionChange.BonusUnmatched)
        assertEquals(listOf(BonusDrop("Ritual Residue", 1)), session.unmatchedBonuses)
        assertEquals(emptyList<BonusDrop>(), session.sacrifices.single().bonuses)
    }

    @Test
    fun `4 'in progress' between a sacrifice and its bonus changes nothing`() {
        chat(boots, "You already have a sacrifice in progress!", fragments)
        assertEquals(1, session.sacrifices.size)
        assertEquals(17, session.sacrifices.single().bonuses.single().count)
    }

    @Test
    fun `5 other players' lines in between are ignored`() {
        chat(
            boots,
            "SACRIFICE! [VIP] Superjaw turned Ender Cloak into 3 Dragon Essence!",
            "BONUS LOOT! They also received Summoning Eye from their sacrifice!",
            fragments,
        )
        assertEquals(1, session.sacrifices.size)
        assertEquals(listOf(BonusDrop("Young Dragon Fragment", 17)), session.sacrifices.single().bonuses)
    }

    @Test
    fun `stacked copies don't add sacrifices`() {
        chat(boots, "$boots (2)", "$fragments (2)")
        assertEquals(1, session.sacrifices.size)
        assertEquals(emptyList<BonusDrop>(), session.sacrifices.single().bonuses)
    }

    @Test
    fun `bonus delay is measured from its sacrifice`() {
        val change = chat(boots, fragments).last() as SessionChange.BonusAttached
        assertEquals(1_000, change.millisAfterSacrifice)
    }
}
