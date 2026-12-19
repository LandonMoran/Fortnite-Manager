package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks for the shared wait that confirms a mode launch from the party record. */
class ModeReadBackWaitTest {

    private class FakeTime(val start: Long = 0L) {
        var now: Long = start
        val slept = mutableListOf<Long>()
        val clock: () -> Long = { now }
        val sleep: (Long) -> Unit = { ms ->
            slept += ms
            now += ms
        }
    }

    @Test
    fun a_slow_game_write_is_confirmed_once_the_code_appears() {
        val time = FakeTime()
        val reads = ArrayDeque(listOf("old-code", "old-code", "sent-code"))
        var calls = 0
        val result = ModeReadBackWait.await(
            expected = "sent-code",
            beforeCode = "old-code",
            timeoutMs = 6_000L,
            pauseMs = 900L,
            clock = time.clock,
            sleep = time.sleep,
            isOtherMode = { true },
            codeOf = { it: String -> it },
            read = {
                calls += 1
                if (reads.size > 1) reads.removeFirst() else reads.first()
            }
        )
        assertEquals(ModeReadBackVerdict.CONFIRMED, result.verdict)
        assertEquals("sent-code", result.finalCode)
        assertEquals("stops as soon as the sent code appears", 3, calls)
        assertEquals("two short pauses, not the full wait", listOf(900L, 900L), time.slept)
    }

    @Test
    fun a_read_that_never_shows_the_code_is_not_confirmed_and_never_did_not_take() {
        val time = FakeTime()
        val result = ModeReadBackWait.await(
            expected = "sent-code",
            beforeCode = "old-code",
            timeoutMs = 2_700L,
            pauseMs = 900L,
            clock = time.clock,
            sleep = time.sleep,
            // The old code is a family code, but it was already held before the launch.
            isOtherMode = { true },
            codeOf = { it: String -> it },
            read = { "old-code" }
        )
        assertEquals(ModeReadBackVerdict.NOT_CONFIRMED, result.verdict)
        assertEquals("old-code", result.finalCode)
        assertFalse("the old code is not reported as a failed mode", BattleRoyale.NOT_READ.contains("did not take"))
        assertFalse("the old code does not ask to try again", BattleRoyale.NOT_READ.contains("try again"))
        assertTrue(BattleRoyale.NOT_READ.contains("not confirmed yet"))
        assertTrue(BattleRoyale.NOT_READ.contains("Refresh the party to check"))
    }

    @Test
    fun no_code_or_a_failed_final_read_is_not_confirmed() {
        val noCodeTime = FakeTime()
        val noCode = ModeReadBackWait.await(
            expected = "sent-code",
            beforeCode = null,
            timeoutMs = 1_800L,
            pauseMs = 900L,
            clock = noCodeTime.clock,
            sleep = noCodeTime.sleep,
            isOtherMode = { true },
            codeOf = { it: String? -> it },
            read = { null }
        )
        assertEquals(ModeReadBackVerdict.NOT_CONFIRMED, noCode.verdict)

        val time = FakeTime()
        val reads = ArrayDeque(listOf<String?>("old-code", "old-code", "old-code", null))
        val failedFinal = ModeReadBackWait.await(
            expected = "sent-code",
            beforeCode = "old-code",
            timeoutMs = 1_800L,
            pauseMs = 900L,
            clock = time.clock,
            sleep = time.sleep,
            isOtherMode = { true },
            codeOf = { it: String? -> it },
            read = { if (reads.size > 1) reads.removeFirst() else reads.first() }
        )
        assertEquals(ModeReadBackVerdict.NOT_CONFIRMED, failedFinal.verdict)
    }

    @Test
    fun a_final_read_holding_another_mode_gives_the_did_not_take_sentence() {
        val pair = BattleRoyalePair(
            mode = BattleRoyaleMode.ZERO_BUILD,
            team = TeamSize.SOLO,
            code = "sent-code",
            title = "Blitz Royale, Zero Build, Solo",
            game = BattleRoyale.GAME_BLITZ
        )
        val time = FakeTime()
        val result = ModeReadBackWait.await(
            expected = "sent-code",
            beforeCode = "old-code",
            timeoutMs = 2_700L,
            pauseMs = 900L,
            clock = time.clock,
            sleep = time.sleep,
            isOtherMode = { true },
            codeOf = { it: String -> it },
            read = { "another-family-code" }
        )
        assertEquals(ModeReadBackVerdict.NOT_HELD, result.verdict)
        assertEquals("another-family-code", result.finalCode)
        val sentence = BattleRoyale.notHeld(pair)
        assertTrue(sentence.contains("did not take"))
        assertTrue(sentence.contains("The party still holds another mode"))
    }

    @Test
    fun the_timeout_stops_the_wait_and_never_sleeps_past_it() {
        val time = FakeTime()
        var reads = 0
        val timeout = 2_450L
        val result = ModeReadBackWait.await(
            expected = "sent-code",
            beforeCode = "old-code",
            timeoutMs = timeout,
            pauseMs = 900L,
            clock = time.clock,
            sleep = time.sleep,
            isOtherMode = { true },
            codeOf = { it: String -> it },
            read = {
                reads += 1
                "old-code"
            }
        )
        assertEquals(ModeReadBackVerdict.NOT_CONFIRMED, result.verdict)
        assertEquals("the wait ends at the timeout", timeout, time.now)
        assertTrue("no pause goes past the timeout", time.slept.all { it <= 900L })
        assertTrue("the final read is bounded: $reads", reads <= 5)
        assertTrue(
            "the wait is 20 to 30 seconds",
            ModeReadBackWait.TIMEOUT_MS in 20_000L..30_000L
        )
    }

    @Test
    fun a_session_change_stops_the_wait_at_once_with_no_final_read() {
        val time = FakeTime()
        var session = 1
        var reads = 0
        val result = ModeReadBackWait.await(
            expected = "sent-code",
            beforeCode = "old-code",
            aborted = { session != 1 },
            timeoutMs = 25_000L,
            pauseMs = 900L,
            clock = time.clock,
            sleep = { ms ->
                time.slept += ms
                time.now += ms
                // The session changed while the app waited.
                session = 2
            },
            isOtherMode = { true },
            codeOf = { it: String -> it },
            read = {
                reads += 1
                "old-code"
            }
        )
        assertTrue(result.aborted)
        assertEquals(ModeReadBackVerdict.NOT_CONFIRMED, result.verdict)
        assertEquals("no read after the session changed", 1, reads)
        assertEquals("one short pause only", listOf(900L), time.slept)
    }

    @Test
    fun an_already_changed_session_reads_nothing() {
        var reads = 0
        val result = ModeReadBackWait.await(
            expected = "sent-code",
            beforeCode = null,
            aborted = { true },
            codeOf = { it: String -> it },
            read = {
                reads += 1
                "sent-code"
            }
        )
        assertTrue(result.aborted)
        assertEquals(0, reads)
    }

    @Test
    fun mode_change_says_not_confirmed_yet_and_never_did_not_take() {
        val runner = ModeChange(
            launch = { _, _ -> SwitchReport(true, "Epic sent the link.", "code") },
            setFill = { FillReport(true, "kept", "fill") },
            setPrivacy = { PrivacyReport(true, "kept", "privacy") },
            readBack = {
                PartyNow("Zero Build", "Solo", Fill.OFF, readUnconfirmed = true)
            }
        )
        val outcome = runner.run(
            ChangeRequest("sent-code", "Zero Build", "squad", Fill.ON, null),
            PartyNow("Zero Build", "Squad", Fill.ON)
        )
        assertFalse(outcome.ok)
        val last = outcome.sentences.last()
        assertEquals(ChangeVoice.unconfirmed(), last)
        assertTrue(last.contains("not confirmed yet"))
        assertTrue(last.contains("Refresh the party to check"))
        assertFalse(last.contains("did not take"))
        assertFalse(last.contains("try again"))
        assertFalse(last.contains("did not change"))
    }
}
