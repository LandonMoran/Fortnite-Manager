package com.fortnitecloudsync.data

import android.content.Context

/**
 * Where the last branch that worked is kept.
 *
 * A saved branch is a hint, never a requirement: when it fails, the app asks
 * Epic's launcher for the live branch and keeps the new one instead.
 */
interface BranchStore {

    /** The branch that worked last, or null when nothing is saved. */
    fun read(): String?

    /** Keep [branch] as the one that worked. A null clears it. */
    fun write(branch: String?)
}

/** The saved branch, in the app's own storage. It survives a restart. */
class PrefsBranchStore(context: Context) : BranchStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun read(): String? = prefs.getString(KEY, null)?.takeIf { it.isNotBlank() }

    override fun write(branch: String?) {
        val edit = prefs.edit()
        if (branch.isNullOrBlank()) edit.remove(KEY) else edit.putString(KEY, branch)
        edit.apply()
    }

    companion object {
        private const val PREFS = "discover-branch"
        private const val KEY = "branch"
    }
}

/**
 * The branch held for this session, with the app's own storage behind it.
 *
 * The app calls [attach] once at start. After that, a read takes the stored
 * branch, and a write keeps it in memory and stores it, so the next start uses
 * the branch that worked.
 */
object DiscoverBranch : BranchStore {

    @Volatile
    private var cached: String? = null

    @Volatile
    private var loaded = false

    @Volatile
    private var backing: BranchStore? = null

    /** The app calls this once, at start, so the saved branch survives a restart. */
    fun attach(store: BranchStore) {
        backing = store
        loaded = false
    }

    override fun read(): String? {
        if (!loaded) {
            cached = backing?.read()
            loaded = true
        }
        return cached
    }

    override fun write(branch: String?) {
        cached = branch
        loaded = true
        backing?.write(branch)
    }

    /** Forget the branch held in memory. Tests call this; the app never needs to. */
    fun reset() {
        cached = null
        loaded = false
    }
}
