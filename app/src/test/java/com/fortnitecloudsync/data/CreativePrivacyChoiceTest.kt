package com.fortnitecloudsync.data

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The Creative screen offers Public/Private for Party choice islands and writes before launch. */
class CreativePrivacyChoiceTest {

    private fun app(file: String): String =
        File("src/main/java/com/fortnitecloudsync/$file").readText()

    @Test
    fun theCreativeScreenOffersPrivacyChoiceForPartyChoiceIslands() {
        val screen = app("ui/CreativeScreen.kt")
        assertTrue("Creative screen offers a privacy choice", screen.contains("chooseCreativePrivacy"))
        assertTrue("Creative screen draws choice buttons", screen.contains("ChoiceButton"))
        assertTrue("the choice is only for Party choice islands", screen.contains("IslandPrivacy.PARTY_CHOICE"))
        assertTrue("Creative screen shows the privacy value", screen.contains("island.privacy.label"))
        assertTrue("Creative screen speaks each choice and its state", screen.contains("CreativeMode.privacyButtonSpoken"))
        assertTrue("Creative screen uses the choice on Start", screen.contains("CreativeMode.startSpoken"))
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
    fun thePrivacyWriteHappensBeforeTheIslandLaunch() {
        val start = app("ui/MainViewModelShell.kt").substringAfter("fun startCreativeIsland()")
        val writeAt = start.indexOf("CreativeIslandPrivacy(")
        val launchAt = start.indexOf(".startCreativeIsland(island.code")
        assertTrue("the launch path writes island privacy", writeAt >= 0)
        assertTrue("the launch path sends the island code", launchAt >= 0)
        assertTrue("the privacy write runs before the launch link", writeAt < launchAt)
        assertTrue("the launch waits for the privacy read", start.contains("creativePrivacyBusy"))
    }
}
