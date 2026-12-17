package com.fortnitecloud.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class Audit19CoreSettingsTest {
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

    private fun built(): ByteArray =
        javaClass.getResourceAsStream("/tables/built.sav")!!.use { it.readBytes() }

    @Test
    fun `nan and infinity are refused as volume values`() {
        val data = built()
        val save = parseSave(data)
        val view = SettingsView(save, parseSave(data))
        val key = view.volumeEntries().first()["key"] as String

        val badValues = listOf<Any>(
            "nan", "NaN", "inf", "-inf", "Infinity", "-Infinity",
            Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY
        )
        for (bad in badValues) {
            assertThrows(SettingsValueError::class.java) {
                view.apply(SettingsCatalog.VOLUME, key, bad)
            }
        }
        assertEquals(50, view.apply(SettingsCatalog.VOLUME, key, "50"))
    }
}
