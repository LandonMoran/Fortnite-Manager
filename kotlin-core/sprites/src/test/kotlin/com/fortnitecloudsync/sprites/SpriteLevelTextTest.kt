package com.fortnitecloudsync.sprites

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Sprite level ceiling and the XP steps come from the read, never from a
 * number typed into the app.
 *
 * The inventory sends `xp` and `ml`. The catalogue's own perk data may name the
 * top level; when it does the line says it, and when it does not the line says
 * the ceiling is not known. No reply carries the XP a level costs, so no XP
 * number is said at all.
 */
class SpriteLevelTextTest {

    @Test
    fun a_ceiling_from_the_catalogue_is_said() {
        assertEquals(
            "Water Sprite, level 1 of 5, $WORKED_OUT, not mastered.",
            SpritesText.sprite("Water Sprite", 1, false, levelCap = 5)
        )
    }

    @Test
    fun no_ceiling_says_the_level_and_no_top_level() {
        val line = SpritesText.sprite("Water Sprite", 4, false, levelCap = null)
        assertEquals("Water Sprite, level 4, $WORKED_OUT, not mastered.", line)
        assertFalse("a ceiling the read did not send: $line", line.contains("of 5"))
        assertFalse(line, line.contains("of"))
    }

    @Test
    fun a_single_level_perk_is_no_ceiling() {
        val line = SpritesText.sprite("Nox", 2, true, levelCap = 1)
        assertEquals("Nox, level 2, $WORKED_OUT, mastered.", line)
    }

    @Test
    fun the_level_says_this_app_worked_it_out_from_the_read_xp() {
        // The reply carries XP and no steps, so the level is the app's own
        // arithmetic on a typed table. The line says so once, and keeps the level.
        val line = SpritesText.sprite("Water Sprite", 3, false, levelCap = 5)
        assertTrue(line, line.contains("level 3 of 5"))
        assertTrue(line, line.contains(WORKED_OUT))
        assertEquals(
            "the source of the level is said once: $line",
            1,
            line.split(WORKED_OUT).size - 1
        )
        // A level the reply did not give says so, and claims no source.
        assertFalse(
            "a missing level claims a worked-out level: " + SpritesText.sprite("Nox", null, false),
            SpritesText.sprite("Nox", null, false).contains(WORKED_OUT)
        )
    }

    private companion object {
        /** The app's own words for where a Sprite's level comes from. */
        const val WORKED_OUT = "worked out by this app from the Sprite XP it read"
    }

    @Test
    fun the_unknown_lines_name_no_number() {
        assertFalse(SpritesText.CEILING_UNKNOWN, SpritesText.CEILING_UNKNOWN.contains("5 levels"))
        assertFalse(SpritesText.XP_UNKNOWN, SpritesText.XP_UNKNOWN.contains("2,100"))
        assertTrue(SpritesText.XP_UNKNOWN, SpritesText.XP_UNKNOWN.contains("no XP number is said"))
    }
}
