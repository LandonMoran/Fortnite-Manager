package com.fortnitecloudsync.partysocial

import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

// Fake ids, one fixed key and fixed inputs. No real account and no secret.
private const val ME = "0123456789abcdef0123456789abcdef"
private const val FRIEND = "fedcba9876543210fedcba9876543210"
private const val MID = "AABBCCDDEEFF00112233445566778899"
private const val TST = 1765490000L
private const val DEPLOYMENT = "62a9473a2dca46b29ccf17577fcf42d7"
private const val JWT = "test.jwt.value"

// The key at SEED, as in ChatBodyTest.
private const val SEED_B64 = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
private const val PUBLIC_B64 = "A6EHv/POEL4dcN0Y50vAmWfk1jCbpQ1fHdyGZBJVMbg="

// pld, and its signature over pld + one NUL byte, computed from the same inputs
// with the reference Ed25519 implementation. A change of key order, of rid, rec,
// seq or cty, or of the NUL byte shows up here.
private const val PLD_HELLO =
    "eyJtaWQiOiJBQUJCQ0NEREVFRkYwMDExMjIzMzQ0NTU2Njc3ODg5OSIsInNpZCI6IjAxMjM0NTY3ODlhYmNkZWYwMTIzNDU2Nzg5YWJjZGVmIiwicmlkIjoiTm9uZSIsIm1zZyI6ImhlbGxvIiwidHN0IjoxNzY1NDkwMDAwLCJzZXEiOjAsInJlYyI6ZmFsc2UsIm10cyI6W10sImN0eSI6IldoaXNwZXIifQ=="
private const val SIG_HELLO =
    "GmHeUGMt2KL+QvwG4kNkTjv31kiUN4AFqxugK8bPPO2FwcajJoR8aoj6keOdEJxBYzFaU3oYcrfi6tljpV6CAQ=="

private class RecordingTransport(vararg answers: Pair<Int, String>) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 201 to "" else queue.removeAt(0)
        return PartyResponse(answer.first, answer.second)
    }
}

private class MemoryKeyStore(private val text: String?) : ChatKeyStore {
    var written: String? = null
    override fun read(): String? = text
    override fun write(json: String) {
        written = json
    }
    override fun clear() {
        written = null
    }
}

// The stored key: the same raw private key, a JWT that does not expire, and the
// same account, so ChatKey.get() never calls the key service.
private val STORED_KEY = Json.write(
    linkedMapOf(
        "account_id" to ME,
        "private_key" to SEED_B64,
        "jwt" to JWT,
        "expires" to "2099-01-01T00:00:00Z"
    )
)

class WhisperTest {

    private fun whisper(transport: RecordingTransport): Whisper {
        val api = ChatApi(transport, { "eas-token" })
        val keys = ChatKey(transport, { "epic-token" }, ME, MemoryKeyStore(STORED_KEY))
        return Whisper(
            api = api,
            keys = keys,
            selfAccountId = ME,
            deploymentId = DEPLOYMENT,
            newMessageId = { MID },
            now = { TST * 1000 }
        )
    }

    @Test
    fun the_whisper_goes_to_the_deployment_route_the_game_uses() {
        val transport = RecordingTransport()
        whisper(transport).send(FRIEND, "hello")

        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals(
            "https://api.epicgames.dev/epic/chat/v1/public/$DEPLOYMENT/whisper/$ME/$FRIEND",
            request.url
        )
        assertEquals("Bearer eas-token", request.headers["Authorization"])
        assertEquals("application/json", request.headers["Content-Type"])
        // One user agent, the same as the party calls.
        assertEquals("FortniteCloudSync/1.0 (EOS)", request.headers["User-Agent"])
    }

    @Test
    fun the_payload_has_the_whisper_values_and_no_conversation() {
        assertEquals(PLD_HELLO, whisper(RecordingTransport()).payload(FRIEND, "hello"))

        val decoded = ChatBody.decode(PLD_HELLO)
        assertEquals("Whisper", decoded["cty"])
        assertEquals("None", decoded["rid"])
        assertEquals(0L, decoded["seq"])
        assertEquals(false, decoded["rec"])
        assertEquals(MID, decoded["mid"])
        assertEquals(ME, decoded["sid"])
        assertEquals("hello", decoded["msg"])
        assertEquals(TST, decoded["tst"])
        assertEquals(emptyList<Any?>(), decoded["mts"])
    }

    @Test
    fun the_body_carries_the_signed_payload_and_the_metadata_the_game_expects() {
        val transport = RecordingTransport()
        whisper(transport).send(FRIEND, "hello")

        val expected = "{\"message\":{\"body\":\"$PLD_HELLO\"},\"metadata\":{\"Pub\":\"$JWT\"," +
            "\"Sig\":\"$SIG_HELLO\",\"Pld\":\"$PLD_HELLO\",\"PlfNm\":\"WIN\",\"PlfId\":\"$ME\"," +
            "\"WaToRec\":false}}"
        assertEquals(expected, transport.requests.single().body)

        val body = Json.mapOrNull(Json.parse(transport.requests.single().body!!))!!
        val metadata = Json.mapOrNull(body["metadata"])!!
        assertEquals(setOf("Pub", "Sig", "Pld", "PlfNm", "PlfId", "WaToRec"), metadata.keys)
        // A whisper is not a party message, so there is no NPM flag.
        assertTrue("NPM" !in metadata)
    }

    @Test
    fun the_signature_covers_the_payload_text_and_one_nul_byte() {
        val transport = RecordingTransport()
        whisper(transport).send(FRIEND, "hello")
        val metadata = Json.mapOrNull(
            Json.mapOrNull(Json.parse(transport.requests.single().body!!))!!["metadata"]
        )!!

        val publicKey = Ed25519.fromRawPublic(Base64.getDecoder().decode(PUBLIC_B64))
        val signature = Base64.getDecoder().decode(Json.text(metadata["Sig"]))
        val signed = PLD_HELLO.toByteArray(Charsets.UTF_8) + byteArrayOf(0)

        assertTrue(Ed25519.verify(publicKey, signed, signature))
        // Without the NUL byte the signature does not hold.
        assertTrue(!Ed25519.verify(publicKey, PLD_HELLO.toByteArray(Charsets.UTF_8), signature))
        assertEquals(88, Json.text(metadata["Sig"])!!.length)
    }

    @Test(expected = ChatException::class)
    fun an_empty_message_is_refused_before_any_call() {
        whisper(RecordingTransport()).send(FRIEND, "   ")
    }

    @Test
    fun a_restricted_recipient_is_one_plain_sentence() {
        val transport = RecordingTransport(
            403 to "{\"errorCode\":\"errors.com.epicgames.social.chat.recipient_restricted\"}"
        )
        val failure = try {
            whisper(transport).send(FRIEND, "hello")
            null
        } catch (e: ChatException) {
            e
        }
        assertEquals(403, failure?.status)
        assertEquals(Whisper.RESTRICTED_SENTENCE, failure?.speakable)
    }

    @Test
    fun another_failure_says_the_message_was_not_sent() {
        val transport = RecordingTransport(500 to "{}")
        val failure = try {
            whisper(transport).send(FRIEND, "hello")
            null
        } catch (e: ChatException) {
            e
        }
        assertEquals(500, failure?.status)
        assertEquals("I could not send the message.", failure?.speakable)
    }
}
