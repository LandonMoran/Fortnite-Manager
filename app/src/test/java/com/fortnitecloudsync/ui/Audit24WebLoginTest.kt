package com.fortnitecloudsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Audit 24 item A and 22: cookies flush and web storage clears only after removal finishes. */
class Audit24WebLoginTest {

    private class FakeCookies : LoginCookieStore {
        val events = mutableListOf<String>()
        val threads = mutableListOf<Thread>()
        var pending: ((Boolean) -> Unit)? = null

        override fun removeAllCookies(onComplete: (Boolean) -> Unit) {
            events.add("remove")
            threads.add(Thread.currentThread())
            pending = onComplete
        }

        override fun flush() {
            events.add("flush")
            threads.add(Thread.currentThread())
        }
    }

    private class FakeStorage : LoginWebStorage {
        val events = mutableListOf<String>()
        val threads = mutableListOf<Thread>()

        override fun deleteAllData() {
            events.add("clear")
            threads.add(Thread.currentThread())
        }
    }

    @Test
    fun flush_and_web_storage_clear_run_only_after_cookie_removal_completes_on_the_same_thread() {
        val cookies = FakeCookies()
        val storage = FakeStorage()
        val caller = Thread.currentThread()

        clearLoginBrowserData(cookies, storage)

        assertEquals(listOf("remove"), cookies.events)
        assertTrue("nothing may flush before removal completes", storage.events.isEmpty())
        assertTrue("flush must wait for the removal callback", cookies.events.size == 1)

        cookies.pending?.invoke(true)

        assertEquals(listOf("remove", "flush"), cookies.events)
        assertEquals(listOf("clear"), storage.events)
        assertTrue("cookie completion ran on another thread", cookies.threads.all { it === caller })
        assertTrue("storage clear ran on another thread", storage.threads.all { it === caller })
    }
}
