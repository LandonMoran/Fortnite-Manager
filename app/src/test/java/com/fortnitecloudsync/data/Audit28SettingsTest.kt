package com.fortnitecloudsync.data

import com.fortnitecloudsync.data.bridge.SettingsBridge
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Focused checks for Audit 28 findings 3 and 5 in the settings parser and bridge. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Audit28SettingsTest {

    private val whole = File("../kotlin-core/settings-core/src/test/resources/fixtures/whole/input.sav")

    @Test
    fun finding_3_the_setting_parser_keeps_display_for_keybinds() {
        val json = JSONObject(
            """{"id":"Keyboard/Interact","section":"Keyboard","key":"Interact",""" +
                """"label":"Interact","description":"","show_description":false,""" +
                """"kind":"keybind","value":"Gamepad_FaceButton_Bottom","display":"A"}"""
        )
        val setting = parseSetting(json, emptySet())
        assertEquals("A", setting.display)
    }

    @Test
    fun finding_5_a_delta_sets_changed_by_id_not_by_a_shared_label() {
        val json = JSONObject(
            """{"ok":true,"changes":["First Person Mode"],""" +
                """"changed_ids":["Mouse and Keyboard/FPSMultiplier"],""" +
                """"tabs":[{"name":"Controller","groups":[{"heading":"Sensitivity","settings":[""" +
                """{"id":"Mouse and Keyboard/FPSMultiplier","section":"Mouse and Keyboard",""" +
                """"key":"FPSMultiplier","label":"First Person Mode","description":"",""" +
                """"show_description":false,"kind":"number","value":"1.5","display":""},""" +
                """{"id":"Controller/GamepadFPSModeMultiplier","section":"Controller",""" +
                """"key":"GamepadFPSModeMultiplier","label":"First Person Mode","description":"",""" +
                """"show_description":false,"kind":"number","value":"1.5","display":""}""" +
                """]}]}],"status":"1 unsaved change: First Person Mode.","ms":1.0}"""
        )
        val delta = parseSettingsDelta(json)
        val settings = delta.tabs.single().groups.single().settings
        assertEquals(
            listOf("Mouse and Keyboard/FPSMultiplier", "Controller/GamepadFPSModeMultiplier"),
            settings.map { it.id }
        )
        assertTrue("the changed setting is not marked", settings[0].changed)
        assertFalse("the other setting with the same label is marked changed", settings[1].changed)
        assertEquals(listOf("Mouse and Keyboard/FPSMultiplier"), delta.changedIds)
    }

    @Test
    fun finding_5_the_bridge_returns_changed_ids_in_state_and_delta() {
        SettingsBridge.configure(File("src/main/assets/settings-data"))
        val json = JSONObject(SettingsBridge.openSettings(whole.readBytes()))
        assertTrue("the fixture did not open: ${json.optString("error")}", json.optBoolean("ok"))
        assertTrue("the editor state has no changed_ids", json.has("changed_ids"))
        val source = File("src/main/java/com/fortnitecloudsync/data/bridge/SettingsBridge.kt").readText()
        assertEquals(
            "both state and change answers must carry changed_ids",
            2,
            Regex("\"changed_ids\" to changedIds").findAll(source).count()
        )
    }
}
