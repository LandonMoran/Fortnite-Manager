package com.fortnitecloudsync.data

import android.content.Context

/**
 * The Fortnite version the Discover read uses, kept so a read keeps working after
 * a Fortnite update.
 *
 * The rule is his: the version that worked last time is tried first, and it is
 * kept. Only when that version fails does the app read the newest version from the
 * Epic Games Store launcher, keep that one, and drop the old.
 */
interface VersionStore {

    /** The version that worked last, or null when nothing is kept yet. */
    fun read(): String?

    /** Keep [version] as the one that worked. A null clears it. */
    fun write(version: String?)
}

/** The kept version, in the app's own storage. It survives a restart. */
class PrefsVersionStore(context: Context) : VersionStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun read(): String? = prefs.getString(KEY, null)?.takeIf { it.isNotBlank() }

    override fun write(version: String?) {
        val edit = prefs.edit()
        if (version.isNullOrBlank()) edit.remove(KEY) else edit.putString(KEY, version)
        edit.apply()
    }

    companion object {
        private const val PREFS = "discover-version"
        private const val KEY = "version"
    }
}

/**
 * The version held for this session, with the app's own storage behind it.
 *
 * The app calls [attach] once at start. After that, a read takes the kept version,
 * and a write keeps it in memory and stores it, so the next start uses the version
 * that worked.
 */
object DiscoverVersion : VersionStore {

    /**
     * The build branch that answered live for the Browse surface on his account.
     * The discovery access token and the `stream` value both take this one form.
     * An older branch such as `++Fortnite+Release-37.30` answers 403 "not allowed
     * to obtain an access token for branch", so this is the only branch tried
     * before the launcher is asked.
     */
    const val PROVEN = "++Fortnite+Release-44.00"

    @Volatile
    private var cached: String? = null

    @Volatile
    private var loaded = false

    @Volatile
    private var backing: VersionStore? = null

    /** The app calls this once, at start, so the kept version survives a restart. */
    fun attach(store: VersionStore) {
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

    override fun write(version: String?) {
        cached = version
        loaded = true
        backing?.write(version)
    }

    /** Forget the version held in memory. Tests call this; the app never needs to. */
    fun reset() {
        cached = null
        loaded = false
    }
}

/** How one version string maps to the two forms the two Discover calls want. */
object DiscoverVersions {

    /** `37.30.1-Release` is version 37.30, so it reads `37.30.1`. */
    private val NUMBERED = Regex("""^(\d+)\.(\d+)(?:\.\d+)?""")

    /**
     * The branch the discovery access-token call asks for.
     *
     * The access-token route takes the build branch, not the version string:
     * `37.30.1-Release` is `++Fortnite+Release-37.30`. A value that already is a
     * branch is used as it is, so a version read from the launcher needs no work.
     */
    fun tokenBranchOf(version: String): String {
        val value = version.trim()
        if (value.startsWith("++")) return value
        val numbers = NUMBERED.find(value) ?: return value
        return "++Fortnite+Release-" + numbers.groupValues[1] + "." + numbers.groupValues[2]
    }
}
