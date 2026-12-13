package com.fortnitecloudsync.data.token

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A refused keystore write must not escape and close the app.
 *
 * Before 1.0.41 the write in `EncryptedDeviceKeyStore` had no catch, so one
 * keystore or disk failure went straight up to the caller. These tests fail on
 * that code: the exception leaves the guard, or the retry is missing.
 */
class KeyWriteGuardTest {

    @Test
    fun a_failed_write_is_caught_said_once_and_never_rethrown() {
        var attempts = 0
        val said = mutableListOf<String>()

        val written = KeyWriteGuard.write(
            attempt = {
                attempts += 1
                throw IllegalStateException("the keystore refused the write")
            },
            log = { said.add(it) }
        )

        assertFalse(written)
        // One call is two attempts: the write, then the retry.
        assertEquals(2, attempts)
        assertEquals(1, said.size)
        assertEquals(KeyWriteGuard.FAILED_LINE, said.first())
    }

    @Test
    fun the_second_attempt_is_the_one_that_counts() {
        var attempts = 0
        val said = mutableListOf<String>()

        val written = KeyWriteGuard.write(
            attempt = {
                attempts += 1
                if (attempts == 1) throw IllegalStateException("the disk was full")
            },
            log = { said.add(it) }
        )

        assertTrue(written)
        assertEquals(2, attempts)
        assertTrue("nothing is said after a good write", said.isEmpty())
    }

    @Test
    fun a_good_write_is_tried_once_and_says_nothing() {
        var attempts = 0
        var said: String? = null

        val written = KeyWriteGuard.write(
            attempt = { attempts += 1 },
            log = { said = it }
        )

        assertTrue(written)
        assertEquals(1, attempts)
        assertNull(said)
    }

    @Test
    fun the_sentence_is_a_full_one_and_holds_no_value() {
        val line = KeyWriteGuard.FAILED_LINE
        assertTrue("it ends with a full stop", line.endsWith("."))
        assertTrue("it is more than one word", line.split(" ").size > 4)
        // No token shape, no code, no number.
        assertFalse(line.contains("~"))
        assertFalse(line.contains("eg1"))
        assertFalse(line.contains("["))
        assertTrue(line.none { it.isDigit() })
    }
}
