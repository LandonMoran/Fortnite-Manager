package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangeGateTest {

    @Test
    fun one_change_runs_at_a_time() {
        val gate = ChangeGate()
        assertTrue(gate.begin())
        assertTrue(gate.inFlight)
        assertFalse(gate.begin())
        gate.end()
        assertFalse(gate.inFlight)
        assertTrue(gate.begin())
        gate.end()
    }

    @Test
    fun the_second_tap_sentence_is_exact() {
        assertEquals("One moment. The last game is still loading.", ChangeGate.LOADING)
    }

    @Test
    fun an_ended_gate_is_safe_to_end_again() {
        val gate = ChangeGate()
        assertTrue(gate.begin())
        gate.end()
        gate.end()
        assertFalse(gate.inFlight)
    }
}
