package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The words of a quest row, and what happens when there are none.
 *
 * He said the quest text was not retrieved properly. The three places are tried
 * in his order, and a quest with no words anywhere is left out and logged.
 */
class QuestTextFallbackTest {

    private fun text(name: String = "", description: String = "", objective: String = "") =
        QuestText(
            name = name,
            description = description,
            objectives = if (objective.isBlank()) {
                emptyMap()
            } else {
                mapOf("q_obj" to QuestObjective("q_obj", objective, 5))
            },
            tags = emptyList(),
            subtype = ""
        )

    private fun progress(quest: QuestProgress) = AthenaProgress(
        level = 23, xp = 40602, bookLevel = 23, bookXp = 40602,
        accountLevel = 500, seasonNumber = 44, seasonWins = 1,
        trackedQuests = emptyList(), quests = listOf(quest), bundles = emptyMap(),
        bookPurchased = true, seasonItems = emptyList()
    )

    @Test
    fun theObjectiveTextComesFirst() {
        assertEquals(
            "Damage opponents beyond 50 meters",
            text("A name", "A description", "Damage opponents beyond 50 meters").rowText()
        )
    }

    @Test
    fun theQuestDescriptionComesNext() {
        assertEquals("A description", text("A name", "A description", "").rowText())
    }

    @Test
    fun aWordLikeNameComesLast() {
        assertEquals("Search Golden Chests", text("Search Golden Chests").rowText())
    }

    @Test
    fun aTemplateNameIsNeverWords() {
        assertNull(text("Quest_S44_BP_BR_C1_04").rowText())
        assertNull(text("", "", "").rowText())
    }

    @Test
    fun aQuestWithNoWordsStaysUnderItsTemplateIdAndIsLogged() {
        val logged = mutableListOf<String>()
        val entries = QuestCatalogue.entries(
            progress = progress(
                QuestProgress(
                    templateId = "Quest:quest_s44_bp_br_c9_99",
                    itemId = "item-1",
                    state = "Active",
                    completions = mapOf("quest_s44_bp_br_c9_99_obj" to 1),
                    bundleGuid = null,
                    bucket = null,
                    expiry = null
                )
            ),
            texts = { null },
            xp = emptyMap(),
            log = { logged.add(it) },
            dropWithoutText = true
        )

        assertEquals("the row stays in the list", 1, entries.size)
        assertEquals("Quest:quest_s44_bp_br_c9_99", entries.single().label)
        assertNull("no words are made up", entries.single().description)
        assertEquals(1, logged.size)
        assertTrue("the template id is named", logged.single().contains("quest_s44_bp_br_c9_99"))
    }

    @Test
    fun aQuestWithTextStaysInTheList() {
        val entries = QuestCatalogue.entries(
            progress = progress(
                QuestProgress(
                    templateId = "Quest:quest_s44_bp_br_c1_04",
                    itemId = "item-2",
                    state = "Active",
                    completions = mapOf("quest_s44_bp_br_c1_04_q_obj" to 2),
                    bundleGuid = null,
                    bucket = null,
                    expiry = null
                )
            ),
            texts = { text(objective = "Damage opponents beyond 50 meters") },
            xp = emptyMap(),
            log = {},
            dropWithoutText = true
        )

        assertEquals(1, entries.size)
        assertEquals("Damage opponents beyond 50 meters", entries.single().description)
    }
}
