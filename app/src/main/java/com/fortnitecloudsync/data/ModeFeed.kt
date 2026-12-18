package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.BattleRoyaleLinks
import com.fortnitecloud.discovery.DiscoveryFailure
import com.fortnitecloud.discovery.DiscoveryHttpException
import com.fortnitecloud.discovery.DiscoveryTransport
import com.fortnitecloud.discovery.UrlConnectionTransport
import com.fortnitecloudsync.data.token.TokenRepair

/**
 * Reads Fortnite's live mode list for the Mode screen from the links API only.
 *
 * One read: `GET /links/api/fn/mnemonic/{experience}/related` for each
 * experience that exists, plus Reload's parent link for its live map rotation.
 * This call takes no version and only the links API is read. His order is kept:
 * Battle Royale first, then Reload, then Blitz Royale. Only the experiences that
 * answer are in the list, and a playlist a reply no longer sends is not in the
 * list.
 *
 * A 200 with nothing usable is never drawn as an empty list: it is one sentence
 * that names the call and the status.
 *
 * Nothing here polls. The screen asks once when it opens, and again only when he
 * presses Refresh or Try again.
 */
class ModeFeed(
    private val tokenProvider: () -> String?,
    private val transport: DiscoveryTransport = UrlConnectionTransport(),
    /** Where the live Battle Royale family is kept for the Mode tab. */
    private val battleRoyale: BattleRoyaleSource = BattleRoyaleModes,
    /** Renews the saved Epic sign-in once when Epic refuses the token. */
    private val renewSignIn: () -> Boolean = { Session.renewNow() }
) {

    companion object {
        const val FAILED_SENTENCE =
            "Fortnite's live mode list could not be loaded. Choose Try again."

        const val NO_SIGN_IN_SENTENCE =
            "Not signed in to Epic. Sign in to Epic, then try again."

        const val TRY_AGAIN = "Try again"

        const val REFRESH_FAILED_SENTENCE =
            "Fortnite's live mode list could not be refreshed. The list from before stays."
    }

    /**
     * One sentence per links call that carried no playlist, in the order the
     * experiences were read. Empty when every experience answered. For the log.
     */
    var notes: List<String> = emptyList()
        private set

    /**
     * Read the live family and keep it for the Mode tab.
     *
     * A read with no Battle Royale playlist is a failed read: it throws one
     * sentence, so the screen never draws an empty list without words.
     */
    fun load(): List<BattleRoyalePair> {
        val token = tokenProvider().orEmpty()
        if (token.isBlank()) {
            throw IllegalStateException("No Epic sign-in, so the live list was not asked for")
        }

        return TokenRepair.once(
            statusOf = { error -> (error as? DiscoveryHttpException)?.response?.status },
            renew = renewSignIn
        ) {
            // A repaired sign-in brings a new token, so every attempt reads it again.
            val fresh = tokenProvider().orEmpty()
            if (fresh.isBlank()) throw DiscoveryFailure(NO_SIGN_IN_SENTENCE)
            readBattleRoyale(fresh)
        }
    }

    /**
     * The Battle Royale family, experience by experience.
     *
     * No version is asked for and none is sent: the links service does not take
     * one. When no experience sends a playlist, the read fails with the one
     * sentence that names the call and the status it answered.
     */
    private fun readBattleRoyale(token: String): List<BattleRoyalePair> {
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
        val pairs = BattleRoyale.pairs
        ModeNames.remember(pairs)
        return pairs
    }
}
