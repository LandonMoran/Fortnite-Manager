package com.fortnitecloudsync.data

import android.content.Context
import android.content.SharedPreferences

/**
 * The one switch for the countdown speech, on by default.
 *
 * The value is kept in its own small preferences file, so the switch works
 * without a round trip through the main view model. [enabled] is the value the
 * presence reader checks before it speaks; it is always the stored value.
 */
object CountdownSetting {

    private const val PREFS = "countdown-speech"
    private const val KEY = "enabled"

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    var enabled: Boolean = true
        private set

    /** Read the stored value once, and keep the file for later writes. */
    fun attach(context: Context) {
        val store = prefs ?: context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .also { prefs = it }
        enabled = store.getBoolean(KEY, true)
    }

    /** The stored value, or on when nothing is stored yet. */
    fun isOn(context: Context): Boolean {
        attach(context)
        return enabled
    }

    /**
     * True when he has saved this switch. False means it still holds the app's
     * own default, so the screen says `At its default` instead of a state he
     * never chose.
     */
    fun isStored(context: Context): Boolean {
        attach(context)
        return prefs?.contains(KEY) == true
    }

    fun setOn(context: Context, on: Boolean) {
        attach(context)
        enabled = on
        prefs?.edit()?.putBoolean(KEY, on)?.apply()
    }
}
