package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.DiscoverySurface
import com.fortnitecloud.discovery.DiscoveryTransport
import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloud.discovery.ModeSearch
import com.fortnitecloud.discovery.PlayerContext
import com.fortnitecloud.discovery.UrlConnectionTransport
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * The branch that answered last, kept for the rest of the session.
 *
 * Epic refuses the discovery token for a branch it no longer serves, so the app
 * asks the live branch first and then the branches it knows. The one that
 * answered is tried first next time, which saves refused calls on every read.
 */
object DiscoverBranch {

    @Volatile
    var branch: String? = null

    /** Forget the remembered branch. Tests call this; the app never needs to. */
    fun reset() {
        branch = null
    }
}

/** Where the branch that answered came from, for the log line. */
enum class BranchSource(val spoken: String) {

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
 * The branch comes from Epic's live build list first, so a new Fortnite release
 * does not break the list. When that read fails, the branches the app knows are
 * tried in order.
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
    private val launcher: LauncherClient = LauncherClient(transport)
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

        // The live branch first, then the remembered one, then the known list.
        val live = launcher.liveBranch()
        val order = LinkedHashSet<String>()
        if (live != null) order += live
        order += branchOrder(DiscoverBranch.branch, branches)

        var last: Exception? = null
        for (branch in order) {
            try {
                val panels = read(token, account, branch)
                if (panels.isEmpty()) {
                    last = IllegalStateException("No rows on $branch")
                    continue
                }
                branchUsed = branch
                branchSource = if (branch == live) BranchSource.LIVE else BranchSource.FALLBACK
                DiscoverBranch.branch = branch
                return panels
            } catch (e: Exception) {
                // A refused branch, a refused surface or a dead connection: the
                // next branch is tried, and the last reason is kept.
                last = e
            }
        }
        branchSource = BranchSource.NONE
        throw last ?: IllegalStateException("No branch answered")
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

        /** The branch the app knows. Epic refuses it now, so it is only tried first. */
        const val BRANCH_37 = "++Fortnite+Release-37.00"
        const val BRANCH_44 = "++Fortnite+Release-44.00"
        const val BRANCH_43 = "++Fortnite+Release-43.00"
        const val BRANCH_42 = "++Fortnite+Release-42.00"

        /** The branches to try, in order, after the one the app knows. */
        val BRANCHES = listOf(BRANCH_37, BRANCH_44, BRANCH_43, BRANCH_42)

        /** The remembered branch first, then the list, with no branch twice. */
        fun branchOrder(remembered: String?, branches: List<String> = BRANCHES): List<String> =
            (listOfNotNull(remembered) + branches).distinct()
    }
}
