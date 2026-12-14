package com.fortnitecloudsync.progress

import java.util.Locale

/**
 * Every line the Sprites screen says, in one place, so the tests can read them.
 *
 * The Sprite facts come from the Sprite service ([SpriteCatalog]); the three
 * closing lines are the wiki's, because the service says nothing about Sprite XP
 * totals, what a Gizmo is, or how mastery changes a summon.
 *
 * The screen is a reference list, not his collection: Epic keeps Sprite
 * ownership, Sprite Dust and Gizmos in the Magpie inventory, which the profiles
 * this app reads (athena, common_core, collections) do not carry. So the screen
 * says what it cannot read.
 */
object SpritesText {

    /** The heading over the season's list, under his own Sprites. */
    const val SEASON_HEADING = "This season's Sprites"

    /**
     * Said above the season's list. It is true: his own Sprites are read from his
     * account, and this list is the service's list of the season's Sprites.
     *
     * The old line here said Epic did not publish his Sprite collection, so the
     * list was "not yours". That was false: his collection is read from the
     * Sprite service in this same tab, and the false line is what he heard when
     * that read failed.
     */
    const val UNREADABLE =
        "This list is the Sprite service's list of this season's Sprites. Your own " +
            "Sprites, above, are read from your Epic account."

    /** The same note when his own Sprites are not on screen, so it claims nothing above. */
    const val SEASON_ONLY =
        "This list is the Sprite service's list of this season's Sprites."

    /**
     * The note above the season's list. It only mentions his own Sprites when
     * they are on the screen; after a failed read it says nothing about them.
     */
    fun referenceLine(ownShown: Boolean): String = if (ownShown) UNREADABLE else SEASON_ONLY

    /** Said when the one call failed. The list stays empty, and no claim is made. */
            const val FAILED = "The Sprite list did not load. Press Refresh in this tab."

    /** Said while the one call runs. */
    const val READING = "Reading the Sprite list."

    /**
     * How many Sprites this season holds, counted from the reply.
     *
     * The season name is the one the reply gave, in the reply's own words. No
     * season name is typed here: with no name the line says `this season`, so a
     * season the app never read is never said.
     */
    fun countLine(count: Int, season: String?): String {
        val where = season?.trim()?.takeIf { it.isNotEmpty() }?.let { "in $it" } ?: "this season"
        return if (count == 1) "1 Sprite $where." else "$count Sprites $where."
    }

    /**
     * One card, in one breath:
     * `Nox, Legendary. All cooldown and recharge times are reduced! Reduction
     * increases with each Level Up! Ability Nox Haste, with levels 1 to 5.
     * Starter Sprite. Summon cost 100 Sprite Dust.`
     *
     * The perk and the variant share one sentence, and a number of the perk's
     * scaling is never read out: the reply gives values but not their unit.
     */
    fun card(sprite: SpriteCard): String {
        val parts = ArrayList<String>()
        parts.add("${sprite.name}, ${sprite.rarity}.")
        if (sprite.description.isNotBlank()) parts.add(sentence(sprite.description))
        ability(sprite)?.let { parts.add(it) }
        if (sprite.isStarter) parts.add("Starter Sprite.")
        parts.add(costLine(sprite.summonCost))
        return parts.joinToString(" ")
    }

    /** The perk's name and its levels, then the Infinite variant and its level. */
    private fun ability(sprite: SpriteCard): String? {
        val pieces = ArrayList<String>()
        val perk = sprite.perkName?.takeIf { it.isNotBlank() }
        if (perk != null) {
            pieces.add(
                if (sprite.lastLevel > 1) "Ability $perk, with levels 1 to ${sprite.lastLevel}"
                else "Ability $perk"
            )
        }
        val variant = sprite.variantName?.takeIf { it.isNotBlank() }
        val level = sprite.variantLevel
        // A variant that needs level 1 is open from the start, so its level is
        // not worth a sentence.
        if (variant != null && level != null && level > 1) {
            pieces.add("$variant needs level $level")
        }
        if (pieces.isEmpty()) return null
        return pieces.joinToString("; ") + "."
    }

    /** Epic's own words, with a full stop when the reply ends without one. */
    private fun sentence(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return trimmed
        return if (trimmed.last() in ".!?") trimmed else "$trimmed."
    }

    /** `100 Sprite Dust`, or `1,250 Sprite Dust`. */
    fun cost(value: Int): String = "${grouped(value)} Sprite Dust"

    /**
     * Said when the reply named no summon cost. It never says the Sprite is free
     * and never says zero, because the reply did not say either.
     */
    const val COST_UNKNOWN = "Summon cost not known."

    /**
     * The whole summon line: `Summon cost 100 Sprite Dust.` for a cost the reply
     * named, and [COST_UNKNOWN] when it named none. A real 0 says `0`.
     */
    fun costLine(value: Int?): String =
        if (value == null) COST_UNKNOWN else "Summon cost ${cost(value)}."

    /**
     * The line under `How Sprites level up`.
     *
     * The ceiling is said only when the read gave it: [levelCap] is the top level
     * the catalogue's own perk data names. With no cap the line says the ceiling
     * is not known, and it never says 5. No reply carries the XP a level costs,
     * so no XP number is said at all.
     */
    fun levels(levelCap: Int?): String = if (levelCap != null && levelCap > 1) {
        "Every Sprite has $levelCap levels, from the Sprite service's own data. " +
            "The Sprite service does not say how much Sprite XP each level needs, so " +
            "no XP number is said."
    } else {
        "The Sprite service did not say how many levels a Sprite has, so this app " +
            "does not say a number. The Sprite service does not say how much Sprite XP " +
            "each level needs, so no XP number is said."
    }

    /**
     * What Sprite Dust is, and how a mastery changes it.
     *
     * This is the app's own reference note. `half` is not in any reply, so the
     * note says where it comes from instead of reading as Epic's answer.
     */
    const val DUST = "This app's own reference note, not Epic's: Sprite Dust is what " +
        "you spend to summon a Sprite. A mastered Sprite costs half as much to summon."

    /**
     * What a Gizmo is, and when it ends. This is the app's own reference note, not
     * a fact from a reply, so it says so.
     */
    const val GIZMOS = "This app's own reference note, not Epic's: a Gizmo is a one-use " +
        "item. Hold the pickaxe button to open the Gizmo wheel. A Gizmo expires at the " +
        "end of the season."

    fun grouped(value: Int): String = String.format(Locale.US, "%,d", value)
}
