package com.fortnitecloudsync.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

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

    /**
     * True only after [attach] has read the stored switch, so speech never runs
     * on a default before the saved value is known.
     */
    @Volatile
    var enabled: Boolean = false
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

    /** Save the switch and wait for DataStore to confirm it. */
    suspend fun setOn(context: Context, on: Boolean): Boolean =
        // The write and the in-memory value finish together even when the switch
        // leaves the screen during the save, so disk and speech never disagree.
        withContext(NonCancellable + Dispatchers.IO) {
            val before = enabled
            val saved = runCatching {
                SettingsDataStore.writeFileAndConfirm(context, FILE, mapOf(KEY to on.toString()))
            }.getOrDefault(false)
            if (!saved) {
                enabled = before
                false
            } else {
                enabled = on
                attached = true
                true
            }
        }

    const val SAVE_FAILED = "That setting could not be saved, so it was put back."
}
