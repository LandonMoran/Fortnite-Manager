package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Audit 23 items 7, 8 and 15: pass catalogue nulls, quest text types, shared numbers. */
class Audit23ProgressTest {

    private fun pass(entry: String): String =
        """{"seasonPass":{"seasonName":"S","categories":[{"id":"c","title":"C","pages":[{"entries":[$entry]}]}]}}"""

    private val offer = """{"id":"Offer:1","currency":"Star","cost":1,"isFreeReward":false}"""
    private val reward = """{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"X"}}]}"""

    @Test
    fun present_null_pass_catalogue_fields_fail_the_read() {
        assertNull(
            SeasonPassCatalogue.parse(
                """{"seasonPass":{"seasonName":"S","categories":null}}"""
            )
        )
        assertNull(
            SeasonPassCatalogue.parse(
                """{"seasonPass":{"seasonName":"S","categories":[{"id":"c","title":"C","pages":null}]}}"""
            )
        )
        assertNull(
            SeasonPassCatalogue.parse(
                """{"seasonPass":{"seasonName":"S","categories":[{"id":"c","title":"C","pages":[{"entries":null}]}]}}"""
            )
        )
        assertNull(
            SeasonPassCatalogue.parse(
                pass("""{"type":"Reward","offer":$offer,"rewards":null}""")
            )
        )
        assertNull(
            SeasonPassCatalogue.parse(
                pass("""{"type":"Reward","offer":$offer,"item":null}""")
            )
        )
        assertNull(
            SeasonPassCatalogue.parse(
                pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":null}]}""")
            )
        )
        assertNull(
            SeasonPassCatalogue.parse(
                pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"X","type":null}}]}""")
            )
        )
        assertNull(
            SeasonPassCatalogue.parse(
                pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"X","set":null}}]}""")
            )
        )
        assertEquals(1, SeasonPassCatalogue.parse(pass(reward))!!.rewardCount)
    }

    @Test
    fun present_non_string_quest_text_fields_fail_the_read() {
        val bodies = listOf(
            """{"name":123,"description":"D"}""",
            """{"name":null,"description":"D"}""",
            """{"name":"N","description":123}""",
            """{"name":"N","description":null}""",
            """{"name":"N","objectives":{"o":{"description":123,"count":1}}}""",
            """{"name":"N","objectives":{"o":{"description":null,"count":1}}}""",
            """{"name":"N","subtype":123}""",
            """{"name":"N","subtype":null}""",
            """{"name":"N","subtype":[]}"""
        )
        for (body in bodies) {
            assertNull("malformed quest text accepted: $body", QuestTextApi.parse(body))
            assertNull(
                "malformed quest list accepted: $body",
                QuestTextApi.parseAll("""{"data":{"quests":{"quest:one":$body}}}""")
            )
        }
        // Absent optional fields stay absent text.
        val ok = QuestTextApi.parse(
            """{"name":"N","objectives":{"o":{"count":1}}}"""
        )
        assertNotNull(ok)
        assertEquals("N", ok!!.name)
        assertEquals("", ok.objectives["o"]!!.description)
    }

    @Test
    fun shared_number_reader_rejects_fractions_and_overflow() {
        assertNull(Numbers.int(1200.9))
        assertNull(Numbers.int(4294967296L))
        assertNull(Numbers.int(1.5))
        assertEquals(1200, Numbers.int(1200.0))
        assertEquals(1200, Numbers.int(1200L))
        assertEquals(1200, Numbers.int("1200"))
        assertNull(
            SeasonXpApi.parse(
                """{"questBundles":[{"quests":[{"quest":{"id":"q1","rewards":[
                   {"grantedTemplateId":"AccountResource:athenaseasonalxp","quantity":10.5}]}}]}]}"""
            )
        )
        assertNull(
            SeasonXpApi.parse(
                """{"questBundles":[{"quests":[{"quest":{"id":"q1","rewards":[
                   {"grantedTemplateId":"AccountResource:athenaseasonalxp","quantity":4294967296}]}}]}]}"""
            )
        )
    }
}
