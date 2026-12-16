package io.github.mcnecho.altartracker.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** the author's first real session on Hypixel (Dec 15, build 0.1.0-step5), checked against his log. */
class RealSessionTest {
    private val loaded = SessionJournal.load(
        javaClass.getResource("/real/2026-12-15-22-sacrifices.jsonl")!!.readText().lines(),
    )

    @Test
    fun `the real session file reloads exactly as the log recorded it`() {
        val s = loaded.session.sacrifices
        assertEquals(emptyList<Int>(), loaded.skippedLines)
        assertEquals(22, s.size)
        assertEquals((1..22).toList(), s.map { it.number })
        assertEquals(516, s.sumOf { it.essence })
        assertEquals(listOf(1, 2, 6, 7, 8, 10, 11, 12, 13, 15, 16, 17, 20, 22), s.filter { it.bonuses.isNotEmpty() }.map { it.number })
        assertEquals(229, s.flatMap { it.bonuses }.filter { it.item == "Young Dragon Fragment" }.sumOf { it.count })
        assertEquals(1, s.flatMap { it.bonuses }.count { it.item == "Ritual Residue" })
        assertEquals("3d0f5453-b30a-4aea-af42-c688b31af526", loaded.start?.profile)
    }

    @Test
    fun `a session continued across two game launches reloads as one`() {
        val two = SessionJournal.load(
            javaClass.getResource("/real/2026-12-15-46-sacrifices-two-launches.jsonl")!!.readText().lines(),
        )
        val s = two.session.sacrifices
        assertEquals(emptyList<Int>(), two.skippedLines)
        assertEquals((1..46).toList(), s.map { it.number })
        assertEquals(1070, s.sumOf { it.essence })
        assertEquals(27, s.count { it.bonuses.isNotEmpty() })
        assertEquals(435, s.flatMap { it.bonuses }.filter { it.item == "Young Dragon Fragment" }.sumOf { it.count })
        // The first 22 are exactly the first launch's file.
        assertEquals(loaded.session.sacrifices, s.take(22))
    }

    @Test
    fun `the author's first-run setup gave Mythic 100 to the 48 sacrifices made before it`() {
        val f = SessionJournal.load(javaClass.getResource("/real/2026-12-15-48-sacrifices-setup-mythic100.jsonl")!!.readText().lines())
        val s = f.session.sacrifices
        assertEquals(emptyList<Int>(), f.skippedLines)
        assertEquals(48, s.size)
        assertEquals(listOf(100), s.map { it.mythicLevel }.distinct())
        assertEquals(26, s.count { it.bonuses.isNotEmpty() })
        val st = io.github.mcnecho.altartracker.core.SessionStats.of(s)
        assertEquals(0.495, st.expectedRate, 1e-12)
        assertEquals(5, st.drops.single { it.name == "Summoning Eye" }.actual)
    }
}
