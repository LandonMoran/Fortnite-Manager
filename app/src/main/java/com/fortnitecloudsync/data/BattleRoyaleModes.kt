package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.BrPlaylist

/** Where the Battle Royale family came from, so a test can stand in for Epic. */
interface BattleRoyaleSource {

    /** Keep the playlists of one live read, in his order. */
    fun remember(playlists: List<BrPlaylist>)
}

/**
 * The Battle Royale family the last links read sent.
 *
 * Every read replaces the whole family, so a playlist Epic no longer sends leaves
 * the list at once. The app holds no playlist of its own: with no read yet, the
 * family is empty and the mode tab says the read has not answered.
 */
object BattleRoyaleModes : BattleRoyaleSource {

    @Volatile
    private var held: List<BrPlaylist> = emptyList()

    override fun remember(playlists: List<BrPlaylist>) {
        held = playlists
    }

    /** The playlists of the last live read, in his order. */
    fun playlists(): List<BrPlaylist> = held

    /** Forget every playlist. Tests call this; the app never needs to. */
    fun reset() {
        held = emptyList()
    }
}
