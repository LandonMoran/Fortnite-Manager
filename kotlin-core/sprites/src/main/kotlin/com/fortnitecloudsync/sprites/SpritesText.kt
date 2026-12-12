package com.fortnitecloudsync.sprites

import java.util.Locale

/** Every sentence the Sprites screen says about his own Sprites. */
object SpritesText {

    /** Said when there is no sign-in to send. */
    const val NOT_SIGNED_IN = "Sign in to Epic, then open the Sprites tab."

    /** One sentence for any refused or unreadable call. It says what to do next. */
    const val FAILED = "Epic did not answer for your Sprites. Try again later."

    /** A real answer with no Sprite in it. */
    const val EMPTY = "You own no Sprites yet."

    /** The heading over his own Sprites, with the count that was read. */
    fun ownedHeading(count: Int): String = when (count) {
        0 -> "Sprites you own, none"
        1 -> "Sprites you own, 1 Sprite"
        else -> "Sprites you own, $count Sprites"
    }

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
        when (mastered) {
            true -> parts.add("mastered")
            false -> parts.add("not mastered")
            null -> parts.add("mastery not read")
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
