package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * A creator is a name or nothing, and a record with no title does not read its
 * own mnemonic out. An account id is never said aloud.
 */
class CreatorNameTest {

    private fun named(body: String): ModeResult? = ModeSearch(
        transport = FakeTransport { DiscoveryResponse(200, body) },
        accessToken = Fixtures.USER_TOKEN,
        discoveryAccessToken = Fixtures.DISCOVERY_TOKEN,
        accountId = Fixtures.ACCOUNT_ID
    ).named("playlist_forbiddenfruitnobuildbrsolo")


    @Test
    fun a_record_with_a_creator_name_keeps_it() {
        val record = named(
            """{"code":"playlist_forbiddenfruitnobuildbrsolo","mnemonic":"playlist_forbiddenfruitnobuildbrsolo",""" +
                """"metadata":{"title":"Blitz Royale"},"creatorName":"Epic Games",""" +
                """"accountId":"0123456789abcdef0123456789abcdef"}"""
        )
        assertEquals("Epic Games", record?.creator)
    }

    @Test
    fun a_record_with_only_an_account_id_has_no_creator_name() {
        val record = named(
            """{"code":"playlist_forbiddenfruitnobuildbrsolo","mnemonic":"playlist_forbiddenfruitnobuildbrsolo",""" +
                """"metadata":{"title":"Blitz Royale"},""" +
                """"accountId":"0123456789abcdef0123456789abcdef"}"""
        )
        assertEquals("", record?.creator)
        assertFalse(record?.creator?.contains("0123") == true)
    }

    @Test
    fun a_record_with_no_title_never_reads_its_mnemonic() {
        val record = named(
            """{"code":"playlist_unknownthing_solo","mnemonic":"playlist_unknownthing_solo"}"""
        )
        // A curated name is a fact; the mnemonic is a code and is never spoken.
        assertTrue(record?.title != "playlist_unknownthing_solo")
        assertFalse(record?.title?.contains("unknownthing") == true, "the mnemonic was read out")
        assertFalse(record?.title?.contains("forbiddenfruit") == true)
    }
}
