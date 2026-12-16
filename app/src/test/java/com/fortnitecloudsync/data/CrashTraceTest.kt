package com.fortnitecloudsync.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The local crash trace: no secrets, exact failure line, shown once on the next launch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CrashTraceTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val crashFile: File get() = File(app.filesDir, "last-crash.txt")

    @Before
    fun setUp() {
        SessionLog.clear()
        crashFile.delete()
    }

    @After
    fun tearDown() {
        crashFile.delete()
        SessionLog.clear()
    }

    @Test
    fun sanitize_removes_tokens_keys_and_ids_but_keeps_the_error_and_stack_line() {
        val fakeId = "00000000000000000000000000000000"
        val fakeToken = "synthetic-token-value-123"
        val error = IllegalStateException(
            "boom account_id=$fakeId Bearer $fakeToken token=$fakeToken " +
                "https://example.invalid/x?access_token=$fakeToken"
        )
        error.stackTrace = arrayOf(
            StackTraceElement("com.fortnitecloudsync.ui.LockerScreen", "openItem", "LockerScreen.kt", 142)
        )
        val raw = error::class.java.name + ": " + error.message + "\n" + error.stackTraceToString()
        val clean = CrashTrace.sanitize(raw)

        assertTrue("the exception type was removed", clean.contains("IllegalStateException"))
        assertTrue("the message was removed", clean.contains("boom"))
        assertTrue("the stack line was removed", clean.contains("LockerScreen.kt:142"))
        assertFalse("the account id was kept", clean.contains(fakeId))
        assertFalse("the token was kept", clean.contains(fakeToken))
        assertTrue("no redaction marker", clean.contains("<redacted"))
    }

    @Test
    fun a_recorded_crash_is_shown_once_in_the_log_then_the_file_is_removed() {
        val error = IllegalStateException("Locker row failed")
        error.stackTrace = arrayOf(
            StackTraceElement("com.fortnitecloudsync.ui.LockerScreen", "openItem", "LockerScreen.kt", 142)
        )
        CrashTrace.record(app, error)
        assertTrue("the crash trace file was not written", crashFile.isFile)

        CrashTrace.showOnNextLaunch(app)
        val lines = SessionLog.all().map { it.substringAfter("] ") }
        assertTrue(lines.contains("Last launch ended with an error. Crash trace:"))
        assertTrue(lines.any { it.contains("IllegalStateException: Locker row failed") })
        assertTrue(lines.any { it.contains("LockerScreen.kt:142") })
        assertFalse("the crash file stayed after it was read", crashFile.exists())

        SessionLog.clear()
        CrashTrace.showOnNextLaunch(app)
        assertTrue("the crash trace was shown a second time", SessionLog.all().isEmpty())
    }
}
