package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val LAUNCHED = "Epic told the game to switch. The lobby should change now."

private fun nowState(team: String = "Solo", fill: Fill = Fill.OFF) =
    PartyNow("Zero Build", team, fill)

private fun after(team: String = "Squad", fill: Fill = Fill.ON, joinability: Joinability? = null) =
    PartyNow("Zero Build", team, fill, joinability)

class ModeChangeTest {

    private fun runner(
        calls: MutableList<String>,
        launchReport: SwitchReport = SwitchReport(true, LAUNCHED, "code"),
        fillReport: FillReport = FillReport(true, "The party kept fill on.", "fill"),
        privacyReport: PrivacyReport = PrivacyReport(true, "The party service kept both settings.", "privacy"),
        readBack: () -> PartyNow? = { after(joinability = Joinability.INVITE_ONLY) }
    ): ModeChange = ModeChange(
        launch = { _, _ -> calls += "launch"; launchReport },
        setFill = { _ -> calls += "fill"; fillReport },
        setPrivacy = { _ -> calls += "privacy"; privacyReport },
        readBack = { calls += "read-back"; readBack() }
    )

    @Test
    fun the_change_runs_in_his_order_and_says_the_state_first() {
        val calls = mutableListOf<String>()
        val outcome = runner(calls).run(
            ChangeRequest(
                modeKey = "zero-build",
                modeName = "Zero Build",
                teamKey = "squad",
                fill = Fill.ON,
                privacy = Joinability.INVITE_ONLY
            ),
            nowState()
        )
        assertEquals(listOf("launch", "fill", "privacy", "read-back"), calls)
        assertTrue(outcome.ok)
        assertEquals("Now: Zero Build, Solo, no fill.", outcome.sentences.first())
        assertEquals("Zero Build, Squad, fill on.", outcome.sentences.last())
    }

    @Test
    fun a_failed_launch_sends_nothing_else() {
        val calls = mutableListOf<String>()
        val failed = SwitchReport(false, "The mode did not change. Epic said no.", "code")
        val outcome = runner(calls, launchReport = failed).run(
            ChangeRequest("zero-build", "Zero Build", "squad", Fill.ON, Joinability.OPEN),
            nowState()
        )
        assertEquals(listOf("launch"), calls)
        assertFalse(outcome.ok)
        // The state, what will change, then the launch's own sentence.
        assertEquals(3, outcome.sentences.size)
    }

    @Test
    fun a_change_with_no_fill_is_refused_and_sends_nothing() {
        val calls = mutableListOf<String>()
        val outcome = runner(calls).run(
            ChangeRequest("zero-build", "Zero Build", "squad", fill = null, privacy = null),
            nowState()
        )
        assertTrue("a change without fill was sent", calls.isEmpty())
        assertFalse(outcome.ok)
        assertEquals(listOf(ModeChange.FILL_REQUIRED), outcome.sentences)
    }

    @Test
    fun a_solo_change_with_unknown_fill_sends_without_a_fill_write() {
        val calls = mutableListOf<String>()
        val solo = PartyNow("Zero Build", "Solo", fill = null, teamKey = "solo")
        val outcome = runner(calls, readBack = { solo }).run(
            ChangeRequest("zero-build", "Zero Build", "solo", fill = null, privacy = null),
            solo
        )
        assertEquals(listOf("launch", "read-back"), calls)
        assertTrue("solo change failed: ${outcome.sentences}", outcome.ok)
        assertEquals("Now: Zero Build, Solo.", outcome.sentences.first())
        assertEquals("Zero Build, Solo. Sending that now.", outcome.sentences[1])
        assertEquals("Zero Build, Solo.", outcome.sentences.last())
    }

    @Test
    fun the_change_is_named_before_it_is_sent() {
        val calls = mutableListOf<String>()
        val outcome = runner(calls).run(
            ChangeRequest("zero-build", "Zero Build", "squad", Fill.ON, null),
            nowState()
        )
        // The mode, the team size and fill, before the first request.
        assertEquals("Zero Build, Squads, Fill on. Sending that now.", outcome.sentences[1])
        assertEquals(1, calls.count { it == "launch" })
    }

    @Test
    fun a_part_that_did_not_hold_is_named_with_the_part_that_did() {
        val calls = mutableListOf<String>()
        val outcome = runner(calls, readBack = { after(team = "Solo", fill = Fill.ON) }).run(
            ChangeRequest("zero-build", "Zero Build", "squad", Fill.ON, null),
            nowState()
        )
        assertFalse(outcome.ok)
        assertEquals(
            "Mode and fill held, but team size did not. The party says Zero Build, Solo, fill on.",
            outcome.sentences.last()
        )
    }

    @Test
    fun a_fill_the_party_did_not_keep_is_named_too() {
        val calls = mutableListOf<String>()
        val outcome = runner(calls, readBack = { after(fill = Fill.OFF) }).run(
            ChangeRequest("zero-build", "Zero Build", "squad", Fill.ON, null),
            nowState()
        )
        assertFalse(outcome.ok)
        assertEquals(
            "Mode and team size held, but fill did not. The party says Zero Build, Squad, no fill.",
            outcome.sentences.last()
        )
    }

    @Test
    fun a_privacy_the_party_did_not_keep_is_named_too() {
        val calls = mutableListOf<String>()
        val outcome = runner(calls, readBack = { after(joinability = Joinability.OPEN) }).run(
            ChangeRequest("zero-build", "Zero Build", "squad", Fill.ON, Joinability.INVITE_ONLY),
            nowState()
        )
        assertFalse(outcome.ok)
        assertTrue(outcome.sentences.last().contains("party privacy did not"))
    }

    @Test
    fun a_party_that_cannot_be_read_back_is_not_confirmed() {
        val calls = mutableListOf<String>()
        val outcome = runner(calls, readBack = { null }).run(
            ChangeRequest("zero-build", "Zero Build", "squad", Fill.ON, null),
            nowState()
        )
        assertFalse(outcome.ok)
        assertEquals(ChangeVoice.unconfirmed(), outcome.sentences.last())
    }

    @Test
    fun the_before_sentence_is_spoken_before_the_first_request() {
        val calls = mutableListOf<String>()
        val observed = mutableListOf<String>()
        val runner = ModeChange(
            launch = { _, _ ->
                observed += "launch"; calls += "launch"
                SwitchReport(true, LAUNCHED, "code")
            },
            setFill = { calls += "fill"; FillReport(true, "kept", "fill") },
            setPrivacy = { calls += "privacy"; PrivacyReport(true, "kept", "privacy") },
            readBack = { calls += "read-back"; after() }
        )
        runner.run(ChangeRequest("zero-build", "Zero Build", "squad", Fill.ON, null), nowState())
        assertEquals(listOf("launch", "fill", "read-back"), calls)
        assertEquals(listOf("launch"), observed)
    }

    @Test
    fun no_step_sentence_names_the_launch_option() {
        val calls = mutableListOf<String>()
        val outcome = runner(calls, readBack = { after() }).run(
            ChangeRequest("zero-build", "Zero Build", "squad", Fill.ON, Joinability.OPEN),
            nowState()
        )
        outcome.sentences.forEach { sentence ->
            assertFalse(sentence, sentence.contains("MatchFill"))
            assertFalse(sentence, sentence.contains("/Fortnite.com"))
        }
    }
}
