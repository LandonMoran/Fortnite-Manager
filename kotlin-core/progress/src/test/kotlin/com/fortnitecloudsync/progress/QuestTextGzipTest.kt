package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.zip.GZIPOutputStream

// The real shape of the whole-list answer, trimmed to one quest.
private const val ONE = "quest_s44_bp_br_c1_04"

// The live list entry carries explicit JSON null for the objective description
// and stage fields. This fixture keeps that live shape.
private val LIST = """
{"data":{"quests":{"quest:$ONE":{
 "name":"Quest_S44_BP_BR_C1_04","description":"Damage opponents beyond 50 meters",
 "objectives":{"${ONE}_obj0":{"description":null,"hudDescription":null,"count":2000,"displayStage":null,"displayMaxStage":null}},
 "tags":["QuestCategory.BR.S44.BattlePass"],"subtype":"None","flavorText":null}}}}
""".trimIndent()

private val ONE_TEXT = """
{"name":"Search Golden Chests","description":"Search Golden Chests in Battle Royale.",
 "objectives":{"${ONE}_obj0":{"description":"Search Golden Chests","count":5}},
 "tags":["Season44"],"subtype":"search"}
""".trimIndent()

private class Recorder(vararg answers: PartyResponse) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (queue.isEmpty()) PartyResponse(404, "{}") else queue.removeAt(0)
    }
}

/** The list fails, then every single-quest read answers words. */
private class ListFailsThenText : PartyTransport {
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (request.url.contains("/v1/quests?") || request.url.endsWith("/quests?lang=en")) {
            PartyResponse(500, "{}")
        } else {
            PartyResponse(200, ONE_TEXT)
        }
    }
}

private fun gzip(text: String): ByteArray {
    val out = ByteArrayOutputStream()
    GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
    return out.toByteArray()
}

class QuestTextGzipTest {

    @Test
    fun the_list_request_asks_for_gzip() {
        val transport = Recorder(PartyResponse(200, LIST))
        val api = QuestTextApi(transport, listTransport = transport)

        assertTrue(api.fetchAll())

        val request = transport.requests.single()
        assertEquals("gzip", request.headers["Accept-Encoding"])
        assertEquals("application/json", request.headers["Accept"])
        assertTrue("the list is one call", request.url.endsWith("/v1/quests?lang=en"))
        // The ask is a field of the request, so a transport that only compresses
        // on request still sends the header. Drop the field and this fails.
        assertTrue("the list was asked for without gzip", request.gzip)
    }

    @Test
    fun the_list_request_without_gzip_fails_this_test() {
        val transport = Recorder(PartyResponse(200, LIST))
        val api = QuestTextApi(transport, listTransport = transport)
        api.fetchAll()

        // The one assertion that must never pass without the header.
        requireNotNull(transport.requests.single().headers["Accept-Encoding"]) {
            "the quest list was asked for without gzip"
        }
        assertTrue(
            "the quest list was asked for with gzip off",
            transport.requests.single().gzip
        )
    }

    @Test
    fun a_gzipped_answer_is_unzipped_before_it_is_parsed() {
        val body = gzip(LIST)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val seenHeaders = mutableListOf<String>()
        server.createContext("/v1/quests") { exchange ->
            seenHeaders.add(exchange.requestHeaders.getFirst("Accept-Encoding").orEmpty())
            val compressed = exchange.requestHeaders.getFirst("Accept-Encoding")
                .orEmpty().contains("gzip")
            val answer = if (compressed) body else LIST.toByteArray(Charsets.UTF_8)
            if (compressed) exchange.responseHeaders.add("Content-Encoding", "gzip")
            exchange.sendResponseHeaders(200, answer.size.toLong())
            exchange.responseBody.use { it.write(answer) }
        }
        server.start()
        try {
            val port = server.address.port
            val api = QuestTextApi(
                transport = Recorder(),
                baseUrl = "http://127.0.0.1:$port",
                listTransport = QuestTransport()
            )

            assertTrue("the gzipped list was read", api.fetchAll())
            val words = api.cached("Quest:$ONE")
            assertNotNull(words)
            assertEquals(2000, words!!.objectives["${ONE}_obj0"]!!.count)
            assertEquals(listOf("gzip"), seenHeaders)
        } finally {
            server.stop(0)
        }
    }
}

class QuestTextBatchFallbackTest {

    @Test
    fun a_failed_list_reads_the_owned_quests_in_small_batches() {
        val transport = ListFailsThenText()
        val api = QuestTextApi(transport, listTransport = transport, batchSize = 2, log = {})

        assertTrue("the list fails", !api.fetchAll())

        val ids = (1..5).map { "Quest:quest_s44_fallback_$it" }
        val read = api.fetchMissing(ids)

        assertEquals(5, read)
        // One failed list call, then one call per owned quest.
        assertEquals(6, transport.requests.size)
        for (id in ids) assertNotNull(api.cached(id))
        // An id already known is not asked again.
        assertEquals(0, api.fetchMissing(ids))
        assertEquals(6, transport.requests.size)
        assertEquals(20, QuestTextApi.DEFAULT_BATCH_SIZE)
    }

    @Test
    fun the_cached_cache_is_not_asked_for_again() {
        val transport = Recorder(PartyResponse(200, LIST))
        val api = QuestTextApi(transport, listTransport = transport)
        api.fetchAll()

        assertEquals(0, api.fetchMissing(listOf("Quest:$ONE")))
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun a_quest_with_no_words_keeps_its_row_under_its_id_and_is_logged() {
        val quest = QuestProgress(
            templateId = "Quest:quest_with_no_words",
            itemId = "guid",
            state = "Active",
            completions = emptyMap(),
            bundleGuid = null,
            bucket = null,
            expiry = null
        )
        val progress = AthenaProgress(
            level = null,
            xp = null,
            bookLevel = 23,
            bookXp = null,
            accountLevel = null,
            seasonNumber = 44,
            seasonWins = null,
            trackedQuests = emptyList(),
            quests = listOf(quest),
            bundles = emptyMap(),
            bookPurchased = null,
            seasonItems = emptyList()
        )
        val log = mutableListOf<String>()

        val rows = QuestCatalogue.entries(progress, { null }, null, log = { log.add(it) })

        assertEquals("the row stays in the list", 1, rows.size)
        assertEquals("Quest:quest_with_no_words", rows.single().label)
        assertTrue(
            "the template id is logged: $log",
            log.any { it.contains("Quest:quest_with_no_words") }
        )
    }
}

class QuestTextStoreTest {

    @Test
    fun a_written_answer_is_read_back_by_a_new_session() {
        val file = java.io.File.createTempFile("quest-text", ".json")
        file.deleteOnExit()
        val store = FileQuestTextStore(file)
        val words = QuestText(
            name = "Search Golden Chests",
            description = "Search Golden Chests in Battle Royale.",
            objectives = mapOf("obj0" to QuestObjective("obj0", "Search Golden Chests", 5)),
            tags = listOf("Season44"),
            subtype = "search"
        )
        store.write(mapOf(ONE to words))

        val read = store.read()
        assertEquals(words, read[ONE])
    }

    @Test
    fun the_saved_words_answer_before_any_call_is_made() {
        val saved = QuestText(
            name = "Saved name",
            description = "",
            objectives = emptyMap(),
            tags = emptyList(),
            subtype = ""
        )
        val store = MemoryQuestTextStore(mapOf(ONE to saved))
        val transport = Recorder()

        val api = QuestTextApi(transport, listTransport = transport, store = store)

        assertEquals("Saved name", api.cached("Quest:$ONE")?.name)
        assertTrue(api.fromStore("Quest:$ONE"))
        assertTrue("no call to know a saved name", transport.requests.isEmpty())
    }

    @Test
    fun a_read_list_is_written_to_the_store() {
        val store = MemoryQuestTextStore()
        val transport = Recorder(PartyResponse(200, LIST))
        val api = QuestTextApi(transport, listTransport = transport, store = store)

        assertTrue(api.fetchAll())

        assertEquals(1, store.writes)
        assertNotNull(store.read()[ONE])
    }

    @Test
    fun a_bad_file_is_no_cache_and_never_throws() {
        val file = java.io.File.createTempFile("quest-text-bad", ".json")
        file.deleteOnExit()
        file.writeText("{ not json")
        try {
            assertTrue(FileQuestTextStore(file).read().isEmpty())
        } catch (e: Exception) {
            fail("a bad cache file must not throw: $e")
        }
    }
}
