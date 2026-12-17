package com.fortnitecloudsync.data.token

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The saved sign-in and the device key must never leave the phone.
 *
 * Before 1.0.41 the manifest said `allowBackup="true"` and there were no rule
 * files at all, so Android could copy both stores into a cloud backup. This test
 * fails on that manifest: the flag is true, and both rule files are missing.
 *
 * It reads the real files of the app, so it checks what ships.
 */
class BackupRulesTest {

    private val manifest: String get() = repoFile("app/src/main/AndroidManifest.xml").readText()
    private val fullRules: String get() = repoFile("app/src/main/res/xml/backup_rules.xml").readText()
    private val extraction: String get() =
        repoFile("app/src/main/res/xml/data_extraction_rules.xml").readText()

    @Test
    fun backups_are_off() {
        assertTrue(
            "the application must say allowBackup false",
            manifest.contains("android:allowBackup=\"false\"")
        )
        assertFalse(manifest.contains("android:allowBackup=\"true\""))
    }

    @Test
    fun both_rule_files_are_named_by_the_manifest() {
        assertTrue(manifest.contains("android:fullBackupContent=\"@xml/backup_rules\""))
        assertTrue(manifest.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
        assertTrue(repoFile("app/src/main/res/xml/backup_rules.xml").isFile)
        assertTrue(repoFile("app/src/main/res/xml/data_extraction_rules.xml").isFile)
    }

    @Test
    fun the_token_store_is_excluded_from_a_backup() {
        assertTrue(fullRules.contains("path=\"epic-session.xml\""))
        assertTrue(fullRules.contains("path=\"epic-device-key.xml\""))
    }

    @Test
    fun the_chat_key_is_excluded_from_a_backup() {
        assertTrue(
            fullRules,
            fullRules.contains("domain=\"file\" path=\"chat-key.json\""),
        )
    }

    @Test
    fun the_token_store_and_chat_key_are_excluded_from_a_cloud_backup_and_a_transfer() {
        // Both halves of the Android 12 file must name every secret store.
        val cloud = extraction.substringAfter("<cloud-backup>").substringBefore("</cloud-backup>")
        val transfer = extraction.substringAfter("<device-transfer>")
            .substringBefore("</device-transfer>")
        for (part in listOf(cloud, transfer)) {
            assertTrue(part.contains("path=\"epic-session.xml\""))
            assertTrue(part.contains("path=\"epic-device-key.xml\""))
            assertTrue(part.contains("domain=\"file\" path=\"chat-key.json\""))
        }
    }

    @Test
    fun every_permission_and_the_service_are_still_there() {
        for (name in listOf(
            "android.permission.INTERNET",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
            "android.permission.POST_NOTIFICATIONS"
        )) {
            assertTrue("missing $name", manifest.contains(name))
        }
        assertTrue(manifest.contains(".service.PartyLinkService"))
        assertTrue(manifest.contains("android:foregroundServiceType=\"dataSync\""))
    }

    /** The repo file, found from the module folder (Gradle) or the repo root (IDE). */
    private fun repoFile(path: String): File {
        var folder: File? = File(System.getProperty("user.dir") ?: ".")
        var steps = 0
        while (folder != null && steps < 5) {
            val direct = File(folder, path)
            if (direct.isFile) return direct
            folder = folder.parentFile
            steps += 1
        }
        return File(path)
    }
}
