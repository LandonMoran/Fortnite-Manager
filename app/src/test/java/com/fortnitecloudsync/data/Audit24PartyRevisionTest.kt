package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

private class Audit24Transport(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<EpicRequest>()

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

/** Audit 24 item 12: a missing, fractional or out-of-range revision is never written as 0. */
class Audit24PartyRevisionTest {

    private val account = "0123456789abcdef0123456789abcdef"
    private val party = "0aefa610574d4af3a7584b3cdd533182-60067245-default"
    private val token = "TOKEN"

    private fun userDoc(): String =
        """{"current":[{"id":"$party","config":{"joinability":"OPEN"},""" +
            """"members":[{"account_id":"$account","role":"CAPTAIN"}]}]}"""

    private fun partyDoc(revision: String): String =
        """{"id":"$party","config":{"joinability":"OPEN"},""" +
            """"members":[{"account_id":"$account","meta":{"urn:epic:cfg:invite-perm_s":"Anyone"},""" +
            """"role":"CAPTAIN"}],"revision":$revision}"""

    @Test
    fun revision_reader_rejects_missing_fractional_and_out_of_range() {
        assertNull(PartyFill.revisionIn("""{"current":[{"id":"$party"}]}"""))
        assertNull(PartyFill.revisionIn("""{"id":"$party","revision":1.5}"""))
        assertNull(PartyFill.revisionIn("""{"id":"$party","revision":4294967296}"""))
        assertNull(PartyFill.revisionIn("""{"id":"$party","revision":true}"""))
        assertEquals(7, PartyFill.revisionIn("""{"id":"$party","revision":7}"""))
    }

    @Test
    fun fill_write_is_refused_when_the_party_revision_is_not_usable() {
        val transport = Audit24Transport(200 to userDoc(), 200 to partyDoc("1.5"))
        val fill = PartyFill({ token }, { account }, transport)

        val report = fill.set(Fill.OFF)

        assertFalse(report.ok)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun privacy_write_is_refused_when_the_party_revision_is_not_usable() {
        val transport = Audit24Transport(200 to userDoc(), 200 to partyDoc("4294967296"))
        val privacy = PartyPrivacy({ token }, { account }, transport)

        val report = privacy.set(Joinability.OPEN, InvitePermission.ANYONE)

        assertFalse(report.ok)
        assertEquals(2, transport.requests.size)
    }
}
