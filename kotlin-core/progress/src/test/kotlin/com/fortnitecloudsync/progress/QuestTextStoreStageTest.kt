package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestTextStoreStageTest {

    @Test
    fun a_stage_and_its_maximum_survive_the_cache() {
        val words = QuestText(
            name = "Stage quest",
            description = "Do the steps.",
            objectives = mapOf(
                "obj0" to QuestObjective(
                    id = "obj0",
                    description = "Step one",
                    count = 3,
                    stage = 2,
                    maxStage = 4
                )
            ),
            tags = emptyList(),
            subtype = "stage"
        )
        val body = FileQuestTextStore.encode(mapOf("quest:one" to words))
        val read = FileQuestTextStore.decode(body)["quest:one"]!!
        val objective = read.objectives["obj0"]!!
        assertEquals(2, objective.stage)
        assertEquals(4, objective.maxStage)
        assertEquals("Stage 2 of 4.", read.stageLine())
    }

    @Test
    fun a_quest_sentence_never_joins_two_periods() {
        val sentence = QuestSentence.of(
            description = "Damage opponents beyond 50 meters.",
            target = QuestTarget(1, 1),
            xp = 10_000,
            claimed = true,
            stage = "Stage 2 of 3."
        )
        assertFalse(sentence, sentence.contains(".."))
        assertFalse(sentence, sentence.contains(". ."))
        assertEquals(
            "Damage opponents beyond 50 meters. Stage 2 of 3. 1 of 1. Completed. 10,000 XP.",
            sentence
        )
    }

    @Test
    fun a_completion_sentence_never_joins_two_periods() {
        val sentence = QuestSentence.completion("Damage opponents beyond 50 meters.")
        assertFalse(sentence, sentence.contains(".."))
        assertEquals("Damage opponents beyond 50 meters is complete.", sentence)
        assertTrue(sentence.endsWith("."))
    }
}
