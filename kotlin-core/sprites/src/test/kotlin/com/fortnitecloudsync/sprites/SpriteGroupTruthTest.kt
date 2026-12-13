package com.fortnitecloudsync.sprites

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A Sprite with no season is only "no longer listed" when the catalogue answered.
 * A catalogue that never answered says nothing about it.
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
        val groups = SpriteViews.all(reading(catalogueRead = false))
        val heading = groups.single().heading
        assertTrue("the dropped label was used: $heading", heading.contains(SpritesText.CATALOGUE_UNKNOWN_GROUP))
        assertFalse("Epic was blamed for a list it never sent: $heading", heading.contains("no longer lists"))
    }

    @Test
    fun a_catalogue_that_answered_still_names_the_sprites_it_no_longer_lists() {
        val groups = SpriteViews.all(reading(catalogueRead = true))
        assertEquals(
            SpritesText.groupHeading(SpritesText.UNLISTED_GROUP, 1),
            groups.single().heading
        )
    }
}
