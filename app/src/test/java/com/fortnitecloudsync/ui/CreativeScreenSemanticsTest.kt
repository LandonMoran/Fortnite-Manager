package com.fortnitecloudsync.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import com.fortnitecloud.discovery.CreativeIsland
import com.fortnitecloudsync.data.CreativeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Creative screen's start behavior and its plain, island-only content. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CreativeScreenSemanticsTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private fun show(
        state: AppState,
        actions: ShellActions = ShellActions(),
        onBack: () -> Unit = {}
    ) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val view = ComposeView(activity).apply {
            setContent {
                MaterialTheme {
                    CreativeScreen(state = state, actions = actions, onBack = onBack)
                }
            }
        }
        activity.setContentView(view)
        compose.waitForIdle()
    }

    @Test
    fun startIsDisabledWhileTheScreenIsLoading() {
        val island = CreativeIsland(
            code = "3729-0643-9775",
            title = "Some Island"
        )
        show(AppState(creativeSelected = island, isLoading = true))

        compose.onNodeWithContentDescription("Start Some Island. Opens it in Fortnite.")
            .assertIsNotEnabled()
    }

    @Test
    fun backLeavesTheCreativeScreen() {
        var backs = 0
        show(AppState(), onBack = { backs++ })
        compose.onNodeWithContentDescription(CreativeMode.BACK_SPOKEN)
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(1, backs)
    }

    @Test
    fun aSelectedIslandShowsStartWithNoPrivacyWords() {
        val island = CreativeIsland(
            code = "3729-0643-9775",
            title = "Some Island"
        )
        show(AppState(creativeSelected = island))

        compose.onNodeWithContentDescription(CreativeMode.startSpoken("Some Island"))
            .assertIsEnabled()
        compose.onAllNodes(
            hasText("privacy", substring = true, ignoreCase = true),
            useUnmergedTree = true
        ).assertCountEquals(0)
        compose.onAllNodes(
            hasContentDescription("privacy", substring = true, ignoreCase = true),
            useUnmergedTree = true
        ).assertCountEquals(0)
        compose.onAllNodes(
            hasText("Public", substring = true, ignoreCase = true),
            useUnmergedTree = true
        ).assertCountEquals(0)
        compose.onAllNodes(
            hasText("Private", substring = true, ignoreCase = true),
            useUnmergedTree = true
        ).assertCountEquals(0)
    }
}
