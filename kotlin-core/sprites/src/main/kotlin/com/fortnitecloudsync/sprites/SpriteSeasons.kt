package com.fortnitecloudsync.sprites

import java.util.Locale

/**
 * The words for a season code, because he asked for words and never a code.
 *
 * The catalogue sends a code such as `Ch8S1`, `CH7S3` or `Ch7MS`, and its own
 * words for that code in `released`: `Chapter 8 Season 1`, `Chapter 7 Season 3`,
 * `Chapter 7 Mini Season`. The screen says those words. A code the catalogue has
 * no words for is read as [UNKNOWN_LABEL], so `Ch9S2` can never reach a sentence.
 *
 * Which season is the current one is never decided here: only the reply says
 * that (see `SpriteCatalog`). This file only gives a season its name.
 *
 * One name is not the catalogue's: the season he plays now. He calls it Infinite
 * Season 1, and the game's Battle Pass catalogue uses that name for season 44.
 * The alias is kept as a name for the season whose own words say `Chapter 8
 * Season 1`, so it renames that one season and can never rename a new one, and
 * it never decides which season is current. No code is compared with a typed-in
 * string, so a season nobody has seen yet is named from its own reply.
 */
object SpriteSeasons {

    /** The season he plays now, in the game's own name. */
    const val CURRENT_NAME = "Infinite Season 1"

    /** Said only when the catalogue gives no words for a season. */
    const val UNKNOWN_LABEL = "Another season"

    /**
     * The names he says, keyed by the season's own words from the reply. Only a
     * name lives here; the current season still comes from the reply's marker.
     */
    private val NAMES_HE_SAYS: Map<String, String> = mapOf(
        "chapter 8 season 1" to CURRENT_NAME
    )

    /** The words one season is known by. `released` wins, then the code is spelled out. */
    fun label(code: String?, released: String?): String = when {
        !released.isNullOrBlank() -> released.trim()
        code.isNullOrBlank() -> UNKNOWN_LABEL
        else -> words(code)
    }

    /**
     * The season's name as he says it: a season the reply words as `Chapter 8
     * Season 1` is Infinite Season 1; every other season says the catalogue's own
     * words, and a season with no words is [UNKNOWN_LABEL]. An unknown code is
     * never a code in a sentence and never an error.
     */
    fun gameName(code: String?, released: String?): String {
        val known = label(code, released)
        return NAMES_HE_SAYS[known.lowercase(Locale.US)] ?: known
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
