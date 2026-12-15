package com.fortnitecloudsync.data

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
    var clock: () -> Long = { System.currentTimeMillis() / 1000 }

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
 * The Ranked switch of each game, play type and team size. Off by default.
 *
 * Ranked is not a row and not a level: it is a switch inside the chosen play
 * type, and it changes the code a team row sends. Its key names the game, the
 * play type and the team size but not the map, so a Reload switch stays on
 * across a slot change and sends the new live map's ranked code.
 */
object RankedChoice {

    @Volatile
    private var keys: Set<String> = emptySet()

    /** The switch's own key: the game, the play type and the team size. */
    fun key(pair: BattleRoyalePair): String =
        pair.game + "|" + pair.mode.name + "|" + pair.team.key

    fun isOn(pair: BattleRoyalePair): Boolean = keys.contains(key(pair))

    fun set(pair: BattleRoyalePair, on: Boolean) {
        keys = if (on) keys + key(pair) else keys - key(pair)
    }

    /** Forget every switch. Tests call this; the app never needs to. */
    fun reset() {
        keys = emptySet()
    }
}
