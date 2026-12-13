package com.fortnitecloudsync.ui

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fortnitecloudsync.data.StartFailure
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Start-up never closes without words.
 *
 * The guard draws the tab list and the one spoken line when the last launch
 * closed at start. A healthy launch draws the real screen and says nothing.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class StartGuardTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun safe_mode_shows_the_tab_list_and_the_one_line() {
        rule.setContent {
            StartGuard(safeMode = true) { Text("The first screen") }
        }
        rule.waitForIdle()
        // The one line, as a heading that can be read.
        rule.onNodeWithContentDescription(START_FAILED).assertIsDisplayed()
        // And every tab is still a named tab, so he can open Quests.
        rule.onNodeWithContentDescription("Home").assertIsDisplayed()
        rule.onNodeWithContentDescription("Quests").assertIsDisplayed()
        rule.onNodeWithContentDescription("Battle Pass").assertIsDisplayed()
        // The screen that failed is not drawn.
        rule.onNodeWithText("The first screen").assertDoesNotExist()
    }

    @Test
    fun a_healthy_launch_draws_the_real_screen_and_says_nothing() {
        rule.setContent {
            StartGuard(safeMode = false) { Text("The first screen") }
        }
        rule.waitForIdle()
        rule.onNodeWithContentDescription(START_FAILED).assertDoesNotExist()
    }

    @Test
    fun the_safe_mode_flag_is_read_once_and_cleared() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertFalse(StartFailure.consumeSafeMode(context))
        StartFailure.markStartCrashed(context)
        assertTrue("the next launch opens in safe mode", StartFailure.consumeSafeMode(context))
        assertFalse("the launch after that is normal again", StartFailure.consumeSafeMode(context))
    }

    @Test
    fun only_one_answer_is_given_for_one_start() {
        StartFailure.resetForTest()
        assertTrue(StartFailure.withinStartWindow())
        assertTrue(StartFailure.firstAnswer())
        assertFalse("a second crash in the same start is not answered again",
            StartFailure.firstAnswer())
        StartFailure.startFinished()
        assertFalse(StartFailure.withinStartWindow())
    }
}
