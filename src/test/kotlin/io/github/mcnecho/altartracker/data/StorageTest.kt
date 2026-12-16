package io.github.mcnecho.altartracker.data

import io.github.mcnecho.altartracker.core.AltarEvent
import io.github.mcnecho.altartracker.core.BonusDrop
import io.github.mcnecho.altartracker.core.ProfileMessages
import io.github.mcnecho.altartracker.core.Session
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.appendText
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText

class StorageTest {
    @TempDir lateinit var dir: Path
    private val problems = mutableListOf<String>()
    private val store by lazy { SessionStore(dir, log = { msg, _ -> problems += msg }) }
    private val profile = "1a2b3c4d-0000-1111-2222-333344445555"

    @Test
    fun `settings round-trip, and missing or unknown fields don't break loading`() {
        val s = Settings(buyOrders = false, overlayX = 0.99)
        store.saveSettings(s)
        assertEquals(s, store.loadSettings())

        store.settingsFile.writeText("""{"version":1,"overlayY":0.7,"someFutureOption":true}""")
        assertEquals(Settings(overlayY = 0.7), store.loadSettings())
        assertEquals(Settings(), SessionStore(dir.resolve("empty"), log = { _, _ -> }).loadSettings())
    }

    @Test
    fun `a corrupted settings file falls back to the backup`() {
        store.saveProfile(profile, ProfileSettings(mythicEndermiteLevel = 80))
        store.saveProfile(profile, ProfileSettings(mythicEndermiteLevel = 100)) // first version is now the .bak
        store.profileFile(profile).writeText("{ this is not json")
        assertEquals(80, store.loadProfile(profile).mythicEndermiteLevel)
        assertTrue(problems.any { "backup" in it }, "the fallback is logged: $problems")
    }

    @Test
    fun `an atomic write never leaves a temp file behind`() {
        store.saveSettings(Settings())
        store.saveSettings(Settings(overlayX = 0.5))
        assertEquals(listOf("settings.json", "settings.json.bak"), dir.listDirectoryEntries().map { it.fileName.toString() }.sorted())
    }

    private fun play(session: Session, events: List<Pair<AltarEvent, Int?>>): List<JournalLine> {
        var t = 1_000L
        return events.mapNotNull { (e, mite) -> t += 500; SessionJournal.lineFor(session.apply(e, t, mite), t, mite) }
    }

    private val events = listOf(
        AltarEvent.Bonus("Ritual Residue", 1) to 100, // before any sacrifice: unmatched
        AltarEvent.Sacrifice("Young Dragon Boots", 22) to 100,
        AltarEvent.Bonus("Young Dragon Fragment", 17) to 100,
        AltarEvent.InProgress to 100,
        AltarEvent.Sacrifice("Young Dragon Boots", 24) to 100,
        AltarEvent.Sacrifice("Ender Cloak", 3) to 100,
        AltarEvent.Sacrifice("Old Dragon Boots", 21) to null, // pet removed mid-session
        AltarEvent.Bonus("Summoning Eye", 1) to null,
    )

    @Test
    fun `a saved session reloads exactly, including Endermite level per sacrifice`() {
        store.openSession(profile, 0)
        val original = Session()
        store.append(profile, play(original, events))

        val reloaded = SessionStore(dir, log = { _, _ -> }).openSession(profile, 0)
        assertEquals(original.sacrifices, reloaded.session.sacrifices)
        assertEquals(listOf(BonusDrop("Ritual Residue", 1)), reloaded.session.unmatchedBonuses)
        assertEquals(listOf(100, 100, 100, null), reloaded.session.sacrifices.map { it.mythicLevel })
        assertEquals(profile, reloaded.start?.profile)
        assertTrue(reloaded.skippedLines.isEmpty())
    }

    @Test
    fun `a cut-off last line is skipped and everything before it loads`() {
        store.openSession(profile, 0)
        val original = Session()
        store.append(profile, play(original, events))
        val file = store.currentFile(profile)
        file.appendText("""{"t":"sac","n":5,"time":9999,"it""") // crash mid-write

        val reloaded = store.openSession(profile, 0)
        assertEquals(original.sacrifices, reloaded.session.sacrifices)
        assertEquals(listOf(file.readLines().size), reloaded.skippedLines)
    }

    @Test
    fun `restart moves the session to history and keeps only the newest 30`() {
        val small = SessionStore(dir, log = { _, _ -> }, keepHistory = 30)
        repeat(32) { i ->
            small.openSession(profile, 0)
            small.append(profile, listOf(JournalLine.Sacrifice(1, i.toLong(), "Young Dragon Boots", 20)))
            assertTrue(small.archive(profile, 1_700_000_000_000L + i * 1_000L) != null)
        }
        assertTrue(!small.currentFile(profile).exists())
        val history = small.historyDir(profile).listDirectoryEntries("*.jsonl")
        assertEquals(30, history.size)
        assertEquals(0, small.openSession(profile, 0).session.sacrifices.size, "a fresh session starts after a restart")
        // The oldest two were dropped; the newest is kept.
        // Each archived file holds one sacrifice whose time is its loop index; 0 and 1 were the oldest.
        val kept = history.map { SessionJournal.load(it.readLines()).session.sacrifices.single().timeMillis }.sorted()
        assertEquals((2L..31L).toList(), kept)
    }

    @Test
    fun `profile ids are read from Hypixel's line, nothing else`() {
        assertEquals("1a2b3c4d-0000-1111-2222-333344445555", ProfileMessages.profileId("Profile ID: 1A2B3C4D-0000-1111-2222-333344445555"))
        assertEquals("1a2b3c4d-0000-1111-2222-333344445555", ProfileMessages.profileId("§8Profile ID: 1a2b3c4d-0000-1111-2222-333344445555"))
        assertNull(ProfileMessages.profileId("Party > Someone: Profile ID: 1a2b3c4d-0000-1111-2222-333344445555"))
        assertNull(ProfileMessages.profileId("Profile ID: not-a-uuid"))
    }

    /**
     * The real thing: another JVM appends sacrifices as fast as it can and is killed with no warning
     * (like a crash or a closed launcher). Everything it finished writing must load.
     */
    @Test
    fun `killing the process mid-session loses nothing but the line being written`() {
        val java = Path.of(System.getProperty("java.home"), "bin", "java").toString()
        val process = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), CrashWriter::class.java.name, dir.toString(), profile)
            .redirectErrorStream(true).start()
        val marker = dir.resolve("started")
        val deadline = System.currentTimeMillis() + 20_000
        while (!marker.exists() && System.currentTimeMillis() < deadline) Thread.sleep(20)
        if (!marker.exists()) {
            process.destroyForcibly().waitFor(10, TimeUnit.SECONDS)
            error("writer process did not start: ${process.inputStream.readAllBytes().decodeToString()}")
        }
        Thread.sleep(300)
        process.destroyForcibly().waitFor(10, TimeUnit.SECONDS)

        val lines = store.currentFile(profile).readLines()
        val loaded = SessionStore(dir, log = { _, _ -> }).openSession(profile, 0)
        val n = loaded.session.sacrifices.size
        println("Killed writer after $n sacrifices (${lines.size} lines, skipped ${loaded.skippedLines})")
        assertTrue(n > 10) { "writer made progress: $n" }
        assertTrue(loaded.skippedLines.size <= 1 && loaded.skippedLines.all { it == lines.size }) { "only a cut-off last line may be skipped: ${loaded.skippedLines}" }
        loaded.session.sacrifices.forEachIndexed { i, r ->
            assertEquals(i + 1, r.number)
            // Every 3rd sacrifice got a bonus: it must be on the right one (or be the very last, lost line).
            if (r.number % 3 == 0 && r.number < n) assertEquals(listOf(BonusDrop("Young Dragon Fragment", r.number)), r.bonuses)
        }
        assertTrue(Files.size(store.currentFile(profile)) > 0)
    }
}

/** Run in a separate JVM by the crash test. */
object CrashWriter {
    @JvmStatic
    fun main(args: Array<String>) {
        val store = SessionStore(Path.of(args[0]), log = { _, _ -> })
        val profile = args[1]
        store.openSession(profile, 0)
        Path.of(args[0]).resolve("started").writeText("1")
        var n = 0
        while (true) {
            n++
            store.append(profile, listOf(JournalLine.Sacrifice(n, n.toLong(), "Young Dragon Boots", 20, 100)))
            if (n % 3 == 0) store.append(profile, listOf(JournalLine.Bonus(n, n.toLong(), "Young Dragon Fragment", n)))
        }
    }
}
