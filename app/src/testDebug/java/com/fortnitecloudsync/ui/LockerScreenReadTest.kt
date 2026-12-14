package com.fortnitecloudsync.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.fortnitecloudsync.data.LockerActions
import com.fortnitecloudsync.data.LockerItemLine
import com.fortnitecloudsync.data.LockerSlotLine
import com.fortnitecloudsync.data.LockerUiState
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Locker screen as it is drawn.
 *
 * The tab must show the slots and say one line while the item names are still
 * loading, and a failed item read must offer Try again. A tap on a cosmetic row
 * must be a real control.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class LockerScreenReadTest {

    @get:Rule
    val rule = createComposeRule()

    private val slots = listOf(LockerSlotLine("skin", "Skin", "Charlotte-Sensei"))

    private val item = LockerItemLine(
        templateId = "AthenaCharacter:Character_LethalPoison",
        name = "Charlotte-Sensei",
        archived = false,
        hasStyles = true
    )

    @Test
    fun the_slots_and_one_line_are_on_screen_before_the_item_names_arrive() {
        rule.setContent {
            LockerTab(
                state = LockerUiState(
                    loaded = true,
                    slots = slots,
                    items = emptyList(),
                    notice = LockerWords.ITEMS_STARTED,
                    noticeId = 1
                ),
                actions = LockerActions()
            )
        }
        rule.waitForIdle()

        rule.onNodeWithContentDescription(slotSentence(slots.single())).assertIsDisplayed()
        rule.onNodeWithContentDescription(LockerWords.ITEMS_STARTED).assertIsDisplayed()
        // No failed read, so nothing offers Try again yet.
        rule.onNodeWithContentDescription("Try again. Read your items once more.")
            .assertDoesNotExist()
    }

    @Test
    fun a_failed_item_read_offers_try_again_and_calls_it() {
        var tried = 0
        rule.setContent {
            LockerTab(
                state = LockerUiState(
                    loaded = true,
                    slots = slots,
                    openKey = "skin",
                    openLabel = "Skin",
                    items = listOf(item),
                    itemsFailed = true,
                    notice = LockerWords.PAGE_FAILED,
                    noticeId = 2
                ),
                actions = LockerActions(tryAgain = { tried += 1 })
            )
        }
        rule.waitForIdle()

        // The row already read stays on screen, so the list is never emptied.
        rule.onNodeWithContentDescription(
            "Charlotte-Sensei. Choose to hear this item and open its styles."
        ).assertIsDisplayed()
        rule.onNodeWithContentDescription("Try again. Read your items once more.").performClick()
        assertEquals(1, tried)
    }

    @Test
    fun a_tap_on_a_cosmetic_row_opens_that_item() {
        var opened = ""
        rule.setContent {
            LockerTab(
                state = LockerUiState(
                    loaded = true,
                    slots = slots,
                    openKey = "skin",
                    openLabel = "Skin",
                    items = listOf(item)
                ),
                actions = LockerActions(openItem = { id -> opened = id })
            )
        }
        rule.waitForIdle()

        rule.onNodeWithContentDescription(
            "Charlotte-Sensei. Choose to hear this item and open its styles."
        ).performClick()

        assertEquals("AthenaCharacter:Character_LethalPoison", opened)
    }
}
