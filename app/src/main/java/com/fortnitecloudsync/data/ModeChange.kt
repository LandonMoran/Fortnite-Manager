package com.fortnitecloudsync.data

/** The kind of target, in the words he hears. */
enum class TargetKind(val spoken: String) {
    /** A playlist: Battle Royale, Zero Build, Blitz Royale, Reload, or any other playlist row. */
    PLAYLIST("a playlist")
}

/**
 * Where the party stands right now, in the words a change speaks first: the mode,
 * the team size and fill.
 *
 * [fill] is null when the target has no fill: a solo match has no teammates. A
 * null fill is not spoken at all.
 *
 * [joinability] is carried for the read-back comparison only; it is not spoken by
 * [ChangeVoice.now], which is one sentence about the mode.
 */
data class PartyNow(
    val modeName: String,
    val teamWord: String,
    val fill: Fill? = null,
    val joinability: Joinability? = null,
    val teamKey: String? = null
)

/** One change, in his order: mode, team size, fill, privacy. */
data class ChangeRequest(
    val modeKey: String,
    val modeName: String,
    val teamKey: String,
    val fill: Fill? = null,
    val privacy: Joinability? = null
)

/** What one change said, and whether the read-back matched what was sent. */
data class ChangeOutcome(
    val ok: Boolean,
    val sentences: List<String>,
    val detail: String
)

/**
 * Runs one change in his order and reads the party back at the end.
 *
 * The steps are injected, so the order is checked without a network:
 *
 * 1. say the state before the change;
 * 2. send the mode and team size on the launch link;
 * 3. set fill on the party, when he asked for it;
 * 4. set the party privacy, when he asked for it;
 * 5. read the party back and say what it holds, naming any part that did not hold.
 *
 * A failed launch stops the change: nothing else is sent. A failed fill or privacy
 * step is spoken, and the read-back still runs, so a half change is reported as a
 * half change.
 */
class ModeChange(
    private val launch: (String, String?) -> SwitchReport,
    private val setFill: (Fill) -> FillReport,
    private val setPrivacy: (Joinability) -> PrivacyReport,
    private val readBack: () -> PartyNow?
) {

    fun run(request: ChangeRequest, now: PartyNow): ChangeOutcome {
        // No change goes out without a Fill choice. Fill is part of the request,
        // not a follow-up: a launch without it leaves the squad on whatever it had.
        val fill = request.fill ?: return ChangeOutcome(
            false,
            listOf(FILL_REQUIRED),
            "no fill on the request"
        )
        val sentences = mutableListOf<String>()
        sentences += ChangeVoice.now(now)
        // What will change, said before anything is sent.
        sentences += ChangeVoice.willChange(request)

        val launchReport = launch(request.modeKey, request.teamKey)
        sentences += launchReport.spoken
        if (!launchReport.ok) {
            return ChangeOutcome(false, sentences, launchReport.detail)
        }

        val fillReport = setFill(fill)
        val fillOk = fillReport.ok
        sentences += fillReport.spoken

        var privacyOk = true
        request.privacy?.let { joinability ->
            val report = setPrivacy(joinability)
            privacyOk = report.ok
            sentences += report.spoken
        }

        val after = readBack()
        if (after == null) {
            sentences += ChangeVoice.unconfirmed()
            return ChangeOutcome(false, sentences, "read-back: no party")
        }

        val held = mutableListOf<String>()
        val missed = mutableListOf<String>()

        if (after.modeName.equals(request.modeName, ignoreCase = true)) {
            held += "Mode"
        } else {
            missed += "mode"
        }
        val afterTeam = after.teamKey
            ?: PartyStatusLine.teamFromCode(after.teamWord)
            ?: TeamSize.values().firstOrNull { it.label.equals(after.teamWord, ignoreCase = true) }?.key
            ?: after.teamWord
        if (afterTeam.equals(request.teamKey, ignoreCase = true)) {
            held += "team size"
        } else {
            missed += "team size"
        }
        if (after.fill == fill) held += "fill" else missed += "fill"
        request.privacy?.let { joinability ->
            if (after.joinability == joinability) held += "party privacy" else missed += "party privacy"
        }

        sentences += if (missed.isEmpty()) {
            ChangeVoice.after(after)
        } else {
            ChangeVoice.partial(held, missed, after)
        }
        return ChangeOutcome(missed.isEmpty() && fillOk && privacyOk, sentences, "read-back: $after")
    }

    companion object {
        /** Said when a change has no Fill choice. Nothing is sent. */
        const val FILL_REQUIRED =
            "Nothing was sent. A change needs Fill on or No fill first."
    }
}
