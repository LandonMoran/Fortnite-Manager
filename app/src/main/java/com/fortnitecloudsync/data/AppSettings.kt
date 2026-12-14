package com.fortnitecloudsync.data

import android.content.Context

/** How much of a search result the app says: just the name, or the name, team size and player count. */
enum class ResultDetail(val key: String, val spoken: String) {
    NAME_ONLY("name-only", "Name only"),
    FULL("full", "Name, team size and players");

    companion object {
        fun byKey(key: String?): ResultDetail = entries.firstOrNull { it.key == key } ?: FULL
    }
}

/** Short lines, or the friendlier wording for the status line. */
enum class Wording(val key: String, val label: String, val spoken: String) {
    SHORT("short", "Short lines", "short lines"),
    FRIENDLY("friendly", "Friendly lines", "friendly lines");

    companion object {
        fun byKey(key: String?): Wording = entries.firstOrNull { it.key == key } ?: SHORT
    }
}

/**
 * The App settings page: seven choices, each one plain and each one spoken when it
 * changes. Voice and speech rate are not here on purpose; those belong to
 * TalkBack, which the phone already speaks with.
 *
 * The map form is the stored form, and it is pure, so the tests can check that a
 * value survives a save and a load without an Android device.
 */
data class AppSettings(
    val announceStatusOnOpen: Boolean = true,
    val resultDetail: ResultDetail = ResultDetail.FULL,
    val resultsPerPage: Int = 10,
    val askBeforeSwitch: Boolean = false,
    val announceJoinLeave: Boolean = true,
    val vibrateOnSwitch: Boolean = false,
    val wording: Wording = Wording.SHORT,
    /**
     * The settings file the editor used last. Not a choice on the page: the picker
     * puts this file first, so it is one move away. Empty until a file is opened.
     */
    val settingsLastFile: String = "",
    /**
     * The party link. On keeps the foreground service reading while the app is
     * away; off stops it and the notice leaves the shade.
     */
    val partyLinkOn: Boolean = true
) {

    /** The page size the list uses, always one of [PAGES]. */
    val pageSize: Int get() = if (resultsPerPage in PAGE_CHOICES) resultsPerPage else DEFAULT_PAGE

    fun toMap(): Map<String, String> = mapOf(
        ANNOUNCE_ON_OPEN to onOff(announceStatusOnOpen),
        RESULT_DETAIL to resultDetail.key,
        RESULTS_PER_PAGE to pageSize.toString(),
        ASK_BEFORE_SWITCH to onOff(askBeforeSwitch),
        ANNOUNCE_JOIN_LEAVE to onOff(announceJoinLeave),
        VIBRATE_ON_SWITCH to onOff(vibrateOnSwitch),
        WORDING to wording.key,
        SETTINGS_LAST_FILE to settingsLastFile,
        PARTY_LINK to onOff(partyLinkOn)
    )

    companion object {
        const val PAGES: String = "5, 10 or 20 results per page"
        val PAGE_CHOICES: List<Int> = listOf(5, 10, 20)
        const val DEFAULT_PAGE = 10

        const val ANNOUNCE_ON_OPEN = "announce-on-open"
        const val RESULT_DETAIL = "result-detail"
        const val RESULTS_PER_PAGE = "results-per-page"
        const val ASK_BEFORE_SWITCH = "ask-before-switch"
        const val ANNOUNCE_JOIN_LEAVE = "announce-join-leave"
        const val VIBRATE_ON_SWITCH = "vibrate-on-switch"
        const val WORDING = "wording"
        const val SETTINGS_LAST_FILE = "settings-last-file"
        const val PARTY_LINK = "party-link"

        val DEFAULT = AppSettings()

        /** Read a stored map. A missing or unknown value keeps the default. */
        fun from(map: Map<String, String>): AppSettings {
            val base = DEFAULT
            return AppSettings(
                announceStatusOnOpen = map.boolean(ANNOUNCE_ON_OPEN, base.announceStatusOnOpen),
                resultDetail = ResultDetail.byKey(map[RESULT_DETAIL]),
                resultsPerPage = map[RESULTS_PER_PAGE]?.toIntOrNull()
                    ?.takeIf { it in PAGE_CHOICES } ?: base.resultsPerPage,
                askBeforeSwitch = map.boolean(ASK_BEFORE_SWITCH, base.askBeforeSwitch),
                announceJoinLeave = map.boolean(ANNOUNCE_JOIN_LEAVE, base.announceJoinLeave),
                vibrateOnSwitch = map.boolean(VIBRATE_ON_SWITCH, base.vibrateOnSwitch),
                wording = Wording.byKey(map[WORDING]),
                settingsLastFile = map[SETTINGS_LAST_FILE].orEmpty(),
                partyLinkOn = map.boolean(PARTY_LINK, base.partyLinkOn)
            )
        }

        private fun Map<String, String>.boolean(key: String, fallback: Boolean): Boolean =
            this[key]?.let { text ->
                when (text) {
                    "true" -> true
                    "false" -> false
                    else -> fallback
                }
            } ?: fallback
    }
}

private fun onOff(value: Boolean): String = if (value) "true" else "false"

/** Where the settings live. The app uses private storage; the tests use memory. */
interface AppSettingsStore {
    fun read(): AppSettings
    fun write(settings: AppSettings)
}

/** The one place the app keeps its settings: its own private preferences. */
class SharedPreferencesAppSettingsStore(context: Context) : AppSettingsStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .also { it.edit().putBoolean(SEEDED, true).apply() }

    override fun read(): AppSettings = AppSettings.from(
        AppSettings.ANNOUNCE_ON_OPEN.let { key -> prefs.getString(key, null)?.let { mapOf(key to it) } }
            .orEmpty() + listOf(
                AppSettings.RESULT_DETAIL,
                AppSettings.RESULTS_PER_PAGE,
                AppSettings.ASK_BEFORE_SWITCH,
                AppSettings.ANNOUNCE_JOIN_LEAVE,
                AppSettings.VIBRATE_ON_SWITCH,
                AppSettings.WORDING,
                AppSettings.SETTINGS_LAST_FILE,
                AppSettings.PARTY_LINK
            ).mapNotNull { key -> prefs.getString(key, null)?.let { key to it } }
    )

    override fun write(settings: AppSettings) {
        val editor = prefs.edit()
        settings.toMap().forEach { (key, value) -> editor.putString(key, value) }
        editor.apply()
    }

    private companion object {
        const val PREFS = "app-settings"
        const val SEEDED = "seeded"
    }
}
