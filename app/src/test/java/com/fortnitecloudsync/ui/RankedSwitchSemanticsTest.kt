package com.fortnitecloudsync.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Ranked switch is one TalkBack node with its name, state and a working tap. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RankedSwitchSemanticsTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private fun show(rankedOn: Boolean, onToggle: () -> Unit = {}) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val view = ComposeView(activity).apply {
            setContent {
                RankedSwitchRow(rankedOn = rankedOn, onToggle = onToggle)
            }
        }
        activity.setContentView(view)
        compose.waitForIdle()
    }

    @Test
    fun the_ranked_switch_has_a_click_action_that_toggles_it() {
        var toggles = 0
        show(rankedOn = false, onToggle = { toggles++ })
        val node = compose.onNodeWithContentDescription("Ranked")
        node.assertHasClickAction()
        node.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        node.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "off"))
        node.performClick()
        compose.waitForIdle()
        assertEquals(1, toggles)
    }

    @Test
    fun the_ranked_switch_says_on_when_it_is_on() {
        show(rankedOn = true)
        compose.onNodeWithContentDescription("Ranked")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "on"))
    }
}
