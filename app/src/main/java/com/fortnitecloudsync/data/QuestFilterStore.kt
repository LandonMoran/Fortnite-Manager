package com.fortnitecloudsync.data

import android.content.Context
import com.fortnitecloudsync.progress.QuestFilter

/**
 * The filter he chose last time.
 *
 * One small value in the app's Preferences DataStore under the old quest_filter
 * key, holding the enum name, so the Quests section opens on the same filter
 * next visit. A stored value this build does not know falls back to the default,
 * so an older or newer name never breaks the screen.
 */
class QuestFilterStore(context: Context) {

    private val context = context.applicationContext

    fun read(): QuestFilter =
        QuestFilter.of(SettingsDataStore.readString(context, FILE, KEY))

    fun write(filter: QuestFilter) {
        SettingsDataStore.writeString(context, FILE, KEY, filter.name)
    }

    companion object {
        const val FILE = "quest_filter"
        const val KEY = "chosen"
    }
}
