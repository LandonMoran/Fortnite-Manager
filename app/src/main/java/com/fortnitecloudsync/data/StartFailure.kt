package com.fortnitecloudsync.data

import android.content.Context
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The start window and the one-shot safe mode.
 *
 * The app opens its first screen at start. If anything on that path throws, the
 * activity closes before it can say a word. This object keeps the two small
 * facts that let the next launch open in safe mode instead:
 *
 *  - whether the app is still inside its start window, and
 *  - whether the last launch closed at start, in one local flag.
 *
 * The flag is read once and cleared at once, so a normal launch never stays in
 * safe mode. It lives in the app's Preferences DataStore under the old
 * start-guard key. Nothing here is uploaded, counted or analysed.
 */
object StartFailure {

    private const val FILE = "start-guard"
    private const val KEY = "crashed_at_start"

    /** True until the first screen has been drawn once. */
    private val starting = AtomicBoolean(true)

    /** True when this process already answered a start crash. */
    private val answered = AtomicBoolean(false)

    /** The first screen has been drawn. A later crash is not a start crash. */
    fun startFinished() {
        starting.set(false)
    }

    /** True while the app builds and draws its first screen. */
    fun withinStartWindow(): Boolean = starting.get()

    /** True when this process is the first to see a start crash. */
    fun firstAnswer(): Boolean = answered.compareAndSet(false, true)

    /** Record a start crash, for the next launch only. */
    fun markStartCrashed(context: Context) {
        runCatching {
            SettingsDataStore.writeBoolean(context, FILE, KEY, true)
        }
    }

    /** Read and clear the flag. True means this launch draws the tab list. */
    fun consumeSafeMode(context: Context): Boolean {
        val crashed = runCatching {
            val value = SettingsDataStore.readBoolean(context, FILE, KEY, false)
            if (value) SettingsDataStore.remove(context, FILE, KEY)
            value
        }.getOrNull() ?: false
        return crashed
    }

    /** The tests start from a clean window. */
    fun resetForTest() {
        starting.set(true)
        answered.set(false)
    }
}
