package com.fortnitecloudsync.sprites

import java.util.Locale

/** One group of his Sprites under the heading he hears, one Chapter and Season. */
data class SpriteGroup(val heading: String, val sprites: List<SpriteFact>)

/**
 * His Sprites, every one he owns, in groups by Chapter and Season.
 *
 * There is no filter and no second view. The tab opens on every Sprite he owns,
 * so nothing he has is behind a control he must find first.
 *
 * A group is one season code from the reply, and its heading is the catalogue's
 * own words for that season, such as `Chapter 7 Season 3`. The newest season comes
 * first, by the catalogue's own dex numbers, so no order is typed in here. When
 * the reply gives no words, the code is spelled out; a code of no known shape
 * reads as [SpriteSeasons.UNKNOWN_LABEL], never as the code.
 *
 * A Sprite the catalogue did not name keeps its place in the last group. That
 * group never says Epic dropped the Sprite: a catalogue that did not answer says
 * nothing about it, and a missing name is not proof that a list changed.
 */
object SpriteViews {

    /** Every Sprite he owns, grouped. An empty read gives an empty list. */
    fun groups(reading: SpriteReading): List<SpriteGroup> {
        val grouped = LinkedHashMap<String, MutableList<SpriteFact>>()
        val unnamed = ArrayList<SpriteFact>()
        for (sprite in reading.sprites) {
            val code = sprite.seasonCode?.trim()
            if (code.isNullOrBlank()) {
                unnamed.add(sprite)
            } else {
                grouped.getOrPut(code.uppercase(Locale.US)) { ArrayList() }.add(sprite)
            }
        }
        val groups = ArrayList<SpriteGroup>()
        val order = grouped.entries.sortedByDescending { entry ->
            entry.value.mapNotNull { it.dexNumber }.maxOrNull() ?: Int.MIN_VALUE
        }
        for ((code, sprites) in order) {
            val label = sprites.asSequence()
                .mapNotNull { it.seasonLabel?.trim() }
                .firstOrNull { it.isNotEmpty() }
                ?: SpriteSeasons.label(code, null)
            groups.add(SpriteGroup(SpritesText.groupHeading(label, sprites.size), sprites))
        }
        if (unnamed.isNotEmpty()) {
            groups.add(
                SpriteGroup(
                    SpritesText.groupHeading(SpritesText.CATALOGUE_UNKNOWN_GROUP, unnamed.size),
                    unnamed
                )
            )
        }
        return groups
    }
}
