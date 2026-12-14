package com.fortnitecloudsync.progress

/**
 * The XP one Battle Pass level costs, and the one line about what is left.
 *
 * For Infinite Season 1 the Fortnite Wiki gives a flat 80,000 XP for a Battle
 * Pass level, and his own reads agree: level 20 with 78,025 XP became level 21,
 * and level 22 with 40,602 XP is still level 22. The cost is a constant per
 * season, so a new season adds one entry here and nothing else changes.
 *
 * `book_xp` is XP inside the level, not a season total. The remainder is
 * `cost - book_xp`, and the next level is `book_level + 1`.
 *
 * The cost is this app's own reference figure, taken from the Fortnite Wiki. No
 * reply from Epic carries it, so the sentence that says it says so.
 */
object LevelXpCost {

    const val SEASON_44 = 44
    const val COST_SEASON_44 = 80_000

    /** The flat cost, by season number. One line per season. */
    val perSeason: Map<Int, Int> = mapOf(SEASON_44 to COST_SEASON_44)

    /** The cost for a season, or null when this season's cost is not known. */
    fun of(seasonNumber: Int?): Int? = seasonNumber?.let { perSeason[it] }
}

/** The one line about the next level, and the one sentence about the rule. */
object LevelXpText {

    /** `39,398 XP to level 23.` */
    fun remaining(xpLeft: Int, nextLevel: Int): String =
        "${ProgressText.grouped(xpLeft)} XP to level $nextLevel."

    /** `A level costs 80,000 XP this season. That is this app's own reference figure, not Epic's.` */
    fun cost(cost: Int): String =
        "A level costs ${ProgressText.grouped(cost)} XP this season. " +
            "That is this app's own reference figure, not Epic's."

    /** Said instead of a number when a read does not fit the flat rule. */
    const val UNKNOWN = "XP to the next level is not known right now."
}

/**
 * The check behind the line. A number is stated only when the profile holds
 * both numbers and the season's cost is known, and when the XP fits inside one
 * level. An XP value at or above the cost means the level should have risen, so
 * the flat rule does not hold for that read and no remainder is said.
 */
object LevelXp {

    /**
     * The line to show, or `""` when no number can be stated. A blank answer
     * means the screen shows no next-level row at all.
     */
    fun line(level: Int?, xp: Int?, seasonNumber: Int?): String {
        if (level == null || xp == null) return ""
        val cost = LevelXpCost.of(seasonNumber) ?: return ""
        if (xp < 0 || xp >= cost) return LevelXpText.UNKNOWN
        return "${LevelXpText.remaining(cost - xp, level + 1)} ${LevelXpText.cost(cost)}"
    }

    /**
     * One log line per read of the level and the XP, so his history can check the
     * curve. The raw numbers come first, then the words the screen says.
     */
    fun logLine(level: Int?, xp: Int?, seasonNumber: Int?): String {
        val raw = "Progress: book_level ${level ?: "missing"}, " +
            "book_xp ${xp?.let { ProgressText.grouped(it) } ?: "missing"}, " +
            "season ${seasonNumber ?: "missing"}."
        val said = line(level, xp, seasonNumber)
        return if (said.isBlank()) raw else "$raw $said"
    }
}
