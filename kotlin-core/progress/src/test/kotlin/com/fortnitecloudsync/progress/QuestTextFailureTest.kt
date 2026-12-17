package com.fortnitecloudsync.progress

import com.fortnitecloud.http.TimeoutPolicy
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private const val ONE_QUEST = "quest_s44_bp_br_c2_02"

private val ONE_TEXT = """
{"status":200,"data":{"templateId":"quest:$ONE_QUEST",
 "name":"Emote near Wall Wardens","description":"Emote near Wall Warden Peely or Brite Warden",
 "objectives":{"${ONE_QUEST}_obj0":{"description":"Emote near Wall Wardens","count":1}},
 "tags":["Season44"],"subtype":"None"}}
""".trimIndent()

private class BoomTransport(private val message: String) : PartyTransport {
    var calls = 0
        private set

    override fun send(request: PartyRequest): PartyResponse {
        calls += 1
        throw IOException(message)
    }
}

private class RateLimitedTransport : PartyTransport {
    var listCalls = 0
        private set
    val singleUrls = mutableListOf<String>()

    override fun send(request: PartyRequest): PartyResponse {
        if (request.url.endsWith("/quests?lang=en")) {
            listCalls += 1
            return PartyResponse(500, "{}")
        }
        singleUrls += request.url
        return when (singleUrls.size) {
            1, 2 -> PartyResponse(200, ONE_TEXT)
            3 -> PartyResponse(429, "{}", mapOf("Retry-After" to "30"))
            else -> PartyResponse(200, ONE_TEXT)
        }
    }
}

private val ONE_LIST = """
{"data":{"quests":{"quest:quest_s44_bp_br_c2_02":{
 "name":"Emote near Wall Wardens","description":"Emote near Wall Warden Peely or Brite Warden",
 "objectives":{"quest_s44_bp_br_c2_02_obj0":{"description":"Emote near Wall Wardens","count":1}},
 "tags":["Season44"],"subtype":"None"}}}}
""".trimIndent()

private class ListRateLimitedTransport : PartyTransport {
    var listCalls = 0
        private set
    var singleCalls = 0
        private set

    override fun send(request: PartyRequest): PartyResponse {
        if (request.url.endsWith("/quests?lang=en")) {
            listCalls += 1
            return if (listCalls == 1) {
                PartyResponse(429, "{}", mapOf("Retry-After" to "30"))
            } else {
                PartyResponse(200, ONE_LIST)
            }
        }
        singleCalls += 1
        return PartyResponse(500, "{}")
    }
}

private class CountingStore : QuestTextStore {
    var reads = 0
        private set
    var writes = 0
        private set
    private var saved: Map<String, QuestText> = emptyMap()

    override fun read(): Map<String, QuestText> {
        reads += 1
        return saved
    }

    override fun write(texts: Map<String, QuestText>) {
        writes += 1
        saved = texts
    }
}

/** The phone failure: a failed list read lost its reason, and the fallback flooded the service. */
class QuestTextFailureTest {

    @Test
    fun the_quest_list_keeps_its_own_longer_timeout() {
        // The shared client keeps 30 seconds for small calls. The 9.4 MB list
        // (about 0.5 MB gzipped) needs the old dedicated wait back.
        assertTrue(
            "the list read timeout must be longer than the shared one",
            QuestTransport.TIMEOUT_POLICY.readMs > TimeoutPolicy.DEFAULT.readMs
        )
        assertTrue(
            "the list read timeout must still be at least 120 seconds",
            QuestTransport.READ_TIMEOUT_MS >= 120_000L
        )
        assertTrue(
            "the total list call limit must cover a full read",
            QuestTransport.TIMEOUT_POLICY.callMs >= QuestTransport.TIMEOUT_POLICY.readMs
        )
    }

    @Test
    fun a_failed_list_keeps_its_plain_line_and_logs_the_reason() {
        val transport = BoomTransport("connection reset by peer")
        val lines = mutableListOf<String>()
        val details = mutableListOf<String>()
        val api = QuestTextApi(
            transport,
            log = { lines.add(it) },
            logDetail = { details.add(it) },
            listTransport = transport
        )

        assertFalse(api.fetchAll())

        assertTrue(lines.contains("Quest text: the list did not answer."))
        assertTrue(
            "the copied reason is missing: $details",
            details.any { it.contains("connection reset by peer") }
        )
    }

    @Test
    fun a_failed_single_quest_logs_the_reason_only_once() {
        val transport = BoomTransport("socket timed out")
        val details = mutableListOf<String>()
        val api = QuestTextApi(
            transport,
            logDetail = { details.add(it) },
            listTransport = transport
        )

        assertNull(api.fetch("Quest:quest_one"))
        assertNull(api.fetch("Quest:quest_one"))

        assertEquals(1, transport.calls)
        assertEquals(
            "the same failure was logged more than once: $details",
            1,
            details.count { it.contains("socket timed out") }
        )
    }

    @Test
    fun a_429_stops_the_fallback_and_it_resumes_after_retry_after() {
        var now = 1_000_000L
        val transport = RateLimitedTransport()
        val lines = mutableListOf<String>()
        val details = mutableListOf<String>()
        val api = QuestTextApi(
            transport,
            log = { lines.add(it) },
            logDetail = { details.add(it) },
            listTransport = transport,
            batchSize = 20,
            clock = { now }
        )
        val ids = (1..10).map { "Quest:quest_fallback_$it" }

        assertFalse(api.fetchAll())
        val first = api.fetchMissing(ids)

        assertEquals("only the two before the 429 are kept", 2, first)
        assertEquals("the fallback must stop on the first 429", 3, transport.singleUrls.size)
        assertNotNull(api.cached(ids[0]))
        assertNotNull(api.cached(ids[1]))
        assertNull(api.cached(ids[2]))
        assertTrue("the pause was not said: $lines", lines.any { it.contains("asked to wait") })
        assertTrue("the 429 reason is missing: $details", details.any { it.contains("HTTP 429") })
        assertTrue(api.isRateLimited())

        // Before the wait is over, nothing new is sent.
        assertEquals(0, api.fetchMissing(ids))
        assertEquals(3, transport.singleUrls.size)

        now += 31_000L
        val rest = api.fetchMissing(ids)
        assertEquals("the remaining quests are read after the wait", 8, rest)
        assertEquals(11, transport.singleUrls.size)
        for (id in ids) assertNotNull(api.cached(id))
    }

    @Test
    fun a_list_429_holds_the_fallback_and_the_list_retry_until_retry_after() {
        var now = 1_000_000L
        val transport = ListRateLimitedTransport()
        val api = QuestTextApi(
            transport,
            listTransport = transport,
            log = {},
            listRetryMs = 1_000L,
            clock = { now }
        )
        assertFalse(api.fetchAll())
        assertTrue(api.isRateLimited())
        assertEquals("a 429 list read must block the single-quest fallback", 0, api.fetchMissing(listOf("Quest:quest_s44_bp_br_c2_02")))
        assertEquals(0, transport.singleCalls)

        // The list retry window has passed, but the server wait has not.
        now += 2_000L
        assertFalse(api.fetchAll())
        assertEquals("the list must not retry before Retry-After", 1, transport.listCalls)

        now += 30_000L
        assertTrue(api.fetchAll())
        assertEquals(2, transport.listCalls)
        assertNotNull(api.cached("Quest:quest_s44_bp_br_c2_02"))
    }

    @Test
    fun a_failed_list_still_answers_from_the_saved_words() {
        val saved = QuestText(
            name = "Saved name",
            description = "Saved words",
            objectives = mapOf("obj" to QuestObjective("obj", "Saved words", 4)),
            tags = emptyList(),
            subtype = ""
        )
        val store = CountingStore()
        store.write(mapOf("quest_saved" to saved))
        val transport = BoomTransport("offline")
        val api = QuestTextApi(transport, listTransport = transport, store = store)

        assertFalse(api.fetchAll())

        assertEquals("Saved words", api.cached("Quest:quest_saved")?.description)
        assertTrue(api.fromStore("Quest:quest_saved"))
    }

    @Test
    fun preload_reads_the_saved_words_once_off_the_main_thread() {
        val store = CountingStore()
        val api = QuestTextApi(BoomTransport("unused"), store = store)

        api.preload()
        api.preload()
        api.cached("Quest:quest_saved")

        assertEquals(1, store.reads)
    }
}
