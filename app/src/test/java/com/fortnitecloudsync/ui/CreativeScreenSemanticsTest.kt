package com.fortnitecloudsync.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import com.fortnitecloud.discovery.CreativeIsland
import com.fortnitecloud.discovery.IslandPrivacy
import com.fortnitecloudsync.data.CreativeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Creative screen's privacy section and its launch behavior. */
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
    fun startWaitsWhileTheIslandPrivacyIsStillLoading() {
        val island = CreativeIsland(
            code = "3729-0643-9775",
            title = "Some Island",
            privacy = IslandPrivacy.UNKNOWN
        )
        show(
            AppState(creativeSelected = island, creativePrivacyBusy = true)
        )

        compose.onNodeWithContentDescription(CreativeMode.PRIVACY_BUSY).assertExists()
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
    fun aPartyChoiceIslandShowsFortnitesSettingWithNoChoiceControls() {
        val island = CreativeIsland(
            code = "3729-0643-9775",
            title = "Some Island",
            privacy = IslandPrivacy.PARTY_CHOICE
        )
        show(AppState(creativeSelected = island))

        compose.onNodeWithContentDescription(CreativeMode.privacySpoken(IslandPrivacy.PARTY_CHOICE))
            .assertExists()
        compose.onAllNodesWithText("Public").assertCountEquals(0)
        compose.onAllNodesWithText("Private").assertCountEquals(0)
        compose.onNodeWithContentDescription(
            CreativeMode.startSpoken("Some Island", IslandPrivacy.PARTY_CHOICE)
        )
            .assertHasClickAction()
            .assertIsEnabled()
    }

    @Test
    fun aCreatorSetPrivateIslandShowsNoChoiceControl() {
        val island = CreativeIsland(
            code = "3729-0643-9775",
            title = "Some Island",
            privacy = IslandPrivacy.PRIVATE
        )
        show(AppState(creativeSelected = island))

        compose.onNodeWithContentDescription(CreativeMode.privacySpoken(IslandPrivacy.PRIVATE))
            .assertExists()
        compose.onNodeWithContentDescription(
            CreativeMode.startSpoken("Some Island", IslandPrivacy.PRIVATE)
        )
            .assertIsEnabled()
    }
}
