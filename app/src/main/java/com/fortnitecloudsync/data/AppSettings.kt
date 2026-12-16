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
    val partyLinkOn: Boolean = true,
    /**
     * The keys the store held when this object was read.
     *
     * A key that is absent has never been saved, so its value is the app's own
     * default. The Settings page says `At its default` for that key instead of
     * saying On or Off, which would be a state he never chose.
     */
    val stored: Set<String> = emptySet()
) {

    /**
     * True when this setting is his own value, not the app's default.
     *
     * A key the store held counts. So does a value that is not the default: a
     * change he made this session is written at once, and the page must say the
     * value he chose, not call it a default. Only a value that is both absent
     * from the store and equal to the default is said as `At its default`.
     */
    fun isStored(key: String): Boolean {
        val base = DEFAULT
        if (key in stored) return true
        return when (key) {
            ANNOUNCE_ON_OPEN -> announceStatusOnOpen != base.announceStatusOnOpen
            RESULT_DETAIL -> resultDetail != base.resultDetail
            RESULTS_PER_PAGE -> resultsPerPage != base.resultsPerPage
            ASK_BEFORE_SWITCH -> askBeforeSwitch != base.askBeforeSwitch
            ANNOUNCE_JOIN_LEAVE -> announceJoinLeave != base.announceJoinLeave
            VIBRATE_ON_SWITCH -> vibrateOnSwitch != base.vibrateOnSwitch
            WORDING -> wording != base.wording
            SETTINGS_LAST_FILE -> settingsLastFile != base.settingsLastFile
            PARTY_LINK -> partyLinkOn != base.partyLinkOn
            else -> false
        }
    }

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
        /**
         * The words one on/off setting is spoken with.
         *
         * A value that was never saved is the app's default, and it says so.
         * Only a saved value is said as On or Off.
         */
        fun switchWord(on: Boolean, stored: Boolean): String = when {
            !stored && on -> "At its default, on"
            !stored -> "At its default, off"
            on -> "On"
            else -> "Off"
        }

        /**
         * The words one choice of a choice setting is spoken with. The default
         * note belongs to the choice that is on now, because that is the value he
         * hears about.
         */
        fun choiceWord(value: String, current: Boolean, stored: Boolean): String =
            if (current && !stored) "$value, at its default" else value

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
                partyLinkOn = map.boolean(PARTY_LINK, base.partyLinkOn),
                stored = map.keys.toSet()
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
    /** Write and confirm persistence. Returns false when the write failed. */
    suspend fun writeAndConfirm(settings: AppSettings): Boolean {
        write(settings)
        return true
    }
}

/** The one place the app keeps its settings: Preferences DataStore, in private storage. */
class DataStoreAppSettingsStore(context: Context) : AppSettingsStore {

    private val context = context.applicationContext

    override fun read(): AppSettings {
        val stored = SettingsDataStore.readFile(context, PREFS)
        val known = LinkedHashMap<String, String>()
        for (key in KEYS) {
            stored[key]?.let { known[key] = it }
        }
        return AppSettings.from(known)
    }

    override fun write(settings: AppSettings) {
        val storedKeys = settings.toMap().filterKeys { settings.isStored(it) }
        SettingsDataStore.writeFile(context, PREFS, storedKeys)
    }

    override suspend fun writeAndConfirm(settings: AppSettings): Boolean {
        val storedKeys = settings.toMap().filterKeys { settings.isStored(it) }
        return SettingsDataStore.writeFileAndConfirm(context, PREFS, storedKeys)
    }

    private companion object {
        const val PREFS = "app-settings"
        val KEYS = listOf(
            AppSettings.ANNOUNCE_ON_OPEN,
            AppSettings.RESULT_DETAIL,
            AppSettings.RESULTS_PER_PAGE,
            AppSettings.ASK_BEFORE_SWITCH,
            AppSettings.ANNOUNCE_JOIN_LEAVE,
            AppSettings.VIBRATE_ON_SWITCH,
            AppSettings.WORDING,
            AppSettings.SETTINGS_LAST_FILE,
            AppSettings.PARTY_LINK,
        )
    }
}
