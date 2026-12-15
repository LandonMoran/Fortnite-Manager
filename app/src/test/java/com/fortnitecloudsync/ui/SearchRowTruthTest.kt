package com.fortnitecloudsync.ui

import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloudsync.data.UNNAMED_ROW
import com.fortnitecloudsync.data.searchRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A search result that arrives with no title is not named from its code: a
 * mnemonic is a code, not words a person reads. The row says it has no name.
 */
class SearchRowTruthTest {

    @Test
    fun a_search_result_with_no_title_is_not_named_from_its_code() {
        val row = searchRow(ModeResult(code = "playlist_unknownthing_nobuildbrsolo", title = ""))

        assertEquals(UNNAMED_ROW, row.title)
        assertEquals("playlist_unknownthing_nobuildbrsolo", row.code)
        assertFalse("the mnemonic was read out: ${row.title}", row.title.contains("unknownthing"))
        assertFalse("a file name was read out: ${row.title}", row.title.contains('_'))
    }

    @Test
    fun a_title_of_spaces_is_no_title_either() {
        val row = searchRow(ModeResult(code = "playlist_unknownthing_solo", title = "   "))

        assertEquals(UNNAMED_ROW, row.title)
    }

    @Test
    fun a_real_title_is_kept_with_its_team_size() {
        val row = searchRow(
            ModeResult(
                code = "playlist_forbiddenfruitnobuildbrsolo",
                title = "Blitz Royale",
                teamSize = 1,
                playersNow = 12_345
            )
        )

        assertEquals("Blitz Royale", row.title)
        assertEquals(1, row.teamSize)
        assertTrue(row.teams.contains(com.fortnitecloudsync.data.TeamSize.SOLO))
    }
}
