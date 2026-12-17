package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private const val AUDIT18_ME = "0123456789abcdef0123456789abcdef"
private const val AUDIT18_TOKEN = "test-token"

private class Audit18FriendsTransport(private val response: PartyResponse) : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = response
}

private fun audit18Friends(body: String) = Friends(
    transport = Audit18FriendsTransport(PartyResponse(200, body)),
    accessToken = { AUDIT18_TOKEN },
    accountId = AUDIT18_ME,
    newCorrelationId = { "correlation-id-for-test" }
)

class Audit18FriendsTest {

    @Test
    fun a_malformed_friend_entry_fails_the_summary_read() {
        val reader = audit18Friends("""{"friends":[{"accountId":"friend-1"},123]}""")
        assertTrue(reader.all().isEmpty())
        assertTrue("a malformed friend entry was reported as empty", reader.lastReadFailed)
    }

    @Test
    fun a_blank_account_id_fails_the_summary_read() {
        val reader = audit18Friends("""{"friends":[{"accountId":"  "}]}""")
        assertTrue(reader.all().isEmpty())
        assertTrue(reader.lastReadFailed)
    }

    @Test
    fun a_malformed_request_entry_fails_the_whole_read() {
        val reader = audit18Friends("""[{"accountId":"friend-1"},123]""")
        try {
            reader.requests()
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals("I could not read your friend requests.", e.speakable)
        }
        assertTrue("a malformed request entry was not marked failed", reader.lastReadFailed)
    }

    @Test
    fun a_blank_request_account_id_fails_the_whole_read() {
        val reader = audit18Friends("""[{"accountId":""}]""")
        try {
            reader.requests()
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals("I could not read your friend requests.", e.speakable)
        }
        assertTrue(reader.lastReadFailed)
    }
}
