package com.fortnitecloud.endpoint.party

import com.fortnitecloud.endpoint.MatchmakingMeta
import com.fortnitecloud.endpoint.MockResponse
import com.fortnitecloud.endpoint.MockServer
import com.fortnitecloud.endpoint.ServiceEndpoints
import com.fortnitecloud.endpoint.TestTokens
import com.fortnitecloud.endpoint.http.AccessTokenProvider
import com.fortnitecloud.endpoint.http.EpicLog
import com.fortnitecloud.endpoint.http.LiveSwitchRefusedException
import com.fortnitecloud.endpoint.http.LiveSwitchTimeoutException
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList

class LiveSwitchTest {

    private lateinit var server: MockServer
    private lateinit var parties: PartyClient
    private lateinit var live: LiveSwitch
    private lateinit var token: String
    private val lines = CopyOnWriteArrayList<String>()
    private var previousSink: ((String) -> Unit)? = null

    private val clock = Clock.fixed(Instant.parse("2026-12-11T05:40:00Z"), ZoneOffset.UTC)

    @BeforeEach
    fun setUp() {
        server = MockServer()
        token = TestTokens.jwt()
        parties = PartyClient(
            tokens = AccessTokenProvider { token },
            endpoints = ServiceEndpoints(partyBase = server.baseUrl),
        )
        live = LiveSwitch(
            parties = parties,
            clock = clock,
            pollInterval = Duration.ofMillis(10),
            pollTimeout = Duration.ofMillis(300),
        )
        previousSink = EpicLog.sink
        EpicLog.sink = { line -> lines += line }
    }

    @AfterEach
    fun tearDown() {
        previousSink?.let { EpicLog.sink = it }
        server.close()
    }

    @Test
    fun `a solo party is switched, left once, and comes back with the link`() {
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3)))
        server.on("PATCH", MEMBER_PATH, MockResponse(204))
        server.on("PATCH", PARTY_PATH, MockResponse(204))
        server.on("DELETE", LEAVE_PATH, MockResponse(204))
        server.on(
            "GET",
            USER_PATH,
            MockResponse(200, EMPTY_PARTY),
            MockResponse(
                200,
                partyJson(
                    revision = 1,
                    memberRevision = 1,
                    memberMatchmaking = MatchmakingMeta.memberInfo(
                        CODE,
                        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
                        seconds("2026-12-11T05:40:00.000Z"),
                    ),
                ),
            ),
        )

        val result = live.switchTo("me", CODE)

        assertEquals("party-1", result.partyId)
        assertEquals(CODE, result.linkCode)
        assertTrue(result.survived)
        assertEquals(CODE, result.memberLinkId)
        assertEquals(2, result.checks)
    }

    @Test
    fun `the member write carries the island path, a fresh id and now`() {
        scriptHappyPath()

        live.switchTo("me", CODE)

        val patch = server.requestsTo("PATCH", MEMBER_PATH).single()
        val body = JsonParser.parseString(patch.body).asJsonObject
        assertEquals(setOf("delete", "revision", "update"), body.keySet())
        assertEquals(0, body["delete"].asJsonArray.size())
        assertEquals(4L, body["revision"].asLong)
        val value = body["update"].asJsonObject[MatchmakingMeta.MEMBER_KEY].asString
        val root = JsonParser.parseString(value).asJsonObject
        val stored = root["MatchmakingInfo"].asJsonObject
        val selection = stored["islandSelection"].asJsonObject
        assertTrue(selection["island"].isJsonPrimitive)
        val island = JsonParser.parseString(selection["island"].asString).asJsonObject
        assertEquals(CODE, island["LinkId"].asString)
        assertTrue(
            selection["matchmakingId"].asString.matches(Regex("[0-9A-F]{32}")),
            "The matchmaking id is not 32 upper case hex characters.",
        )
        assertEquals(seconds("2026-12-11T05:40:00Z"), selection["timestamp"].asLong)
        assertFalse(stored.has("timestamp"))
        assertFalse(stored.has("matchmakingId"))
    }

    @Test
    fun `the party patch carries the config and the party info in one body`() {
        scriptHappyPath()

        live.switchTo("me", CODE)

        val patch = server.requestsTo("PATCH", PARTY_PATH).single()
        val body = JsonParser.parseString(patch.body).asJsonObject
        assertEquals(setOf("revision", "config", "meta"), body.keySet())
        assertEquals(3L, body["revision"].asLong)
        assertEquals("GameSession", body["config"].asJsonObject["type"].asString)
        assertEquals(16, body["config"].asJsonObject["max_size"].asInt)
        val value = body["meta"].asJsonObject["update"].asJsonObject[MatchmakingMeta.PARTY_KEY].asString
        val stored = JsonParser.parseString(value).asJsonObject
        assertEquals(CODE, stored["PartyMatchmakingInfo"].asJsonObject["linkCode"].asString)
        assertEquals(1, server.requestsTo("PATCH", PARTY_PATH).size)
    }

    @Test
    fun `the member leaves once and no party is ever deleted`() {
        scriptHappyPath()

        live.switchTo("me", CODE)

        val deletes = server.requests.filter { it.method == "DELETE" }
        assertEquals(1, deletes.size)
        assertEquals(LEAVE_PATH, deletes.single().path)
        assertEquals("Bearer $token", deletes.single().header("Authorization"))
        assertTrue(server.requestsTo("DELETE", PARTY_PATH).isEmpty())
    }

    @Test
    fun `a party of two is refused before anything is written`() {
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3, members = 2)))

        val error = assertThrows(LiveSwitchRefusedException::class.java) {
            live.switchTo("me", CODE)
        }

        assertTrue(error.message.orEmpty().contains("2 members"))
        assertTrue(server.requests.none { it.method != "GET" })
    }

    @Test
    fun `matchmaking is refused before anything is written`() {
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3, state = "Matchmaking")))

        val error = assertThrows(LiveSwitchRefusedException::class.java) {
            live.switchTo("me", CODE)
        }

        assertTrue(error.message.orEmpty().contains("Matchmaking"))
        assertTrue(server.requests.none { it.method != "GET" })
    }

    @Test
    fun `a match is refused and the member session is the proof`() {
        server.on(
            "GET",
            USER_PATH,
            MockResponse(
                200,
                partyJson(
                    revision = 3,
                    memberMatchmaking = JsonObject().apply {
                        add("MatchmakingInfo", JsonObject().apply {
                            add("islandSelection", JsonObject().apply {
                                addProperty(
                                    "island",
                                    JsonObject().apply {
                                        addProperty("LinkId", CODE)
                                        add("Session", JsonObject().apply {
                                            addProperty("iD", "session-9")
                                        })
                                    }.toString(),
                                )
                                addProperty("timestamp", 0L)
                                addProperty("matchmakingId", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")
                                addProperty("bUsingGracefulUpgrade", true)
                            })
                        })
                    }.toString(),
                ),
            ),
        )

        val error = assertThrows(LiveSwitchRefusedException::class.java) {
            live.switchTo("me", CODE)
        }

        assertTrue(error.message.orEmpty().contains("match"))
        assertTrue(server.requests.none { it.method != "GET" })
    }

    @Test
    fun `a joined in progress party is refused`() {
        server.on(
            "GET",
            USER_PATH,
            MockResponse(200, partyJson(revision = 3, joinedInProgress = "true")),
        )

        assertThrows(LiveSwitchRefusedException::class.java) { live.switchTo("me", CODE) }
        assertTrue(server.requests.none { it.method != "GET" })
    }

    @Test
    fun `a party that does not come back is reported`() {
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3)))
        server.on("PATCH", MEMBER_PATH, MockResponse(204))
        server.on("PATCH", PARTY_PATH, MockResponse(204))
        server.on("DELETE", LEAVE_PATH, MockResponse(204))
        server.on("GET", USER_PATH, *Array(100) { MockResponse(200, EMPTY_PARTY) })

        val error = assertThrows(LiveSwitchTimeoutException::class.java) {
            live.switchTo("me", CODE)
        }

        assertTrue(error.message.orEmpty().contains("did not come back"))
    }

    @Test
    fun `a link that does not survive is reported without a throw`() {
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3)))
        server.on("PATCH", MEMBER_PATH, *Array(4) { MockResponse(204) })
        server.on("PATCH", PARTY_PATH, MockResponse(204))
        server.on("DELETE", LEAVE_PATH, MockResponse(204))
        server.on(
            "GET",
            USER_PATH,
            MockResponse(200, EMPTY_PARTY),
            *Array(4) { index ->
                MockResponse(
                    200,
                    partyJson(
                        revision = 1,
                        memberRevision = 5,
                        memberMatchmaking = MatchmakingMeta.memberInfo(
                            "playlist_hypewhale",
                            "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB",
                            seconds("2026-12-11T05:41:0$index.000Z"),
                        ),
                    ),
                )
            },
        )

        val result = live.switchTo("me", CODE)

        assertFalse(result.survived)
        assertEquals("playlist_hypewhale", result.memberLinkId)
        assertEquals(3, result.retries)
    }

    @Test
    fun `a lost race is retried with the client timestamp plus one second and then holds`() {
        val clientTimestamp = "2026-12-11T05:41:00Z"
        val clientMillis = Instant.parse(clientTimestamp).toEpochMilli()
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3)))
        server.on("PATCH", MEMBER_PATH, MockResponse(204), MockResponse(204))
        server.on("PATCH", PARTY_PATH, MockResponse(204))
        server.on("DELETE", LEAVE_PATH, MockResponse(204))
        server.on(
            "GET",
            USER_PATH,
            MockResponse(200, EMPTY_PARTY),
            MockResponse(200, clientParty(clientTimestamp, memberRevision = 5)),
            MockResponse(
                200,
                partyJson(
                    revision = 2,
                    memberRevision = 6,
                    memberMatchmaking = MatchmakingMeta.memberInfo(
                        CODE,
                        "EEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEE",
                        seconds("2026-12-11T05:41:01Z"),
                    ),
                ),
            ),
        )

        val result = live.switchTo("me", CODE)

        assertTrue(result.survived)
        assertEquals(1, result.retries)
        assertEquals(3, result.checks)
        assertEquals(2, result.attempts.size)
        assertFalse(result.attempts[0].held)
        assertTrue(result.attempts[1].held)
        assertEquals(clientMillis, result.attempts[0].seenTimestampMillis)
        assertEquals(clock.millis(), result.attempts[0].writtenTimestampMillis)
        assertEquals(clientMillis + 1_000L, result.attempts[1].writtenTimestampMillis)

        val patches = server.requestsTo("PATCH", MEMBER_PATH)
        assertEquals(2, patches.size)
        assertEquals(5L, revisionOf(patches[1].body))
        assertEquals(seconds("2026-12-11T05:41:01Z"), timestampOf(patches[1].body))
        val ids = patches.map { matchmakingIdOf(it.body) }
        assertTrue(ids.all { it.matches(Regex("[0-9A-F]{32}")) })
        assertEquals(2, ids.toSet().size, "a retry write must carry a fresh matchmaking id")
        assertEquals(ids.last(), result.matchmakingId)
        assertEquals(1, server.requests.filter { it.method == "DELETE" }.size)
    }

    @Test
    fun `three failed retries stop and report that the client kept its own value`() {
        val reads = listOf(
            "2026-12-11T05:41:00Z",
            "2026-12-11T05:41:01Z",
            "2026-12-11T05:41:02Z",
            "2026-12-11T05:41:03Z",
        )
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3)))
        server.on("PATCH", MEMBER_PATH, *Array(4) { MockResponse(204) })
        server.on("PATCH", PARTY_PATH, MockResponse(204))
        server.on("DELETE", LEAVE_PATH, MockResponse(204))
        server.on(
            "GET",
            USER_PATH,
            MockResponse(200, EMPTY_PARTY),
            *reads.map { timestamp -> MockResponse(200, clientParty(timestamp)) }.toTypedArray(),
        )

        val result = live.switchTo("me", CODE)

        assertFalse(result.survived)
        assertEquals(3, result.retries)
        assertEquals(4, result.attempts.size)
        assertEquals(4, server.requestsTo("PATCH", MEMBER_PATH).size)
        assertEquals(5, result.checks)
        assertEquals(reads.map { Instant.parse(it).toEpochMilli() }, result.seenTimestampsMillis)
        assertTrue(result.message.contains("The client kept its own value"))
        assertEquals(
            listOf(
                seconds("2026-12-11T05:41:01Z"),
                seconds("2026-12-11T05:41:02Z"),
                seconds("2026-12-11T05:41:03Z"),
            ),
            server.requestsTo("PATCH", MEMBER_PATH).drop(1).map { timestampOf(it.body) },
        )
        assertEquals(1, server.requests.filter { it.method == "DELETE" }.size)
    }

    @Test
    fun `the first poll that holds the value is not retried`() {
        scriptHappyPath()

        val result = live.switchTo("me", CODE)

        assertTrue(result.survived)
        assertEquals(0, result.retries)
        assertEquals(1, result.attempts.size)
        assertTrue(result.attempts.single().held)
        assertEquals(1, server.requestsTo("PATCH", MEMBER_PATH).size)
        assertEquals(clock.millis(), result.attempts.single().writtenTimestampMillis)
        assertEquals(clock.millis(), result.seenTimestampsMillis.single())
    }

    @Test
    fun `a stale member revision retries once with the fresh one`() {
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3, memberRevision = 4)))
        server.on("PATCH", MEMBER_PATH, MockResponse(400, STALE_BODY), MockResponse(204))
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3, memberRevision = 9)))
        server.on("PATCH", PARTY_PATH, MockResponse(204))
        server.on("DELETE", LEAVE_PATH, MockResponse(204))
        server.on(
            "GET",
            USER_PATH,
            MockResponse(200, EMPTY_PARTY),
            MockResponse(
                200,
                partyJson(
                    revision = 1,
                    memberMatchmaking = MatchmakingMeta.memberInfo(
                        CODE,
                        "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC",
                        seconds("2026-12-11T05:40:00.000Z"),
                    ),
                ),
            ),
        )

        val result = live.switchTo("me", CODE)

        val patches = server.requestsTo("PATCH", MEMBER_PATH)
        assertEquals(2, patches.size)
        assertEquals(4L, revisionOf(patches[0].body))
        assertEquals(9L, revisionOf(patches[1].body))
        assertTrue(result.survived)
    }

    @Test
    fun `a stale member revision uses the fresh party for the party patch and leave`() {
        val freshPath = "/party/api/v1/Fortnite/parties/party-2"
        val fresh = freshParty(id = "party-2", revision = 7, memberRevision = 9)
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 5, memberRevision = 4)))
        server.on("PATCH", MEMBER_PATH, MockResponse(400, STALE_BODY))
        server.on("GET", USER_PATH, MockResponse(200, fresh))
        server.on("PATCH", "$freshPath/members/me/meta", MockResponse(204))
        server.on("PATCH", freshPath, MockResponse(204))
        server.on("DELETE", "$freshPath/members/me", MockResponse(204))
        server.on(
            "GET",
            USER_PATH,
            MockResponse(200, EMPTY_PARTY),
            MockResponse(
                200,
                freshParty(
                    id = "party-3",
                    revision = 1,
                    memberRevision = 1,
                    memberMatchmaking = MatchmakingMeta.memberInfo(
                        CODE,
                        "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC",
                        seconds("2026-12-11T05:40:00.000Z"),
                    ),
                ),
            ),
        )

        val result = live.switchTo("me", CODE)

        val partyPatch = server.requestsTo("PATCH", freshPath).single()
        val body = JsonParser.parseString(partyPatch.body).asJsonObject
        assertEquals(7L, body["revision"].asLong)
        assertEquals(8, body["config"].asJsonObject["max_size"].asInt)
        assertEquals(1, server.requestsTo("DELETE", "$freshPath/members/me").size)
        assertTrue(server.requestsTo("PATCH", PARTY_PATH).isEmpty())
        assertTrue(server.requestsTo("DELETE", LEAVE_PATH).isEmpty())
        assertEquals("party-2", result.partyId)
        assertTrue(result.survived)
    }

    @Test
    fun `a stale party revision uses the fresh party for leave and the result`() {
        val freshPath = "/party/api/v1/Fortnite/parties/party-2"
        val fresh = freshParty(id = "party-2", revision = 7, memberRevision = 9)
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 5, memberRevision = 4)))
        server.on("PATCH", MEMBER_PATH, MockResponse(204))
        server.on("PATCH", PARTY_PATH, MockResponse(400, STALE_BODY))
        server.on("GET", USER_PATH, MockResponse(200, fresh))
        server.on("PATCH", freshPath, MockResponse(204))
        server.on("DELETE", "$freshPath/members/me", MockResponse(204))
        server.on(
            "GET",
            USER_PATH,
            MockResponse(200, EMPTY_PARTY),
            MockResponse(
                200,
                freshParty(
                    id = "party-3",
                    revision = 1,
                    memberRevision = 1,
                    memberMatchmaking = MatchmakingMeta.memberInfo(
                        CODE,
                        "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC",
                        seconds("2026-12-11T05:40:00.000Z"),
                    ),
                ),
            ),
        )

        val result = live.switchTo("me", CODE)

        val partyPatch = server.requestsTo("PATCH", freshPath).single()
        val body = JsonParser.parseString(partyPatch.body).asJsonObject
        assertEquals(7L, body["revision"].asLong)
        assertEquals(8, body["config"].asJsonObject["max_size"].asInt)
        assertEquals(1, server.requestsTo("DELETE", "$freshPath/members/me").size)
        assertTrue(server.requestsTo("DELETE", LEAVE_PATH).isEmpty())
        assertEquals("party-2", result.partyId)
        assertTrue(result.survived)
    }

    @Test
    fun `a malformed member matchmaking meta is refused before anything is written`() {
        val badValues = listOf<com.google.gson.JsonElement>(
            com.google.gson.JsonPrimitive("not json"),
            com.google.gson.JsonPrimitive("{}"),
            com.google.gson.JsonPrimitive("""{"MatchmakingInfo":"bad"}"""),
            com.google.gson.JsonPrimitive(17),
        )
        badValues.forEach { bad ->
            val body = partyJson(
                revision = 3,
                extraMemberMeta = JsonObject().apply {
                    add(MatchmakingMeta.MEMBER_KEY, bad)
                },
            )
            server.on("GET", USER_PATH, MockResponse(200, body))

            val error = assertThrows(LiveSwitchRefusedException::class.java) {
                live.switchTo("me", CODE)
            }

            assertTrue(error.message.orEmpty().contains("malformed"))
            assertTrue(server.requests.none { it.method != "GET" })
        }

        val nullBody = partyJson(revision = 3).replace(
            "\"meta\":{}",
            "\"meta\":{\"${MatchmakingMeta.MEMBER_KEY}\":null}",
        )
        server.on("GET", USER_PATH, MockResponse(200, nullBody))
        val error = assertThrows(LiveSwitchRefusedException::class.java) {
            live.switchTo("me", CODE)
        }
        assertTrue(error.message.orEmpty().contains("malformed"))
        assertTrue(server.requests.none { it.method != "GET" })
    }

    @Test
    fun `a legacy member matchmaking shape is accepted`() {
        val legacy = """{"islandSelection":{"island":"{\"LinkId\":\"playlist_defaultsolo\"}","timestamp":1796967000}}"""
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3, memberMatchmaking = legacy)))
        server.on("PATCH", MEMBER_PATH, MockResponse(204))
        server.on("PATCH", PARTY_PATH, MockResponse(204))
        server.on("DELETE", LEAVE_PATH, MockResponse(204))
        server.on(
            "GET",
            USER_PATH,
            MockResponse(200, EMPTY_PARTY),
            MockResponse(
                200,
                partyJson(
                    revision = 1,
                    memberRevision = 1,
                    memberMatchmaking = MatchmakingMeta.memberInfo(
                        CODE,
                        "DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDD",
                        seconds("2026-12-11T05:40:00.000Z"),
                    ),
                ),
            ),
        )

        val result = live.switchTo("me", CODE)

        assertTrue(result.survived)
        assertEquals(1, server.requestsTo("PATCH", MEMBER_PATH).size)
    }

    @Test
    fun `an empty link code is refused before the network`() {
        assertThrows(IllegalArgumentException::class.java) { live.switchTo("me", " ") }
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun `no token appears in a log line on the switch`() {
        scriptHappyPath()

        live.switchTo("me", CODE)

        assertTrue(lines.isNotEmpty())
        lines.forEach { line ->
            assertFalse(line.contains(token), "A log line leaked the token: $line")
        }
    }

    private fun scriptHappyPath() {
        server.on("GET", USER_PATH, MockResponse(200, partyJson(revision = 3)))
        server.on("PATCH", MEMBER_PATH, MockResponse(204))
        server.on("PATCH", PARTY_PATH, MockResponse(204))
        server.on("DELETE", LEAVE_PATH, MockResponse(204))
        server.on(
            "GET",
            USER_PATH,
            MockResponse(200, EMPTY_PARTY),
            MockResponse(
                200,
                partyJson(
                    revision = 1,
                    memberRevision = 1,
                    memberMatchmaking = MatchmakingMeta.memberInfo(
                        CODE,
                        "DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDD",
                        seconds("2026-12-11T05:40:00.000Z"),
                    ),
                ),
            ),
        )
    }

    private fun revisionOf(body: String): Long =
        JsonParser.parseString(body).asJsonObject["revision"].asLong

    private fun timestampOf(body: String): Long {
        val update = JsonParser.parseString(body).asJsonObject["update"].asJsonObject
        val value = update[MatchmakingMeta.MEMBER_KEY].asString
        val info = JsonParser.parseString(value).asJsonObject["MatchmakingInfo"].asJsonObject
        return info["islandSelection"].asJsonObject["timestamp"].asLong
    }

    private fun matchmakingIdOf(body: String): String {
        val update = JsonParser.parseString(body).asJsonObject["update"].asJsonObject
        val value = update[MatchmakingMeta.MEMBER_KEY].asString
        val info = JsonParser.parseString(value).asJsonObject["MatchmakingInfo"].asJsonObject
        return info["islandSelection"].asJsonObject["matchmakingId"].asString
    }

    private fun seconds(text: String): Long = Instant.parse(text).epochSecond

    private fun clientParty(
        timestamp: String,
        revision: Long = 1,
        memberRevision: Long = 5,
    ): String = partyJson(
        revision = revision,
        memberRevision = memberRevision,
        memberMatchmaking = MatchmakingMeta.memberInfo(
            "playlist_hypewhale",
            "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB",
            seconds(timestamp),
        ),
    )

    private fun freshParty(
        id: String,
        revision: Long,
        memberRevision: Long = 4,
        memberMatchmaking: String? = null,
    ): String = partyJson(
        revision = revision,
        memberRevision = memberRevision,
        memberMatchmaking = memberMatchmaking,
    ).replace("\"id\":\"party-1\"", "\"id\":\"$id\"")
        .replace("\"max_size\":16", "\"max_size\":8")

    private fun partyJson(
        revision: Long,
        memberRevision: Long = 4,
        state: String = "BattleRoyaleView",
        joinedInProgress: String = "false",
        members: Int = 1,
        memberMatchmaking: String? = null,
        extraMemberMeta: JsonObject? = null,
    ): String {
        val me = JsonObject().apply {
            addProperty("account_id", "me")
            add(
                "meta",
                JsonObject().apply {
                    memberMatchmaking?.let { addProperty(MatchmakingMeta.MEMBER_KEY, it) }
                    extraMemberMeta?.entrySet()?.forEach { (key, value) -> add(key, value) }
                },
            )
            add("connections", JsonParser.parseString("""[{"id":"conn-1","connected":true}]"""))
            addProperty("revision", memberRevision)
            addProperty("role", "CAPTAIN")
        }
        val memberList = JsonArray().apply {
            add(me)
            if (members > 1) {
                add(
                    JsonObject().apply {
                        addProperty("account_id", "friend")
                        add("meta", JsonObject())
                        add("connections", JsonParser.parseString("[]"))
                        addProperty("revision", 2)
                        addProperty("role", "MEMBER")
                    },
                )
            }
        }
        val party = JsonObject().apply {
            addProperty("id", "party-1")
            add(
                "config",
                JsonObject().apply {
                    addProperty("type", "GameSession")
                    addProperty("joinability", "INVITE_AND_FORMER")
                    addProperty("discoverability", "ALL")
                    addProperty("sub_type", "default")
                    addProperty("max_size", 16)
                    addProperty("invite_ttl", 14400)
                },
            )
            add("members", memberList)
            add(
                "meta",
                JsonObject().apply {
                    addProperty("Default:PartyState_s", state)
                    addProperty("Default:PartyIsJoinedInProgress_b", joinedInProgress)
                },
            )
            add("applications", JsonArray())
            add("invites", JsonArray())
            addProperty("revision", revision)
            add("intentions", JsonArray())
        }
        return JsonObject().apply {
            add("current", JsonArray().apply { add(party) })
            add("pending", JsonArray())
            add("invites", JsonArray())
            add("pings", JsonArray())
        }.let { Gson().toJson(it) }
    }

    private companion object {
        const val CODE = "1234-5678-9012"
        const val USER_PATH = "/party/api/v1/Fortnite/user/me"
        const val PARTY_PATH = "/party/api/v1/Fortnite/parties/party-1"
        const val MEMBER_PATH = "$PARTY_PATH/members/me/meta"
        const val LEAVE_PATH = "$PARTY_PATH/members/me"

        const val EMPTY_PARTY = """{"current":[],"pending":[],"invites":[],"pings":[]}"""

        val STALE_BODY = """
            {"errorCode":"errors.com.epicgames.party.stale_revision","errorMessage":"Party revision is stale","numericErrorCode":1616,"originatingService":"party"}
        """.trimIndent()
    }
}
