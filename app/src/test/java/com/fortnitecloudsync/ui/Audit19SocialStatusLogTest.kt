package com.fortnitecloudsync.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.data.StatusLog
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Audit 19: late quest log lines stay bound to the session that started the worker. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Audit19SocialStatusLogTest {

    private class EmptyTransport : PartyTransport {
        override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, "{}")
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

    @Before
    fun clear() {
        SessionLog.clear()
        StatusLog.sink = null
        StatusLog.generation = null
    }

    @After
    fun tidy() {
        StatusLog.sink = null
        StatusLog.generation = null
        SessionLog.clear()
    }

    @Test
    fun a_late_passes_failure_line_with_the_old_generation_is_dropped() {
        StatusLog.generation = { 2L }
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = PassesViewModel(app, EmptyTransport())
        val method = PassesViewModel::class.java.getDeclaredMethod(
            "logFailure",
            String::class.java,
            Exception::class.java,
            java.lang.Long::class.java
        )
        method.isAccessible = true

        method.invoke(viewModel, "Old account passes failure.", IllegalStateException("old"), 1L)

        assertFalse(
            "the old session's failure line reached the new session log",
            SessionLog.all().any { it.contains("Old account passes failure.") }
        )

        method.invoke(viewModel, "Current account passes failure.", IllegalStateException("new"), 2L)

        assertTrue(
            "the current session's failure line was dropped",
            SessionLog.all().any { it.contains("Current account passes failure.") }
        )
    }

    @Test
    fun the_quest_workers_bind_the_generation_they_started_with() {
        val passes = source("ui/PassesViewModel.kt")
        assertTrue(
            "PassesViewModel does not wrap the quest text callbacks",
            passes.contains("StatusLog.withGeneration(StatusLog.currentGeneration())")
        )
        assertTrue(
            "PassesViewModel does not bind fetchAll to the captured generation",
            passes.contains("StatusLog.withGeneration(logGen) { text.fetchAll() }")
        )
        assertTrue(
            "PassesViewModel does not bind fetchMissing to the captured generation",
            passes.contains("StatusLog.withGeneration(logGen) { text.fetchMissing(owned) }")
        )
        assertTrue(
            "PassesViewModel still passes StatusLog.detail unbound in logFailure",
            passes.contains("StatusLog.withGeneration(logGen) {\n            StatusLog.detail(\"\$what:")
        )
        val progress = source("ui/ProgressViewModel.kt")
        assertTrue(
            "ProgressViewModel does not wrap the quest text callbacks",
            progress.contains("StatusLog.withGeneration(StatusLog.currentGeneration())")
        )
        assertTrue(
            "ProgressViewModel does not bind fetchAll to the captured generation",
            progress.contains("StatusLog.withGeneration(logGen) { text.fetchAll() }")
        )
        assertTrue(
            "ProgressViewModel does not bind the level detail line",
            progress.contains("StatusLog.withGeneration(logGen) {\n                StatusLog.detail(LevelXp.logLine")
        )
    }
}
