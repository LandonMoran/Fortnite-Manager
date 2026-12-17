package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private const val A22_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val A22_PARTY = "aaaabbbbccccddddeeeeffff00001111"

private fun assertPartyReadFailed(body: String) {
    try {
        PartyStateParser.parseState(body)
        fail("a present malformed list was accepted: $body")
    } catch (e: PartyException) {
        assertEquals(PartyException.PARTY_READ_FAILED, e.speakable)
    }
}

class Audit22PartyStateTest {

    @Test
    fun present_null_lists_fail_the_party_read() {
        val bodies = listOf(
            """{"current":{"id":"$A22_PARTY","members":null}}""",
            """{"current":{"id":"$A22_PARTY","members":[{"account_id":"$A22_ACCOUNT","connections":null}]}}""",
            """{"invites":null}""",
            """{"join_requests":null}"""
        )
        for (body in bodies) assertPartyReadFailed(body)
    }

    @Test
    fun absent_lists_still_mean_empty() {
        val state = PartyStateParser.parseState("""{"current":{"id":"$A22_PARTY"}}""")
        assertEquals(A22_PARTY, state.party?.id)
        assertTrue(state.invites.isEmpty())
        assertTrue(state.joinRequests.isEmpty())
        assertTrue(state.party!!.members.isEmpty())
    }
}

private class A22ThrowingTokenTransport : PartyTransport {
    val requests = mutableListOf<PartyRequest>()
    private var failed = false

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        if (request.method == "GET") {
            val code = if (failed) "code-2" else "code-1"
            return PartyResponse(200, """{"expiresInSeconds":299,"code":"$code"}""")
        }
        if (!failed) {
            failed = true
            throw RuntimeException("connection dropped")
        }
        return PartyResponse(
            200,
            """{"access_token":"eas-1","refresh_token":"rt-1","account_id":"$A22_ACCOUNT","expires_in":7200}"""
        )
    }
}

class Audit22EasTokenTest {

    private fun token(transport: PartyTransport) = EasToken(
        transport = transport,
        clientId = "client",
        clientSecret = "secret",
        deploymentId = "deployment",
        nowMs = { 1_700_000_000_000L }
    )

    @Test
    fun a_transport_failure_drops_the_exchange_code_so_the_next_try_gets_a_fresh_one() {
        val transport = A22ThrowingTokenTransport()
        val eas = token(transport)
        try {
            eas.exchange("eg1~epic")
            fail("expected the transport failure")
        } catch (e: RuntimeException) {
            assertEquals("connection dropped", e.message)
        }
        assertEquals("eas-1", eas.exchange("eg1~epic").accessToken)
        assertEquals(2, transport.requests.count { it.method == "GET" })
        assertTrue(transport.requests.last().body!!.contains("exchange_code=code-2"))
    }

    @Test
    fun blank_code_and_token_fields_are_rejected() {
        val blankCode = object : PartyTransport {
            override fun send(request: PartyRequest) =
                PartyResponse(200, """{"expiresInSeconds":299,"code":"   "}""")
        }
        try {
            token(blankCode).exchange("eg1~epic")
            fail("expected a blank code to fail")
        } catch (_: PartyException) {
        }

        val blankToken = object : PartyTransport {
            override fun send(request: PartyRequest) =
                if (request.method == "GET") PartyResponse(200, """{"code":"code-1"}""")
                else PartyResponse(200, """{"access_token":"   ","refresh_token":"rt-1","account_id":"$A22_ACCOUNT"}""")
        }
        try {
            token(blankToken).exchange("eg1~epic")
            fail("expected a blank access token to fail")
        } catch (_: PartyException) {
        }
    }
}

private class A22FriendsTransport(
    private val summary: PartyResponse,
    private val list: PartyResponse
) : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse =
        if (request.url.contains("/summary")) summary else list
}

class Audit22FriendsStatusTest {

    @Test
    fun a_successful_fallback_clears_the_summary_error_status() {
        val reader = Friends(
            transport = A22FriendsTransport(
                PartyResponse(401, """{"errorCode":"errors.com.epicgames.common.authentication.token_verification_fault"}"""),
                PartyResponse(200, """[{"accountId":"friend-1","displayName":"Friend"}]""")
            ),
            accessToken = { "eg1~test" },
            accountId = A22_ACCOUNT
        )
        val friends = reader.all()
        assertEquals(1, friends.size)
        assertEquals("friend-1", friends.single().accountId)
        assertFalse(reader.lastReadFailed)
        assertNull(reader.lastReadStatus)
    }
}
