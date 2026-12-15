package com.fortnitecloudsync.presence

import com.fortnitecloudsync.eosparties.PartyResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A refused presence token is repaired once: the cached token is dropped, a fresh
 * one is minted through the two proved steps, and the same read is tried again.
 */
class PresenceRepairTest {

    private var clock = 1_700_000_000_000L

    private fun exchange() = PartyResponse(200, Fixtures.text("exchange_reply.json"))

    private fun token(token: String) = PartyResponse(
        200,
        Fixtures.text("token_reply.json").replace(PRESENCE_TOKEN, token)
    )

    @Test
    fun a_401_repairs_the_presence_token_and_retries_the_read_once() {
        val transport = ReplayTransport(
            exchange(),
            token(PRESENCE_TOKEN),
            PartyResponse(401, "{}"),
            exchange(),
            token("eg1~presence-token-2"),
            PartyResponse(200, Fixtures.text("presence_now.json"))
        )
        val auth = PresenceAuth(transport, nowMs = { clock })
        val reader = PresenceReader(
            rest = PresenceRest(transport),
            accountId = ACCOUNT,
            presenceToken = { auth.token(EG1) },
            repairPresenceToken = { auth.repair(EG1) }
        )

        val reading = reader.read()

        assertEquals(49, reading.playersLeft)
        assertEquals(PresenceSource.REST, reading.source)
        assertEquals("two token mints and two reads", 6, transport.requests.size)
        assertEquals(
            "Bearer " + PRESENCE_TOKEN,
            transport.requests[2].headers["Authorization"]
        )
        assertEquals(
            "Bearer eg1~presence-token-2",
            transport.requests[5].headers["Authorization"]
        )
    }

    @Test
    fun a_second_401_says_plainly_that_the_presence_token_was_refused() {
        val transport = ReplayTransport(
            exchange(),
            token(PRESENCE_TOKEN),
            PartyResponse(401, "{}"),
            exchange(),
            token("eg1~presence-token-2"),
            PartyResponse(401, "{}")
        )
        val auth = PresenceAuth(transport, nowMs = { clock })
        val reader = PresenceReader(
            rest = PresenceRest(transport),
            accountId = ACCOUNT,
            presenceToken = { auth.token(EG1) },
            repairPresenceToken = { auth.repair(EG1) }
        )

        val reading = reader.read()

        assertNull(reading.playersLeft)
        assertEquals(PresenceSource.NONE, reading.source)
        assertEquals("401", reading.reason)
        assertTrue(
            "the refused token must be named: " + reading.detail,
            reading.detail.orEmpty().contains("presence token")
        )
        assertEquals("one repair and one retry", 6, transport.requests.size)
    }
}
