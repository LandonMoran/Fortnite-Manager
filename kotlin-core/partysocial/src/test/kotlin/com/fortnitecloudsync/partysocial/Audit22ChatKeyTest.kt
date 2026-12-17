package com.fortnitecloudsync.partysocial

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

private class A22MemoryChatStore(var text: String? = null) : ChatKeyStore {
    override fun read(): String? = text
    override fun write(json: String) {
        text = json
    }
    override fun clear() {
        text = null
    }
}

private class A22ChatTransport(private val reply: PartyResponse) : PartyTransport {
    val requests = mutableListOf<PartyRequest>()
    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return reply
    }
}

class Audit22ChatKeyTest {

    @Test
    fun a_blank_start_token_makes_no_call() {
        val transport = A22ChatTransport(PartyResponse(200, """{}"""))
        val key = ChatKey(
            transport = transport,
            epicAccessToken = { "   " },
            accountId = "account",
            store = A22MemoryChatStore()
        )
        try {
            key.get()
            fail("expected a blank start token to fail")
        } catch (e: ChatException) {
            assertEquals("You are not signed in, so I cannot set up chat.", e.speakable)
        }
        assertEquals(0, transport.requests.size)
    }

    @Test
    fun a_blank_jwt_reply_is_refused_and_not_stored() {
        val transport = A22ChatTransport(
            PartyResponse(200, """{"jwt":"   ","expiration":"2099-01-01T00:00:00Z"}""")
        )
        val store = A22MemoryChatStore()
        val key = ChatKey(
            transport = transport,
            epicAccessToken = { "eg1~test" },
            accountId = "account",
            store = store
        )
        try {
            key.get()
            fail("expected a blank jwt to fail")
        } catch (_: ChatException) {
        }
        assertEquals(null, store.text)
    }
}
