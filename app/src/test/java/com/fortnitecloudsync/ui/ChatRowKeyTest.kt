package com.fortnitecloudsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Two identical messages with no id are two rows. The old key was the sender and
 * the text, so the second row had the first row's key and the list broke.
 */
class ChatRowKeyTest {

    @Test
    fun two_identical_messages_with_no_id_get_two_keys() {
        val first = chatRowKey("", "sender-1", 0)
        val second = chatRowKey("", "sender-1", 1)
        assertNotEquals("two rows share one key", first, second)
    }

    @Test
    fun a_real_id_is_kept_as_it_stands() {
        assertEquals("message-7", chatRowKey("message-7", "sender-1", 3))
    }

    @Test
    fun a_key_is_never_empty() {
        assertEquals("sender-1-0", chatRowKey("", "sender-1", 0))
    }
}
