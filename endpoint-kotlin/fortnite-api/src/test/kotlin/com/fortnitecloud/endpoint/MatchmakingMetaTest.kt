package com.fortnitecloud.endpoint

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MatchmakingMetaTest {

    // The real fixture from modetest/fixtures/member_record.json.
    private val realRecord = """
        {
          "MatchmakingInfo": {
            "islandSelection": {
              "island": "{\"LinkId\":\"playlist_defaultsolo\",\"playlistVersion\":-1,\"MatchmakingSettingsV2\":{\"BuildMode\":\"BR\",\"TeamSize\":1,\"SquadFill\":\"NoFill\",\"Ranked\":false,\"Region\":\"NAE\",\"bAllowJoinInProgress\":true}}",
              "timestamp": 1796967000,
              "matchmakingId": "11111111111111111111111111111111",
              "bUsingGracefulUpgrade": true
            },
            "readyStatus": "NotReady",
            "result": "None",
            "bIsEligible": true,
            "bHasOwnerStartedMM": false,
            "currentIsland": "1111-1111-1111",
            "playlistVersion": -1
          }
        }
    """.trimIndent()

    @Test
    fun `reads link and seconds timestamp from the real wrapped record`() {
        assertEquals("playlist_defaultsolo", MatchmakingMeta.linkIdOf(realRecord))
        assertEquals(1796967000L * 1000L, MatchmakingMeta.timestampMillisOf(realRecord))
    }

    @Test
    fun `reads a session id from an island JSON string`() {
        val record = JsonParser.parseString(realRecord).asJsonObject
        val info = record["MatchmakingInfo"].asJsonObject
        val selection = info["islandSelection"].asJsonObject
        val island = JsonParser.parseString(selection["island"].asString).asJsonObject
        island.add("Session", JsonParser.parseString("{\"iD\":\"session-9\"}"))
        selection.addProperty("island", island.toString())

        assertEquals("session-9", MatchmakingMeta.sessionIdOf(record.toString()))
    }

    @Test
    fun `writing keeps the real wrapper and every other field and setting`() {
        val written = MatchmakingMeta.memberInfo(
            "playlist_defaultsquad",
            "ABCDEF0123456789ABCDEF0123456789",
            1796967120L,
            realRecord,
        )
        val root = JsonParser.parseString(written).asJsonObject
        assertFalse(root.has("timestamp"))
        assertFalse(root.has("matchmakingId"))
        assertFalse(root.has("islandSelection"))
        val info = root["MatchmakingInfo"].asJsonObject
        assertEquals("NotReady", info["readyStatus"].asString)
        assertEquals("1111-1111-1111", info["currentIsland"].asString)
        assertEquals(-1, info["playlistVersion"].asInt)
        assertFalse(info.has("timestamp"))
        assertFalse(info.has("matchmakingId"))

        val selection = info["islandSelection"].asJsonObject
        assertTrue(selection["island"].isJsonPrimitive)
        assertTrue(selection["island"].asJsonPrimitive.isString)
        val island = JsonParser.parseString(selection["island"].asString).asJsonObject
        assertEquals("playlist_defaultsquad", island["LinkId"].asString)
        assertEquals(-1, island["playlistVersion"].asInt)
        val settings = island["MatchmakingSettingsV2"].asJsonObject
        assertEquals("NAE", settings["Region"].asString)
        assertEquals(1, settings["TeamSize"].asInt)
        assertEquals("NoFill", settings["SquadFill"].asString)
        assertTrue(settings["bAllowJoinInProgress"].asBoolean)

        assertEquals("ABCDEF0123456789ABCDEF0123456789", selection["matchmakingId"].asString)
        assertEquals(1796967120L, selection["timestamp"].asLong)
        assertTrue(selection["bUsingGracefulUpgrade"].asBoolean)
    }

    @Test
    fun `a new record from an empty base still has the real shape`() {
        val written = MatchmakingMeta.memberInfo(
            "playlist_defaultsolo",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            1796967000L,
        )
        val root = JsonParser.parseString(written).asJsonObject
        val info = root["MatchmakingInfo"].asJsonObject
        val selection = info["islandSelection"].asJsonObject
        val island = JsonParser.parseString(selection["island"].asString).asJsonObject
        assertEquals("playlist_defaultsolo", island["LinkId"].asString)
        assertEquals(1796967000L, selection["timestamp"].asLong)
        assertEquals("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", selection["matchmakingId"].asString)
        assertTrue(selection["bUsingGracefulUpgrade"].asBoolean)
        assertEquals("playlist_defaultsolo", MatchmakingMeta.linkIdOf(written))
        assertEquals(1796967000L * 1000L, MatchmakingMeta.timestampMillisOf(written))
    }

    @Test
    fun `valid shape requires the wrapper or legacy island selection`() {
        assertTrue(MatchmakingMeta.hasValidShape(realRecord))
        assertTrue(MatchmakingMeta.hasValidShape("""{"islandSelection":{}}"""))
        assertFalse(MatchmakingMeta.hasValidShape(null))
        assertFalse(MatchmakingMeta.hasValidShape(""))
        assertFalse(MatchmakingMeta.hasValidShape("not json"))
        assertFalse(MatchmakingMeta.hasValidShape("{}"))
        assertFalse(MatchmakingMeta.hasValidShape("""{"MatchmakingInfo":"bad"}"""))
        assertFalse(MatchmakingMeta.hasValidShape("""{"islandSelection":17}"""))
    }

    @Test
    fun `missing or broken values read as null`() {
        assertNull(MatchmakingMeta.linkIdOf(null))
        assertNull(MatchmakingMeta.linkIdOf(""))
        assertNull(MatchmakingMeta.linkIdOf("not json"))
        assertNull(MatchmakingMeta.timestampMillisOf("{}"))
        assertNull(MatchmakingMeta.sessionIdOf(null))
    }
}
