package com.fortnitecloudsync.partysocial

import com.fortnitecloudsync.eosparties.Json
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

private const val ME = "0123456789abcdef0123456789abcdef"
private const val FRIEND = "fedcba9876543210fedcba9876543210"
private const val CONV = "11112222333344445555666677778888"
private const val EAS = "eas-token"
private const val SEED_B64 = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
private const val BODY_HELLO =
    "eyJtaWQiOiJBQUJCQ0NEREVFRkYwMDExMjIzMzQ0NTU2Njc3ODg5OSIsInNpZCI6IjAxMjM0NTY3ODlhYmNkZWYwMTIzNDU2Nzg5YWJjZGVmIiwicmlkIjoiMTExMTIyMjIzMzMzNDQ0NDU1NTU2NjY2Nzc3Nzg4ODgiLCJtc2ciOiJoZWxsbyIsInRzdCI6MTc2NTQ5MDAwMCwic2VxIjoxLCJyZWMiOnRydWUsIm10cyI6W10sImN0eSI6IlBlcnNpc3RlbnQifQ=="

private class FakeTransport(vararg script: PartyResponse) : PartyTransport {
    private val scripted = ArrayDeque(script.toList())
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (scripted.isEmpty()) PartyResponse(200, "{}") else scripted.removeFirst()
    }

    fun sent(index: Int): PartyRequest = requests[index]
}

private class MemoryStore(var value: String? = null) : ChatKeyStore {
    override fun read(): String? = value
    override fun write(json: String) {
        value = json
    }
    override fun clear() {
        value = null
    }
}

private fun storedKey(jwt: String = "test.jwt.value", account: String = ME) =
    """{"account_id":"$account","private_key":"$SEED_B64","jwt":"$jwt","expires":"2030-01-01T00:00:00Z"}"""

private fun chatKey(transport: PartyTransport, store: ChatKeyStore, epicToken: String? = "eg1-token") = ChatKey(
    transport = transport,
    epicAccessToken = { epicToken },
    accountId = ME,
    store = store,
    now = { Instant.parse("2026-12-11T00:00:00Z") },
    newCorrelationId = { "correlation-id-for-test" }
)

private fun chat(
    transport: PartyTransport,
    store: ChatKeyStore = MemoryStore(storedKey()),
    clock: () -> Long = { 1_765_490_000_000L }
) = EpicChat(
    api = ChatApi(transport, accessToken = { EAS }, newCorrelationId = { "correlation-id-for-test" }),
    keys = chatKey(transport, store),
    selfAccountId = ME,
    now = clock,
    newMessageId = { "AABBCCDDEEFF00112233445566778899" }
)

class ChatRequestTest {

    @Test
    fun conversationsComeFromTheUserConversationsPath() {
        val transport = FakeTransport(
            PartyResponse(200, """{"conversations":[{"conversationId":"$CONV","type":"dm",
                "members":["$ME","$FRIEND"],"unreadCount":2,"isReportable":false}]}""")
        )
        val found = chat(transport).conversations()

        assertEquals(1, found.size)
        assertEquals(CONV, found[0].id)
        assertEquals(FRIEND, found[0].otherMember(ME))
        assertEquals(2, found[0].unread)
        assertEquals(false, found[0].reportable)
        assertEquals(
            "https://api.epicgames.dev/epic/chat/v1/public/_/users/$ME/conversations",
            transport.sent(0).url
        )
        assertEquals("Bearer $EAS", transport.sent(0).headers["Authorization"])
        assertEquals("FortniteCloudSync/1.0 (EOS)", transport.sent(0).headers["User-Agent"])
    }

    /**
     * A field the answer left out stays null. It used to become `dm`, `0` and
     * `true`, which are facts the service never gave.
     */
    @Test
    fun aConversationWithNoFieldsGivesNoValues() {
        val transport = FakeTransport(
            PartyResponse(200, """{"conversations":[{"conversationId":"$CONV",
                "members":["$ME"]}]}""")
        )
        val found = chat(transport).conversations()

        assertEquals(1, found.size)
        assertNull("a missing type became a value", found[0].type)
        assertNull("a missing unread count became a number", found[0].unread)
        assertNull("a missing reportable flag became a value", found[0].reportable)
    }

    @Test
    fun aMalformedConversationEntryIsAnUnreadableChat() {
        val transport = FakeTransport(
            PartyResponse(200, """{"conversations":[123]}""")
        )
        try {
            chat(transport).conversations()
            fail("expected a ChatException")
        } catch (e: ChatException) {
            assertEquals("I could not load your messages.", e.speakable)
        }
    }

    @Test
    fun aMalformedMessageEntryIsAnUnreadableChat() {
        val transport = FakeTransport(PartyResponse(200, """{"page":[123]}"""))
        try {
            chat(transport).messages(CONV)
            fail("expected a ChatException")
        } catch (e: ChatException) {
            assertEquals("I could not load your messages.", e.speakable)
        }
    }

    @Test
    fun aDirectConversationIsLookedUpOnceThenRemembered() {
        val transport = FakeTransport(PartyResponse(200, """{"conversationId":"$CONV"}"""))
        val epicChat = chat(transport)
        assertEquals(CONV, epicChat.directConversationId(FRIEND))
        assertEquals(CONV, epicChat.directConversationId(FRIEND))

        assertEquals(1, transport.requests.size)
        assertEquals(
            "https://api.epicgames.dev/epic/chat/v1/public/_/users/$ME/conversations/dm/$FRIEND",
            transport.sent(0).url
        )
    }

    @Test
    fun aFriendWithNoConversationIsLookedUpOnceEvenAfterTheCacheExpires() {
        var clock = 1_000_000L
        val transport = FakeTransport(PartyResponse(200, """{"active":false}"""))
        val epicChat = chat(transport, clock = { clock })

        // Opening the chat asks once. Epic says there is no conversation yet.
        assertNull("a friend he has never messaged has no conversation", epicChat.conversationIdOrNull(FRIEND))
        // He presses Send later, after the five-second read cache has passed.
        clock += 6_000
        assertNull(epicChat.conversationIdOrNull(FRIEND))

        assertEquals("one look, not two", 1, transport.requests.size)
    }

    @Test
    fun aFirstWhisperIsFollowedByARealConversationReadNotTheCachedEmptyAnswer() {
        var clock = 1_000_000L
        val transport = FakeTransport(
            PartyResponse(200, """{"active":false}"""),
            PartyResponse(200, """{"conversationId":"$CONV"}""")
        )
        val epicChat = chat(transport, clock = { clock })

        // The chat opens once and Epic says there is no conversation yet.
        assertNull(epicChat.conversationIdOrNull(FRIEND))
        // The first whisper succeeds, so the caller forgets that empty answer.
        epicChat.clearDirectConversationMiss(FRIEND)
        // Still inside the five-second read cache: a cached answer would stop
        // the second lookup and leave the chat empty.
        clock += 1_000
        assertEquals(CONV, epicChat.conversationIdOrNull(FRIEND))

        assertEquals(2, transport.requests.size)
        assertEquals("GET", transport.sent(1).method)
        assertEquals(
            "https://api.epicgames.dev/epic/chat/v1/public/_/users/$ME/conversations/dm/$FRIEND",
            transport.sent(1).url
        )
    }

    @Test
    fun aDirectConversationWithNoIdIsSpeakable() {
        val transport = FakeTransport(PartyResponse(200, "{}"))
        try {
            chat(transport).directConversationId(FRIEND)
            fail("expected a ChatException")
        } catch (e: ChatException) {
            assertEquals("I could not open a conversation with them.", e.speakable)
        }
    }

    @Test
    fun historyComesFromTheConversationMessagesPathOldestFirst() {
        val later = """{"msgId":"2","createdAt":"2026-12-11T22:00:05Z","message":{"body":"${bodyFor("second")}"}}"""
        val earlier = """{"msgId":"1","createdAt":"2026-12-11T22:00:01Z","message":{"body":"${bodyFor("first")}"}}"""
        val transport = FakeTransport(PartyResponse(200, """{"page":[$later,$earlier]}"""))
        val messages = chat(transport).messages(CONV)

        assertEquals(listOf("first", "second"), messages.map { it.text })
        assertEquals(
            "https://api.epicgames.dev/epic/chat/v1/public/_/conversations/$CONV/messages?requestingAccountId=$ME",
            transport.sent(0).url
        )
    }

    @Test
    fun theSendRequestIsExactIncludingTheSignature() {
        val transport = FakeTransport(PartyResponse(200, "{}"))
        chat(transport).send(CONV, listOf(FRIEND), "hello")

        val request = transport.sent(0)
        assertEquals("POST", request.method)
        assertEquals(
            "https://api.epicgames.dev/epic/chat/v1/public/_/conversations/$CONV/messages?fromAccountId=$ME",
            request.url
        )
        assertEquals("application/json", request.headers["Content-Type"])
        val expected = Json.write(
            linkedMapOf<String, Any?>(
                "allowedRecipients" to listOf(FRIEND),
                "message" to linkedMapOf("body" to BODY_HELLO),
                "isReportable" to true,
                "metadata" to linkedMapOf<String, Any?>(
                    "TmV" to "2",
                    "Pub" to "test.jwt.value",
                    "Sig" to signatureOf(BODY_HELLO),
                    "PlfNm" to "WIN",
                    "PlfId" to ME
                )
            )
        )
        assertEquals(expected, request.body)
    }

    @Test
    fun aPartyMessageCarriesThePartyFlag() {
        val transport = FakeTransport(PartyResponse(200, "{}"))
        chat(transport).send(CONV, listOf(FRIEND), "hello", party = true)

        assertTrue(transport.sent(0).body!!.contains("\"NPM\":\"1\""))
        assertTrue(transport.sent(0).body!!.contains("\"PlfNm\":\"WIN\""))
    }

    @Test
    fun aReportableMismatchIsRetriedOnceWithTheOtherValue() {
        val transport = FakeTransport(
            PartyResponse(409, """{"errorCode":"errors.com.epicgames.chat.is_reportable_mismatch"}"""),
            PartyResponse(200, "{}")
        )
        chat(transport).send(CONV, listOf(FRIEND), "hello")

        assertEquals(2, transport.requests.size)
        assertTrue(transport.sent(0).body!!.contains("\"isReportable\":true"))
        assertTrue(transport.sent(1).body!!.contains("\"isReportable\":false"))
    }

    @Test
    fun anyOtherRefusalIsSpeakableAndNotRetried() {
        val transport = FakeTransport(PartyResponse(403, """{"errorCode":"errors.com.epicgames.forbidden"}"""))
        try {
            chat(transport).send(CONV, listOf(FRIEND), "hello")
            fail("expected a ChatException")
        } catch (e: ChatException) {
            assertEquals("I could not send the message.", e.speakable)
            assertEquals(403, e.status)
            assertEquals(1, transport.requests.size)
        }
    }

    @Test
    fun anEmptyMessageNeverReachesTheNetwork() {
        val transport = FakeTransport()
        try {
            chat(transport).send(CONV, listOf(FRIEND), "   ")
            fail("expected a ChatException")
        } catch (e: ChatException) {
            assertEquals("The message is empty.", e.speakable)
            assertTrue(transport.requests.isEmpty())
        }
    }

    @Test
    fun aReadAnswerIsReusedForFiveSeconds() {
        var clock = 1_000_000L
        val transport = FakeTransport(
            PartyResponse(200, """{"conversations":[]}"""),
            PartyResponse(200, """{"conversations":[]}""")
        )
        val epicChat = chat(transport, clock = { clock })

        epicChat.conversations()
        clock += 4_000
        epicChat.conversations()
        assertEquals(1, transport.requests.size)

        clock += 2_000
        epicChat.conversations()
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun aRateLimitParksReadsAndServesTheLastAnswer() {
        var clock = 1_000_000L
        val transport = FakeTransport(
            PartyResponse(200, """{"conversations":[{"conversationId":"$CONV","members":["$ME"]}]}"""),
            PartyResponse(429, "{}", mapOf("Retry-After" to "30")),
            PartyResponse(200, """{"conversations":[]}""")
        )
        val epicChat = chat(transport, clock = { clock })

        assertEquals(1, epicChat.conversations().size)
        clock += 6_000
        // Too soon to ask again: the service said to wait, so the last answer is served.
        assertEquals(1, epicChat.conversations().size)
        assertEquals(2, transport.requests.size)

        clock += 6_000
        assertEquals(1, epicChat.conversations().size)
        assertEquals(2, transport.requests.size)

        clock += 60_000
        assertEquals(0, epicChat.conversations().size)
        assertEquals(3, transport.requests.size)
    }

    @Test
    fun aRateLimitWithNoEarlierAnswerIsSpeakable() {
        val transport = FakeTransport(PartyResponse(429, """{"retryAfter":20}"""))
        try {
            chat(transport).conversations()
            fail("expected a ChatException")
        } catch (e: ChatException) {
            assertEquals(EpicChat.RATE_LIMITED, e.speakable)
            assertEquals(429, e.status)
        }
    }

    @Test
    fun theKeyIsRegisteredWithThePlainEpicTokenAndThePublicHalf() {
        val transport = FakeTransport(
            PartyResponse(200, """{"jwt":"jwt-1","expiration":"2027-02-01T00:00:00Z"}""")
        )
        val store = MemoryStore()
        val registered = chatKey(transport, store).get()

        val request = transport.sent(0)
        assertEquals("POST", request.method)
        assertEquals(
            "https://publickey-service-live.ecosec.on.epicgames.com/publickey/v2/publickey/",
            request.url
        )
        assertEquals("Bearer eg1-token", request.headers["Authorization"])
        assertEquals("jwt-1", registered.jwt)
        assertTrue(registered.privateKey.algorithm.contains("EdDSA", ignoreCase = true) ||
            registered.privateKey.algorithm.contains("Ed25519", ignoreCase = true))

        // The body holds the public half, and the pair really signs.
        val body = Json.mapOrNull(Json.parse(request.body!!))!!
        assertEquals("ed25519", body["algorithm"])
        val publicRaw = Base64.getDecoder().decode(body["key"] as String)
        assertEquals(32, publicRaw.size)
        val signature = Ed25519.sign(registered.privateKey, "x".toByteArray() + byteArrayOf(0))
        assertTrue(Ed25519.verify(Ed25519.fromRawPublic(publicRaw), "x".toByteArray() + byteArrayOf(0), signature))

        // It is kept for the next run, with its JWT and expiry.
        val kept = Json.mapOrNull(Json.parse(store.value!!))!!
        assertEquals(ME, kept["account_id"])
        assertEquals("jwt-1", kept["jwt"])
        assertEquals("2027-02-01T00:00:00Z", kept["expires"])
        assertEquals(SEED_B64.length, (kept["private_key"] as String).length)
    }

    @Test
    fun aStoredKeyIsUsedWithoutARequest() {
        val transport = FakeTransport()
        val registered = chatKey(transport, MemoryStore(storedKey(jwt = "kept-jwt"))).get()

        assertEquals("kept-jwt", registered.jwt)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun aKeyForAnotherAccountOrOneNearExpiryIsReplaced() {
        val otherAccount = chatKey(FakeTransport(PartyResponse(200, """{"jwt":"new","expiration":"2027-02-01T00:00:00Z"}""")),
            MemoryStore(storedKey(account = FRIEND)))
        assertEquals("new", otherAccount.get().jwt)

        val nearExpiry = chatKey(FakeTransport(PartyResponse(200, """{"jwt":"new","expiration":"2027-02-01T00:00:00Z"}""")),
            MemoryStore(storedKey().replace("2030-01-01T00:00:00Z", "2026-12-15T00:00:00Z")))
        assertEquals("new", nearExpiry.get().jwt)
    }
}

private fun bodyFor(text: String): String = ChatBody.build(ME, CONV, text, messageId = "M", sentAtSeconds = 0)

private fun signatureOf(body: String): String = Base64.getEncoder().encodeToString(
    Ed25519.sign(Ed25519.fromRawPrivate(Base64.getDecoder().decode(SEED_B64)), body.toByteArray(Charsets.UTF_8) + byteArrayOf(0))
)
