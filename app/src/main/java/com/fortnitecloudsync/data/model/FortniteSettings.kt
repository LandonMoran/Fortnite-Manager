package com.fortnitecloudsync.data.model

/** One choice of a setting, e.g. "on" / "off" or a game enum value. */
data class SettingChoice(
    val value: String,
    val label: String
)

/**
 * One of Fortnite's own settings, as the embedded settings editor describes it.
 *
 * [id] is "<section>/<key>" and is what gets sent back when the setting changes.
 * [kind] is "choice", "number" or "text"; [value] is the value the control shows
 * ("default" or "" means the game's own default, which is not stored in the file).
 */
data class FortniteSetting(
    val id: String,
    val section: String,
    val key: String,
    val label: String,
    val description: String,
    val showDescription: Boolean,
    val kind: String,
    val value: String,
    val display: String,
    val choices: List<SettingChoice>,
    val gameDefault: String?,
    val min: Double,
    val max: Double,
    val step: Double,
    val decimals: Int,
    val changed: Boolean
)

/** A section of one tab, such as "Movement" under "Game". */
data class SettingsGroup(
    val heading: String,
    val settings: List<FortniteSetting>
)

/** One of Fortnite's settings menu tabs, such as "Game" or "Mouse and Keyboard". */
data class SettingsTab(
    val name: String,
    val groups: List<SettingsGroup>
)

/**
 * The editor's answer to a request: either the current tabs and what has changed,
 * or a sentence to show the user when the request failed.
 */
data class FortniteSettingsState(
    val ok: Boolean,
    val error: String?,
    val tabs: List<SettingsTab>,
    val changes: List<String>,
    val status: String
)

/**
 * The answer to changing one setting: only the settings whose value changed, so the
 * screen can replace one row instead of the whole list.
 *
 * [ms] is the time the Python side took, in milliseconds, for spotting slow calls.
 */
data class FortniteSettingsDelta(
    val ok: Boolean,
    val error: String?,
    val tabs: List<SettingsTab>,
    val changes: List<String>,
    val changedIds: List<String>,
    val status: String,
    val ms: Double
)
