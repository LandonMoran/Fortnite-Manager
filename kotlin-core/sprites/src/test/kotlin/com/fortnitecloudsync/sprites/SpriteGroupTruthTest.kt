package com.fortnitecloudsync.sprites

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A Sprite the catalogue did not name is never called a Sprite Epic dropped.
 *
 * A catalogue that never answered says nothing about it, and a catalogue that
 * answered but missed the name is no proof that the list changed either. Both
 * cases say the same true thing: the catalogue did not name it.
 */
class SpriteGroupTruthTest {

    private val sprite = SpriteFact(
        key = "Nox",
        name = "Nox",
        level = 1,
        mastered = false,
        seasonCode = null,
        seasonLabel = null,
        dexNumber = null
    )

    private fun reading(catalogueRead: Boolean) = SpriteReading(
        sprites = listOf(sprite),
        dust = null,
        starter = null,
        catalogueRead = catalogueRead
    )

    @Test
    fun a_catalogue_that_never_answered_is_not_called_a_dropped_sprite() {
        val groups = SpriteViews.groups(reading(catalogueRead = false))
        val heading = groups.single().heading
        assertTrue("the true label was not used: $heading", heading.contains(SpritesText.CATALOGUE_UNKNOWN_GROUP))
        assertFalse("Epic was blamed for a list it never sent: $heading", heading.contains("no longer", ignoreCase = true))
    }

    @Test
    fun a_catalogue_that_answered_and_missed_a_name_still_blames_no_one() {
        val groups = SpriteViews.groups(reading(catalogueRead = true))
        val heading = groups.single().heading
        assertEquals(
            SpritesText.groupHeading(SpritesText.CATALOGUE_UNKNOWN_GROUP, 1),
            heading
        )
        assertFalse("Epic was said to drop a Sprite it only did not name: $heading", heading.contains("no longer", ignoreCase = true))
        assertEquals(
            "Nox, level 1, worked out by this app from the Sprite XP it read, not mastered.",
            groups.single().sprites.single().sentence
        )
    }
}
