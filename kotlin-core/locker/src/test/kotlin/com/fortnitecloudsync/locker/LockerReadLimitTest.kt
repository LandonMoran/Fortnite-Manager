package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val READ_ME = "0123456789abcdef0123456789abcdef"
private const val READ_TOKEN = "connect-token"

private const val GROUP_BODY =
    """{"loadouts":{},"loadoutPresets":[]}"""

private const val PROFILE_BODY =
    "{\"profileChanges\":[{\"profile\":{\"items\":{" +
        "\"AthenaCharacter:character_lethalpoison\":{" +
        "\"templateId\":\"AthenaCharacter:character_lethalpoison\"," +
        "\"itemId\":\"guid-one\",\"attributes\":{\"archived\":false},\"variants\":[]" +
        "}}}}]}"

/** One transport that keeps every request it is handed. */
private class Recorder(private val answer: (PartyRequest) -> PartyResponse) : PartyTransport {
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests += request
        return answer(request)
    }
}

/**
 * Which transport each read uses.
 *
 * The whole catalogue and the whole profile carry the long read limit; the
 * loadout group, the presets and the archive write keep the short one. The two
 * recorders stand in for the two limits, so the test fails if a big read is sent
 * on the short transport again.
 */
class LockerReadLimitTest {

    private val pageAnswer: (PartyRequest) -> PartyResponse = { request ->
        if (request.url.contains("/cosmetic-data")) {
            PartyResponse(200, """{"items":[{"templateId":"AthenaCharacter:character_one"}]}""")
        } else {
            PartyResponse(200, GROUP_BODY)
        }
    }

    @Test
    fun a_catalogue_page_uses_the_big_transport_and_never_the_small_one() {
        val small = Recorder(pageAnswer)
        val big = Recorder(pageAnswer)
        val api = LockerApi(small, { READ_TOKEN }, READ_ME, bigTransport = big)

        val read = LockerCatalog(api, sleep = { }).read()

        assertEquals(1, read.items.size)
        assertTrue("no page was sent on the big transport", big.requests.isNotEmpty())
        assertTrue(
            "a catalogue page was sent on the small transport",
            big.requests.map { it.url }.all { it.contains("/cosmetic-data") }
        )
        assertEquals("a page went out on the short limit", 0, small.requests.size)
    }

    @Test
    fun a_group_read_and_a_preset_read_keep_the_small_transport() {
        val small = Recorder { PartyResponse(200, GROUP_BODY) }
        val big = Recorder { PartyResponse(200, "{}") }
        val api = LockerApi(small, { READ_TOKEN }, READ_ME, bigTransport = big)

        LockerService(api).group()
        LockerService(api).presets()

        assertEquals(2, small.requests.size)
        assertEquals("a small read went out on the long limit", 0, big.requests.size)
    }

    @Test
    fun the_whole_profile_uses_the_big_transport_and_the_archive_write_does_not() {
        val small = Recorder { PartyResponse(200, "{}") }
        val big = Recorder { PartyResponse(200, PROFILE_BODY) }
        val profile = AthenaProfile(small, { READ_TOKEN }, READ_ME, readTransport = big)

        val items = profile.items()

        assertEquals(1, items.size)
        assertTrue("the profile did not go out on the big transport", big.requests.size == 1)
        assertTrue(big.requests.single().url.contains("QueryProfile"))
        assertEquals("the profile went out on the short limit", 0, small.requests.size)

        profile.unarchive(listOf("guid-one"))

        assertEquals("the archive write left the short transport", 1, small.requests.size)
        assertTrue(small.requests.single().url.contains("SetItemArchivedStatusBatch"))
    }

    @Test
    fun a_page_that_fails_keeps_every_page_already_read_and_says_so() {
        var calls = 0
        val big = Recorder {
            calls++
            when (calls) {
                1 -> PartyResponse(
                    200,
                    """{"items":[{"templateId":"AthenaCharacter:character_one"}],"nextToken":"page2"}"""
                )
                else -> PartyResponse(500, """{"errorCode":"internal"}""")
            }
        }
        val api = LockerApi(big, { READ_TOKEN }, READ_ME, bigTransport = big)

        val read = LockerCatalog(api, sleep = { }).readKeepingPages()

        assertEquals("the page already read was thrown away", 1, read.items.size)
        assertEquals(500, read.failedStatus)
        assertTrue(read.failed)
        assertEquals(
            "The locker service had a problem with reading what you own. " +
                "Try again in a moment. Your locker list may be short.",
            read.notice
        )
        // The sentence is plain: no id, no code, no status.
        assertFalse(read.notice.contains("_"))
        assertFalse(read.notice.contains("Athena"))
        assertFalse(read.notice.contains("500"))
    }

    @Test
    fun a_read_that_loses_the_link_keeps_its_pages_and_reports_no_status() {
        val big = Recorder { throw java.io.IOException("timeout") }
        val api = LockerApi(big, { READ_TOKEN }, READ_ME, bigTransport = big)

        val read = LockerCatalog(api, sleep = { }).readKeepingPages()

        assertEquals(0, read.items.size)
        assertEquals(0, read.failedStatus)
        assertTrue(read.failed)
        assertEquals(
            "The connection failed while reading what you own from the locker service. " +
                "Check your connection. Your locker list may be short.",
            read.notice
        )
    }
}
