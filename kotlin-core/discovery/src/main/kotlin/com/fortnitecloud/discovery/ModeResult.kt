package com.fortnitecloud.discovery

/**
 * One mode or island, ready to read out.
 *
 * [teamSize] is players per team and [maxPlayers] is players in a match; `0` means the record
 * did not say. [playersNow] is Epic's `globalCCU`: how many people play the code right now.
 */
data class ModeResult(
    val code: String,
    val title: String,
    val teamSize: Int = 0,
    val maxPlayers: Int = 0,
    val playersNow: Int? = null,
    val creator: String = "",
    /** The links service `linkType`, for example `BR:Playlist`, when the record names it. */
    val linkType: String = "",
) {
    /** The spoken name, with a plain fallback when Epic sent no title. */
    val spokenTitle: String get() = title.trim().ifBlank { UNNAMED_MODE }

    /** One line for TalkBack, for example "Blitz Royale, solo, 32 players, 4 thousand playing now". */
    val speakable: String
        get() = buildList {
            add(spokenTitle)
            teamWord(teamSize)?.let(::add)
            if (maxPlayers > 0) add("$maxPlayers players")
            playersNow?.let { add(playersPhrase(it)) }
        }.joinToString(", ")

    private fun teamWord(size: Int): String? = when (size) {
        1 -> "solo"
        2 -> "duo"
        3 -> "trio"
        4 -> "squad"
        in 5..Int.MAX_VALUE -> "$size players per team"
        else -> null
    }

    private fun playersPhrase(count: Int): String = when {
        count <= 0 -> "no one playing now"
        count >= 1_000_000 -> "${short(count / 1_000_000.0)} million playing now"
        count >= 1_000 -> "${short(count / 1_000.0)} thousand playing now"
        count == 1 -> "1 playing now"
        else -> "$count playing now"
    }

    /** One decimal place, without a trailing `.0`. 8720 becomes "8.7", 4000 becomes "4". */
    private fun short(value: Double): String {
        val rounded = Math.round(value * 10.0) / 10.0
        return if (rounded == Math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
    }

    companion object {
        /** Said instead of a blank title or a raw link code. */
        const val UNNAMED_MODE = "Unnamed mode"
    }
}
