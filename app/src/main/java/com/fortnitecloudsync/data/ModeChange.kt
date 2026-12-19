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
    val teamKey: String? = null,
    /** True when the team key came from the party size, not from the code. */
    val teamFromPartySize: Boolean = false,
    /** True when the read-back ran out before the party wrote the new mode. */
    val readUnconfirmed: Boolean = false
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

    fun run(
        request: ChangeRequest,
        now: PartyNow,
        abort: () -> Boolean = { false }
    ): ChangeOutcome {
        // A non-solo change needs a Fill choice: a launch without it leaves the
        // squad on whatever it had. Solo has no Fill step, so a Solo change with
        // an unknown Fill still sends and skips the Fill write.
        val solo = request.teamKey.trim().equals(TeamSize.SOLO.key, ignoreCase = true)
        // A solo target has no fill step: any fill on the request is ignored.
        val fill = if (solo) null else request.fill
        if (fill == null && !solo) return ChangeOutcome(
            false,
            listOf(FILL_REQUIRED),
            "no fill on the request"
        )
        val sentences = mutableListOf<String>()
        sentences += ChangeVoice.now(now)
        // What will change, said before anything is sent.
        sentences += ChangeVoice.willChange(request)
        if (abort()) return ChangeOutcome(false, sentences, "session changed before launch")

        val launchReport = launch(request.modeKey, request.teamKey)
        sentences += launchReport.spoken
        if (abort()) return ChangeOutcome(false, sentences, "session changed after launch")
        if (!launchReport.ok) {
            return ChangeOutcome(false, sentences, launchReport.detail)
        }

        var fillOk = true
        if (fill != null) {
            val fillReport = setFill(fill)
            fillOk = fillReport.ok
            sentences += fillReport.spoken
            if (abort()) return ChangeOutcome(false, sentences, "session changed after fill")
        }

        var privacyOk = true
        request.privacy?.let { joinability ->
            val report = setPrivacy(joinability)
            privacyOk = report.ok
            sentences += report.spoken
        }
        if (abort()) return ChangeOutcome(false, sentences, "session changed after privacy")

        val after = readBack()
        if (abort()) return ChangeOutcome(false, sentences, "session changed during read-back")
        if (after == null) {
            sentences += ChangeVoice.unconfirmed()
            return ChangeOutcome(false, sentences, "read-back: no party")
        }
        if (after.readUnconfirmed) {
            // The record did not show the new mode in time, or the read failed.
            // Never report that as a failed change.
            sentences += ChangeVoice.unconfirmed()
            return ChangeOutcome(false, sentences, "read-back: not confirmed yet")
        }

        val held = mutableListOf<String>()
        val missed = mutableListOf<String>()

        if (after.modeName.equals(request.modeName, ignoreCase = true)) {
            held += "Mode"
        } else {
            missed += "mode"
        }
        // A code that carries no team-size suffix takes its size from the party,
        // so a solo party choosing Duo or Squad is accepted when the mode matches.
        val effectiveAfter = if (
            after.teamFromPartySize && after.modeName.equals(request.modeName, ignoreCase = true)
        ) {
            after.copy(
                teamKey = request.teamKey,
                teamWord = TeamSize.byKey(request.teamKey)
                    ?.let { BattleRoyale.teamWord(it) } ?: after.teamWord,
                teamFromPartySize = false
            )
        } else after
        val afterTeam = after.teamKey
            ?: PartyStatusLine.teamFromCode(after.teamWord)
            ?: TeamSize.values().firstOrNull {
                it.label.equals(after.teamWord, ignoreCase = true)
            }?.key
            ?: after.teamWord
        // A code with no team-size suffix takes its size from the party, so accept
        // the requested team size when the mode matches.
        val effectiveTeam = if (effectiveAfter.teamKey != after.teamKey) {
            effectiveAfter.teamKey ?: afterTeam
        } else afterTeam
        if (effectiveTeam.equals(request.teamKey, ignoreCase = true)) {
            held += "team size"
        } else {
            missed += "team size"
        }
        // A Solo read-back has no fill, so it is never counted or spoken.
        val readbackSolo = effectiveTeam.equals(TeamSize.SOLO.key, ignoreCase = true)
        if (fill != null && !readbackSolo) {
            if (effectiveAfter.fill == fill) held += "fill" else missed += "fill"
        }
        request.privacy?.let { joinability ->
            if (effectiveAfter.joinability == joinability) held += "party privacy" else missed += "party privacy"
        }

        // A Solo read-back has no fill: never speak Fill for a Solo party.
        val voiceAfter = if (readbackSolo) effectiveAfter.copy(fill = null) else effectiveAfter
        sentences += if (missed.isEmpty()) {
            ChangeVoice.after(voiceAfter)
        } else {
            ChangeVoice.partial(held, missed, voiceAfter)
        }
        return ChangeOutcome(
            missed.isEmpty() && fillOk && privacyOk,
            sentences,
            "read-back: $effectiveAfter"
        )
    }

    companion object {
        /** Said when a change has no Fill choice. Nothing is sent. */
        const val FILL_REQUIRED =
            "Nothing was sent. A change needs Fill on or No fill first."
    }
}
