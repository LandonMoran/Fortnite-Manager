package com.fortnitecloudsync.ui

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fortnitecloudsync.data.LockerActions
import com.fortnitecloudsync.data.LockerSlotLine
import com.fortnitecloudsync.data.LockerUiState
import com.fortnitecloudsync.data.PassChoiceLine
import com.fortnitecloudsync.data.PassesActions
import com.fortnitecloudsync.data.PassesUiState
import com.fortnitecloudsync.data.QuestGroupLine
import com.fortnitecloudsync.data.QuestRowLine
import com.fortnitecloudsync.data.RewardGroupLine
import com.fortnitecloudsync.data.RewardRowLine
import com.fortnitecloudsync.data.OwnedSpriteGroupLine
import com.fortnitecloudsync.data.OwnedSpriteLine
import com.fortnitecloudsync.data.OwnedSpritesActions
import com.fortnitecloudsync.data.OwnedSpritesUiState
import com.fortnitecloudsync.data.model.FortniteSetting
import com.fortnitecloudsync.data.model.SettingChoice
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The reading rules that only the real composables can prove: one merged node per
 * row, a heading that is a heading, and no live region over a list.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class ComposeSemanticsTest {

    @get:Rule
    val rule = createComposeRule()

    private val quest = "Damage opponents beyond 50 meters. 1,351 of 2,000. 10,000 XP."

    @Test
    fun a_quest_row_is_one_node_with_one_sentence() {
        rule.setContent {
            QuestsTab(
                state = PassesUiState(
                    loaded = true,
                    questGroups = listOf(
                        QuestGroupLine(
                            "Daily",
                            listOf(QuestRowLine("Quest_S44_BP_BR_C1_04", quest))
                        )
                    ),
                    questLine = "1 quest in 1 group."
                ),
                actions = PassesActions()
            )
        }
        // One node, and its name is the whole sentence.
        val row = rule.onNodeWithContentDescription(quest)
        row.assertIsDisplayed()
        // No live region on a row, so a long list does not talk over itself.
        row.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        // The inner text was cleared, so no second node repeats the sentence.
        rule.onNodeWithText(quest).assertDoesNotExist()
    }

    @Test
    fun a_quest_group_heading_is_a_heading_with_its_count() {
        rule.setContent {
            QuestsTab(
                state = PassesUiState(
                    loaded = true,
                    questGroups = listOf(
                        QuestGroupLine(
                            "Daily",
                            (1..12).map { QuestRowLine("q$it", quest) }
                        )
                    ),
                    questLine = "12 quests in 1 group."
                ),
                actions = PassesActions()
            )
        }
        rule.onNodeWithContentDescription("Daily, 12 quests")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertIsDisplayed()
    }

    @Test
    fun the_reward_row_is_one_node_and_its_claim_button_names_the_reward() {
        val reward = RewardRowLine(
            offerId = "Offer_1",
            name = "Sprite Falls",
            typeName = "Outfit",
            priceText = "free",
            isFree = true,
            cost = 0,
            claimed = false,
            description = "",
            claimLabel = "Claim Sprite Falls, free reward."
        )
        rule.setContent {
            PassesTab(
                state = PassesUiState(
                    loaded = true,
                    rewardGroups = listOf(RewardGroupLine("Outfits", listOf(reward))),
                    rewardsLine = "1 reward."
                ),
                actions = PassesActions()
            )
        }
        val row = rule.onNodeWithContentDescription(
            "Sprite Falls. Outfit, free reward, not claimed."
        )
        row.assertIsDisplayed()
        // No live region on a row, so a long list does not talk over itself.
        row.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        // The button says what it does and to what.
        rule.onNodeWithContentDescription("Claim Sprite Falls, free reward.").assertIsDisplayed()
        // The group heading is a heading with its count.
        rule.onNodeWithContentDescription("Outfits, 1 reward")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertIsDisplayed()
    }

    @Test
    fun each_pass_choice_is_one_node_and_says_its_name_and_state() {
        rule.setContent {
            PassesTab(
                state = PassesUiState(
                    loaded = true,
                    passChoices = listOf(
                        PassChoiceLine("br", "Battle Pass", false),
                        PassChoiceLine("juno", "LEGO Pass", true),
                        PassChoiceLine("music", "Music Pass", false)
                    ),
                    passName = "LEGO Pass",
                    levelText = "Level 22 of 29",
                    currencyText = "3 pass currency",
                    passLine = "LEGO Pass: not owned.",
                    claimLine = "Claiming is off on the LEGO Pass. The claim is not proved for this pass."
                ),
                actions = PassesActions()
            )
        }
        // The chosen pass says its name and that it is chosen, in one node.
        rule.onNodeWithContentDescription("LEGO Pass, chosen")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
            .assertIsDisplayed()
        // The other two say their names only.
        rule.onNodeWithContentDescription("Battle Pass").assertIsDisplayed()
        rule.onNodeWithContentDescription("Music Pass").assertIsDisplayed()
        // A mode id is never read aloud.
        rule.onNodeWithContentDescription("juno").assertDoesNotExist()
        rule.onNodeWithContentDescription("music").assertDoesNotExist()
    }

    @Test
    fun a_reward_on_a_pass_with_no_proved_claim_has_no_claim_button() {
        val reward = RewardRowLine(
            offerId = "Offer_1",
            name = "Sprite Falls",
            typeName = "Outfit",
            priceText = "free",
            isFree = true,
            cost = 0,
            claimed = false,
            description = "",
            claimLabel = "Claim Sprite Falls, free reward.",
            canClaim = false
        )
        rule.setContent {
            PassesTab(
                state = PassesUiState(
                    loaded = true,
                    passChoices = listOf(PassChoiceLine("juno", "LEGO Pass", true)),
                    claimLine = "Claiming is off on the LEGO Pass. The claim is not proved for this pass.",
                    rewardGroups = listOf(RewardGroupLine("LEGO Pass", listOf(reward))),
                    rewardsLine = "1 reward."
                ),
                actions = PassesActions()
            )
        }
        rule.onNodeWithContentDescription("Sprite Falls. Outfit, free reward, not claimed.")
            .assertIsDisplayed()
        // Nothing to tap, so no claim is ever sent for this pass.
        rule.onNodeWithContentDescription("Claim Sprite Falls, free reward.")
            .assertDoesNotExist()
    }

    @Test
    fun his_sprite_is_one_node_with_one_sentence() {
        rule.setContent {
            SpritesTab(
                state = OwnedSpritesUiState(
                    loaded = true,
                    heading = "Your Sprites, grouped by Chapter and Season.",
                    countLine = "2 Sprites in 1 group.",
                    groups = listOf(
                        OwnedSpriteGroupLine(
                            "Chapter 7 Season 3, 2 Sprites",
                            listOf(
                                OwnedSpriteLine("Spitfire_Variation_A", "Fire Sprite, level 1 of 5, not mastered."),
                                OwnedSpriteLine("Water_Variant_Base", "Water Sprite, level 1 of 5, not mastered.")
                            )
                        )
                    ),
                    dustLine = "210 Sprite Dust.",
                    starterLine = "Your starter Sprite is the Fire Sprite.",
                    totalCount = 2,
                    groupCount = 1
                ),
                actions = OwnedSpritesActions()
            )
        }
        val row = rule.onNodeWithContentDescription("Water Sprite, level 1 of 5, not mastered.")
        row.assertIsDisplayed()
        // No live region on a Sprite, so two Sprites never talk over each other.
        row.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        // The inner text was cleared, so no second node repeats the sentence.
        rule.onNodeWithText("Water Sprite, level 1 of 5, not mastered.").assertDoesNotExist()
        // The Dust and the starter are one line each, not part of a Sprite node.
        rule.onNodeWithContentDescription("210 Sprite Dust.").assertIsDisplayed()
        rule.onNodeWithContentDescription("Your starter Sprite is the Fire Sprite.").assertIsDisplayed()
        // The heading is a heading, its count is its own line, and the Chapter
        // and Season heading over his Sprite is a heading too.
        rule.onNodeWithContentDescription("Your Sprites, grouped by Chapter and Season.")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertIsDisplayed()
        rule.onNodeWithContentDescription("2 Sprites in 1 group.").assertIsDisplayed()
        rule.onNodeWithContentDescription("Chapter 7 Season 3, 2 Sprites")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertIsDisplayed()
        // There is no filter control: every Sprite he owns is already on screen.
        rule.onNodeWithContentDescription("Show all my Sprites, including past seasons")
            .assertDoesNotExist()
    }

    @Test
    fun every_season_is_a_heading_and_every_sprite_is_still_one_node() {
        rule.setContent {
            SpritesTab(
                state = OwnedSpritesUiState(
                    loaded = true,
                    heading = "Your Sprites, grouped by Chapter and Season.",
                    countLine = "3 Sprites in 2 groups.",
                    groups = listOf(
                        OwnedSpriteGroupLine(
                            "Chapter 7 Season 3, 2 Sprites",
                            listOf(
                                OwnedSpriteLine("Spitfire_Variation_A", "Fire Sprite, level 1 of 5, not mastered."),
                                OwnedSpriteLine("Water_Variant_Base", "Water Sprite, level 1 of 5, not mastered.")
                            )
                        ),
                        OwnedSpriteGroupLine(
                            "Sprites the catalogue did not name, 1 Sprite",
                            listOf(OwnedSpriteLine("Old_Sock_Variant_Base", "Old Sock, level 1 of 5, not mastered."))
                        )
                    ),
                    totalCount = 3,
                    groupCount = 2
                ),
                actions = OwnedSpritesActions()
            )
        }
        rule.onNodeWithContentDescription("Chapter 7 Season 3, 2 Sprites")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertIsDisplayed()
        rule.onNodeWithContentDescription("Sprites the catalogue did not name, 1 Sprite")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertIsDisplayed()
        rule.onNodeWithContentDescription("Old Sock, level 1 of 5, not mastered.").assertIsDisplayed()
        // No control hides a season, and nothing says Epic dropped a Sprite.
        rule.onNodeWithContentDescription("Show only this season's Sprites").assertDoesNotExist()
        // A raw inventory key never reaches a node.
        rule.onNodeWithText("Old_Sock_Variant_Base").assertDoesNotExist()
    }

    @Test
    fun a_locker_slot_is_one_node() {
        rule.setContent {
            LockerTab(
                state = LockerUiState(
                    loaded = true,
                    slots = listOf(LockerSlotLine("skins", "Skins", "Peely"))
                ),
                actions = LockerActions()
            )
        }
        val row = rule.onNodeWithContentDescription(
            "Skins: Peely. Choose to open every Skins item you own."
        )
        row.assertIsDisplayed()
        rule.onNodeWithText("Peely").assertDoesNotExist()
    }

    @Test
    fun the_copy_log_button_says_its_sentence_once() {
        rule.setContent { CopyLogButton(messages = listOf("Line one.", "Line two.")) }
        rule.onNodeWithContentDescription(CopyLogWords.LABEL).assertIsDisplayed()
        // The short words drawn on the button are cleared, so they are not a
        // second thing said after the sentence.
        rule.onNodeWithText(CopyLogWords.SHORT).assertDoesNotExist()
    }

    @Test
    fun a_settings_choice_is_one_focus_stop() {
        val setting = FortniteSetting(
            id = "Graphics/MotionBlur",
            section = "Graphics",
            key = "MotionBlur",
            label = "Motion blur",
            description = "",
            showDescription = false,
            kind = "choice",
            value = "Off",
            display = "",
            choices = listOf(
                SettingChoice(value = "On", label = "On"),
                SettingChoice(value = "Off", label = "Off")
            ),
            gameDefault = null,
            min = 0.0,
            max = 0.0,
            step = 1.0,
            decimals = 0,
            changed = false
        )
        rule.setContent {
            ChoiceSettingDialog(setting = setting, onApply = { _, _ -> }, onDismiss = {})
        }
        // The row is the choice: it carries the name and the state.
        rule.onNodeWithContentDescription("Off. Selected.").assertIsDisplayed()
        rule.onNodeWithContentDescription("On. Choose this value.").assertIsDisplayed()
        // The drawn circle is not a second stop that fires the same change.
        assertEquals(0, rule.onAllNodes(isSelectable()).fetchSemanticsNodes().size)
    }

    @Test
    fun a_keybind_row_says_the_display_name_not_the_internal_key() {
        val setting = FortniteSetting(
            id = "Keyboard/Interact",
            section = "Keyboard",
            key = "Interact",
            label = "Interact",
            description = "",
            showDescription = false,
            kind = "keybind",
            value = "Gamepad_FaceButton_Bottom",
            display = "A",
            choices = emptyList(),
            gameDefault = null,
            min = 0.0,
            max = 0.0,
            step = 1.0,
            decimals = 0,
            changed = false
        )
        rule.setContent { SettingRow(setting = setting, onClick = {}) }
        rule.onNodeWithContentDescription("Interact, A. Read only.").assertExists()
        rule.onNodeWithContentDescription("Interact, Gamepad_FaceButton_Bottom. Read only.")
            .assertDoesNotExist()
    }
}
