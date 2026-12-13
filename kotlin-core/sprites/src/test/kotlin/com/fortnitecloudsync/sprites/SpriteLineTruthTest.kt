package com.fortnitecloudsync.sprites

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A sprite line must not say a top level and `not mastered` in one breath. */
class SpriteLineTruthTest {

    @Test
    fun a_sprite_at_the_top_level_is_not_called_not_mastered() {
        val line = SpritesText.sprite("Nox", SpriteLevels.MAX_LEVEL, false)
        assertTrue(line.contains("mastered"))
        assertFalse("the line contradicts itself: $line", line.contains("not mastered"))
        assertFalse(line.contains("mastery not read"))
    }

    @Test
    fun a_sprite_below_the_top_level_keeps_its_own_flag() {
        assertTrue(SpritesText.sprite("Nox", 2, false).contains("not mastered"))
        assertTrue(SpritesText.sprite("Nox", 2, true).contains("mastered"))
        assertTrue(SpritesText.sprite("Nox", null, null).contains("mastery not read"))
    }
}
