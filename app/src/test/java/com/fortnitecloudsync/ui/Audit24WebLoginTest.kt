package com.fortnitecloudsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Audit 24 item A and 22, Audit 25 item 8: cookies flush and web storage clears only after removal finishes. */
class Audit24WebLoginTest {

    private class FakeCookies : LoginCookieStore {
        val events = mutableListOf<String>()
        val eventThreads = mutableListOf<Pair<String, Thread>>()
        val threads = mutableListOf<Thread>()
        var pending: ((Boolean) -> Unit)? = null

        override fun removeAllCookies(onComplete: (Boolean) -> Unit) {
            events.add("remove")
            eventThreads.add("remove" to Thread.currentThread())
            threads.add(Thread.currentThread())
            pending = onComplete
        }

        override fun flush() {
            events.add("flush")
            eventThreads.add("flush" to Thread.currentThread())
            threads.add(Thread.currentThread())
        }
    }

    private class FakeStorage : LoginWebStorage {
        val events = mutableListOf<String>()
        val eventThreads = mutableListOf<Pair<String, Thread>>()
        val threads = mutableListOf<Thread>()

        override fun deleteAllData() {
            events.add("clear")
            eventThreads.add("clear" to Thread.currentThread())
            threads.add(Thread.currentThread())
        }
    }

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
    fun leave_and_dispose_call_the_browser_data_cleanup() {
        val screen = source("ui/WebLoginScreen.kt")
        val leave = screen.substringAfter("fun leave()").substringBefore("BackHandler")
        assertTrue(
            "leaving sign-in does not clear the browser data",
            leave.contains("clearLoginBrowserData()")
        )
        val dispose = screen.substringAfter("DisposableEffect(Unit)").substringBefore("Scaffold(")
        assertTrue(
            "disposing the login screen does not clear the browser data",
            dispose.contains("clearLoginBrowserData()")
        )
    }

    @Test
    fun flush_and_web_storage_clear_run_only_after_cookie_removal_completes_on_the_delivering_thread() {
        val cookies = FakeCookies()
        val storage = FakeStorage()
        val caller = Thread.currentThread()

        clearLoginBrowserData(cookies, storage)

        assertEquals(listOf("remove"), cookies.events)
        assertTrue("nothing may flush before removal completes", storage.events.isEmpty())
        assertTrue("flush must wait for the removal callback", cookies.events.size == 1)

        val deliverer = Thread { cookies.pending?.invoke(true) }
        deliverer.start()
        deliverer.join()

        assertEquals(listOf("remove", "flush"), cookies.events)
        assertEquals(listOf("clear"), storage.events)
        val removeThread = cookies.eventThreads.first { it.first == "remove" }.second
        val flushThread = cookies.eventThreads.first { it.first == "flush" }.second
        val clearThread = storage.eventThreads.first { it.first == "clear" }.second
        assertTrue("cookie removal must run on the caller thread", removeThread === caller)
        assertTrue("flush must run on the callback thread", flushThread === deliverer)
        assertTrue("storage clear must run on the callback thread", clearThread === deliverer)
        assertFalse("the callback must not run on the caller thread", flushThread === caller)
        assertEquals(listOf("remove", "flush", "clear"), cookies.events + storage.events)
    }
}
