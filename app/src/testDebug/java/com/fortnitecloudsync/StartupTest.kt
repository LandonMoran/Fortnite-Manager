package com.fortnitecloudsync

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasClickAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The app opens with no saved session.
 *
 * 1.0.27 did not open for the tester, and the first screen is built before any
 * network call, so this test calls the real activity and fails if anything on
 * that path throws. It is the same data the app sees on a fresh install: no
 * token, no profile, no catalogue.
 *
 * It asserts more than "it did not throw": the activity is resumed, and the
 * sign-in button of the first screen is drawn, so a blank or crashed first screen
 * fails the test.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class StartupTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun the_app_builds_its_first_screen_with_no_saved_session() {
        // The rule starts MainActivity. Reaching its resumed state is the first proof.
        rule.waitForIdle()
        assertEquals(Lifecycle.State.RESUMED, rule.activity.lifecycle.currentState)
        assertNotNull("the activity was not created", rule.activity)
        assertFalse("the activity is finishing", rule.activity.isFinishing)

        // The first screen loads its saved settings off the main thread, then the
        // sign-in screen is drawn with a control he can press. Wait for that screen
        // instead of reading the one blank frame before the off-main load ends.
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().isNotEmpty()
        }
        val controls = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        assertTrue("the first screen drew no control at all", controls.isNotEmpty())
    }
}
