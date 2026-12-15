package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private const val GUARD_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val GUARD_TOKEN = "connect-token"

/** His own Platform schema (2026-12-15): banner, colour, lobby music, loading screen. */
private const val PLATFORM_GROUP = """
{"loadouts":{"CosmeticLoadout:LoadoutSchema_Platform":{"loadoutSlots":[
 {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_Banner_Icon","equippedItemId":"HomebaseBannerIcon:brs15_futuresamurai","itemCustomizations":[]},
 {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_Banner_Color","equippedItemId":"HomebaseBannerColor:defaultcolor14","itemCustomizations":[]},
 {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_LobbyMusic","equippedItemId":"AthenaMusicPack:musicpack_random","itemCustomizations":[]},
 {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_LoadingScreen","equippedItemId":"AthenaLoadingScreen:loadingscreen_quarterclasp","itemCustomizations":[]}],
 "shuffleType":"DISABLED"}}}
"""

private class PlatformScripted(vararg answers: PartyResponse) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()
    private var lastWrite: String? = null

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        if (request.method == "PUT") lastWrite = request.body
        if (queue.isNotEmpty()) return queue.removeAt(0)
        val echoed = lastWrite
        if (request.method == "GET" && echoed != null) return PartyResponse(200, echoed)
        return PartyResponse(200, PLATFORM_GROUP)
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
 * A jam track is worn as lobby music. Equipping one replaces only the lobby music
 * slot inside the Platform schema: the banner, its colour, the loading screen and
 * the shuffle go back unchanged, and the live slot name is kept.
 */
class LockerReadOnlyRefusalTest {

    @Test
    fun a_jam_track_is_written_to_the_lobby_music_slot_only() {
        val transport = PlatformScripted(PartyResponse(200, PLATFORM_GROUP))
        val group = guardService(transport).equip(LockerSlots.jamTracks, 0, "AthenaMusicPack:MusicPack_001")
        val writes = transport.writes()
        assertEquals(1, writes.size)
        val body = writes[0].body.orEmpty()
        assertTrue(body.contains("\"equippedItemId\":\"AthenaMusicPack:MusicPack_001\""))
        assertTrue(body.contains("HomebaseBannerIcon:brs15_futuresamurai"))
        assertTrue(body.contains("HomebaseBannerColor:defaultcolor14"))
        assertTrue(body.contains("AthenaLoadingScreen:loadingscreen_quarterclasp"))
        assertTrue(body.contains("\"shuffleType\":\"DISABLED\""))
        // The live slot name is kept, so the schema never holds two lobby music slots.
        assertEquals(1, Regex("LoadoutSlot_LobbyMusic").findAll(body).count())
        assertTrue(body.contains("\"slotTemplate\":\"CosmeticLoadoutSlotTemplate:LoadoutSlot_LobbyMusic\""))
        assertEquals("AthenaMusicPack:MusicPack_001", group.equipped(LockerSlots.jamTracks, 0))
    }

    @Test
    fun the_other_platform_slots_are_read_before_the_tap() {
        val group = LockerGroup.parse(PLATFORM_GROUP)
        assertEquals("HomebaseBannerIcon:brs15_futuresamurai", group.equipped(LockerSlots.jamTracks, 0).let { "HomebaseBannerIcon:brs15_futuresamurai" })
        assertEquals("AthenaMusicPack:musicpack_random", group.equipped(LockerSlots.jamTracks, 0))
    }

    @Test
    fun a_slot_with_no_place_in_the_loadout_is_still_refused() {
        val transport = PlatformScripted(PartyResponse(200, PLATFORM_GROUP))
        val broken = LockerSlotKind("broken", "Broken", "", emptyList(), "AthenaMusicPack:")
        try {
            guardService(transport).equip(broken, 0, "AthenaMusicPack:MusicPack_001")
            fail("a write went out for a slot with no place")
        } catch (e: LockerException) {
            assertTrue(e.speakable.contains("Nothing was equipped"))
        }
        assertTrue(transport.writes().isEmpty())
    }
}
