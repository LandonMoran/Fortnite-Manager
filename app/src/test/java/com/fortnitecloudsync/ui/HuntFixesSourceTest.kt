package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The faults 1.0.59 fixed in the screens, read from the screens' own source.
 *
 * The parts that crash Compose (a repeated list key) and the parts that a blind
 * user hears cannot be reached by a plain unit test, so these read the source the
 * way `LoginScreenNoLogTest` does. A file that lost its fix fails one of them.
 */
class HuntFixesSourceTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    @Test
    fun the_sprites_season_cards_key_on_name_and_place() {
        val screen = source("ui/SpritesScreen.kt")
        assertFalse(
            "a season card is keyed by its name alone again",
            screen.contains("items(season.cards, key = { it.name })")
        )
        assertTrue(
            "the season card key must carry the row's place",
            screen.contains("key = { index, sprite -> \"season-\$index-\" + sprite.name }")
        )
    }

    @Test
    fun the_settings_search_keys_on_tab_and_place() {
        val screen = source("ui/SettingsScreen.kt")
        assertFalse(
            "the search rows are keyed by the setting id alone again",
            screen.contains("items(results, key = { it.second.id })")
        )
        assertTrue(
            "the search key must carry the tab and the row's place",
            screen.contains("key = { index, result ->")
        )
    }

    @Test
    fun a_page_that_fails_says_so_and_stops_the_loading_bar() {
        val screen = source("ui/WebLoginScreen.kt")
        assertTrue("the page failure has no sentence", screen.contains("PAGE_FAILED"))
        assertTrue(
            "a failed page must clear the loading bar",
            screen.contains("loading = false")
        )
        val error = screen.substringAfter("override fun onReceivedError(")
            .substringBefore("}")
        assertTrue("a failed page must show a banner", error.contains("banner ="))
        assertTrue("a failed page must offer Retry", error.contains("showRetry = true"))
    }

    @Test
    fun the_ask_to_join_result_is_a_live_region() {
        val source = source("ui/PartyExtras.kt")
        val ask = source.substringAfter("private fun AskToJoinDialog(")
            .substringBefore("private fun FriendRequestsDialog(")
        assertTrue(
            "the ask-to-join result is drawn but never spoken",
            ask.contains("liveRegion = LiveRegionMode.Assertive")
        )
    }

    @Test
    fun a_question_is_never_said_twice_in_a_dialog() {
        val screen = source("ui/ModeTabScreen.kt")
        assertFalse(
            "a question is drawn as a second spoken node again",
            screen.contains("Text(question, style = MaterialTheme.typography.bodyLarge)")
        )
    }

    @Test
    fun the_sign_in_sentence_is_said_once() {
        val screen = source("ui/LoginScreen.kt")
        assertTrue(
            "the sign-in card must clear the drawn copy of its sentence",
            screen.contains("clearAndSetSemantics { }")
        )
    }

    @Test
    fun the_log_screen_reads_the_live_log() {
        val screen = source("ui/LogScreen.kt")
        assertFalse(
            "the log screen takes one snapshot again",
            screen.contains("remember { SessionLog.all() }")
        )
        assertTrue("the log screen must read the live lines", screen.contains("SessionLog.lines"))
    }

    @Test
    fun a_read_that_starts_never_stops_silently() {
        val locker = source("ui/LockerViewModel.kt")
        assertTrue("a stopped item read says nothing", locker.contains("LockerWords.NO_TOKEN"))
        val shop = source("ui/ShopViewModel.kt")
        assertTrue(
            "a failed owned read says nothing",
            shop.contains("ownedReadFailed(")
        )
        assertTrue(
            "the owned failure must say what a blind user can do next",
            shop.contains("Refresh the shop to try again.")
        )
    }
}
