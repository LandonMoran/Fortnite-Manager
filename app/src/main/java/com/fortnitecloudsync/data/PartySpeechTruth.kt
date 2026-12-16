package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.Friends

/**
 * The two lines the Party tab and the players-left section say, kept here so
 * they can be tested without Compose.
 *
 * Every line is a fact the app can back. A read that failed is said as failed,
 * never as an empty list. A leader that the record did not name is said as not
 * known, never as "you are not the leader".
 */
object PartySpeechTruth {

    /**
     * The one-line party header. [leaderKnown] is false when the record named no
     * leader. [hasParty] is false when there is no party at all, so an empty list
     * is never said as "no players in the party".
     */
    fun partyLine(
        memberCount: Int?,
        leaderKnown: Boolean,
        isLeader: Boolean,
        hasParty: Boolean = memberCount != null && memberCount > 0
    ): String = when {
        !hasParty -> "You are not in a party."
        memberCount == null -> "Party found; size not known."
        memberCount == 0 -> "No players in the party."
        !leaderKnown -> "Party of $memberCount. The party leader is not known."
        isLeader -> "Party of $memberCount. You are the leader."
        else -> "Party of $memberCount. You are not the leader."
    }

    /**
     * The members heading. A count is said only from a read that finished: before
     * that the heading says it was not read, and never `none`.
     */
    fun membersHeading(
        count: Int?,
        loaded: Boolean,
        hasParty: Boolean = count != null && count > 0
    ): String = when {
        !loaded -> "Players in your party, not read yet"
        hasParty && count == null -> "Players in your party, size not known"
        count == null || count == 0 -> "Players in your party, none"
        count == 1 -> "Players in your party, 1 player"
        else -> "Players in your party, $count players"
    }

    /**
     * The line under the members heading when no member is listed.
     *
     * A read that failed, a read that has not happened, no party at all and a party
     * with nobody in it are four different facts, and each has its own sentence.
     */
    fun emptyMembersLine(
        loaded: Boolean,
        hasParty: Boolean,
        failure: String?,
        sizeKnown: Boolean = true
    ): String = when {
        failure != null -> failure
        !loaded -> "The party is not read yet. Choose Refresh the party."
        !hasParty -> "You are not in a party."
        !sizeKnown -> "Party found; size not known."
        else -> "No players in the party."
    }

    /**
     * What was said after a decline. A `404` means the invite was already gone, so
     * the app does not claim that he declined it.
     */
    fun declinedInvite(status: Int?): String = when (status) {
        404 -> "That invitation was already gone. Nothing was declined."
        null -> "The invite could not be declined. Check your connection, then try again."
        in 200..299 -> "You declined the party invite. That invite is gone. Ask the player " +
            "to invite you again if you change your mind."
        else -> "The invite could not be declined. Check your connection, then try again."
    }

    /**
     * The friends line. A failed read is never an empty list: it says the read
     * failed, and the count is only said when a read finished.
     */
    fun friendsLine(count: Int, busy: Boolean, loaded: Boolean, failed: Boolean): String = when {
        busy -> "Reading your friends."
        failed && !loaded -> Friends.READ_FAILED
        !loaded -> "The friends list is not read yet. Choose Refresh the friends list."
        count == 0 -> "Your friends list is empty. Epic sent no friends."
        count == 1 -> "1 friend."
        else -> "$count friends."
    }

    /**
     * The reason a party read failed, as the one line the tab draws and reads.
     * Null when the last read worked, so the tab never keeps an old reason.
     */
    fun readFailureLine(failure: String?): String? = failure?.takeIf { it.isNotBlank() }

    /**
     * The players-left heading. "This match" is only said when the presence
     * record says he is in a match; otherwise the section claims nothing.
     */
    fun playersLeftHeading(inMatch: Boolean): String =
        if (inMatch) "Players left in your match" else "Players left"

    /** The same rule for the line under the heading. */
    fun playersLeftNote(
        inMatch: Boolean,
        numberRead: Boolean,
        failure: String? = null,
        checked: Boolean = true,
        busy: Boolean = false
    ): String = when {
        // A read in flight or not made yet is not a fact about a match.
        busy -> "Reading players left."
        // A failed presence read is said as failed, never as "not in a match".
        failure != null -> failure
        !checked -> "No reading yet."
        numberRead -> ""
        inMatch -> "Players left. No number from Epic for this match."
        else -> "Players left. Not in a match."
    }
}
