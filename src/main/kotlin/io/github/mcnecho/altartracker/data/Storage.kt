package io.github.mcnecho.altartracker.data

import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import kotlin.io.path.exists
import kotlin.io.path.name
import kotlin.io.path.readText

/** File helpers with no Minecraft code: safe whole-file writes and append-only journals. */
object Storage {
    /**
     * Replaces [file] so that a crash at any moment leaves either the old or the new content, never
     * half a file: write a temp file, flush it to disk, keep the old file as `.bak`, then move the
     * temp file into place in one step.
     */
    fun writeAtomic(file: Path, text: String) {
        Files.createDirectories(file.parent)
        val tmp = file.resolveSibling(file.name + ".tmp")
        FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use {
            it.write(java.nio.ByteBuffer.wrap(text.toByteArray()))
            it.force(true)
        }
        if (file.exists()) Files.copy(file, backupOf(file), StandardCopyOption.REPLACE_EXISTING)
        try {
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun backupOf(file: Path): Path = file.resolveSibling(file.name + ".bak")

    /**
     * Reads and decodes [file]; if it is missing or can't be decoded, tries the `.bak`.
     * Returns null only when neither works. [onProblem] gets a message for the log.
     */
    fun <T> readWithBackup(file: Path, decode: (String) -> T, onProblem: (String, Throwable?) -> Unit): T? {
        for (candidate in listOf(file, backupOf(file))) {
            if (!candidate.exists()) continue
            try {
                return decode(candidate.readText()).also {
                    if (candidate != file) onProblem("Used backup ${candidate.name} because ${file.name} could not be read", null)
                }
            } catch (e: Exception) {
                onProblem("Could not read ${candidate.name}", e)
            }
        }
        return null
    }

    /** Appends whole lines and flushes, so a crash loses at most the line being written. */
    fun appendLines(file: Path, lines: List<String>) {
        if (lines.isEmpty()) return
        Files.createDirectories(file.parent)
        Files.newBufferedWriter(file, StandardOpenOption.CREATE, StandardOpenOption.APPEND).use { w ->
            for (line in lines) { w.write(line); w.write("\n") }
        }
    }
}
