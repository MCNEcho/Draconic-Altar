package io.github.mcnecho.altartracker.game

import io.github.mcnecho.altartracker.AltarTrackerMod
import io.github.mcnecho.altartracker.AltarTrackerMod.log
import io.github.mcnecho.altartracker.core.AltarEvent
import io.github.mcnecho.altartracker.core.ArmorPiece
import io.github.mcnecho.altartracker.core.BonusChance
import io.github.mcnecho.altartracker.core.Session
import io.github.mcnecho.altartracker.core.SessionChange
import io.github.mcnecho.altartracker.data.JournalLine
import io.github.mcnecho.altartracker.data.ProfileSettings
import io.github.mcnecho.altartracker.data.SessionJournal
import io.github.mcnecho.altartracker.data.SessionStore
import io.github.mcnecho.altartracker.data.Settings
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Holds the active session and saves it. All state is touched on the game thread only; file work is
 * handed, in order, to one background thread so the game never waits on the disk.
 *
 * Sacrifices that arrive before Hypixel's "Profile ID" line are kept in memory and saved to the
 * right profile once it's known.
 */
object Tracker {
    private val store = SessionStore(AltarTrackerMod.configDir, log = { msg, e -> log.warn("storage", msg, e) })
    private val io: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "AltarTracker-IO").apply { isDaemon = true } }

    private data class Pending(val event: AltarEvent, val time: Long)

    var session = Session()
        private set
    var profileId: String? = null
        private set
    var profile = ProfileSettings()
        private set
    /** When the open session began (its file's start line), or null before the profile is known. */
    var sessionStartedAt: Long? = null
        private set
    private val pending = mutableListOf<Pending>()

    /** Player-wide settings. Read once at startup (one small file); every change is saved in the background. */
    var settings: Settings = store.loadSettings().also { log.info("settings", "Loaded settings: $it") }
        private set

    fun updateSettings(change: (Settings) -> Settings) {
        val next = change(settings)
        if (next == settings) return
        settings = next
        log.info("settings", "Settings changed: $next")
        async("save settings") { store.saveSettings(next) }
    }

    fun onEvent(event: AltarEvent, timeMillis: Long = System.currentTimeMillis()) {
        val change = session.apply(event, timeMillis, profile.mythicEndermiteLevel)
        logChange(change)
        val id = profileId
        if (id == null) {
            pending += Pending(event, timeMillis)
            if (change is SessionChange.Sacrificed) {
                log.info("session", "Profile not known yet: holding this in memory until it is")
                PlayerContext.onSacrificeWithoutProfile()
            }
            return
        }
        SessionJournal.lineFor(change, timeMillis, profile.mythicEndermiteLevel)?.let { line -> async("save") { store.append(id, listOf(line)) } }
    }

    /** Published bonus chance for the saved Mythic Endermite level. */
    fun expectedChance() = BonusChance.forMythicEndermite(profile.mythicEndermiteLevel).expected

    /** Changes this profile's settings (Mythic Endermite level, attributes, tax) and saves them in the background. */
    fun updateProfile(change: (ProfileSettings) -> ProfileSettings) {
        val id = profileId ?: return
        val next = change(profile)
        if (next == profile) return
        profile = next
        log.info("settings", "Profile settings changed for $id: $next")
        async("save profile settings") { store.saveProfile(id, next) }
    }

    /**
     * The first-run setup card was answered. Sacrifices already in this session were counted without a
     * level, so they take the one given now (saved as a "setup" line, so a reload agrees).
     */
    fun completeSetup(mythicLevel: Int?, buyOrders: Boolean) {
        val id = profileId ?: return
        updateSettings { it.copy(buyOrders = buyOrders) }
        updateProfile { it.copy(mythicEndermiteLevel = mythicLevel, setupDone = true) }
        val filled = session.fillMissingMythicLevel(mythicLevel)
        log.info("session", "First-run setup done: Mythic Endermite ${mythicLevel ?: "none"}, " +
            "${if (buyOrders) "buy orders" else "instant-buy"}; $filled earlier sacrifices given that level")
        val now = System.currentTimeMillis()
        async("save setup line") { store.append(id, listOf(JournalLine.Setup(now, mythicLevel))) }
    }

    /** Called when Hypixel tells us the profile. Loads (continues) that profile's open session. */
    fun onProfile(id: String) {
        if (id == profileId) return
        log.info("profile", "Profile ID: $id (was ${profileId ?: "unknown"})")
        val held = pending.toList()
        pending.clear()
        profileId = id
        // Let queued saves finish first (rare event, a few ms), so we never read a file mid-update.
        // Loading is a few kB even for long sessions, so it is read here to keep the order of events simple.
        awaitSaves()
        profile = store.loadProfile(id)
        val loaded = store.openSession(id, System.currentTimeMillis())
        session = loaded.session
        sessionStartedAt = loaded.start?.time ?: session.sacrifices.firstOrNull()?.timeMillis
        log.info(
            "session",
            "Continuing session for $id: ${session.sacrifices.size} sacrifices saved" +
                (if (loaded.skippedLines.isNotEmpty()) ", skipped unreadable lines ${loaded.skippedLines}" else "") +
                ", Mythic Endermite level ${profile.mythicEndermiteLevel ?: "none"}",
        )
        if (held.isNotEmpty()) {
            log.info("session", "Saving ${held.size} events that arrived before the profile was known")
            val lines = held.mapNotNull { p ->
                SessionJournal.lineFor(session.apply(p.event, p.time, profile.mythicEndermiteLevel), p.time, profile.mythicEndermiteLevel)
            }
            async("save held events") { store.append(id, lines) }
        }
    }

    /** Restart: the open session goes to history and a fresh one starts. Nothing is deleted. */
    fun restart() {
        val id = profileId
        log.info("session", "Restart (had ${session.sacrifices.size} sacrifices)")
        session = Session()
        pending.clear()
        val now = System.currentTimeMillis()
        sessionStartedAt = if (id != null) now else null
        if (id != null) {
            async("archive") {
                val archived = store.archive(id, now)
                log.info("session", "Archived to ${archived ?: "nothing (no open session file)"}")
                store.openSession(id, now)
            }
        }
    }

    /** Test helper: forget everything in memory without touching files. */
    fun reset() {
        session = Session()
        pending.clear()
    }

    /** Waits until every queued save has been written. For tests and shutdown only, never on a normal tick. */
    fun awaitSaves() {
        io.submit {}.get(5, TimeUnit.SECONDS)
    }

    /** Where the open session of [profile] is saved. */
    fun currentFile(profile: String) = store.currentFile(profile)
    fun historyDir(profile: String) = store.historyDir(profile)

    fun shutdown() {
        io.shutdown()
        if (!io.awaitTermination(3, TimeUnit.SECONDS)) log.warn("storage", "Some saves did not finish before the game closed")
    }

    /** Runs file work on the mod's one IO thread, in order with session saves. */
    fun background(what: String, block: () -> Unit) = async(what, block)

    private fun async(what: String, block: () -> Unit) {
        io.execute {
            try { block() } catch (e: Exception) { log.error("storage", "Failed to $what", e) }
        }
    }

    private fun logChange(change: SessionChange) {
        when (change) {
            is SessionChange.Sacrificed -> {
                val r = change.record
                val kind = if (ArmorPiece.fromItemName(r.item) == null) " (not dragon armor: counted as Other)" else ""
                log.info("session", "Sacrifice #${r.number}: ${r.item} -> ${r.essence} essence$kind")
                log.debug("location", "Sacrifice #${r.number} made at ${PlayerContext.positionForLog()}, " +
                    "at altar=${PlayerContext.atAltar}, location=${PlayerContext.location}")
            }
            is SessionChange.BonusAttached -> {
                val extra = if (change.extra) " WARNING: this sacrifice already had a bonus" else ""
                log.info(
                    "session",
                    "Bonus on #${change.number}: ${change.drop.count}x ${change.drop.item} " +
                        "(${change.millisAfterSacrifice} ms after the sacrifice)$extra",
                )
            }
            is SessionChange.BonusUnmatched -> log.warn("session", "Bonus with no sacrifice before it, kept unmatched: ${change.drop}")
            SessionChange.InProgressIgnored -> log.info("session", "\"Sacrifice in progress\": not counted")
        }
    }

}
