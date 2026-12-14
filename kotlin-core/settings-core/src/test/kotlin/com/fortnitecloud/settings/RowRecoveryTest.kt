/**
 * One odd entry in a settings file must not take a whole tab away.
 *
 * Each test here builds the fault the hunt found and checks the answer: the bad row is left out
 * and named, every other row stays, and nothing throws. The Python modules raise on these
 * entries; the editor now skips the row and says which one.
 */
package com.fortnitecloud.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class RowRecoveryTest {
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

    /** The Battle Royale binding list, as the mutable list the reader walks. */
    private fun bindingItems(save: Save): MutableList<Any?> {
        val map = save.get(SettingsBinds.BINDINGS)!!.value as MapValue
        val menu = map.items.first { pyStr(it.first) == SettingsBinds.MENU_LIST }.second as Struct
        val array = (menu.props as List<Prop>).first().value as Array
        @Suppress("UNCHECKED_CAST")
        return array.items as MutableList<Any?>
    }

    @Test
    fun `one odd binding entry is skipped and named`() {
        val save = parseSave(built())
        val items = bindingItems(save)
        // An entry that is not a binding at all, then one that has no key fields.
        items.add(42L)
        items.add(
            Struct(
                "FortActionKeyMapping",
                mutableListOf(
                    Prop(FStr("ActionName", false), TypeName("NameProperty"), 0, FStr("Jump", false)),
                ),
            ),
        )

        val view = SettingsView(save, save, controller = true)
        val tabs = view.schema()

        assertTrue(tabs.any { it["name"] == "Keybinds" }, "the Keybinds tab is still there")
        assertTrue(
            view.skippedRows.contains("Jump"),
            "the row that could not be read is named: ${view.skippedRows}",
        )
    }

    @Test
    fun `a gamepad struct kept as raw bytes survives the prune`() {
        val save = parseSave(built())
        val basic = Struct(
            "FortGamepadBasicOptions",
            mutableListOf(
                Prop(
                    FStr("LookSensitivityPreset", false),
                    TypeName(
                        "EnumProperty",
                        listOf(
                            TypeName("EFortGamepadSensitivity", listOf(TypeName("/Script/FortniteGame"))),
                            TypeName("ByteProperty"),
                        ),
                    ),
                    0,
                    FStr("EFortGamepadSensitivity::Normal", false),
                ),
            ),
        )
        val outer = Struct(
            "FortGamepadUserOptions",
            mutableListOf(
                Prop(FStr("Basic", false), TypeName("StructProperty"), 0, basic),
                Prop(
                    FStr("Odd", false),
                    TypeName("StructProperty"),
                    0,
                    Struct("Odd", Raw(byteArrayOf(1, 2, 3))),
                ),
            ),
        )
        save.set(SettingsGamepad.USER_OPTIONS, TypeName("StructProperty"), outer)

        // Clearing a value prunes the emptied sub-structs. Python checks the type first, so the
        // struct kept as raw bytes stays; the port used to throw here.
        SettingsGamepad.applyLook(save, "Basic.LookSensitivityPreset", "default")

        val kept = save.get(SettingsGamepad.USER_OPTIONS)!!.value as Struct
        val names = (kept.props as List<Prop>).map { it.name.text }
        assertTrue(names.contains("Odd"), "the raw sub-struct is kept, as Python keeps it: $names")
        assertFalse(names.contains("Basic"), "the emptied sub-struct is pruned: $names")
    }

    @Test
    fun `the preset row that offers default accepts it`() {
        val save = parseSave(built())
        save.remove(SettingsGamepad.PRESET)

        val entry = SettingsGamepad.presetEntry(save)
        assertEquals("default", entry["value"])
        @Suppress("UNCHECKED_CAST")
        val choices = entry["choices"] as List<Map<String, Any?>>
        assertTrue(
            choices.any { it["value"] == "default" },
            "the value the row shows is one of its choices: $choices",
        )

        assertEquals("default", SettingsGamepad.applyPreset(save, "default"))
        assertNull(save.get(SettingsGamepad.PRESET), "the setting is gone, so the game uses its default")
    }

    @Test
    fun `a failed defaults read is read again`() {
        val folder = Files.createTempDirectory("settings-defaults")
        val previous = SettingsCatalog.dataDirectory
        try {
            SettingsCatalog.dataDirectory = folder
            assertTrue(SettingsCatalog.loadDefaults().isEmpty(), "there is no file yet")
            Files.writeString(
                folder.resolve("client_settings_defaults.json"),
                "{\"values\": {\"bTest\": true}}",
            )
            val values = SettingsCatalog.loadDefaults()["values"] as? Map<*, *>
            assertEquals(true, values?.get("bTest"), "the file is read once it is there")
        } finally {
            SettingsCatalog.dataDirectory = previous
        }
    }

    @Test
    fun `a number setting holding text shows the text`() {
        val save = parseSave(built())
        val specs = SettingsCatalog.specs()
        val item = SettingsCatalog.CURATED.first {
            specs[it.property]?.get("type") in SettingsCatalog.NUMBER_TYPES
        }
        save.set(item.property, TypeName("FloatProperty"), "not a number")

        val row = SettingsView(save, save).entry(item.property, item.label, item.description)

        assertEquals("text", row["kind"], "a value that is not a number is shown as text")
        assertEquals("not a number", row["value"])
    }
}
