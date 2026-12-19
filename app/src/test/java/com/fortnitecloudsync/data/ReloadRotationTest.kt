package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.BattleRoyaleLinks
import com.fortnitecloud.discovery.BrPlaylist
import com.fortnitecloud.discovery.ReloadRotation
import com.fortnitecloud.discovery.ReloadSlot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId

private val CHICAGO: ZoneId = ZoneId.of("America/Chicago")

// 2026-12-15, in his clock: 8:59 PM and 9:01 PM. The slots are 20 minutes long
// and line up with the UTC hour, so 8:40 PM starts Springfield.
private const val AT_8_59_PM = 1_797_303_540L
private const val AT_9_01_PM = 1_797_303_660L

private fun slot(map: String, durationSeconds: Int = 1200): ReloadSlot = ReloadSlot(
    map = map,
    durationSeconds = durationSeconds,
    codes = listOf(
        "playlist_sunflowersolo",
        "playlist_sunflowerduo",
        "playlist_sunflowersquads",
        "playlist_sunflowernobuildsolo",
        "playlist_sunflowernobuildduo",
        "playlist_sunflowernobuildsquads",
        "playlist_habanero_sunflower_solo",
        "playlist_habanero_sunflower_duos",
        "playlist_habanero_sunflower_squads",
        "playlist_habanero_nobuild_sunflower_solo",
        "playlist_habanero_nobuild_sunflower_duos",
        "playlist_habanero_nobuild_sunflower_squads"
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
        slot("Squid Grounds"),
        slot("Surf City Remix"),
        slot("Springfield")
    )
)

/**
 * Reload's live map: Epic picks it and rotates it, so the app shows the map that
 * is live now and the time it has left, and never a map the player cannot pick.
 * Its Ranked switch moves with the live map too.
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
        assertEquals(
            "Springfield. 1 minute left. Next, Squid Grounds at 9:00.",
            BattleRoyale.heading(ModeNav().openBattleRoyale().openGame(BattleRoyale.GAME_RELOAD))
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
    fun a_slot_change_moves_the_rows_to_the_next_map_with_the_stable_codes() {
        val before = BattleRoyale.rowsFor(BattleRoyale.GAME_RELOAD, BattleRoyaleMode.BUILD)
        BattleRoyaleModes.clock = { AT_9_01_PM }
        val after = BattleRoyale.rowsFor(BattleRoyale.GAME_RELOAD, BattleRoyaleMode.BUILD)

        assertEquals(
            listOf(
                "Reload, Springfield, Build, Solo",
                "Reload, Springfield, Build, Duo",
                "Reload, Springfield, Build, Squad"
            ),
            before.map { it.title }
        )
        assertEquals(
            listOf(
                "Reload, Squid Grounds, Build, Solo",
                "Reload, Squid Grounds, Build, Duo",
                "Reload, Squid Grounds, Build, Squad"
            ),
            after.map { it.title }
        )
        assertEquals(
            listOf(
                "playlist_sunflowersolo",
                "playlist_sunflowerduo",
                "playlist_sunflowersquads"
            ),
            before.map { it.code }
        )
        assertEquals(before.map { it.code }, after.map { it.code })
    }

    @Test
    fun the_rows_are_the_live_map_only_and_never_the_other_maps() {
        val rows = BattleRoyale.rows.filter { it.game == BattleRoyale.GAME_RELOAD }
        val codes = rows.map { it.code }

        assertEquals(6, codes.size)
        assertEquals(
            listOf(
                "Reload, Springfield, Build, Solo",
                "Reload, Springfield, Build, Duo",
                "Reload, Springfield, Build, Squad",
                "Reload, Springfield, Zero Build, Solo",
                "Reload, Springfield, Zero Build, Duo",
                "Reload, Springfield, Zero Build, Squad"
            ),
            rows.map { it.title }
        )
        assertTrue(rows.all { it.map == "Springfield" })
        assertTrue(codes.all { it.contains("sunflower") })
        assertFalse(codes.any { it.contains("squidgrounds") || it.contains("surfcityremix") })
    }

    @Test
    fun reload_shows_the_live_map_in_its_heading_and_asks_for_no_map() {
        val nav = ModeNav().openBattleRoyale().openGame(BattleRoyale.GAME_RELOAD)
        val rows = ModeList.rows(nav)

        assertEquals(ModeStep.TYPES, nav.step)
        assertEquals(
            listOf(
                ModeRow.PlayTypeRow(BattleRoyaleMode.BUILD),
                ModeRow.PlayTypeRow(BattleRoyaleMode.ZERO_BUILD),
                ModeRow.Back
            ),
            rows
        )
        assertEquals(
            "Springfield. 1 minute left. Next, Squid Grounds at 9:00.",
            BattleRoyale.heading(nav)
        )

        BattleRoyaleModes.clock = { AT_9_01_PM }
        assertEquals(
            "Squid Grounds. 19 minutes left. Next, Surf City Remix at 9:20.",
            BattleRoyale.heading(nav)
        )
    }

    @Test
    fun the_reload_switch_uses_the_stable_ranked_code_and_moves_at_a_slot_change() {
        val row = BattleRoyale.pair(BattleRoyale.GAME_RELOAD, BattleRoyaleMode.ZERO_BUILD, TeamSize.SQUAD)!!
        assertEquals("Reload, Springfield, Zero Build, Squad", row.title)
        assertEquals("playlist_sunflowernobuildsquads", row.code)

        assertEquals("Reload, Springfield, Zero Build, Squad, Ranked", BattleRoyale.flipRanked(row))
        assertTrue(RankedChoice.isOn(row))
        val on = BattleRoyale.forSwitch(row, true)
        assertTrue(on.ranked)
        assertEquals("playlist_habanero_nobuild_sunflower_squads", on.code)
        assertEquals("Reload, Springfield, Zero Build, Squad, Ranked", on.title)

        // 9:01 PM: Squid Grounds is live now, and the switch is still on.
        BattleRoyaleModes.clock = { AT_9_01_PM }
        val moved = BattleRoyale.pair(BattleRoyale.GAME_RELOAD, BattleRoyaleMode.ZERO_BUILD, TeamSize.SQUAD)!!
        assertTrue("the switch stays on across a slot change", RankedChoice.isOn(moved))
        assertEquals(
            "Reload, Squid Grounds, Zero Build, Squad, Ranked",
            BattleRoyale.modeToggleLine(BattleRoyale.GAME_RELOAD, BattleRoyaleMode.ZERO_BUILD)
        )
        val sent = BattleRoyale.forSwitch(moved, true)
        assertTrue(sent.ranked)
        assertEquals("playlist_habanero_nobuild_sunflower_squads", sent.code)
        assertEquals("Reload, Squid Grounds, Zero Build, Squad, Ranked", sent.title)
        assertEquals("Squid Grounds", sent.map)
        assertEquals(sent, BattleRoyale.pairOf("playlist_habanero_nobuild_sunflower_squads"))

        // The switch off sends the stable normal code of the mode.
        assertEquals("Reload, Squid Grounds, Zero Build, Squad", BattleRoyale.flipRanked(moved))
        assertFalse(RankedChoice.isOn(moved))
        assertEquals(
            "playlist_sunflowernobuildsquads",
            BattleRoyale.forSwitch(moved, false).code
        )
    }

    @Test
    fun the_reload_ranked_rows_use_the_stable_ranked_codes() {
        val ranked = BattleRoyale.rankedPairs.filter { it.game == BattleRoyale.GAME_RELOAD }

        assertEquals(6, ranked.size)
        assertEquals(
            listOf(
                "playlist_habanero_sunflower_solo",
                "playlist_habanero_sunflower_duos",
                "playlist_habanero_sunflower_squads",
                "playlist_habanero_nobuild_sunflower_solo",
                "playlist_habanero_nobuild_sunflower_duos",
                "playlist_habanero_nobuild_sunflower_squads"
            ),
            ranked.map { it.code }
        )
        assertEquals(
            "Reload, Springfield, Zero Build, Squad, Ranked",
            ranked.last().title
        )
    }

    @Test
    fun a_zero_duration_map_is_live_now_and_shows_its_rows_without_a_countdown() {
        val rotation = ReloadRotation(listOf(slot("Doomsday", durationSeconds = 0)))
        BattleRoyaleModes.rememberReload(rotation, "")
        val nav = ModeNav().openBattleRoyale().openGame(BattleRoyale.GAME_RELOAD)
        val rows = BattleRoyale.rows.filter { it.game == BattleRoyale.GAME_RELOAD }

        assertEquals(6, rows.size)
        assertEquals(
            listOf(
                "Reload, Doomsday, Build, Solo",
                "Reload, Doomsday, Build, Duo",
                "Reload, Doomsday, Build, Squad",
                "Reload, Doomsday, Zero Build, Solo",
                "Reload, Doomsday, Zero Build, Duo",
                "Reload, Doomsday, Zero Build, Squad"
            ),
            rows.map { it.title }
        )
        assertEquals(
            listOf(
                "playlist_sunflowersolo",
                "playlist_sunflowerduo",
                "playlist_sunflowersquads",
                "playlist_sunflowernobuildsolo",
                "playlist_sunflowernobuildduo",
                "playlist_sunflowernobuildsquads"
            ),
            rows.map { it.code }
        )
        assertTrue(rows.all { it.map == "Doomsday" })
        val live = BattleRoyaleModes.liveReload()!!
        assertFalse(live.hasTiming)
        assertNull(live.next)
        assertEquals("Doomsday. No rotation time is known.", BattleRoyale.heading(nav))
        assertEquals("Doomsday. No rotation time is known.", BattleRoyale.reloadLine())

        val ranked = BattleRoyale.rankedPairs.filter { it.game == BattleRoyale.GAME_RELOAD }
        assertEquals(6, ranked.size)
        assertTrue(ranked.all { it.code.contains("habanero") && it.code.contains("sunflower") })
    }

    @Test
    fun a_missing_rotation_shows_no_reload_map_row_and_says_why() {
        BattleRoyaleModes.rememberReload(null, BattleRoyaleLinks.NO_ROTATION_SENTENCE)
        val nav = ModeNav().openBattleRoyale().openGame(BattleRoyale.GAME_RELOAD)

        assertEquals(listOf(ModeRow.Back), ModeList.rows(nav))
        assertEquals(BattleRoyaleLinks.NO_ROTATION_SENTENCE, BattleRoyale.heading(nav))
        assertNull(BattleRoyaleModes.liveReload())
        assertTrue(BattleRoyale.rows.none { it.game == BattleRoyale.GAME_RELOAD })
        assertTrue(BattleRoyale.rankedPairs.none { it.game == BattleRoyale.GAME_RELOAD })
    }
}
