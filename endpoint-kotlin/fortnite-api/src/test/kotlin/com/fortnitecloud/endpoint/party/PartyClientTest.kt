package com.fortnitecloud.endpoint.party

import com.fortnitecloud.endpoint.MockResponse
import com.fortnitecloud.endpoint.MockServer
import com.fortnitecloud.endpoint.PartyMeta
import com.fortnitecloud.endpoint.ServiceEndpoints
import com.fortnitecloud.endpoint.http.AccessTokenProvider
import com.fortnitecloud.endpoint.http.EpicApiException
import com.fortnitecloud.endpoint.http.MalformedResponseException
import com.fortnitecloud.endpoint.http.PartyNotFoundException
import com.google.gson.JsonParser
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class PartyClientTest {

    private lateinit var server: MockServer
    private lateinit var client: PartyClient

    private val token = "test-access-token"
    private val updates = mapOf("Default:Key_j" to "\"playlist_defaultsolo\"")

    @BeforeEach
    fun setUp() {
        server = MockServer()
        client = PartyClient(
            tokens = AccessTokenProvider { token },
            endpoints = ServiceEndpoints(partyBase = server.baseUrl),
        )
    }

    @AfterEach
    fun tearDown() {
        server.close()
    }

    @Test
    fun `reads the current party with members and meta`() {
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 7, memberRevision = 4)))

        val party = client.requireCurrentParty("me")

        assertEquals("party-1", party.id)
        assertEquals(7L, party.revision)
        assertEquals("GameSession", party.config["type"].asString)
        assertEquals("INVITE_AND_FORMER", party.config["joinability"].asString)
        assertEquals(2, party.members.size)
        assertEquals("\"playlist_defaultsolo\"", party.meta["Default:Key_j"].asString)

        val me = client.myMember(party, "me")!!
        assertEquals(4L, me.revision)
        assertEquals("CAPTAIN", me.role)
        assertTrue(me.isConnected)
        assertEquals("\"playlist_defaultsolo\"", me.meta["Default:Key_j"].asString)
        assertEquals("me", party.captain?.accountId)
        assertEquals(4L, client.myRevision(party, "me"))
        assertNull(party.member("stranger"))

        val request = server.requests.single()
        assertEquals("GET", request.method)
        assertEquals(USER_PATH, request.path)
        assertEquals("Bearer $token", request.header("Authorization"))
    }

    @Test
    fun `no party gives null and a clear error`() {
        val emptyParty = MockResponse(200, """{"current":[],"pending":[],"invites":[],"pings":[]}""")
        server.on("GET", USER_PATH, emptyParty, emptyParty)

        assertNull(client.currentParty("me"))
        assertThrows(PartyNotFoundException::class.java) { client.requireCurrentParty("me") }
    }

    @Test
    fun `party meta patch has the exact party shape`() {
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3, memberRevision = 4)))
        server.on("PATCH", PARTY_PATH, MockResponse(204))

        client.setPartyMeta("me", updates)

        val patch = server.requestsTo("PATCH", PARTY_PATH).single()
        val body = JsonParser.parseString(patch.body).asJsonObject
        assertEquals(setOf("revision", "config", "meta"), body.keySet())
        assertEquals(3L, body["revision"].asLong)
        assertEquals("GameSession", body["config"].asJsonObject["type"].asString)
        assertEquals("INVITE_AND_FORMER", body["config"].asJsonObject["joinability"].asString)
        assertEquals(16, body["config"].asJsonObject["max_size"].asInt)
        assertEquals(setOf("update"), body["meta"].asJsonObject.keySet())
        val update = body["meta"].asJsonObject["update"].asJsonObject
        assertEquals(setOf("Default:Key_j"), update.keySet())
        assertEquals("\"playlist_defaultsolo\"", update["Default:Key_j"].asString)
        assertEquals("application/json", patch.header("Content-Type"))
        assertEquals("Bearer $token", patch.header("Authorization"))
    }

    @Test
    fun `member meta patch uses the member revision and no meta wrapper`() {
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3, memberRevision = 4)))
        server.on("PATCH", MEMBER_PATH, MockResponse(204))

        client.setMyMemberMeta("me", updates)

        val patch = server.requestsTo("PATCH", MEMBER_PATH).single()
        val body = JsonParser.parseString(patch.body).asJsonObject
        assertEquals(setOf("delete", "revision", "update"), body.keySet())
        assertFalse(body.has("meta"))
        assertTrue(body["delete"].isJsonArray)
        assertEquals(0, body["delete"].asJsonArray.size())
        assertEquals(4L, body["revision"].asLong)
        assertEquals(setOf("Default:Key_j"), body["update"].asJsonObject.keySet())
        assertEquals("\"playlist_defaultsolo\"", body["update"].asJsonObject["Default:Key_j"].asString)
    }

    @Test
    fun `a stale party revision retries once with the fresh revision`() {
        server.on(
            "GET",
            USER_PATH,
            MockResponse(200, partyJson(revision = 3, memberRevision = 4)),
            MockResponse(200, partyJson(revision = 4, memberRevision = 4)),
        )
        server.on("PATCH", PARTY_PATH, MockResponse(400, STALE_BODY), MockResponse(204))

        client.setPartyMeta("me", updates)

        val patches = server.requestsTo("PATCH", PARTY_PATH)
        assertEquals(2, patches.size)
        assertEquals(3L, revisionOf(patches[0].body))
        assertEquals(4L, revisionOf(patches[1].body))
        assertEquals(2, server.requestsTo("GET", USER_PATH).size)
    }

    @Test
    fun `a stale member revision retries once with the fresh member revision`() {
        server.on(
            "GET",
            USER_PATH,
            MockResponse(200, partyJson(revision = 3, memberRevision = 4)),
            MockResponse(200, partyJson(revision = 3, memberRevision = 9)),
        )
        server.on("PATCH", MEMBER_PATH, MockResponse(400, STALE_BODY), MockResponse(204))

        client.setMyMemberMeta("me", updates)

        val patches = server.requestsTo("PATCH", MEMBER_PATH)
        assertEquals(2, patches.size)
        assertEquals(4L, revisionOf(patches[0].body))
        assertEquals(9L, revisionOf(patches[1].body))
    }

    @Test
    fun `a second stale answer is reported and not retried again`() {
        server.on(
            "GET",
            USER_PATH,
            MockResponse(200, partyJson(revision = 3)),
            MockResponse(200, partyJson(revision = 4)),
            MockResponse(200, partyJson(revision = 5)),
        )
        server.on("PATCH", PARTY_PATH, MockResponse(400, STALE_BODY), MockResponse(400, STALE_BODY))

        val error = assertThrows(EpicApiException::class.java) {
            client.setPartyMeta("me", updates)
        }

        assertEquals(400, error.statusCode)
        assertTrue(error.errorCode.orEmpty().contains("stale_revision"))
        assertEquals(2, server.requestsTo("PATCH", PARTY_PATH).size)
        assertEquals(2, server.requestsTo("GET", USER_PATH).size)
    }

    @Test
    fun `a different error does not retry`() {
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3)))
        server.on(
            "PATCH",
            PARTY_PATH,
            MockResponse(403, """{"errorCode":"errors.com.epicgames.common.authorization","errorMessage":"No permission"}"""),
        )

        val error = assertThrows(EpicApiException::class.java) {
            client.setPartyMeta("me", updates)
        }

        assertEquals(403, error.statusCode)
        assertEquals(1, server.requestsTo("PATCH", PARTY_PATH).size)
        assertEquals(1, server.requestsTo("GET", USER_PATH).size)
    }

    @Test
    fun `http 204 is a success`() {
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3)))
        server.on("PATCH", PARTY_PATH, MockResponse(204))

        client.patchPartyMeta(
            "party-1",
            3,
            JsonParser.parseString("""{"type":"GameSession"}""").asJsonObject,
            updates,
        )

        assertEquals(1, server.requestsTo("PATCH", PARTY_PATH).size)
    }

    @Test
    fun `malformed current is reported and not treated as no party`() {
        server.on("GET", USER_PATH, MockResponse(200, """{"current":42}"""))
        assertThrows(MalformedResponseException::class.java) { client.currentParty("me") }

        server.on("GET", USER_PATH, MockResponse(200, """{"current":[null]}"""))
        assertThrows(MalformedResponseException::class.java) { client.currentParty("me") }

        server.on("GET", USER_PATH, MockResponse(200, """{}"""))
        assertThrows(MalformedResponseException::class.java) { client.currentParty("me") }
    }

    @Test
    fun `a malformed revision or member revision is rejected`() {
        server.on(
            "GET",
            USER_PATH,
            MockResponse(
                200,
                """{"current":[{"id":"party-1","revision":"bad","members":[]}]}""",
            ),
        )
        assertThrows(MalformedResponseException::class.java) { client.currentParty("me") }

        server.on(
            "GET",
            USER_PATH,
            MockResponse(
                200,
                """{"current":[{"id":"party-1","revision":1,"members":[{"account_id":"me","revision":[]}]}]}""",
            ),
        )
        assertThrows(MalformedResponseException::class.java) { client.currentParty("me") }
    }

    @Test
    fun `a real connection without a connected field is connected`() {
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 7, memberRevision = 4)))

        val party = client.requireCurrentParty("me")

        assertTrue(party.member("me")!!.isConnected)
        assertFalse(party.member("friend")!!.isConnected)
    }

    @Test
    fun `meta values decode for display`() {
        assertEquals("playlist_defaultsolo", PartyMeta.displayValue("\"playlist_defaultsolo\""))
        assertEquals("123", PartyMeta.displayValue("123"))
        assertEquals("\"playlist_defaultsolo\"", PartyMeta.encodeString("playlist_defaultsolo"))
    }

    private fun revisionOf(body: String): Long =
        JsonParser.parseString(body).asJsonObject["revision"].asLong

    private fun partyJson(revision: Long, memberRevision: Long = 4): String = """
        {
          "current": [
            {
              "id": "party-1",
              "created_at": "2026-12-01T10:00:00.000Z",
              "updated_at": "2026-12-01T10:05:00.000Z",
              "config": {
                "type": "GameSession",
                "joinability": "INVITE_AND_FORMER",
                "discoverability": "ALL",
                "sub_type": "default",
                "max_size": 16,
                "invite_ttl": 14400,
                "squad_fill": true
              },
              "members": [
                {
                  "account_id": "me",
                  "meta": {"Default:Key_j": "\"playlist_defaultsolo\""},
                  "connections": [{
                    "id": "V2:me@prod",
                    "connected_at": "2026-12-01T10:00:00.000Z",
                    "updated_at": "2026-12-01T10:05:00.000Z",
                    "yield_leader": "V2:me@prod",
                    "revision": 1
                  }],
                  "revision": $memberRevision,
                  "role": "CAPTAIN",
                  "joined_at": "2026-12-01T10:00:00.000Z",
                  "updated_at": "2026-12-01T10:05:00.000Z"
                },
                {
                  "account_id": "friend",
                  "meta": {},
                  "connections": [],
                  "revision": 2,
                  "role": "MEMBER",
                  "joined_at": "2026-12-01T10:01:00.000Z",
                  "updated_at": "2026-12-01T10:04:00.000Z"
                }
              ],
              "applications": [],
              "meta": {
                "Default:Key_j": "\"playlist_defaultsolo\"",
                "urn:epic:cfg:party-type-id_s": "default"
              },
              "invites": [],
              "revision": $revision,
              "intentions": []
            }
          ],
          "pending": [],
          "invites": [],
          "pings": []
        }
    """.trimIndent()

    private companion object {
        const val USER_PATH = "/party/api/v1/Fortnite/user/me"
        const val PARTY_PATH = "/party/api/v1/Fortnite/parties/party-1"
        const val MEMBER_PATH = "$PARTY_PATH/members/me/meta"

        val STALE_BODY = """
            {"errorCode":"errors.com.epicgames.party.stale_revision","errorMessage":"Party revision is stale","numericErrorCode":1616,"originatingService":"party"}
        """.trimIndent()
    }
}
