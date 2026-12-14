package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A busy locker service cannot hold the item read for minutes.
 *
 * 1.0.59: five waits of 30 seconds were allowed on each of up to 200 pages, so a
 * read could wait for hours with no cancel from the screen.
 */
class LockerWaitBudgetTest {

    /** Always 429, and it says to wait the longest time the app accepts. */
    private class AlwaysBusy : PartyTransport {
        var calls = 0
        override fun send(request: PartyRequest): PartyResponse {
            calls += 1
            return PartyResponse(429, "{}", mapOf("Retry-After" to "30"))
        }
    }

    @Test
    fun a_page_that_is_always_busy_stops_at_the_wait_budget() {
        val transport = AlwaysBusy()
        val slept = mutableListOf<Long>()
        val api = LockerApi(transport, { "TOKEN" }, "account")
        val catalog = LockerCatalog(api, sleep = { slept += it })
        val error = runCatching { catalog.read() }.exceptionOrNull()

        assertTrue("a busy service must end the read with a sentence", error is LockerException)
        assertTrue(
            "the sentence must say why: ${error?.message}",
            error?.message.orEmpty().contains("busy")
        )
        assertTrue(
            "the read waited ${slept.sum()} ms, more than the budget",
            slept.sum() <= LockerCatalog.MAX_TOTAL_WAIT_MS
        )
        assertTrue("a busy page must stop after a few tries", transport.calls <= 5)
        assertTrue(
            "the budget is far under the old worst case",
            LockerCatalog.MAX_TOTAL_WAIT_MS < 5L * 30_000L * 200L
        )
    }

    @Test
    fun a_page_that_is_not_busy_is_read_once_and_not_waited_for() {
        val transport = object : PartyTransport {
            override fun send(request: PartyRequest): PartyResponse =
                PartyResponse(200, """{"items":[{"templateId":"AthenaCharacter:cat"}]}""")
        }
        val slept = mutableListOf<Long>()
        val catalog = LockerCatalog(LockerApi(transport, { "TOKEN" }, "account"), sleep = { slept += it })
        val read = catalog.read()
        assertEquals(1, read.items.size)
        assertTrue("a working read must not sleep", slept.isEmpty())
    }
}
