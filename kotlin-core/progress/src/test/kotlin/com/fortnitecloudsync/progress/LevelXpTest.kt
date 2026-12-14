package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The next-level line, checked against his own two reads.
 *
 * Both reads are real. At level 20 he was at 78,025 XP and the level rose to 21,
 * so 80,000 - 78,025 = 1,975 was left. At level 22 he is at 40,602 XP, so
 * 80,000 - 40,602 = 39,398 is left.
 */
class LevelXpTest {

    @Test
    fun at_level_20_with_78_025_the_line_says_1_975_to_level_21() {
        assertEquals(
            "1,975 XP to level 21. A level costs 80,000 XP this season. That is this app's own reference figure, not Epic's.",
            LevelXp.line(level = 20, xp = 78025, seasonNumber = 44)
        )
    }

    @Test
    fun at_level_22_with_40_602_the_line_says_39_398_to_level_23() {
        assertEquals(
            "39,398 XP to level 23. A level costs 80,000 XP this season. That is this app's own reference figure, not Epic's.",
            LevelXp.line(level = 22, xp = 40602, seasonNumber = 44)
        )
    }

    @Test
    fun the_cost_is_a_per_season_constant() {
        assertEquals(80000, LevelXpCost.of(44))
        assertNull("a season with no cost has no line", LevelXpCost.of(45))
        assertNull(LevelXpCost.of(null))
    }

    @Test
    fun a_missing_or_mismatched_season_says_no_line() {
        assertEquals("", LevelXp.line(level = 22, xp = 40602, seasonNumber = 45))
        assertEquals("", LevelXp.line(level = 22, xp = 40602, seasonNumber = null))
    }

    @Test
    fun a_missing_level_or_xp_says_no_line() {
        assertEquals("", LevelXp.line(level = null, xp = 40602, seasonNumber = 44))
        assertEquals("", LevelXp.line(level = 22, xp = null, seasonNumber = 44))
    }

    @Test
    fun a_read_that_does_not_fit_the_flat_rule_says_the_number_is_unknown() {
        // The level should have risen at 80,000 XP, so the rule does not hold here.
        assertEquals(
            LevelXpText.UNKNOWN,
            LevelXp.line(level = 22, xp = 80000, seasonNumber = 44)
        )
        assertEquals(
            LevelXpText.UNKNOWN,
            LevelXp.line(level = 22, xp = 90000, seasonNumber = 44)
        )
        assertEquals(
            LevelXpText.UNKNOWN,
            LevelXp.line(level = 22, xp = -1, seasonNumber = 44)
        )
    }

    @Test
    fun the_log_line_carries_every_read_and_the_words_the_screen_says() {
        assertEquals(
            "Progress: book_level 22, book_xp 40,602, season 44. " +
                "39,398 XP to level 23. A level costs 80,000 XP this season. That is this app's own reference figure, not Epic's.",
            LevelXp.logLine(22, 40602, 44)
        )
        // A read with no numbers is still logged, so the gap in the history is visible.
        assertEquals(
            "Progress: book_level 22, book_xp missing, season 44.",
            LevelXp.logLine(22, null, 44)
        )
    }
}
