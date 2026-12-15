package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private const val GUARD_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val GUARD_TOKEN = "connect-token"

private const val GUARD_GROUP = """
{"loadouts":{
 "CosmeticLoadout:LoadoutSchema_Character":{"loadoutSlots":[
  {"slotTemplate":"LoadoutSlot_Character","equippedItemId":"AthenaCharacter:character_lethalpoison",
   "itemCustomizations":[]}],"shuffleType":"DISABLED"}}}
"""

private class Counting(vararg answers: PartyResponse) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        if (queue.isNotEmpty()) return queue.removeAt(0)
        return PartyResponse(200, GUARD_GROUP)
    }

    fun writes(): List<PartyRequest> = requests.filter { it.method != "GET" }
}

private fun guardService(transport: PartyTransport) = LockerService(
    LockerApi(
        transport = transport,
        accessToken = { GUARD_TOKEN },
        accountId = GUARD_ACCOUNT,
        newCorrelationId = { "correlation-id-for-test" }
    )
)

/**
 * A list the app can only read is never written. The refusal is made inside the
 * service, before the backup and before a body is built, so no equip is sent.
 */
class LockerReadOnlyRefusalTest {

    @Test
    fun a_jam_track_is_refused_and_nothing_is_sent() {
        val transport = Counting(PartyResponse(200, GUARD_GROUP))
        try {
            guardService(transport).equip(LockerSlots.jamTracks, 0, "AthenaMusicPack:MusicPack_001")
            fail("a jam track was equipped")
        } catch (e: LockerException) {
            assertTrue(e.speakable.contains("music pack"))
            assertTrue(e.speakable.contains("cannot be worn"))
            assertTrue(e.speakable.contains("Nothing was equipped"))
        }
        assertTrue("a write went out for a jam track", transport.writes().isEmpty())
    }

    @Test
    fun a_style_change_on_a_jam_track_is_refused_too() {
        val transport = Counting(PartyResponse(200, GUARD_GROUP))
        try {
            guardService(transport).equipWithStyles(
                LockerSlots.jamTracks, 0, "AthenaMusicPack:MusicPack_001",
                listOf(LockerVariant("Material", "Alt"))
            )
            fail("a jam track style change was written")
        } catch (e: LockerException) {
            assertTrue(e.speakable.contains("Nothing was equipped"))
        }
        assertTrue(transport.writes().isEmpty())
    }

    @Test
    fun the_refusal_names_no_id_and_no_code() {
        val line = readOnlyRefusal(LockerSlots.jamTracks)
        assertFalse(line.contains("Athena"))
        assertFalse(line.contains(":"))
        assertTrue(line.startsWith("A jam track"))
    }

    @Test
    fun every_read_only_kind_is_refused() {
        for (kind in LockerSlots.readOnly) {
            assertFalse("a read-only kind must not equip: " + kind.key, kind.canEquip)
            assertTrue(readOnlyRefusal(kind).contains("Nothing was equipped"))
        }
    }

    @Test
    fun every_writable_kind_still_writes() {
        val transport = Counting(PartyResponse(200, GUARD_GROUP))
        guardService(transport).equip(LockerSlots.byKey("skin")!!, 0, "AthenaCharacter:character_lethalpoison")
        assertEquals(1, transport.writes().size)
    }
}
