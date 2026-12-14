package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.DiscoveryFailure
import com.fortnitecloud.discovery.DiscoveryHttpException
import com.fortnitecloud.discovery.DiscoverySurface
import com.fortnitecloud.discovery.DiscoveryTransport
import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloud.discovery.ModeSearch
import com.fortnitecloud.discovery.PlayerContext
import com.fortnitecloud.discovery.UrlConnectionTransport
import com.fortnitecloudsync.data.token.TokenRepair
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Where the version that answered came from, for the log line. */
enum class BranchSource(val spoken: String) {

    /** The version that worked last time. */
    SAVED("kept from the last read"),

    /** The version in the Epic Games Store launcher's own build list. */
    LIVE("from Epic's build list"),

    /** No version answered. */
    NONE("from no version")
}

/**
 * Reads Fortnite's own Discover page for the Mode screen.
 *
 * The calls are the ones `kotlin-core/discovery` already makes, so every request
 * keeps the same method, URL, header names and order, and body:
 *
 * 1. `GET /fortnite/api/discovery/accessToken/{branch}` for the discovery token;
 * 2. `POST /api/v2/discovery/surface/CreativeDiscoverySurface_Browse` for the
 *    panels, in Discover's order, with `linkCode` and `globalCCU` per row;
 * 3. `GET /links/api/fn/mnemonic/{code}` once per code, for the real name.
 *
 * The version that worked last time is tried first, so most starts ask Epic
 * nothing for it. Only when that version fails does the app read the newest
 * version from the Epic Games Store launcher, once, and keep it in place of the
 * old one. There is no list of modes inside the app to fall back to: a read that
 * brings no rows is a failed read.
 *
 * Nothing here polls. The screen asks once when it opens, and again only when he
 * presses Refresh or Try again.
 */
class DiscoverFeed(
    private val tokenProvider: () -> String?,
    private val accountId: () -> String?,
    private val transport: DiscoveryTransport = UrlConnectionTransport(),
    private val nameThreads: Int = 8,
    private val launcher: LauncherClient = LauncherClient(transport),
    private val store: VersionStore = DiscoverVersion,
    /** Renews the saved Epic sign-in once when Epic refuses the token. */
    private val renewSignIn: () -> Boolean = { Session.renewNow() }
) {

    /** The version that answered this read, or null when none did. For the log line. */
    var versionUsed: String? = null
        private set

    /** Where [versionUsed] came from. For the log line. */
    var branchSource: BranchSource = BranchSource.NONE
        private set

    /**
     * The panels to draw, in Epic's order. Empty rows are never returned as a list:
     * a read with no rows is a failed read, and it throws, so the screen says so and
     * shows nothing.
     */
    fun load(): List<DiscoverPanel> {
        val token = tokenProvider().orEmpty()
        val account = accountId().orEmpty()
        if (token.isBlank() || account.isBlank()) {
            throw IllegalStateException("No Epic sign-in, so the live list was not asked for")
        }

        // 1. The version that worked last time, when one is stored. There is no
        //    seed: a version this app was built with is never tried first.
        val saved = store.read()?.takeIf { it.isNotBlank() }
        var last: Exception? = null
        if (saved != null) {
            val panels = attempt(saved, token, account) { last = it }
            if (panels != null) {
                versionUsed = saved
                branchSource = BranchSource.SAVED
                return panels
            }
        }

        // 2. The launcher, once, for the version Epic serves now. What it returns
        //    is stored, and the old version is dropped.
        val live = launcher.liveVersion()
        if (live != null && live != saved) {
            val fresh = attempt(live, token, account) { last = it }
            if (fresh != null) {
                store.write(live)
                versionUsed = live
                branchSource = BranchSource.LIVE
                return fresh
            }
        }

        branchSource = BranchSource.NONE
        throw last ?: DiscoveryFailure(DiscoverList.FAILED_SENTENCE)
    }

    /** One read on [version], or null when it fails or comes back with no rows. */
    private fun attempt(
        version: String,
        token: String,
        account: String,
        remember: (Exception) -> Unit
    ): List<DiscoverPanel>? = try {
        read(token, account, version).takeIf { it.isNotEmpty() }
            ?: run {
                remember(IllegalStateException("No rows for $version"))
                null
            }
    } catch (e: Exception) {
        remember(e)
        null
    }

    private fun read(token: String, account: String, version: String): List<DiscoverPanel> {
        // The access token and the surface both take the build branch: the version
        // the launcher names maps to `++Fortnite+Release-44.00`, and that branch is
        // the `stream` the discovery service proved live. Sending the version string
        // there is what made the surface answer for the wrong build.
        val branch = DiscoverVersions.tokenBranchOf(version)
        return TokenRepair.once(
            statusOf = { error -> (error as? DiscoveryHttpException)?.response?.status },
            renew = renewSignIn
        ) {
            // A repaired sign-in brings a new token, so every attempt reads it again.
            val token = tokenProvider().orEmpty()
            if (token.isBlank()) throw DiscoveryFailure(DiscoverList.NO_SIGN_IN_SENTENCE)
            val cold = ModeSearch(transport, token, "", account)
            val discoveryToken = cold.fetchDiscoveryAccessToken(branch)
            val search = ModeSearch(transport, token, discoveryToken, account)
            val modes = search.surface(
                DiscoverySurface.BROWSE,
                PlayerContext(playerId = account, branch = branch)
            ).filter(DiscoverList::isMode)
            // A 200 with no startable row is not a good list, and it is not the
            // same as a refusal: he hears that Epic sent none, not that the read
            // failed.
            if (modes.isEmpty()) throw DiscoveryFailure(DiscoverList.NO_ROWS_SENTENCE)

            // One links call per code, so a code that sits on two panels is read
            // once. The player count already came from the surface reply, so only
            // the name is asked for, and the link-entries call is not made again.
            val records = names(search, modes.map { it.code }.distinct())
            DiscoverList.panels(modes, records)
        }
    }

    /**
     * The links record of each code, in the order the codes came in.
     *
     * The Browse surface carries hundreds of rows, so the lookups run on a small
     * pool. Each request is the same one a single call would send.
     */
    private fun names(search: ModeSearch, codes: List<String>): Map<String, ModeResult?> {
        if (codes.isEmpty()) return emptyMap()
        val pool = Executors.newFixedThreadPool(nameThreads.coerceAtLeast(1))
        try {
            val tasks = codes.map { code ->
                Callable { code to runCatching { search.named(code) }.getOrNull() }
            }
            val records = LinkedHashMap<String, ModeResult?>()
            for (future in pool.invokeAll(tasks)) {
                val (code, record) = future.get()
                records[code] = record
            }
            return records
        } finally {
            pool.shutdown()
        }
    }
}
