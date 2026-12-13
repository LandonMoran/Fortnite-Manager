package com.fortnitecloudsync.data

import android.content.Context
import com.fortnitecloudsync.progress.QuestFilter

/**
 * The filter he chose last time.
 *
 * One small preference, holding the enum name, so the Quests section opens on
 * the same filter next visit. A stored value this build does not know falls back
 * to the default, so an older or newer name never breaks the screen.
 */
class QuestFilterStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun read(): QuestFilter = QuestFilter.of(prefs.getString(KEY, null))

    fun write(filter: QuestFilter) {
        prefs.edit().putString(KEY, filter.name).apply()
    }

    companion object {
        const val FILE = "quest_filter"
        const val KEY = "chosen"
    }
}
