package com.fortnitecloudsync.service

import com.fortnitecloudsync.data.AppSettingsStore
import com.fortnitecloudsync.data.ConnectionLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the switch does to the service. The app passes the real service. */
interface LinkControl {
    fun start()
    fun stop()
}

/**
 * The one switch for the party link.
 *
 * Off saves the setting and stops the service, so the notice leaves the shade and
 * nothing keeps reading. On saves the setting and starts it again. The sentence
 * says the state in plain words.
 */
class PartyLinkSwitch(
    private val store: AppSettingsStore,
    private val control: LinkControl
) {

    /** Save the choice, wait for the save, then start or stop the service. */
    suspend fun set(on: Boolean): String {
        val before = store.read()
        val next = before.copy(partyLinkOn = on)
        val saved = withContext(Dispatchers.IO) {
            runCatching { store.writeAndConfirm(next) }.getOrDefault(false)
        }
        if (!saved) {
            // Put the old value back when the store did not roll itself back.
            if (runCatching { store.read() }.getOrNull()?.partyLinkOn != before.partyLinkOn) {
                withContext(Dispatchers.IO) { runCatching { store.write(before) } }
            }
            return SAVE_FAILED
        }
        if (on) {
            control.start()
        } else {
            control.stop()
            ConnectionLine.notConnected()
            PartyLink.clear()
        }
        return if (on) ON else OFF
    }

    /** The saved choice. */
    fun enabled(): Boolean = store.read().partyLinkOn

    companion object {
        const val ON = "Party link is on. The notice stays in the notification shade."
        const val OFF = "Party link is off. The notice is gone."
        const val SAVE_FAILED = "That setting could not be saved, so it was put back."
    }
}
