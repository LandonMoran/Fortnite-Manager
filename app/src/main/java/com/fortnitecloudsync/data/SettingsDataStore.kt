package com.fortnitecloudsync.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The one DataStore for saved settings.
 *
 * The old app kept six setting files in SharedPreferences: app-settings,
 * status-cache, start-guard, countdown-speech, quest_filter and party-link.
 * They now live in one Preferences DataStore. The first access copies every old
 * value across once (its key is prefixed with the old file name) and then clears
 * the old files, so a saved choice survives the update.
 *
 * The token store (`epic-session`) and the encrypted device key
 * (`epic-device-key`) are NOT here. They stay in private storage, and the
 * device key and tokens stay encrypted.
 *
 * The API stays blocking because the existing callers are synchronous screens
 * and services. DataStore's own work runs on its IO dispatcher.
 */
object SettingsDataStore {

    private val MIGRATED = booleanPreferencesKey("__legacy_preferences_migrated")

    /** The old files that hold settings, never the two secret files. */
    private val LEGACY_FILES = listOf(
        "app-settings",
        "status-cache",
        "start-guard",
        "countdown-speech",
        "quest_filter",
        "party-link",
    )

    private val migrated = AtomicBoolean(false)

    private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
        name = "fortnite-settings"
    )

    private fun store(context: Context): DataStore<Preferences> =
        context.applicationContext.settingsDataStore

    private fun key(file: String, name: String) = "$file.$name"

    private fun ensureMigrated(context: Context) {
        if (migrated.get()) return
        synchronized(this) {
            if (migrated.get()) return
            val app = context.applicationContext
            val legacy = readLegacy(app)
            val dataStore = store(app)
            runBlocking {
                dataStore.edit { prefs ->
                    if (prefs[MIGRATED] != true) {
                        for ((name, value) in legacy) {
                            prefs[stringPreferencesKey(name)] = value
                        }
                        prefs[MIGRATED] = true
                    }
                }
            }
            if (legacy.isNotEmpty()) clearLegacy(app)
            migrated.set(true)
        }
    }

    private fun readLegacy(context: Context): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (file in LEGACY_FILES) {
            runCatching {
                val prefs = context.getSharedPreferences(file, Context.MODE_PRIVATE)
                for ((name, value) in prefs.all) {
                    if (value != null) out[key(file, name)] = value.toString()
                }
            }
        }
        return out
    }

    private fun clearLegacy(context: Context) {
        for (file in LEGACY_FILES) {
            runCatching {
                context.getSharedPreferences(file, Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .apply()
            }
        }
    }

    /** Every value of one old settings file, keyed by its original key. */
    fun readFile(context: Context, file: String): Map<String, String> {
        ensureMigrated(context)
        val prefix = "$file."
        val prefs = runBlocking { store(context).data.first() }
        val out = LinkedHashMap<String, String>()
        for ((prefKey, value) in prefs.asMap()) {
            val name = prefKey.name
            if (name.startsWith(prefix)) {
                out[name.removePrefix(prefix)] = value.toString()
            }
        }
        return out
    }

    /** Replace every value of one old settings file. */
    fun writeFile(context: Context, file: String, values: Map<String, String>) {
        ensureMigrated(context)
        val prefix = "$file."
        runBlocking {
            store(context).edit { prefs ->
                val oldKeys = prefs.asMap().keys
                    .map { it.name }
                    .filter { it.startsWith(prefix) }
                for (old in oldKeys) prefs.remove(stringPreferencesKey(old))
                for ((name, value) in values) {
                    prefs[stringPreferencesKey(prefix + name)] = value
                }
            }
        }
    }

    fun readString(context: Context, file: String, name: String): String? {
        ensureMigrated(context)
        val prefs = runBlocking { store(context).data.first() }
        return prefs[stringPreferencesKey(key(file, name))]
    }

    fun writeString(context: Context, file: String, name: String, value: String) {
        ensureMigrated(context)
        runBlocking {
            store(context).edit { prefs ->
                prefs[stringPreferencesKey(key(file, name))] = value
            }
        }
    }

    fun remove(context: Context, file: String, name: String) {
        ensureMigrated(context)
        runBlocking {
            store(context).edit { prefs ->
                prefs.remove(stringPreferencesKey(key(file, name)))
            }
        }
    }

    fun readBoolean(context: Context, file: String, name: String, fallback: Boolean): Boolean =
        readString(context, file, name)?.toBooleanStrictOrNull() ?: fallback

    fun writeBoolean(context: Context, file: String, name: String, value: Boolean) {
        writeString(context, file, name, value.toString())
    }

    fun contains(context: Context, file: String, name: String): Boolean =
        readString(context, file, name) != null

    /** Runs one DataStore edit block for callers that keep a map in memory. */
    fun edit(context: Context, block: (MutablePreferences) -> Unit) {
        ensureMigrated(context)
        runBlocking { store(context).edit { block(it) } }
    }

    /** Tests sometimes need a clean migration marker between cases. */
    internal fun resetForTest() {
        migrated.set(false)
    }
}
