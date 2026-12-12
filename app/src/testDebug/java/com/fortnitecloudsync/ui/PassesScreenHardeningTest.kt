package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.PassChoiceLine
import com.fortnitecloudsync.data.PassesActions
import com.fortnitecloudsync.data.PassesUiState
import com.fortnitecloudsync.data.RewardGroupLine
import com.fortnitecloudsync.data.RewardRowLine
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The new Passes state must draw with the data the app sees at start, and with
 * the small shapes a reply can hold: empty, one item, and two categories that
 * share a title.
 *
 * The 1.0.27 screen is called with the same composables the app uses, so a throw
 * here is a throw in the app.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class PassesScreenHardeningTest {

    @get:Rule
    val rule = createComposeRule()

    private fun reward(name: String) = RewardRowLine(
        offerId = "Offer_$name",
        name = name,
        typeName = "Outfit",
        priceText = "free",
        isFree = true,
        cost = 0,
        claimed = false,
        description = "",
        claimLabel = "Claim $name, free reward.",
        canClaim = false
    )

    @Test
    fun the_first_state_the_app_draws_is_empty_and_it_draws() {
        rule.setContent { PassesTab(state = PassesUiState(), actions = PassesActions()) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Refresh your passes").assertIsDisplayed()
    }

    @Test
    fun one_pass_one_category_and_one_reward_draw() {
        rule.setContent {
            PassesTab(
                state = PassesUiState(
                    loaded = true,
                    passChoices = listOf(PassChoiceLine("br", "Battle Pass", true)),
                    passName = "Battle Pass",
                    seasonName = "Infinite Season 1",
                    levelText = "Level 1",
                    currencyText = "1 Battle Star",
                    rewardGroups = listOf(RewardGroupLine("Rosie", listOf(reward("Rosie")))),
                    rewardsLine = "1 reward."
                ),
                actions = PassesActions()
            )
        }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Battle Pass, Infinite Season 1").assertIsDisplayed()
        rule.onNodeWithContentDescription("Rosie, 1 reward").assertIsDisplayed()
    }

    @Test
    fun two_categories_with_the_same_title_do_not_crash_the_list() {
        rule.setContent {
            PassesTab(
                state = PassesUiState(
                    loaded = true,
                    passName = "LEGO Pass",
                    rewardGroups = listOf(
                        RewardGroupLine("Rewards", listOf(reward("Brick One"))),
                        RewardGroupLine("Rewards", listOf(reward("Brick Two")))
                    ),
                    rewardsLine = "2 rewards."
                ),
                actions = PassesActions()
            )
        }
        // A duplicate lazy-column key throws during composition. Reaching idle is
        // the proof that this state no longer does. Both groups are drawn.
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription("Rewards, 1 reward").assertCountEquals(2)
    }

    @Test
    fun a_reward_with_a_blank_name_still_says_a_name() {
        rule.setContent {
            PassesTab(
                state = PassesUiState(
                    loaded = true,
                    rewardGroups = listOf(
                        RewardGroupLine("", listOf(reward("")))
                    )
                ),
                actions = PassesActions()
            )
        }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Unnamed reward. Outfit, free reward, not claimed.")
            .assertIsDisplayed()
    }
}
