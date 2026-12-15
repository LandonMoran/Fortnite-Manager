package com.fortnitecloudsync.data

import com.fortnitecloud.http.EpicTime

import com.fortnitecloudsync.eosparties.PartyState

/** One member as the party watch remembers them. [name] is "" when the read has none. */
data class PartyPerson(val accountId: String, val name: String, val ready: Boolean?)

/** The party at one read: who is in it, who leads it, and who is ready. */
data class PartySnapshot(
    val selfId: String,
    val partyId: String,
    val leaderId: String,
    val members: List<PartyPerson>
)

/**
 * The party watch: one short sentence per change, and each one said once.
 *
 * The app keeps the last party read and compares the next one with it, so a read
 * that changes nothing says nothing. Names come from the member's own display
 * name; a member with no name is "A player", never an account id or a raw key.
 *
 * The watch is silent about his own join and his own ready state, and it says
 * one member at most once a minute ([quietMs]), so a party that flaps cannot
 * chatter.
 */
class PartyChanges(
    private val quietMs: Long = 60_000L,
    private val clock: () -> Long = { EpicTime.nowMillis() }
) {

    private var last: PartySnapshot? = null
    private val saidAt = HashMap<String, Long>()

    /** Forget the party: the next read is a starting point and says nothing. */
    fun reset() {
        last = null
        saidAt.clear()
    }

    /**
     * Compare a read with the last one and return one sentence per change.
     *
     * A first read says nothing, because it is the party he already had. A
     * different party also says nothing: the app already said that he joined it.
     */
    fun observe(snapshot: PartySnapshot?): List<String> {
        val before = last
        last = snapshot
        if (before == null || snapshot == null) return emptyList()
        if (before.selfId != snapshot.selfId || before.partyId != snapshot.partyId) {
            saidAt.clear()
            return emptyList()
        }

        val was = before.members.associateBy { it.accountId }
        val now = snapshot.members.associateBy { it.accountId }
        val lines = mutableListOf<Pair<String, String>>()

        (now.keys - was.keys)
            .filter { it != snapshot.selfId }
            .sortedBy { nameOf(now[it]).lowercase() }
            .forEach { lines += it to nameOf(now[it]) + " joined your party." }

        (was.keys - now.keys)
            .filter { it != before.selfId }
            .sortedBy { nameOf(was[it]).lowercase() }
            .forEach { lines += it to nameOf(was[it]) + " left your party." }

        if (snapshot.leaderId.isNotBlank() && snapshot.leaderId != before.leaderId) {
            if (snapshot.leaderId == snapshot.selfId) {
                lines += snapshot.selfId to "You are now the party leader."
            } else {
                now[snapshot.leaderId]?.let {
                    lines += it.accountId to nameOf(it) + " is now the party leader."
                }
            }
        }

        (now.keys intersect was.keys)
            .filter { it != snapshot.selfId }
            .sortedBy { nameOf(now[it]).lowercase() }
            .forEach { id ->
                val ready = now[id]?.ready
                val wasReady = was[id]?.ready
                if (ready != null && wasReady != null && ready != wasReady) {
                    lines += id to nameOf(now[id]) + if (ready) " is ready." else " is not ready."
                }
            }

        val at = clock()
        val said = mutableListOf<String>()
        for ((id, sentence) in lines) {
            val previous = saidAt[id]
            if (previous != null && at - previous < quietMs) continue
            saidAt[id] = at
            said += sentence
        }
        return said
    }

    companion object {

        /** The party of one read, or null when he is in no party. */
        fun snapshot(state: PartyState, selfId: String): PartySnapshot? {
            val party = state.party ?: return null
            return PartySnapshot(
                selfId = selfId,
                partyId = party.id,
                leaderId = party.leaderId,
                members = party.members.map { PartyPerson(it.accountId, it.displayName, it.ready) }
            )
        }

        /** The member's display name, or "A player" when the read has none. */
        private fun nameOf(person: PartyPerson?): String =
            person?.name?.trim()?.takeIf { it.isNotEmpty() } ?: "A player"
    }
}
