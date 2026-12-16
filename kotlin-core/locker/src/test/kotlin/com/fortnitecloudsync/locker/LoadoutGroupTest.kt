package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Fake ids and items only.
private const val ME = "0123456789abcdef0123456789abcdef"
private const val TOKEN = "connect-token"

private const val GROUP = """
{"loadouts":{
  "CosmeticLoadout:LoadoutSchema_Character":{
    "loadoutSlots":[
      {"slotTemplate":"LoadoutSlot_Character","equippedItemId":"AthenaCharacter:character_lethalpoison",
       "itemCustomizations":[{"channelTag":"Material","variantTag":"Lethal Poisons"}]},
      {"slotTemplate":"LoadoutSlot_Backpack","equippedItemId":"AthenaBackpack:backpack_sizetribe",
       "itemCustomizations":[]},
      {"slotTemplate":"LoadoutSlot_Pickaxe","equippedItemId":"","itemCustomizations":[]},
      {"slotTemplate":"LoadoutSlot_Glider","equippedItemId":"","itemCustomizations":[]},
      {"slotTemplate":"LoadoutSlot_Contrails","equippedItemId":"","itemCustomizations":[]},
      {"slotTemplate":"LoadoutSlot_Shoes","equippedItemId":"","itemCustomizations":[]},
      {"slotTemplate":"LoadoutSlot_Aura","equippedItemId":"","itemCustomizations":[]}
    ],
    "shuffleType":"DISABLED"
  }
}}
"""

private class GroupScripted(vararg answers: PartyResponse) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    /** The body of the last write, given back by the read after it. */
    private var lastWrite: String? = null

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        if (request.method == "PUT") lastWrite = request.body
        if (queue.isNotEmpty()) return queue.removeAt(0)
        // The service answers a read with what it holds, so the read after a write
        // sees the body that was sent. A write is confirmed against that read.
        val echoed = lastWrite
        if (request.method == "GET" && echoed != null) return PartyResponse(200, echoed)
        return PartyResponse(200, "{}")
    }
}

private fun groupApi(transport: PartyTransport) = LockerApi(
    transport = transport,
    accessToken = { TOKEN },
    accountId = ME,
    newCorrelationId = { "correlation-id-for-test" }
)

class LoadoutGroupTest {

    @Test
    fun the_group_reads_every_slot_and_its_styles() {
        val group = LockerGroup.parse(GROUP)

        val slots = group.slotsFor(LockerSlots.byKey("skin")!!)
        assertEquals(7, slots.size)
        assertEquals("AthenaCharacter:character_lethalpoison", slots[0].equippedItemId)
        assertEquals(listOf(LockerVariant("Material", "Lethal Poisons")), slots[0].customizations)
        assertEquals("AthenaBackpack:backpack_sizetribe", slots[1].equippedItemId)
    }

    @Test
    fun a_reply_with_no_loadouts_gives_no_group_at_all() {
        // An unreadable answer is not an empty locker: his account holds items.
        assertNull(LockerGroup.parseOrNull("{}"))
        assertNull(LockerGroup.parseOrNull("not json at all"))
        assertNull(LockerGroup.parseOrNull("""{"loadouts":[]}"""))
        // A loadouts map that is there but empty is a readable answer.
        assertTrue(LockerGroup.parseOrNull("""{"loadouts":{}}""")!!.isEmpty)
    }

    @Test
    fun every_slot_write_saves_the_group_first() {
        val transport = GroupScripted(PartyResponse(200, GROUP), PartyResponse(200, "{}"))
        var saved = ""
        LockerBackup.writer = { saved = it }
        try {
            LockerService(groupApi(transport))
                .equip(LockerSlots.byKey("skin")!!, 0, "AthenaCharacter:character_new")
        } finally {
            LockerBackup.writer = {}
        }

        assertTrue("the old item is in the backup", saved.contains("AthenaCharacter:character_lethalpoison"))
        // A read, the write, then the read that confirms what Epic kept.
        assertEquals("the write still goes out", 3, transport.requests.size)
        assertEquals("PUT", transport.requests[1].method)
        assertEquals("GET", transport.requests[2].method)
    }

    @Test
    fun a_snapshot_keeps_every_schema_and_slot_for_the_backup() {
        val group = LockerGroup.parse(GROUP)

        val snapshot = group.snapshot()

        assertTrue(snapshot.startsWith("{\"loadouts\":{"))
        assertTrue(snapshot.contains("\"slotTemplate\":\"LoadoutSlot_Character\""))
        assertTrue(snapshot.contains("\"equippedItemId\":\"AthenaCharacter:character_lethalpoison\""))
        val kind = LockerSlots.byKey("skin")!!
        assertEquals(group.slotsFor(kind), LockerGroup.parse(snapshot).slotsFor(kind))
    }

    @Test
    fun a_schema_that_is_absent_is_eight_empty_emotes() {
        val group = LockerGroup.parse(GROUP)
        val emotes = LockerSlots.byKey("emotes")!!

        val slots = group.slotsFor(emotes)
        assertEquals(8, slots.size)
        assertEquals(
            (0..7).map { "LoadoutSlot_Emote_$it" },
            slots.map { it.slotTemplate }
        )
        assertTrue(slots.all { it.isEmpty })
    }

    @Test
    fun a_write_body_holds_one_schema_with_the_whole_slot_list() {
        val slots = listOf(
            LockerSlot("LoadoutSlot_Character", "AthenaCharacter:character_lethalpoison", emptyList()),
            LockerSlot("LoadoutSlot_Backpack", "", emptyList())
        )
        assertEquals(
            "{\"loadouts\":{\"CosmeticLoadout:LoadoutSchema_Character\":{\"loadoutSlots\":[" +
                "{\"slotTemplate\":\"LoadoutSlot_Character\"," +
                "\"equippedItemId\":\"AthenaCharacter:character_lethalpoison\",\"itemCustomizations\":[]}," +
                "{\"slotTemplate\":\"LoadoutSlot_Backpack\",\"equippedItemId\":\"\",\"itemCustomizations\":[]}" +
                "],\"shuffleType\":\"DISABLED\"}}}",
            LockerGroup.writeBody(LockerSlots.CHARACTER_SCHEMA, slots)
        )
    }

    @Test
    fun a_style_sits_in_item_customizations_as_channel_and_tag() {
        val body = LockerGroup.writeBody(
            LockerSlots.CHARACTER_SCHEMA,
            listOf(LockerSlot("LoadoutSlot_Character", "AthenaCharacter:character_lethalpoison",
                listOf(LockerVariant("Material", "Lethal Poisons"))))
        )
        assertTrue(
            body.contains(
                "\"itemCustomizations\":[{\"channelTag\":\"Material\",\"variantTag\":\"Lethal Poisons\"}]"
            )
        )
    }

    @Test
    fun equipping_reads_the_group_first_then_writes_only_the_picked_slot() {
        val transport = GroupScripted(PartyResponse(200, GROUP), PartyResponse(200, "{}"))
        val service = LockerService(groupApi(transport))
        val skin = LockerSlots.byKey("skin")!!

        service.equip(skin, 0, "AthenaCharacter:character_skye")

        // A read, the write, then the read that confirms what Epic kept.
        assertEquals(3, transport.requests.size)
        assertEquals("GET", transport.requests[0].method)
        assertEquals("https://fngw-svc-gc-livefn.ol.epicgames.com/api/locker/v4/" +
            "62a9473a2dca46b29ccf17577fcf42d7/account/$ME/active-loadout-group", transport.requests[0].url)

        val put = transport.requests[1]
        assertEquals("PUT", put.method)
        assertEquals(transport.requests[0].url, put.url)
        assertEquals("Bearer $TOKEN", put.headers["Authorization"])
        assertEquals("application/json", put.headers["Content-Type"])
        // The backpack comes back unchanged; only the skin is new.
        assertTrue(put.body!!.contains("\"equippedItemId\":\"AthenaCharacter:character_skye\""))
        assertTrue(put.body!!.contains("\"equippedItemId\":\"AthenaBackpack:backpack_sizetribe\""))
        assertTrue("the old skin is gone", !put.body!!.contains("character_lethalpoison"))
    }
}
