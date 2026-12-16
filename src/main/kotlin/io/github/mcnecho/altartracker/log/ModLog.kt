package io.github.mcnecho.altartracker.log

import org.slf4j.LoggerFactory
import java.io.BufferedWriter
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.moveTo
import kotlin.io.path.name

/**
 * The mod's own log file, separate from Minecraft's `latest.log`.
 *
 * - Every level goes to the file; INFO and above are also copied to Minecraft's log.
 * - Writes happen on one background thread, so logging never stalls the game thread.
 * - Each launch starts a fresh `latest.log`; the previous one is renamed with its date and
 *   the newest [keepOldFiles] are kept.
 * - A single file stops at [maxBytes] (with a note saying so) so a runaway loop can't fill the disk.
 */
class ModLog(
    private val dir: Path,
    private val keepOldFiles: Int = 10,
    private val maxBytes: Long = 32L * 1024 * 1024,
) {
    enum class Level { DEBUG, INFO, WARN, ERROR }

    private val slf4j = LoggerFactory.getLogger("AltarTracker")
    private val queue = LinkedBlockingQueue<String>()
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    @Volatile private var running = false
    private var writerThread: Thread? = null

    val file: Path = dir.resolve("latest.log")

    fun start() {
        if (running) return
        Files.createDirectories(dir)
        rotate()
        val writer = Files.newBufferedWriter(file, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)
        running = true
        writerThread = Thread({ drain(writer) }, "AltarTracker-Log").apply {
            isDaemon = true
            start()
        }
    }

    fun debug(tag: String, message: String) = log(Level.DEBUG, tag, message)
    fun info(tag: String, message: String) = log(Level.INFO, tag, message)
    fun warn(tag: String, message: String, error: Throwable? = null) = log(Level.WARN, tag, message, error)
    fun error(tag: String, message: String, error: Throwable? = null) = log(Level.ERROR, tag, message, error)

    fun log(level: Level, tag: String, message: String, error: Throwable? = null) {
        val line = buildString {
            append(LocalDateTime.now().format(stamp)).append(" [").append(level).append("] [")
                .append(Thread.currentThread().name).append("] [").append(tag).append("] ").append(message)
            if (error != null) append('\n').append(error.stackTraceToString().trimEnd())
        }
        if (running) queue.put(line)
        when (level) {
            Level.DEBUG -> Unit
            Level.INFO -> slf4j.info("[{}] {}", tag, message)
            Level.WARN -> slf4j.warn("[{}] {}", tag, message, error)
            Level.ERROR -> slf4j.error("[{}] {}", tag, message, error)
        }
    }

    /** Writes everything still queued and closes the file. Safe to call more than once. */
    fun stop() {
        if (!running) return
        running = false
        writerThread?.let { it.interrupt(); it.join(2_000) }
        writerThread = null
    }

    private fun drain(writer: BufferedWriter) {
        try {
            drainUnsafe(writer)
        } catch (e: java.io.IOException) {
            // Disk full or file locked: stop queuing so memory can't grow, and say so in Minecraft's log.
            running = false
            queue.clear()
            slf4j.error("Altar Tracker log file stopped working", e)
        }
    }

    private fun drainUnsafe(writer: BufferedWriter) {
        var written = 0L
        var capped = false
        writer.use {
            while (running || queue.isNotEmpty()) {
                val line = try {
                    queue.poll(500, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    null
                } ?: continue
                if (capped) continue
                if (written + line.length > maxBytes) {
                    it.write("--- log size limit of $maxBytes bytes reached; further lines are dropped ---\n")
                    capped = true
                } else {
                    it.write(line); it.write('\n'.code)
                    written += line.length + 1
                }
                // Flush whenever we catch up, so a crash loses at most what is still queued.
                if (queue.isEmpty()) it.flush()
            }
            it.flush()
        }
    }

    private fun rotate() {
        if (Files.exists(file)) {
            val time = file.getLastModifiedTime().toInstant()
                .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
            val name = "altartracker-" + time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".log"
            file.moveTo(dir.resolve(name), overwrite = true)
        }
        dir.listDirectoryEntries("altartracker-*.log")
            .sortedByDescending { it.name }
            .drop(keepOldFiles)
            .forEach { runCatching { Files.delete(it) } }
    }
}
