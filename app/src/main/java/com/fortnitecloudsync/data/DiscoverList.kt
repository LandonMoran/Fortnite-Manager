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
            3, 4 -> "squad"
            else -> null
        }

    /** One sentence, in the order a listener needs it: the name, then the players. */
    val spoken: String
        get() = "$title, " + playersSpoken(playersNow)

    companion object {

        /** A player count in plain words, for example "12 thousand players playing now". */
        fun playersSpoken(count: Int?): String = when {
            count == null || count <= 0 -> "no one playing now"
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

/**
 * Turns the discovery surface reply into the rows the Mode screen draws.
 *
 * The panel order and the row order are the ones Epic sent, so the screen reads
 * like the Discover page in the game. A code that appears twice on one panel is
 * shown once; the same code on two panels keeps both places, as the game does.
 */
object DiscoverList {

    /** Said when the live list cannot be read. One sentence, no code and no status. */
    const val FALLBACK_SENTENCE =
        "Fortnite's live mode list could not be loaded. Showing the app's own modes."

    /** The panel heading the screen shows: Epic's display name first, then its panel name. */
    const val DEFAULT_HEADING = "Discover"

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
        return spokenName(code)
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
