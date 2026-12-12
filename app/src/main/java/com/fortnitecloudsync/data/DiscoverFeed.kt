package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.DiscoverySurface
import com.fortnitecloud.discovery.DiscoveryTransport
import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloud.discovery.ModeSearch
import com.fortnitecloud.discovery.PlayerContext
import com.fortnitecloud.discovery.UrlConnectionTransport

/**
 * Reads Fortnite's own Discover page for the Mode screen.
 *
 * The calls are the ones `kotlin-core/discovery` already makes, so every request
 * keeps the same method, URL, header names and order, and body:
 *
 * 1. `GET /fortnite/api/discovery/accessToken/{branch}` for the discovery token;
 * 2. `POST /api/v2/discovery/surface/CreativeDiscoverySurface_Frontend` for the
 *    panels, in Discover's order, with `linkCode` and `globalCCU` per row;
 * 3. `GET /links/api/fn/mnemonic/{code}` once per code, for the real name.
 *
 * Nothing here polls. The screen asks once when it opens, and again only when he
 * presses Refresh.
 */
class DiscoverFeed(
    private val tokenProvider: () -> String?,
    private val accountId: () -> String?,
    private val branch: String = ModeSearch.EXAMPLE_BRANCH,
    private val transport: DiscoveryTransport = UrlConnectionTransport()
) {

    /**
     * The panels to draw. Empty means Epic sent no rows, so the screen shows the
     * app's own list. A failure throws, and the screen falls back the same way.
     */
    fun load(): List<DiscoverPanel> {
        val token = tokenProvider().orEmpty()
        val account = accountId().orEmpty()
        if (token.isBlank() || account.isBlank()) {
            throw IllegalStateException("No Epic sign-in, so the live list was not asked for")
        }

        val cold = ModeSearch(transport, token, "", account)
        val discoveryToken = cold.fetchDiscoveryAccessToken(branch)
        val search = ModeSearch(transport, token, discoveryToken, account)
        val entries = search.surface(
            DiscoverySurface.FRONTEND,
            PlayerContext(playerId = account, branch = branch)
        )
        if (entries.isEmpty()) return emptyList()

        // One links call per code, so a code that sits on two panels is read once.
        // The player count already came from the surface reply, so only the name is
        // asked for, and the link-entries call is not made again.
        val records = LinkedHashMap<String, ModeResult?>()
        for (code in entries.map { it.code }.distinct()) {
            records[code] = runCatching { search.named(code) }.getOrNull()
        }
        return DiscoverList.panels(entries, records)
    }
}
