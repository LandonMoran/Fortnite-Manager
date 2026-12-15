package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.BrPlaylist
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private fun pairOf(
    code: String,
    tag: String,
    experience: String = BattleRoyale.GAME_BR
) = BrPlaylist(
    mnemonic = code,
    title = "",
    productTag = tag,
    parentExperience = experience,
    experience = experience
)

/** The mode-level Ranked switch: one state for a whole game and play type. */
class ModeSwitchPerModeTest {

    @Before
    fun remember_live_codes() {
        BattleRoyaleModes.reset()
        BattleRoyaleModes.remember(
            listOf(
                pairOf("playlist_defaultsolo", "Product.BR.Build.Solo"),
                pairOf("playlist_defaultduo", "Product.BR.Build.Duo"),
                pairOf("playlist_defaulttrios", "Product.BR.Build.Trio"),
                pairOf("playlist_defaultsquad", "Product.BR.Build.Squad"),
                pairOf("playlist_habanerosolo", "Product.BR.Habanero.Build.Solo"),
                pairOf("playlist_habaneroduo", "Product.BR.Habanero.Build.Duo"),
                pairOf("playlist_habanerotrio", "Product.BR.Habanero.Build.Trio"),
                pairOf("playlist_habanerosquad", "Product.BR.Habanero.Build.Squad"),
                pairOf("playlist_nobuildbr_solo", "Product.BR.NoBuild.Solo"),
                pairOf("playlist_nobuildbr_duo", "Product.BR.NoBuild.Duo"),
                pairOf("playlist_nobuildbr_trio", "Product.BR.NoBuild.Trio"),
                pairOf("playlist_nobuildbr_squad", "Product.BR.NoBuild.Squad"),
                pairOf("playlist_nobuildbr_habanero_solo", "Product.BR.Habanero.NoBuild.Solo"),
                pairOf("playlist_nobuildbr_habanero_duo", "Product.BR.Habanero.NoBuild.Duo"),
                pairOf("playlist_nobuildbr_habanero_squad", "Product.BR.Habanero.NoBuild.Squad"),
                pairOf(
                    "playlist_forbiddenfruitoldnobuildbrsolo",
                    "Product.ForbiddenFruit.NoBuild",
                    BattleRoyale.GAME_BLITZ
                ),
                pairOf(
                    "playlist_forbiddenfruitoldnobuildbrduo",
                    "Product.ForbiddenFruit.NoBuild",
                    BattleRoyale.GAME_BLITZ
                ),
                pairOf(
                    "playlist_forbiddenfruitoldnobuildbrsquad",
                    "Product.ForbiddenFruit.NoBuild",
                    BattleRoyale.GAME_BLITZ
                ),
                pairOf(
                    "playlist_forbiddenfruitoldnobuildbrstack",
                    "Product.ForbiddenFruit.NoBuild",
                    BattleRoyale.GAME_BLITZ
                )
            )
        )
    }

    @After
    fun forget() {
        BattleRoyaleModes.reset()
    }

    @Test
    fun one_switch_covers_every_team_size_of_the_mode() {
        val squad = BattleRoyale.pair(BattleRoyale.GAME_BR, BattleRoyaleMode.BUILD, TeamSize.SQUAD)!!
        val solo = BattleRoyale.pair(BattleRoyale.GAME_BR, BattleRoyaleMode.BUILD, TeamSize.SOLO)!!

        assertEquals("Battle Royale, Build, Squad, Ranked", BattleRoyale.flipRanked(squad))
        assertTrue("the switch stays on for Solo", RankedChoice.isOn(solo))
        assertEquals("playlist_habanerosolo", BattleRoyale.forSwitch(solo, RankedChoice.isOn(solo)).code)
    }

    @Test
    fun zero_build_trio_with_ranked_on_sends_the_normal_code_and_says_the_sentence() {
        val squad = BattleRoyale.pair(BattleRoyale.GAME_BR, BattleRoyaleMode.ZERO_BUILD, TeamSize.SQUAD)!!
        val trio = BattleRoyale.pair(BattleRoyale.GAME_BR, BattleRoyaleMode.ZERO_BUILD, TeamSize.TRIO)!!

        BattleRoyale.flipRanked(squad)
        assertTrue("the Zero Build switch is on", RankedChoice.isOn(trio))
        val sent = BattleRoyale.forSwitch(trio, RankedChoice.isOn(trio))
        assertEquals("playlist_nobuildbr_trio", sent.code)
        assertTrue(!sent.ranked)
        assertEquals(
            "Ranked is not available for Zero Build Trio.",
            BattleRoyale.rankedNotAvailable(BattleRoyaleMode.ZERO_BUILD, TeamSize.TRIO) + "."
        )
    }

    @Test
    fun blitz_has_no_ranked_codes_at_all() {
        assertTrue(BattleRoyale.rankedPairs.none { it.game == BattleRoyale.GAME_BLITZ })
    }
}
