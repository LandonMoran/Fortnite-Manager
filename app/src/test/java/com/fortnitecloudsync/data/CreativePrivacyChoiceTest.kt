package com.fortnitecloudsync.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A Party choice island shows Fortnite's in-game privacy note; launch sends only the island link. */
class CreativePrivacyChoiceTest {

    private fun app(file: String): String =
        File("src/main/java/com/fortnitecloudsync/$file").readText()

    @Test
    fun theCreativeScreenShowsTheGamePrivacyNoteWithNoChoiceControls() {
        val screen = app("ui/CreativeScreen.kt")
        assertFalse("Creative screen offers no fake privacy choice", screen.contains("chooseCreativePrivacy"))
        assertFalse("Creative screen imports no launch privacy choice", screen.contains("IslandLaunchPrivacy"))
        assertTrue("Creative screen shows the privacy detail", screen.contains("CreativeMode.privacyDetail"))
        assertTrue("Creative screen shows the privacy value", screen.contains("island.privacy.label"))
        assertTrue("Creative screen uses the privacy note on Start", screen.contains("CreativeMode.startSpoken"))
    }

    @Test
    fun leavingTheScreenCancelsPendingCreativeReads() {
        assertTrue(
            "Back calls the close action",
            app("ui/ModeTabScreen.kt").contains("actions.closeCreative()")
        )
        assertTrue(
            "the view model has the close action",
            app("ui/MainViewModelShell.kt").contains("fun closeCreative()")
        )
    }

    @Test
    fun theIslandLaunchSendsNoPartyPrivacyPatch() {
        val start = app("ui/MainViewModelShell.kt").substringAfter("fun startCreativeIsland()")
        assertFalse("the launch path writes no island privacy", start.contains("CreativeIslandPrivacy"))
        assertFalse("the launch path sends no PreferredPrivacy key", start.contains("PreferredPrivacy_s"))
        assertFalse("the launch path does not wait on a party hold", start.contains(".setAndHold("))
        assertTrue("the launch path sends the island code", start.contains(".startCreativeIsland(island.code"))
        assertTrue("the launch waits for the privacy read", start.contains("creativePrivacyBusy"))
    }
}
