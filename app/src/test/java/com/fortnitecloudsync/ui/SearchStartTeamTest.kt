package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.ChangeTarget
import com.fortnitecloudsync.data.SearchRow
import com.fortnitecloudsync.data.ShellState
import com.fortnitecloudsync.data.startTeam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * A search row whose record carries no team size used to send no team, and the
 * change then refused every time: the row could never start. It now starts with
 * the team size he already plays, so nothing is guessed and nothing is refused.
 */
class SearchStartTeamTest {

    @Test
    fun a_row_with_no_team_size_starts_with_the_team_he_plays() {
        val row = SearchRow(code = "playlist_nobuildbr", title = "Zero Build")
        assertEquals("squad", startTeam(row, "squad"))
    }

    @Test
    fun a_row_that_names_a_team_size_keeps_its_own() {
        val row = SearchRow(code = "playlist_duo", title = "Duos", teamSize = 2)
        assertEquals("duo", startTeam(row, "squad"))
    }

    @Test
    fun a_row_with_no_team_size_can_reach_a_change_with_a_team() {
        val row = SearchRow(code = "playlist_nobuildbr", title = "Zero Build")
        val target = ChangeTarget.row(row)
        val shell = ShellState().choose(target).startChange(startTeam(row, "squad"))
        val pending = shell.pendingChange
        assertNotNull("the change never started", pending)
        assertEquals("squad", pending?.teamKey)
    }
}
