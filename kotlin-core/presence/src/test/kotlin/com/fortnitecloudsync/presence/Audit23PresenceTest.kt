package com.fortnitecloudsync.presence

import com.fortnitecloudsync.eosparties.PartyResponse
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Audit 23 item 9: malformed perNs and circle entries are not skipped silently. */
class Audit23PresenceTest {

    @Test
    fun non_object_per_ns_entry_marks_the_record_unmatched() {
        val badString = PresenceUpdate.parsePresence(
            mapOf("accountId" to ACCOUNT, "perNs" to listOf("bad"))
        )
        assertFalse(badString.namespaceMatched)
        assertNull(badString.playersLeft)

        val badNull = PresenceUpdate.parsePresence(
            mapOf("accountId" to ACCOUNT, "perNs" to listOf(null))
        )
        assertFalse(badNull.namespaceMatched)

        val badBeforeGood = PresenceUpdate.parsePresence(
            mapOf(
                "accountId" to ACCOUNT,
                "perNs" to listOf(
                    123,
                    mapOf(
                        "ns" to DEPLOYMENT,
                        "props" to mapOf("Event_PlayersAlive" to "s5")
                    )
                )
            )
        )
        assertFalse(badBeforeGood.namespaceMatched)
        assertNull(badBeforeGood.playersLeft)
    }

    @Test
    fun non_object_circle_entry_gives_no_record() {
        val rest = PresenceRest(ReplayTransport(PartyResponse(200, "[]")))
        val good = """{"circle":"self","presences":[{"accountId":"$ACCOUNT"}]}"""
        assertNull(rest.selfRecord("""[123,$good]""", ACCOUNT))
        assertNull(rest.selfRecord("""[$good,"bad"]""", ACCOUNT))
        assertNull(rest.selfRecord("""[null,$good]""", ACCOUNT))
    }
}
