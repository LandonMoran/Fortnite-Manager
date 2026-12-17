package com.fortnitecloudsync.partysocial

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant
import java.util.Base64

private const val A19_ME = "0123456789abcdef0123456789abcdef"
private const val A19_CONV = "11112222333344445555666677778888"

private class A19ChatTransport(vararg script: PartyResponse) : PartyTransport {
    private val queue = ArrayDeque(script.toList())

    override fun send(request: PartyRequest): PartyResponse =
        if (queue.isEmpty()) PartyResponse(200, "{}") else queue.removeFirst()
}

private class A19ChatStore : ChatKeyStore {
    override fun read(): String? = null
    override fun write(json: String) {}
    override fun clear() {}
}

private fun a19Chat(transport: PartyTransport) = EpicChat(
    api = ChatApi(transport, accessToken = { "eas-token" }, newCorrelationId = { "corr" }),
    keys = ChatKey(
        transport = transport,
        epicAccessToken = { "eg1-token" },
        accountId = A19_ME,
        store = A19ChatStore(),
        now = { Instant.parse("2026-12-11T00:00:00Z") },
        newCorrelationId = { "corr" }
    ),
    selfAccountId = A19_ME,
    now = { 1_765_490_000_000L },
    newMessageId = { "AABBCCDDEEFF00112233445566778899" }
)

private fun a19Encoded(json: String): String =
    Base64.getEncoder().encodeToString(json.toByteArray(Charsets.UTF_8))

private fun assertUnreadable(block: () -> Unit) {
    try {
        block()
        fail("expected a ChatException")
    } catch (e: ChatException) {
        assertEquals(ChatBody.UNREADABLE, e.speakable)
    }
}

/** Audit 19: a malformed nested chat entry fails the read instead of disappearing. */
class Audit19SocialChatTest {

    @Test
    fun a_malformed_message_object_is_unreadable() {
        assertUnreadable {
            ChatBody.parseMessage(
                mapOf("msgId" to "1", "message" to mapOf("body" to 123)),
                A19_CONV,
                "dm"
            )
        }
        assertUnreadable {
            ChatBody.parseMessage(mapOf("msgId" to "1", "message" to 123), A19_CONV, "dm")
        }
    }

    @Test
    fun a_body_with_no_message_text_is_unreadable() {
        assertUnreadable {
            ChatBody.parseMessage(
                mapOf("msgId" to "1", "message" to mapOf("body" to a19Encoded("{}"))),
                A19_CONV,
                "dm"
            )
        }
        assertUnreadable {
            ChatBody.parseMessage(
                mapOf("msgId" to "1", "message" to mapOf("body" to "not base64!!")),
                A19_CONV,
                "dm"
            )
        }
        assertUnreadable {
            ChatBody.parseMessage(mapOf("msgId" to "1", "message" to emptyMap<String, Any?>()), A19_CONV, "dm")
        }
    }

    @Test
    fun true_system_entries_are_still_skipped() {
        assertNull(ChatBody.parseMessage(mapOf("msgId" to "x"), A19_CONV, "dm"))
        assertNull(ChatBody.parseMessage(mapOf("msgId" to "x", "message" to "a system note"), A19_CONV, "dm"))
    }

    @Test
    fun a_message_page_with_a_malformed_entry_is_unreadable_not_a_shorter_list() {
        val body = ChatBody.build(A19_ME, A19_CONV, "hello", messageId = "MID", sentAtSeconds = 1L)
        val valid = """{"msgId":"1","createdAt":"2026-12-11T22:00:01Z","message":{"body":"$body"}}"""
        val broken = """{"msgId":"2","message":123}"""
        val transport = A19ChatTransport(
            PartyResponse(200, """{"page":[$valid,$broken]}""")
        )

        assertUnreadable { a19Chat(transport).messages(A19_CONV) }
    }

    @Test
    fun a_message_page_keeps_valid_messages_and_skips_a_true_system_entry() {
        val body = ChatBody.build(A19_ME, A19_CONV, "hello", messageId = "MID", sentAtSeconds = 1L)
        val valid = """{"msgId":"1","createdAt":"2026-12-11T22:00:01Z","message":{"body":"$body"}}"""
        val system = """{"msgId":"0","createdAt":"2026-12-11T22:00:00Z"}"""
        val transport = A19ChatTransport(
            PartyResponse(200, """{"page":[$system,$valid]}""")
        )

        val messages = a19Chat(transport).messages(A19_CONV)

        assertEquals(1, messages.size)
        assertEquals("hello", messages.single().text)
    }
}
