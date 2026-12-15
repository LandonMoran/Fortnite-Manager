package com.fortnitecloudsync.presence

import com.fortnitecloudsync.eosparties.PartyResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PresenceAuthTest {

    private var clock = 1_700_000_000_000L

    private fun auth(transport: ReplayTransport) = PresenceAuth(
        transport = transport,
        nowMs = { clock }
    )

    private fun exchangeReply() = PartyResponse(200, Fixtures.text("exchange_reply.json"))

    private fun tokenReply(token: String = PRESENCE_TOKEN) =
        PartyResponse(200, Fixtures.text("token_reply.json").replace(PRESENCE_TOKEN, token))

    @Test
    fun exchangeRequestIsTheRecordedShape() {
        val transport = ReplayTransport(exchangeReply(), tokenReply())
        auth(transport).token(EG1)

        assertEquals(Fixtures.text("exchange_request.txt"), Fixtures.dump(transport.requests[0]))
    }

    @Test
    fun tokenRequestIsTheRecordedShape() {
        val transport = ReplayTransport(exchangeReply(), tokenReply())
        auth(transport).token(EG1)

        // The prod03 address, the `basic` credential of egs-desktop-mac, and the
        // two-field body, all compared byte for byte.
        assertEquals(Fixtures.text("token_request.txt"), Fixtures.dump(transport.requests[1]))
    }

    @Test
    fun theBasicCredentialIsTheDesktopClient() {
        assertEquals(
            "basic Yzg1ZjRjNjIzOGIwNGQzMzk5YmMwMDgwZTgzYjgzZmI6Yjc3NGUyMDctNmE0Ni00MjM4LWFlNzAtMWRjZDQ5YjE2MWQ3",
            PresenceAuth.basic(
                EpicPresence.EGS_DESKTOP_MAC_CLIENT_ID,
                EpicPresence.EGS_DESKTOP_MAC_CLIENT_SECRET
            )
        )
    }

    @Test
    fun theBodyHasTwoFieldsAndNoTokenType() {
        assertEquals(
            "grant_type=exchange_code&exchange_code=exchange-code-1",
            auth(ReplayTransport(exchangeReply(), tokenReply())).body("exchange-code-1")
        )
    }

    @Test
    fun theReplyKeepsTheTokenTheAccountAndTheExpiry() {
        val transport = ReplayTransport(exchangeReply(), tokenReply())
        val auth = auth(transport)
        assertEquals(PRESENCE_TOKEN, auth.token(EG1))

        assertEquals(PRESENCE_TOKEN, auth.state.accessToken)
        assertEquals(ACCOUNT, auth.state.accountId)
        assertEquals("basic_profile", auth.state.grantedScope)
        assertEquals(clock + 7_200_000L, auth.state.expiresAtMs)
    }

    @Test
    fun theTokenIsReusedWhileItLasts() {
        val transport = ReplayTransport(exchangeReply(), tokenReply())
        val auth = auth(transport)

        assertEquals(PRESENCE_TOKEN, auth.token(EG1))
        clock += 3_600_000L
        assertEquals(PRESENCE_TOKEN, auth.token(EG1))
        assertEquals("one exchange and one token call", 2, transport.requests.size)
    }

    @Test
    fun aTokenNearExpiryIsMintedAgainWithAFreshCode() {
        val transport = ReplayTransport(
            exchangeReply(),
            tokenReply(PRESENCE_TOKEN),
            exchangeReply(),
            tokenReply("eg1~presence-token-2")
        )
        val auth = auth(transport)
        auth.token(EG1)

        // One minute before the two hours are up: exchange again, not at the deadline.
        clock += 7_200_000L - 30_000L
        assertEquals("eg1~presence-token-2", auth.token(EG1))

        assertEquals(4, transport.requests.size)
        assertEquals(Fixtures.text("exchange_request.txt"), Fixtures.dump(transport.requests[2]))
        assertEquals(Fixtures.text("token_request.txt"), Fixtures.dump(transport.requests[3]))
    }

    @Test
    fun aZeroExpiryFallsBackToTheTwoHourLife() {
        val reply = PartyResponse(
            200,
            Fixtures.text("token_reply.json").replace("\"expires_in\":7200", "\"expires_in\":0")
        )
        val transport = ReplayTransport(exchangeReply(), reply)
        val auth = auth(transport)

        assertEquals(PRESENCE_TOKEN, auth.token(EG1))
        assertEquals(clock + 7_200_000L, auth.state.expiresAtMs)

        // The two-hour fallback is real: the token is reused inside it.
        clock += 3_600_000L
        assertEquals(PRESENCE_TOKEN, auth.token(EG1))
        assertEquals("one exchange and one token call", 2, transport.requests.size)
    }

    @Test
    fun anEmptySessionTokenMakesNoCall() {
        val transport = ReplayTransport(exchangeReply(), tokenReply())
        try {
            auth(transport).token("")
            throw AssertionError("an empty token must not be accepted")
        } catch (e: PresenceException) {
            assertTrue(e.spoken.contains("not signed in"))
        }
        assertTrue(transport.requests.isEmpty())
    }
}
