package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

private fun a21Quest(extra: String): String =
    """{"data":{"quests":{"quest:one":{"name":"Name","description":"Desc"$extra}}}}"""

private val A21_PROFILE_START = """{"profileChanges":[{"profile":{"""
private val A21_PROFILE_END = """}}]}"""

class Audit21ProgressParsingTest {

    @Test
    fun presentMalformedQuestTextEntriesFailTheRead() {
        val bodies = listOf(
            """{"name":"Name","objectives":"bad"}""",
            """{"name":"Name","objectives":{"obj":123}}""",
            """{"name":"Name","objectives":{"obj":"bad"}}""",
            """{"name":"Name","tags":"bad"}""",
            """{"name":"Name","tags":[123]}""",
            """{"name":"Name","tags":["ok",null]}"""
        )
        for (extra in bodies) {
            assertNull("a malformed quest was accepted: $extra", QuestTextApi.parse(extra))
            assertNull("a malformed quest list was accepted: $extra", QuestTextApi.parseAll(a21Quest(extra)))
        }
        // A valid quest with no words is still skipped, not a failed list.
        val skipped = QuestTextApi.parseAll(
            """{"data":{"quests":{"quest:one":{"name":"","objectives":{}},"quest:two":{"name":"Name"}}}}"""
        )
        assertNotNull(skipped)
        assertEquals(1, skipped!!.size)
        // Live null containers are absent, not malformed.
        val nullContainers = QuestTextApi.parse(
            """{"name":"Name","objectives":null,"tags":null}"""
        )
        assertNotNull(nullContainers)
        assertEquals("Name", nullContainers!!.name)
        assertEquals(0, nullContainers.objectives.size)
        assertEquals(0, nullContainers.tags.size)
    }

    @Test
    fun malformedSeasonXpRewardQuantityFailsTheRead() {
        val bodies = listOf(
            """{"questBundles":[{"quests":[{"quest":{"id":"q1","rewards":[
               {"grantedTemplateId":"AccountResource:athenaseasonalxp","quantity":"bad"}]}}]}]}""",
            """{"questBundles":[{"quests":[{"quest":{"id":"q1","rewards":[
               {"grantedTemplateId":"AccountResource:athenaseasonalxp","quantity":null}]}}]}]}""",
            """{"questBundles":[{"quests":[{"quest":{"id":"q1","rewards":[
               {"grantedTemplateId":"AccountResource:athenaseasonalxp"}]}}]}]}"""
        )
        for (body in bodies) assertNull("a malformed XP reward was accepted: $body", SeasonXpApi.parse(body))
        // A non-XP reward with a non-numeric quantity is still read.
        val ok = SeasonXpApi.parse(
            """{"questBundles":[{"quests":[{"quest":{"id":"q1","rewards":[
               {"grantedTemplateId":"Token:one","quantity":"bad"},
               {"grantedTemplateId":"AccountResource:athenaseasonalxp","quantity":100}]}}]}]}"""
        )
        assertEquals(100, ok!!["q1"])
    }

    @Test
    fun malformedAthenaProgressFieldsFailTheRead() {
        val bodies = listOf(
            """{"items":{},"stats":123}""",
            """{"items":{},"stats":null}""",
            """{"items":{},"stats":{"attributes":123}}""",
            """{"items":{},"stats":{"attributes":null}}""",
            """{"items":{},"stats":{"attributes":{"season":123}}}""",
            """{"items":{"k":{"templateId":"Quest:q1","attributes":123}}}""",
            """{"items":{"k":{"templateId":"Quest:q1","attributes":null}}}""",
            """{"items":{"k":{"templateId":"AthenaSeason:athenaseason44",
               "attributes":{"purchased_offers":"bad"}}}}""",
            """{"items":{"k":{"templateId":"AthenaSeason:athenaseason44",
               "attributes":{"purchased_offers":[123]}}}}""",
            """{"items":{"k":{"templateId":"AthenaSeason:athenaseason44",
               "attributes":{"purchased_offers":[{}]}}}}""",
            """{"items":{"k":{"templateId":"AthenaSeason:athenaseason44",
               "attributes":{"purchased_offers":[{"offerId":123}]}}}}""",
            """{"items":{},"stats":{"attributes":{"tracked_quests":"bad"}}}""",
            """{"items":{},"stats":{"attributes":{"tracked_quests":[123]}}}"""
        )
        for (body in bodies) {
            assertNull(
                "a malformed progress field was accepted: $body",
                AthenaProgress.parse(A21_PROFILE_START + body + A21_PROFILE_END)
            )
        }
    }

    @Test
    fun malformedProfileChangesInProgressFailTheRead() {
        assertNull(AthenaProgress.parse("""{"profileChanges":"bad"}"""))
        assertNull(AthenaProgress.parse("""{"profileChanges":[123]}"""))
        assertNull(AthenaProgress.parse("""{"profileChanges":[{"profile":123}]}"""))
    }

    @Test
    fun validProgressWithOffersTrackedQuestsAndSeasonStillReads() {
        val progress = AthenaProgress.parse(
            """
            {"profileChanges":[{"profile":{
              "items":{
                "k":{"templateId":"AthenaSeason:athenaseason44",
                  "attributes":{"level":20,"purchased_offers":[{"offerId":"Offer:1"}]}},
                "q":{"templateId":"Quest:q1","itemId":"guid-q","attributes":{}}
              },
              "stats":{"attributes":{"level":20,"tracked_quests":["guid-q"],
                "season":{"numWins":3}}}
            }}]}
            """.trimIndent()
        )
        assertNotNull(progress)
        assertEquals(listOf("Offer:1"), progress!!.seasonItems.single().purchasedOffers)
        assertEquals(listOf("guid-q"), progress.trackedQuests)
        assertEquals(3, progress.seasonWins)
    }
}
