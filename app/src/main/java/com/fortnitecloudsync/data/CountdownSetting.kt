package com.fortnitecloudsync.data

import android.content.Context

/**
 * The one switch for the countdown speech, on by default.
 *
 * The value is kept in the app's Preferences DataStore under the old
 * countdown-speech key, so the switch works without a round trip through the
 * main view model. [enabled] is the value the presence reader checks before it
 * speaks; it is always the stored value.
 */
object CountdownSetting {

    private const val FILE = "countdown-speech"
    private const val KEY = "enabled"

    @Volatile
    private var attached = false

    @Volatile
    var enabled: Boolean = true
        private set

    /** Read the stored value once. */
    fun attach(context: Context) {
        if (attached) return
        val on = SettingsDataStore.readBoolean(context, FILE, KEY, true)
        synchronized(this) {
            if (!attached) {
                enabled = on
                attached = true
            }
        }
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
    fun isStored(context: Context): Boolean =
        SettingsDataStore.contains(context, FILE, KEY)

    fun setOn(context: Context, on: Boolean) {
        enabled = on
        attached = true
        SettingsDataStore.writeBoolean(context, FILE, KEY, on)
    }
}
