package com.fortnitecloudsync.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The Creative screen has no privacy words or controls, and launch sends only the island link. */
class CreativeScreenNoPrivacyTest {

    private fun app(file: String): String =
        File("src/main/java/com/fortnitecloudsync/$file").readText()

    @Test
    fun theCreativeScreenAndModeWordsHaveNoPrivacyWords() {
        val screen = app("ui/CreativeScreen.kt")
        val mode = app("data/CreativeMode.kt")
        assertFalse("Creative screen has no privacy words", screen.contains("privacy", ignoreCase = true))
        assertFalse("Creative screen has no privacy labels", screen.contains("Public"))
        assertFalse("Creative screen has no privacy labels", screen.contains("Private"))
        assertFalse("Creative mode words have no privacy words", mode.contains("privacy", ignoreCase = true))
        assertFalse("Creative mode words have no privacy labels", mode.contains("Public"))
        assertFalse("Creative mode words have no privacy labels", mode.contains("Private"))
    }

    @Test
    fun theCreativeViewModelHasNoPrivacyReads() {
        val shell = app("ui/MainViewModelShell.kt")
        val creative = shell.substringAfter("// Creative islands").substringBefore("private fun readPartyCodeNow")
        assertTrue("the Creative view model section was found", creative.contains("fun startCreativeIsland()"))
        assertFalse("the Creative view model has no privacy code", creative.contains("privacy", ignoreCase = true))
        assertFalse("the Creative view model has no island privacy type", creative.contains("IslandPrivacy"))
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
    }
}
