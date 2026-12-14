package com.fortnitecloudsync.sprites

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A sprite line says the mastery the inventory sent, and never a guessed one. */
class SpriteLineTruthTest {

    @Test
    fun the_mastery_comes_from_the_flag_alone() {
        // The flag is the `ml` field. A level the app worked out of XP never
        // becomes a mastery claim, so a sprite the reply calls unmastered says so.
        val line = SpritesText.sprite("Nox", 5, false, 5)
        assertTrue(line, line.contains("not mastered"))
        assertFalse(line, line.contains(", mastered"))
        assertFalse(line, line.contains("mastery not read"))
    }

    @Test
    fun a_sprite_below_the_top_level_keeps_its_own_flag() {
        assertTrue(SpritesText.sprite("Nox", 2, false).contains("not mastered"))
        assertTrue(SpritesText.sprite("Nox", 2, true).contains("mastered"))
        assertTrue(SpritesText.sprite("Nox", null, null).contains("mastery not read"))
    }

    @Test
    fun the_top_level_is_said_only_when_the_read_gave_it() {
        val without = SpritesText.sprite("Nox", 3, false, null)
        assertFalse("a top level the reply did not send: $without", without.contains(" of "))
        assertTrue(SpritesText.sprite("Nox", 3, false, 5).contains("level 3 of 5"))
    }
}
