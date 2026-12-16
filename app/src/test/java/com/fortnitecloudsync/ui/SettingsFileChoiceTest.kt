package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.model.CloudFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Which settings file the editor opens first.
 *
 * His account holds eight settings files. `ClientSettingsXSX.Sav` was written by the game
 * yesterday; `ClientSettings.Sav` is a PC file from Fortnite 28.30 in March 2024, and a file
 * from that version cannot be read by the editor. So the file the game wrote last comes first.
 */
class SettingsFileChoiceTest {

    private fun file(name: String, uploaded: String?) = CloudFile(name, 100L, uploaded)

    private val shared = file("ClientSettings.Sav", "2024-03-02T19:15:47.919Z")
    private val xbox = file("ClientSettingsXSX.Sav", "2026-12-12T18:49:49.149Z")
    private val android = file("ClientSettingsAndroid.Sav", "2026-05-28T06:05:27.764Z")
    private val ios = file("ClientSettingsIOS.Sav", "2025-05-24T00:27:28.061Z")

    private fun names(files: List<CloudFile>, chosen: String? = null): List<String> =
        settingsFileOrder(files, chosen, "ClientSettings.Sav").map { it.uniqueFilename }

    @Test
    fun the_file_the_game_wrote_last_comes_first() {
        assertEquals(
            listOf(
                "ClientSettingsXSX.Sav",
                "ClientSettingsAndroid.Sav",
                "ClientSettingsIOS.Sav",
                "ClientSettings.Sav",
            ),
            names(listOf(shared, xbox, android, ios)),
        )
    }

    @Test
    fun the_shared_pc_file_is_never_first_when_a_newer_file_exists() {
        assertEquals("ClientSettingsXSX.Sav", names(listOf(shared, xbox)).first())
    }

    @Test
    fun the_chosen_file_is_tried_first_and_the_others_follow() {
        assertEquals(
            listOf(
                "ClientSettingsIOS.Sav",
                "ClientSettingsXSX.Sav",
                "ClientSettingsAndroid.Sav",
                "ClientSettings.Sav",
            ),
            names(listOf(shared, xbox, android, ios), "clientsettingsios.sav"),
        )
    }

    @Test
    fun a_chosen_name_that_is_not_held_changes_nothing() {
        assertEquals(
            names(listOf(shared, xbox)),
            names(listOf(shared, xbox), "ClientSettingsSwitch.Sav"),
        )
    }

    @Test
    fun a_file_with_no_date_comes_after_the_dated_ones() {
        val undated = file("ClientSettingsGFNMobile.Sav", null)
        assertEquals(
            listOf("ClientSettingsXSX.Sav", "ClientSettingsGFNMobile.Sav"),
            names(listOf(undated, xbox)),
        )
    }

    @Test
    fun the_shared_file_wins_a_tie_because_it_is_the_shared_one() {
        val same = "2026-12-12T18:49:49.149Z"
        assertEquals(
            "ClientSettings.Sav",
            names(listOf(file("ClientSettingsXSX.Sav", same), file("ClientSettings.Sav", same))).first(),
        )
    }

    @Test
    fun the_picker_keeps_only_allowed_fortnite_settings_files_from_a_cached_list() {
        val cached = listOf(
            shared,
            xbox,
            file("ClientSettingsSwitch.Sav", "2026-12-12T18:49:49.149Z"),
            file("profile", "2026-12-12T18:49:49.149Z"),
            file("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0_r1_a1.sav", "2026-12-12T18:49:49.149Z"),
        )
        val allowed = settingsFilesForPicker(cached) { name ->
            !name.equals("ClientSettings.Sav", ignoreCase = true)
        }
        assertEquals(listOf("ClientSettingsXSX.Sav"), allowed.map { it.uniqueFilename })
        assertEquals(
            listOf("ClientSettings.Sav", "ClientSettingsXSX.Sav"),
            settingsFilesForPicker(cached) { true }.map { it.uniqueFilename },
        )
    }

    @Test
    fun a_date_epic_writes_is_read_and_anything_else_is_not() {
        assertEquals(1_709_406_947_919L, writtenAt("2024-03-02T19:15:47.919Z"))
        assertEquals(1_709_406_947_000L, writtenAt("2024-03-02T19:15:47Z"))
        assertEquals(writtenAt("2024-03-02T19:15:47Z"), writtenAt(" 2024-03-02T19:15:47Z "))
        assertNull(writtenAt("2 March 2024"))
        assertNull(writtenAt(""))
        assertNull(writtenAt(null))
    }
}
