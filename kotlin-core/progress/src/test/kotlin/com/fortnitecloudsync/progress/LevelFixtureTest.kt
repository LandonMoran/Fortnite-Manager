package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The level and the XP, from a profile fixture.
 *
 * The numbers may never be stated unless the athena profile carries them. The
 * fixture is the shape his own QueryProfile answer has.
 */
class LevelFixtureTest {

    private fun profile(attributes: String) =
        """{"profileChanges":[{"profile":{"items":{},"stats":{"attributes":{$attributes}}}}]}"""

    @Test
    fun theFixtureProfileGivesTheLevelAndTheXpLeft() {
        val progress = AthenaProgress.parse(
            profile(
                """"level":23,"xp":40602,"book_level":23,"book_xp":40602,"accountLevel":500,"season_num":44,"book_purchased":true,"season":{"numWins":1}"""
            )
        )

        assertEquals(23, progress?.level)
        assertEquals(23, progress?.bookLevel)
        assertEquals(40602, progress?.bookXp)
        assertEquals("Level 23", progress?.level?.let { ProgressText.level(it) })
        assertEquals(
            "39,398 XP to level 24. A level costs 80,000 XP this season. That is this app's own reference figure, not Epic's.",
            progress?.nextLevelText
        )
    }

    @Test
    fun aProfileWithNoLevelSaysNoLevel() {
        val progress = AthenaProgress.parse(
            profile(""""book_xp":40602,"season_num":44""")
        )
        assertNull(progress?.level)
        assertNull(progress?.bookLevel)
        assertEquals("", progress?.nextLevelText)
    }

    @Test
    fun theXpArithmeticIsPinnedAtTheLevelBoundary() {
        assertEquals(
            "1,975 XP to level 21. A level costs 80,000 XP this season. That is this app's own reference figure, not Epic's.",
            LevelXp.line(20, 78_025, 44)
        )
        assertEquals(LevelXpText.UNKNOWN, LevelXp.line(20, 80_000, 44))
    }

    @Test
    fun aSeasonWithNoKnownCostSaysNothing() {
        assertEquals("", LevelXp.line(23, 40_602, 99))
    }
}
