package com.fortnitecloudsync.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The start crash marker is written without DataStore and cleared after one safe launch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StartFailureTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val marker: File get() = File(app.filesDir, "start-crashed.flag")

    @Before
    fun setUp() {
        StartFailure.resetForTest()
        SessionLog.clear()
        marker.delete()
        SettingsDataStore.resetForTest()
        File(app.filesDir, "datastore").deleteRecursively()
        SettingsDataStore.backupFileForTest(app).delete()
        app.getSharedPreferences("start-guard", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        marker.delete()
        SettingsDataStore.resetForTest()
        SessionLog.clear()
    }

    @Test
    fun a_start_crash_marker_is_consumed_once_and_then_gone() {
        assertFalse(StartFailure.hasCrashMarker(app))
        StartFailure.markStartCrashed(app)
        assertTrue(StartFailure.hasCrashMarker(app))
        assertTrue("the marker did not open the safe launch", StartFailure.consumeSafeMode(app))
        assertFalse("the marker stayed after it was used", StartFailure.hasCrashMarker(app))
        assertFalse("a second launch stayed in safe mode", StartFailure.consumeSafeMode(app))
    }

    @Test
    fun the_old_datastore_start_flag_is_still_read_once() {
        runBlocking { SettingsDataStore.preload(app) }
        SettingsDataStore.writeBoolean(app, "start-guard", "crashed_at_start", true)
        runBlocking { SettingsDataStore.flush() }

        assertTrue(StartFailure.consumeSafeMode(app))
        runBlocking { SettingsDataStore.flush() }
        assertFalse(StartFailure.consumeSafeMode(app))
    }
}
