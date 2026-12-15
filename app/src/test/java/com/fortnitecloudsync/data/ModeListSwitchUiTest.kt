package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The Mode screen draws one Ranked switch per mode, above the team sizes. */
class ModeListSwitchUiTest {

    private val screen: String
        get() = File("src/main/java/com/fortnitecloudsync/ui/ModeListScreen.kt").readText()

    @Test
    fun there_is_one_switch_per_mode_above_the_team_sizes() {
        val text = screen
        assertEquals("only the mode switch draws a Switch", 1, Regex("""Switch\(""").findAll(text).count())
        assertTrue(
            "the switch is only drawn where the links answer a ranked code",
            text.contains("BattleRoyale.rankedAvailable(nav.game, mode)")
        )
        val ranked = text.indexOf("item(key = \"ranked-switch\")")
        val rows = text.indexOf("val rows = ModeList.rows(nav)")
        assertTrue("the switch is not above the team rows", ranked in 1 until rows)
    }

    @Test
    fun the_team_row_has_no_switch_and_says_only_what_it_is() {
        val card = screen.substringAfter("private fun TeamCard(").substringBefore("private fun ModeCard(")
        assertFalse("a team row still draws a switch", card.contains("Switch("))
        assertTrue("a team row does not use its own spoken line", card.contains("pair.spoken"))
    }

    @Test
    fun talkback_reads_only_ranked_and_its_state() {
        val text = screen
        assertTrue(text.contains("contentDescription = \"Ranked\""))
        assertTrue(text.contains("stateDescription = if (rankedOn) \"on\" else \"off\""))
        assertTrue(text.contains("role = Role.Switch"))
    }

    @Test
    fun the_switch_is_said_as_the_mode_short_line_when_it_changes() {
        val toggle = File("src/main/java/com/fortnitecloudsync/ui/ShellActionWiring.kt").readText()
        assertTrue(toggle.contains("BattleRoyale.flipRanked("))
        val speaker = File("src/main/java/com/fortnitecloudsync/data/BattleRoyaleFamily.kt").readText()
        assertTrue(speaker.contains("fun modeToggleLine("))
        assertTrue(speaker.contains("if (RankedChoice.isOn(game, mode)) parts += \"Ranked\""))
        assertTrue(speaker.contains("parts += last.label"))
    }
}
