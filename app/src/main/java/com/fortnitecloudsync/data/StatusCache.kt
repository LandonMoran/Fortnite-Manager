package com.fortnitecloudsync.data

import android.content.Context

/**
 * The last spoken status line and the last mode he picked, kept for the home
 * screen shortcut. The shortcut says the line without opening the app to read the
 * party first, so the app writes this whenever the line changes.
 *
 * Stored in the app's Preferences DataStore, under the old status-cache keys.
 * The mode is a link code and its own name, taken from the Fortnite reply that
 * listed the row. A fresh install holds no code, so the shortcut sends nothing
 * until he picks a mode once.
 */
object StatusCache {

    private const val FILE = "status-cache"
    private const val LINE = "line"
    private const val CODE = "code"
    private const val NAME = "name"
    private const val TEAM = "team"
    private const val FILL = "fill"

    fun save(context: Context, line: String, usual: UsualMode) {
        SettingsDataStore.writeFile(
            context,
            FILE,
            mapOf(
                LINE to line,
                CODE to usual.code,
                NAME to usual.name,
                TEAM to usual.teamKey,
                FILL to usual.fill.toString(),
            )
        )
    }

    fun line(context: Context?): String {
        if (context == null) return PartyStatusLine.noParty(UsualMode())
        return SettingsDataStore.readString(context, FILE, LINE)
            ?: PartyStatusLine.noParty(usualMode(context))
    }

    fun usualMode(context: Context): UsualMode {
        val stored = SettingsDataStore.readFile(context, FILE)
        return UsualMode(
            code = stored[CODE].orEmpty(),
            name = stored[NAME].orEmpty(),
            teamKey = stored[TEAM] ?: "solo",
            fill = stored[FILL]?.toBooleanStrictOrNull() ?: false
        )
    }
}
