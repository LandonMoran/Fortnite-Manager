package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * The same account twice in the members list is one player. It used to be
 * counted twice, so the party size was too big and one name was said twice.
 */
class PartyDuplicateMemberTest {

    @Test
    fun a_repeated_member_record_counts_once() {
        val body = """
        {"current":{"id":"party-1","party_lead":"aaaa","members":[
          {"account_id":"aaaa","display_name":"Owner","role":"CAPTAIN"},
          {"account_id":"bbbb","display_name":"Friend","role":"MEMBER"},
          {"account_id":"bbbb","display_name":"Friend","role":"MEMBER"}
        ],"meta":{}},"invites":[],"join_requests":[]}
        """
        val state = PartyStateParser.parseState(body)
        assertEquals(listOf("aaaa", "bbbb"), state.party?.memberIds)
        assertEquals("two players, not three", 2, state.party?.memberIds?.size)
    }

    @Test
    fun a_member_with_no_account_id_fails_the_party_read() {
        val body = """
        {"current":{"id":"party-1","members":[
          {"account_id":"","display_name":"Nobody"},
          {"account_id":"aaaa","display_name":"Owner"}
        ],"meta":{}},"invites":[],"join_requests":[]}
        """
        assertThrows(PartyException::class.java) { PartyStateParser.parseState(body) }
    }
}
