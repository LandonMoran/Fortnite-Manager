package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression checks for the Audit 17 UI findings in this batch. */
class Audit17UiTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    @Test
    fun finding_3_progress_notice_is_announced_once_and_drawn_on_home() {
        val shell = source("ui/ShellScreen.kt")
        assertTrue(
            "ShellScreen does not remember the progress notice id",
            shell.contains("var lastProgressNoticeId by remember { mutableStateOf(progress.noticeId) }")
        )
        assertTrue(
            "ShellScreen does not skip an old progress notice",
            shell.contains("if (progress.noticeId > lastProgressNoticeId)")
        )
        assertTrue(
            "ShellScreen does not announce the progress notice",
            shell.contains("view.announceForAccessibility(progress.notice)")
        )
        val home = source("ui/HomeScreen.kt")
        assertTrue("Home does not draw progress.notice", home.contains("Notice(progress.notice)"))
    }

    @Test
    fun finding_7_confirm_dialog_does_not_repeat_the_question_as_body() {
        val shell = source("ui/ShellScreen.kt")
        val dialog = shell.substringAfter("internal fun ConfirmDialog")
        assertTrue(
            "ConfirmDialog still draws a default body equal to the question",
            dialog.contains("text = if (body != question)")
        )
    }

    @Test
    fun finding_8_changed_quest_notice_bumps_its_id() {
        val passes = source("ui/PassesViewModel.kt")
        val publish = passes.substringAfter("private fun publishQuests()")
            .substringBefore("fun setQuestFilter")
        assertTrue(
            "a changed non-blank quest notice keeps the old id",
            publish.contains("questNotice != current.questNotice")
        )
        assertFalse(
            "the id still bumps only when the old notice was blank",
            publish.contains("current.questNotice.isBlank()")
        )
    }

    @Test
    fun finding_9_open_list_clears_the_old_notice() {
        val extras = source("ui/PartyExtras.kt")
        val open = extras.substringAfter("fun openList()").substringBefore("private fun startListLoad()")
        val clearAt = open.indexOf("clearNotice()")
        val busyAt = open.indexOf("if (_state.value.busy)")
        assertTrue("openList does not clear the old notice", clearAt >= 0)
        assertTrue("openList clears the notice after the busy branch", clearAt < busyAt)
    }

    @Test
    fun finding_10_accept_keeps_busy_until_follow_up_list_read_ends() {
        val extras = source("ui/PartyExtras.kt")
        val respond = extras.substringAfter("private fun respond(")
            .substringBefore("private fun friendSentence")
        val followUpAt = respond.indexOf("readList { Session.epicToken() }")
        assertTrue("the follow-up list read is missing", followUpAt >= 0)
        assertTrue(
            "busy clears before the follow-up list read",
            respond.indexOf("busyOperation = null") > followUpAt
        )
        assertTrue(
            "state busy clears before the follow-up list read",
            respond.indexOf("busy = false") > followUpAt
        )
    }
}
