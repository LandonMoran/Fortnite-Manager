package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The real shape of the whole-list answer, trimmed to one quest.
private const val RETRY_LIST = """
{"data":{"quests":{"quest:quest_s44_bp_br_c1_04":{
 "name":"Quest_S44_BP_BR_C1_04","description":"Damage opponents beyond 50 meters",
 "objectives":{"quest_s44_bp_br_c1_04_obj0":{"description":null,"count":2000}},
 "tags":["QuestCategory.BR.S44.BattlePass"]}}}}
"""

/**
 * The list answers one failure, then the real list. The count of list calls is
 * kept, because the point of the memo is that a tick does not repeat a failure.
 */
private class ListFailsOnce(private val body: String) : PartyTransport {
    var listCalls = 0
        private set
    var singleCalls = 0
        private set

    override fun send(request: PartyRequest): PartyResponse {
        if (request.url.endsWith("/quests?lang=en")) {
            listCalls += 1
            return if (listCalls == 1) PartyResponse(500, "{}") else PartyResponse(200, body)
        }
        singleCalls += 1
        return PartyResponse(500, "{}")
    }
}

/**
 * The two faults of 1.0.41 that hid quests: a failed list stayed failed for the
 * whole process, and a quest with no text lost its row.
 */
class QuestRetryTest {

    @Test
    fun a_failed_list_is_read_again_after_a_refresh() {
        val transport = ListFailsOnce(RETRY_LIST)
        val api = QuestTextApi(transport, listTransport = transport, log = {})

        assertTrue("the first read fails", !api.fetchAll())
        assertTrue("a failed list is not asked again on its own", !api.fetchAll())
        assertEquals("one call only, so a tick never repeats it", 1, transport.listCalls)

        // A Refresh he asked for clears the memo. The timer does the same later.
        api.retryFailed()

        assertTrue("a Refresh tries the list again", api.fetchAll())
        assertEquals(2, transport.listCalls)
        assertNotNull(api.cached("Quest:quest_s44_bp_br_c1_04"))
    }

    @Test
    fun a_failed_list_is_tried_again_after_a_few_minutes() {
        var now = 1_000_000L
        val transport = ListFailsOnce(RETRY_LIST)
        val api = QuestTextApi(transport, listTransport = transport, log = {}, clock = { now })

        assertTrue("the first read fails", !api.fetchAll())
        assertTrue("a failed list is not asked again right away", !api.fetchAll())
        assertEquals(1, transport.listCalls)

        // No Refresh was asked for. The timer alone clears the failure.
        now += QuestTextApi.DEFAULT_LIST_RETRY_MS + 1

        assertTrue("the list is tried again", api.fetchAll())
        assertEquals(2, transport.listCalls)
        assertNotNull(api.cached("Quest:quest_s44_bp_br_c1_04"))
    }

    @Test
    fun a_failed_single_quest_is_read_again_after_a_refresh() {
        val transport = ListFailsOnce(RETRY_LIST)
        val api = QuestTextApi(transport, listTransport = transport, log = {})

        assertNull(api.fetch("Quest:quest_s44_bp_br_c9_99"))
        // The failure is remembered, so a long list does not repeat it.
        assertNull(api.fetch("Quest:quest_s44_bp_br_c9_99"))

        api.retryFailed()

        // One new try is made, and only one: the Refresh clears the memo, it
        // does not loop.
        api.fetch("Quest:quest_s44_bp_br_c9_99")
        assertEquals("one failed attempt, then one after the Refresh", 2, transport.singleCalls)
    }

    @Test
    fun a_quest_with_no_text_keeps_its_row_under_its_template_id() {
        val quest = QuestProgress(
            templateId = "Quest:quest_s44_bp_br_c9_99",
            itemId = "item-1",
            state = "Active",
            completions = mapOf("quest_s44_bp_br_c9_99_obj0" to 1),
            bundleGuid = null,
            bucket = null,
            expiry = null
        )
        val progress = AthenaProgress(
            level = 23,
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
        val logged = mutableListOf<String>()

        val entries = QuestCatalogue.entries(progress, { null }, null, log = { logged.add(it) })

        assertEquals("the row stays in the list", 1, entries.size)
        assertNull("no words are made up", entries.single().description)
        assertEquals("Quest:quest_s44_bp_br_c9_99", entries.single().label)
        assertTrue(
            "the row still says a plain sentence: ${entries.single().sentence()}",
            entries.single().sentence().startsWith("No quest text yet")
        )
        assertEquals(1, logged.size)
        assertTrue(
            "the template id is in the log: $logged",
            logged.single().contains("quest_s44_bp_br_c9_99")
        )
        // The label the Progress tab builds from the same quest.
        assertEquals("Quest:quest_s44_bp_br_c9_99", quest.rowLabel(null))
        assertEquals(
            "the words win when they arrived",
            "Damage opponents beyond 50 meters",
            quest.rowLabel(
                QuestText(
                    name = "",
                    description = "",
                    objectives = mapOf(
                        "quest_s44_bp_br_c9_99_obj0" to
                            QuestObjective("quest_s44_bp_br_c9_99_obj0", "Damage opponents beyond 50 meters", 2000)
                    ),
                    tags = emptyList(),
                    subtype = ""
                )
            )
        )
    }
}
