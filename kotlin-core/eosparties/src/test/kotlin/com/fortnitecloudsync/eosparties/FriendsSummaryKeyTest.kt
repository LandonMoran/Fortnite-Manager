package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A summary with no `friends` key is not "you have no friends".
 *
 * 1.0.59: `friendsIn(null)` answered an empty list and the tab said the list was
 * empty, although the reply had not named the key at all.
 */
class FriendsSummaryKeyTest {

    private class TwoAnswers(vararg answers: Pair<Int, String>) : PartyTransport {
        private val queue = answers.toMutableList()
        val requests = mutableListOf<PartyRequest>()
        override fun send(request: PartyRequest): PartyResponse {
            requests += request
            val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
            return PartyResponse(answer.first, answer.second)
        }
    }

    @Test
    fun a_summary_without_the_friends_key_falls_back_to_the_list_route() {
        val transport = TwoAnswers(
            200 to "{}",
            200 to """[{"accountId":"friend-1","displayName":"Ana"}]"""
        )
        val friends = Friends(transport, { "TOKEN" }, "me")
        val list = friends.all()
        assertEquals("the list route must answer", listOf("Ana"), list.map { it.displayName })
        assertEquals("the summary, then the list", 2, transport.requests.size)
        assertTrue("a real list is not a failed read", !friends.lastReadFailed)
    }

    @Test
    fun a_summary_without_the_key_and_no_list_is_a_failed_read() {
        val transport = TwoAnswers(200 to "{}", 500 to "{}")
        val friends = Friends(transport, { "TOKEN" }, "me")
        val list = friends.all()
        assertTrue("an unreadable answer is not an empty list", list.isEmpty())
        assertTrue("the read must be said as failed", friends.lastReadFailed)
    }

    @Test
    fun a_summary_with_an_empty_friends_list_is_a_real_empty_answer() {
        val transport = TwoAnswers(200 to """{"friends":[]}""")
        val friends = Friends(transport, { "TOKEN" }, "me")
        assertTrue(friends.all().isEmpty())
        assertTrue("an empty list is an answer, not a failed read", !friends.lastReadFailed)
        assertEquals("an answered summary makes one call", 1, transport.requests.size)
    }
}
