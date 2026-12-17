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
        assertFalse(
            "a Solo target must keep the live party Fill for the Now line",
            shell.contains("if (!pending.hasFillStep) now = now.copy(fill = null)")
        )
        assertTrue(
            "the read-back must check the chosen Fill, not the pending answer",
            shell.contains("readBackNow(modeName, target.code, team.key, chosenFill, privacy)")
        )
        assertTrue(
            "ModeChange must ignore fill for Solo",
            modeChange.contains("val fill = if (solo) null else request.fill")
        )
        assertTrue(
            "ChangeVoice must omit fill for Solo",
            voice.contains("val fill = if (isSolo(request.teamKey)) \"\" else \", \${fillWord(request.fill)}\"")
        )
        assertTrue(
            "Solo read-back must drop the party Fill before speaking",
            modeChange.contains("val voiceAfter = if (readbackSolo) effectiveAfter.copy(fill = null) else effectiveAfter")
        )
        assertTrue(
            "ChangeVoice must omit Fill for any Solo state",
            voice.contains("if (state.teamWord.isBlank() || isSoloState(state)) \"\" else fillPart(state.fill)")
        )
    }

    @Test
    fun a_solo_change_keeps_the_live_fill_for_now_and_omits_it_from_read_back() {
        assertEquals(
            "the Now line must keep the live Duo party fill",
            "Now: Zero Build, Squad, fill on.",
            com.fortnitecloudsync.data.ChangeVoice.now(
                PartyNow("Zero Build", "Squad", fill = Fill.ON)
            )
        )
        assertEquals(
            "a Solo read-back must not speak Fill",
            "Zero Build, Solo.",
            com.fortnitecloudsync.data.ChangeVoice.after(
                PartyNow("Zero Build", "Solo", fill = Fill.ON)
            )
        )
        val partial = com.fortnitecloudsync.data.ChangeVoice.partial(
            listOf("Mode", "team size"),
            listOf("fill"),
            PartyNow("Zero Build", "Solo", fill = Fill.ON)
        )
        assertFalse(
            "a Solo partial sentence spoke Fill: $partial",
            partial.substringAfter("The party says").contains("fill", ignoreCase = true)
        )

        val calls = mutableListOf<String>()
        val outcome = ModeChange(
            launch = { _, _ ->
                calls += "launch"
                SwitchReport(true, "Epic told the game to switch. The lobby should change now.", "code")
            },
            setFill = { calls += "fill"; FillReport(true, "kept", "fill") },
            setPrivacy = { calls += "privacy"; PrivacyReport(true, "kept", "privacy") },
            readBack = {
                calls += "read-back"
                PartyNow("Zero Build", "Solo", fill = Fill.ON)
            }
        ).run(
            ChangeRequest(
                modeKey = "playlist_nobuildbr_solo",
                modeName = "Zero Build",
                teamKey = "solo",
                fill = null,
                privacy = null
            ),
            PartyNow("Zero Build", "Squad", fill = Fill.ON)
        )

        assertEquals(listOf("launch", "read-back"), calls)
        assertTrue("solo change did not report success: ${outcome.sentences}", outcome.ok)
        assertEquals("the Now line lost the live Fill", "Now: Zero Build, Squad, fill on.", outcome.sentences.first())
        assertEquals("a Solo read-back spoke Fill", "Zero Build, Solo.", outcome.sentences.last())
        assertTrue(
            "no sentence may speak fill after the Now line: ${outcome.sentences}",
            outcome.sentences.drop(1).none { it.contains("fill", ignoreCase = true) }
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
