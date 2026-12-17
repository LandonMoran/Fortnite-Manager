package com.fortnitecloudsync.partysocial

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private class NoCallChatTransport : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse =
        throw IllegalStateException("no call is expected without a token")
}

class ChatMissingTokenTest {

    private fun api() = ChatApi(NoCallChatTransport(), accessToken = { null })

    @Test
    fun a_read_without_a_token_says_it_cannot_read() {
        try {
            api().call("GET", "/users/me/conversations")
            fail("expected a ChatException")
        } catch (e: ChatException) {
            assertEquals("You are not signed in, so I cannot read your messages.", e.speakable)
        }
    }

    @Test
    fun a_send_without_a_token_says_it_cannot_send() {
        try {
            api().call("POST", "/users/me/conversations", "{}")
            fail("expected a ChatException")
        } catch (e: ChatException) {
            assertEquals("You are not signed in, so I cannot send your message.", e.speakable)
        }
    }

    @Test
    fun a_whisper_without_a_token_says_it_cannot_send() {
        try {
            api().callUrl("POST", "https://example.invalid/whisper", "{}")
            fail("expected a ChatException")
        } catch (e: ChatException) {
            assertTrue(e.speakable.contains("cannot send"))
        }
    }
}
