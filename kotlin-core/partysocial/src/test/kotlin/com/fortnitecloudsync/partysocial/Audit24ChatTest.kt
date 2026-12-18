package com.fortnitecloudsync.partysocial

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant

private const val A24_ME = "0123456789abcdef0123456789abcdef"
private const val A24_CONV = "11112222333344445555666677778888"
private const val A24_SEED_B64 = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="

private class A24Transport(vararg script: PartyResponse) : PartyTransport {
    private val queue = ArrayDeque(script.toList())
    val requests = mutableListOf<PartyRequest>()
    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (queue.isEmpty()) PartyResponse(200, "{}") else queue.removeFirst()
    }
}

private class A24Store : ChatKeyStore {
    override fun read(): String =
        """{"account_id":"$A24_ME","private_key":"$A24_SEED_B64",""" +
            """"jwt":"test.jwt","expires":"2030-01-01T00:00:00Z"}"""
    override fun write(json: String) {}
    override fun clear() {}
}

private fun a24Chat(transport: PartyTransport, clock: () -> Long) = EpicChat(
    api = ChatApi(transport, accessToken = { "eas-token" }, newCorrelationId = { "corr" }),
    keys = ChatKey(
        transport = transport,
        epicAccessToken = { "eg1-token" },
        accountId = A24_ME,
        store = A24Store(),
        now = { Instant.parse("2026-12-11T00:00:00Z") },
        newCorrelationId = { "corr" }
    ),
    selfAccountId = A24_ME,
    now = clock,
    newMessageId = { "AABBCCDDEEFF00112233445566778899" }
)

/** Audit 24 items 6 and 7: chat unread counts and rate-limit waits are range checked. */
class Audit24ChatTest {

    private fun assertUnreadable(block: () -> Unit) {
        try {
            block()
            fail("expected a ChatException")
        } catch (e: ChatException) {
            assertEquals(ChatBody.UNREADABLE, e.speakable)
        }
    }

    @Test
    fun unread_count_must_be_a_whole_int() {
        for (value in listOf("null", "4294967296", "1.5", "true", "\"2\"")) {
            val transport = A24Transport(
                PartyResponse(
                    200,
                    """{"conversations":[{"conversationId":"$A24_CONV",""" +
                        """"members":["$A24_ME"],"unreadCount":$value}]}"""
                )
            )
            assertUnreadable { a24Chat(transport) { 1_765_490_000_000L }.conversations() }
        }
    }

    @Test
    fun infinite_retry_after_is_clamped_and_parks_reads() {
        var clock = 1_000_000L
        val transport = A24Transport(
            PartyResponse(429, "{}", mapOf("Retry-After" to "Infinity")),
            PartyResponse(200, """{"conversations":[]}"""),
        )
        val chat = a24Chat(transport) { clock }

        try {
            chat.conversations()
            fail("expected a ChatException")
        } catch (e: ChatException) {
            assertEquals(EpicChat.RATE_LIMITED, e.speakable)
        }
        clock += 6_000
        try {
            chat.conversations()
            fail("the 429 park was ignored")
        } catch (e: ChatException) {
            assertEquals(EpicChat.RATE_LIMITED, e.speakable)
        }
        assertEquals(1, transport.requests.size)

        clock += 61_000
        assertEquals(0, chat.conversations().size)
        assertEquals(2, transport.requests.size)
    }
}
