package com.fortnitecloudsync.presence

import com.fortnitecloudsync.eosparties.PartyResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class Audit22PresenceTest {

    private fun auth(vararg answers: PartyResponse) = PresenceAuth(
        transport = ReplayTransport(*answers),
        nowMs = { 1_700_000_000_000L }
    )

    @Test
    fun a_blank_exchange_code_or_access_token_is_refused() {
        val blankCode = auth(PartyResponse(200, """{"expiresInSeconds":299,"code":"   "}"""))
        try {
            blankCode.token("eg1~test")
            fail("expected a blank exchange code to fail")
        } catch (_: PresenceException) {
        }

        val blankToken = auth(
            PartyResponse(200, Fixtures.text("exchange_reply.json")),
            PartyResponse(200, """{"access_token":"   ","account_id":"$ACCOUNT","expires_in":7200}""")
        )
        try {
            blankToken.token("eg1~test")
            fail("expected a blank access token to fail")
        } catch (_: PresenceException) {
        }
    }

    @Test
    fun malformed_present_presences_lists_give_no_record() {
        val rest = PresenceRest(ReplayTransport(PartyResponse(200, "[]")))
        val bodies = listOf(
            """[{"circle":"self","presences":null}]""",
            """[{"circle":"self","presences":"bad"}]""",
            """[{"circle":"self","presences":[123]}]"""
        )
        for (body in bodies) assertNull(rest.selfRecord(body, ACCOUNT))
    }

    @Test
    fun malformed_present_per_ns_or_props_marks_the_record_unmatched() {
        val badPerNs = PresenceUpdate.parsePresence(
            mapOf("accountId" to ACCOUNT, "perNs" to "bad")
        )
        assertFalse(badPerNs.namespaceMatched)

        val badProps = PresenceUpdate.parsePresence(
            mapOf(
                "accountId" to ACCOUNT,
                "perNs" to listOf(mapOf("ns" to DEPLOYMENT, "props" to "bad"))
            )
        )
        assertFalse(badProps.namespaceMatched)
        assertNull(badProps.playersLeft)

        val absentProps = PresenceUpdate.parsePresence(
            mapOf(
                "accountId" to ACCOUNT,
                "perNs" to listOf(mapOf("ns" to DEPLOYMENT))
            )
        )
        assertEquals(true, absentProps.namespaceMatched)
    }
}
