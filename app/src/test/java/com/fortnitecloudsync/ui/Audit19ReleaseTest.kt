package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Source checks for audit 19 signer and release workflow findings. */
class Audit19ReleaseTest {

    private fun repo(path: String): String {
        val candidates = listOf(File("../$path"), File(path))
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    @Test
    fun signer_check_fails_when_apksigner_does_not_verify() {
        val signer = repo("tools/check-release-signer.sh")
        assertFalse(
            "apksigner exit status is still discarded",
            signer.contains("verify --print-certs \"\$APK\" 2>&1 || true")
        )
        assertTrue("apksigner exit status is not captured", signer.contains("READER_STATUS=\$?"))
        assertTrue("apksigner failed output is not rejected", signer.contains("grep -q 'DOES NOT VERIFY'"))
    }

    @Test
    fun release_rerun_can_replace_the_rolling_asset() {
        val workflow = repo(".github/workflows/release.yml")
        val release = workflow.substringAfter("  release:")
        for (name in listOf(
            "Check out the tagged commit's tree",
            "Set up JDK 17",
            "Build APKs",
            "Stage APKs"
        )) {
            val start = release.indexOf("- name: $name")
            assertTrue("$name was not found", start >= 0)
            val section = release.substring(start).substringBefore("\n      - name:")
            assertFalse(
                "$name is still skipped when the tag exists",
                section.contains("if: steps.ver.outputs.exists == 'false'")
            )
        }
        val rolling = release.substringAfter("- name: Replace the rolling release asset")
        assertFalse(
            "the rolling asset is still skipped when the tag exists",
            rolling.contains("if: steps.ver.outputs.exists == 'false'")
        )
        val tag = release
            .substringAfter("- name: Create tag and GitHub Release")
            .substringBefore("- name: Replace the rolling release asset")
        assertTrue(
            "the versioned tag and release are no longer skipped when the tag exists",
            tag.contains("if: steps.ver.outputs.exists == 'false'")
        )
    }
}
