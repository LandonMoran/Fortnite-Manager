package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val XP_BODY =
    """{"questBundles":[{"quests":[{"quest":{"id":"Quest_S44_BP_BR_C1_04",""" +
        """"rewards":[{"grantedTemplateId":"AccountResource:athenaseasonalxp","quantity":10000}]}}]}]}"""

private class XpTransport(private var body: String?) : PartyTransport {
    var calls = 0
    override fun send(request: PartyRequest): PartyResponse {
        calls++
        val answer = body
        return if (answer == null) PartyResponse(500, "{}") else PartyResponse(200, answer)
    }
    fun recover() {
        body = XP_BODY
    }
}

class SeasonXpRetryTest {

    private var clock = 1_700_000_000_000L

    @Test
    fun oneFailedXpReadIsTriedAgainAfterAShortWait() {
        val transport = XpTransport(null)
        val api = SeasonXpApi(transport, nowMs = { clock })

        assertNull("the first read failed", api.seasonXp())
        assertEquals(1, transport.calls)

        // One failure used to silence every row for the whole session.
        transport.recover()
        clock += SeasonXpApi.RETRY_AFTER_MS + 1_000L

        assertEquals(10_000, api.seasonXp()?.get("quest_s44_bp_br_c1_04"))
        assertEquals(2, transport.calls)
    }

    @Test
    fun aGoodReadIsKeptAndNotAskedAgain() {
        val transport = XpTransport(XP_BODY)
        val api = SeasonXpApi(transport, nowMs = { clock })

        assertEquals(10_000, api.seasonXp()?.get("quest_s44_bp_br_c1_04"))
        clock += SeasonXpApi.RETRY_AFTER_MS * 2
        assertEquals(10_000, api.seasonXp()?.get("quest_s44_bp_br_c1_04"))
        assertEquals("one call for the session", 1, transport.calls)
    }
}
