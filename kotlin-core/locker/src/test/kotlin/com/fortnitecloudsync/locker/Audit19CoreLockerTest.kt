package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private class LockerAnswer(private val body: String) : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, body)
}

class Audit19CoreLockerTest {

    @Test
    fun a_page_with_a_malformed_item_fails_the_whole_page() {
        val bodies = listOf(
            """{"cosmeticItems":[123]}""",
            """{"cosmeticItems":[{"templateId":""}]}""",
            """{"cosmeticItems":[{"variants":[]}]}""",
            """{"cosmeticItems":[{"templateId":"AthenaCharacter:ok"},["bad"]]}"""
        )
        for (body in bodies) {
            try {
                LockerCatalog.parsePage(body)
                fail("a malformed item entry was accepted: $body")
            } catch (e: LockerException) {
                assertEquals(LockerCatalog.PAGE_UNREADABLE, e.speakable)
            }
        }
    }

    @Test
    fun a_repeated_page_token_marks_the_read_as_partial() {
        val page = """{"items":[{"templateId":"AthenaCharacter:character_one"}],"nextToken":"same"}"""
        val api = LockerApi(LockerAnswer(page), { "TOKEN" }, "account")
        val read = LockerCatalog(api, sleep = { }).read()

        assertTrue("a repeated page token is not marked partial", read.stoppedEarly)
        assertEquals(1, read.items.size)
        assertEquals(CatalogRead.PARTIAL, read.notice)
    }
}
