package com.fortnitecloudsync.service

import com.fortnitecloudsync.data.AppSettings
import com.fortnitecloudsync.data.AppSettingsStore
import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.eosparties.PartyInfo
import com.fortnitecloudsync.eosparties.PartyMember
import com.fortnitecloudsync.eosparties.PartyState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class SessionSettingsStore(var settings: AppSettings = AppSettings.DEFAULT) : AppSettingsStore {
    override fun read(): AppSettings = settings
    override fun write(settings: AppSettings) {
        this.settings = settings
    }
}

private class FakeLinkControl(var startResult: Boolean = true) : LinkControl {
    var started = 0
    var stopped = 0
    override suspend fun start(): Boolean {
        started += 1
        return startResult
    }

    override fun stop() {
        stopped += 1
    }
}

private fun partyOf(count: Int): PartyState {
    val members = (1..count).map { PartyMember("id$it", "Player $it", emptyList()) }
    return PartyState(
        party = PartyInfo(
            id = "party-1",
            leaderId = "id1",
            memberIds = members.map { it.accountId },
            chatConversationId = "",
            members = members
        ),
        invites = emptyList(),
        joinRequests = emptyList()
    )
}

class PartyLinkSessionTest {

    @Before
    fun reset() {
        PartyLink.clear()
        SessionLog.clear()
    }

    @Test
    fun the_interval_is_short_with_the_screen_open_and_long_without_it() {
        val session = PartyLinkSession(read = { LinkRead.Party(partyOf(1)) })
        assertEquals(15_000L, session.intervalMs(screenOpen = true))
        assertEquals(60_000L, session.intervalMs(screenOpen = false))
        assertEquals(PartyLinkSession.FAST_MS, session.intervalMs(true))
        assertEquals(PartyLinkSession.SLOW_MS, session.intervalMs(false))
    }

    @Test
    fun two_callers_get_one_loop() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val session = PartyLinkSession(
            read = { LinkRead.Party(partyOf(2)) },
            wait = { gate.await() }
        )
        assertTrue(session.start(this))
        assertFalse("the second caller reused the loop", session.start(this))
        withTimeout(2_000) {
            while (session.reads == 0) delay(10)
        }
        assertEquals(1, session.reads)
        assertTrue(session.running())
        session.stop()
    }

    @Test
    fun a_failed_read_is_logged_and_never_says_no_party() {
        val notices = mutableListOf<String>()
        val logs = mutableListOf<Pair<String, String?>>()
        val session = PartyLinkSession(
            read = { LinkRead.Failed("The party service is not answering.", "HTTP 500") },
            notice = { notices.add(it) },
            log = { plain, detail -> logs.add(plain to detail) }
        )
        runBlocking { session.pollOnce() }

        assertEquals(LinkNotice.FAILED, notices.single())
        assertNotEquals(LinkNotice.NOT_IN_PARTY, notices.single())
        assertEquals(1, logs.size)
        assertEquals("HTTP 500", logs.single().second)
        assertNull("a failed read is not a party", PartyLink.party.value)
    }

    @Test
    fun before_any_read_the_notice_says_reading_not_no_party() {
        assertEquals(LinkNotice.READING, LinkNotice.text(null))
        assertNotEquals(LinkNotice.NOT_IN_PARTY, LinkNotice.READING)
        assertEquals(LinkNotice.READING, LinkNotice.current(null, ""))
        // A real answer with no party keeps its own sentence.
        assertEquals(LinkNotice.NOT_IN_PARTY, LinkNotice.text(PartyState.NONE))
        assertEquals(LinkNotice.NOT_IN_PARTY, LinkNotice.current(PartyState.NONE, ""))
        // A failed read keeps the failure sentence, not the checking sentence.
        assertEquals(LinkNotice.FAILED, LinkNotice.current(null, "The party service is not answering."))
    }

    @Test
    fun the_notice_changes_when_the_party_changes() {
        var state = partyOf(2)
        val notices = mutableListOf<String>()
        val session = PartyLinkSession(
            read = { LinkRead.Party(state) },
            notice = { notices.add(it) }
        )
        runBlocking {
            session.pollOnce()
            state = PartyState.NONE
            session.pollOnce()
        }
        assertEquals(
            listOf(
                "Party link on. In a party with 2 players.",
                "Party link on. Not in a party."
            ),
            notices
        )
    }

    @Test
    fun one_player_is_said_as_one_player() {
        val notices = mutableListOf<String>()
        val session = PartyLinkSession(
            read = { LinkRead.Party(partyOf(1)) },
            notice = { notices.add(it) }
        )
        runBlocking { session.pollOnce() }
        assertEquals("Party link on. In a party with 1 player.", notices.single())
    }

    @Test
    fun a_resume_rebuilds_a_dead_session() {
        var dead = true
        val notices = mutableListOf<String>()
        val session = PartyLinkSession(
            read = {
                if (dead) LinkRead.Failed("The party service is not answering.", "timeout")
                else LinkRead.Party(partyOf(3))
            },
            notice = { notices.add(it) }
        )
        runBlocking {
            session.pollOnce()
            assertEquals(LinkNotice.FAILED, notices.last())
            dead = false
            session.resume()
        }
        assertEquals("Party link on. In a party with 3 players.", notices.last())
        assertEquals(2, session.reads)
    }

    @Test
    fun a_failed_read_waits_longer_each_time() = runBlocking {
        val waits = mutableListOf<Long>()
        val session = PartyLinkSession(
            read = { LinkRead.Failed("The party service is not answering.", "HTTP 500") },
            wait = {
                waits.add(it)
                if (waits.size >= 3) throw CancellationException("enough")
            }
        )
        session.start(this)
        withTimeout(2_000) {
            while (waits.size < 3) delay(10)
        }
        assertEquals(listOf(5_000L, 10_000L, 20_000L), waits)
        session.stop()
    }

    @Test
    fun the_switch_stops_the_service() = runBlocking {
        val store = SessionSettingsStore()
        val control = FakeLinkControl()
        val switch = PartyLinkSwitch(store, control)

        assertEquals(PartyLinkSwitch.OFF, switch.set(false))
        assertEquals(1, control.stopped)
        assertEquals(0, control.started)
        assertFalse(store.read().partyLinkOn)

        assertEquals(PartyLinkSwitch.ON, switch.set(true))
        assertEquals(1, control.started)
        assertTrue(store.read().partyLinkOn)
    }

    @Test
    fun a_start_that_did_not_run_never_says_on_and_puts_the_switch_back() = runBlocking {
        val store = SessionSettingsStore()
        val control = FakeLinkControl(startResult = false)
        val switch = PartyLinkSwitch(store, control)

        assertEquals(PartyLinkSwitch.START_FAILED, switch.set(true))
        assertEquals(1, control.started)
        assertFalse("the saved switch still claims the link is on", store.read().partyLinkOn)
    }

    @Test
    fun a_refused_permission_writes_the_log_line() {
        LinkService.onNotificationAnswer(false)
        assertEquals(
            listOf(LinkService.NOTIFICATIONS_OFF),
            SessionLog.all().map { it.substringAfter("] ") }
        )
    }

    @Test
    fun a_granted_permission_writes_nothing() {
        LinkService.onNotificationAnswer(true)
        assertTrue(SessionLog.all().isEmpty())
    }
}
