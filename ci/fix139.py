from pathlib import Path

EOS = "kotlin-core/eosparties/src/main/kotlin/com/fortnitecloudsync/eosparties/"
EOS_TEST = "kotlin-core/eosparties/src/test/kotlin/com/fortnitecloudsync/eosparties/"


def edit(path, pairs):
    file = Path(path)
    text = file.read_text()
    for old, new in pairs:
        count = text.count(old)
        assert count == 1, f"{path}: {count} for {old[:60]!r}"
        text = text.replace(old, new)
    file.write_text(text)


# The summary is the one read, as before. The list route is the fallback.
edit(EOS + "Friends.kt", [
    (
        '''    fun all(): List<Friend> {
        lastReadFailed = false
        readFriendList()?.let { return it }
        val root = readSummary() ?: return emptyList()
        return friendsIn(root["friends"])
    }''',
        '''    fun all(): List<Friend> {
        lastReadFailed = false
        val root = readSummary() ?: return readFriendList().orEmpty()
        return friendsIn(root["friends"])
    }''',
    ),
])

edit("app/src/main/java/com/fortnitecloudsync/ui/MainViewModelParty.kt", [
    (
        "import com.fortnitecloudsync.data.Fill",
        "import com.fortnitecloudsync.data.Fill\nimport com.fortnitecloudsync.data.FriendFilter",
    ),
])

edit(EOS_TEST + "FriendsTest.kt", [
    (
        'assertEquals("Epic refused the friend list. Sign in again.", e.speakable)',
        'assertEquals(Friends.READ_FAILED, e.speakable)',
    ),
])

edit(EOS_TEST + "EosPartiesTest.kt", [
    (
        '''            assertEquals(403, e.status)
            assertEquals(PartyException.PARTY_LINK_REFUSED, e.speakable)''',
        '''            assertEquals(403, e.status)
            assertEquals(PartyException.PARTY_UNAVAILABLE, e.speakable)''',
    ),
])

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
        return if (scripted.isEmpty()) PartyResponse(200, "{}") else scripted.removeFirst()
    }
}

private fun reader(transport: PartyTransport, token: String? = TOKEN) = Friends(
    transport = transport,
    accessToken = { token },
    accountId = ME,
    newCorrelationId = { "correlation-id-for-test" }
)

/**
 * The friends list, on the Epic `eg1` token. The same summary URL answered 401
 * with the EOS party token on 2026-12-13, so the token here matters.
 */
class FriendsListRouteTest {

    @Test
    fun theSummaryIsReadWithTheEpicTokenAndCarriesPresence() {
        val transport = ListTransport(
            PartyResponse(
                200,
                """{"friends":[
                    {"accountId":"$FRIEND","displayName":"Sam","status":"online"},
                    {"accountId":"$OTHER","alias":"Alexa","status":"offline"}]}"""
            )
        )

        val all = reader(transport).all()

        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertTrue(request.url.endsWith("/friends/api/v1/$ME/summary"))
        assertEquals("Bearer $TOKEN", request.headers["Authorization"])
        assertEquals(2, all.size)
        assertEquals("Sam", all[0].displayName)
        assertEquals("online", all[0].presence)
        assertEquals("Alexa", all[1].displayName)
        assertEquals("offline", all[1].presence)
    }

    @Test
    fun aRefusedSummaryFallsBackToTheListRoute() {
        val transport = ListTransport(
            PartyResponse(403, """{"errorCode":"errors.com.epicgames.forbidden"}"""),
            PartyResponse(200, """[{"accountId":"$FRIEND","displayName":"Sam"}]""")
        )

        val all = reader(transport).all()

        assertEquals(2, transport.requests.size)
        assertTrue(transport.requests[1].url.endsWith("/friends"))
        assertEquals("Sam", all.single().displayName)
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

print("fix139: ok")
