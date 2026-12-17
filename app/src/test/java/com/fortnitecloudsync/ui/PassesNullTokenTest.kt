package com.fortnitecloudsync.ui

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.fortnitecloudsync.data.PassChoiceLine
import com.fortnitecloudsync.data.PassesUiState
import com.fortnitecloudsync.data.QuestGroupLine
import com.fortnitecloudsync.data.QuestRowLine
import com.fortnitecloudsync.data.RewardGroupLine
import com.fortnitecloudsync.data.RewardRowLine
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * A missing token must never turn the last account's claimed rewards into
 * unclaimed rows. The Passes tab shows the failed read instead.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PassesNullTokenTest {

    private class EmptyTransport : PartyTransport {
        override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, "{}")
    }

    private fun claimedReward() = RewardRowLine(
        offerId = "Offer_Claimed",
        name = "Peely",
        typeName = "Outfit",
        priceText = "free",
        isFree = true,
        cost = 0,
        claimed = true,
        description = "",
        claimLabel = "Peely, claimed",
        canClaim = true,
        costKnown = true
    )

    @Suppress("UNCHECKED_CAST")
    private fun setState(viewModel: PassesViewModel, state: PassesUiState) {
        val field = PassesViewModel::class.java.getDeclaredField("_state")
        field.isAccessible = true
        (field.get(viewModel) as MutableStateFlow<PassesUiState>).value = state
    }

    @Test
    fun a_null_token_never_shows_a_prior_claimed_reward_as_unclaimed() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = PassesViewModel(app, EmptyTransport())
        val before = PassesUiState(
            loaded = true,
            busy = false,
            passChoices = listOf(PassChoiceLine("br", "Battle Pass", true)),
            passName = "Battle Pass",
            seasonName = "Chapter 7",
            rewardGroups = listOf(RewardGroupLine("Outfits", listOf(claimedReward()))),
            rewardsLine = "1 reward.",
            questGroups = listOf(
                QuestGroupLine("Quests", listOf(QuestRowLine("Quest_1", "Open chests 0/5")))
            ),
            questLine = "1 quest."
        )
        setState(viewModel, before)

        viewModel.refresh()
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val now = viewModel.state.value
            if (!now.busy && now.notice.startsWith("The passes read failed.")) break
            Thread.sleep(10)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val after = viewModel.state.value
        assertTrue("the failed read must finish", after.loaded)
        assertFalse("the failed read must not stay busy", after.busy)
        assertTrue(
            "the old reward row stayed on screen",
            after.rewardGroups.none { group -> group.rows.any { it.offerId == "Offer_Claimed" } }
        )
        assertTrue("the old quest rows stayed on screen", after.questGroups.isEmpty())
        assertTrue(
            "the failure was not spoken: ${after.notice}",
            after.notice.startsWith("The passes read failed.")
        )
        assertTrue(
            "a missing sign-in must say the sign-in failed: ${after.notice}",
            after.notice.contains("Not signed in")
        )
        assertFalse(
            "a missing sign-in must not be called a connection problem: ${after.notice}",
            after.notice.contains("Epic did not answer")
        )
    }
}
