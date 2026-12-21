package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.BrPlaylist
import com.fortnitecloud.discovery.ReloadRotation
import com.fortnitecloud.discovery.ReloadSlot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId

/** A transport that answers from a list and records every request it was given. */
private class PairTransport(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<EpicRequest>()

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

private const val TOKEN = "TOKEN"
private const val NOTIFIED = """{"status":"notified"}"""

private fun br(mnemonic: String, title: String, tag: String, experience: String = "experience_br") =
    BrPlaylist(
        mnemonic = mnemonic,
        title = title,
        productTag = tag,
        parentExperience = experience,
        experience = experience
    )

// 8:59 PM and 9:01 PM in his clock: Springfield, then Squid Grounds.
private const val AT_8_59_PM = 1_797_303_540L
private const val AT_9_01_PM = 1_797_303_660L
private val CHICAGO: ZoneId = ZoneId.of("America/Chicago")

/** One Reload map, with the 12 stable mode codes that start it. */
private fun reloadSlot(map: String) = ReloadSlot(
    map = map,
    durationSeconds = 1200,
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

/**
 * The Mode tab's Battle Royale family from the links API: the game, then
 * Reload's live map only, then Build and Zero Build, then the team sizes. One
 * Ranked switch sits above the team sizes for the whole mode.
 */
class ModeBattleRoyaleTest {

    @Before
    fun open_the_gate() {
        LaunchGuard.clear()
        BattleRoyaleModes.reset()
        BattleRoyaleModes.remember(
            listOf(
                // Battle Royale, Build: Solo, Duo, Trio, Squad.
                br("playlist_defaultsolo", "Solo", "Product.BR.Build.Solo"),
                br("playlist_defaultduo", "Duo", "Product.BR.Build.Duo"),
                br("playlist_trios", "Trio", "Product.BR.Build.Trio"),
                br("playlist_defaultsquad", "Squad", "Product.BR.Build.Squad"),
                // Battle Royale, Zero Build: Solo, Duo, Trio, Squad.
                br("playlist_nobuildbr_solo", "Solo", "Product.BR.NoBuild.Solo"),
                br("playlist_nobuildbr_duo", "Duo", "Product.BR.NoBuild.Duo"),
                br("playlist_nobuildbr_trio", "Trio", "Product.BR.NoBuild.Trio"),
                br("playlist_nobuildbr_squad", "Squad", "Product.BR.NoBuild.Squad"),
                // Battle Royale, Ranked: Solo, Duo, Trio, Squad.
                br("playlist_habanerosolo", "Solo", "Product.BR.Habanero.Build.Solo"),
                br("playlist_habaneroduo", "Duo", "Product.BR.Habanero.Build.Duo"),
                br("playlist_habanerotrio", "Trio", "Product.BR.Habanero.Build.Trio"),
                br("playlist_habanerosquad", "Squad", "Product.BR.Habanero.Build.Squad"),
                // Battle Royale, Ranked Zero Build: Solo, Duo, Squad. No Trio.
                br("playlist_nobuildbr_habanero_solo", "Solo", "Product.BR.Habanero.NoBuild.Solo"),
                br("playlist_nobuildbr_habanero_duo", "Duo", "Product.BR.Habanero.NoBuild.Duo"),
                br("playlist_nobuildbr_habanero_squad", "Squad", "Product.BR.Habanero.NoBuild.Squad"),
                // Blitz Royale: Zero Build only, Solo, Duo, Squad and Six Stack, no ranked code.
                br(
                    "playlist_forbiddenfruitoldnobuildbrsolo", "Solo", "Product.ForbiddenFruit.NoBuild",
                    experience = "experience_blitz"
                ),
                br(
                    "playlist_forbiddenfruitoldnobuildbrduo", "Duo", "Product.ForbiddenFruit.NoBuild",
                    experience = "experience_blitz"
                ),
                br(
                    "playlist_forbiddenfruitoldnobuildbrsquad", "Squad", "Product.ForbiddenFruit.NoBuild",
                    experience = "experience_blitz"
                ),
                br(
                    "playlist_forbiddenfruitoldnobuildbrstack", "Six Stack", "Product.ForbiddenFruit.NoBuild",
                    experience = "experience_blitz"
                )
            )
        )
        BattleRoyaleModes.rememberReload(
            ReloadRotation(
                listOf(
                    reloadSlot("Squid Grounds"),
                    reloadSlot("Surf City Remix"),
                    reloadSlot("Springfield")
                )
            ),
            ""
        )
        BattleRoyaleModes.zone = CHICAGO
        BattleRoyaleModes.clock = { AT_8_59_PM }
    }

    @After
    fun close_the_clock() {
        BattleRoyaleModes.reset()
        BattleRoyaleModes.zone = ZoneId.systemDefault()
        BattleRoyaleModes.clock = { System.currentTimeMillis() / 1000 }
        ModeNames.reset()
    }

    private fun games() = ModeNav().openBattleRoyale()

    @Test
    fun the_top_lists_battle_royale_then_creative() {
        val rows = ModeList.rows(ModeNav())
        assertEquals(listOf(ModeRow.BattleRoyaleEntry, ModeRow.CreativeEntry), rows)
    }

    @Test
    fun the_entry_speaks_the_three_experiences_it_opens() {
        assertEquals("Battle Royale", BattleRoyale.NAME)
        assertEquals(
            "Battle Royale. Opens Battle Royale, Reload and Blitz Royale.",
            BattleRoyale.ENTRY_SPOKEN
        )
        for (role in listOf("tab", "button", "screen")) {
            assertFalse(
                "no role word in ${BattleRoyale.ENTRY_SPOKEN}",
                BattleRoyale.ENTRY_SPOKEN.contains(role, ignoreCase = true)
            )
        }
    }

    @Test
    fun the_games_come_in_his_order_and_ranked_is_not_a_row() {
        val nav = games()
        val rows = ModeList.rows(nav)

        assertEquals(ModeStep.GAMES, nav.step)
        assertEquals(
            listOf(
                ModeRow.GameRow(BattleRoyale.GAME_BR, "Battle Royale"),
                ModeRow.GameRow(BattleRoyale.GAME_RELOAD, "Reload"),
                ModeRow.GameRow(BattleRoyale.GAME_BLITZ, "Blitz Royale"),
                ModeRow.Back
            ),
            rows
        )
        assertTrue(
            "no row is named Ranked",
            rows.filterIsInstance<ModeRow.GameRow>().none { it.name.contains("Ranked") }
        )
    }

    @Test
    fun reload_does_not_ask_for_a_map() {
        assertEquals(ModeStep.TYPES, games().openGame(BattleRoyale.GAME_BR).step)
        assertEquals(ModeStep.TYPES, games().openGame(BattleRoyale.GAME_BLITZ).step)
        val reload = games().openGame(BattleRoyale.GAME_RELOAD)
        assertEquals(ModeStep.TYPES, reload.step)
        assertEquals(
            listOf(
                ModeRow.PlayTypeRow(BattleRoyaleMode.BUILD),
                ModeRow.PlayTypeRow(BattleRoyaleMode.ZERO_BUILD),
                ModeRow.Back
            ),
            ModeList.rows(reload)
        )
        // The live map is still named in the heading, so he knows which map is
        // playing without having to choose it.
        assertTrue(BattleRoyale.heading(reload).contains("Springfield"))
    }

    @Test
    fun the_play_type_step_lists_build_then_zero_build_and_no_ranked() {
        val brTypes = games().openGame(BattleRoyale.GAME_BR)
        val reloadTypes = games().openGame(BattleRoyale.GAME_RELOAD)

        assertEquals(
            listOf(
                ModeRow.PlayTypeRow(BattleRoyaleMode.BUILD),
                ModeRow.PlayTypeRow(BattleRoyaleMode.ZERO_BUILD),
                ModeRow.Back
            ),
            ModeList.rows(brTypes)
        )
        assertEquals(
            listOf(
                ModeRow.PlayTypeRow(BattleRoyaleMode.BUILD),
                ModeRow.PlayTypeRow(BattleRoyaleMode.ZERO_BUILD),
                ModeRow.Back
            ),
            ModeList.rows(reloadTypes)
        )
        assertEquals(
            listOf(BattleRoyaleMode.BUILD, BattleRoyaleMode.ZERO_BUILD),
            BattleRoyale.modes
        )
        assertEquals(ModeStep.TEAMS, brTypes.openMode(BattleRoyaleMode.BUILD).step)
    }

    @Test
    fun the_row_count_is_8_6_and_4_for_the_three_games() {
        assertEquals(8, BattleRoyale.rows.count { it.game == BattleRoyale.GAME_BR })
        assertEquals(6, BattleRoyale.rows.count { it.game == BattleRoyale.GAME_RELOAD })
        assertEquals(4, BattleRoyale.rows.count { it.game == BattleRoyale.GAME_BLITZ })
        assertEquals(18, BattleRoyale.rows.size)
        assertEquals(
            "Battle Royale: Build and Zero Build, each Solo, Duo, Trio, Squad",
            listOf(
                "Solo", "Duo", "Trio", "Squad",
                "Solo", "Duo", "Trio", "Squad"
            ),
            BattleRoyale.rows.filter { it.game == BattleRoyale.GAME_BR }.map { it.label }
        )
        assertEquals(
            "Reload: Build and Zero Build, each Solo, Duo, Squad",
            listOf("Solo", "Duo", "Squad", "Solo", "Duo", "Squad"),
            BattleRoyale.rows.filter { it.game == BattleRoyale.GAME_RELOAD }.map { it.label }
        )
        assertEquals(
            "Blitz Royale: Zero Build, Solo, Duo, Squad and Six Stack",
            listOf("Solo", "Duo", "Squad", "Six Stack"),
            BattleRoyale.rows.filter { it.game == BattleRoyale.GAME_BLITZ }.map { it.label }
        )
        val blitzRows = ModeList.rows(
            games().openGame(BattleRoyale.GAME_BLITZ).openMode(BattleRoyaleMode.ZERO_BUILD)
        )
        assertEquals(4, blitzRows.filterIsInstance<ModeRow.TeamRow>().size)
        assertTrue(blitzRows.none { it.toString().contains("Ranked") })
        assertEquals(
            8,
            ModeList.rows(games().openGame(BattleRoyale.GAME_BR).openMode(BattleRoyaleMode.BUILD))
                .filterIsInstance<ModeRow.TeamRow>().size +
                ModeList.rows(games().openGame(BattleRoyale.GAME_BR).openMode(BattleRoyaleMode.ZERO_BUILD))
                    .filterIsInstance<ModeRow.TeamRow>().size
        )
    }

    @Test
    fun each_row_says_only_what_it_is() {
        val solo = BattleRoyale.pair(BattleRoyale.GAME_BR, BattleRoyaleMode.ZERO_BUILD, TeamSize.SOLO)!!
        val trio = BattleRoyale.pair(BattleRoyale.GAME_BR, BattleRoyaleMode.ZERO_BUILD, TeamSize.TRIO)!!
        val squad = BattleRoyale.pair(BattleRoyale.GAME_BR, BattleRoyaleMode.BUILD, TeamSize.SQUAD)!!
        val reload = BattleRoyale.pair(BattleRoyale.GAME_RELOAD, BattleRoyaleMode.ZERO_BUILD, TeamSize.SOLO)!!

        assertEquals("Solo", solo.label)
        assertEquals("Battle Royale, Zero Build, Solo. Choose this to start it.", solo.spoken)
        assertEquals("Battle Royale, Build, Squad. Choose this to start it.", squad.spoken)
        assertEquals(
            "Reload, Springfield, Zero Build, Solo. Choose this to start it.",
            reload.spoken
        )
        assertEquals("Reload, Springfield, Zero Build, Solo", reload.title)
        assertEquals(
            "Battle Royale, Zero Build, Trio. Choose this to start it.",
            trio.spoken
        )
        assertEquals("Reload. Choose this game.", BattleRoyale.gameSpoken("Reload"))
        assertEquals("Build. Choose this play type.", BattleRoyale.playTypeSpoken(BattleRoyaleMode.BUILD))
        assertEquals("Battle Royale, Zero Build", BattleRoyale.heading(
            games().openGame(BattleRoyale.GAME_BR).openMode(BattleRoyaleMode.ZERO_BUILD)
        ))
        assertEquals("Reload, Springfield, Zero Build", BattleRoyale.heading(
            games().openGame(BattleRoyale.GAME_RELOAD).openMode(BattleRoyaleMode.ZERO_BUILD)
        ))
        assertEquals("Battle Royale", BattleRoyale.heading(games().openGame(BattleRoyale.GAME_BR)))
        assertEquals("Battle Royale, Reload and Blitz Royale", BattleRoyale.heading(games()))
    }

    @Test
    fun a_reload_row_from_the_last_slot_sends_the_stable_code_and_the_live_map() {
        val before = BattleRoyale.pair(BattleRoyale.GAME_RELOAD, BattleRoyaleMode.ZERO_BUILD, TeamSize.SOLO)!!
        assertEquals("playlist_sunflowernobuildsolo", before.code)
        BattleRoyaleModes.clock = { AT_9_01_PM }

        val pick = BattleRoyale.pick(before)
        assertEquals("playlist_sunflowernobuildsolo", pick.pair.code)
        assertEquals("Squid Grounds", pick.pair.map)
        assertEquals("Reload, Squid Grounds, Zero Build, Solo", pick.pair.title)

        // With Ranked on, the stale row still resolves to the stable ranked twin.
        RankedChoice.set(BattleRoyale.GAME_RELOAD, BattleRoyaleMode.ZERO_BUILD, true)
        val ranked = BattleRoyale.pick(before)
        assertEquals("playlist_habanero_nobuild_sunflower_solo", ranked.pair.code)
        assertTrue(ranked.pair.ranked)
    }

    @Test
    fun every_game_names_its_own_mode_and_a_saved_reload_code_stays_valid() {
        val brBuild = BattleRoyale.pair(BattleRoyale.GAME_BR, BattleRoyaleMode.BUILD, TeamSize.SOLO)!!
        val brZero = BattleRoyale.pair(BattleRoyale.GAME_BR, BattleRoyaleMode.ZERO_BUILD, TeamSize.SOLO)!!
        val reloadBuild = BattleRoyale.pair(BattleRoyale.GAME_RELOAD, BattleRoyaleMode.BUILD, TeamSize.SOLO)!!
        val reloadZero = BattleRoyale.pair(BattleRoyale.GAME_RELOAD, BattleRoyaleMode.ZERO_BUILD, TeamSize.SOLO)!!
        val blitz = BattleRoyale.pair(BattleRoyale.GAME_BLITZ, BattleRoyaleMode.ZERO_BUILD, TeamSize.SOLO)!!

        assertEquals("Battle Royale", brBuild.modeName)
        assertEquals("Zero Build", brZero.modeName)
        assertEquals("Reload", reloadBuild.modeName)
        assertEquals("Reload", reloadZero.modeName)
        assertEquals("Blitz Royale", blitz.modeName)

        ModeNames.remember(BattleRoyale.rows)
        assertEquals(reloadBuild.code, BattleRoyale.currentReloadCode("playlist_sunflowersolo"))
        assertNull(BattleRoyale.currentReloadCode(brBuild.code))
        BattleRoyaleModes.clock = { AT_9_01_PM }
        assertEquals("playlist_sunflowersolo", BattleRoyale.currentReloadCode("playlist_sunflowersolo"))
        assertEquals(
            "Reload, Squid Grounds, Build, Solo",
            BattleRoyale.pair(BattleRoyale.GAME_RELOAD, BattleRoyaleMode.BUILD, TeamSize.SOLO)!!.title
        )
    }

    @Test
    fun after_a_cold_start_a_saved_reload_code_is_known_but_needs_the_live_list() {
        ModeNames.remember(BattleRoyale.rows)
        assertTrue(BattleRoyale.isReloadCode("playlist_sunflowersolo"))
        assertFalse(BattleRoyale.isReloadCode("playlist_defaultsolo"))
        assertFalse(BattleRoyale.isReloadCode(""))

        BattleRoyaleModes.reset()
        assertTrue(BattleRoyale.rows.isEmpty())
        assertTrue(BattleRoyale.isReloadCode("playlist_sunflowersolo"))
        assertNull(BattleRoyale.currentReloadCode("playlist_sunflowersolo"))
    }

    @Test
    fun a_party_code_spelled_with_other_capitals_still_gets_its_name() {
        val reload = BattleRoyale.pair(BattleRoyale.GAME_RELOAD, BattleRoyaleMode.ZERO_BUILD, TeamSize.SOLO)!!
        ModeNames.remember(listOf(reload))
        assertEquals("Reload", ModeNames.title(reload.code.uppercase()))
    }

    @Test
    fun the_ranked_switch_sends_the_ranked_code_and_only_when_it_is_on() {
        val row = BattleRoyale.pair(BattleRoyale.GAME_BR, BattleRoyaleMode.BUILD, TeamSize.SQUAD)!!
        assertFalse(RankedChoice.isOn(row))
        assertEquals("playlist_defaultsquad", BattleRoyale.forSwitch(row, false).code)
        assertFalse(BattleRoyale.forSwitch(row, false).ranked)

        // On: one switch for the whole mode says the short line.
        assertEquals("Battle Royale, Build, Squad, Ranked", BattleRoyale.flipRanked(row))
        assertTrue(RankedChoice.isOn(row))
        val on = BattleRoyale.forSwitch(row, true)
        assertTrue(on.ranked)
        assertEquals("playlist_habanerosquad", on.code)
        assertEquals("Battle Royale, Build, Squad, Ranked", on.title)
        assertEquals("Battle Royale, Build, Squad, Ranked. The party holds it now.", BattleRoyale.confirmed(on))
        assertEquals(on, BattleRoyale.pairOf("playlist_habanerosquad"))
        val transport = PairTransport(200 to NOTIFIED)
        val report = ModeSwitch({ TOKEN }, transport).launchCode(on.code, on.team.key, on.modeName)
        assertTrue(report.ok)
        assertEquals("one POST, and no links read", 1, transport.requests.size)
        assertTrue(transport.requests.single().url.endsWith("/launch/link/playlist_habanerosquad"))

        // Off again: the normal code comes back, and nothing ranked is sent.
        assertEquals("Battle Royale, Build, Squad", BattleRoyale.flipRanked(row))
        assertFalse(RankedChoice.isOn(row))
        assertEquals("playlist_defaultsquad", BattleRoyale.forSwitch(row, false).code)
        assertFalse(BattleRoyale.forSwitch(row, false).ranked)
    }

    @Test
    fun zero_build_trio_with_ranked_on_says_the_line_and_sends_its_normal_code() {
        val squad = BattleRoyale.pair(BattleRoyale.GAME_BR, BattleRoyaleMode.ZERO_BUILD, TeamSize.SQUAD)!!
        val trio = BattleRoyale.pair(BattleRoyale.GAME_BR, BattleRoyaleMode.ZERO_BUILD, TeamSize.TRIO)!!

        assertNull("the links answer no ranked Zero Build Trio", BattleRoyale.rankedTwin(trio))
        assertTrue("the Zero Build mode has a switch", BattleRoyale.rankedAvailable(BattleRoyale.GAME_BR, BattleRoyaleMode.ZERO_BUILD))
        assertEquals("Battle Royale, Zero Build, Squad, Ranked", BattleRoyale.flipRanked(squad))
        assertTrue("the switch is on for Trio too", RankedChoice.isOn(trio))

        val pick = BattleRoyale.pick(trio)
        assertEquals("the normal code stays in use", "playlist_nobuildbr_trio", pick.pair.code)
        assertFalse(pick.pair.ranked)
        assertEquals("Ranked is not available for Zero Build Trio.", pick.sentence)
        assertEquals(trio, pick.pair)
    }

    @Test
    fun blitz_shows_no_ranked_switch() {
        val blitz = BattleRoyale.rows.filter { it.game == BattleRoyale.GAME_BLITZ }
        assertEquals(4, blitz.size)
        assertTrue(BattleRoyale.rankedPairs.none { it.game == BattleRoyale.GAME_BLITZ })
        assertFalse(BattleRoyale.rankedAvailable(BattleRoyale.GAME_BLITZ, BattleRoyaleMode.ZERO_BUILD))
        assertFalse(BattleRoyale.rankedAvailable(BattleRoyale.GAME_BLITZ, BattleRoyaleMode.BUILD))
        for (row in blitz) {
            assertNull("no Blitz row has a ranked twin", BattleRoyale.rankedTwin(row))
            assertEquals("${row.title}. Choose this to start it.", row.spoken)
            assertTrue("a Blitz row names its game", row.spoken.startsWith("Blitz Royale,"))
            assertEquals(row.code, BattleRoyale.forSwitch(row, true).code)
            assertEquals(row.code, BattleRoyale.pick(row).pair.code)
            assertNull(BattleRoyale.pick(row).sentence)
        }
    }

    @Test
    fun a_ranked_row_is_never_built_for_a_combination_the_links_do_not_answer() {
        val ranked = BattleRoyale.rankedPairs

        assertEquals("7 Battle Royale and 6 Reload ranked codes", 13, ranked.size)
        assertEquals(
            "Battle Royale, Build, Ranked: Solo, Duo, Trio, Squad",
            listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.TRIO, TeamSize.SQUAD),
            ranked.filter { it.game == BattleRoyale.GAME_BR && it.mode == BattleRoyaleMode.BUILD }.map { it.team }
        )
        assertEquals(
            "Battle Royale, Zero Build, Ranked: Solo, Duo, Squad only",
            listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.SQUAD),
            ranked.filter { it.game == BattleRoyale.GAME_BR && it.mode == BattleRoyaleMode.ZERO_BUILD }.map { it.team }
        )
        assertEquals(
            "Reload, Ranked: Solo, Duo, Squad for both play types",
            listOf(
                TeamSize.SOLO, TeamSize.DUO, TeamSize.SQUAD,
                TeamSize.SOLO, TeamSize.DUO, TeamSize.SQUAD
            ),
            ranked.filter { it.game == BattleRoyale.GAME_RELOAD }.map { it.team }
        )
        for (row in ranked) {
            assertTrue("a ranked row needs a live ranked code", row.code.isNotBlank())
            assertTrue("a ranked row is marked ranked", row.ranked)
            val normal = BattleRoyale.pair(row.game, row.mode, row.team)
            assertNotNull("every ranked row has a normal twin", normal)
            assertEquals("the same map", normal!!.map, row.map)
            assertEquals("the ranked switch only swaps the code", normal.code, BattleRoyale.forSwitch(row, false).code)
        }
        for (row in BattleRoyale.rows) {
            val twin = BattleRoyale.rankedTwin(row)
            if (twin != null) {
                assertEquals(row.game, twin.game)
                assertEquals(row.map, twin.map)
                assertEquals(row.mode, twin.mode)
                assertEquals(row.team, twin.team)
                assertTrue(twin.code != row.code)
            }
        }
    }

    @Test
    fun every_pair_has_its_own_playlist_code() {
        assertEquals(18, BattleRoyale.rows.size)
        assertEquals(
            "one code for one pair",
            BattleRoyale.rows.size,
            BattleRoyale.rows.map { it.code }.distinct().size
        )
        assertEquals(
            BattleRoyaleMode.ZERO_BUILD,
            BattleRoyale.pairOf("Playlist_NoBuildBR_Duo")?.mode
        )
        assertEquals(
            TeamSize.SIX_STACK,
            BattleRoyale.pairOf("playlist_forbiddenfruitoldnobuildbrstack")?.team
        )
        assertEquals(
            BattleRoyaleMode.BUILD,
            BattleRoyale.pairOf("playlist_habanerosquad")?.mode
        )
        assertTrue(BattleRoyale.pairOf("playlist_habanerosquad")!!.ranked)
        assertNull(
            "no playlist that no reply named is in the list",
            BattleRoyale.pairOf("playlist_habanerotrio_nobuild")
        )
    }

    @Test
    fun a_tap_on_squads_starts_the_squads_code_and_nothing_else() {
        val pair = BattleRoyale.pair(BattleRoyale.GAME_BR, BattleRoyaleMode.BUILD, TeamSize.SQUAD)!!
        val transport = PairTransport(200 to NOTIFIED)

        val report = ModeSwitch({ TOKEN }, transport).launchCode(pair.code, pair.team.key, pair.modeName)

        assertTrue(report.ok)
        assertEquals("one POST, and no links read", 1, transport.requests.size)
        val post = transport.requests.single()
        assertEquals("POST", post.method)
        assertEquals(
            "https://content-service.bfda.live.use1a.on.epicgames.com/api/content/v2/launch/link/playlist_defaultsquad",
            post.url
        )
        assertEquals("{}", post.body)
    }

    @Test
    fun a_blitz_six_stack_tap_starts_its_own_code() {
        val pair = BattleRoyale.pairOf("playlist_forbiddenfruitoldnobuildbrstack")!!
        val transport = PairTransport(200 to NOTIFIED)

        val report = ModeSwitch({ TOKEN }, transport).launchCode(pair.code, pair.team.key, pair.modeName)

        assertTrue(report.ok)
        assertTrue(transport.requests.single().url.endsWith("/launch/link/playlist_forbiddenfruitoldnobuildbrstack"))
        LaunchGuard.clear()
        assertEquals(
            "That code starts Six Stack, not Squads. Nothing was sent.",
            ModeSwitch({ TOKEN }, PairTransport(200 to NOTIFIED))
                .launchCode(pair.code, "squad", pair.modeName).spoken
        )
    }

    @Test
    fun a_pair_code_with_another_team_size_sends_nothing() {
        val transport = PairTransport(200 to NOTIFIED)

        val report = ModeSwitch({ TOKEN }, transport)
            .launchCode("playlist_nobuildbr_duo", "squad", "Zero Build")

        assertFalse(report.ok)
        assertEquals("That code starts Duos, not Squads. Nothing was sent.", report.spoken)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun back_goes_up_one_step_and_never_past_the_top() {
        val top = ModeNav()
        val games = top.openBattleRoyale()
        val types = games.openGame(BattleRoyale.GAME_RELOAD)
        val teams = types.openMode(BattleRoyaleMode.ZERO_BUILD)

        assertFalse(top.canGoBack)
        assertEquals(top, top.back())
        assertTrue(games.canGoBack)
        assertEquals(top, games.back())
        assertEquals(games, types.back())
        assertEquals(types, teams.back())
        assertEquals("Back to the mode list.", BattleRoyale.backSpoken(games))
        assertEquals("Back to the games.", BattleRoyale.backSpoken(types))
        assertEquals("Back to Build and Zero Build.", BattleRoyale.backSpoken(teams))
        assertEquals(games, games.openGame(BattleRoyale.GAME_BR).back())
        assertEquals("Back to the games.", BattleRoyale.backSpoken(games.openGame(BattleRoyale.GAME_BR)))
        assertEquals(top, top.openGame(BattleRoyale.GAME_BR))
        assertEquals(teams, teams.openMode(BattleRoyaleMode.BUILD))
    }

    @Test
    fun the_step_survives_a_rotation() {
        val teams = ModeNav(ModeStep.TEAMS, BattleRoyale.GAME_RELOAD, BattleRoyaleMode.ZERO_BUILD)

        assertEquals(teams, ModeNav.decode(teams.encode()))
        assertEquals(ModeNav(ModeStep.GAMES), ModeNav.decode("games"))
        assertEquals(ModeNav(ModeStep.TYPES, BattleRoyale.GAME_RELOAD), ModeNav.decode("maps:experience_reload"))
        assertEquals(ModeNav(ModeStep.TYPES, BattleRoyale.GAME_BR), ModeNav.decode("types:experience_br"))
        assertEquals(ModeNav(), ModeNav.decode("maps:experience_br"))
        assertEquals(ModeNav(), ModeNav.decode("teams:experience_br:ranked"))
        assertEquals(ModeNav(), ModeNav.decode("something else"))
        assertEquals(ModeNav(), ModeNav.decode(null))
    }

    @Test
    fun the_read_back_is_the_pair_code_the_party_carries() {
        val pair = BattleRoyale.pair(BattleRoyale.GAME_BR, BattleRoyaleMode.ZERO_BUILD, TeamSize.DUO)!!

        assertTrue(pair.code.equals("Playlist_NoBuildBR_Duo", ignoreCase = true))
        assertEquals(pair, BattleRoyale.pairOf("Playlist_NoBuildBR_Duo"))

        assertEquals(
            "Battle Royale, Zero Build, Duo. The party holds it now.",
            BattleRoyale.confirmed(pair)
        )
        assertEquals(
            "Battle Royale, Zero Build, Duo did not take. The party still holds another mode, so try again.",
            BattleRoyale.notHeld(pair)
        )
        for (line in listOf(BattleRoyale.confirmed(pair), BattleRoyale.notHeld(pair), BattleRoyale.NOT_READ)) {
            assertFalse("a code is never read: $line", line.contains("playlist_"))
        }
        assertTrue(BattleRoyale.NOT_READ.contains("not confirmed yet"))
        assertTrue(BattleRoyale.NOT_READ.contains("Refresh the party to check"))
        assertFalse(BattleRoyale.NOT_READ.contains("did not take"))
        assertFalse(BattleRoyale.NOT_READ.contains("try again"))
    }

    @Test
    fun every_step_reads_one_short_line_with_no_role_words() {
        val lines = mutableListOf(BattleRoyale.ENTRY_SPOKEN)
        lines += BattleRoyale.heading(games())
        for ((key, name) in BattleRoyale.games) {
            lines += BattleRoyale.gameSpoken(name)
            val afterGame = games().openGame(key)
            lines += BattleRoyale.heading(afterGame)
            lines += BattleRoyale.backSpoken(afterGame)
            for (mode in BattleRoyale.modesFor(afterGame.game)) {
                lines += BattleRoyale.playTypeSpoken(mode)
                val teams = afterGame.openMode(mode)
                lines += BattleRoyale.heading(teams)
                lines += BattleRoyale.backSpoken(teams)
            }
        }
        for (pair in BattleRoyale.rows) lines += pair.spoken
        lines += BattleRoyale.backSpoken(games())

        for (line in lines) {
            assertTrue("a line is said: $line", line.isNotBlank())
            for (role in listOf("tab", "button", "screen")) {
                assertFalse("no role word in: $line", line.contains(role, ignoreCase = true))
            }
            assertTrue("one sentence, not a paragraph: $line", line.count { it == '.' } <= 3)
        }
    }
}
