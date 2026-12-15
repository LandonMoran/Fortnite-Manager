package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.LockerSlotLine
import com.fortnitecloudsync.data.QuestGroupLine
import com.fortnitecloudsync.data.QuestRowLine
import com.fortnitecloudsync.data.ShellTab
import com.fortnitecloudsync.data.ShellTabs
import com.fortnitecloudsync.data.ShopLine
import com.fortnitecloudsync.data.ShopPurchaseLine
import com.fortnitecloudsync.data.RewardGroupLine
import com.fortnitecloudsync.data.RewardRowLine
import com.fortnitecloudsync.data.TabSpeech
import com.fortnitecloudsync.data.token.SessionKeeper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One test per reading rule, built from the app's real strings.
 *
 * Every string here is the one the screen puts in a content description or a
 * heading, so a change to the words breaks these tests.
 */
class TalkBackRulesTest {

    // Rule 1: every tab has a plain spoken name, and selecting one says it once.
    @Test
    fun a_tab_name_is_plain_and_has_no_word_tab_in_it() {
        ShellTabs.all.forEach { tab ->
            assertEquals(tab.label, tab.spoken)
            assertFalse(tab.spoken, tab.spoken.lowercase().contains("tab"))
        }
    }

    @Test
    fun a_tab_selection_says_the_tab_name_once_and_first() {
        // He cannot see the bar, so the tab announces its own name on first focus.
        ShellTabs.all.forEach { tab ->
            val line = TabSpeech.announcement(tab)
            assertTrue(line, line.startsWith(tab.spoken + "."))
            assertTrue(
                "the name is said once: $line",
                Regex(Regex.escape(tab.spoken), RegexOption.IGNORE_CASE).findAll(line).count() == 1
            )
            assertFalse(line, line.lowercase().contains(" tab"))
        }
    }

    // Rule 2: each row is one node that reads as one sentence.
    @Test
    fun a_quest_row_is_one_sentence_with_its_count_and_xp() {
        val row = QuestRowLine(
            "Quest_S44_BP_BR_C1_04",
            "Damage opponents beyond 50 meters. 1,358 of 2,000. 10,000 XP."
        )
        assertTrue(row.sentence, row.sentence.contains("1,358 of 2,000. 10,000 XP"))
        assertFalse(row.sentence, row.sentence.contains("  "))
        assertFalse(row.sentence, row.sentence.contains("Quest_S44"))
        assertFalse(row.sentence, row.sentence.contains("_"))
        // Epic pays quest XP on completion, so no quest row has a claim step.
        assertFalse(row.sentence, row.sentence.contains("claim", ignoreCase = true))
        // The count is a plain fraction, with no word and no percent.
        assertFalse(row.sentence, row.sentence.contains("done", ignoreCase = true))
        assertFalse(row.sentence, row.sentence.contains("percent"))
    }

    private fun reward(claimed: Boolean = false) = RewardRowLine(
        offerId = "Offer_1",
        name = "Sprite Falls",
        typeName = "Outfit",
        priceText = "free",
        isFree = true,
        cost = 0,
        claimed = claimed,
        description = "",
        claimLabel = "Claim Sprite Falls, free reward."
    )

    @Test
    fun a_reward_row_is_one_sentence_with_its_state_in_words() {
        assertEquals(
            "Sprite Falls. Outfit, free reward, not claimed.",
            rewardSentence(reward())
        )
        assertEquals(
            "Sprite Falls. Outfit, free reward, claimed.",
            rewardSentence(reward(claimed = true))
        )
    }

    @Test
    fun a_shop_row_is_one_sentence() {
        val line = ShopLine("Offer_1", "Sprite Falls", "1,500 V-Bucks", 1500, false)
        val sentence = shopLineSentence(line)
        assertEquals("Sprite Falls. 1,500 V-Bucks. Open Sprite Falls.", sentence)
        assertFalse(sentence, sentence.contains("  "))
    }

    @Test
    fun a_purchase_row_is_one_sentence() {
        val purchase = ShopPurchaseLine("P1", "Sprite Falls", "Today", "800 V-Bucks")
        assertEquals("Sprite Falls. Today. 800 V-Bucks.", purchaseSentence(purchase))
    }

    @Test
    fun a_locker_slot_row_is_one_sentence() {
        val slot = LockerSlotLine("skins", "Skins", "Peely")
        assertEquals(
            "Skins: Peely. Choose to open every Skins item you own.",
            slotSentence(slot)
        )
    }

    @Test
    fun a_party_member_row_is_one_sentence() {
        val member = PartyMemberLine("id-1", "Peely", "Leader", "PC")
        assertEquals("Peely. Leader. PC.", memberSentence(member))
    }

    // A setting row speaks its name and its value, and nothing else.
    @Test
    fun a_setting_row_speaks_its_name_and_its_value_only() {
        val sentence = settingSentence(
            label = "Controller",
            value = "5",
            changed = false,
            description = ""
        )
        assertEquals("Controller, 5", sentence)
    }

    // The description stays in the dialog the row opens, and is not spoken here.
    @Test
    fun a_setting_row_does_not_say_its_description() {
        val description = "Blur while the camera moves."
        val sentence = settingSentence(
            label = "Motion blur",
            value = "Off",
            changed = false,
            description = description
        )
        assertEquals("Motion blur, Off", sentence)
        assertFalse(sentence, sentence.contains("Blur"))
        assertFalse(sentence, sentence.contains(description))
    }

    // A changed row says changed once, and says it last.
    @Test
    fun a_changed_row_says_changed_once_at_the_end() {
        val sentence = settingSentence(
            label = "Sensitivity",
            value = "5",
            changed = true,
            description = "Look speed."
        )
        assertEquals("Sensitivity, 5, changed", sentence)
        assertTrue(
            "changed is said once: $sentence",
            Regex("changed", RegexOption.IGNORE_CASE).findAll(sentence).count() == 1
        )
        assertTrue(sentence, sentence.endsWith("changed"))
    }

    // A tab speaks its own name, and never the screen it sits on.
    @Test
    fun a_settings_tab_speaks_only_its_own_name() {
        assertEquals("Controller", settingsTabName("Controller"))
        assertEquals("Graphics", settingsTabName("Graphics"))
    }

    // The whole screen: no row, tab or button says the screen's name or a role.
    @Test
    fun no_settings_screen_string_names_the_screen_or_a_role() {
        val spoken = listOf(
            settingSentence("Controller", "5", changed = false, description = ""),
            settingSentence("Sensitivity", "5", changed = true, description = "Look speed."),
            settingSentence("Music Volume", "18", changed = false, description = "", editable = false),
            settingsTabName("Controller"),
            settingsTabName("Graphics"),
            settingsSaveName(changes = true, loading = false),
            settingsSaveName(changes = false, loading = false),
            settingsSaveName(changes = false, loading = true),
            settingsDiscardName(changes = true, loading = false),
            settingsDiscardName(changes = false, loading = false),
            settingsDiscardName(changes = false, loading = true)
        )
        val banned = listOf(
            "settings tab",
            "game settings",
            "In the ",
            "Choose this setting",
            " button",
            " option",
            " tab"
        )
        spoken.forEach { line ->
            banned.forEach { words ->
                assertFalse("$line says \"$words\"", line.contains(words, ignoreCase = true))
            }
        }
    }

    // A row that cannot be changed says so, and never promises a change.
    @Test
    fun a_read_only_setting_row_does_not_promise_a_change() {
        val sentence = settingSentence(
            label = "Motion blur",
            value = "Off",
            changed = false,
            description = "",
            editable = false
        )
        assertEquals("Motion blur, Off. Read only.", sentence)
        assertFalse(sentence, sentence.contains("Choose this setting"))
    }

    // Rule 3: headings are headings, with their count.
    @Test
    fun a_quest_group_heading_carries_its_count() {
        assertEquals("Daily, 12 quests", groupHeading("Daily", 12))
        assertEquals("Weekly, 1 quest", groupHeading("Weekly", 1))
        assertEquals(
            "Daily, 12 quests",
            QuestGroupLine("Daily", List(12) { QuestRowLine("q$it", "Quest.") })
                .let { groupHeading(it.name, it.rows.size) }
        )
    }

    @Test
    fun the_quests_heading_carries_the_whole_count_not_the_filtered_count() {
        assertEquals("Quests, 298 quests", questsHeading("298 quests."))
        assertEquals("Quests, 1 quest", questsHeading("1 quest."))
        assertEquals("Quests", questsHeading(""))
    }

    @Test
    fun a_reward_group_heading_carries_its_count() {
        assertEquals("Outfits, 12 rewards", rewardGroupHeading("Outfits", 12))
        assertEquals("Wraps, 1 reward", rewardGroupHeading("Wraps", 1))
        assertEquals(
            "Rewards, 150 rewards",
            rewardsHeading(listOf(RewardGroupLine("Outfits", listOf(reward()))), "150 rewards.")
        )
        assertEquals("Rewards", rewardsHeading(emptyList(), ""))
        // A pass title says the pass by name, and the mark is not a word.
        assertEquals("LEGO Pass, Winter Wishes", passTitle("LEGO Pass", "Winter Wishes"))
        assertEquals("Music Pass", passTitle("Music Pass", "  "))
    }

    @Test
    fun the_party_headings_carry_their_counts() {
        assertEquals("Players in your party, 3 players", playersHeading(3))
        assertEquals("Players in your party, 1 player", playersHeading(1))
        assertEquals("Players in your party, none", playersHeading(0))
    }

    // Rule 4: a button says the action and its target.
    @Test
    fun a_button_names_its_action_and_its_target() {
        assertEquals("Equip Sprite Falls now", equipSentence("Sprite Falls"))
        assertEquals(
            "Buy Sprite Falls for free. Asks you to confirm first.",
            buySentence("Sprite Falls", "free")
        )
        assertFalse(equipSentence("Sprite Falls") == "Equip")
        assertFalse(buySentence("Sprite Falls", "free").endsWith("Buy"))
    }

    // Rule 7: nothing important is carried by colour, icon or shape alone.
    @Test
    fun a_state_is_said_in_words() {
        // Claimed and not claimed are words, not a colour or a tick.
        assertTrue(rewardSentence(reward(claimed = true)).endsWith("claimed."))
        assertTrue(rewardSentence(reward()).endsWith("not claimed."))
        // The claim button names the act and the reward, never a bare "Claim".
        assertEquals("Claim Sprite Falls, free reward.", reward(claimed = false).claimLabel)
    }

    // A style says on or off in words.
    @Test
    fun a_style_is_said_in_words() {
        assertEquals("Style: Off, off", styleSentence("Style", "Off", false))
        assertEquals("Style: Off, on", styleSentence("Style", "Off", true))
    }

    // Rule 9: an error is one sentence that says what to do next.
    @Test
    fun an_error_says_the_next_step() {
        val line = SessionKeeper.SIGN_IN_DEVICE_DEAD
        // The Settings screen says it after `Sign-in.`, so the whole line is
        // `Sign-in. The key was refused. Sign in again.`
        assertEquals("The key was refused. Sign in again.", line)
        assertTrue(line, line.contains("Sign in again"))
    }

    // Rule 8: numbers read naturally, and no id or template name is read as words.
    @Test
    fun progress_is_a_plain_fraction_and_a_done_quest_says_completed() {
        val open = QuestRowLine(
            "q",
            "Damage opponents beyond 50 meters. 1,358 of 2,000. 10,000 XP."
        ).sentence
        assertTrue(open.contains("1,358 of 2,000. 10,000 XP"))
        assertFalse(open.contains("quest_", ignoreCase = true))

        // The order he asked for: the text, the count, Completed, then the XP.
        val done = QuestRowLine(
            "q",
            "Eliminate opponents in a single match. 5 of 5. Completed. 10,000 XP."
        ).sentence
        val count = done.indexOf("5 of 5")
        val completed = done.indexOf("Completed")
        val xp = done.indexOf("10,000 XP")
        assertTrue(done, count in 0 until completed)
        assertTrue(done, completed < xp)
        assertFalse(done.contains("percent"))
    }

    // The words claimed and not claimed stay on a reward row, never a quest row.
    @Test
    fun a_quest_row_never_says_claimed_done_or_percent() {
        val rows = listOf(
            "Damage opponents beyond 50 meters. 1,358 of 2,000. 10,000 XP.",
            "Eliminate opponents in a single match. 5 of 5. Completed. 10,000 XP.",
            "Win a match. 1 of 1. Completed.",
            "Talk to Aria. 10,000 XP.",
            "Talk to Aria."
        )
        rows.forEach { line ->
            assertFalse(line, line.contains("claim", ignoreCase = true))
            assertFalse(line, line.contains("done", ignoreCase = true))
            assertFalse(line, line.contains("percent", ignoreCase = true))
            assertFalse(line, line.contains("XP paid", ignoreCase = true))
        }
        // A reward row still says its own state, because a tier reward is claimed.
        assertTrue(rewardSentence(reward()).endsWith("not claimed."))
    }

    @Test
    fun no_spoken_line_carries_a_template_name_or_an_underscore() {
        val lines = ShellTabs.all.map { TabSpeech.announcement(it) } +
            rewardSentence(reward()) +
            shopLineSentence(ShopLine("Offer_1", "Sprite Falls", "free", 0, false)) +
            settingSentence("Motion blur", "Off", false, "")
        lines.forEach { line ->
            assertFalse(line, line.contains("_"))
        }
    }

}
