package com.fortnitecloudsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Message sent." was said for a party chat with no one in the party, so a
 * message that reached nobody was reported as sent.
 */
class ChatRecipientTest {

    @Test
    fun a_party_chat_with_no_one_in_it_is_not_sent() {
        val refusal = chatRecipientRefusal(emptyList())
        assertTrue("no refusal", refusal != null)
        assertTrue("the sentence does not say it was not sent", refusal!!.contains("not sent"))
        assertTrue("the sentence does not say why", refusal.contains("No one is in your party"))
    }

    @Test
    fun a_blank_recipient_is_no_recipient() {
        assertTrue(chatRecipientRefusal(listOf("", "  ")) != null)
    }

    @Test
    fun a_party_with_one_member_sends() {
        assertNull(chatRecipientRefusal(listOf("player-1")))
    }

    @Test
    fun the_refusal_holds_no_id_or_code() {
        val refusal = chatRecipientRefusal(emptyList()).orEmpty()
        assertEquals(false, refusal.contains("_"))
        assertEquals(false, refusal.contains("-"))
    }
}
