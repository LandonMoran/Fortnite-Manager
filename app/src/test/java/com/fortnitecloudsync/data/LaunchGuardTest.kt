package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LaunchGuardTest {

    @Before
    fun open_the_gate() {
        LaunchGuard.clear()
    }

    @Test
    fun a_launch_out_holds_the_gate() {
        assertTrue(LaunchGuard.take(1_000L))
        assertFalse("a second tap waits", LaunchGuard.take(1_500L))
        assertTrue(LaunchGuard.isHeld(1_500L))
    }

    @Test
    fun a_send_that_never_answers_holds_the_gate() {
        assertTrue(LaunchGuard.take(1_000L))

        // No release: the send is still out. The clock alone must not open the
        // gate, or a second launch starts while the first one is still out.
        assertFloat(LaunchGuard.QUIET_MS)
        assertTrue(LaunchGuard.isHeld(1_000L + LaunchGuard.QUIET_MS + 1))
        assertFalse("a second launch started behind an unanswered one", LaunchGuard.take(1_000L + LaunchGuard.QUIET_MS + 1))
        assertFalse(LaunchGuard.take(1_000L + 10 * LaunchGuard.QUIET_MS))
    }

    @Test
    fun the_quiet_period_starts_when_the_send_answers() {
        assertTrue(LaunchGuard.take(1_000L))
        LaunchGuard.release(9_000L)

        assertFalse("the game is still loading", LaunchGuard.take(9_000L + LaunchGuard.QUIET_MS - 1))
        assertTrue(LaunchGuard.take(9_000L + LaunchGuard.QUIET_MS + 1))
    }

    @Test
    fun a_launch_that_answered_stays_quiet_while_the_game_loads() {
        assertTrue(LaunchGuard.take(5_000L))
        LaunchGuard.release(6_000L)

        assertFalse("the game is still loading", LaunchGuard.take(6_001L))
        assertTrue(LaunchGuard.take(6_000L + LaunchGuard.QUIET_MS + 1))
    }

    @Test
    fun the_quiet_period_is_short_enough_for_him() {
        assertFloat(LaunchGuard.QUIET_MS)
    }

    @Test
    fun clear_opens_the_gate_at_once() {
        assertTrue(LaunchGuard.take(1_000L))
        LaunchGuard.clear()

        assertFalse(LaunchGuard.isHeld(1_500L))
        assertTrue(LaunchGuard.take(1_500L))
    }

    @Test
    fun sign_out_opens_the_gate() {
        assertTrue(LaunchGuard.take(1_000L))
        Session.signOut()

        assertFalse("sign-out clears the guard", LaunchGuard.isHeld(1_500L))
        assertTrue(LaunchGuard.take(1_500L))
    }

    @Test
    fun forget_this_device_opens_the_gate() {
        assertTrue(LaunchGuard.take(1_000L))
        Session.forgetDevice()

        assertFalse("Forget this device clears the guard", LaunchGuard.isHeld(1_500L))
        assertTrue(LaunchGuard.take(1_500L))
    }

    @Test
    fun one_sentence_says_what_a_second_tap_does() {
        assertEquals("One moment. The last game is still loading.", LaunchGuard.BUSY_SENTENCE)
        assertFalse(LaunchGuard.BUSY_SENTENCE.contains("HTTP"))
    }

    /** The quiet time is long enough for a join and short enough that he waits little. */
    private fun assertFloat(quietMs: Long) {
        assertTrue("the quiet time covers a join", quietMs >= 10_000L)
        assertTrue("and he is not stuck", quietMs <= 30_000L)
    }
}
