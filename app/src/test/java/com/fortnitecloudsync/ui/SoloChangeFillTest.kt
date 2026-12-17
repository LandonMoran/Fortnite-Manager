package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.ChangeRequest
import com.fortnitecloudsync.data.ChangeTarget
import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.FillReport
import com.fortnitecloudsync.data.ModeChange
import com.fortnitecloudsync.data.PartyNow
import com.fortnitecloudsync.data.PrivacyReport
import com.fortnitecloudsync.data.SearchRow
import com.fortnitecloudsync.data.ShellState
import com.fortnitecloudsync.data.SwitchReport
import com.fortnitecloudsync.data.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A Solo mode change has no fill step, but it still sends and speaks.
 *
 * The fill value is taken from the live party or the saved mode, and the
 * refusal sentence is kept inside the fill-step branch only.
 */
class SoloChangeFillTest {

    private val shell: String
        get() = File("src/main/java/com/fortnitecloudsync/ui/MainViewModelShell.kt").readText()

    @Test
    fun a_solo_change_always_gets_fill_from_the_party_or_saved_mode() {
        val block = shell
            .substringAfter("// His answer wins")
            .substringBefore("// A privacy write")
        assertTrue(
            "the fill value is not taken for every change",
            block.contains(
                "val chosenFill = FillForChange.of(pending.fill, _state.value.partyFill, usual.fill)"
            )
        )
        assertFalse(
            "solo still sets its fill value to null",
            Regex("""val chosenFill = if \(pending\.hasFillStep\)""").containsMatchIn(block)
        )
        assertTrue(
            "only a change with a fill step may stop for an unknown fill",
            Regex("""(?s)if \(chosenFill == null && pending\.hasFillStep\) \{.*?return@launchWithLoading""")
                .containsMatchIn(block)
        )
        assertTrue(
            "an unknown fill with no visible Home switch must ask Fill instead of dead-ending",
            block.contains("if (!fillControlVisible(_state.value)) {") &&
                block.contains("askFill(pending)") &&
                block.contains("speak(FillForChange.ASK)")
        )
        assertFalse(
            "a solo change is still refused when Fill is unknown",
            Regex("""if \(chosenFill == null\) \{""").containsMatchIn(block)
        )
        assertTrue(
            "the spoken fill must stay null for a solo target",
            shell.contains("if (!pending.hasFillStep) now = now.copy(fill = null)")
        )
    }

    @Test
    fun a_solo_change_with_no_fill_answer_sends_with_the_live_party_fill() {
        val target = ChangeTarget.row(
            SearchRow("playlist_nobuildbr_squad", "Zero Build", teamSize = 4)
        )
        val pending = ShellState()
            .choose(target)
            .startChange("solo")
            .pendingChange!!
        assertFalse(pending.hasFillStep)
        assertNull(pending.fill)

        val chosenFill = FillForChange.of(pending.fill, Fill.ON, false)
        assertEquals(Fill.ON, chosenFill)

        val calls = mutableListOf<String>()
        val outcome = ModeChange(
            launch = { _, _ ->
                calls += "launch"
                SwitchReport(true, "Epic told the game to switch. The lobby should change now.", "code")
            },
            setFill = { calls += "fill"; FillReport(true, "The party kept fill on.", "fill") },
            setPrivacy = { calls += "privacy"; PrivacyReport(true, "kept", "privacy") },
            readBack = {
                calls += "read-back"
                PartyNow("Zero Build", "Solo", Fill.ON, null)
            }
        ).run(
            ChangeRequest(
                modeKey = target.code.orEmpty(),
                modeName = target.name,
                teamKey = "solo",
                fill = chosenFill,
                privacy = null
            ),
            PartyNow("Zero Build", "Solo", fill = null)
        )

        assertEquals(listOf("launch", "fill", "read-back"), calls)
        assertTrue("solo change did not send or report: ${outcome.sentences}", outcome.ok)
        assertTrue(
            "the change did not say the mode before sending: ${outcome.sentences}",
            outcome.sentences.first().startsWith("Now: Zero Build, Solo")
        )
        assertEquals("Zero Build, Solo, fill on.", outcome.sentences.last())
    }
}
