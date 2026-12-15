package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloud.discovery.SurfaceEntry
import java.util.Locale

/**
 * One row of Fortnite's own Discover page: the mode's name and how many people
 * play it right now.
 *
 * [spoken] is the one sentence TalkBack reads: the name first, then the player
 * count in plain words. A raw code such as `Playlist_BlitzRoyale` is never read.
 */
data class DiscoverRow(
    val code: String,
    val title: String,
    val playersNow: Int?,
    val teamSize: Int = 0
) {

    /** The team size this row can be launched with, when the record says one. */
    val teamKey: String?
        get() = when (teamSize) {
            1 -> "solo"
            2 -> "duo"
            3 -> "trio"
            4 -> "squad"
            else -> null
        }

    /**
     * The team sizes this row's own record offers: its maximum, and nothing above
     * it. A row with no team size offers none, and the app does not guess one.
     */
    val teams: List<TeamSize>
        get() = when {
            teamSize <= 0 -> emptyList()
            teamSize == 1 -> listOf(TeamSize.SOLO)
            teamSize == 2 -> listOf(TeamSize.SOLO, TeamSize.DUO)
            teamSize == 3 -> listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.TRIO)
            else -> listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.TRIO, TeamSize.SQUAD)
        }

    /** True for a Creative island code, for example `7865-8305-9184`. */
    val isIsland: Boolean
        get() = isIslandCode(code)

    /** One sentence, in the order a listener needs it: the name, then the players. */
    val spoken: String
        get() = when (val count = playersSpoken(playersNow)) {
            // No count in the reply is not the same as no one playing.
            null -> "$title. The player count is not known."
            else -> "$title, $count"
        }

    companion object {

        /** The four-four-four shape of a Creative island code. */
        private val ISLAND_CODE = Regex("^[0-9A-Za-z]{4}-[0-9A-Za-z]{4}-[0-9A-Za-z]{4}$")

        /** True when [code] is a Creative island code, not a playlist name. */
        fun isIslandCode(code: String): Boolean = ISLAND_CODE.matches(code.trim())

        /**
         * A player count in plain words, for example "12 thousand players playing now".
         *
         * Null means the reply carried no count, so the count is not known. A count
         * of zero is a real answer and is said as zero.
         */
        fun playersSpoken(count: Int?): String? = when {
            count == null -> null
            count == 0 -> "no one playing now"
            count == 1 -> "1 player playing now"
            count >= 1_000_000 -> short(count / 1_000_000.0) + " million players playing now"
            count >= 1_000 -> short(count / 1_000.0) + " thousand players playing now"
            else -> "$count players playing now"
        }

        /** One decimal place, without a trailing `.0`. 8720 becomes "8.7", 4000 becomes "4". */
        private fun short(value: Double): String {
            val rounded = Math.round(value * 10.0) / 10.0
            return if (rounded == Math.floor(rounded)) {
                rounded.toLong().toString()
            } else {
                rounded.toString()
            }
        }
    }
}

/** One panel of the Discover page: the heading Fortnite gives, and its rows in order. */
data class DiscoverPanel(
    val heading: String,
    val rows: List<DiscoverRow>
)

/** What a failed Discover refresh leaves on screen: the list, and one true sentence. */
data class DiscoverRefresh(val panels: List<DiscoverPanel>, val note: String)

/**
 * The result of a refresh that brought no panels.
 *
 * A good list from before stays: a failed refresh never throws it away. With no
 * list at all the screen draws no rows and says the read failed, and it offers
 * Try again. There is no list inside the app to fall back to.
 */
fun afterFailedRefresh(kept: List<DiscoverPanel>): DiscoverRefresh =
    if (kept.isEmpty()) {
        DiscoverRefresh(emptyList(), DiscoverList.FAILED_SENTENCE)
    } else {
        DiscoverRefresh(kept, DiscoverList.REFRESH_FAILED_SENTENCE)
    }

/** What a tap on one row does: start that link code. */
sealed class DiscoverTap {

    /**
     * Start this code through the proven launch link.
     *
     * [island] is true for a Creative island code. An island is started with one
     * POST of its code, the call proved live on 2026-12-12.
     */
    data class Launch(val code: String, val teamKey: String?, val island: Boolean = false) :
        DiscoverTap()
}

/**
 * Turns the discovery surface reply into the rows the Mode screen draws.
 *
 * The panel order and the row order are the ones Epic sent, so the screen reads
 * like the Discover page in the game. A code that appears twice on one panel is
 * shown once; the same code on two panels keeps both places, as the game does.
 *
 * A row that is not a mode is dropped: a blank code, a `reference_` category
 * link, and a row whose `globalCCU` is below zero. The Browse surface sends all
 * three, and none of them is a mode a player can start.
 */
object DiscoverList {

    /**
     * Said when the live list cannot be read and nothing is on screen. One
     * sentence, no code and no status, and no list of the app's own to show.
     */
    const val FAILED_SENTENCE =
        "Fortnite's live mode list could not be loaded. Tap Try again."

    /** Said when a call answered 200 but sent nothing to start. Names the call and the status. */
    const val EMPTY_SURFACE_SENTENCE =
        "Fortnite's Discover surface call answered 200 with no modes to show."

    /** Said when there is no saved sign-in, so nothing was sent. */
    const val NO_SIGN_IN_SENTENCE =
        "Not signed in to Epic. Sign in to Epic, then try again."

    /** The control that asks Fortnite for the list once more. */
    const val TRY_AGAIN = "Try again"

    /**
     * Said when a Refresh failed but the list from before is still on screen. The
     * old list is not thrown away, so the sentence must not promise the app's own
     * modes and must not claim the list is gone.
     */
    const val REFRESH_FAILED_SENTENCE =
        "Fortnite's live mode list could not be refreshed. The list from before stays."

    /** Said for a Creative island row: a tap starts it. */
    const val ISLAND_SENTENCE = "Choose this island to start it."

    /** The action a playlist row offers. */
    const val CHOOSE_SENTENCE = "Choose this mode to switch to it."

    /**
     * Said when the row names no team size and this app starts it with the size
     * he already plays. The row's own record did not give one, so the app says
     * whose number it is.
     */
    const val TEAM_FROM_SAVED = "The row does not name a team size, so this app " +
        "starts it with your saved size, %s."

    /** The same note when no size is saved at all. */
    const val TEAM_NOT_NAMED = "The row does not name a team size, and no size is saved."

    /** The panel heading the screen shows: Epic's display name first, then its panel name. */
    const val DEFAULT_HEADING = "Discover"

    /** The name an island row falls back to when the links record has no title. */
    const val ISLAND_NAME = "Creative island"

    /** Said for a row whose reply carried no title. A mnemonic is never spoken. */
    const val UNNAMED_ROW = "A mode with no name"

    /** Said when the reply carried no player count. Never said as "no one playing now". */
    const val COUNT_NOT_KNOWN = "The player count is not known."

    /**
     * The panels, in Epic's order. [records] holds the links record of each code,
     * when the lookup answered; a missing record falls back to a known mode name.
     */
    fun panels(
        entries: List<SurfaceEntry>,
        records: Map<String, ModeResult?> = emptyMap()
    ): List<DiscoverPanel> {
        val headings = LinkedHashMap<String, MutableList<DiscoverRow>>()
        for (entry in entries) {
            if (!isMode(entry)) continue
            val heading = headingOf(entry)
            val rows = headings.getOrPut(heading) { mutableListOf() }
            if (rows.any { it.code == entry.code }) continue
            val record = records[entry.code]
            rows += DiscoverRow(
                code = entry.code,
                title = titleOf(entry.code, record),
                playersNow = entry.playersNow ?: record?.playersNow,
                teamSize = record?.teamSize ?: 0
            )
        }
        return headings.map { (heading, rows) -> DiscoverPanel(heading, rows) }
    }

    /**
     * True when a surface row is a mode a player can start. A category link
     * (`reference_...`) and a row with a negative count are not modes.
     */
    fun isMode(entry: SurfaceEntry): Boolean {
        val code = entry.code.trim()
        if (code.isEmpty()) return false
        if (code.startsWith("reference_")) return false
        val players = entry.playersNow
        if (players != null && players < 0) return false
        return true
    }

    /**
     * The whole sentence one row reads: the mode, then what a tap does, then the
     * team size when the row names none.
     *
     * [savedTeam] is the size he plays now. It is used only when the row's record
     * gives no size, and then the row says so; a row that names its own size never
     * gets these words.
     */
    fun rowSpoken(row: DiscoverRow, savedTeam: String? = null): String {
        val base = if (row.isIsland) {
            row.spoken + ". " + ISLAND_SENTENCE
        } else {
            row.spoken + ". " + CHOOSE_SENTENCE
        }
        if (row.teamKey != null || savedTeam == null) return base
        val word = teamWord(savedTeam) ?: return base + " " + TEAM_NOT_NAMED
        return base + " " + String.format(Locale.US, TEAM_FROM_SAVED, word)
    }

    /** `duo` becomes `Duos`, the way the mode line says it. */
    fun teamWord(key: String?): String? = when (key.orEmpty().lowercase(Locale.US)) {
        "solo" -> "Solos"
        "duo" -> "Duos"
        "trio" -> "Trios"
        "squad" -> "Squads"
        else -> null
    }

    /** What a tap on [row] does: start its code, with the island flag for an island. */
    fun tap(row: DiscoverRow): DiscoverTap =
        DiscoverTap.Launch(row.code, row.teamKey, island = row.isIsland)

    private fun headingOf(entry: SurfaceEntry): String {
        entry.panelDisplayName.trim().takeIf { it.isNotEmpty() }?.let { return it }
        entry.panelName.trim().takeIf { it.isNotEmpty() }?.let { return spokenName(it) }
        return DEFAULT_HEADING
    }

    /**
     * The mode's name, from the reply alone: the record's own title, then the words
     * for an island that gave none.
     *
     * The app fills in no gap. A row the reply did not name says it has no name, so
     * no name he hears was made up by this app.
     */
    fun titleOf(code: String, record: ModeResult?): String {
        record?.title?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        if (DiscoverRow.isIslandCode(code)) return ISLAND_NAME
        // A mnemonic is a code, not a name. A row with no real title says so.
        return UNNAMED_ROW
    }

    /** A panel name as words: a panel code is only used when the reply gave no display name. */
    fun spokenName(code: String): String {
        val bare = code
            .removePrefix("playlist_")
            .removePrefix("experience_")
            .replace('_', ' ')
            .trim()
        if (bare.isEmpty()) return DEFAULT_HEADING
        return bare.split(' ').joinToString(" ") { word ->
            word.replaceFirstChar { it.uppercase() }
        }
    }
}
