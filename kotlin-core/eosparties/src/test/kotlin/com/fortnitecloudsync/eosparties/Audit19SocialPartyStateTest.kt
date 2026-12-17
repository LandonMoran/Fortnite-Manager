package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

private const val A19_ME = "0123456789abcdef0123456789abcdef"
private const val A19_PARTY = "aaaabbbbccccddddeeeeffff00001111"

private fun assertPartyReadFailed(body: String) {
    try {
        PartyStateParser.parseState(body)
        fail("expected a PartyException for $body")
    } catch (e: PartyException) {
        assertEquals(PartyException.PARTY_READ_FAILED, e.speakable)
    }
}

/** Audit 19: malformed party state entries fail the read instead of being dropped. */
class Audit19SocialPartyStateTest {

    @Test
    fun a_malformed_current_party_shape_is_not_no_party() {
        assertPartyReadFailed("""{"current":[123]}""")
        assertPartyReadFailed("""{"current":123}""")
    }

    @Test
    fun malformed_members_and_connections_fail_the_whole_read() {
        assertPartyReadFailed("""{"current":{"id":"$A19_PARTY","members":[123]}}""")
        assertPartyReadFailed("""{"current":{"id":"$A19_PARTY","members":"bad"}}""")
        assertPartyReadFailed("""{"current":{"id":"$A19_PARTY","members":[{}]}}""")
        assertPartyReadFailed(
            """{"current":{"id":"$A19_PARTY","members":[{"account_id":"$A19_ME","connections":[123]}]}}"""
        )
        assertPartyReadFailed(
            """{"current":{"id":"$A19_PARTY","members":[{"account_id":"$A19_ME","connections":[{}]}]}}"""
        )
    }

    @Test
    fun malformed_invites_and_join_requests_fail_the_whole_read() {
        assertPartyReadFailed("""{"invites":[123]}""")
        assertPartyReadFailed("""{"invites":[{}]}""")
        assertPartyReadFailed("""{"invites":{}}""")
        assertPartyReadFailed("""{"join_requests":[123]}""")
        assertPartyReadFailed("""{"join_requests":[{}]}""")
        assertPartyReadFailed("""{"join_requests":"bad"}""")
    }

    @Test
    fun empty_or_missing_party_state_still_reads_normally() {
        assertNull(PartyStateParser.parseState("""{"current":[]}""").party)
        assertNull(PartyStateParser.parseState("""{"current":null}""").party)
        assertNull(PartyStateParser.parseState("{}").party)

        val state = PartyStateParser.parseState(
            """{"current":{"id":"$A19_PARTY","party_lead":"$A19_ME","members":[
                {"account_id":"$A19_ME","account_dn":"Me",
                 "connections":[{"id":"conn-1","meta":{"game":"fn"}}]}]},
               "invites":[{"party_id":"$A19_PARTY","sent_by":"$A19_ME"}],
               "join_requests":[{"requester_id":"$A19_ME"}]}"""
        )
        assertEquals(A19_PARTY, state.party?.id)
        assertEquals(listOf(A19_ME), state.party?.memberIds)
        assertEquals(1, state.invites.size)
        assertEquals(1, state.joinRequests.size)
    }
}
