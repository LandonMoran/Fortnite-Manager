package com.fortnitecloudsync.presence

/** What the reading used: the REST route, or nothing. */
enum class PresenceSource {
    REST,
    NONE
}

/**
 * The result of one presence read. [playersLeft] is null when no number could be
 * read; [note] is a short English reason for the log, never spoken and never
 * shown as a number.
 *
 * [record] is kept whole, so the countdown can read the playlist and the zone from
 * the same answer as the number.
 */
data class PresenceReading(
    val accountId: String,
    val playersLeft: Int?,
    val source: PresenceSource,
    val note: String = "",
    /** The whole record, so the countdown can read the playlist and the zone. */
    val record: PresenceRecord? = null,
    /**
     * Epic's own answer when it refused, such as `429`. Spoken as the reason the
     * read failed, so a busy service and a broken one never sound the same.
     */
    val reason: String? = null,
    /**
     * One full sentence about a failure Epic gave no code for, such as a lost
     * connection. Spoken after `The presence read failed.`.
     */
    val detail: String? = null
) {
    /** The one sentence for the screen, or null when there is no number. */
    val spoken: String? get() = PlayersLeftSpeech.line(playersLeft)

    val playlist: String? get() = record?.playlist

    val richPresence: String? get() = record?.richPresence

    val inMatch: Boolean get() = record?.inMatch == true

    val mode: MatchMode get() = MatchModes.fromPlaylist(playlist)

    /**
     * Epic's own answer code when the REST read was refused, or null.
     *
     * [note] is for the log: it names a record or a prop, which means nothing to
     * his ear, so it is never spoken. Only a status code is short enough to say.
     */
    val refusedStatus: String?
        get() = if (note.startsWith(REFUSED)) {
            note.removePrefix(REFUSED).trim().ifBlank { null }
        } else {
            null
        }

    companion object {
        private const val REFUSED = "REST refused with "

        fun unavailable(accountId: String, note: String, reason: String? = null, detail: String? = null) =
            PresenceReading(
                accountId = accountId,
                playersLeft = null,
                source = PresenceSource.NONE,
                note = note,
                record = null,
                reason = reason,
                detail = detail
            )
    }
}

/**
 * Reads his own presence from the one route that works.
 *
 * The socket route is gone. `wss://connect.epicgames.dev` never delivered
 * presence, and the REST read answers 200 with the scope the
 * `egs-desktop-mac` client gets.
 *
 * A refusal from Epic is reported as no number, not as a guessed count. The note
 * carries the status for the log so he can copy the reason.
 *
 * A 401 on the read means the cached presence token was refused. The reader
 * throws that token away through [repairPresenceToken], mints one fresh token,
 * and retries the read once. A second refusal, or a refused repair, stands as a
 * plain sentence about the presence token.
 */
class PresenceReader(
    private val rest: PresenceRest,
    private val accountId: String,
    /** Throw away the refused token and mint one fresh token, or null when no repair exists. */
    private val repairPresenceToken: (() -> String)? = null,
    /** The live presence token. It refreshes itself when it is close to expiry. */
    private val presenceToken: () -> String
) {

    fun read(): PresenceReading {
        var token = try {
            presenceToken()
        } catch (e: PresenceException) {
            return tokenFailure(e)
        }

        var repaired = false
        while (true) {
            val answer = try {
                rest.read(token, accountId)
            } catch (e: PresenceException) {
                return PresenceReading.unavailable(accountId, e.spoken, detail = e.spoken)
            } catch (e: Exception) {
                return PresenceReading.unavailable(
                    accountId = accountId,
                    note = "the REST read failed",
                    detail = "The connection failed during the read. Check your connection."
                )
            }

            if (answer.isUsable) {
                val record = answer.record
                    ?: return PresenceReading.unavailable(
                        accountId = accountId,
                        note = "the answer has no self record",
                        detail = "Epic sent no presence record for your account."
                    )
                return PresenceReading(
                    accountId = accountId,
                    playersLeft = record.playersLeft,
                    source = PresenceSource.REST,
                    note = when {
                        !record.namespaceMatched -> "the record has no Fortnite namespace"
                        record.playersLeft == null -> "the record has no players-left prop"
                        else -> ""
                    },
                    record = record
                )
            }

            // The presence token itself was refused. Repair it once and try the
            // same read again; a read that is still refused is said plainly.
            if (answer.status == 401 && !repaired && repairPresenceToken != null) {
                repaired = true
                token = try {
                    repairPresenceToken.invoke()
                } catch (e: PresenceException) {
                    return tokenFailure(e)
                } catch (e: Exception) {
                    return PresenceReading.unavailable(
                        accountId = accountId,
                        note = "the presence token repair failed",
                        detail = "The connection failed during the token repair. Check your connection."
                    )
                }
                if (token.isBlank()) {
                    return tokenRefused(answer.status)
                }
                continue
            }

            val note = "REST refused with ${answer.status}"
            if (answer.status == 401 || answer.status == 403) {
                return PresenceReading.unavailable(
                    accountId = accountId,
                    note = note,
                    reason = answer.status.toString(),
                    detail = "Epic refused the presence token with HTTP ${answer.status}."
                )
            }
            // Epic's own code is the reason, so the screen says 429 or 500 and
            // never the same words for both.
            return PresenceReading.unavailable(
                accountId = accountId,
                note = note,
                reason = answer.status.toString(),
                detail = "Epic refused the presence read with code ${answer.status}."
            )
        }
    }

    /** A refusal while getting or repairing the token itself. */
    private fun tokenFailure(e: PresenceException): PresenceReading {
        val refused = e.status == 401 || e.status == 403
        return if (refused && e.status != null) {
            tokenRefused(e.status)
        } else {
            PresenceReading.unavailable(accountId, e.spoken, detail = e.spoken)
        }
    }

    /** The token was refused, and no repair is left. */
    private fun tokenRefused(status: Int): PresenceReading =
        PresenceReading.unavailable(
            accountId = accountId,
            note = "REST refused with $status",
            reason = status.toString(),
            detail = "Epic refused the presence token with HTTP $status."
        )
}
