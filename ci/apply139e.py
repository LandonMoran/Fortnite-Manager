"""1.0.39 edits, part E: the quest and level tests, and the changelog entry."""
from pathlib import Path

PROG_TEST = "kotlin-core/progress/src/test/kotlin/com/fortnitecloudsync/progress/"

Path(PROG_TEST + "LevelFixtureTest.kt").write_text('''package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The level and the XP, from a profile fixture.
 *
 * The numbers may never be stated unless the athena profile carries them. The
 * fixture is the shape his own QueryProfile answer has.
 */
class LevelFixtureTest {

    private fun profile(attributes: String) =
        """{"profileChanges":[{"profile":{"items":{},"stats":{"attributes":{$attributes}}}}]}"""

    @Test
    fun theFixtureProfileGivesTheLevelAndTheXpLeft() {
        val progress = AthenaProgress.parse(
            profile(
                """"level":23,"xp":40602,"book_level":23,"book_xp":40602,"accountLevel":500,"season_num":44,"book_purchased":true,"season":{"numWins":1}"""
            )
        )

        assertEquals(23, progress?.level)
        assertEquals(23, progress?.bookLevel)
        assertEquals(40602, progress?.bookXp)
        assertEquals("Level 23", progress?.level?.let { ProgressText.level(it) })
        assertEquals(
            "39,398 XP to level 24. A level costs 80,000 XP this season.",
            progress?.nextLevelText
        )
    }

    @Test
    fun aProfileWithNoLevelSaysNoLevel() {
        val progress = AthenaProgress.parse(
            profile(""""book_xp":40602,"season_num":44""")
        )
        assertNull(progress?.level)
        assertNull(progress?.bookLevel)
        assertEquals("", progress?.nextLevelText)
    }

    @Test
    fun theXpArithmeticIsPinnedAtTheLevelBoundary() {
        assertEquals(
            "1,975 XP to level 21. A level costs 80,000 XP this season.",
            LevelXp.line(20, 78_025, 44)
        )
        assertEquals(LevelXpText.UNKNOWN, LevelXp.line(20, 80_000, 44))
    }

    @Test
    fun aSeasonWithNoKnownCostSaysNothing() {
        assertEquals("", LevelXp.line(23, 40_602, 99))
    }
}
''')

Path(PROG_TEST + "QuestTextFallbackTest.kt").write_text('''package com.fortnitecloudsync.progress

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
    fun aQuestWithNoWordsIsLeftOutAndItsTemplateIdIsLogged() {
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

        assertTrue("the row is left out", entries.isEmpty())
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
''')

entry = """## [1.0.39] - 2026-12-13

### Fixed - five faults he hit on the phone
- **The friends list loads, and the invite window shows it.** The list is read
  from `/friends/api/v1/{me}/friends` on the Epic `eg1` token, with the summary
  as the fallback: the same summary URL answers 401 with the party token, proved
  live today. The search field filters the list he already has as he types. It
  never sends a request and never says no friend while the list is loading.
  Each row says the name, then presence when Epic sent one.
- **A failed friends read says so plainly.**
  `The friends list did not load. It will try again.`
  It retries once with a freshly minted `eg1` token, and every failure writes one
  log line with the HTTP status and Epic's own code.
- **The party line tells the truth after a real failure.**
  `The party service is not answering. Friends and quests still work.`
  The party calls keep their own token, the friends and quest calls keep the
  `eg1` token, and the log names the step, the method, the path, the status and
  Epic's `errorCode` for the token chain and for each party call.
- **The mode comes from the party, and nowhere else.** The status line reads the
  party's playlist and says a plain label: `Mode, Zero Build Solos.` A party that
  names no known playlist says `Mode, not known from the party.`, and no party
  says `Mode, not in a party.` The words usual mode are gone from every spoken
  line.
- **A quest row says real quest text.** The objective description comes first,
  then the quest description, then a word-like name. A template id, an internal
  name, an empty string or null is never a row. A quest with none of the three
  is left out, and one log line names its template id.
- **The level is the number the profile holds.** Level, XP and the XP to the next
  level come from `book_level`, `book_xp` and `season_num` in the athena profile.
  A missing level states no level. A fixture profile pins the arithmetic:
  level 23 with 40,602 XP says `39,398 XP to level 24.`

### Tests
- `FriendsListRouteTest`: the list route with the `eg1` token, presence, the
  summary fallback, and the failed list.
- `FriendsListTest`: the filter as he types, name order, presence, the heading,
  and the exact failure line.
- `QuestTextFallbackTest`: the three text places in order, a template name
  rejected, a wordless quest left out and logged, and a real quest kept.
- `LevelFixtureTest`: a profile fixture pins the level, the XP and the next-level
  arithmetic, and a profile with no level states none.
- `StatusLineTest`, `AppSettingsTest`, `BuildFeaturesTest`: the new mode labels.

"""

file = Path("CHANGELOG.md")
text = file.read_text()
marker = "## [1.0.38] - 2026-12-13"
assert text.count(marker) == 1
file.write_text(text.replace(marker, entry + marker))

print("apply139e: ok")
