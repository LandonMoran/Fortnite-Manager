package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.DiscoverySurface
import com.fortnitecloud.discovery.DiscoveryTransport
import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloud.discovery.ModeSearch
import com.fortnitecloud.discovery.PlayerContext
import com.fortnitecloud.discovery.UrlConnectionTransport
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Where the branch that answered came from, for the log line. */
enum class BranchSource(val spoken: String) {

    /** The branch that worked last time. */
    SAVED("saved"),

    /** Epic's own build list. */
    LIVE("from Epic's build list"),

    /** The branches the app knows. */
    FALLBACK("from the app's fallback list"),

    /** No branch answered. */
    NONE("from no list")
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
 * The branch that worked last time is tried first, so most starts ask Epic
 * nothing for the branch. Only when that branch fails does the app ask the
 * launcher for the live branch, once. If that also fails, the branches the app
 * knows are tried, and then the screen shows its own four modes.
 *
 * Nothing here polls. The screen asks once when it opens, and again only when he
 * presses Refresh.
 */
class DiscoverFeed(
    private val tokenProvider: () -> String?,
    private val accountId: () -> String?,
    private val transport: DiscoveryTransport = UrlConnectionTransport(),
    private val branches: List<String> = BRANCHES,
    private val nameThreads: Int = 8,
    private val launcher: LauncherClient = LauncherClient(transport),
    private val store: BranchStore = DiscoverBranch
) {

    /** The branch that answered this read, or null when none did. For the log line. */
    var branchUsed: String? = null
        private set

    /** Where [branchUsed] came from. For the log line. */
    var branchSource: BranchSource = BranchSource.NONE
        private set

    /**
     * The panels to draw. Empty means Epic sent no rows on any branch, so the
     * screen shows the app's own list. A failure throws, and the screen falls
     * back the same way.
     */
    fun load(): List<DiscoverPanel> {
        val token = tokenProvider().orEmpty()
        val account = accountId().orEmpty()
        if (token.isBlank() || account.isBlank()) {
            throw IllegalStateException("No Epic sign-in, so the live list was not asked for")
        }

        val tried = LinkedHashSet<String>()
        var last: Exception? = null

        // 1. The branch that worked last time. No launcher call at all.
        val saved = store.read()?.takeIf { it.isNotBlank() }
        if (saved != null) {
            tried += saved
            val panels = attempt(saved, token, account) { last = it }
            if (panels != null) {
                branchUsed = saved
                branchSource = BranchSource.SAVED
                return panels
            }
        }

        // 2. The launcher, once, for the branch Epic serves now.
        val live = launcher.liveBranch()
        if (live != null && tried.add(live)) {
            val panels = attempt(live, token, account) { last = it }
            if (panels != null) {
                // The new branch worked: keep it and throw the old one away.
                store.write(live)
                branchUsed = live
                branchSource = BranchSource.LIVE
                return panels
            }
        }

        // 3. The branches the app knows.
        for (branch in branches) {
            if (!tried.add(branch)) continue
            val panels = attempt(branch, token, account) { last = it }
            if (panels != null) {
                store.write(branch)
                branchUsed = branch
                branchSource = BranchSource.FALLBACK
                return panels
            }
        }

        branchSource = BranchSource.NONE
        throw last ?: IllegalStateException("No branch answered")
    }

    /** One read on [branch], or null when it fails or comes back with no rows. */
    private fun attempt(
        branch: String,
        token: String,
        account: String,
        remember: (Exception) -> Unit
    ): List<DiscoverPanel>? = try {
        read(token, account, branch).takeIf { it.isNotEmpty() }
            ?: run {
                remember(IllegalStateException("No rows on $branch"))
                null
            }
    } catch (e: Exception) {
        remember(e)
        null
    }

    private fun read(token: String, account: String, branch: String): List<DiscoverPanel> {
        val cold = ModeSearch(transport, token, "", account)
        val discoveryToken = cold.fetchDiscoveryAccessToken(branch)
        val search = ModeSearch(transport, token, discoveryToken, account)
        val entries = search.surface(
            DiscoverySurface.BROWSE,
            PlayerContext(playerId = account, branch = branch)
        )
        val modes = entries.filter(DiscoverList::isMode)
        if (modes.isEmpty()) return emptyList()

        // One links call per code, so a code that sits on two panels is read once.
        // The player count already came from the surface reply, so only the name is
        // asked for, and the link-entries call is not made again.
        val records = names(search, modes.map { it.code }.distinct())
        return DiscoverList.panels(modes, records)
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

    companion object {

        /** The branch the app knows. Epic refuses it now, so it is only tried last. */
        const val BRANCH_37 = "++Fortnite+Release-37.00"
        const val BRANCH_44 = "++Fortnite+Release-44.00"
        const val BRANCH_43 = "++Fortnite+Release-43.00"
        const val BRANCH_42 = "++Fortnite+Release-42.00"

        /** The branches to try, in order, after the saved one and the live one. */
        val BRANCHES = listOf(BRANCH_37, BRANCH_44, BRANCH_43, BRANCH_42)
    }
}
