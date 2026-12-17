package com.fortnitecloudsync.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.data.StatusLog
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Audit 17: a late detail line belongs to the session that wrote it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Audit17StatusLogTest {

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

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
    fun a_bound_old_generation_detail_line_is_dropped() {
        val vm = MainViewModel(app)
        val oldGen = vm.sessionGeneration
        vm.logout()
        vm.withLogGeneration(oldGen) {
            vm.logDetail("Old account detail line.")
        }
        StatusLog.withGeneration(oldGen) {
            StatusLog.detail("Old status detail line.")
        }

        assertFalse(
            "the late logDetail line reached the new session's copy log",
            SessionLog.all().any { it.contains("Old account detail line.") }
        )
        assertFalse(
            "the late StatusLog.detail line reached the new session's copy log",
            SessionLog.all().any { it.contains("Old status detail line.") }
        )
    }

    @Test
    fun a_detail_line_from_the_current_session_is_kept() {
        val vm = MainViewModel(app)
        vm.withLogGeneration(vm.sessionGeneration) {
            vm.logDetail("Current account detail line.")
        }
        StatusLog.withGeneration(vm.sessionGeneration) {
            StatusLog.detail("Current status detail line.")
        }

        assertTrue(
            "the current session's logDetail line was dropped",
            SessionLog.all().any { it.contains("Current account detail line.") }
        )
        assertTrue(
            "the current session's StatusLog.detail line was dropped",
            SessionLog.all().any { it.contains("Current status detail line.") }
        )
    }
}
