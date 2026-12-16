package com.fortnitecloudsync.service

import com.fortnitecloudsync.data.AppSettingsStore
import com.fortnitecloudsync.data.ConnectionLine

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

    /** Save the choice, start or stop the service, and answer the sentence. */
    fun set(on: Boolean): String {
        store.write(store.read().copy(partyLinkOn = on))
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
    }
}
