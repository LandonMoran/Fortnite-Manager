package com.fortnitecloudsync.partysocial

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant

private class A23MemoryChatStore(var text: String? = null) : ChatKeyStore {
    override fun read(): String? = text
    override fun write(json: String) {
        text = json
    }
    override fun clear() {
        text = null
    }
}

private class A23ChatTransport(private val reply: PartyResponse) : PartyTransport {
    val requests = mutableListOf<PartyRequest>()
    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return reply
    }
}

class Audit23ChatKeyTest {

    private fun key(transport: PartyTransport, store: ChatKeyStore) = ChatKey(
        transport = transport,
        epicAccessToken = { "eg1~test" },
        accountId = "account",
        store = store,
        now = { Instant.parse("2026-12-11T00:00:00Z") }
    )

    @Test
    fun missing_or_non_string_expiration_is_refused_and_not_stored() {
        val replies = listOf(
            """{"jwt":"jwt-1"}""",
            """{"jwt":"jwt-1","expiration":123}""",
            """{"jwt":"jwt-1","expiration":null}""",
            """{"jwt":"jwt-1","expiration":"   "}""",
            """{"jwt":"jwt-1","expiration":"not-a-time"}"""
        )
        for (body in replies) {
            val transport = A23ChatTransport(PartyResponse(200, body))
            val store = A23MemoryChatStore()
            try {
                key(transport, store).get()
                fail("expected a malformed expiration to fail: $body")
            } catch (_: ChatException) {
            }
            assertNull("a malformed reply must not be stored: $body", store.text)
            assertEquals(1, transport.requests.size)
        }
    }

    @Test
    fun a_registered_key_with_an_expiry_is_reused_without_a_second_call() {
        val transport = A23ChatTransport(
            PartyResponse(200, """{"jwt":"jwt-1","expiration":"2027-02-01T00:00:00Z"}""")
        )
        val store = A23MemoryChatStore()
        val first = key(transport, store).get()
        val second = key(transport, store).get()

        assertEquals("jwt-1", first.jwt)
        assertEquals("jwt-1", second.jwt)
        assertEquals(1, transport.requests.size)
    }
}
