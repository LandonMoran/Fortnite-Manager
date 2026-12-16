package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.PassChoiceLine
import com.fortnitecloudsync.data.PassesUiState
import com.fortnitecloudsync.data.QuestGroupLine
import com.fortnitecloudsync.data.RewardGroupLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A refused passes read says so and draws no empty or fake pass. */
class PassesFailedReadTest {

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
    fun a_refused_read_clears_every_pass_field() {
        val before = PassesUiState(
            loaded = true,
            busy = true,
            questsBusy = true,
            passChoices = listOf(PassChoiceLine("br", "Battle Pass", true)),
            passName = "Battle Pass",
            seasonName = "Chapter 7",
            levelText = "Level 12",
            currencyText = "3 Battle Stars",
            passLine = "Battle Pass: owned.",
            claimLine = "Claiming is off.",
            rewardsNotice = "Rewards did not load.",
            rewardGroups = listOf(RewardGroupLine("Outfits", emptyList())),
            rewardsLine = "1 reward.",
            poolLine = "XP pool.",
            questGroups = listOf(QuestGroupLine("Quests", emptyList())),
            questLine = "1 quest.",
            questFilterLine = "1 quest.",
            questAgeText = "Updated now.",
            questNotice = "Quest text did not load.",
            notice = "Old notice"
        )

        val after = PassesViewModel.failedReadState(before)

        assertTrue(after.loaded)
        assertFalse(after.busy)
        assertFalse(after.questsBusy)
        assertTrue(after.passChoices.isEmpty())
        assertEquals("", after.passName)
        assertEquals("", after.seasonName)
        assertEquals("", after.levelText)
        assertEquals("", after.currencyText)
        assertEquals("", after.passLine)
        assertEquals("", after.claimLine)
        assertEquals("", after.rewardsNotice)
        assertTrue(after.rewardGroups.isEmpty())
        assertEquals("", after.rewardsLine)
        assertEquals("", after.poolLine)
        assertTrue(after.questGroups.isEmpty())
        assertEquals("", after.questLine)
        assertEquals("", after.questFilterLine)
        assertEquals("", after.questAgeText)
        assertEquals(PassesViewModel.QUEST_READ_FAILED, after.questNotice)
    }

    @Test
    fun a_null_token_clears_prior_rewards_before_publish() {
        val source = source("ui/PassesViewModel.kt")
        val refresh = source.substringAfter("fun refresh()").substringBefore("fun choose(")
        assertTrue(
            "refresh must treat a missing account, token or answer as a failed read",
            refresh.contains("account == null || bearer == null || answer == null")
        )
        val branch = refresh
            .substringAfter("if (account == null || bearer == null || answer == null) {")
            .substringBefore("val athena")
        assertTrue("the failed read flag must be set", branch.contains("profileReadFailed = true"))
        assertTrue("the old progress must be cleared", branch.contains("progress = null"))
        assertTrue("the old quest entries must be cleared", branch.contains("entries = emptyList()"))
        assertTrue("the fake empty pass must be cleared", branch.contains("failedReadState(_state.value)"))
        assertTrue("the failure must be spoken", branch.contains("speak("))
        assertTrue("the branch must return before publish", branch.contains("return@launch"))
        val publishAt = refresh.indexOf("publish(kind, season, athena)")
        val guardAt = refresh.indexOf("account == null || bearer == null || answer == null")
        assertTrue("publish must run only after the null check", publishAt > guardAt)
    }

    @Test
    fun the_refresh_keeps_the_refusal_instead_of_discarding_it() {
        val source = source("ui/PassesViewModel.kt")
        val refresh = source.substringAfter("fun refresh()").substringBefore("fun choose(")
        assertTrue("refresh must keep Epic's refusal", refresh.contains("AthenaQuery.answer("))
        assertFalse("refresh must not discard the status", refresh.contains("AthenaQuery.read("))
        assertTrue("refresh must clear the fake pass", refresh.contains("failedReadState("))
        assertTrue("refresh must say the read failed", refresh.contains("The passes read failed."))
    }
}
