package com.fortnitecloudsync.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64

/**
 * The one DataStore for saved settings.
 *
 * The old app kept six setting files in SharedPreferences: app-settings,
 * status-cache, start-guard, countdown-speech, quest_filter and party-link.
 * They now live in one Preferences DataStore. The first access copies every old
 * value across once (its key is prefixed with the old file name) and then clears
 * the old files, so a saved choice survives the update.
 *
 * Reads come from a small in-memory cache, so a screen never waits on disk.
 * Writes change the cache at once and are then saved on an IO coroutine, in one
 * queue. A write that changes nothing is skipped. The cache is loaded before
 * the first screen opens ([preload]); if another caller reads earlier, the load
 * starts on IO and the read gets the defaults for a moment instead of blocking.
 *
 * A damaged preferences file is replaced from the last good plain-text backup,
 * so a corrupt file does not crash every launch until the app data is cleared.
 * The recovery writes one plain line to the log and nothing leaves the phone.
 *
 * The token store (`epic-session`) and the encrypted device key
 * (`epic-device-key`) are NOT here. They stay in private storage, and the
 * device key and tokens stay encrypted.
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

    private val BACKUP_NAME = "fortnite-settings.backup"

    private sealed interface PendingOp {
        data class Put(val key: String, val value: String) : PendingOp
        data class Remove(val key: String) : PendingOp
        data class ReplaceFile(val prefix: String, val values: Map<String, String>) : PendingOp
    }

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var cache: Map<String, String> = emptyMap()

    /** What is known to be on disk, so a failed write can be put back. */
    @Volatile
    private var persistedCache: Map<String, String> = emptyMap()

    private var cacheReady = false
    private var dirKey: String? = null
    private var storeApp: Context? = null
    private var storeInstance: DataStore<Preferences>? = null
    private var storeScope: CoroutineScope? = null
    private var storeDir: String? = null
    private var loadJob: Job? = null
    private var writeJob: Job? = null
    private val pending = ArrayList<PendingOp>()
    private val writeWaiters = ArrayList<Pair<PendingOp, CompletableDeferred<Boolean>>>()
    private var generation = 0L
    private var writeBatches = 0L
    private var failWritesForTest = 0
    private var failBackupForTest = false
    private var failBackupMoveForTest = false

    /** True when the cache holds the full saved map, so a partial map never replaces the backup. */
    @Volatile
    private var loadSucceeded = false

    private fun key(file: String, name: String) = "$file.$name"

    private fun resetLocked() {
        generation += 1
        loadJob?.cancel()
        writeJob?.cancel()
        loadJob = null
        writeJob = null
        cache = emptyMap()
        persistedCache = emptyMap()
        cacheReady = false
        dirKey = null
        storeApp = null
        storeScope?.cancel()
        storeInstance = null
        storeScope = null
        storeDir = null
        pending.clear()
        writeWaiters.forEach { it.second.complete(false) }
        writeWaiters.clear()
        writeBatches = 0L
        failWritesForTest = 0
        failBackupForTest = false
        failBackupMoveForTest = false
        loadSucceeded = false
    }

    private fun backupFile(context: Context): File =
        File(context.applicationContext.filesDir, BACKUP_NAME)

    private fun dataStoreLocked(context: Context): DataStore<Preferences> {
        val app = context.applicationContext
        val dir = app.filesDir.absolutePath
        val existing = storeInstance
        if (existing != null && storeDir == dir) return existing
        val createdScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val created = PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler {
                recoverPreferences(app)
            },
            scope = createdScope,
            produceFile = { app.preferencesDataStoreFile("fortnite-settings") }
        )
        storeScope = createdScope
        storeInstance = created
        storeDir = dir
        return created
    }

    private fun dataStore(context: Context): DataStore<Preferences> =
        synchronized(lock) { dataStoreLocked(context) }

    private fun readBackup(app: Context): Map<String, String> {
        val file = backupFile(app)
        if (!file.isFile) return emptyMap()
        val out = LinkedHashMap<String, String>()
        file.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                if (line.isEmpty()) continue
                val cut = line.indexOf('\t')
                if (cut <= 0) continue
                // One damaged line must not throw away every good line beside it.
                try {
                    val k = String(Base64.getDecoder().decode(line.substring(0, cut)), Charsets.UTF_8)
                    val v = String(Base64.getDecoder().decode(line.substring(cut + 1)), Charsets.UTF_8)
                    out[k] = v
                } catch (e: Exception) {
                    SessionLog.add(
                        "One saved settings backup line could not be read.",
                        e.message ?: e::class.java.simpleName
                    )
                }
            }
        }
        return out
    }

    private fun recoverPreferences(app: Context): Preferences {
        return try {
            val saved = readBackup(app)
            if (saved.isEmpty()) {
                SessionLog.add("Saved settings were damaged and reset to defaults.")
                emptyPreferences()
            } else {
                SessionLog.add("Saved settings were damaged. The last good copy was restored.")
                val restored = mutablePreferencesOf()
                for ((name, value) in saved) {
                    if (name == MIGRATED.name) {
                        restored[MIGRATED] = value == "true"
                    } else {
                        restored[stringPreferencesKey(name)] = value
                    }
                }
                restored
            }
        } catch (e: Exception) {
            SessionLog.add(
                "Saved settings were damaged and the backup could not be read.",
                e.message ?: e::class.java.simpleName
            )
            emptyPreferences()
        }
    }

    private fun writeBackup(app: Context, values: Map<String, String>) {
        try {
            val file = backupFile(app)
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.bufferedWriter(Charsets.UTF_8).use { out ->
                for ((name, value) in values) {
                    val k = Base64.getEncoder().encodeToString(name.toByteArray(Charsets.UTF_8))
                    val v = Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))
                    out.write(k)
                    out.write("\t")
                    out.write(v)
                    out.write("\n")
                }
            }
            // Replace the old backup atomically. Never delete it first: a failed
            // replacement must leave the last good copy in place.
            val failMove = synchronized(lock) {
                val armed = failBackupMoveForTest
                failBackupMoveForTest = false
                armed
            }
            val moved = if (failMove) false else runCatching {
                try {
                    Files.move(
                        temp.toPath(),
                        file.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE
                    )
                } catch (e: AtomicMoveNotSupportedException) {
                    Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }.isSuccess
            if (!moved) {
                temp.delete()
                SessionLog.add("Saved settings backup could not be replaced.")
                return
            }
        } catch (e: Exception) {
            SessionLog.add(
                "Saved settings backup could not be written.",
                e.message ?: e::class.java.simpleName
            )
        }
    }

    private fun ensureLoadedStarted(context: Context) {
        val app = context.applicationContext
        val dir = app.filesDir.absolutePath
        synchronized(lock) {
            if (dirKey != null && dirKey != dir) resetLocked()
            dirKey = dir
            storeApp = app
            if (cacheReady) return
            if (loadJob?.isActive == true) return
            val gen = generation
            loadJob = scope.launch { loadInternal(app, dir, gen) }
        }
    }

    /**
     * Load the saved values on IO. MainActivity waits for this before it builds
     * the first screen, so every screen sees the saved choices at once and the
     * main thread never waits on DataStore.
     */
    suspend fun preload(context: Context) {
        val app = context.applicationContext
        val dir = app.filesDir.absolutePath
        val job: Job?
        synchronized(lock) {
            if (dirKey != null && dirKey != dir) resetLocked()
            dirKey = dir
            storeApp = app
            if (cacheReady) return
            val existing = loadJob
            job = if (existing != null && existing.isActive) {
                existing
            } else {
                val gen = generation
                scope.launch { loadInternal(app, dir, gen) }.also { loadJob = it }
            }
        }
        job?.join()
    }

    /** Wait until every queued write has reached DataStore. Tests use this. */
    suspend fun flush() {
        while (true) {
            val load = synchronized(lock) {
                val active = loadJob?.takeIf { it.isActive }
                if (active != null) active else null
            }
            if (load != null) {
                load.join()
                continue
            }
            val job = synchronized(lock) { writeJob }
            if (job != null) {
                job.join()
                continue
            }
            val keepWaiting = synchronized(lock) {
                if (pending.isEmpty()) return
                if (storeApp != null && cacheReady) {
                    scheduleWriteLocked()
                    true
                } else false
            }
            if (!keepWaiting) return
        }
    }

    private suspend fun loadInternal(app: Context, dir: String, gen: Long) {
        val stored = LinkedHashMap<String, String>()
        var failure: Throwable? = null
        try {
            val legacy = readLegacy(app)
            val ds = dataStore(app)
            ds.edit { prefs ->
                if (prefs[MIGRATED] != true) {
                    for ((name, value) in legacy) {
                        prefs[stringPreferencesKey(name)] = value
                    }
                    prefs[MIGRATED] = true
                } else {
                    // An older build can stop after it set the marker and before it
                    // copied every file. A missing old value is copied now; a value
                    // already in DataStore is newer and is kept.
                    for ((name, value) in legacy) {
                        val prefKey = stringPreferencesKey(name)
                        if (prefs[prefKey] == null) prefs[prefKey] = value
                    }
                }
            }
            if (legacy.isNotEmpty()) clearLegacy(app)
            val prefs = ds.data.first()
            stored.putAll(storedMap(prefs))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e
        }

        var backupSnapshot: Map<String, String>? = null
        synchronized(lock) {
            if (gen != generation || dirKey != dir) return
            cacheReady = true
            loadJob = null
            if (failure != null) {
                SessionLog.add(
                    "Saved settings could not be read. Default settings are used.",
                    failure.message ?: failure::class.java.simpleName
                )
                cache = applyPending(emptyMap(), pending)
                persistedCache = emptyMap()
                loadSucceeded = false
            } else {
                cache = applyPending(stored, pending)
                persistedCache = stored
                loadSucceeded = true
                val backup = backupFile(app)
                if (!backup.isFile || backup.length() == 0L) backupSnapshot = cache
            }
        }
        backupSnapshot?.let { writeBackup(app, it) }
        val shouldWrite = synchronized(lock) {
            if (dirKey != dir) false else {
                if (pending.isNotEmpty()) {
                    scheduleWriteLocked()
                    true
                } else false
            }
        }
        if (!shouldWrite) return
    }

    private fun scheduleWriteLocked() {
        if (writeJob?.isActive == true) return
        if (!cacheReady || storeApp == null) return
        writeJob = scope.launch { drainWrites() }
    }

    private fun scheduleWrite() {
        synchronized(lock) { scheduleWriteLocked() }
    }

    private suspend fun drainWrites() {
        var attempts = 0
        var lastFailure: Throwable? = null
        while (true) {
            val batch: List<PendingOp>
            val app: Context
            synchronized(lock) {
                if (pending.isEmpty()) {
                    writeJob = null
                    return
                }
                val currentApp = storeApp
                if (currentApp == null) {
                    writeJob = null
                    return
                }
                batch = pending.toList()
                pending.clear()
                app = currentApp
            }
            try {
                val injectFailure = synchronized(lock) {
                    if (failWritesForTest > 0) {
                        failWritesForTest -= 1
                        true
                    } else false
                }
                if (injectFailure) throw java.io.IOException("test write failure")
                dataStore(app).edit { prefs ->
                    for (op in batch) applyOp(prefs, op)
                }
                val doneWaiters = synchronized(lock) {
                    writeBatches += 1
                    persistedCache = applyPending(persistedCache, batch)
                    val done = writeWaiters.filter { w -> batch.any { it === w.first } }
                    writeWaiters.removeAll(done.toSet())
                    done
                }
                // The write is already committed. A backup failure or cancellation
                // must not turn it into a retry without its waiters, which would
                // leave writeFileAndConfirm waiting forever.
                try {
                    // Do not replace a good full backup with a few keys when the last
                    // load failed and the cache does not hold the full saved map.
                    updateBackupAfterWrite(app, batch)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    SessionLog.add(
                        "Saved settings backup could not be updated.",
                        e.message ?: e::class.java.simpleName
                    )
                } finally {
                    doneWaiters.forEach { it.second.complete(true) }
                }
                if (attempts > 0) {
                    // A write that failed once and then arrived is reported once.
                    SessionLog.add(
                        "Saved settings recovered after a failed write.",
                        lastFailure?.message ?: lastFailure?.javaClass?.simpleName
                    )
                    attempts = 0
                    lastFailure = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastFailure = e
                attempts += 1
                if (attempts >= MAX_WRITE_ATTEMPTS) {
                    // The write gave up. Put the cache back to what is on disk
                    // and report the failure one time.
                    val failedWaiters = synchronized(lock) {
                        cache = applyPending(persistedCache, pending)
                        val failed = writeWaiters.filter { w -> batch.any { it === w.first } }
                        writeWaiters.removeAll(failed.toSet())
                        failed
                    }
                    failedWaiters.forEach { it.second.complete(false) }
                    SessionLog.add(
                        "Saved settings could not be saved. The last change was put back.",
                        e.message ?: e::class.java.simpleName
                    )
                    attempts = 0
                    lastFailure = null
                } else {
                    // Keep the unsaved batch at the front, so the next try writes
                    // it before anything newer. The wait grows to stop a tight loop.
                    synchronized(lock) { pending.addAll(0, batch) }
                    if (attempts <= 1) {
                        delay(WRITE_RETRY_MS)
                    } else {
                        delay(WRITE_RETRY_MS shl (attempts - 1).coerceAtMost(4))
                    }
                }
            }
        }
    }

    private fun storedMap(prefs: Preferences): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((prefKey, value) in prefs.asMap()) {
            if (prefKey.name == MIGRATED.name) {
                if (value == true) out[prefKey.name] = "true"
            } else {
                out[prefKey.name] = value.toString()
            }
        }
        return out
    }

    /**
     * Keep the backup in step after a confirmed write. If the last load failed,
     * the cache is only partial: re-read the full store, or merge this batch into
     * the last good backup so later changes are not lost.
     */
    private suspend fun updateBackupAfterWrite(app: Context, batch: List<PendingOp>) {
        val fail = synchronized(lock) {
            val armed = failBackupForTest
            failBackupForTest = false
            armed
        }
        if (fail) throw java.io.IOException("test backup failure")
        if (loadSucceeded) {
            writeBackup(app, persistedCache)
            return
        }
        val full = try {
            storedMap(dataStore(app).data.first())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (full != null) {
            val updated = synchronized(lock) {
                if (storeApp === app) {
                    persistedCache = full
                    cache = applyPending(full, pending)
                    loadSucceeded = true
                    true
                } else false
            }
            if (updated) writeBackup(app, full)
            return
        }
        val stillCurrent = synchronized(lock) { storeApp === app }
        if (!stillCurrent) return
        val merged = LinkedHashMap(readBackup(app))
        for (op in batch) applyOpToMap(merged, op)
        writeBackup(app, merged)
    }

    private fun applyOp(prefs: MutablePreferences, op: PendingOp) {
        when (op) {
            is PendingOp.Put -> {
                if (op.key == MIGRATED.name) {
                    prefs[MIGRATED] = op.value == "true"
                } else {
                    prefs[stringPreferencesKey(op.key)] = op.value
                }
            }
            is PendingOp.Remove -> {
                if (op.key == MIGRATED.name) prefs.remove(MIGRATED)
                else prefs.remove(stringPreferencesKey(op.key))
            }
            is PendingOp.ReplaceFile -> {
                val oldKeys = prefs.asMap().keys
                    .map { it.name }
                    .filter { it.startsWith(op.prefix) }
                for (old in oldKeys) prefs.remove(stringPreferencesKey(old))
                for ((name, value) in op.values) {
                    prefs[stringPreferencesKey(op.prefix + name)] = value
                }
            }
        }
    }

    private fun applyPending(
        base: Map<String, String>,
        ops: List<PendingOp>
    ): Map<String, String> {
        val out = LinkedHashMap(base)
        for (op in ops) applyOpToMap(out, op)
        return out
    }

    private fun applyOpToMap(out: MutableMap<String, String>, op: PendingOp) {
        when (op) {
            is PendingOp.Put -> out[op.key] = op.value
            is PendingOp.Remove -> out.remove(op.key)
            is PendingOp.ReplaceFile -> {
                val old = out.keys.filter { it.startsWith(op.prefix) }
                for (k in old) out.remove(k)
                for ((name, value) in op.values) out[op.prefix + name] = value
            }
        }
    }

    private fun readLegacy(context: Context): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (file in LEGACY_FILES) {
            try {
                val prefs = context.getSharedPreferences(file, Context.MODE_PRIVATE)
                for ((name, value) in prefs.all) {
                    if (value != null) out[key(file, name)] = value.toString()
                }
            } catch (e: Exception) {
                SessionLog.add(
                    "A saved settings file could not be read during the update.",
                    e.message ?: e::class.java.simpleName
                )
            }
        }
        return out
    }

    private fun clearLegacy(context: Context) {
        for (file in LEGACY_FILES) {
            try {
                context.getSharedPreferences(file, Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .apply()
            } catch (e: Exception) {
                SessionLog.add(
                    "An old settings file could not be cleared after the update.",
                    e.message ?: e::class.java.simpleName
                )
            }
        }
    }

    /** Every value of one old settings file, keyed by its original key. */
    fun readFile(context: Context, file: String): Map<String, String> {
        ensureLoadedStarted(context)
        val prefix = "$file."
        val snapshot = cache
        val out = LinkedHashMap<String, String>()
        for ((name, value) in snapshot) {
            if (name.startsWith(prefix)) {
                out[name.removePrefix(prefix)] = value
            }
        }
        return out
    }

    /** Replace every value of one old settings file. */
    fun writeFile(context: Context, file: String, values: Map<String, String>) {
        ensureLoadedStarted(context)
        val prefix = "$file."
        var changed = false
        synchronized(lock) {
            if (cacheReady) {
                val old = LinkedHashMap<String, String>()
                for ((name, value) in cache) {
                    if (name.startsWith(prefix)) old[name.removePrefix(prefix)] = value
                }
                if (old == values) return
            }
            val op = PendingOp.ReplaceFile(prefix, LinkedHashMap(values))
            val next = LinkedHashMap(cache)
            applyOpToMap(next, op)
            cache = next
            pending += op
            changed = true
        }
        if (changed) scheduleWrite()
    }

    /**
     * Replace the values and wait for DataStore to confirm the write. Returns
     * false when the write failed after every retry and the change was put back.
     */
    suspend fun writeFileAndConfirm(context: Context, file: String, values: Map<String, String>): Boolean {
        preload(context)
        val prefix = "$file."
        var waiter: CompletableDeferred<Boolean>? = null
        var op: PendingOp? = null
        val ready = CompletableDeferred<Boolean>()
        synchronized(lock) {
            if (cacheReady) {
                val old = LinkedHashMap<String, String>()
                for ((name, value) in cache) {
                    if (name.startsWith(prefix)) old[name.removePrefix(prefix)] = value
                }
                if (old == values) return true
            }
            val replace = PendingOp.ReplaceFile(prefix, LinkedHashMap(values))
            val next = LinkedHashMap(cache)
            applyOpToMap(next, replace)
            cache = next
            pending += replace
            waiter = ready
            writeWaiters += replace to ready
            op = replace
        }
        scheduleWrite()
        val result = withTimeoutOrNull(15_000L) { ready.await() }
        if (result != null) return result
        // The wait timed out. If the op has not been taken by the writer yet,
        // remove it and restore the cache atomically. If it is already in flight,
        // wait for its confirmed result: reporting failure now could leave the
        // new value on disk while the screen and speech hold the old one.
        val cancelledBeforeWrite = synchronized(lock) {
            val index = pending.indexOfFirst { it === op }
            if (index >= 0) {
                pending.removeAt(index)
                writeWaiters.removeAll { it.first === op }
                cache = applyPending(persistedCache, pending)
                true
            } else false
        }
        if (cancelledBeforeWrite) return false
        return ready.await()
    }

    fun readString(context: Context, file: String, name: String): String? {
        ensureLoadedStarted(context)
        return cache[key(file, name)]
    }

    fun writeString(context: Context, file: String, name: String, value: String) {
        ensureLoadedStarted(context)
        val full = key(file, name)
        var changed = false
        synchronized(lock) {
            if (cacheReady && cache[full] == value) return
            val next = LinkedHashMap(cache)
            next[full] = value
            cache = next
            pending += PendingOp.Put(full, value)
            changed = true
        }
        if (changed) scheduleWrite()
    }

    fun remove(context: Context, file: String, name: String) {
        ensureLoadedStarted(context)
        val full = key(file, name)
        var changed = false
        synchronized(lock) {
            if (cacheReady && !cache.containsKey(full)) return
            if (cache.containsKey(full)) {
                val next = LinkedHashMap(cache)
                next.remove(full)
                cache = next
            }
            pending += PendingOp.Remove(full)
            changed = true
        }
        if (changed) scheduleWrite()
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
        ensureLoadedStarted(context)
        val before = cache
        val temp = mutablePreferencesOf()
        for ((name, value) in before) {
            if (name == MIGRATED.name) {
                temp[booleanPreferencesKey(name)] = value == "true"
            } else {
                temp[stringPreferencesKey(name)] = value
            }
        }
        block(temp)
        val after = LinkedHashMap<String, String>()
        for ((prefKey, value) in temp.asMap()) {
            after[prefKey.name] = value.toString()
        }
        val ops = ArrayList<PendingOp>()
        for (name in before.keys) {
            if (name !in after) ops += PendingOp.Remove(name)
        }
        for ((name, value) in after) {
            if (before[name] != value) ops += PendingOp.Put(name, value)
        }
        if (ops.isEmpty()) return
        synchronized(lock) {
            cache = after
            pending += ops
        }
        scheduleWrite()
    }

    /** Tests sometimes need a clean migration marker and cache between cases. */
    internal fun resetForTest() {
        val oldScope: CoroutineScope?
        synchronized(lock) {
            oldScope = storeScope
            resetLocked()
        }
        val job = oldScope?.coroutineContext?.get(Job)
        if (job != null && !job.isCompleted) {
            val done = java.util.concurrent.CountDownLatch(1)
            job.invokeOnCompletion { done.countDown() }
            job.cancel()
            done.await(2, java.util.concurrent.TimeUnit.SECONDS)
        }
    }

    internal fun pendingCountForTest(): Int = synchronized(lock) { pending.size }

    internal fun failNextWritesForTest(count: Int) {
        synchronized(lock) { failWritesForTest = count }
    }

    /** Fail the backup step once after a committed write, for the waiter test. */
    internal fun failNextBackupForTest() {
        synchronized(lock) { failBackupForTest = true }
    }

    /** Fail the backup replacement once, so a test can check the old copy stays. */
    internal fun failNextBackupMoveForTest() {
        synchronized(lock) { failBackupMoveForTest = true }
    }

    internal fun writeCountForTest(): Long = synchronized(lock) { writeBatches }

    /** The backup file a test can damage or inspect. */
    internal fun backupFileForTest(context: Context): File = backupFile(context)

    private const val WRITE_RETRY_MS = 200L
    private const val MAX_WRITE_ATTEMPTS = 4
}
