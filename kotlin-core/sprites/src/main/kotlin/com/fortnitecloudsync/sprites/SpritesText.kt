package com.fortnitecloudsync.sprites

import java.util.Locale

/** Every sentence the Sprites screen says about his own Sprites. */
object SpritesText {

    /** Said when there is no sign-in to send. */
    const val NOT_SIGNED_IN = "Sign in to Epic, then open the Sprites tab."

    /**
     * Said when the Sprites service gave no readable answer. It says the true
     * reason and never claims that his Sprites cannot be read from his account:
     * they are read from it, and this sentence is about one failed call.
     */
    const val FAILED = "The Sprites service did not answer. Try again later."

    /** The token call itself could not be made: no answer at all. */
    const val TOKEN_UNANSWERED = "Epic could not be reached for the Sprite token. It will try again."

    /** Epic refused the Sprite token itself. */
    const val TOKEN_REFUSED = "Epic did not accept the Sprite token. It will try again."

    /** The token call answered, but it carried no token. */
    const val NO_TOKEN = "Epic sent no Sprite token. It will try again."

    /** The token was accepted, and the inventory call still failed. */
    const val SERVICE_UNANSWERED =
        "Your Sprites did not load. The Sprites service will be tried again."

    /** The true note under the season's free list, in place of the old false claim. */
    const val SEASON_REFERENCE =
        "Your own Sprites, above, are read from your Epic account. This list is the " +
            "Sprite service's list of this season's Sprites."

    /** One true sentence for a refused token call, by its status. */
    fun refused(status: Int?): String = when (status) {
        401, 403, 400 -> TOKEN_REFUSED
        else -> FAILED
    }

    /** One true sentence for a refused inventory call, by its status. */
    fun refusedInventory(status: Int?): String = when (status) {
        401, 403 -> TOKEN_REFUSED
        else -> SERVICE_UNANSWERED
    }

    /** A real answer with no Sprite in it. */
    const val EMPTY = "You own no Sprites yet."

    /** The heading when the catalogue could not say which season a Sprite came from. */
    const val PLAIN_HEADING = "Your Sprites."

    /** The heading of the all-seasons view. */
    const val ALL_HEADING = "Your Sprites, all seasons."

    /** The one control, named for what it does next. */
    const val SHOW_ALL = "Show all my Sprites, including past seasons"

    /** The same control when every season is already on screen. */
    const val SHOW_SEASON = "Show only this season's Sprites"

    /** The last group: a Sprite key the catalogue answered about and does not list. */
    const val UNLISTED_GROUP = "Sprites Epic no longer lists"

    /**
     * The same group when the catalogue never answered: the app knows nothing
     * about the Sprite's season, so it must not claim Epic dropped it.
     */
    const val CATALOGUE_UNKNOWN_GROUP = "Sprites the catalogue did not name"

    /** `Your Sprites, Infinite Season 1.` */
    fun heading(seasonName: String): String = "Your Sprites, ${seasonName.trim().trimEnd('.')}."

    /** The heading over his own Sprites when the season is not known. */
    fun plainHeading(): String = PLAIN_HEADING

    /**
     * `2 of the season's 10.` The first number is what he owns from this season,
     * the second is how many the catalogue lists for it.
     */
    fun seasonCount(owned: Int, total: Int?): String = when {
        total == null -> "$owned of the season's Sprites."
        total == 1 -> "$owned of the season's 1 Sprite."
        else -> "$owned of the season's $total."
    }

    /** `2 Sprites.` Said when the season is not known, so no season is claimed. */
    fun totalCount(count: Int): String = "$count " + if (count == 1) "Sprite." else "Sprites."

    /** The all-seasons view: `2 Sprites in 1 group.` or `2 Sprites in 2 groups.` */
    fun allCount(count: Int, groups: Int): String = when {
        count == 0 -> "No Sprites."
        groups == 1 -> "$count " + (if (count == 1) "Sprite in 1 group." else "Sprites in 1 group.")
        else -> "$count Sprites in $groups groups."
    }

    /** `Chapter 7 Season 3, 3 Sprites` */
    fun groupHeading(label: String, count: Int): String = "${label.trim()}, ${countSprites(count)}"

    /** `1 Sprite` or `3 Sprites` */
    fun countSprites(count: Int): String = "$count " + if (count == 1) "Sprite" else "Sprites"

    /** One line that keeps his Sprites of other seasons from being invisible. */
    fun others(count: Int): String =
        if (count == 1) "You own 1 Sprite from another season."
        else "You own $count Sprites from other seasons."

    /**
     * One owned Sprite in one sentence: its name, its level, and whether it is
     * mastered. `Water Sprite, level 1 of 5, not mastered.`
     */
    fun sprite(name: String, level: Int?, mastered: Boolean?): String {
        val parts = ArrayList<String>()
        parts.add(name)
        if (level != null) {
            parts.add("level $level of ${SpriteLevels.MAX_LEVEL}")
        } else {
            parts.add("level not read")
        }
        // A Sprite at the top level is mastered. Saying `level 5 of 5` and `not
        // mastered` in one breath was the line contradicting itself.
        val atTop = level != null && level >= SpriteLevels.MAX_LEVEL
        when {
            atTop || mastered == true -> parts.add("mastered")
            mastered == false -> parts.add("not mastered")
            else -> parts.add("mastery not read")
        }
        return parts.joinToString(", ") + "."
    }

    /** `210 Sprite Dust.` */
    fun dust(value: Int): String = "${grouped(value)} Sprite Dust."

    /** `Your starter Sprite is the Fire Sprite.`, or `Your starter Sprite is Nox.` */
    fun starter(name: String): String =
        "Your starter Sprite is " + if (name.endsWith("Sprite")) "the $name." else "$name."

    fun grouped(value: Int): String = String.format(Locale.US, "%,d", value)
}
