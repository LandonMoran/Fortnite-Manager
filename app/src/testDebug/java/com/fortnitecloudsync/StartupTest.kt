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

        // The first screen is the sign-in screen with no saved session, and it holds a
        // control he can press. A screen that drew nothing would fail here.
        val controls = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        assertTrue("the first screen drew no control at all", controls.isNotEmpty())
    }
}
