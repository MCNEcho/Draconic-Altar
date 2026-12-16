package io.github.mcnecho.altartracker.data

import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readLines

/**
 * Where everything is saved, under `.minecraft/config/altartracker/`:
 *
 * - `settings.json`, `profiles/<profile>.json`: whole-file atomic writes with a `.bak`.
 * - `sessions/<profile>/current.jsonl`: the open session, append-only.
 * - `sessions/<profile>/history/`: finished sessions, newest [keepHistory] kept.
 *
 * No Minecraft code and no threads of its own; the caller decides which thread runs it.
 */
class SessionStore(
    private val root: Path,
    private val log: (String, Throwable?) -> Unit,
    private val keepHistory: Int = 30,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss").withZone(ZoneId.systemDefault())

    val settingsFile: Path = root.resolve("settings.json")
    fun profileFile(profile: String): Path = root.resolve("profiles").resolve("${safe(profile)}.json")
    fun sessionDir(profile: String): Path = root.resolve("sessions").resolve(safe(profile))
    fun currentFile(profile: String): Path = sessionDir(profile).resolve("current.jsonl")
    fun historyDir(profile: String): Path = sessionDir(profile).resolve("history")

    fun loadSettings(): Settings =
        Storage.readWithBackup(settingsFile, { json.decodeFromString(Settings.serializer(), it) }, log) ?: Settings()

    fun saveSettings(settings: Settings) = Storage.writeAtomic(settingsFile, json.encodeToString(Settings.serializer(), settings))

    fun loadProfile(profile: String): ProfileSettings =
        Storage.readWithBackup(profileFile(profile), { json.decodeFromString(ProfileSettings.serializer(), it) }, log)
            ?: ProfileSettings()

    fun saveProfile(profile: String, settings: ProfileSettings) =
        Storage.writeAtomic(profileFile(profile), json.encodeToString(ProfileSettings.serializer(), settings))

    /** Loads the open session for [profile], or starts a new file if there is none. */
    fun openSession(profile: String, now: Long): SessionJournal.Loaded {
        val file = currentFile(profile)
        if (file.exists()) {
            val loaded = SessionJournal.load(file.readLines())
            if (loaded.skippedLines.isNotEmpty()) log("Skipped unreadable lines ${loaded.skippedLines} in $file", null)
            return loaded
        }
        val start = JournalLine.Start(time = now, profile = profile)
        Storage.appendLines(file, listOf(SessionJournal.encode(start)))
        return SessionJournal.Loaded(io.github.mcnecho.altartracker.core.Session(), start, emptyList())
    }

    fun append(profile: String, lines: List<JournalLine>) =
        Storage.appendLines(currentFile(profile), lines.map(SessionJournal::encode))

    /** Moves the open session to history (nothing is deleted except sessions beyond [keepHistory]). */
    fun archive(profile: String, now: Long): Path? {
        val file = currentFile(profile)
        if (!file.exists()) return null
        Files.createDirectories(historyDir(profile))
        var target = historyDir(profile).resolve("${stamp.format(Instant.ofEpochMilli(now))}.jsonl")
        var i = 2
        while (target.exists()) target = historyDir(profile).resolve("${stamp.format(Instant.ofEpochMilli(now))}_${i++}.jsonl")
        Files.move(file, target)
        historyDir(profile).listDirectoryEntries("*.jsonl").sortedByDescending { it.name }.drop(keepHistory)
            .forEach { runCatching { Files.delete(it) } }
        return target
    }

    /** Profile ids are UUIDs; anything else is reduced to safe file-name characters. */
    private fun safe(profile: String) = profile.lowercase().replace(Regex("[^a-z0-9-]"), "_").take(64).ifEmpty { "_" }
}
