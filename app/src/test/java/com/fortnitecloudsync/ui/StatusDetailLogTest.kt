package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.data.StatusLog
import java.io.File
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A developer dump goes to the copy log, never to the status list.
 *
 * The Log screen and the sign-in screen draw the status list, and a drawn line is
 * spoken. A raw dump such as `book_level 21, book_xp 78,025` was heard as status
 * text. It now goes to the copy log only, which no screen reads as status.
 */
class StatusDetailLogTest {

    @Before
    fun clear() {
        SessionLog.clear()
        StatusLog.sink = null
        StatusLog.generation = null
    }

    @After
    fun tidy() {
        StatusLog.sink = null
        StatusLog.generation = null
        SessionLog.clear()
    }

    @Test
    fun a_detail_line_never_reaches_the_drawn_status_list() {
        val heard = ArrayList<String>()
        StatusLog.sink = { heard.add(it) }
        StatusLog.detail("Progress: book_level 21, book_xp 78,025, season 44.")

        assertTrue("the drawn status list got the dump: $heard", heard.isEmpty())
        assertTrue(
            "the copy log kept no line",
            SessionLog.all().any { it.contains("book_level") }
        )
    }

    @Test
    fun a_detail_line_from_the_old_session_is_dropped() {
        StatusLog.generation = { 2L }
        StatusLog.withGeneration(1L) {
            StatusLog.detail("Old session detail line.")
        }

        assertFalse(
            "a late detail line reached the new session's copy log",
            SessionLog.all().any { it.contains("Old session detail line.") }
        )
    }

    @Test
    fun a_detail_line_from_the_current_session_is_kept() {
        StatusLog.generation = { 2L }
        StatusLog.withGeneration(2L) {
            StatusLog.detail("Current session detail line.")
        }

        assertTrue(
            "the current session's detail line was dropped",
            SessionLog.all().any { it.contains("Current session detail line.") }
        )
    }

    @Test
    fun the_progress_raw_line_is_a_detail_line() {
        val source = File("src/main/java/com/fortnitecloudsync/ui/ProgressViewModel.kt").readText()
        assertFalse(
            "the raw progress dump still goes to the drawn status list",
            source.contains("StatusLog.add(LevelXp.logLine")
        )
        assertTrue(
            "the raw progress dump is not kept in the copy log",
            source.contains("StatusLog.detail(LevelXp.logLine")
        )
    }

    @Test
    fun the_battle_royale_start_line_is_a_detail_line() {
        val source = File("src/main/java/com/fortnitecloudsync/ui/MainViewModelShell.kt").readText()
        assertFalse(
            "the launch code and detail are still drawn as status",
            source.contains("log(\"Battle Royale ")
        )
        assertTrue(
            "the battle royale line is not kept in the copy log",
            source.contains("logDetail(\"Battle Royale ")
        )
    }

    @Test
    fun the_quest_template_id_line_is_a_detail_line() {
        val source = File("src/main/java/com/fortnitecloudsync/ui/ProgressViewModel.kt").readText()
        assertFalse(
            "a raw template id is still drawn as status",
            source.contains("StatusLog.add(\n                    \"Quest text:")
        )
        assertTrue(
            "the quest line is not kept in the copy log",
            source.contains("StatusLog.detail(\n                    \"Quest text:")
        )
    }
}
