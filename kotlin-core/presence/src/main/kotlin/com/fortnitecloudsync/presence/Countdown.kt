package com.fortnitecloudsync.presence

/**
 * One match mode and the counts it can announce.
 *
 * [startCount] is how many players the mode starts with. A threshold at or above
 * it is never spoken: 50 players is not a moment in a 40 player match.
 *
 * [thresholds] are the counts worth saying, highest first. Epic's own page says
 * 32 players drop from the bus in Blitz Royale.
 */
enum class MatchMode(
    val label: String,
    val modeKey: String,
    val startCount: Int,
    val thresholds: List<Int>
) {
    BATTLE_ROYALE("Battle Royale", "battle-royale", 100, listOf(50, 25, 10, 5)),
    RELOAD("Reload", "reload", 40, listOf(25, 10, 5)),
    BLITZ("Blitz Royale", "blitz", 32, listOf(25, 10, 5)),
    UNKNOWN("Unknown mode", "unknown", 0, listOf(25, 10, 5));

    /**
     * The thresholds this mode may speak, highest first.
     *
     * An unknown mode has no start count to compare with, so its list is used as
     * it is: 25, 10 and 5, and nothing above 25.
     */
    val allowedThresholds: List<Int>
        get() = if (startCount <= 0) thresholds else thresholds.filter { it < startCount }
}

/**
 * The playlist name to the mode that owns it.
 *
 * The presence record carries `GamePlaylistName`, a typed string such as
 * `sPlaylist_RopeSmileSolo`. Names come from Epic and change, so a name that is
 * not known gives [MatchMode.UNKNOWN] and only the 25, 10 and 5 thresholds.
 */
object MatchModes {

    fun fromPlaylist(playlist: String?): MatchMode {
        val key = playlist.orEmpty().trim().lowercase()
        if (key.isEmpty()) return MatchMode.UNKNOWN
        return when {
            key.contains("ropesmile") || key.contains("reload") -> MatchMode.RELOAD
            // Live Blitz codes carry `forbiddenfruitnobuildbr`, so Blitz must be
            // checked before the Zero Build Battle Royale code.
            key.contains("forbiddenfruit") || key.contains("blitz") -> MatchMode.BLITZ
            key.contains("nobuildbr") -> MatchMode.BATTLE_ROYALE
            key.contains("defaultsolo") -> MatchMode.BATTLE_ROYALE
            key.contains("defaultduo") -> MatchMode.BATTLE_ROYALE
            key.contains("defaulttrio") -> MatchMode.BATTLE_ROYALE
            key.contains("defaultsquad") -> MatchMode.BATTLE_ROYALE
            else -> MatchMode.UNKNOWN
        }
    }
}

/** The two `RichPresence` words that matter, and what `IsInZone` adds to them. */
object MatchPresence {

    /** In a match: the count is live. */
    const val IN_MATCH = "AthenaGameWithPlayers"

    /** In the lobby: no match is running, so no countdown. */
    const val LOBBY = "AthenaLobby"

    /** `IsInZone` is `bfalse` outside a match. */
    fun isLobby(richPresence: String?, inZone: Boolean?): Boolean =
        richPresence == LOBBY || inZone == false

    fun inMatch(richPresence: String?, inZone: Boolean?): Boolean =
        richPresence == IN_MATCH && inZone != false
}

/**
 * The spoken countdown: one sentence when the players-left count reaches a
 * threshold, once per threshold per match.
 *
 * The rule, in order:
 *
 * 1. A record that is not from the Fortnite namespace says nothing.
 * 2. The playlist names the mode. A new playlist, or `RichPresence` becoming
 *    `AthenaGameWithPlayers`, starts a new match: every threshold is armed again.
 * 3. A lobby, `bfalse`, or a record with no number says nothing. Nothing is
 *    guessed, and nothing is said from a party size.
 * 4. A threshold fires when the count is at or below it. Every threshold that the
 *    count has passed is marked as spoken, so a jump from 60 to 8 says the number
 *    once and never repeats 50, 25 or 10 afterwards. A later rise says nothing.
 *
 * The sentence carries the count from the record, not the threshold: when 49 are
 * left he hears "49 players remaining".
 *
 * [onReading] is given only fresh readings, so an old number is never spoken. A
 * caller that wants to know whether its number is old uses [isStale].
 */
class CountdownSpeech(private val staleAfterMs: Long = STALE_AFTER_MS) {

    private val spoken = mutableSetOf<Int>()
    private var playlist: String? = null
    private var richPresence: String? = null
    private var mode: MatchMode = MatchMode.UNKNOWN
    private var lastReadingAt: Long = 0L
    private var matchCount: Int = 0

    /** The mode the last playlist named. */
    val currentMode: MatchMode get() = mode

    /** How many matches this reader has started, so a test can see the reset. */
    val matchesStarted: Int get() = matchCount

    /** The thresholds already spoken in the current match. */
    val spokenThresholds: Set<Int> get() = spoken.toSet()

    /**
     * One reading in, one sentence out. [nowMs] is the reading's own time; it is
     * kept so [isStale] can answer for a screen that waits for the next reading.
     */
    fun onReading(record: PresenceRecord?, nowMs: Long): String? {
        if (record == null || !record.namespaceMatched) return null
        lastReadingAt = nowMs

        // A new playlist, or the start of a match, arms every threshold again.
        val nextMode = MatchModes.fromPlaylist(record.playlist)
        val newPlaylist = record.playlist != null && record.playlist != playlist
        val matchStarted = record.richPresence == MatchPresence.IN_MATCH &&
            richPresence != MatchPresence.IN_MATCH
        if (newPlaylist || matchStarted) {
            spoken.clear()
            matchCount += 1
        }
        mode = nextMode
        playlist = record.playlist ?: playlist
        richPresence = record.richPresence

        if (!MatchPresence.inMatch(record.richPresence, record.inZone)) return null
        if (MatchPresence.isLobby(record.richPresence, record.inZone)) return null
        val count = record.playersLeft ?: return null
        if (count < 0) return null

        val crossed = mode.allowedThresholds.filter { count <= it && it !in spoken }
        if (crossed.isEmpty()) return null
        spoken.addAll(crossed)
        return "$count players remaining"
    }

    /** True when the last reading is older than the limit, so the number is old. */
    fun isStale(nowMs: Long): Boolean =
        lastReadingAt > 0L && nowMs - lastReadingAt > staleAfterMs

    /** A new match by another sign than the record: a fresh sign-in, a new match. */
    fun reset() {
        spoken.clear()
        playlist = null
        richPresence = null
        mode = MatchMode.UNKNOWN
        lastReadingAt = 0L
    }

    companion object {
        /** A count older than this is not said. Two missed polls at 15 seconds fit. */
        const val STALE_AFTER_MS = 45_000L
    }
}
