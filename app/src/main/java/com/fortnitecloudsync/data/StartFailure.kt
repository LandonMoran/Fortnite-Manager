package com.fortnitecloudsync.data

import android.content.Context
import java.io.File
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
 * The flag is written as a tiny marker file, so the crash handler can record it
 * without waiting on DataStore. The old DataStore key is still read once, so an
 * update keeps a crash flag from the previous version. The flag is read once and
 * cleared at once, so a normal launch never stays in safe mode. Nothing here is
 * uploaded, counted or analysed.
 */
object StartFailure {

    private const val FILE = "start-guard"
    private const val KEY = "crashed_at_start"
    private const val MARKER = "start-crashed.flag"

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

    private fun marker(context: Context): File =
        File(context.applicationContext.filesDir, MARKER)

    /** True when a start crash flag is waiting to be read. */
    fun hasCrashMarker(context: Context): Boolean =
        try {
            marker(context).isFile
        } catch (e: Exception) {
            SessionLog.add(
                "The start crash flag could not be checked.",
                e.message ?: e::class.java.simpleName
            )
            false
        }

    /** Record a start crash, for the next launch only. */
    fun markStartCrashed(context: Context) {
        try {
            val file = marker(context)
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText("1", Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.writeText("1", Charsets.UTF_8)
                temp.delete()
            }
        } catch (e: Exception) {
            SessionLog.add(
                "The start crash could not be recorded.",
                e.message ?: e::class.java.simpleName
            )
        }
    }

    /** Read and clear the flag. True means this launch draws the tab list. */
    fun consumeSafeMode(context: Context): Boolean {
        val app = context.applicationContext
        var crashed = false
        try {
            val file = marker(app)
            if (file.isFile) {
                crashed = true
                if (!file.delete()) {
                    SessionLog.add("The start crash flag could not be cleared.")
                }
            }
        } catch (e: Exception) {
            SessionLog.add(
                "The start crash flag could not be read.",
                e.message ?: e::class.java.simpleName
            )
        }
        try {
            val legacy = SettingsDataStore.readBoolean(app, FILE, KEY, false)
            if (legacy) {
                crashed = true
                SettingsDataStore.remove(app, FILE, KEY)
            }
        } catch (e: Exception) {
            SessionLog.add(
                "The old start crash flag could not be read.",
                e.message ?: e::class.java.simpleName
            )
        }
        return crashed
    }

    /** The tests start from a clean window. */
    fun resetForTest() {
        starting.set(true)
        answered.set(false)
    }
}
