package io.github.mcnecho.altartracker.log

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readLines
import kotlin.io.path.writeText

class ModLogTest {
    @TempDir lateinit var dir: Path

    @Test
    fun `writes every level with time, level, thread and tag`() {
        val log = ModLog(dir).apply { start() }
        log.debug("chat", "a debug line")
        log.info("chat", "an info line")
        log.error("chat", "an error line", IllegalStateException("boom"))
        log.stop()

        val lines = log.file.readLines()
        assertTrue(lines[0].matches(Regex("""\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3} \[DEBUG] \[.+] \[chat] a debug line""")), lines[0])
        assertTrue(lines.any { "[INFO]" in it && "an info line" in it })
        assertTrue(lines.any { "IllegalStateException: boom" in it }, "stack trace is written")
    }

    @Test
    fun `logging from many threads loses nothing`() {
        val log = ModLog(dir).apply { start() }
        val threads = (1..8).map { t -> Thread { repeat(1_000) { log.debug("t$t", "line $it") } } }
        threads.forEach(Thread::start); threads.forEach(Thread::join)
        log.stop()
        assertEquals(8_000, log.file.readLines().size)
    }

    @Test
    fun `a new launch keeps the previous log and only the newest ten`() {
        repeat(12) { i ->
            val old = dir.resolve("altartracker-2026-01-%02d_00-00-00.log".format(i + 1))
            old.writeText("old $i")
        }
        dir.resolve("latest.log").apply {
            writeText("previous launch")
            Files.setLastModifiedTime(this, FileTime.fromMillis(System.currentTimeMillis()))
        }
        val log = ModLog(dir, keepOldFiles = 10).apply { start() }
        log.info("t", "new launch")
        log.stop()

        val old = dir.listDirectoryEntries("altartracker-*.log")
        assertEquals(10, old.size)
        assertTrue(old.any { it.readLines() == listOf("previous launch") }, "previous latest.log was kept")
        assertTrue(log.file.readLines().single().endsWith("new launch"))
    }

    @Test
    fun `stops at the size cap instead of filling the disk`() {
        val log = ModLog(dir, maxBytes = 1_000).apply { start() }
        repeat(500) { log.debug("spam", "x".repeat(50)) }
        log.stop()
        val size = Files.size(log.file)
        assertTrue(size < 1_200, "file was $size bytes")
        assertTrue(log.file.readLines().last().contains("size limit"))
    }

    @Test
    fun `logging before start or after stop is harmless`() {
        val log = ModLog(dir)
        log.info("t", "before start")
        log.start(); log.stop(); log.stop()
        log.info("t", "after stop")
    }
}
