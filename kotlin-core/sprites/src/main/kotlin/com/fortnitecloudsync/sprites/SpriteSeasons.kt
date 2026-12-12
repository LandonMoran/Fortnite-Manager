package com.fortnitecloudsync.sprites

/**
 * The words for a season code, because he asked for words and never a code.
 *
 * The catalogue sends a code such as `Ch8S1`, `CH7S3` or `Ch7MS`, and its own
 * words for that code in `released`: `Chapter 8 Season 1`, `Chapter 7 Season 3`,
 * `Chapter 7 Mini Season`. The screen says those words. A code the catalogue has
 * no words for is read as [UNKNOWN_LABEL], so `Ch9S2` can never reach a sentence.
 *
 * One name is not the catalogue's: the season he plays now. He calls it Infinite
 * Season 1, and the game's Battle Pass catalogue uses that name for season 44, so
 * that one season says Infinite Season 1 and every other season says the
 * catalogue's own words.
 */
object SpriteSeasons {

    /** The season he plays now, in the game's own name. */
    const val CURRENT_NAME = "Infinite Season 1"

    /** The catalogue's code for Infinite Season 1. */
    const val CURRENT_CODE = "Ch8S1"

    /** Said only when the catalogue gives no words for a season. */
    const val UNKNOWN_LABEL = "Another season"

    /** The words one season is known by. `released` wins, then the code is spelled out. */
    fun label(code: String?, released: String?): String = when {
        !released.isNullOrBlank() -> released.trim()
        code.isNullOrBlank() -> UNKNOWN_LABEL
        else -> words(code)
    }

    /** The season's name as he says it: Infinite Season 1 for this season, else its words. */
    fun gameName(code: String?, released: String?): String = when {
        code != null && code.equals(CURRENT_CODE, ignoreCase = true) -> CURRENT_NAME
        else -> label(code, released)
    }

    /**
     * `Ch8S1` reads as `Chapter 8 Season 1` and `Ch7MS` as `Chapter 7 Mini Season`.
     * A code that is not that shape reads as [UNKNOWN_LABEL].
     */
    fun words(code: String): String {
        val match = PATTERN.matchEntire(code.trim()) ?: return UNKNOWN_LABEL
        val chapter = match.groupValues[1]
        val season = match.groupValues[3]
        if (season.isEmpty()) return "Chapter $chapter Mini Season"
        return "Chapter $chapter Season $season"
    }

    private val PATTERN = Regex("^ch(\\d+)\\.?(s(\\d+)|ms)$", RegexOption.IGNORE_CASE)
}
