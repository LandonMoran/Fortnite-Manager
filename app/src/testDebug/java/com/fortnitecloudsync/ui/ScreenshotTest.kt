package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * One picture of a control, drawn by the real Compose code.
 *
 * A layout fault shows as a changed picture, so a row that is drawn off the screen
 * or collapses to nothing is caught without holding the phone.
 *
 * Debug source set only: the release manifest has no ComponentActivity, so the
 * Compose rule cannot start there.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun a_selected_choice_draws_one_picture() {
        compose.setContent {
            Row {
                ChoiceButton(
                    text = "Open",
                    selected = true,
                    spoken = "Let anyone join your party, selected",
                    onClick = {}
                )
            }
        }
        compose.onRoot().captureRoboImage("build/screenshots/choice-open.png")
    }
}
