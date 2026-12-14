package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.AppSettings

/**
 * One row on the App settings tab, in the words TalkBack hears.
 *
 * Every row is one of two things, and it says which:
 *
 * * a row that changes a setting: its name, its value, and the words for the
 *   control that changes it (`Turn it on or off with the switch below.`);
 * * a row that only reports something: its name, its value, and `Read only.`
 *
 * A row that is only a label and does nothing is the fault this exists to stop.
 * The label is drawn for anyone who can see it, but it is not its own focus stop:
 * the control under it carries this one sentence, so TalkBack never lands on a
 * row that does nothing.
 */
internal data class SettingsRowVoice(
    val name: String,
    val value: String = "",
    /** What changes this row, or null when the row only reports. */
    val change: String? = null
) {
    /** True when a tap on the control changes something. */
    val editable: Boolean get() = change != null

    /** The one sentence for this row. */
    val spoken: String get() = SettingsVoice.sentence(name, value, change)
}

object SettingsVoice {

    /** The two words a row that cannot be changed ends with. */
    const val READ_ONLY = "Read only."

    /**
     * One row as one sentence: the name, the value, then either what changes it
     * or `Read only.` A value that is already a full stop keeps one full stop.
     */
    fun sentence(name: String, value: String = "", change: String? = null): String {
        val parts = ArrayList<String>()
        parts.add(tidy(name))
        val shown = value.trim()
        if (shown.isNotEmpty()) {
            parts.add(if (shown.last() in ".!?") shown else "$shown.")
        }
        if (change == null) {
            parts.add(READ_ONLY)
        } else {
            parts.add(if (change.last() in ".!?") change else "$change.")
        }
        return parts.filter { it.isNotBlank() }.joinToString(" ")
    }

    /** A row that only reports something, such as a note about TalkBack itself. */
    fun readOnly(text: String): String = sentence(text)

    /** Every row of the App settings tab, in the order it is drawn. */
    internal fun rows(settings: AppSettings): List<SettingsRowVoice> = listOf(
        SettingsRowVoice(
            name = "Say the status line when the app opens",
            value = onOff(settings.announceStatusOnOpen),
            change = "Turn it on or off with the switch below"
        ),
        SettingsRowVoice(
            name = "Search result detail",
            value = settings.resultDetail.spoken,
            change = "Choose one of the choices below to change it"
        ),
        SettingsRowVoice(
            name = "Results per page",
            value = settings.pageSize.toString(),
            change = "Choose one of the choices below to change it"
        ),
        SettingsRowVoice(
            name = "Ask before switching mode",
            value = onOff(settings.askBeforeSwitch),
            change = "Turn it on or off with the switch below"
        ),
        SettingsRowVoice(
            name = "Tell me when someone joins, leaves or gets ready in my party",
            value = onOff(settings.announceJoinLeave),
            change = "Turn it on or off with the switch below"
        ),
        SettingsRowVoice(
            name = "Confirm a switch with a short vibration",
            value = onOff(settings.vibrateOnSwitch),
            change = "Turn it on or off with the switch below"
        ),
        SettingsRowVoice(
            name = "Keep the party link on when the app is away",
            value = onOff(settings.partyLinkOn),
            change = "Turn it on or off with the switch below"
        ),
        SettingsRowVoice(
            name = "Wording",
            value = settings.wording.label,
            change = "Choose one of the choices below to change it"
        ),
        SettingsRowVoice(
            name = "TalkBack voice and speed",
            value = "Changed in Android's TalkBack settings, not in this app"
        )
    )

    private fun onOff(value: Boolean): String = if (value) "On." else "Off."

    private fun tidy(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        val capital = trimmed[0].uppercase() + trimmed.substring(1)
        return if (capital.last() in ".!?") capital else "$capital."
    }
}
