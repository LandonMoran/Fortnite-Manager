package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.EpicModes
import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloud.discovery.SurfaceEntry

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
 * list at all the app shows its own modes and says so.
 */
fun afterFailedRefresh(kept: List<DiscoverPanel>): DiscoverRefresh =
    if (kept.isEmpty()) {
        DiscoverRefresh(emptyList(), DiscoverList.FALLBACK_SENTENCE)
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

    /** Said when the live list cannot be read. One sentence, no code and no status. */
    const val FALLBACK_SENTENCE =
        "Fortnite's live mode list could not be loaded. Showing the app's own modes."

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

    /** The whole sentence one row reads: the mode, then what a tap does. */
    fun rowSpoken(row: DiscoverRow): String =
        if (row.isIsland) {
            row.spoken + ". " + ISLAND_SENTENCE
        } else {
            row.spoken + ". " + CHOOSE_SENTENCE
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
     * The mode's name: the links record first, then a mode the app already knows,
     * then the code made readable. The raw code is never the name.
     */
    fun titleOf(code: String, record: ModeResult?): String {
        record?.title?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        EpicModes.byCode(code)?.name?.let { return it }
        if (DiscoverRow.isIslandCode(code)) return ISLAND_NAME
        // A mnemonic is a code, not a name. A row with no real title says so.
        return UNNAMED_ROW
    }

    /** A code as words: `playlist_forbiddenfruitnobuildbrsolo` becomes a readable name. */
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
