package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Audit 21 item 10: any malformed Reload rotation slot fails the whole rotation. */
class Audit21BattleRoyaleRotationTest {

    private fun body(vararg entries: String): String =
        """{"metadata":{"title":"Reload","rotation":[${entries.joinToString(",")}]}}"""

    private val validCode = """{"playlist_sunflowersolo":"playlist_springfieldsolo"}"""

    @Test
    fun malformed_rotation_entries_return_an_empty_rotation() {
        val badEntries = listOf(
            123.toString(),
            """{"duration":1200,"sub_link_codes":$validCode}""",
            """{"subtitle":"Springfield","sub_link_codes":$validCode}""",
            """{"subtitle":"Springfield","duration":-1,"sub_link_codes":$validCode}""",
            """{"subtitle":"Springfield","duration":"1200","sub_link_codes":$validCode}""",
            """{"subtitle":"Springfield","duration":1200}""",
            """{"subtitle":"Springfield","duration":1200,"sub_link_codes":{}}""",
            """{"subtitle":"Springfield","duration":1200,"sub_link_codes":{"playlist_sunflowersolo":""}}""",
            """{"subtitle":"Springfield","duration":1200,"sub_link_codes":{"playlist_sunflowersolo":123}}""",
            """{"subtitle":"Springfield","duration":1200,"sub_link_codes":{"playlist_bad":"playlist_bad"}}"""
        )
        for (bad in badEntries) {
            assertTrue(
                BattleRoyaleLinks.rotation(body(bad)).isEmpty(),
                "a malformed slot must empty the rotation: $bad"
            )
        }
    }

    @Test
    fun a_zero_duration_slot_is_valid_because_epic_sends_no_timed_rotation() {
        val entry = """{"subtitle":"Springfield","duration":0,"sub_link_codes":$validCode}"""
        val slots = BattleRoyaleLinks.rotation(body(entry))
        assertEquals(1, slots.size)
        assertEquals("Springfield", slots.single().map)
        assertEquals(0, slots.single().durationSeconds)
    }

    @Test
    fun a_valid_rotation_is_still_read() {
        val entry = """{"subtitle":"Springfield","duration":1200,"sub_link_codes":$validCode}"""
        val slots = BattleRoyaleLinks.rotation(body(entry))
        assertEquals(1, slots.size)
        assertEquals("Springfield", slots.single().map)
        assertEquals(1200, slots.single().durationSeconds)
        assertEquals("playlist_sunflowersolo", slots.single().codes.single().mnemonic)
    }
}
