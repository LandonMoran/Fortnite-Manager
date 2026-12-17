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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A Solo mode change has no fill step, so it never sends, speaks, or waits for Fill.
 *
 * Fill is resolved only when the pending change has a fill step. ModeChange and
 * ChangeVoice also ignore any fill on a Solo request, as a second guard.
 */
class SoloChangeFillTest {

    private val shell: String
        get() = File("src/main/java/com/fortnitecloudsync/ui/MainViewModelShell.kt").readText()
    private val modeChange: String
        get() = File("src/main/java/com/fortnitecloudsync/data/ModeChange.kt").readText()
    private val voice: String
        get() = File("src/main/java/com/fortnitecloudsync/data/ChangeVoice.kt").readText()

    @Test
    fun a_solo_change_never_gets_or_waits_for_fill() {
        val block = shell
            .substringAfter("// His answer wins")
            .substringBefore("// A privacy write")
        assertTrue(
            "fill is not resolved only for a change with a fill step",
            block.contains("val chosenFill = if (pending.hasFillStep) {")
        )
        assertTrue("a change with no fill step sets Fill to null", block.contains("} else null"))
        assertFalse(
            "solo still resolves Fill unconditionally",
            block.contains("val chosenFill = FillForChange.of(pending.fill, _state.value.partyFill, usual.fill)\n")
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
        assertTrue(
            "ModeChange must ignore fill for Solo",
            modeChange.contains("val fill = if (solo) null else request.fill")
        )
        assertTrue(
            "ChangeVoice must omit fill for Solo",
            voice.contains("val fill = if (isSolo(request.teamKey)) \"\" else \", \${fillWord(request.fill)}\"")
        )
    }

    @Test
    fun a_solo_change_ignores_fill_and_sends_only_the_launch() {
        val target = ChangeTarget.row(
            SearchRow("playlist_nobuildbr_squad", "Zero Build", teamSize = 4)
        )
        val pending = ShellState()
            .choose(target)
            .startChange("solo")
            .pendingChange!!
        assertFalse(pending.hasFillStep)
        assertNull(pending.fill)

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
                PartyNow("Zero Build", "Solo", fill = null)
            }
        ).run(
            ChangeRequest(
                modeKey = target.code.orEmpty(),
                modeName = target.name,
                teamKey = "solo",
                // A Solo request still carries a fill from an older caller: ignore it.
                fill = Fill.ON,
                privacy = null
            ),
            PartyNow("Zero Build", "Solo", fill = null)
        )

        assertEquals(listOf("launch", "read-back"), calls)
        assertTrue("solo change did not send or report: ${outcome.sentences}", outcome.ok)
        assertEquals("Now: Zero Build, Solo.", outcome.sentences.first())
        assertEquals("Zero Build, Solo. Sending that now.", outcome.sentences[1])
        assertEquals("Zero Build, Solo.", outcome.sentences.last())
        assertTrue(
            "no sentence may speak fill for Solo: ${outcome.sentences}",
            outcome.sentences.none { it.contains("fill", ignoreCase = true) }
        )
    }
}
