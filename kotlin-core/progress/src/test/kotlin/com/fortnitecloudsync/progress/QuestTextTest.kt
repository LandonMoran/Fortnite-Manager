package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The real shape of the whole-list answer on 2026-12-12, trimmed to one quest.
private const val LIST = """
{"data":{"quests":{"quest:quest_s44_bp_br_c1_04":{
 "name":"Quest_S44_BP_BR_C1_04","description":"Damage opponents beyond 50 meters",
 "objectives":{"quest_s44_bp_br_c1_04_obj0":{"description":null,"count":2000}},
 "tags":["QuestCategory.BR.S44.BattlePass.MarkedBullet.Drop.02"]}}}}
"""

// The real shape of one fn-api.cc answer.
private const val TEXT = """
{"name":"Extract any Fin Sprite",
 "description":"Extract Fin Sprites anywhere on the island.",
 "objectives":{"quest_s44_br_sproutkeep_redeem_p02_q05_obj0":
   {"description":"Extract Fin Sprites","count":1}},
 "tags":["Season44","Sprout"],
 "subtype":"redeem"}
"""

private class TextScripted(vararg answers: PartyResponse) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (queue.isEmpty()) PartyResponse(404, "{}") else queue.removeAt(0)
    }
}

class QuestTextTest {

    @Test
    fun the_text_is_read_from_the_fn_api_shape() {
        val text = QuestTextApi.parse(TEXT)!!

        assertEquals("Extract any Fin Sprite", text.name)
        assertEquals("Extract Fin Sprites anywhere on the island.", text.description)
        assertEquals(1, text.objectives["quest_s44_br_sproutkeep_redeem_p02_q05_obj0"]!!.count)
        assertEquals(
            "Extract Fin Sprites",
            text.objectives["quest_s44_br_sproutkeep_redeem_p02_q05_obj0"]!!.description
        )
        assertEquals(listOf("Season44", "Sprout"), text.tags)
        assertEquals("redeem", text.subtype)
    }

    @Test
    fun the_route_is_the_quest_route_with_english() {
        val transport = TextScripted(PartyResponse(200, TEXT))
        val api = QuestTextApi(transport)

        api.fetch("Quest:quest_s44_br_sproutkeep_redeem_p02_q05")

        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertEquals(
            "https://prod.fn-api.cc/v1/quests/Quest:quest_s44_br_sproutkeep_redeem_p02_q05?lang=en",
            request.url
        )
        assertEquals(null, request.body)
    }

    @Test
    fun one_fetch_answers_the_next_call_from_the_cache() {
        val transport = TextScripted(PartyResponse(200, TEXT))
        val api = QuestTextApi(transport)

        val first = api.fetch("Quest:quest_one")
        val second = api.fetch("Quest:quest_one")

        assertEquals("Extract any Fin Sprite", first?.name)
        assertEquals(first, second)
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun a_failed_fetch_answers_null_so_the_screen_says_the_quest_id() {
        val transport = TextScripted(PartyResponse(500, "{}"))
        val api = QuestTextApi(transport)

        assertNull(api.fetch("Quest:quest_one"))
        // A failure is remembered, so a long list does not repeat it.
        assertNull(api.fetch("Quest:quest_one"))
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun the_line_uses_the_count_from_the_text_and_the_value_from_the_profile() {
        val text = QuestTextApi.parse(TEXT)!!
        val quest = QuestProgress(
            templateId = "Quest:quest_s44_br_sproutkeep_redeem_p02_q05",
            itemId = "guid",
            state = "Active",
            completions = mapOf("quest_s44_br_sproutkeep_redeem_p02_q05_obj0" to 1),
            bundleGuid = null,
            bucket = null,
            expiry = null
        )

        assertEquals("1 of 1", quest.progressLine(text))
        assertNull("the target is not in the profile", quest.progressLine(null))
    }

    @Test
    fun the_single_quest_route_wraps_the_quest_in_data() {
        val transport = TextScripted(PartyResponse(200, """{"status":200,"data":$TEXT}"""))
        val api = QuestTextApi(transport)

        val words = api.fetch("Quest:quest_s44_br_sproutkeep_redeem_p02_q05")

        assertEquals("Extract any Fin Sprite", words?.name)
        assertEquals("Extract Fin Sprites anywhere on the island.", words?.description)
    }

    @Test
    fun the_whole_list_is_one_call_and_is_kept_for_the_screen() {
        val transport = TextScripted(PartyResponse(200, LIST))
        val api = QuestTextApi(transport, listTransport = transport)

        assertTrue(api.fetchAll())
        assertEquals(1, transport.requests.size)
        assertEquals(
            "https://prod.fn-api.cc/v1/quests?lang=en",
            transport.requests.single().url
        )
        // The key may be written with or without the prefix, in any case.
        val words = api.cached("Quest:quest_s44_bp_br_c1_04")!!
        assertEquals("Damage opponents beyond 50 meters", words.description)
        assertEquals(2000, words.objectives["quest_s44_bp_br_c1_04_obj0"]!!.count)
        assertEquals(words, api.cached("quest_s44_bp_br_c1_04"))
        assertEquals(words, api.cached("QUEST_S44_BP_BR_C1_04"))
    }
}
