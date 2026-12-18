package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Live fn-api sends an explicit JSON null for absent quest text fields: on
 * 2026-12-18 the whole list had 1,008 null names, 867 null descriptions and
 * 2,341 null objective descriptions. Null is absent text, never malformed.
 */
class Audit24QuestTextTest {

    @Test
    fun live_null_optional_text_fields_are_absent_not_malformed() {
        // A live Battle Pass quest: the words are in name/description and the
        // objective description is explicitly null.
        val bp = """
            {"templateId":"quest:quest_s44_bp_br_c1_01_a",
             "name":"Place Top 40 players","description":"Place Top 40 players",
             "objectives":{"quest_s44_bp_br_c1_01_a_obj0":{
               "description":null,"hudDescription":null,"count":1,"displayStage":1,"displayMaxStage":3}},
             "tags":["QuestCategory.BR.S44.BattlePass.MarkedBullet.Drop.01"],
             "subtype":"None","flavorText":null}
        """.trimIndent()
        val words = QuestTextApi.parse(bp)
        assertNotNull("a null objective description is absent text", words)
        assertEquals("Place Top 40 players", words!!.name)
        assertEquals("", words.objectives["quest_s44_bp_br_c1_01_a_obj0"]!!.description)
        assertEquals(1, words.objectives["quest_s44_bp_br_c1_01_a_obj0"]!!.count)

        // A live acknowledgement quest with a null name, description and
        // objective description has no words, so it is omitted, not a failure.
        val noWords = """
            {"templateId":"quest:acc_pimlico_activatehype",
             "name":null,"description":null,
             "objectives":{"acc_pimlico_assisttoscore_01_obj0":{
               "description":null,"hudDescription":null,"count":1,"displayStage":null,"displayMaxStage":null}},
             "tags":["Quest.Acknowledgement"],"subtype":"None","flavorText":null}
        """.trimIndent()
        assertNull(QuestTextApi.parse(noWords))

        // A null name with a real description still answers words.
        val named = QuestTextApi.parse(
            """{"name":null,"description":"Curiobox Explore","subtype":null}"""
        )
        assertNotNull(named)
        assertEquals("", named!!.name)
        assertEquals("Curiobox Explore", named.description)
        assertEquals("", named.subtype)

        // The whole list must parse when entries carry these live nulls.
        val list = QuestTextApi.parseAll(
            """{"status":200,"data":{"quests":{"quest:quest_s44_bp_br_c1_01_a":$bp,"quest:acc_pimlico_activatehype":$noWords}}}"""
        )
        assertNotNull("a live list with null fields must not fail the answer", list)
        assertEquals(1, list!!.size)
        assertNotNull(list["quest_s44_bp_br_c1_01_a"])
    }

    @Test
    fun present_wrong_typed_fields_are_still_malformed() {
        val bodies = listOf(
            """{"name":123,"description":"D"}""",
            """{"name":"N","description":123}""",
            """{"name":"N","objectives":{"o":{"description":123,"count":1}}}""",
            """{"name":"N","objectives":"bad"}""",
            """{"name":"N","tags":"bad"}""",
            """{"name":"N","subtype":123}""",
            """{"name":"N","subtype":[]}""",
        )
        for (body in bodies) {
            assertNull("wrong type accepted: $body", QuestTextApi.parse(body))
            assertNull(
                "wrong type accepted in list: $body",
                QuestTextApi.parseAll("""{"data":{"quests":{"quest:one":$body}}}"""),
            )
        }
        // Absent and null optional fields are still absent text.
        val ok = QuestTextApi.parse(
            """{"name":"Name","description":null,"objectives":null,"tags":null,"subtype":null}"""
        )
        assertNotNull(ok)
        assertEquals("Name", ok!!.name)
        assertEquals("", ok.description)
        assertNull(
            "a body with no words at all answers null, not a malformed error",
            QuestTextApi.parse("""{"name":null,"description":null}""")
        )
    }
}
