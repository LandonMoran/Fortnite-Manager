package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private const val ME = "0123456789abcdef0123456789abcdef"

private fun slot(template: String, item: String) =
    """{"slotTemplate":"$template","equippedItemId":"$item","itemCustomizations":[]}"""

/** The seven body slots as the live service sends them, with shuffle on. */
private const val FULL_GROUP = """
{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{"loadoutSlots":[
 ${"{\"slotTemplate\":\"LoadoutSlot_Character\",\"equippedItemId\":\"AthenaCharacter:character_old\",\"itemCustomizations\":[]}"},
 ${"{\"slotTemplate\":\"LoadoutSlot_Backpack\",\"equippedItemId\":\"AthenaBackpack:backpack_old\",\"itemCustomizations\":[]}"},
 ${"{\"slotTemplate\":\"LoadoutSlot_Pickaxe\",\"equippedItemId\":\"AthenaPickaxe:pickaxe_old\",\"itemCustomizations\":[]}"},
 ${"{\"slotTemplate\":\"LoadoutSlot_Glider\",\"equippedItemId\":\"AthenaGlider:glider_old\",\"itemCustomizations\":[]}"},
 ${"{\"slotTemplate\":\"LoadoutSlot_Contrails\",\"equippedItemId\":\"AthenaSkyDiveContrail:trail_old\",\"itemCustomizations\":[]}"},
 ${"{\"slotTemplate\":\"LoadoutSlot_Shoes\",\"equippedItemId\":\"CosmeticShoes:shoes_old\",\"itemCustomizations\":[]}"},
 ${"{\"slotTemplate\":\"LoadoutSlot_Aura\",\"equippedItemId\":\"AthenaSparksAura:aura_old\",\"itemCustomizations\":[]}"}
],"shuffleType":"RANDOM"}}}
"""

/** One preset that carries the skin only, the way the game's presets arrive. */
private fun skinOnlyPreset(type: String = "CosmeticLoadout:LoadoutSchema_Character") = LockerPreset(
    loadoutType = type,
    presetIndex = 0,
    displayName = "Main look",
    slots = listOf(LockerSlot("LoadoutSlot_Character", "AthenaCharacter:character_skye", emptyList()))
)

private class Queue(vararg answers: PartyResponse) : PartyTransport {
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
        return PartyResponse(200, """{"loadouts":{}}""")
    }

    fun writes(): List<PartyRequest> = requests.filter { it.method == "PUT" }
}

private fun service(transport: PartyTransport) = LockerService(
    LockerApi(
        transport = transport,
        accessToken = { "connect-token" },
        accountId = ME,
        newCorrelationId = { "correlation-id-for-test" }
    )
)

/**
 * A write replaces a whole schema. A preset that carries one slot must put that
 * slot in and leave every other slot of the schema alone: the old code wrote the
 * preset's own slot list as the whole schema, so six body slots were cleared.
 */
class PresetApplyTest {

    @Test
    fun a_one_slot_preset_keeps_the_six_other_body_slots() {
        val transport = Queue(PartyResponse(200, FULL_GROUP), PartyResponse(200, "{}"))
        service(transport).applyPreset(skinOnlyPreset())

        val body = transport.writes().single().body.orEmpty()
        // The preset's own slot is the new skin.
        assertTrue(body.contains(slot("LoadoutSlot_Character", "AthenaCharacter:character_skye")))
        // Every other slot is still there, unchanged.
        assertTrue(body.contains(slot("LoadoutSlot_Backpack", "AthenaBackpack:backpack_old")))
        assertTrue(body.contains(slot("LoadoutSlot_Pickaxe", "AthenaPickaxe:pickaxe_old")))
        assertTrue(body.contains(slot("LoadoutSlot_Glider", "AthenaGlider:glider_old")))
        assertTrue(body.contains(slot("LoadoutSlot_Contrails", "AthenaSkyDiveContrail:trail_old")))
        assertTrue(body.contains(slot("LoadoutSlot_Shoes", "CosmeticShoes:shoes_old")))
        assertTrue(body.contains(slot("LoadoutSlot_Aura", "AthenaSparksAura:aura_old")))
        // The seven slots are written once each, not twice.
        assertEquals(7, Regex("\"slotTemplate\":").findAll(body).count())
        assertTrue("the shuffle was turned off", body.contains("\"shuffleType\":\"RANDOM\""))
    }

    @Test
    fun a_preset_over_a_prefixed_live_slot_writes_one_slot_and_the_read_back_succeeds() {
        // The live group names every slot "CosmeticLoadoutSlotTemplate:LoadoutSlot_…"
        // while the preset carries the short name. Both name one slot.
        val prefixed = FULL_GROUP.replace(
            "\"slotTemplate\":\"LoadoutSlot_",
            "\"slotTemplate\":\"CosmeticLoadoutSlotTemplate:LoadoutSlot_"
        )
        val afterWrite = prefixed.replace("AthenaCharacter:character_old", "AthenaCharacter:character_skye")
        val transport = Queue(
            PartyResponse(200, prefixed),
            PartyResponse(200, "{}"),
            PartyResponse(200, afterWrite)
        )

        val group = service(transport).applyPreset(skinOnlyPreset())

        val body = transport.writes().single().body.orEmpty()
        assertEquals(7, Regex("\"slotTemplate\":").findAll(body).count())
        assertTrue(body.contains(slot("CosmeticLoadoutSlotTemplate:LoadoutSlot_Character", "AthenaCharacter:character_skye")))
        assertFalse("a second short slot was written beside the live one", body.contains("\"slotTemplate\":\"LoadoutSlot_Character\""))
        assertTrue(body.contains(slot("CosmeticLoadoutSlotTemplate:LoadoutSlot_Backpack", "AthenaBackpack:backpack_old")))
        assertEquals("AthenaCharacter:character_skye", group.equipped(LockerSlots.byKey("skin")!!, 0))
    }

    @Test
    fun a_preset_slot_the_group_does_not_hold_is_added_and_nothing_is_dropped() {
        val transport = Queue(
            PartyResponse(200, """{"loadouts":{"CosmeticLoadout:LoadoutSchema_Emotes":{"loadoutSlots":[
                {"slotTemplate":"LoadoutSlot_Emote_0","equippedItemId":"AthenaDance:eid_floss","itemCustomizations":[]},
                {"slotTemplate":"LoadoutSlot_Emote_1","equippedItemId":"","itemCustomizations":[]},
                {"slotTemplate":"LoadoutSlot_Emote_2","equippedItemId":"","itemCustomizations":[]},
                {"slotTemplate":"LoadoutSlot_Emote_3","equippedItemId":"","itemCustomizations":[]},
                {"slotTemplate":"LoadoutSlot_Emote_4","equippedItemId":"","itemCustomizations":[]},
                {"slotTemplate":"LoadoutSlot_Emote_5","equippedItemId":"","itemCustomizations":[]},
                {"slotTemplate":"LoadoutSlot_Emote_6","equippedItemId":"","itemCustomizations":[]},
                {"slotTemplate":"LoadoutSlot_Emote_7","equippedItemId":"","itemCustomizations":[]}
                ],"shuffleType":"DISABLED"}}}"""),
            PartyResponse(200, "{}")
        )
        val preset = LockerPreset(
            loadoutType = "CosmeticLoadout:LoadoutSchema_Emotes",
            presetIndex = 0,
            displayName = "",
            slots = listOf(LockerSlot("LoadoutSlot_Emote_3", "AthenaDance:eid_breakboy", emptyList()))
        )
        service(transport).applyPreset(preset)

        val body = transport.writes().single().body.orEmpty()
        assertTrue(body.contains(slot("LoadoutSlot_Emote_0", "AthenaDance:eid_floss")))
        assertTrue(body.contains(slot("LoadoutSlot_Emote_3", "AthenaDance:eid_breakboy")))
    }

    @Test
    fun a_preset_of_a_type_this_app_does_not_write_sends_nothing() {
        val transport = Queue(PartyResponse(200, FULL_GROUP))
        try {
            service(transport).applyPreset(skinOnlyPreset("CosmeticLoadout:LoadoutSchema_Vehicle"))
            fail("a preset of an unknown type was written")
        } catch (e: LockerException) {
            assertEquals(LockerService.PRESET_UNKNOWN_TYPE, e.speakable)
        }
        assertTrue(transport.writes().isEmpty())
    }

    @Test
    fun a_body_that_is_not_a_group_is_a_failed_read_and_not_an_empty_locker() {
        val transport = Queue(PartyResponse(200, "{}"))
        try {
            service(transport).equip(
                LockerSlots.byKey("skin")!!,
                0,
                "AthenaCharacter:character_skye",
                accountHasItems = false
            )
            fail("an unreadable locker was written from")
        } catch (e: LockerException) {
            assertEquals(LockerService.LOCKER_UNREADABLE, e.speakable)
        }
        assertTrue("a write went out over a failed read", transport.writes().isEmpty())
    }

    @Test
    fun a_preset_answer_that_is_not_json_is_read_as_a_failure_and_not_as_no_presets() {
        val transport = Queue(PartyResponse(200, "<html>sign in</html>"))
        val error = runCatching { service(transport).presetGroups() }.exceptionOrNull()

        assertEquals(PresetWords.READ_FAILED, (error as? LockerException)?.speakable)
        assertFalse(
            "an unreadable answer was said as no presets",
            PresetWords.countLine(emptyList()) == (error as? LockerException)?.speakable
        )
    }
}
