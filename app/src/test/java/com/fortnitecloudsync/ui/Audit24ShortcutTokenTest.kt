package com.fortnitecloudsync.ui

import com.fortnitecloudsync.quickSwitchTokenMatches
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Audit 24 item 13 and Audit 25 item 8: the exported activity does not switch mode on the bare action. */
class Audit24ShortcutTokenTest {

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
    fun the_real_token_check_requires_the_action_and_the_matching_token() {
        val action = "com.fortnitecloudsync.action.SWITCH_USUAL_MODE"
        val expected = "test-only-fake-token-0123456789"
        assertTrue(quickSwitchTokenMatches(action, expected, expected))
        assertFalse(quickSwitchTokenMatches(action, "wrong", expected))
        assertFalse(quickSwitchTokenMatches(action, null, expected))
        assertFalse(quickSwitchTokenMatches(action, "", expected))
        assertFalse(quickSwitchTokenMatches(action, expected, null))
        assertFalse(quickSwitchTokenMatches(action, expected, "   "))
        assertFalse(quickSwitchTokenMatches("other.action", expected, expected))
        assertFalse(quickSwitchTokenMatches(null, expected, expected))
    }

    @Test
    fun shortcut_action_requires_the_private_per_install_token() {
        val activity = source("MainActivity.kt")
        assertTrue(
            "the shortcut intent has no token extra",
            activity.contains("putExtra(EXTRA_QUICK_SWITCH_TOKEN, quickSwitchToken())")
        )
        assertTrue(
            "the incoming shortcut is checked by isQuickSwitch",
            activity.contains("isQuickSwitch(intent)")
        )
        assertTrue(
            "isQuickSwitch does not call the real token check",
            activity.contains("quickSwitchTokenMatches(intent.action, supplied, quickSwitchToken())")
        )
        assertTrue(
            "the token is kept in private preferences",
            activity.contains("getSharedPreferences(QUICK_SWITCH_PREFS, MODE_PRIVATE)")
        )
        assertFalse(
            "the bare action must not start a switch",
            activity.contains("intent?.action == ACTION_QUICK_SWITCH)")
        )
        assertFalse(
            "onNewIntent must not check only the action",
            activity.contains("if (intent.action == ACTION_QUICK_SWITCH)")
        )
    }
}
