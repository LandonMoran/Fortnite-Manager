package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Source checks for audit 18 findings that need Android, network or CI files. */
class Audit18SourceTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    private fun repo(path: String): String {
        val candidates = listOf(File("../$path"), File(path))
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    @Test
    fun late_detail_lines_are_bound_to_the_generation_that_started_the_read() {
        val presence = source("data/PresenceController.kt")
        assertTrue("presence read does not capture its log generation", presence.contains("val logGen = StatusLog.currentGeneration()"))
        assertTrue(
            "presence read does not bind the late detail line",
            presence.contains("StatusLog.withGeneration(logGen)") && presence.contains("StatusLog.detail(")
        )
        val athena = source("ui/AthenaQuery.kt")
        assertTrue("athena answer does not capture its log generation", athena.contains("val logGen = StatusLog.currentGeneration()"))
        assertTrue(
            "athena answer does not bind the late detail line",
            athena.contains("StatusLog.withGeneration(logGen)") && athena.contains("StatusLog.detail(")
        )
    }

    @Test
    fun a_rejected_saved_sign_in_keeps_its_sentence() {
        val activity = source("MainActivity.kt")
        val branch = activity
            .substringAfter("SignInProof.NO_SIGN_IN -> {")
            .substringBefore("}")
        assertTrue(
            "the startup sentence is overwritten by an empty check",
            branch.contains("sessionSentence = check.sentence ?: sessionSentence")
        )
        assertFalse(
            "the old unconditional overwrite is still present",
            branch.contains("sessionSentence = check.sentence\n")
        )
    }

    @Test
    fun chat_load_and_send_ignore_a_paused_app() {
        val chat = source("ui/MainViewModelChat.kt")
        val open = chat.substringAfter("internal fun openChat(").substringBefore("internal fun chatLines(")
        val send = chat.substringAfter("fun sendChat()").substringBefore("private fun chatLines(")
        assertTrue("openChat does not check the app is in front", open.contains("if (!partyShellInFront()) return"))
        assertTrue("openChat does not capture the pause epoch", open.contains("val pauseAtStart = partyPauseEpoch()"))
        assertTrue("openChat has no live guard", open.contains("partyPauseEpoch() == pauseAtStart"))
        assertTrue("sendChat does not check the app is in front", send.contains("if (!partyShellInFront()) return"))
        assertTrue("sendChat does not capture the pause epoch", send.contains("val pauseAtStart = partyPauseEpoch()"))
        assertTrue("sendChat has no live guard", send.contains("partyPauseEpoch() == pauseAtStart"))
    }

    @Test
    fun release_signer_and_ci_workflows_are_safe() {
        val signer = repo("tools/check-release-signer.sh")
        assertTrue("an empty SDK partial dir exits silently", signer.contains("| sort -V | tail -1 || true)"))
        for (path in listOf(
            ".github/workflows/endpoint-catalog.yml",
            ".github/workflows/endpoint-catalog-v2.yml"
        )) {
            val workflow = repo(path)
            val commit = workflow.substringAfter("Commit the generated").substringBefore("run:")
            assertTrue("$path can commit a dispatched branch to main", commit.contains("if: github.ref == 'refs/heads/main'"))
        }
        val dependabot = repo(".github/dependabot.yml")
        assertTrue("dependabot does not watch endpoint-kotlin", dependabot.contains("directory: \"/endpoint-kotlin\""))
    }
}
