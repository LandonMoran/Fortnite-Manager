"""1.0.39 edits, part D: the new tests and the changelog entry."""
from pathlib import Path

EOS_TEST = "kotlin-core/eosparties/src/test/kotlin/com/fortnitecloudsync/eosparties/"
PROG_TEST = "kotlin-core/progress/src/test/kotlin/com/fortnitecloudsync/progress/"

Path("app/src/test/java/com/fortnitecloudsync/ui/FriendsListTest.kt").write_text('''package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.Friend
import com.fortnitecloudsync.eosparties.Friends
import com.fortnitecloudsync.ui.friendLine
import com.fortnitecloudsync.ui.friendsHeading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The friends list on the phone: the filter, the heading and the row. */
class FriendsListTest {

    private val sam = Friend("a", "Sam", "online")
    private val kit = Friend("c", "Kit")

    @Test
    fun the_failure_line_is_plain_and_says_it_will_try_again() {
        assertEquals(
            "The friends list did not load. It will try again.",
            Friends.READ_FAILED
        )
    }

    @Test
    fun a_blank_query_keeps_every_friend_in_name_order() {
        val all = listOf(kit, sam)
        assertEquals(listOf(sam, kit), FriendFilter.of(all, ""))
    }

    @Test
    fun the_query_shortens_the_list_already_read() {
        val all = listOf(kit, sam)
        assertEquals(listOf(sam), FriendFilter.of(all, "sa"))
        assertTrue(FriendFilter.of(all, "zz").isEmpty())
    }

    @Test
    fun the_row_says_the_name_then_presence_when_it_is_known() {
        assertEquals("Sam, online", friendLine(sam))
        assertEquals("Kit", friendLine(kit))
    }

    @Test
    fun the_heading_counts_the_real_list() {
        assertEquals("Friends, 2 friends", friendsHeading(2, false, true))
        assertEquals("Friends, 1 friend", friendsHeading(1, false, true))
        assertEquals("Friends, none", friendsHeading(0, false, true))
        assertEquals("Friends. Reading your friends.", friendsHeading(0, true, false))
        assertEquals("Friends. Not read yet.", friendsHeading(0, false, false))
    }
}
''')

Path(EOS_TEST + "FriendsListRouteTest.kt").write_text('''package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Fake ids only. They are not real accounts.
private const val ME = "0123456789abcdef0123456789abcdef"
private const val FRIEND = "fedcba9876543210fedcba9876543210"
private const val OTHER = "11112222333344445555666677778888"
private const val TOKEN = "test-token"

private class ListTransport(vararg script: PartyResponse) : PartyTransport {
    private val scripted = ArrayDeque(script.toList())
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (scripted.isEmpty()) PartyResponse(200, "[]") else scripted.removeFirst()
    }
}

private fun reader(transport: PartyTransport, token: String? = TOKEN) = Friends(
    transport = transport,
    accessToken = { token },
    accountId = ME,
    newCorrelationId = { "correlation-id-for-test" }
)

/**
 * The friends list route, proved live on 2026-12-13: the same summary URL answers
 * 401 with the EOS party token, and 200 with the `eg1` Epic token.
 */
class FriendsListRouteTest {

    @Test
    fun theListRouteIsCalledWithTheEpicToken() {
        val transport = ListTransport(
            PartyResponse(
                200,
                """[{"accountId":"$FRIEND","displayName":"Sam","status":"online"},
                    {"accountId":"$OTHER","alias":"Alexa","status":"offline"}]"""
            )
        )

        val all = reader(transport).all()

        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertTrue(request.url.endsWith("/friends/api/v1/$ME/friends"))
        assertEquals("Bearer $TOKEN", request.headers["Authorization"])
        assertEquals(2, all.size)
        assertEquals("Sam", all[0].displayName)
        assertEquals("online", all[0].presence)
        assertEquals("Alexa", all[1].displayName)
        assertEquals("offline", all[1].presence)
    }

    @Test
    fun aRefusedListFallsBackToTheSummary() {
        val transport = ListTransport(
            PartyResponse(401, """{"errorCode":"errors.com.epicgames.unauthorized"}"""),
            PartyResponse(200, """{"friends":[{"accountId":"$FRIEND","displayName":"Sam"}]}""")
        )

        val all = reader(transport).all()

        assertEquals(2, transport.requests.size)
        assertTrue(transport.requests[1].url.endsWith("/summary"))
        assertEquals("Sam", all.single().displayName)
        assertEquals("", all.single().presence)
    }

    @Test
    fun aListThatNeverAnswersSaysItFailed() {
        val transport = ListTransport(PartyResponse(403, ""), PartyResponse(403, ""))
        val friends = reader(transport)

        assertTrue(friends.all().isEmpty())
        assertTrue(friends.lastReadFailed)
    }
}
''')

print("apply139d: ok")
