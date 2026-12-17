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
 * teammates, so the setting is there and does nothing."
 */
class ChangeStepsTest {

    /** A row Fortnite listed, with its own code, name and team sizes. */
    private val zeroBuild = ChangeTarget.row(
        SearchRow("playlist_nobuildbr_squad", "Zero Build", teamSize = 4)
    )

    private fun chooseTeam(teamKey: String): PendingChange =
        ShellState()
            .choose(zeroBuild)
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
     * Fill is part of the request now, not a follow-up: a change with no Fill
     * choice is refused before anything is sent.
     */
    @Test
    fun a_change_without_fill_is_refused_and_sends_nothing() {
        val calls = mutableListOf<String>()
        val runner = ModeChange(
            launch = { _, _ -> calls += "launch"; SwitchReport(true, "sent", "code") },
            setFill = { calls += "fill"; FillReport(true, "kept", "fill") },
            setPrivacy = { calls += "privacy"; PrivacyReport(true, "kept", "privacy") },
            readBack = { calls += "read-back"; PartyNow("Zero Build", "Solo") }
        )
        val outcome = runner.run(
            ChangeRequest(
                modeKey = zeroBuild.code.orEmpty(),
                modeName = zeroBuild.name,
                teamKey = "squad",
                fill = null,
                privacy = Joinability.INVITE_ONLY
            ),
            PartyNow("Zero Build", "Squad")
        )

        assertEquals(emptyList<String>(), calls)
        assertFalse(outcome.ok)
        assertEquals(listOf(ModeChange.FILL_REQUIRED), outcome.sentences)
    }

    /** A solo match has no fill step, so Fill is ignored and never spoken. */
    @Test
    fun a_solo_change_ignores_fill_and_still_sends_privacy() {
        val pending = chooseTeam("solo")
        assertFalse("solo still has no fill step of its own", pending.hasFillStep)
        val calls = mutableListOf<String>()
        val runner = ModeChange(
            launch = { _, _ ->
                calls += "launch"
                SwitchReport(true, "Epic told the game to switch. The lobby should change now.", "code")
            },
            setFill = { calls += "fill"; FillReport(true, "The party kept fill on.", "fill") },
            setPrivacy = { calls += "privacy"; PrivacyReport(true, "kept", "privacy") },
            readBack = {
                calls += "read-back"
                PartyNow("Zero Build", "Solo", fill = null, joinability = Joinability.INVITE_ONLY)
            }
        )
        val outcome = runner.run(
            ChangeRequest(
                modeKey = zeroBuild.code.orEmpty(),
                modeName = zeroBuild.name,
                teamKey = "solo",
                fill = Fill.ON,
                privacy = Joinability.INVITE_ONLY
            ),
            PartyNow("Zero Build", "Solo")
        )

        assertEquals(listOf("launch", "privacy", "read-back"), calls)
        assertTrue(outcome.ok)
        assertTrue(
            "the change is named before it is sent without Fill: ${outcome.sentences}",
            outcome.sentences.any { it == "Zero Build, Solo. Sending that now." }
        )
        assertEquals("Zero Build, Solo.", outcome.sentences.last())
        assertTrue(
            "no sentence may speak fill for Solo: ${outcome.sentences}",
            outcome.sentences.none { it.contains("fill", ignoreCase = true) }
        )
    }

    @Test
    fun the_kind_sentence_names_a_playlist() {
        assertEquals("Zero Build, a playlist.", ChangeVoice.kind("Zero Build", TargetKind.PLAYLIST))
        assertEquals("Zero Build, a playlist.", zeroBuild.kindSpoken)
    }

    @Test
    fun the_state_line_omits_unknown_fill_in_solo_but_says_it_for_other_teams() {
        assertEquals(
            "Now: Zero Build, Solo.",
            ChangeVoice.now(PartyNow("Zero Build", "Solo"))
        )
        assertEquals(
            "Zero Build, Solo.",
            ChangeVoice.after(PartyNow("Zero Build", "Solo"))
        )
        assertEquals(
            "Now: Zero Build, Squad, fill not known.",
            ChangeVoice.now(PartyNow("Zero Build", "Squad"))
        )
        assertEquals(
            "Zero Build, Squad, fill not known.",
            ChangeVoice.after(PartyNow("Zero Build", "Squad"))
        )
        assertEquals(
            "Now: Zero Build, Squad, fill on.",
            ChangeVoice.now(PartyNow("Zero Build", "Squad", Fill.ON))
        )
        // Fill is left out only where it has no meaning at all: no team size.
        assertEquals("Now: Zero Build.", ChangeVoice.now(PartyNow("Zero Build", "")))
    }

    @Test
    fun a_target_offers_only_the_team_sizes_its_own_reply_named() {
        // The row's record said four players on a team, so all four are offered.
        assertEquals(
            listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.TRIO, TeamSize.SQUAD),
            zeroBuild.teams
        )
        // The code is the row's own, and the app keeps no code of its own.
        assertEquals("playlist_nobuildbr_squad", zeroBuild.code)
    }

    @Test
    fun a_row_offers_only_the_team_sizes_its_own_record_has() {
        val trioRow = SearchRow("playlist_trios", "Trios", teamSize = 3)
        assertEquals(listOf("solo", "duo", "trio"), trioRow.teams.map { it.key })
        assertEquals("trio", trioRow.teamKey)

        val soloRow = SearchRow("playlist_solo", "Solos", teamSize = 1)
        assertEquals(listOf("solo"), soloRow.teams.map { it.key })

        val squadRow = SearchRow("playlist_blitz", "Blitz", teamSize = 4)
        assertEquals(listOf("solo", "duo", "trio", "squad"), squadRow.teams.map { it.key })
        assertEquals("squad", squadRow.teamKey)

    }

    @Test
    fun a_party_of_three_is_a_trio() {
        assertEquals("trio", PartyStatusLine.teamFromSize(3))
        assertEquals("squad", PartyStatusLine.teamFromSize(4))
    }
}
