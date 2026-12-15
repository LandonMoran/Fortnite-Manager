package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.BattleRoyaleLinks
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
 * Reads Fortnite's own mode list for the Mode screen.
 *
 * Two reads, and each one has its own source:
 *
 * 1. The Battle Royale family, from `GET /links/api/fn/mnemonic/{experience}/related`
 *    for each experience that exists. This call takes no version. His order is
 *    kept: Battle Royale first, then Build or Zero Build, then the team size.
 *    Only the experiences that answer are in the list, and a playlist a reply no
 *    longer sends is not in the list. Reload is read from its parent link, which
 *    carries the map rotation Epic picks.
 * 2. The Creative panels, from the discovery surface. That call takes the game
 *    version, so the version that worked last time is tried first, and only when
 *    it fails does the app ask the launcher once and keep the new build version.
 *    The stream keeps the `-CL-` number and loses only `-Windows`.
 *
 * A 200 with nothing usable is never drawn as an empty list: it is one sentence
 * that names the call and the status.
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
    /** Where the live Battle Royale family is kept for the Mode tab. */
    private val battleRoyale: BattleRoyaleSource = BattleRoyaleModes,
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
     * One sentence per links call that carried no playlist, in the order the
     * experiences were read. Empty when every experience answered. For the log.
     */
    var notes: List<String> = emptyList()
        private set

    /**
     * The Creative panels to draw, in Epic's order.
     *
     * The Battle Royale family is kept in [battleRoyale] for the Mode tab, so the
     * player can reach it with one tap from the top of the tab. A read with no
     * Battle Royale playlist, or no Creative row, is a failed read: it throws one
     * sentence, so the screen never draws an empty list without words.
     */
    fun load(): List<DiscoverPanel> {
        val token = tokenProvider().orEmpty()
        val account = accountId().orEmpty()
        if (token.isBlank() || account.isBlank()) {
            throw IllegalStateException("No Epic sign-in, so the live list was not asked for")
        }

        return TokenRepair.once(
            statusOf = { error -> (error as? DiscoveryHttpException)?.response?.status },
            renew = renewSignIn
        ) {
            // A repaired sign-in brings a new token, so every attempt reads it again.
            val fresh = tokenProvider().orEmpty()
            if (fresh.isBlank()) throw DiscoveryFailure(DiscoverList.NO_SIGN_IN_SENTENCE)
            readBattleRoyale(fresh)
            readCreative(fresh, account)
        }
    }

    /**
     * The Battle Royale family, experience by experience.
     *
     * No version is asked for and none is sent: the links service does not take
     * one. When no experience sends a playlist, the read fails with the one
     * sentence that names the call and the status it answered.
     */
    private fun readBattleRoyale(token: String) {
        val read = BattleRoyaleLinks.read(transport, token)
        notes = read.notes
        // One line per call that carried no playlist, for the Log screen: a short
        // mode list always says which experience answered and what status it sent.
        for (line in read.notes) SessionLog.add(line)
        if (read.isEmpty) throw DiscoveryFailure(BattleRoyaleLinks.noPlaylistSentence(read))
        battleRoyale.remember(read.playlists)
        // Reload's map is picked by Epic, so the whole rotation is kept and the
        // live map is read from the clock each time a row is drawn.
        battleRoyale.rememberReload(read.reload, read.reloadNote)
    }

    /**
     * The version rule he set: the version that worked last time is tried first,
     * and only when it fails does the app read the newest build version from the
     * launcher, keep that one and drop the old.
     */
    private fun readCreative(token: String, account: String): List<DiscoverPanel> {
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
                remember(DiscoveryFailure(DiscoverList.EMPTY_SURFACE_SENTENCE))
                null
            }
    } catch (e: Exception) {
        remember(e)
        null
    }

    private fun read(token: String, account: String, version: String): List<DiscoverPanel> {
        // The access token and the surface both take the build stream: the whole
        // build version loses only `-Windows`, so `-CL-61384392` stays. That is
        // the stream proved live on 2026-12-15.
        val branch = DiscoverVersions.tokenBranchOf(version)
        val cold = ModeSearch(transport, token, "", account)
        val discoveryToken = cold.fetchDiscoveryAccessToken(branch)
        val search = ModeSearch(transport, token, discoveryToken, account)
        val modes = search.surface(
            DiscoverySurface.BROWSE,
            PlayerContext(playerId = account, branch = branch)
        ).filter(DiscoverList::isMode)
        // A 200 with no startable row is not a good list, and it is not a bare
        // refusal: he hears that the call answered, with its status.
        if (modes.isEmpty()) throw DiscoveryFailure(DiscoverList.EMPTY_SURFACE_SENTENCE)

        // One links call per code, so a code that sits on two panels is read
        // once. The player count already came from the surface reply, so only
        // the name is asked for, and the link-entries call is not made again.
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
}
