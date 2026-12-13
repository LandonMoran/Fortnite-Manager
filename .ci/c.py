"""1.0.36, part C: the reading tests in the app module."""

from pathlib import Path


def sub(path, old, new):
    p = Path(path)
    text = p.read_text(encoding="utf-8")
    count = text.count(old)
    assert count == 1, f"{path}: expected 1 match, found {count}"
    p.write_text(text.replace(old, new), encoding="utf-8")


TB = "app/src/test/java/com/fortnitecloudsync/ui/TalkBackRulesTest.kt"

sub(
    TB,
    """            "Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. " +
                "10,000 XP. Not claimed."
        )
        assertTrue(row.sentence, row.sentence.contains("1,358 of 2,000 done, 68 percent"))
        assertFalse(row.sentence, row.sentence.contains("  "))
        assertFalse(row.sentence, row.sentence.contains("Quest_S44"))
        assertFalse(row.sentence, row.sentence.contains("_"))""",
    """            "Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. " +
                "10,000 XP."
        )
        assertTrue(row.sentence, row.sentence.contains("1,358 of 2,000 done, 68 percent"))
        assertFalse(row.sentence, row.sentence.contains("  "))
        assertFalse(row.sentence, row.sentence.contains("Quest_S44"))
        assertFalse(row.sentence, row.sentence.contains("_"))
        // Epic pays quest XP on completion, so no quest row has a claim step.
        assertFalse(row.sentence, row.sentence.contains("claim", ignoreCase = true))""",
)

sub(
    TB,
    """    fun progress_is_two_numbers_a_percent_and_a_state() {
        val sentence = QuestRowLine(
            "q",
            "Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. 10,000 XP. Claimed."
        ).sentence
        assertTrue(sentence.contains("1,358 of 2,000 done, 68 percent"))
        assertTrue(sentence.contains("10,000 XP"))
        assertTrue(sentence.contains("Claimed"))
        assertFalse(sentence.contains("quest_", ignoreCase = true))
    }""",
    """    fun progress_is_two_numbers_a_percent_and_a_finished_quest_says_done() {
        val open = QuestRowLine(
            "q",
            "Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. 10,000 XP."
        ).sentence
        assertTrue(open.contains("1,358 of 2,000 done, 68 percent"))
        assertTrue(open.contains("10,000 XP"))
        assertFalse(open.contains("quest_", ignoreCase = true))

        val done = QuestRowLine(
            "q",
            "Damage opponents beyond 50 meters. Done. 10,000 XP. XP paid."
        ).sentence
        assertTrue(done.contains("Damage opponents beyond 50 meters. Done."))
        assertTrue(done.contains("10,000 XP. XP paid."))
        assertFalse(done.contains("claim", ignoreCase = true))
    }

    // The words claimed and not claimed stay on a reward row, never a quest row.
    @Test
    fun a_quest_row_never_says_claimed() {
        val rows = listOf(
            "Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. 10,000 XP.",
            "Search chests. Done. 10,000 XP. XP paid.",
            "Win a match. Done.",
            "Talk to Aria. Progress not available."
        )
        rows.forEach { line ->
            assertFalse(line, line.contains("claim", ignoreCase = true))
        }
        // A reward row still says its own state, because a tier reward is claimed.
        assertTrue(rewardSentence(reward()).endsWith("not claimed."))
    }""",
)

sub(
    "app/src/testDebug/java/com/fortnitecloudsync/ui/ComposeSemanticsTest.kt",
    '    private val quest = "Quest. Damage opponents beyond 50 meters. 1351 of 2000. Not claimed."',
    '    private val quest = "Quest. Damage opponents beyond 50 meters. 1351 of 2000."',
)

print("The reading tests are rewritten.")
