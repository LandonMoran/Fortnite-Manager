package com.fortnitecloudsync.data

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

private fun creative(code: String, title: String = "Star Wars Droid Tycoon") =
    DiscoverRow(code = code, title = title, playersNow = 11_116)

// 8:59 PM in his clock, when Springfield is the live Reload map.
private const val AT_8_59_PM = 1_797_303_540L
private val CHICAGO: ZoneId = ZoneId.of("America/Chicago")

/** One Reload map, with the 12 codes that start it. */
private fun reloadSlot(map: String, slug: String) = ReloadSlot(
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

private fun panels() = listOf(
    DiscoverPanel(
        "Featured",
        listOf(creative("7865-8305-9184"), creative("playlist_blastberry", "BlastBerry"))
    ),
    DiscoverPanel("Combat", listOf(creative("playlist_redvblue", "Red versus Blue")))
)

/**
 * The Mode tab's Battle Royale entry: one row first, then the four variants
 * Epic sends (Build, Zero Build, Ranked, Ranked Zero Build), then every live
 * playlist of the chosen variant, each named by its experience, map, variant
 * and team size.
 */
class ModeBattleRoyaleTest {

    @Before
    fun open_the_gate() {
        LaunchGuard.clear()
        // The live family of 2026-12-15, cut to one map and two experiences. The
        // app holds no playlist of its own, so every row comes from this reply.
        BattleRoyaleModes.remember(
            listOf(
                br("playlist_defaultsolo", "Solo", "Product.BR.Build.Solo"),
                br("playlist_defaultduo", "Duo", "Product.BR.Build.Duo"),
                br("playlist_trios", "Trio", "Product.BR.Build.Trio"),
                br("playlist_defaultsquad", "Squad", "Product.BR.Build.Squad"),
                br("playlist_nobuildbr_solo", "Solo", "Product.BR.NoBuild.Solo"),
                br("playlist_nobuildbr_duo", "Duo", "Product.BR.NoBuild.Duo"),
                br("playlist_nobuildbr_squad", "Squad", "Product.BR.NoBuild.Squad"),
                br("playlist_habanerosolo", "Solo", "Product.BR.Habanero.Build.Solo"),
                br("playlist_nobuildbr_habanero_squad", "Squad", "Product.BR.Habanero.NoBuild"),
                br(
                    "playlist_forbiddenfruitoldnobuildbrsolo", "Solo", "Product.ForbiddenFruit.NoBuild",
                    experience = "experience_blitz"
                ),
                br(
                    "playlist_forbiddenfruitoldnobuildbrstack", "Six Stack", "Product.ForbiddenFruit.NoBuild",
                    experience = "experience_blitz"
                )
            )
        )
        // Reload's map is picked by Epic, so its rows come from the rotation.
        BattleRoyaleModes.rememberReload(
            ReloadRotation(
                listOf(
                    reloadSlot("Squid Grounds", "squidgrounds"),
                    reloadSlot("Surf City Remix", "surfcityremix"),
                    reloadSlot("Springfield", "springfield")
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
    }

    @Test
    fun battle_royale_is_the_first_row_and_the_creative_rows_follow() {
        val rows = ModeList.rows(ModeNav(), panels())

        assertEquals(ModeRow.BattleRoyaleEntry, rows.first())
        assertEquals(ModeRow.PanelHeading("Featured", 2), rows[1])
        assertEquals(
            listOf("7865-8305-9184", "playlist_blastberry"),
            rows.filterIsInstance<ModeRow.Creative>().take(2).map { it.row.code }
        )
        assertEquals(
            listOf("Featured", "Combat"),
            rows.filterIsInstance<ModeRow.PanelHeading>().map { it.heading }
        )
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
    fun a_tap_on_battle_royale_gives_build_zero_build_ranked_and_ranked_zero_build() {
        val nav = ModeNav().openBattleRoyale()

        assertEquals(ModeStep.MODES, nav.step)
        assertEquals(
            listOf(
                ModeRow.BattleRoyaleModeRow(BattleRoyaleMode.BUILD),
                ModeRow.BattleRoyaleModeRow(BattleRoyaleMode.ZERO_BUILD),
                ModeRow.BattleRoyaleModeRow(BattleRoyaleMode.RANKED),
                ModeRow.BattleRoyaleModeRow(BattleRoyaleMode.RANKED_ZERO_BUILD),
                ModeRow.Back
            ),
            ModeList.rows(nav, panels())
        )
    }

    @Test
    fun a_tap_on_build_gives_the_build_playlists_in_his_order() {
        val nav = ModeNav().openBattleRoyale().openMode(BattleRoyaleMode.BUILD)
        val rows = ModeList.rows(nav, panels())

        assertEquals(ModeStep.TEAMS, nav.step)
        assertEquals(
            listOf(
                "Battle Royale, Solo",
                "Battle Royale, Duo",
                "Battle Royale, Trio",
                "Battle Royale, Squad",
                "Reload, Springfield, Solo",
                "Reload, Springfield, Duo",
                "Reload, Springfield, Squad"
            ),
            rows.filterIsInstance<ModeRow.TeamRow>().map { it.pair.label }
        )
        assertEquals(ModeRow.Back, rows.last())
    }

    @Test
    fun a_tap_on_zero_build_gives_battle_royale_then_blitz_royale() {
        val nav = ModeNav().openBattleRoyale().openMode(BattleRoyaleMode.ZERO_BUILD)

        assertEquals(
            listOf(
                "Battle Royale, Zero Build, Solo",
                "Battle Royale, Zero Build, Duo",
                "Battle Royale, Zero Build, Squad",
                "Reload, Springfield, Zero Build, Solo",
                "Reload, Springfield, Zero Build, Duo",
                "Reload, Springfield, Zero Build, Squad",
                "Blitz Royale, Solo",
                "Blitz Royale, Six Stack"
            ),
            ModeList.rows(nav, panels()).filterIsInstance<ModeRow.TeamRow>().map { it.pair.label }
        )
    }

    @Test
    fun ranked_and_ranked_zero_build_keep_their_own_rows() {
        val ranked = ModeList.rows(
            ModeNav().openBattleRoyale().openMode(BattleRoyaleMode.RANKED), panels()
        ).filterIsInstance<ModeRow.TeamRow>().map { it.pair.label }
        val rankedZero = ModeList.rows(
            ModeNav().openBattleRoyale().openMode(BattleRoyaleMode.RANKED_ZERO_BUILD), panels()
        ).filterIsInstance<ModeRow.TeamRow>().map { it.pair.label }

        assertEquals(
            listOf(
                "Battle Royale, Ranked, Solo",
                "Reload, Springfield, Ranked, Solo",
                "Reload, Springfield, Ranked, Duo",
                "Reload, Springfield, Ranked, Squad"
            ),
            ranked
        )
        assertEquals(
            listOf(
                "Battle Royale, Ranked Zero Build, Squad",
                "Reload, Springfield, Ranked Zero Build, Solo",
                "Reload, Springfield, Ranked Zero Build, Duo",
                "Reload, Springfield, Ranked Zero Build, Squad"
            ),
            rankedZero
        )
    }

    @Test
    fun every_pair_has_its_own_playlist_code() {
        assertEquals(
            23,
            BattleRoyale.pairs.size
        )
        assertEquals(
            "one code for one pair",
            BattleRoyale.pairs.size,
            BattleRoyale.pairs.map { it.code }.distinct().size
        )
        assertEquals(
            BattleRoyaleMode.ZERO_BUILD,
            BattleRoyale.pairOf("Playlist_NoBuildBR_Duo")?.mode
        )
        assertEquals(
            TeamSize.SIX_STACK,
            BattleRoyale.pairOf("playlist_forbiddenfruitoldnobuildbrstack")?.team
        )
        assertNull(
            "no playlist that no reply named is in the list",
            BattleRoyale.pairOf("playlist_defaulttrio")
        )
    }

    @Test
    fun a_tap_on_squads_starts_the_squads_code_and_nothing_else() {
        val pair = BattleRoyale.pair(BattleRoyaleMode.BUILD, TeamSize.SQUAD)!!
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
    fun the_creative_rows_still_start_with_one_tap() {
        val row = ModeList.rows(ModeNav(), panels())
            .filterIsInstance<ModeRow.Creative>()
            .first { it.row.code == "7865-8305-9184" }
            .row

        val tap = DiscoverList.tap(row) as DiscoverTap.Launch

        assertEquals("7865-8305-9184", tap.code)
        assertTrue("a Creative island keeps its island start", tap.island)
        assertEquals(
            "Star Wars Droid Tycoon, 11.1 thousand players playing now. " +
                "Choose this island to start it.",
            DiscoverList.rowSpoken(row)
        )
    }

    @Test
    fun a_failed_read_is_never_drawn_as_an_empty_list() {
        val after = afterFailedRefresh(emptyList())

        assertEquals(DiscoverList.FAILED_SENTENCE, after.note)
        assertEquals(
            listOf(ModeRow.BattleRoyaleEntry),
            ModeList.rows(ModeNav(), after.panels)
        )
    }

    @Test
    fun back_goes_up_one_step_and_never_past_the_top() {
        val top = ModeNav()
        val modes = top.openBattleRoyale()
        val teams = modes.openMode(BattleRoyaleMode.RANKED)

        assertFalse(top.canGoBack)
        assertEquals(top, top.back())
        assertEquals(modes, teams.back())
        assertEquals(top, modes.back())
        assertTrue(modes.canGoBack)
        assertEquals("Back to Battle Royale.", BattleRoyale.backSpoken(modes))
        assertEquals("Back to Build and Zero Build.", BattleRoyale.backSpoken(teams))
    }

    @Test
    fun the_step_survives_a_rotation() {
        val teams = ModeNav(ModeStep.TEAMS, BattleRoyaleMode.RANKED_ZERO_BUILD)

        assertEquals(teams, ModeNav.decode(teams.encode()))
        assertEquals(ModeNav(ModeStep.MODES), ModeNav.decode("modes"))
        assertEquals(ModeNav(), ModeNav.decode("something else"))
        assertEquals(ModeNav(), ModeNav.decode(null))
    }

    @Test
    fun the_read_back_is_the_pair_code_the_party_carries() {
        val pair = BattleRoyale.pair(BattleRoyaleMode.ZERO_BUILD, TeamSize.DUO)!!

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
    }

    @Test
    fun every_step_reads_one_short_line_with_no_role_words() {
        val lines = mutableListOf(BattleRoyale.ENTRY_SPOKEN)
        for (mode in BattleRoyale.modes) {
            lines += BattleRoyale.modeSpoken(mode)
            lines += BattleRoyale.heading(ModeNav(ModeStep.TEAMS, mode))
        }
        for (pair in BattleRoyale.pairs) lines += pair.spoken
        lines += BattleRoyale.backSpoken(ModeNav(ModeStep.MODES))
        lines += BattleRoyale.backSpoken(ModeNav(ModeStep.TEAMS, BattleRoyaleMode.BUILD))

        for (line in lines) {
            assertTrue("a line is said: $line", line.isNotBlank())
            for (role in listOf("tab", "button", "screen")) {
                assertFalse("no role word in: $line", line.contains(role, ignoreCase = true))
            }
            assertTrue("one sentence, not a paragraph: $line", line.count { it == '.' } <= 2)
        }
    }
}
