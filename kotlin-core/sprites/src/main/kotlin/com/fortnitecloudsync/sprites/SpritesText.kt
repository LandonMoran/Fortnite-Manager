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

    /** The service refused the action itself; a new sign-in cannot fix it. */
    const val ACTION_REFUSED =
        "The Sprites service refused the action. A new sign-in will not help."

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
        401, 400 -> TOKEN_REFUSED
        403 -> ACTION_REFUSED
        else -> FAILED
    }

    /** One true sentence for a refused inventory call, by its status. */
    fun refusedInventory(status: Int?): String = when (status) {
        401 -> TOKEN_REFUSED
        403 -> ACTION_REFUSED
        else -> SERVICE_UNANSWERED
    }

    /** A real answer with no Sprite in it. */
    const val EMPTY = "You own no Sprites yet."

    /** The heading of his own Sprites, which are always grouped, never filtered. */
    const val HEADING = "Your Sprites, grouped by Chapter and Season."

    /**
     * The last group: a Sprite the catalogue did not name, or did not answer
     * about at all. It is never called a Sprite Epic dropped: a missing name is
     * not proof that the list changed, and a catalogue that did not answer says
     * nothing about his Sprites.
     */
    const val CATALOGUE_UNKNOWN_GROUP = "Sprites the catalogue did not name"

    /** `2 Sprites in 1 group.` or `2 Sprites in 2 groups.` */
    fun allCount(count: Int, groups: Int): String = when {
        count == 0 -> "No Sprites."
        groups == 1 -> "$count " + (if (count == 1) "Sprite in 1 group." else "Sprites in 1 group.")
        else -> "$count Sprites in $groups groups."
    }

    /** `Chapter 7 Season 3, 3 Sprites` */
    fun groupHeading(label: String, count: Int): String = "${label.trim()}, ${countSprites(count)}"

    /** `1 Sprite` or `3 Sprites` */
    fun countSprites(count: Int): String = "$count " + if (count == 1) "Sprite" else "Sprites"

    /**
     * One owned Sprite in one sentence: its name, its level, and whether it is
     * mastered. `Water Sprite, level 1 of 5, worked out by this app from the
     * Sprite XP it read, not mastered.` The `of 5` is said only when the
     * catalogue's own perk data names the top level; with no cap the line is
     * `Water Sprite, level 1, worked out by this app from the Sprite XP it read,
     * not mastered.`
     *
     * The level is the app's own arithmetic on a typed XP table, so the words say
     * who worked it out. It is said once, and the level is never dropped.
     */
    fun sprite(name: String, level: Int?, mastered: Boolean?, levelCap: Int? = null): String {
        val parts = ArrayList<String>()
        // A row never starts with a comma and never says a raw key: a Sprite with
        // no name the catalogue gave is said as a plain Sprite.
        parts.add(name.trim().ifBlank { "A Sprite" })
        // The ceiling is said only when the catalogue's own perk data gave it.
        // A typed-in 5 was a number the app was never sent.
        when {
            level == null -> parts.add("level not read")
            levelCap != null && levelCap > 1 -> parts.add("level $level of $levelCap, $WORKED_OUT")
            else -> parts.add("level $level, $WORKED_OUT")
        }
        // Mastery is the `ml` flag the inventory sends. It is never inferred.
        when (mastered) {
            true -> parts.add("mastered")
            false -> parts.add("not mastered")
            else -> parts.add("mastery not read")
        }
        return parts.joinToString(", ") + "."
    }

    /**
     * The source of a Sprite's level, in the sprite line's own words. The level is
     * the app's arithmetic on the typed XP table, so it is never said as Epic's.
     */
    private const val WORKED_OUT = "worked out by this app from the Sprite XP it read"

    /** The level ceiling was not in the reply, so the app says no number. */
    const val CEILING_UNKNOWN =
        "The Sprite service did not say how many levels a Sprite has, so this app " +
            "does not say a number."

    /** No reply carries the XP a level costs, so no XP number is spoken. */
    const val XP_UNKNOWN =
        "The Sprite service does not say how much Sprite XP each level needs, so no " +
            "XP number is said."

    /** `210 Sprite Dust.` */
    fun dust(value: Int): String = "${grouped(value)} Sprite Dust."

    /** `Your starter Sprite is the Fire Sprite.`, or `Your starter Sprite is Nox.` */
    fun starter(name: String): String =
        "Your starter Sprite is " + if (name.endsWith("Sprite")) "the $name." else "$name."

    fun grouped(value: Int): String = String.format(Locale.US, "%,d", value)
}
