package com.fortnitecloudsync.sprites

import org.junit.Assert.assertEquals
import org.junit.Test

/** The wiki's Chapter 7 curve, and the level each XP value is said as. */
class SpriteLevelsTest {

    @Test
    fun the_curve_steps_add_up_to_the_total_the_wiki_gives() {
        assertEquals(4_250, SpriteLevels.XP_PER_LEVEL.sum())
        assertEquals(listOf(450, 600, 1_100, 2_100), SpriteLevels.XP_PER_LEVEL)
    }

    @Test
    fun the_xp_to_reach_a_level_is_the_running_sum() {
        assertEquals(listOf(0, 450, 1_050, 2_150, 4_250), SpriteLevels.XP_TO_REACH)
        // Five thresholds, and no constant in the app says that number to him.
        assertEquals(5, SpriteLevels.XP_TO_REACH.size)
    }

    @Test
    fun each_step_is_the_exact_threshold() {
        assertEquals(1, SpriteLevels.level(0))
        assertEquals(1, SpriteLevels.level(449))
        assertEquals(2, SpriteLevels.level(450))
        assertEquals(2, SpriteLevels.level(1_049))
        assertEquals(3, SpriteLevels.level(1_050))
        assertEquals(3, SpriteLevels.level(2_149))
        assertEquals(4, SpriteLevels.level(2_150))
        assertEquals(4, SpriteLevels.level(4_249))
        assertEquals(5, SpriteLevels.level(4_250))
        assertEquals(5, SpriteLevels.level(9_000))
    }

    @Test
    fun a_his_sprite_at_zero_xp_is_level_one() {
        // The ceiling is said only when the catalogue gave it. Without it the
        // line says the level and no top level at all.
        assertEquals(
            "Water Sprite, level 1, $WORKED_OUT, not mastered.",
            SpritesText.sprite("Water Sprite", 1, false)
        )
        assertEquals(
            "Water Sprite, level 1 of 4, $WORKED_OUT, not mastered.",
            SpritesText.sprite("Water Sprite", 1, false, 4)
        )
    }

    private companion object {
        /** The app's own words for where a Sprite's level comes from. */
        const val WORKED_OUT = "worked out by this app from the Sprite XP it read"
    }
}
