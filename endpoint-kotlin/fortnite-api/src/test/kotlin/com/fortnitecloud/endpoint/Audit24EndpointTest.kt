package com.fortnitecloud.endpoint

import com.fortnitecloud.endpoint.http.intOrNull
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/** Audit 24 items 3, 4 and 9. */
class Audit24EndpointTest {

    private fun storedTimestamp(value: String): Long? =
        MatchmakingMeta.timestampMillisOf(
            """{"MatchmakingInfo":{"islandSelection":{"timestamp":$value}}}"""
        )

    @Test
    fun `fractional or out-of-range timestamps read as null`() {
        assertNull(storedTimestamp("1.5"))
        assertNull(storedTimestamp("99999999999999999999"))
        assertNull(storedTimestamp("-9223372036854775808"))
        assertEquals(1_796_967_000_000L, storedTimestamp("1796967000"))
    }

    @Test
    fun `malformed present inner fields are refused instead of rebuilt`() {
        val bad = listOf(
            """{"MatchmakingInfo":{"islandSelection":"bad"}}""",
            """{"MatchmakingInfo":{"islandSelection":{"island":"not json"}}}""",
            """{"MatchmakingInfo":{"islandSelection":{"island":5}}}""",
            """{"islandSelection":5}""",
            """{"MatchmakingInfo":"bad"}""",
        )
        for (value in bad) {
            assertFalse(MatchmakingMeta.hasValidShape(value), value)
            assertThrows(IllegalArgumentException::class.java) {
                MatchmakingMeta.memberInfo(
                    "playlist_defaultsolo",
                    "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
                    1_796_967_000L,
                    value,
                )
            }
        }
    }

    @Test
    fun `an integer outside Int range reads as null`() {
        val json = JsonParser.parseString(
            """{"ok":7,"big":4294967296,"fraction":1.5,"text":"7"}"""
        ).asJsonObject
        assertEquals(7, json.intOrNull("ok"))
        assertNull(json.intOrNull("big"))
        assertNull(json.intOrNull("fraction"))
        assertNull(json.intOrNull("text"))
        assertNull(json.intOrNull("missing"))
    }
}
