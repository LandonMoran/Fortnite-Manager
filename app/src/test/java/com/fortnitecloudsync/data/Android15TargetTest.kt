package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** targetSdk 35 with the changes Android 15 needs, and behaviour kept the same. */
class Android15TargetTest {

    private fun repoRoot(): File {
        var folder: File? = File("").absoluteFile
        while (folder != null) {
            if (File(folder, "settings.gradle.kts").isFile) return folder
            folder = folder.parentFile
        }
        error("The repository root was not found")
    }

    @Test
    fun target_sdk_is_35() {
        val build = File(repoRoot(), "app/build.gradle.kts").readText()
        val target = Regex("""targetSdk\s*=\s*(\d+)""").find(build)?.groupValues?.get(1)
        assertEquals("35", target)
    }

    @Test
    fun the_content_stays_inside_the_system_bars_with_edge_to_edge_on() {
        val activity = File(
            repoRoot(),
            "app/src/main/java/com/fortnitecloudsync/MainActivity.kt"
        ).readText()
        assertTrue("edge-to-edge must be enabled", activity.contains("enableEdgeToEdge()"))
        assertTrue("the root content must use the safe drawing insets",
            activity.contains("safeDrawingPadding()"))
    }

    @Test
    fun the_data_sync_service_keeps_its_declared_type_and_permission() {
        val manifest = File(repoRoot(), "app/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE_DATA_SYNC"))
        assertTrue(manifest.contains("android:foregroundServiceType=\"dataSync\""))
    }

    @Test
    fun no_exact_alarm_is_added_or_used() {
        val manifest = File(repoRoot(), "app/src/main/AndroidManifest.xml").readText()
        val activity = File(
            repoRoot(),
            "app/src/main/java/com/fortnitecloudsync/MainActivity.kt"
        ).readText()
        assertFalse("the app does not need the exact-alarm permission",
            manifest.contains("SCHEDULE_EXACT_ALARM") || manifest.contains("USE_EXACT_ALARM"))
        assertFalse("the safe-mode relaunch stays inexact", activity.contains("setExact"))
        assertTrue("the safe-mode relaunch still schedules with the inexact call",
            activity.contains("alarm.set("))
    }
}
