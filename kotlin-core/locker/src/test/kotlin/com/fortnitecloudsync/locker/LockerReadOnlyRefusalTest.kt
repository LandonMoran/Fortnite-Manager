package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private const val BOTH_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val BOTH_TOKEN = "connect-token"

/** His own Jam and Platform schemas (2026-12-15). */
private const val BOTH_GROUP = """
{"loadouts":{
 "CosmeticLoadout:LoadoutSchema_Jam":{"loadoutSlots":[{"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_JamSong0","equippedItemId":"SparksSong:sid_placeholder_35","itemCustomizations":[]},{"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_JamSong1","equippedItemId":"SparksSong:sid_placeholder_152","itemCustomizations":[]},{"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_JamSong2","equippedItemId":"","itemCustomizations":[]},{"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_JamSong3","equippedItemId":"","itemCustomizations":[]},{"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_JamSong4","equippedItemId":"","itemCustomizations":[]},{"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_JamSong5","equippedItemId":"","itemCustomizations":[]},{"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_JamSong6","equippedItemId":"","itemCustomizations":[]},{"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_JamSong7","equippedItemId":"","itemCustomizations":[]}],
  "shuffleType":"DISABLED"},
 "CosmeticLoadout:LoadoutSchema_Platform":{"loadoutSlots":[
  {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_Banner_Icon","equippedItemId":"HomebaseBannerIcon:brs15_futuresamurai","itemCustomizations":[]},
  {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_Banner_Color","equippedItemId":"HomebaseBannerColor:defaultcolor14","itemCustomizations":[]},
  {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_LobbyMusic","equippedItemId":"AthenaMusicPack:musicpack_random","itemCustomizations":[]},
  {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_LoadingScreen","equippedItemId":"AthenaLoadingScreen:loadingscreen_quarterclasp","itemCustomizations":[]}],
  "shuffleType":"DISABLED"}}}
"""

private class BothScripted : PartyTransport {
    val requests = mutableListOf<PartyRequest>()
    private var lastWrite: String? = null

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        if (request.method == "PUT") lastWrite = request.body
        val echoed = lastWrite
        if (request.method == "GET" && echoed != null) return PartyResponse(200, echoed)
        return PartyResponse(200, BOTH_GROUP)
    }

    fun writes(): List<PartyRequest> = requests.filter { it.method != "GET" }
}

private fun bothService(transport: PartyTransport) = LockerService(
    LockerApi(
        transport = transport,
        accessToken = { BOTH_TOKEN },
        accountId = BOTH_ACCOUNT,
        newCorrelationId = { "correlation-id-for-test" }
    )
)

/**
 * Both lists are worn, each in its own schema, and a write keeps every other slot
 * and the live slot name.
 */
class LockerReadOnlyRefusalTest {

    @Test
    fun a_jam_track_is_written_to_its_own_jam_slot_only() {
        val transport = BothScripted()
        val group = bothService(transport).equip(LockerSlots.jamTracks, 1, "SparksSong:sid_placeholder_795")
        val writes = transport.writes()
        assertEquals(1, writes.size)
        val body = writes[0].body.orEmpty()
        assertTrue(body.contains("CosmeticLoadout:LoadoutSchema_Jam"))
        assertTrue(body.contains("\"equippedItemId\":\"SparksSong:sid_placeholder_795\""))
        assertTrue(body.contains("SparksSong:sid_placeholder_35"))
        assertTrue(body.contains("CosmeticLoadoutSlotTemplate:LoadoutSlot_JamSong1"))
        assertEquals(1, Regex("LoadoutSlot_JamSong1").findAll(body).count())
        assertTrue(body.contains("\"shuffleType\":\"DISABLED\""))
        assertEquals("SparksSong:sid_placeholder_795", group.equipped(LockerSlots.jamTracks, 1))
    }

    @Test
    fun a_lobby_music_pack_keeps_the_banner_colour_and_loading_screen() {
        val transport = BothScripted()
        val group = bothService(transport).equip(LockerSlots.lobbyMusic, 0, "AthenaMusicPack:musicpack_001")
        val body = transport.writes().single().body.orEmpty()
        assertTrue(body.contains("CosmeticLoadout:LoadoutSchema_Platform"))
        assertTrue(body.contains("\"equippedItemId\":\"AthenaMusicPack:musicpack_001\""))
        assertTrue(body.contains("HomebaseBannerIcon:brs15_futuresamurai"))
        assertTrue(body.contains("HomebaseBannerColor:defaultcolor14"))
        assertTrue(body.contains("AthenaLoadingScreen:loadingscreen_quarterclasp"))
        assertEquals(1, Regex("LoadoutSlot_LobbyMusic").findAll(body).count())
        assertEquals("AthenaMusicPack:musicpack_001", group.equipped(LockerSlots.lobbyMusic, 0))
    }

    @Test
    fun a_slot_with_no_place_in_the_loadout_is_still_refused() {
        val transport = BothScripted()
        val broken = LockerSlotKind("broken", "Broken", "", emptyList(), "SparksSong:")
        try {
            bothService(transport).equip(broken, 0, "SparksSong:sid_placeholder_795")
            fail("a write went out for a slot with no place")
        } catch (e: LockerException) {
            assertTrue(e.speakable.contains("Nothing was equipped"))
        }
        assertTrue(transport.writes().isEmpty())
    }
}
