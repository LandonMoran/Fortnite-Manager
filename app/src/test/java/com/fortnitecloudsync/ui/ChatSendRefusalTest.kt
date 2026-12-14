package com.fortnitecloudsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A message is only said to have left when it really left.
 *
 * The old path spoke "Message sent." for a party chat with no one in it. These
 * tests hold both halves: a message with a target sends, and a message with no
 * target says what stopped it.
 */
class ChatSendRefusalTest {

    private val party = ChatTarget("Party chat", "conversation-1", null)
    private val whisper = ChatTarget("Sam", null, "friend-account-1")

    @Test
    fun a_party_message_with_a_target_is_sent() {
        assertNull(
            chatSendRefusal(party, "hello", "conversation-1", listOf("friend-account-1"))
        )
    }

    @Test
    fun a_whisper_has_its_friend_as_the_target() {
        assertNull(chatSendRefusal(whisper, "hello", "", emptyList()))
    }

    @Test
    fun a_party_chat_with_nobody_in_it_says_it_was_not_sent() {
        assertEquals(
            "No one is in your party, so the message was not sent.",
            chatSendRefusal(party, "hello", "conversation-1", emptyList())
        )
    }

    @Test
    fun a_party_chat_with_no_conversation_says_it_was_not_sent() {
        assertEquals(
            "There is no party chat yet, so the message was not sent.",
            chatSendRefusal(party, "hello", "", listOf("friend-account-1"))
        )
    }

    @Test
    fun no_open_chat_says_it_was_not_sent() {
        assertEquals(
            "No chat is open, so the message was not sent.",
            chatSendRefusal(null, "hello", "conversation-1", listOf("friend-account-1"))
        )
    }

    @Test
    fun no_text_says_nothing_was_sent() {
        assertEquals(
            "There is no message yet, so nothing was sent.",
            chatSendRefusal(party, "   ", "conversation-1", listOf("friend-account-1"))
        )
    }

    @Test
    fun an_unread_count_that_was_not_read_is_said_as_unknown() {
        assertEquals(" The unread count is not known.", unreadPhrase(null))
        assertEquals(", unread count not known", unreadShort(null))
        assertEquals(" 3 unread.", unreadPhrase(3))
        assertEquals("", unreadPhrase(0))
    }
}
