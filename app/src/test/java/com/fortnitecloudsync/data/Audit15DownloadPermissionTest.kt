package com.fortnitecloudsync.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Android 8 to 10 public Downloads writes need WRITE_EXTERNAL_STORAGE, which the
 * app never requests. The saver must check that permission and use a path that
 * needs no permission when it is not granted.
 */
class Audit15DownloadPermissionTest {

    private fun repoRoot(): File {
        var folder: File? = File("").absoluteFile
        while (folder != null) {
            if (File(folder, "settings.gradle.kts").isFile) return folder
            folder = folder.parentFile
        }
        error("The repository root was not found")
    }

    private fun saverSource(): String = File(
        repoRoot(),
        "app/src/main/java/com/fortnitecloudsync/data/DownloadSaver.kt"
    ).readText()

    @Test
    fun the_legacy_storage_permission_is_declared_for_android_8_to_10() {
        val manifest = File(repoRoot(), "app/src/main/AndroidManifest.xml").readText()
        val permission = Regex(
            """<uses-permission\s+android:name="android\.permission\.WRITE_EXTERNAL_STORAGE"\s+android:maxSdkVersion="28"\s*/>"""
        )
        assertTrue(
            "WRITE_EXTERNAL_STORAGE must stay limited to Android 8 to 10",
            permission.containsMatchIn(manifest)
        )
    }

    @Test
    fun the_legacy_save_checks_the_permission_before_the_public_folder() {
        val source = saverSource()
        assertTrue(
            "the legacy permission is not named",
            source.contains("Manifest.permission.WRITE_EXTERNAL_STORAGE")
        )
        assertTrue(
            "the legacy save does not check the granted permission",
            source.contains("ContextCompat.checkSelfPermission")
        )
        assertTrue(
            "the save path without a permission is missing",
            source.contains("getExternalFilesDir")
        )
        val legacy = source.substringAfter("private fun saveViaLegacy(")
        val check = legacy.indexOf("hasLegacyPermission(context)")
        val publicDir = legacy.indexOf("getExternalStoragePublicDirectory")
        assertTrue("the legacy save does not check the permission first", check in 0 until publicDir)
        assertFalse(
            "the app-specific fallback is unreachable",
            legacy.indexOf("getExternalFilesDir") < 0
        )
    }
}
