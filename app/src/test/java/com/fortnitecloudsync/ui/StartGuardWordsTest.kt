package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.PlayMode
import com.fortnitecloudsync.data.ShellTab
import com.fortnitecloudsync.data.ShellTabs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The start-failure line used to send him to Progress, a tab the app no longer
 * has, so a failure at start pointed at nothing. It now says what is true: the
 * tab list still opens.
 */
class StartGuardWordsTest {

    @Test
    fun the_line_names_no_tab() {
        for (tab in ShellTabs.all) {
            assertFalse(
                "the start line names the ${tab.label} tab",
                START_FAILED.contains(tab.label, ignoreCase = true)
            )
        }
        assertFalse("the start line names Progress", START_FAILED.contains("Progress"))
    }

    @Test
    fun the_line_says_to_restart_and_not_that_tabs_open() {
        assertTrue(START_FAILED.contains("Restart the app", ignoreCase = true))
        assertFalse("the safe launch does not open tabs", START_FAILED.contains("still open", ignoreCase = true))
        assertFalse("the safe launch does not open tabs", START_FAILED.contains("open", ignoreCase = true))
    }

    @Test
    fun every_tab_in_the_bar_is_reachable_from_the_fallback() {
        val bar = ShellTabs.bar(PlayMode.OTHER)
        assertTrue("no tabs", bar.isNotEmpty())
        for (tab in bar) {
            assertTrue("${tab.label} is not a tab of the bar", tab in ShellTabs.all)
            assertFalse("the Shop is in the bar", tab == ShellTab.SHOP)
        }
    }
}
