package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The steps each kind of target has, from his own words:
 *
 * "Fill only means something in duos, trios and squads. A solo match has no
 * teammates, so the setting is there and does nothing." and "Creative only has
 * private or public."
 */
class ChangeStepsTest {

    private val zeroBuild = ModeCatalog.byKey("zero-build")!!
    private val battleRoyale = ModeCatalog.byKey("br")!!

    private fun chooseTeam(teamKey: String): PendingChange =
        ShellState()
            .choose(ChangeTarget.playlist(zeroBuild))
            .startChange(teamKey)
            .pendingChange!!

    @Test
    fun a_solo_target_has_no_fill_step() {
        val pending = chooseTeam("solo")
        assertEquals(ChangeStep.PRIVACY, pending.step)
        assertFalse(pending.hasFillStep)
        assertNull("fill is not asked, so it has no answer", pending.fill)
    }

    @Test
    fun a_duo_target_has_a_fill_step() {
        val pending = chooseTeam("duo")
        assertEquals(ChangeStep.FILL, pending.step)
        assertTrue(pending.hasFillStep)
    }

    @Test
    fun a_trio_target_has_a_fill_step() {
        val pending = chooseTeam("trio")
        assertEquals(ChangeStep.FILL, pending.step)
        assertTrue(pending.hasFillStep)
    }

    /**
     * The shell builds the request with no fill for a solo target, so the runner
     * has no fill step to send: no fill PATCH, and no word about fill.
     */
    @Test
    fun a_solo_change_sends_no_fill_patch_and_says_nothing_about_fill() {
        val pending = chooseTeam("solo")
        val calls = mutableListOf<String>()
        val runner = ModeChange(
            launch = { _, _ ->
                calls += "launch"
                SwitchReport(true, "Epic told the game to switch. The lobby should change now.", "code")
            },
            setFill = { calls += "fill"; FillReport(true, "The party kept fill on.", "fill") },
            setPrivacy = { calls += "privacy"; PrivacyReport(true, "kept", "privacy") },
            readBack = { calls += "read-back"; PartyNow("Zero Build", "Solo", null, Joinability.INVITE_ONLY) }
        )
        val now = PartyNow("Zero Build", "Solo")
        val outcome = runner.run(
            ChangeRequest(
                modeKey = zeroBuild.key,
                modeName = zeroBuild.name,
                teamKey = "solo",
                fill = if (pending.hasFillStep) pending.fill else null,
                privacy = Joinability.INVITE_ONLY
            ),
            now
        )

        assertEquals(listOf("launch", "privacy", "read-back"), calls)
        assertTrue(outcome.ok)
        outcome.sentences.forEach { sentence ->
            assertFalse(sentence, sentence.contains("fill", ignoreCase = true))
        }
        assertEquals("Now: Zero Build, Solo.", outcome.sentences.first())
        assertEquals("Zero Build, Solo.", outcome.sentences.last())
    }

    @Test
    fun an_island_has_a_privacy_step_and_no_fill_step() {
        val target = ChangeTarget.island("7865-8305-9184", "Star Wars Droid Tycoon")
        val state = ShellState().startIslandChange(target)
        val pending = state.pendingChange!!

        assertEquals(ChangeStep.PRIVACY, pending.step)
        assertTrue(pending.target.isIsland)
        assertFalse(pending.hasFillStep)
        assertNull(pending.fill)
        assertTrue("an island offers no team size", pending.target.teams.isEmpty())
    }

    @Test
    fun the_kind_sentence_names_a_playlist_and_an_island() {
        assertEquals("Zero Build, a playlist.", ChangeVoice.kind("Zero Build", TargetKind.PLAYLIST))
        assertEquals(
            "Star Wars Droid Tycoon, a Creative island.",
            ChangeVoice.kind("Star Wars Droid Tycoon", TargetKind.ISLAND)
        )
        assertEquals(
            "Zero Build, a playlist.",
            ChangeTarget.playlist(zeroBuild).kindSpoken
        )
        assertEquals(
            "Star Wars Droid Tycoon, a Creative island.",
            ChangeTarget.island("7865-8305-9184", "Star Wars Droid Tycoon").kindSpoken
        )
    }

    @Test
    fun the_state_line_leaves_fill_out_when_there_is_none() {
        assertEquals("Now: Zero Build, Solo.", ChangeVoice.now(PartyNow("Zero Build", "Solo")))
        assertEquals("Zero Build, Solo.", ChangeVoice.after(PartyNow("Zero Build", "Solo")))
        assertEquals(
            "Now: Zero Build, Squad, fill on.",
            ChangeVoice.now(PartyNow("Zero Build", "Squad", Fill.ON))
        )
    }

    @Test
    fun trio_is_offered_where_the_target_has_a_code_for_it() {
        // Battle Royale has one code for every team size, so Trio is allowed.
        assertTrue(battleRoyale.teams.contains(TeamSize.TRIO))
        assertEquals("experience_br", battleRoyale.codeFor(TeamSize.TRIO))
        assertEquals(
            "Battle Royale. Team sizes: solo, 1 player, duo, 2 players, " +
                "trio, 3 players, squad, 4 players.",
            battleRoyale.spoken
        )

        // Zero Build keeps the codes it has: no trio code, so no trio button.
        assertFalse(zeroBuild.teams.contains(TeamSize.TRIO))
        assertNull(zeroBuild.codeFor(TeamSize.TRIO))
    }

    @Test
    fun a_row_offers_only_the_team_sizes_its_own_record_has() {
        val trioRow = DiscoverRow("playlist_trios", "Trios", null, teamSize = 3)
        assertEquals(listOf("solo", "duo", "trio"), trioRow.teams.map { it.key })
        assertEquals("trio", trioRow.teamKey)

        val soloRow = DiscoverRow("playlist_solo", "Solos", null, teamSize = 1)
        assertEquals(listOf("solo"), soloRow.teams.map { it.key })

        val squadRow = DiscoverRow("playlist_blitz", "Blitz", null, teamSize = 4)
        assertEquals(listOf("solo", "duo", "trio", "squad"), squadRow.teams.map { it.key })
        assertEquals("squad", squadRow.teamKey)

        val islandRow = DiscoverRow("7865-8305-9184", "Star Wars Droid Tycoon", null)
        assertTrue("an island reply gives no team size", islandRow.teams.isEmpty())
        assertNull(islandRow.teamKey)
    }

    @Test
    fun a_party_of_three_is_a_trio() {
        assertEquals("trio", PartyStatusLine.teamFromSize(3))
        assertEquals("squad", PartyStatusLine.teamFromSize(4))
    }
}
