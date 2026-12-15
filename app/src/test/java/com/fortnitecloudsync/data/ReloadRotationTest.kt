package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.BattleRoyaleLinks
import com.fortnitecloud.discovery.BrPlaylist
import com.fortnitecloud.discovery.ReloadRotation
import com.fortnitecloud.discovery.ReloadSlot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId

private val CHICAGO: ZoneId = ZoneId.of("America/Chicago")

// 2026-12-15, in his clock: 8:59 PM and 9:01 PM. The slots are 20 minutes long
// and line up with the UTC hour, so 8:40 PM starts Springfield.
private const val AT_8_59_PM = 1_797_303_540L
private const val AT_9_01_PM = 1_797_303_660L

private fun slot(map: String, slug: String): ReloadSlot = ReloadSlot(
    map = map,
    durationSeconds = 1200,
    codes = listOf(
        "playlist_${slug}solo",
        "playlist_${slug}duo",
        "playlist_${slug}squads",
        "playlist_${slug}nobuildsolo",
        "playlist_${slug}nobuildduo",
        "playlist_${slug}nobuildsquads",
        "playlist_habanero_${slug}_solo",
        "playlist_habanero_${slug}_duos",
        "playlist_habanero_${slug}_squads",
        "playlist_habanero_nobuild_${slug}_solo",
        "playlist_habanero_nobuild_${slug}_duos",
        "playlist_habanero_nobuild_${slug}_squads"
    ).map { code ->
        BrPlaylist(
            mnemonic = code,
            title = "",
            productTag = "",
            parentExperience = "experience_reload",
            experience = "experience_reload",
            mapName = map
        )
    }
)

private val ROTATION = ReloadRotation(
    listOf(
        slot("Squid Grounds", "squidgrounds"),
        slot("Surf City Remix", "surfcityremix"),
        slot("Springfield", "springfield")
    )
)

/**
 * Reload's live map: Epic picks it and rotates it, so the app shows the map that
 * is live now and the time it has left, and never a map the player cannot pick.
 */
class ReloadRotationTest {

    @Before
    fun keep_the_rotation() {
        BattleRoyaleModes.reset()
        BattleRoyaleModes.rememberReload(ROTATION, "")
        BattleRoyaleModes.zone = CHICAGO
        BattleRoyaleModes.clock = { AT_8_59_PM }
    }

    @After
    fun forget_the_rotation() {
        BattleRoyaleModes.reset()
        BattleRoyaleModes.zone = ZoneId.systemDefault()
        BattleRoyaleModes.clock = { System.currentTimeMillis() / 1000 }
    }

    @Test
    fun at_8_59_pm_the_line_names_springfield_and_one_minute_left() {
        assertEquals(
            "Springfield. 1 minute left. Next, Squid Grounds at 9:00.",
            BattleRoyale.reloadLine()
        )
    }

    @Test
    fun at_9_01_pm_the_line_names_squid_grounds_and_nineteen_minutes_left() {
        BattleRoyaleModes.clock = { AT_9_01_PM }

        assertEquals(
            "Squid Grounds. 19 minutes left. Next, Surf City Remix at 9:20.",
            BattleRoyale.reloadLine()
        )
    }

    @Test
    fun a_slot_change_moves_the_rows_to_the_next_map_codes() {
        val before = BattleRoyale.pairsFor(BattleRoyaleMode.BUILD).map { it.code }
        BattleRoyaleModes.clock = { AT_9_01_PM }
        val after = BattleRoyale.pairsFor(BattleRoyaleMode.BUILD).map { it.code }

        assertEquals(
            listOf(
                "playlist_springfieldsolo",
                "playlist_springfieldduo",
                "playlist_springfieldsquads"
            ),
            before
        )
        assertEquals(
            listOf(
                "playlist_squidgroundssolo",
                "playlist_squidgroundsduo",
                "playlist_squidgroundssquads"
            ),
            after
        )
    }

    @Test
    fun the_rows_are_the_live_map_only_and_never_the_other_maps() {
        val codes = BattleRoyale.pairs.map { it.code }

        assertEquals(12, codes.size)
        assertTrue(codes.all { it.contains("springfield") })
        assertFalse(codes.any { it.contains("squidgrounds") || it.contains("surfcityremix") })
    }

    @Test
    fun the_ranked_zero_build_squad_row_uses_the_ranked_no_build_squad_code_of_the_live_map() {
        val pair = BattleRoyale.pair(BattleRoyaleMode.RANKED_ZERO_BUILD, TeamSize.SQUAD)!!

        assertEquals("playlist_habanero_nobuild_springfield_squads", pair.code)
        assertEquals("Reload, Springfield, Ranked Zero Build, Squad", pair.label)
    }

    @Test
    fun the_team_step_says_the_live_map_before_the_rows() {
        val rows = ModeList.rows(ModeNav(ModeStep.TEAMS, BattleRoyaleMode.BUILD), emptyList())

        assertEquals(
            ModeRow.ReloadHeading("Springfield. 1 minute left. Next, Squid Grounds at 9:00."),
            rows.first()
        )
        assertEquals(ModeRow.Back, rows.last())
    }

    @Test
    fun a_missing_rotation_shows_no_reload_rows_and_says_why() {
        BattleRoyaleModes.rememberReload(null, BattleRoyaleLinks.NO_ROTATION_SENTENCE)

        val rows = ModeList.rows(ModeNav(ModeStep.TEAMS, BattleRoyaleMode.BUILD), emptyList())

        assertEquals(
            listOf(ModeRow.ReloadHeading(BattleRoyaleLinks.NO_ROTATION_SENTENCE), ModeRow.Back),
            rows
        )
    }
}
