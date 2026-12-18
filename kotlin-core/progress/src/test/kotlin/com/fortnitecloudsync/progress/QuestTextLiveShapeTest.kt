package com.fortnitecloudsync.progress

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

/**
 * The real shape of prod.fn-api.cc on 2026-12-18: 8,003 quests, and 4,216
 * entries carry explicit JSON null for an absent name, description or objective
 * description. The strict reader treated those nulls as malformed, so the whole
 * list read failed and every single-quest fallback read failed too.
 */
private val LIVE_BP = """
{"templateId":"quest:quest_s44_bp_br_c1_01_a",
 "name":"Place Top 40 players","description":"Place Top 40 players",
 "objectives":{"quest_s44_bp_br_c1_01_a_obj0":{
   "description":null,"hudDescription":null,"count":1,"displayStage":1,"displayMaxStage":3}},
 "tags":["QuestCategory.BR.S44.BattlePass.MarkedBullet.Drop.01"],"subtype":"None","flavorText":null}
""".trimIndent()

private val LIVE_NO_WORDS = """
{"templateId":"quest:acc_pimlico_activatehype","name":null,"description":null,
 "objectives":{"acc_pimlico_assisttoscore_01_obj0":{
   "description":null,"hudDescription":null,"count":1,"displayStage":null,"displayMaxStage":null}},
 "tags":["Quest.Acknowledgement"],"subtype":"None","flavorText":null}
""".trimIndent()

private val LIVE_COSMO = """
{"templateId":"quest:quest_cosmohound_progression_q01",
 "name":"Earn Sidekick Points with any The Bark Voyager",
 "description":"Earn Sidekick Points with any The Bark Voyager",
 "objectives":{"quest_cosmohound_progression_q01_obj0":{
   "description":"Earn Sidekick Points with any The Bark Voyager","count":1500}},
 "tags":["QuestCategory.Mimosa.CosmoHound.Progression"],"subtype":"None"}
""".trimIndent()

private val LIVE_LIST =
    """{"status":200,"data":{"quests":{"quest:quest_s44_bp_br_c1_01_a":$LIVE_BP,"quest:acc_pimlico_activatehype":$LIVE_NO_WORDS,"quest:quest_cosmohound_progression_q01":$LIVE_COSMO}}}"""

private val LIVE_SINGLE =
    """{"status":200,"data":{"templateId":"quest:quest_s44_bp_br_c1_01_a","name":"Place Top 40 players","description":"Place Top 40 players","objectives":{"quest_s44_bp_br_c1_01_a_obj0":{"description":null,"hudDescription":null,"count":1,"displayStage":1,"displayMaxStage":3}},"tags":["QuestCategory.BR.S44.BattlePass"],"subtype":"None","flavorText":null}}"""

private class LiveShapeTransport(
    private val listBody: String,
    private val singleBody: String = LIVE_SINGLE,
) : PartyTransport {
    val requests = mutableListOf<PartyRequest>()
    var singleCalls = 0

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (request.url.endsWith("/quests?lang=en")) {
            PartyResponse(200, listBody)
        } else {
            singleCalls += 1
            PartyResponse(200, singleBody)
        }
    }
}

private class ListFailsSingleBoom : PartyTransport {
    var singleCalls = 0
        private set
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        if (request.url.endsWith("/quests?lang=en")) return PartyResponse(500, "{}")
        singleCalls += 1
        throw IOException("The request to prod.fn-api.cc timed out: connect timed out.")
    }
}

class QuestTextLiveShapeTest {

    @Test
    fun a_live_shaped_list_with_null_fields_is_read_and_logged_as_carried() {
        val lines = mutableListOf<String>()
        val details = mutableListOf<String>()
        val transport = LiveShapeTransport(LIVE_LIST)
        val api = QuestTextApi(
            transport,
            log = { lines.add(it) },
            logDetail = { details.add(it) },
            listTransport = transport
        )

        assertTrue("the live-shaped list must parse", api.fetchAll())

        // The two quests with words are kept; the one with only nulls is
        // omitted without failing the answer.
        assertNotNull(api.cached("Quest:quest_s44_bp_br_c1_01_a"))
        assertNotNull(api.cached("Quest:quest_cosmohound_progression_q01"))
        assertNull(api.cached("Quest:acc_pimlico_activatehype"))
        assertEquals("Place Top 40 players", api.cached("Quest:quest_s44_bp_br_c1_01_a")!!.name)
        assertEquals(
            "",
            api.cached("Quest:quest_s44_bp_br_c1_01_a")!!
                .objectives["quest_s44_bp_br_c1_01_a_obj0"]!!.description
        )
        assertTrue(
            "the list must not be reported as carrying no quests: $lines",
            lines.contains("Quest text: the list carried 2 quests.")
        )
        assertFalse(lines.any { it.contains("carried no quests") })
        assertTrue("a good live-shaped list has no failure detail: $details", details.isEmpty())
    }

    @Test
    fun a_live_shaped_single_quest_reads_its_words_and_asks_for_gzip() {
        val transport = LiveShapeTransport(LIVE_LIST)
        val api = QuestTextApi(transport, listTransport = transport)

        val words = api.fetch("Quest:quest_s44_bp_br_c1_01_a")

        assertNotNull("a null objective description is absent text", words)
        assertEquals("Place Top 40 players", words!!.name)
        assertEquals("", words.objectives["quest_s44_bp_br_c1_01_a_obj0"]!!.description)
        val request = transport.requests.single()
        assertEquals("gzip", request.headers["Accept-Encoding"])
        assertTrue("the single quest read must opt into gzip", request.gzip)
        assertTrue(request.url.endsWith("/v1/quests/Quest:quest_s44_bp_br_c1_01_a?lang=en"))
    }

    @Test
    fun a_fallback_read_writes_the_joined_words_to_the_disk_cache() {
        val store = MemoryQuestTextStore()
        val transport = LiveShapeTransport(LIVE_LIST)
        val api = QuestTextApi(transport, listTransport = transport, store = store)
        val ids = listOf("Quest:quest_s44_bp_br_c1_01_a")

        val read = api.fetchMissing(ids)

        assertEquals(1, read)
        assertTrue("the fallback read must be saved for later opens", store.writes >= 1)
        assertNotNull(store.read()["quest_s44_bp_br_c1_01_a"])
    }

    @Test
    fun the_fallback_saves_each_finished_batch_for_later_opens() {
        val store = MemoryQuestTextStore()
        val transport = LiveShapeTransport(LIVE_LIST)
        val api = QuestTextApi(
            transport,
            listTransport = transport,
            store = store,
            batchSize = 1
        )
        val ids = listOf("Quest:quest_s44_bp_br_c1_01_a", "Quest:quest_cosmohound_progression_q01")

        assertEquals(2, api.fetchMissing(ids))

        assertEquals("one save per finished batch", 2, store.writes)
        assertNotNull(store.read()["quest_s44_bp_br_c1_01_a"])
        assertNotNull(store.read()["quest_cosmohound_progression_q01"])
    }

    @Test
    fun the_fallback_stops_after_one_connection_failure_instead_of_trying_every_id() {
        val lines = mutableListOf<String>()
        val details = mutableListOf<String>()
        val transport = ListFailsSingleBoom()
        val api = QuestTextApi(
            transport,
            log = { lines.add(it) },
            logDetail = { details.add(it) },
            listTransport = transport,
            batchSize = 2,
            batchPauseMs = 1_000L
        )

        assertFalse(api.fetchAll())
        val ids = (1..5).map { "Quest:quest_s44_fallback_$it" }
        val read = api.fetchMissing(ids)

        assertEquals(0, read)
        assertEquals("the fallback must not repeat one connection failure 5 times", 1, transport.singleCalls)
        assertTrue(
            "the cause and the stop point are in the detail lines: $details",
            details.any { it.contains("connect timed out") }
        )
        assertTrue(
            "the list HTTP failure is also in the detail lines: $details",
            details.any { it.contains("list read failed: HTTP 500") }
        )
        assertTrue(details.any { it.contains("stopped after a connection failure at request 1 of 5") })
        assertTrue(
            "the plain count line is kept: $lines",
            lines.contains("Quest text: 0 of 5 quests were read one at a time.")
        )
    }
}
