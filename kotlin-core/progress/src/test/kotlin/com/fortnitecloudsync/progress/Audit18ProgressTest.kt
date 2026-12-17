package com.fortnitecloudsync.progress

import org.junit.Assert.assertNull
import org.junit.Test

class Audit18ProgressTest {

    @Test
    fun a_non_empty_quest_list_with_no_readable_entries_is_unreadable() {
        assertNull(
            QuestTextApi.parseAll(
                """{"data":{"quests":{"quest:one":123,"quest:two":{"name":"","objectives":{}}}}}"""
            )
        )
    }

    @Test
    fun a_non_empty_xp_bundle_list_with_no_readable_quests_is_unreadable() {
        assertNull(
            SeasonXpApi.parse(
                """{"success":true,"questBundles":[{"id":"bundle-1","quests":[123]}]}"""
            )
        )
    }
}
