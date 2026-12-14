/**
 * The settings the editor keeps but does not show.
 *
 * A hidden setting stays out of the rows, keeps its key and its bytes in the file on save, and
 * writes one line in the log with its key and the reason FA11y hides it.
 */
package com.fortnitecloud.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class SettingsHiddenTest {

    companion object {
        @JvmStatic
        @BeforeAll
        fun setUp() {
            SettingsCatalog.dataDirectory = findData()
        }

        /** The app's data folder, found from whichever folder the tests run in. */
        private fun findData(): Path {
            var folder: Path? = Path.of("").toAbsolutePath()
            while (folder != null) {
                val candidate = folder.resolve("app/src/main/assets/settings-data")
                if (Files.isDirectory(candidate)) return candidate
                folder = folder.parent
            }
            throw IllegalStateException("app/src/main/assets/settings-data not found")
        }
    }

    private val root: Path = Path.of(requireNotNull(javaClass.getResource("/fixtures")).toURI())

    private fun whole(): SettingsFile =
        parseFileRecovering(Files.readAllBytes(root.resolve("whole").resolve("input.sav"))).file

    /** A setting the game's schema has and FA11y's curated list does not, as an on/off one. */
    private fun hiddenKey(): String {
        val curated = SettingsCatalog.CURATED.map { it.property }.toSet()
        return SettingsCatalog.specs().entries
            .first { (key, spec) -> key !in curated && spec["type"] == "BoolProperty" }
            .key
    }

    private fun withHidden(file: SettingsFile): String {
        val key = hiddenKey()
        val spec = SettingsCatalog.specs().getValue(key)
        file.save.set(key, SettingsCatalog.typeName(spec, file.save.get(key)?.type), true)
        return key
    }

    @Test
    fun `a setting FA11y does not show is hidden, with its reason`() {
        val file = whole()
        val key = withHidden(file)
        val entry = SettingsHidden.inFile(file.save).firstOrNull { it.key == key }
        assertNotNull(entry, "the hidden setting is not listed")
        assertEquals(SettingsHidden.NOT_SHOWN, entry?.reason)
    }

    @Test
    fun `no curated setting is called hidden`() {
        val curated = SettingsCatalog.CURATED.map { it.property }.toSet()
        assertTrue(
            SettingsHidden.inFile(whole().save).none { it.key in curated },
            "a setting the editor shows is listed as hidden"
        )
    }

    @Test
    fun `each hidden setting writes one line with its key and its reason`() {
        val file = whole()
        val key = withHidden(file)
        val lines = SettingsHidden.logLines(file.save)
        assertEquals(SettingsHidden.inFile(file.save).size, lines.size)
        val line = lines.first { it.contains(key) }
        assertTrue(line.startsWith("Hidden setting $key: "), "the key is not in the line: $line")
        assertTrue(line.endsWith(SettingsHidden.NOT_SHOWN), "the reason is not in the line: $line")
    }

    @Test
    fun `a hidden setting keeps its key and its bytes on save`() {
        val file = whole()
        val key = withHidden(file)
        val again = parseFileRecovering(file.toBytes()).file.save
        assertEquals(true, again.get(key)?.value, "the hidden setting was lost on save")
    }

    @Test
    fun `the auto interact settings say why they are hidden`() {
        assertEquals(SettingsHidden.TOUCH_ONLY, SettingsHidden.reason("bAutoInteractDoors"))
        assertEquals(SettingsHidden.NOT_SHOWN, SettingsHidden.reason("bSomeOtherSetting"))
    }
}
