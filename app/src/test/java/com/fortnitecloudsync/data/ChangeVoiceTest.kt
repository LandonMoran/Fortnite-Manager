package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun now(
    mode: String = "Zero Build",
    team: String = "Solo",
    fill: Fill = Fill.OFF
) = PartyNow(mode, team, fill)

class ChangeVoiceTest {

    @Test
    fun the_state_before_a_change_is_one_sentence() {
        assertEquals("Now: Zero Build, Solo.", ChangeVoice.now(now()))
        assertEquals(
            "Now: Zero Build, Squad, fill on.",
            ChangeVoice.now(now(team = "Squad", fill = Fill.ON))
        )
    }

    @Test
    fun a_solo_target_with_unknown_fill_does_not_say_a_fill_value() {
        val solo = PartyNow("Zero Build", "Solo", fill = null, teamKey = "solo")
        assertEquals("Now: Zero Build, Solo.", ChangeVoice.now(solo))
        assertEquals(
            "Zero Build, Solo. Sending that now.",
            ChangeVoice.willChange(
                ChangeRequest("zero-build", "Zero Build", "solo", fill = null)
            )
        )
        assertEquals("Zero Build, Solo.", ChangeVoice.after(solo))
        assertEquals(
            "Mode held, but fill did not. The party says Zero Build, Solo.",
            ChangeVoice.partial(listOf("Mode"), listOf("fill"), solo)
        )
    }

    @Test
    fun a_change_that_names_fill_keeps_it_lowercase_mid_sentence() {
        assertEquals(
            "Zero Build, Squads, fill on. Sending that now.",
            ChangeVoice.willChange(
                ChangeRequest("zero-build", "Zero Build", "squad", fill = Fill.ON)
            )
        )
    }

    @Test
    fun the_state_after_a_change_is_the_partys_own_words() {
        assertEquals(
            "Zero Build, Squad, fill on.",
            ChangeVoice.after(now(team = "Squad", fill = Fill.ON))
        )
    }

    @Test
    fun a_half_change_names_what_held_and_what_did_not() {
        val after = now(team = "Squad", fill = Fill.ON)
        assertEquals(
            "Mode and team size held, but fill did not. The party says Zero Build, Squad, fill on.",
            ChangeVoice.partial(listOf("Mode", "team size"), listOf("fill"), after)
        )
    }

    @Test
    fun nothing_holding_is_said_plainly() {
        val after = now()
        assertEquals(
            "Nothing held. Mode did not change. The party says Zero Build, Solo.",
            ChangeVoice.partial(emptyList(), listOf("mode"), after)
        )
    }

    @Test
    fun a_party_that_cannot_be_read_is_not_reported_as_changed() {
        assertEquals(
            "The change is not confirmed. The party could not be read back.",
            ChangeVoice.unconfirmed()
        )
    }

    @Test
    fun every_sentence_is_short_enough_to_hear_once() {
        val sentences = listOf(
            ChangeVoice.now(now()),
            ChangeVoice.after(now(team = "Squad", fill = Fill.ON)),
            ChangeVoice.partial(listOf("Mode", "team size", "fill"), listOf("party privacy"), now()),
            ChangeVoice.unconfirmed()
        )
        sentences.forEach { sentence ->
            val words = sentence.split(" ").count { it.isNotBlank() }
            assertTrue("$words words is too long: $sentence", words < 25)
            assertTrue(sentence.endsWith("."))
        }
    }

    @Test
    fun no_sentence_names_the_launch_option() {
        val sentences = listOf(
            ChangeVoice.now(now()),
            ChangeVoice.after(now()),
            ChangeVoice.partial(emptyList(), listOf("mode"), now()),
            ChangeVoice.unconfirmed()
        )
        sentences.forEach { sentence ->
            assertFalse(sentence, sentence.contains("MatchFill"))
            assertFalse(sentence, sentence.contains("SquadFill"))
            assertFalse(sentence, sentence.contains("/Fortnite.com"))
        }
    }

    @Test
    fun a_sentence_is_tidied_and_capitalised() {
        assertEquals("Zero Build, Solo, no fill.", ChangeVoice.sentence("  zero Build,  Solo, no fill "))
        assertEquals("Now: Zero Build, Solo, no fill.", ChangeVoice.sentence("Now: Zero Build, Solo, no fill."))
    }
}
