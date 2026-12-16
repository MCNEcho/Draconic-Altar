package io.github.mcnecho.altartracker.core

import io.github.mcnecho.altartracker.core.AltarEvent.Bonus
import io.github.mcnecho.altartracker.core.AltarEvent.InProgress
import io.github.mcnecho.altartracker.core.AltarEvent.Sacrifice
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource

/** Every case from 05_Chat_Test_Samples.md, plus a few extra edge cases. */
class AltarMessagesTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("ownLines")
    fun `own lines are recognised`(input: String, expected: AltarEvent) {
        assertEquals(ParsedMessage.Own(expected), AltarMessages.parse(input))
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = [
            "SACRIFICE! [VIP] Superjaw turned Ender Cloak into 3 Dragon Essence!",
            "SACRIFICE! Superjaw turned Ender Cloak into 3 Dragon Essence!",
            "BONUS LOOT! They also received Summoning Eye from their sacrifice!",
            "BONUS LOOT! They also received 17x Young Dragon Fragment from their sacrifice!",
            "Party > [MVP+] Someone: SACRIFICE! You turned Old Dragon Boots into 20 Dragon Essence!",
            "Guild > Someone: BONUS LOOT! You also received Ritual Residue from your sacrifice!",
            "From [MVP+] Someone: You already have a sacrifice in progress!",
            "SACRIFICE! You turned Young Dragon Boots into twenty Dragon Essence!",
            // Real lines from the author's log, Dec 15 (another player sacrificing Ender gear next to him)
            "SACRIFICE! [MVP] ratsiwasratsonce turned Ender Necklace into 3 Dragon Essence!",
            "BONUS LOOT! They also received 5x Enchanted Ender Pearl from their sacrifice!",
            "SACRIFICE! [MVP] ratsiwasratsonce turned Ender Helmet into 3 Dragon Essence!",
        ],
    )
    fun `other players and quoted lines are not counted`(input: String) {
        assertInstanceOf(ParsedMessage.OtherAltarLine::class.java, AltarMessages.parse(input))
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = [
            "SACRIFICE! You turned Young Dragon Boots into 22 Dragon Essence! (2)",
            "BONUS LOOT! You also received 17x Young Dragon Fragment from your sacrifice! (18)",
            "§c§lBONUS LOOT! §r§eYou also received §r§5Ritual Residue §r§efrom your sacrifice! §7(131)",
            "You already have a sacrifice in progress! (3)",
        ],
    )
    fun `stacked copies from chat-stacking mods are not counted`(input: String) {
        assertInstanceOf(ParsedMessage.StackedCopy::class.java, AltarMessages.parse(input))
    }

    @ParameterizedTest(name = "[{index}] \"{0}\"")
    @ValueSource(strings = ["", "Welcome to Hypixel SkyBlock!", "You turned the lever.", "[NPC] Guide: sacrifice your armor here"])
    fun `ordinary chat is unrelated`(input: String) {
        assertEquals(ParsedMessage.Unrelated, AltarMessages.parse(input))
    }

    companion object {
        @JvmStatic
        fun ownLines() = listOf(
            // From the author's screenshots
            Arguments.of("SACRIFICE! You turned Young Dragon Boots into 22 Dragon Essence!", Sacrifice("Young Dragon Boots", 22)),
            Arguments.of("SACRIFICE! You turned Young Dragon Boots into 24 Dragon Essence!", Sacrifice("Young Dragon Boots", 24)),
            Arguments.of("BONUS LOOT! You also received 17x Young Dragon Fragment from your sacrifice!", Bonus("Young Dragon Fragment", 17)),
            Arguments.of("BONUS LOOT! You also received Ritual Residue from your sacrifice!", Bonus("Ritual Residue", 1)),
            Arguments.of("You already have a sacrifice in progress!", InProgress),
            // From SkyHanni's source, with colour codes
            Arguments.of(
                "§c§lSACRIFICE! §r§eYou turned §r§6Old Dragon Helmet §r§einto §r§d25 Dragon Essence§r§e!",
                Sacrifice("Old Dragon Helmet", 25),
            ),
            Arguments.of(
                "§c§lBONUS LOOT! §r§eYou also received §r§817x §r§5Wise Dragon Fragment §r§efrom your sacrifice!",
                Bonus("Wise Dragon Fragment", 17),
            ),
            // Synthetic edge cases
            Arguments.of("BONUS LOOT! You also received Summoning Eye from your sacrifice!", Bonus("Summoning Eye", 1)),
            Arguments.of("BONUS LOOT! You also received Dragon Horn from your sacrifice!", Bonus("Dragon Horn", 1)),
            Arguments.of(
                "SACRIFICE! You turned Superior Dragon Chestplate into 1,080 Dragon Essence!",
                Sacrifice("Superior Dragon Chestplate", 1080),
            ),
            Arguments.of("SACRIFICE! You turned Ender Cloak into 3 Dragon Essence!", Sacrifice("Ender Cloak", 3)),
            Arguments.of("  SACRIFICE! You turned Old Dragon Boots into 20 Dragon Essence!  ", Sacrifice("Old Dragon Boots", 20)),
            Arguments.of("BONUS LOOT! You also received 1x Dragon Horn from your sacrifice!", Bonus("Dragon Horn", 1)),
        )
    }
}
