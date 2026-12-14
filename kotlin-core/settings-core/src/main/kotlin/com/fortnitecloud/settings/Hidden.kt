/**
 * The settings the editor keeps but does not show.
 *
 * FA11y shows a curated list and refuses to change anything outside it
 * (`client_settings_catalog.py`: `if key not in self.curated: raise ValueError(NOT_SHOWN)`).
 * Everything else stays in the file, byte for byte, and now each one also says one line in
 * the log: its key, and the reason FA11y gives for hiding it. No setting becomes visible.
 */
package com.fortnitecloud.settings

/** One setting the editor keeps but does not show, and why it is hidden. */
data class HiddenSetting(val key: String, val reason: String)

object SettingsHidden {

    /** FA11y's own reason for a setting it does not show. */
    const val NOT_SHOWN = "FA11y doesn't show this setting."

    /** FA11y's own note about the auto interact settings. */
    const val TOUCH_ONLY =
        "The game only runs this setting while the input type is touch, so on PC it does nothing."

    /** The reason FA11y gives for hiding [key]. */
    fun reason(key: String): String =
        if (key.startsWith("bAutoInteract")) TOUCH_ONLY else NOT_SHOWN

    /**
     * Every setting in [save] that the editor does not show, in key order.
     *
     * A setting is hidden when the game's schema has it and FA11y's curated list does not,
     * which is exactly FA11y's own rule. A setting the file does not hold is not listed.
     */
    fun inFile(save: Save): List<HiddenSetting> {
        val curated = SettingsCatalog.CURATED.map { it.property }.toSet()
        return SettingsCatalog.specs().keys
            .filter { it !in curated && save.get(it) != null }
            .sorted()
            .map { HiddenSetting(it, reason(it)) }
    }

    /** One log line for each hidden setting: its key, and the reason it is hidden. */
    fun logLines(save: Save): List<String> =
        inFile(save).map { "Hidden setting ${it.key}: ${it.reason}" }
}
