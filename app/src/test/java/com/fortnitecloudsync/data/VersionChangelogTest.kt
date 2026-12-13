package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The version in the build file and the newest CHANGELOG entry must agree.
 *
 * A release is cut by the version in `app/build.gradle.kts`. The CHANGELOG is what
 * he reads to know what changed. When the two drift, a release goes out under a
 * number that no entry describes, so this test fails on either drift: a version
 * with no entry, or an entry for a version that is not the build's.
 */
class VersionChangelogTest {

    /** The repository root: the nearest folder above this module with a settings file. */
    private fun repoRoot(): File {
        var folder: File? = File("").absoluteFile
        while (folder != null) {
            if (File(folder, "settings.gradle.kts").isFile) return folder
            folder = folder.parentFile
        }
        error("The repository root was not found from ${File("").absolutePath}")
    }

    private fun versionName(): String {
        val build = File(repoRoot(), "app/build.gradle.kts").readText()
        val match = Regex("""versionName\s*=\s*"([^"]+)"""").find(build)
            ?: error("app/build.gradle.kts has no versionName")
        return match.groupValues[1]
    }

    private fun firstChangelogVersion(): String {
        val changelog = File(repoRoot(), "CHANGELOG.md").readText()
        val match = Regex("""(?m)^##\s*\[([^\]]+)]""").find(changelog)
            ?: error("CHANGELOG.md has no version heading")
        return match.groupValues[1]
    }

    @Test
    fun the_build_version_has_the_newest_changelog_entry() {
        val version = versionName()
        assertEquals(
            "The newest CHANGELOG entry is not for version $version. " +
                "Bump both, and never award a release an entry it does not have.",
            version,
            firstChangelogVersion()
        )
    }

    @Test
    fun the_newest_entry_is_not_empty() {
        val changelog = File(repoRoot(), "CHANGELOG.md").readText()
        val after = changelog.substringAfter("## [${firstChangelogVersion()}]")
        val body = after.lineSequence()
            .drop(1)
            .takeWhile { !it.startsWith("## [") }
            .joinToString("\n")
            .trim()
        assertTrue("the newest CHANGELOG entry has no text", body.length > 40)
    }
}
