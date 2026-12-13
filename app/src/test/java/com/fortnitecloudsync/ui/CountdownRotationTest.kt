package com.fortnitecloudsync.ui

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A rotation rebuilds the screen: the last countdown must not be said twice. */
class CountdownRotationTest {

    @After
    fun clear() {
        CountdownAnnouncer.reset()
    }

    @Test
    fun the_last_countdown_is_said_once_across_a_rotation() {
        assertTrue(CountdownAnnouncer.shouldSay("5 players left."))
        assertFalse("the same count was said again", CountdownAnnouncer.shouldSay("5 players left."))
        assertTrue(CountdownAnnouncer.shouldSay("3 players left."))
        assertTrue(CountdownAnnouncer.shouldSay("5 players left."))
    }
}
