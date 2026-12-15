package com.fortnitecloudsync.data

import com.fortnitecloud.http.EpicTime

import com.fortnitecloud.discovery.BrPlaylist
import com.fortnitecloud.discovery.ReloadLive
import com.fortnitecloud.discovery.ReloadRotation
import java.time.ZoneId

/** Where the Battle Royale family came from, so a test can stand in for Epic. */
interface BattleRoyaleSource {

    /** Keep the playlists of one live read, in his order. */
    fun remember(playlists: List<BrPlaylist>)

    /** Keep Reload's rotation, or the sentence that says why there is none. */
    fun rememberReload(rotation: ReloadRotation?, note: String)
}

/**
 * The Battle Royale family the last links read sent, and Reload's rotation.
 *
 * Every read replaces the whole family, so a playlist Epic no longer sends leaves
 * the list at once. The app holds no playlist of its own: with no read yet, the
 * family is empty and the mode tab says the read has not answered.
 *
 * Reload is different. The player cannot pick its map: Epic picks it and rotates
 * it every 20 minutes. The app keeps the whole rotation and reads the live map
 * from the clock each time it draws a row, so a slot change moves the rows by
 * itself and no map is ever cached across a slot change.
 */
object BattleRoyaleModes : BattleRoyaleSource {

    @Volatile
    private var held: List<BrPlaylist> = emptyList()

    @Volatile
    private var rotation: ReloadRotation? = null

    @Volatile
    private var rotationNote: String = ""

    /** The clock the live Reload map is read from. Tests set it; the app uses the phone's. */
    @Volatile
    var clock: () -> Long = { EpicTime.nowSeconds() }

    /** The zone the next slot's time is said in. */
    @Volatile
    var zone: ZoneId = ZoneId.systemDefault()

    override fun remember(playlists: List<BrPlaylist>) {
        held = playlists
    }

    override fun rememberReload(rotation: ReloadRotation?, note: String) {
        this.rotation = rotation
        rotationNote = note
    }

    /** The playlists of the last live read, in his order. */
    fun playlists(): List<BrPlaylist> = held

    /** Reload's whole rotation, or null when the read sent none. */
    fun reload(): ReloadRotation? = rotation

    /** Said when Reload's rotation is missing, so no Reload map is shown. */
    fun reloadNote(): String = rotationNote

    /** The Reload map that is live now, read from the clock. */
    fun liveReload(): ReloadLive? = rotation?.liveAt(clock())

    /** Forget every playlist. Tests call this; the app never needs to. */
    fun reset() {
        held = emptyList()
        rotation = null
        rotationNote = ""
        RankedChoice.reset()
    }
}

/**
 * The one Ranked switch of each game and play type. Off by default.
 *
 * Ranked is not a row and not a level: it is one switch for the whole mode,
 * above the team sizes, and it changes the code a team row sends. Its key names
 * the game and play type but not the team size and not the map, so the switch
 * keeps its state as the team size changes and across a Reload slot change.
 */
object RankedChoice {

    @Volatile
    private var keys: Set<String> = emptySet()

    /** The switch's own key: the game and the play type. */
    fun key(pair: BattleRoyalePair): String = key(pair.game, pair.mode)

    fun key(game: String, mode: BattleRoyaleMode): String = game + "|" + mode.name

    fun isOn(pair: BattleRoyalePair): Boolean = isOn(pair.game, pair.mode)

    fun isOn(game: String, mode: BattleRoyaleMode): Boolean = keys.contains(key(game, mode))

    fun set(pair: BattleRoyalePair, on: Boolean) = set(pair.game, pair.mode, on)

    fun set(game: String, mode: BattleRoyaleMode, on: Boolean) {
        val key = key(game, mode)
        keys = if (on) keys + key else keys - key
    }

    /** Forget every switch. Tests call this; the app never needs to. */
    fun reset() {
        keys = emptySet()
    }
}
