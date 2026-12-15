package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.BrPlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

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

private fun creative(code: String, title: String = "Star Wars Droid Tycoon") =
    DiscoverRow(code = code, title = title, playersNow = 11_116)

private fun panels() = listOf(
    DiscoverPanel(
        "Featured",
        listOf(creative("7865-8305-9184"), creative("playlist_blastberry", "BlastBerry"))
    ),
    DiscoverPanel("Combat", listOf(creative("playlist_redvblue", "Red versus Blue")))
)

/**
 * The Mode tab's Battle Royale entry: one row first, then Build and Zero Build,
 * then the team sizes of each mode, each with its own playlist code.
 */
class ModeBattleRoyaleTest {

    @Before
    fun open_the_gate() {
        LaunchGuard.clear()
        // The family one live links read sends. The app holds no playlist of its
        // own, so every pair on the tab comes from this reply.
        BattleRoyaleModes.remember(
            listOf(
                BrPlaylist("playlist_defaultsolo", "Solo", "Product.BR.Solo"),
                BrPlaylist("playlist_defaultduo", "Duos", "Product.BR.Duo"),
                BrPlaylist("playlist_defaulttrios", "Trios", "Product.BR.Trio"),
                BrPlaylist("playlist_defaultsquad", "Squads", "Product.BR.Squad"),
                BrPlaylist("playlist_nobuildbr_solo", "Solo", "Product.BR.NoBuild.Solo"),
                BrPlaylist("playlist_nobuildbr_duo", "Duos", "Product.BR.NoBuild.Duo"),
                BrPlaylist("playlist_nobuildbr_squad", "Squads", "Product.BR.NoBuild.Squad")
            )
        )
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
        // Epic's order is kept: Combat comes after Featured.
        assertEquals(
            listOf("Featured", "Combat"),
            rows.filterIsInstance<ModeRow.PanelHeading>().map { it.heading }
        )
        assertEquals(
            listOf("7865-8305-9184", "playlist_blastberry", "playlist_redvblue"),
            rows.filterIsInstance<ModeRow.Creative>().map { it.row.code }
        )
    }

    @Test
    fun the_entry_is_one_merged_row_named_the_way_epic_names_it() {
        assertEquals("Battle Royale", BattleRoyale.NAME)
        assertEquals(
            "Battle Royale. Opens Build and Zero Build.",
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
    fun a_tap_on_battle_royale_gives_build_then_zero_build() {
        val nav = ModeNav().openBattleRoyale()

        assertEquals(ModeStep.MODES, nav.step)
        assertEquals(
            listOf(ModeRow.BattleRoyaleModeRow(BattleRoyaleMode.BUILD), ModeRow.BattleRoyaleModeRow(BattleRoyaleMode.ZERO_BUILD)),
            ModeList.rows(nav, panels()).dropLast(1)
        )
        // The Creative list is not under an open Battle Royale step: the step is
        // the two modes and one way back.
        assertEquals(ModeRow.Back, ModeList.rows(nav, panels()).last())
    }

    @Test
    fun a_tap_on_build_gives_the_four_team_sizes_in_fortnites_order() {
        val nav = ModeNav().openBattleRoyale().openMode(BattleRoyaleMode.BUILD)
        val rows = ModeList.rows(nav, panels())

        assertEquals(ModeStep.TEAMS, nav.step)
        assertEquals(
            listOf("Solo", "Duos", "Trios", "Squads"),
            rows.filterIsInstance<ModeRow.TeamRow>().map { it.pair.label }
        )
        assertEquals(
            listOf("solo", "duo", "trio", "squad"),
            rows.filterIsInstance<ModeRow.TeamRow>().map { it.pair.team.key }
        )
        assertEquals(ModeRow.Back, rows.last())
    }

    @Test
    fun a_tap_on_zero_build_gives_only_the_sizes_it_has() {
        val nav = ModeNav().openBattleRoyale().openMode(BattleRoyaleMode.ZERO_BUILD)

        assertEquals(
            listOf("Solo", "Duos", "Squads"),
            ModeList.rows(nav, panels()).filterIsInstance<ModeRow.TeamRow>().map { it.pair.label }
        )
        assertNull("no Zero Build Trios code is proved", BattleRoyale.pair(BattleRoyaleMode.ZERO_BUILD, TeamSize.TRIO))
    }

    @Test
    fun every_pair_has_its_own_playlist_code() {
        assertEquals(
            listOf(
                "playlist_defaultsolo",
                "playlist_defaultduo",
                "playlist_defaulttrios",
                "playlist_defaultsquad",
                "playlist_nobuildbr_solo",
                "playlist_nobuildbr_duo",
                "playlist_nobuildbr_squad"
            ),
            BattleRoyale.pairs.map { it.code }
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
    fun a_zero_build_pair_starts_its_own_code() {
        for (team in listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.SQUAD)) {
            LaunchGuard.clear()
            val pair = BattleRoyale.pair(BattleRoyaleMode.ZERO_BUILD, team)!!
            val transport = PairTransport(200 to NOTIFIED)
            val report = ModeSwitch({ TOKEN }, transport)
                .launchCode(pair.code, pair.team.key, pair.modeName)

            assertTrue(report.ok)
            assertTrue(
                transport.requests.single().url.endsWith("/launch/link/${pair.code}")
            )
        }
    }

    @Test
    fun a_pair_code_with_another_team_size_sends_nothing() {
        val transport = PairTransport(200 to NOTIFIED)

        val report = ModeSwitch({ TOKEN }, transport)
            .launchCode("playlist_nobuildbr_duo", "squad", "Zero Build")

        assertFalse(report.ok)
        assertEquals(
            "That code starts Duos, not Squads. Nothing was sent.",
            report.spoken
        )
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
        // The Battle Royale entry is not a Creative row and is not dropped by a
        // failed Creative read; no Creative row is invented to fill the gap.
        assertEquals(
            listOf(ModeRow.BattleRoyaleEntry),
            ModeList.rows(ModeNav(), after.panels)
        )
    }

    @Test
    fun back_goes_up_one_step_and_never_past_the_top() {
        val top = ModeNav()
        val modes = top.openBattleRoyale()
        val teams = modes.openMode(BattleRoyaleMode.BUILD)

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
        val teams = ModeNav(ModeStep.TEAMS, BattleRoyaleMode.ZERO_BUILD)

        assertEquals(teams, ModeNav.decode(teams.encode()))
        assertEquals(ModeNav(ModeStep.MODES), ModeNav.decode("modes"))
        assertEquals(ModeNav(), ModeNav.decode("something else"))
        assertEquals(ModeNav(), ModeNav.decode(null))
    }

    @Test
    fun the_read_back_is_the_pair_code_the_party_carries() {
        val pair = BattleRoyale.pair(BattleRoyaleMode.ZERO_BUILD, TeamSize.DUO)!!

        // The party record keeps the code in either case, so the read-back is a
        // code compare and never a name compare.
        assertTrue(pair.code.equals("Playlist_NoBuildBR_Duo", ignoreCase = true))
        assertEquals(pair, BattleRoyale.pairOf("Playlist_NoBuildBR_Duo"))

        val confirmed = BattleRoyale.confirmed(pair)
        assertEquals("Zero Build, Duos. The party holds it now.", confirmed)
        val notHeld = BattleRoyale.notHeld(pair)
        assertEquals(
            "Zero Build, Duos did not take. The party still holds another mode, so try again.",
            notHeld
        )
        for (line in listOf(confirmed, notHeld, BattleRoyale.NOT_READ)) {
            assertFalse("a code is never read: $line", line.contains("playlist_"))
            assertTrue("a failure says what to do: $line",
                !line.contains("did not take") || line.contains("try again"))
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
