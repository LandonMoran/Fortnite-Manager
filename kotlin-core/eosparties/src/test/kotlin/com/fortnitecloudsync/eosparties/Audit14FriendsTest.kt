package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private const val AUDIT14_ME = "0123456789abcdef0123456789abcdef"
private const val AUDIT14_FRIEND = "fedcba9876543210fedcba9876543210"
private const val AUDIT14_TOKEN = "test-token"

private class Audit14FailingTransport : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse {
        throw java.io.IOException("offline")
    }
}

private fun audit14Friends(transport: PartyTransport, token: String? = AUDIT14_TOKEN) = Friends(
    transport = transport,
    accessToken = { token },
    accountId = AUDIT14_ME,
    newCorrelationId = { "correlation-id-for-test" }
)

class Audit14FriendsTest {

    @Test
    fun a_missing_sign_in_says_which_friend_action_stopped() {
        val cases = listOf(
            Triple("friends", { audit14Friends(Audit14FailingTransport(), token = null).all() },
                "You are not signed in, so I cannot read your friends."),
            Triple("requests", { audit14Friends(Audit14FailingTransport(), token = null).requests() },
                "You are not signed in, so I cannot read your friend requests."),
            Triple("accept", { audit14Friends(Audit14FailingTransport(), token = null).accept(FriendRequest(AUDIT14_FRIEND)) },
                "You are not signed in, so I cannot accept the friend request."),
            Triple("decline", { audit14Friends(Audit14FailingTransport(), token = null).decline(FriendRequest(AUDIT14_FRIEND)) },
                "You are not signed in, so I cannot decline the friend request.")
        )
        for ((name, action, expected) in cases) {
            try {
                action()
                fail("expected a PartyException for $name")
            } catch (e: PartyException) {
                assertEquals(name, expected, e.speakable)
                assertFalse("$name still uses during", e.speakable.contains("during"))
            }
        }
    }

    @Test
    fun a_connection_failure_says_which_friend_action_failed() {
        val cases = listOf(
            Triple("requests", { audit14Friends(Audit14FailingTransport()).requests() },
                "The connection failed while reading your friend requests. Check your connection."),
            Triple("accept", { audit14Friends(Audit14FailingTransport()).accept(FriendRequest(AUDIT14_FRIEND)) },
                "The connection failed while accepting the friend request. Check your connection."),
            Triple("decline", { audit14Friends(Audit14FailingTransport()).decline(FriendRequest(AUDIT14_FRIEND)) },
                "The connection failed while declining the friend request. Check your connection.")
        )
        for ((name, action, expected) in cases) {
            try {
                action()
                fail("expected a PartyException for $name")
            } catch (e: PartyException) {
                assertEquals(name, expected, e.speakable)
            }
        }
        val reader = audit14Friends(Audit14FailingTransport())
        assertTrue(reader.all().isEmpty())
        assertTrue(reader.lastReadFailed)
    }
}
