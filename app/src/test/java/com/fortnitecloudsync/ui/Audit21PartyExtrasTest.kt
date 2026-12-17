package com.fortnitecloudsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Audit 21 checks for the friend-request read state and the dialog sentence. */
class Audit21PartyExtrasTest {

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
    fun a_new_requests_read_clears_the_old_read_flag() {
        val extras = source("ui/PartyExtras.kt")
        val start = extras.substringAfter("private fun startRequestsLoad()")
            .substringBefore("private fun drainPendingRequestsLoad()")
        val reset = start.indexOf("requestsRead = false")
        assertTrue("startRequestsLoad does not reset requestsRead", reset >= 0)
        assertFalse(
            "requestsRead is reset after the read starts",
            reset > start.indexOf("viewModelScope.launch")
        )
    }

    @Test
    fun a_dropped_requests_read_drains_when_the_app_is_in_front() {
        val extras = source("ui/PartyExtras.kt")
        val clear = extras.substringAfter("private fun clearBusyAfterPause(")
            .substringBefore("private fun accountId()")
        assertTrue(
            "clearBusyAfterPause does not drain the queued read in front",
            clear.contains("if (inFront && !_state.value.busy) drainPendingRequestsLoad()")
        )
        val foreground = extras.substringAfter("fun onForeground()")
            .substringBefore("fun onBackground()")
        assertTrue(
            "onForeground does not restart a queued requests read",
            foreground.contains("requestsLoadPending") && foreground.contains("startRequestsLoad()")
        )
    }

    @Test
    fun an_unfinished_read_is_never_drawn_as_none() {
        assertEquals(
            "The friend requests are not read yet. Close this window and open it again.",
            friendRequestsNoneLine(false)
        )
        assertEquals("Friend requests. None.", friendRequestsNoneLine(true))
        val extras = source("ui/PartyExtras.kt")
        assertTrue(
            "the dialog does not use requestsRead before claiming None",
            extras.contains("friendRequestsNoneLine(state.requestsRead)")
        )
    }
}
