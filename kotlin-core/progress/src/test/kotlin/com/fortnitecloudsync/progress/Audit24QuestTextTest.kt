package com.fortnitecloudsync.progress

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Audit 24 item B: a present JSON null optional text field is malformed, not absent. */
class Audit24QuestTextTest {

    @Test
    fun present_null_optional_text_fields_are_malformed() {
        val bodies = listOf(
            """{"name":null,"description":"Hello"}""",
            """{"name":"Name","description":null}""",
            """{"name":"Name","objectives":{"o":{"description":null,"count":1}}}""",
            """{"name":"Name","subtype":null}""",
        )
        for (body in bodies) {
            assertNull("present null accepted: $body", QuestTextApi.parse(body))
            assertNull(
                "present null accepted in list: $body",
                QuestTextApi.parseAll("""{"data":{"quests":{"quest:one":$body}}}"""),
            )
        }
        // An absent optional field is still absent text.
        val ok = QuestTextApi.parse(
            """{"name":"Name","objectives":{"o":{"count":1}}}"""
        )
        assertNotNull(ok)
        ok!!
    }
}
