package com.fortnitecloudsync

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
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
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class StartupTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun the_app_builds_its_first_screen_with_no_saved_session() {
        // The rule starts MainActivity. Reaching its resumed state is the proof.
        rule.waitForIdle()
    }
}
